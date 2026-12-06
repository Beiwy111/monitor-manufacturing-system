import base64
import hmac
from typing import Annotated, Literal
from urllib.parse import quote

from fastapi import APIRouter, Depends, Header, HTTPException, Response
from pydantic import BaseModel, ConfigDict, Field

from .jobs import Conflict
from .parsing import DocumentError, MAX_BYTES
from . import chat


class ChatQuery(BaseModel):
    model_config = ConfigDict(extra='forbid', str_strip_whitespace=True)
    query: str = Field(min_length=1, max_length=2000)
    mode: Literal['vector', 'graph_assisted'] = 'vector'
    top_k: int = Field(default=4, ge=1, le=4)


class EvidenceVersion(BaseModel):
    model_config = ConfigDict(extra='forbid')
    evidence_ref: str = Field(min_length=1, max_length=200)
    index_revision: str = Field(min_length=1, max_length=100)


class ValidateEvidence(BaseModel):
    model_config = ConfigDict(extra='forbid')
    evidence: list[EvidenceVersion] = Field(max_length=8)


class Upload(BaseModel):
    model_config = ConfigDict(extra='forbid')
    filename: str = Field(min_length=1, max_length=200)
    content_base64: str = Field(min_length=1, max_length=4 * ((MAX_BYTES + 2) // 3))


class Search(BaseModel):
    model_config = ConfigDict(extra='forbid', str_strip_whitespace=True)
    query: str = Field(min_length=1, max_length=2000)
    jobId: str | None = Field(default=None, pattern=r'^[0-9a-f]{32}$')
    top_k: int = Field(default=5, ge=1, le=20)


def private_router(jobs, key):
    def authorize(authorization: Annotated[str | None, Header()] = None,
                  x_knowledge_owner: Annotated[str | None, Header()] = None):
        if not key or not authorization or not hmac.compare_digest(authorization.encode(), ('Bearer ' + key).encode()):
            raise HTTPException(401, 'Authentication required')
        if jobs is None:
            raise HTTPException(503, '私有知识入库服务未配置')
        if not x_knowledge_owner or not x_knowledge_owner.isascii() or not x_knowledge_owner.isdigit() or not 0 < int(x_knowledge_owner) < 2**63:
            raise HTTPException(422, 'Authenticated owner required')
        return int(x_knowledge_owner)

    def scoped(owner=Depends(authorize)):
        return jobs.scoped(owner)

    router = APIRouter(prefix='/internal/ingestion', dependencies=[Depends(authorize)])

    def call(operation, *args):
        try:
            return operation(*args)
        except LookupError:
            raise HTTPException(404, '资料不存在') from None
        except Conflict as exc:
            raise HTTPException(409, str(exc)) from None
        except DocumentError as exc:
            raise HTTPException(422, str(exc)) from None
        except Exception:
            raise HTTPException(503, '私有知识服务暂时不可用') from None

    @router.post('/query')
    def query(request: ChatQuery, actor=Depends(scoped)):
        return call(chat.query, actor, request.query, request.mode, request.top_k)

    @router.post('/validate')
    def validate(request: ValidateEvidence, actor=Depends(scoped)):
        return call(chat.validate, actor, [item.model_dump() for item in request.evidence])

    @router.get('/library')
    def library(actor=Depends(scoped)):
        return call(actor.library)

    @router.post('/jobs', status_code=202)
    def upload(request: Upload, actor=Depends(scoped)):
        try:
            data = base64.b64decode(request.content_base64, validate=True)
        except ValueError:
            raise HTTPException(422, '文件编码无效') from None
        return call(actor.enqueue, request.filename, data)

    @router.get('/jobs')
    def list_jobs(actor=Depends(scoped)):
        return {'jobs': call(actor.list)}

    @router.get('/jobs/{job_id}')
    def detail(job_id: str, actor=Depends(scoped)):
        return call(actor.get, job_id)

    @router.get('/jobs/{job_id}/source')
    def source(job_id: str, actor=Depends(scoped)):
        name, content = call(actor.source, job_id)
        return Response(content=content, media_type='application/octet-stream',
                        headers={'Content-Disposition': "attachment; filename*=UTF-8''" + quote(name, safe=''),
                                 'Cache-Control': 'no-store', 'X-Content-Type-Options': 'nosniff'})

    @router.post('/jobs/{job_id}/retry', status_code=202)
    def retry(job_id: str, actor=Depends(scoped)):
        return call(actor.retry, job_id)

    @router.delete('/jobs/{job_id}')
    def delete(job_id: str, actor=Depends(scoped)):
        return call(actor.delete, job_id)

    @router.delete('/jobs/{job_id}/document')
    def delete_published_document(job_id: str, actor=Depends(scoped)):
        return call(actor.delete, job_id, True)

    @router.post('/search')
    def search(request: Search, actor=Depends(scoped)):
        return call(actor.search, request.query, request.jobId, request.top_k)

    return router
