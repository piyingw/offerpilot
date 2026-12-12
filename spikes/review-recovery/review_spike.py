"""M0 experiment: no HTTP service, model calls, or business database."""
import argparse
import json
import os
from pathlib import Path
from threading import Barrier, Lock
from time import monotonic, sleep
from typing import TypedDict

# This spike must stay offline even if developer tracing is enabled globally.
os.environ["LANGSMITH_TRACING"] = "false"
os.environ["LANGCHAIN_TRACING_V2"] = "false"

from langgraph.checkpoint.sqlite import SqliteSaver
from langgraph.graph import END, START, StateGraph
from langgraph.types import Command, interrupt


BRANCH_RESULTS = {
    "technical": "提到 EXPLAIN，未说明索引选择与回表。",
    "expression": "给出排查步骤，但未说明如何验证改善。",
    "coverage": "岗位要求的慢查询排查仅有部分回答证据。",
}
INPUT = {"answer_id": "answer-1", "answer": "我会先用 EXPLAIN 查看执行计划。"}


class InjectedFailure(RuntimeError):
    pass


class Task(TypedDict):
    title: str
    evidence: str


class ReviewState(TypedDict, total=False):
    answer_id: str
    answer: str
    technical: str
    expression: str
    coverage: str
    report: dict[str, str]
    suggestion: Task
    selected_tasks: list[Task]


def pending_branches(saver, config):
    checkpoint = saver.get_tuple(config)
    if checkpoint is None:
        return []
    return sorted({channel for _, channel, _ in (checkpoint.pending_writes or []) if channel in BRANCH_RESULTS})


def create_graph(saver, event_log: Path, config, restart: bool, inject: bool):
    thread = config["configurable"]["thread_id"]
    gate = None if restart else Barrier(len(BRANCH_RESULTS), timeout=10)
    lock = Lock()

    def record(event, **fields):
        # Instrumentation only; runs in one process at a time in this spike.
        with lock, event_log.open("a", encoding="utf-8") as out:
            out.write(json.dumps({"event": event, "thread": thread, "pid": os.getpid(), **fields},
                                 ensure_ascii=False) + "\n")

    def measure(node):
        def branch(state: ReviewState):
            record("branch_start", node=node)
            if gate is not None:
                gate.wait()
            if node == "technical" and inject:
                # Fail only after siblings' successful writes are visible to the checkpointer.
                # The barrier alone only proves they started, not that their writes committed.
                deadline = monotonic() + 8
                persisted = pending_branches(saver, config)
                while set(persisted) != {"coverage", "expression"}:
                    if monotonic() >= deadline:
                        raise TimeoutError("spike: sibling checkpoint writes were not observed")
                    sleep(0.025)
                    persisted = pending_branches(saver, config)
                record("branch_failed", node=node, persisted_siblings=persisted)
                raise InjectedFailure("technical: deliberate first-process failure")
            value = f"{state['answer_id']}: {BRANCH_RESULTS[node]}"
            record("branch_ok", node=node, value=value)
            return {node: value}

        return branch

    def report(state: ReviewState):
        results = {node: state[node] for node in BRANCH_RESULTS}
        record("report", value=results)
        return {"report": results, "suggestion": {"title": "练习 MySQL 慢查询排查", "evidence": state["answer_id"]}}

    def confirm(state: ReviewState):
        decision = interrupt(state["suggestion"])
        suggested = state["suggestion"]
        if decision["action"] == "skip":
            return {"selected_tasks": []}
        title = decision["title"] if decision["action"] == "edit" else suggested["title"]
        # This is only a graph output, not a write to a learning-plan table.
        return {"selected_tasks": [{**suggested, "title": title}]}

    builder = StateGraph(ReviewState)
    for node in BRANCH_RESULTS:
        builder.add_node(node, measure(node))
        builder.add_edge(START, node)
    builder.add_node("report", report)
    builder.add_node("confirm", confirm)
    builder.add_edge(list(BRANCH_RESULTS), "report")
    builder.add_edge("report", "confirm")
    builder.add_edge("confirm", END)
    return builder.compile(checkpointer=saver)


def inspect(graph, saver, config):
    snapshot = graph.get_state(config)
    values = snapshot.values
    pending_results = pending_branches(saver, config)
    if not values:
        status = "not_started"
    elif any(task.interrupts for task in snapshot.tasks):
        status = "awaiting_confirmation"
    elif snapshot.next:
        status = "recoverable"
    else:
        status = "complete"
    return {"status": status, "pid": os.getpid(), "thread": config["configurable"]["thread_id"],
            "pending_results": pending_results,
            **{k: values[k] for k in ("report", "suggestion", "selected_tasks") if k in values}}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--dir", type=Path, required=True, help="local directory for this isolated experiment")
    parser.add_argument("--thread", required=True)
    actions = parser.add_subparsers(dest="action", required=True)
    actions.add_parser("inspect")
    start = actions.add_parser("start")
    start.add_argument("--inject-failure", action="store_true")
    actions.add_parser("recover")
    approval = actions.add_parser("confirm")
    approval.add_argument("decision", choices=["accept", "edit", "skip"])
    approval.add_argument("title", nargs="?")
    args = parser.parse_args()
    if args.action == "confirm" and ((args.decision == "edit") != bool(args.title and args.title.strip())):
        parser.error("confirm edit requires a non-empty title; accept and skip take no title")
    args.dir.mkdir(parents=True, exist_ok=True)
    config = {"configurable": {"thread_id": args.thread}, "max_concurrency": 3}
    with SqliteSaver.from_conn_string(str(args.dir / "checks.sqlite")) as saver:
        graph = create_graph(saver, args.dir / "events.jsonl", config,
                             restart=args.action != "start", inject=getattr(args, "inject_failure", False))
        state = inspect(graph, saver, config)
        failed = False
        if args.action == "start":
            if state["status"] != "not_started":
                parser.error("thread already started; inspect or recover it instead")
            try:
                graph.invoke(INPUT, config, durability="sync")
            except InjectedFailure:
                failed = True
        elif args.action == "recover" and state["status"] == "recoverable":
            graph.invoke(None, config, durability="sync")
        elif args.action == "confirm":
            if state["status"] != "awaiting_confirmation":
                parser.error("thread is not awaiting confirmation")
            graph.invoke(Command(resume={"action": args.decision, "title": args.title}), config, durability="sync")
        state = inspect(graph, saver, config)
        if failed:
            state["status"] = "injected_failure"
        print(json.dumps(state, ensure_ascii=True))


if __name__ == "__main__":
    main()
