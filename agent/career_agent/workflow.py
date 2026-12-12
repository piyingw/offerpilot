"""M1 local catalog search. Intent parsing is deliberately bounded and deterministic."""
from collections.abc import Callable
import os
import re
from typing import TypedDict
import unicodedata

os.environ["LANGSMITH_TRACING"] = "false"
os.environ["LANGCHAIN_TRACING_V2"] = "false"

from langgraph.graph import END, START, StateGraph


CITIES = set("北京 天津 上海 重庆 杭州 宁波 温州 绍兴 嘉兴 湖州 金华 台州 衢州 丽水 舟山 成都 深圳 广州 苏州 南京 无锡 合肥 武汉 西安 郑州 长沙 济南 青岛 厦门 福州 南昌 沈阳 大连 长春 哈尔滨 石家庄 太原 呼和浩特 南宁 贵阳 昆明 兰州 西宁 银川 乌鲁木齐 拉萨 海口 三亚 珠海 东莞 佛山 中山 常州 南通".split())
ALIASES = ("Java 后端", "Java 开发", "服务端开发", "后端开发")
ROLE = r"(?P<role>java(?:后端(?:开发)?|开发)(?:工程师)?)"
NATURE = r"(?P<nature>实习(?:生)?|(?:20\d{2}届)?(?:校园招聘|校招|应届))"
REGION = r"(?P<region>[\u3400-\u9fff]{2,12}?)"
SUFFIX = r"(?:岗位|职位)?[,。;]*(?P<pref>(?:优先springboot|springboot优先))?[。]?$"
PATTERNS = tuple(re.compile(region_order + SUFFIX) for region_order in (
    REGION + "(?:的|地区)?" + ROLE + NATURE,
    REGION + "(?:的|地区)?" + NATURE + ROLE,
    ROLE + NATURE + REGION,
))
THRESHOLD = 3


def parse_intent(text: str) -> dict | None:
    normalized = unicodedata.normalize("NFKC", text).casefold()
    normalized = re.sub(r"\s+", "", normalized)
    normalized = re.sub(r"^(?:请)?(?:(?:帮我|给我|我想|想)?(?:搜索|查询|找|搜))?", "", normalized, count=1)
    for rule in PATTERNS:
        match = rule.fullmatch(normalized)
        if match is None:
            continue
        raw_region = match["region"].removesuffix("的").removesuffix("市")
        if raw_region not in CITIES and raw_region != "全国":
            continue
        # A cohort year is a hard condition unsupported by this CSV schema; do not drop it.
        if re.match(r"\d", match["nature"]):
            return None
        return {"role": "Java 后端", "city": "" if raw_region == "全国" else raw_region,
                "nature": "intern" if match["nature"].startswith("实习") else "campus",
                "preferSpringBoot": bool(match["pref"]),
                "primary": "Java 后端" if "后端" in match["role"] else "Java 开发"}
    return None


class SearchState(TypedDict, total=False):
    query: str
    kind: str
    intent: dict | None
    status: str
    message: str
    strict: list[dict]
    pending: list[dict]
    batches: list[dict]
    rounds: list[dict]


class ToolUnavailable(OSError):
    """A known lookup problem whose text is safe for a user."""


def _merge(before: list[dict], after: list[dict]) -> list[dict]:
    unique = {item["job"]["versionId"]: item for item in before + after}
    values = list(unique.values())
    values.sort(key=lambda item: item["job"]["versionId"])
    values.sort(key=lambda item: (item["preferenceMatch"], item["job"]["snapshotOn"]), reverse=True)
    return values


def run_search(query: str, kind: str, tool: Callable[[dict], dict]) -> dict:
    if kind not in {"simulated", "authorized"}:
        raise ValueError("请指定授权或模拟岗位库")

    def parse(state: SearchState) -> dict:
        intent = parse_intent(state["query"])
        if not intent:
            return {"status": "clarify", "intent": None,
                    "message": "请明确一个城市或全国、Java 后端/Java 开发、实习或校招。其他条件当前不支持，不会自动忽略。"}
        return {"intent": intent}

    def lookup(state: SearchState, expanded: bool) -> dict:
        intent = state["intent"]
        assert intent is not None
        terms = [term for term in ALIASES if term != intent["primary"]] if expanded else [intent["primary"]]
        payload = {"kind": state["kind"], "terms": terms,
                   **{key: intent[key] for key in ("city", "nature", "preferSpringBoot")}}
        if expanded:
            payload["expectedBatchIds"] = [batch["id"] for batch in state["batches"]]
        entry = {"number": len(state["rounds"]) + 1, "terms": terms, "status": "complete",
                 "reason": "严格匹配不足 3 条，换同义词检索" if expanded else "按目标关键词检索"}
        try:
            result = tool(payload)
        except OSError as ex:
            detail = str(ex) if isinstance(ex, ToolUnavailable) else "本地岗位库查询失败"
            return {"status": "partial" if expanded else "error",
                    "message": ("补搜未完成，保留首轮结果。" if expanded else "未完成搜索。") + detail,
                    "rounds": state["rounds"] + [{**entry, "status": "error", "error": detail}]}
        strict = _merge(state["strict"], result["strict"])
        keys = {row["job"]["versionId"] for row in strict}
        pending = [row for row in _merge(state["pending"], result["pending"]) if row["job"]["versionId"] not in keys]
        status = "no_data" if not result["available"] else "ok" if strict else "empty"
        message = {"no_data": "该岗位库还没有导入数据", "empty": "当前岗位库未找到严格匹配的岗位", "ok": ""}[status]
        return {"status": status, "message": message, "strict": strict, "pending": pending, "batches": result["batches"],
                "rounds": state["rounds"] + [{**entry, "strictCount": len(result["strict"]),
                                               "addedStrict": len(strict) - len(state["strict"])}]}

    graph = StateGraph(SearchState)
    graph.add_node("parse", parse)
    graph.add_node("first", lambda state: lookup(state, False))
    graph.add_node("expand", lambda state: lookup(state, True))
    graph.add_edge(START, "parse")
    graph.add_conditional_edges("parse", lambda s: "first" if s["intent"] else END, ["first", END])
    graph.add_conditional_edges("first", lambda s: "expand" if s["status"] in {"ok", "empty"} and len(s["strict"]) < THRESHOLD else END, ["expand", END])
    graph.add_edge("expand", END)
    return graph.compile().invoke({"query": query, "kind": kind, "strict": [], "pending": [], "batches": [], "rounds": []})
