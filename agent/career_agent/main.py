import os
from typing import Literal

from fastapi import FastAPI
import httpx
from pydantic import BaseModel, Field

from .workflow import ToolUnavailable, run_search

app = FastAPI(title="Career Workbench M1 Agent", docs_url=None, redoc_url=None)
BACKEND = os.getenv("CAREER_BACKEND_URL", "http://127.0.0.1:8080").rstrip("/")


class SearchRequest(BaseModel):
    query: str = Field(min_length=1, max_length=200)
    kind: Literal["authorized", "simulated"]


@app.get("/health")
def health():
    return {"status": "ok"}


@app.post("/search")
def search(request: SearchRequest):
    with httpx.Client(timeout=5, trust_env=False) as client:
        def query(payload: dict) -> dict:
            try:
                response = client.post(f"{BACKEND}/internal/jobs/query", json=payload)
                if response.status_code == 400 and "expectedBatchIds" in payload:
                    raise ToolUnavailable("岗位快照可能已变化，请重新搜索")
                response.raise_for_status()
                return response.json()
            except (httpx.HTTPError, ValueError) as ex:
                raise ToolUnavailable("本地岗位库查询失败") from ex
        return run_search(request.query, request.kind, query)
