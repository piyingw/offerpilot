import os
import hmac
import re
from pathlib import Path
from typing import Literal
from threading import Lock
from uuid import UUID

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

from .m3_question import InterviewQuestionRequest, ask_next
from .m3_review import ReviewEngine, ReviewInput, TaskTitle, Dimension, review_branch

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

@app.post('/m3/question', dependencies=[Depends(require_local_model_caller)])
def interview_question(request: InterviewQuestionRequest, model=Depends(model_client)):
    try:
        question = ask_next(request, model)
        return {**question, 'modelMode': model.model_mode, 'modelId': model.model_id}
    except ModelError as exc:
        raise HTTPException(exc.code, str(exc)) from None
    except OutputRejected as exc:
        raise HTTPException(502, str(exc)) from None

class ReviewRequest(Strict):
    snapshot: ReviewInput
    allowProvider: bool


class ReviewDecision(Strict):
    selected: dict[Dimension,TaskTitle] = Field(max_length=3)


_review_locks = [Lock() for _ in range(64)]


def review_db():
    return Path(os.getenv('CAREER_REVIEW_DB') or Path(__file__).resolve().parents[2] / '.m3-runtime' / 'review.sqlite')


def review_evaluator(model=Depends(model_client)):
    def factory(_engine, snapshot):
        provider = model if snapshot.mode == 'deepseek' else None
        return (lambda dimension: review_branch(dimension,snapshot,provider),
                provider.model_id if provider else 'practice-review-v1')
    return factory


def on_review(run_id, fn):
    lock = _review_locks[run_id.int % len(_review_locks)]
    if not lock.acquire(blocking=False):
        raise HTTPException(503,'该复盘正在处理，请稍后重试。')
    try:
        with ReviewEngine(review_db(),str(run_id)) as engine:
            return fn(engine)
    except ValueError:
        raise HTTPException(502,'复盘版本或确认状态不匹配。') from None
    except Exception:
        raise HTTPException(503,'本地复盘检查点暂不可用。') from None
    finally:
        lock.release()


@app.post('/m3/review/{run_id}/run', dependencies=[Depends(require_local_model_caller)])
def run_review(run_id: UUID, request: ReviewRequest, evaluator=Depends(review_evaluator)):
    if request.snapshot.mode == 'deepseek' and not request.allowProvider:
        raise HTTPException(403,'未确认本场复盘资料外发。')
    def execute(engine):
        evaluate, model_id = evaluator(engine,request.snapshot)
        return engine.run(request.snapshot,evaluate,evaluator_id=model_id)
    return on_review(run_id,execute)


@app.post('/m3/review/{run_id}/decide', dependencies=[Depends(require_local_model_caller)])
def decide_review(run_id: UUID, request: ReviewDecision):
    return on_review(run_id,lambda engine: engine.decide(request.selected))


@app.post('/m3/review/{run_id}/status', dependencies=[Depends(require_local_model_caller)])
def review_status(run_id: UUID):
    # Read-only snapshot; does not wait on the long-running graph invocation.
    try:
        with ReviewEngine(review_db(),str(run_id)) as engine:
            out=engine.status()
            return {'state':out['state'],'done':out['done']}
    except Exception:
        raise HTTPException(503,'本地复盘进度暂不可读。') from None


@app.post('/m3/review/{run_id}/purge', dependencies=[Depends(require_local_model_caller)])
def purge_review(run_id: UUID):
    def remove(engine):
        engine.purge()
        return {'removed':True}
    return on_review(run_id,remove)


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
