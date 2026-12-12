"""Run against the local Vite URL using an empty/isolated M1 database (writes only demo data)."""
import os
from datetime import datetime
from pathlib import Path
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

import httpx

HOST = "http://127.0.0.1:" + os.getenv("CAREER_WEB_PORT", "5173")
ROOT = Path(__file__).resolve().parents[1]
try:
    TODAY = datetime.now(ZoneInfo("Asia/Shanghai")).date().isoformat()
except ZoneInfoNotFoundError:
    from datetime import timedelta, timezone
    TODAY = datetime.now(timezone(timedelta(hours=8))).date().isoformat()


def check(client, method, route, **kwargs):
    response = client.request(method, route, **kwargs)
    if not response.is_success:
        raise AssertionError(f"{method} {route}: {response.status_code} {response.text[:300]}")
    return response


with httpx.Client(base_url=HOST, headers={"X-Career-Local": "1"}, timeout=20, trust_env=False) as client:
    assert "求职工作台" in check(client, "GET", "/").text
    data = check(client, "GET", "/jobs-demo.csv").content
    assert data == (ROOT / "samples" / "jobs-demo.csv").read_bytes()
    def upload():
        return check(client, "POST", "/api/imports",
            files={"file": ("jobs-demo.csv", data, "text/csv")},
            data={"kind": "simulated", "sourceKey": "career-demo", "snapshotOn": TODAY}).json()
    def search(text, kind="simulated"):
        return check(client, "POST", "/api/search", json={"query": text, "kind": kind}).json()
    first, second = upload(), upload()
    assert first["rows"] == 9 and second["batchId"] == first["batchId"] and second["replay"]
    no_data = search("全国 Java 后端实习", "authorized")
    assert no_data["status"] == "no_data"
    national = search("全国 Java 后端实习，优先 Spring Boot")
    assert national["status"] == "ok" and len(national["rounds"]) == 2
    assert [step["addedStrict"] for step in national["rounds"]] == [1, 2]
    rows = [hit["job"]["row"]["externalId"] for hit in national["strict"]]
    assert rows == ["js-002", "js-001", "js-003"]
    assert [hit["job"]["row"]["externalId"] for hit in national["pending"]] == ["js-009"]
    campus = search("杭州 Java 开发校招")
    assert campus["status"] == "ok"
    assert [hit["job"]["row"]["externalId"] for hit in campus["strict"]] == ["js-004"]
    assert set(hit["job"]["row"]["externalId"] for hit in campus["pending"]) == {"js-003", "js-006", "js-007"}
    assert search("上海 Java 开发校招")['status'] == 'empty'
    assert search("杭州 Java 后端实习，不要外包")['status'] == 'clarify'
    lead = next(hit for hit in national["strict"] if hit["job"]["row"]["externalId"] == "js-003")
    assert not lead["hasAnalyzableJd"]
    chosen = check(client, "POST", "/api/saved", json={"versionId": lead["job"]["versionId"], "batchId": lead["job"]["batchId"]}).json()
    supplemented = check(client, "PUT", f"/api/saved/{chosen['id']}/jd",
                         json={"responsibilities":"", "requirements":"熟悉 Java 和 MySQL（演示补录）"}).json()
    assert supplemented["hasAnalyzableJd"] and not supplemented["job"]["row"]["requirements"]
    assert supplemented["userRequirements"] == "熟悉 Java 和 MySQL（演示补录）"
    cleared = check(client, "PUT", f"/api/saved/{chosen['id']}/jd", json={"responsibilities":"", "requirements":""}).json()
    assert not cleared["userRequirements"] and not cleared["hasAnalyzableJd"]
    assert cleared["job"] == supplemented["job"]
    check(client, "PUT", f"/api/saved/{chosen['id']}/jd", json={"responsibilities":"", "requirements":"重新补录后测试取消收藏"})
    records = check(client, "GET", "/api/saved").json()
    assert any(row["id"] == chosen["id"] and row["hasAnalyzableJd"] for row in records)
    saved_url = f"/api/saved/{chosen['id']}"
    denied = httpx.delete(HOST + saved_url, timeout=5, trust_env=False)
    assert denied.status_code == 400
    assert any(row["id"] == chosen["id"] for row in check(client, "GET", "/api/saved").json())
    assert check(client, "DELETE", saved_url).status_code == 204
    assert check(client, "DELETE", saved_url).status_code == 204
    assert all(row["id"] != chosen["id"] for row in check(client, "GET", "/api/saved").json())
    assert lead in search("全国 Java 后端实习，优先 Spring Boot")["strict"]
    restored = check(client, "POST", "/api/saved", json={"versionId": lead["job"]["versionId"], "batchId": lead["job"]["batchId"]}).json()
    assert restored["id"] != chosen["id"] and not restored["userRequirements"]
    assert check(client, "DELETE", f"/api/saved/{restored['id']}").status_code == 204
    print(f"M1 smoke passed through Vite: {first['rows']} simulated rows; strict additions 1+2; Hangzhou campus js-004 only; save, supplement, unsave and re-save; catalog preserved")
