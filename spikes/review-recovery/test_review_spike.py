import collections
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest


CLI = Path(__file__).with_name("review_spike.py")
THREAD = "m0-review-001"
BRANCHES = {"technical", "expression", "coverage"}
TASK = {"title": "练习 MySQL 慢查询排查", "evidence": "answer-1"}


class RestartTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.directory = Path(self.tmp.name)

    def call(self, action, *args, thread=THREAD):
        outcome = subprocess.run(
            [sys.executable, "-X", "utf8", str(CLI), "--dir", str(self.directory),
             "--thread", thread, action, *args], capture_output=True, encoding="utf-8", timeout=30,
        )
        self.assertEqual(outcome.returncode, 0, outcome.stderr)
        return json.loads(outcome.stdout)

    def events(self):
        return [json.loads(line) for line in (self.directory / "events.jsonl").read_text(encoding="utf-8").splitlines()]

    def test_parallel_failure_restarts_only_failed_branch(self):
        failed = self.call("start", "--inject-failure")
        self.assertEqual(failed["status"], "injected_failure")
        self.assertEqual(set(failed["pending_results"]), {"expression", "coverage"})
        events = self.events()
        terminal = next(i for i, event in enumerate(events) if event["event"] in {"branch_ok", "branch_failed"})
        self.assertEqual({event["node"] for event in events[:terminal] if event["event"] == "branch_start"}, BRANCHES)
        original = {event["node"]: event["value"] for event in events if event["event"] == "branch_ok"}
        failure_index, failure = next((i, event) for i, event in enumerate(events)
                                      if event["event"] == "branch_failed")
        self.assertEqual(set(failure.get("persisted_siblings", [])), {"expression", "coverage"})
        self.assertEqual({event["node"] for event in events[:failure_index] if event["event"] == "branch_ok"},
                         {"expression", "coverage"})

        before = self.call("inspect")
        self.assertEqual(before["status"], "recoverable")
        self.assertEqual(set(before["pending_results"]), {"expression", "coverage"})
        resumed = self.call("recover")
        self.assertEqual(resumed["status"], "awaiting_confirmation")
        self.assertNotEqual(resumed["pid"], failed["pid"])
        self.assertEqual(set(resumed["report"]), BRANCHES)
        self.assertEqual({node: resumed["report"][node] for node in original}, original)
        events = self.events()
        counts = collections.Counter(event["node"] for event in events if event["event"] == "branch_start")
        self.assertEqual(counts, {"technical": 2, "expression": 1, "coverage": 1})
        self.assertEqual(sum(event["event"] == "report" for event in events), 1)
        self.assertNotIn("selected_tasks", resumed)

    def test_restarts_at_confirmation_and_applies_decisions(self):
        cases = [("accept", [], [TASK]), ("edit", ["做一次 EXPLAIN 练习"],
                 [{**TASK, "title": "做一次 EXPLAIN 练习"}]), ("skip", [], [])]
        for decision, args, expected in cases:
            with self.subTest(decision=decision):
                thread = f"m0-{decision}"
                opened = self.call("start", thread=thread)
                self.assertEqual(opened["status"], "awaiting_confirmation")
                self.assertEqual(opened["suggestion"], TASK)
                prior = self.events()
                inspected = self.call("inspect", thread=thread)
                self.assertNotEqual(inspected["pid"], opened["pid"])
                self.assertEqual(inspected["status"], "awaiting_confirmation")
                self.assertEqual(inspected["suggestion"], TASK)
                self.assertNotIn("selected_tasks", inspected)
                self.assertEqual(prior, self.events())
                finished = self.call("confirm", decision, *args, thread=thread)
                self.assertNotEqual(finished["pid"], opened["pid"])
                self.assertEqual(finished["status"], "complete")
                self.assertEqual(finished["selected_tasks"], expected)
                self.assertEqual(self.call("inspect", thread=thread)["selected_tasks"], expected)
                scoped = [e for e in self.events() if e["thread"] == thread]
                self.assertEqual(sum(e["event"] == "branch_start" for e in scoped), 3)
                self.assertEqual(sum(e["event"] == "report" for e in scoped), 1)
        self.assertTrue({p.name for p in self.directory.iterdir()} <= {"checks.sqlite", "checks.sqlite-wal", "checks.sqlite-shm", "events.jsonl"})

    def test_recover_cannot_skip_confirmation(self):
        self.call("start")
        outcome = self.call("recover")
        self.assertEqual(outcome["status"], "awaiting_confirmation")
        self.assertNotIn("selected_tasks", outcome)
        self.assertEqual(self.call("inspect")["status"], "awaiting_confirmation")


if __name__ == "__main__":
    unittest.main()
