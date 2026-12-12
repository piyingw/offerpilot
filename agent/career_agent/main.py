import os
import hmac
import re
from pathlib import Path
from typing import Literal

from fastapi import Depends, FastAPI, Header, HTTPException, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
import httpx
from pydantic import BaseModel, Field

from .workflow import ToolUnavailable, run_search

from .m2_gap import analyze
from .m2_material import choose
from .m2_model import DeepSeek, ModelError
from .m2_schemas import Inputs, Kind, OutputRejected, Strict

app = FastAPI(title="OfferPilot Agent", docs_url=None, redoc_url=None, openapi_url=None)


@app.exception_handler(RequestValidationError)
async def bad_input(_request: Request, _error: RequestValidationError):
    return JSONResponse(status_code=422, content={'detail':'模型请求格式错误；未发送资料。'})


class GapRequest(Strict):
    inputs: Inputs
    allowProvider: Literal[True]


class MaterialRequest(GapRequest):
    kind: Kind


def model_client():
    return DeepSeek()


def require_local_model_caller(x_career_agent_token: str | None = Header(default=None)):
    default = Path(__file__).resolve().parents[2] / '.secrets' / 'agent-internal-token.txt'
    path = Path(os.getenv('CAREER_AGENT_AUTH_FILE') or default)
    try:
        with path.open(encoding='ascii') as file:
            expected = file.read(129).strip()
    except (OSError, UnicodeError):
        expected = ''
    pattern = r'[A-Za-z0-9_-]{43}'
    if (not re.fullmatch(pattern, expected) or not re.fullmatch(pattern, x_career_agent_token or '')
            or not hmac.compare_digest(expected, x_career_agent_token)):
        raise HTTPException(403, '本地 Agent 调用身份未通过；未发送资料。')


@app.post('/m2/gap', dependencies=[Depends(require_local_model_caller)])
def gap(request: GapRequest, model=Depends(model_client)):
    try:
        items=analyze(request.inputs, model)
        return {'items':items, 'modelMode':model.model_mode, 'modelId':model.model_id}
    except ModelError as exc:
        raise HTTPException(exc.code,str(exc)) from None
    except OutputRejected as exc:
        raise HTTPException(502,str(exc)) from None


@app.post('/m2/material', dependencies=[Depends(require_local_model_caller)])
def material(request: MaterialRequest, model=Depends(model_client)):
    try:
        selection=choose(request.inputs, request.kind, model)
        return {**selection.model_dump(), 'modelMode':model.model_mode, 'modelId':model.model_id}
    except ModelError as exc:
        raise HTTPException(exc.code,str(exc)) from None
    except OutputRejected as exc:
        raise HTTPException(502,str(exc)) from None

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
