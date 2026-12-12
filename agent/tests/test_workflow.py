import unittest
from career_agent.workflow import run_search


def hit(version, boot=False):
    return {"job": {"versionId": version, "snapshotOn": "2026-01-01"}, "preferenceMatch": boot}


def result(strict=(), pending=(), available=True):
    return {"available": available, "strict": list(strict), "pending": list(pending),
            "batches": [{"id": 7, "sourceKey": "demo", "snapshotOn": "2026-01-01"}] if available else []}


class GraphTests(unittest.TestCase):
    def test_low_count_expands_once_with_same_scope_and_ranks_globally(self):
        queries = []

        def tool(query):
            queries.append(query)
            return result([hit(1)]) if len(queries) == 1 else result([hit(1), hit(2, True)], [hit(1), hit(3)])

        out = run_search("帮我找杭州的 Java 后端实习，优先 Spring Boot", "simulated", tool)
        self.assertEqual(out["status"], "ok")
        self.assertEqual([h["job"]["versionId"] for h in out["strict"]], [2, 1])
        self.assertEqual([h["job"]["versionId"] for h in out["pending"]], [3])
        self.assertEqual(len(queries), 2)
        self.assertEqual(queries[0]["terms"], ["Java 后端"])
        self.assertEqual(queries[1]["terms"], ["Java 开发", "服务端开发", "后端开发"])
        self.assertEqual(queries[1]["expectedBatchIds"], [7])
        for key, expected in (("kind", "simulated"), ("city", "杭州"), ("nature", "intern"), ("preferSpringBoot", True)):
            self.assertEqual([q[key] for q in queries], [expected] * 2)
        self.assertEqual(out["rounds"][1]["addedStrict"], 1)

    def test_three_hits_stop_without_expansion(self):
        queries = []
        out = run_search("全国 Java 后端实习", "authorized", lambda q: queries.append(q) or result([hit(i) for i in range(3)]))
        self.assertEqual(len(queries), 1)
        self.assertEqual(queries[0]["city"], "")
        self.assertEqual(out["status"], "ok")

    def test_distinguishes_empty_and_no_data(self):
        empty = run_search("杭州 Java 开发校招", "simulated", lambda _: result())
        self.assertEqual(empty["status"], "empty")
        self.assertEqual(len(empty["rounds"]), 2)
        self.assertEqual(empty["intent"]["nature"], "campus")
        no_data = run_search("杭州 Java 开发校招", "simulated", lambda _: result(available=False))
        self.assertEqual(no_data["status"], "no_data")
        self.assertEqual(len(no_data["rounds"]), 1)

    def test_search_failure_can_preserve_first_round(self):
        def tool(query):
            if "expectedBatchIds" in query:
                raise OSError("tool unavailable")
            return result([hit(1)])
        out = run_search("全国 Java 后端实习", "simulated", tool)
        self.assertEqual(out["status"], "partial")
        self.assertEqual(out["strict"], [hit(1)])
        self.assertEqual(out["rounds"][1]["status"], "error")
        def down(_):
            raise OSError("tool unavailable")
        out = run_search("全国 Java 后端实习", "simulated", down)
        self.assertEqual(out["status"], "error")

    def test_unsupported_text_is_not_interpreted_as_a_wider_search(self):
        def tool(_):
            self.fail("ambiguous hard conditions must never dispatch a tool")
        for query in ("杭州或上海 Java 后端实习", "杭州 Java 后端实习，不要外包", "全国产品经理实习", "Java 后端实习"):
            with self.subTest(query=query):
                self.assertEqual(run_search(query, "simulated", tool)["status"], "clarify")


if __name__ == '__main__':
    unittest.main()
