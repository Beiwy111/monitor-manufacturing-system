import hashlib
import json
import uuid
from unittest.mock import Mock, MagicMock

from fastapi.testclient import TestClient
from qdrant_client import QdrantClient, models

from mes_knowledge.api import create_app
from mes_knowledge.ingestion.jobs import IngestionJobs
from mes_knowledge.ingestion.indexes import PrivateIndexes, COLLECTION


KEY = 'private-chat-test-credential-123456'
AUTH = {'Authorization': 'Bearer ' + KEY, 'X-Knowledge-Owner':'1'}
BASE = '/internal/ingestion'


def setup_library(tmp_path):
    embedding = Mock(dimension=3)
    embedding.query.return_value = [1., 0., 0.]
    graph = MagicMock()
    graph.session.return_value.__enter__.return_value.run.return_value.data.return_value = []
    indexes = PrivateIndexes(QdrantClient(':memory:'), graph)
    jobs = IngestionJobs(tmp_path, embedding, indexes)
    original = b'Pump A-17 requires Filter B-42. Filter B-42 uses Valve C-55.'
    job = jobs.enqueue('private-guide.txt', original)['id']
    chunks = [{'id':str(uuid.uuid4()),'location':'section:'+str(i+1),'text':text,'metadata':{}}
              for i,text in enumerate(['Pump A-17 requires Filter B-42.', 'Filter B-42 uses Valve C-55.'])]
    indexes.vectorize(job, 'private-guide.txt', chunks, [[1.,0.,0.],[0.,1.,0.]], 3)
    with jobs.connect() as db:
        state = jobs.get(job)
        state.update(status='completed', updatedAt='generation-one')
        db.execute('UPDATE jobs SET status=?,state=?,details=? WHERE id=?', ('completed',json.dumps(state),json.dumps({'chunks':chunks}),job))
    http = TestClient(create_app(Mock(), 'public-test-secret-123456789012', ingestion=jobs, ingestion_key=KEY))
    return http, jobs, indexes, graph, job, chunks


def test_chat_query_auth_vector_provenance_and_reparse_revocation(tmp_path):
    http,jobs,indexes,graph,job,chunks = setup_library(tmp_path)
    body={'query':'Pump A-17','mode':'vector','top_k':2}
    assert http.post(BASE+'/query',json=body).status_code == 401
    response=http.post(BASE+'/query',json=body,headers=AUTH)
    assert response.status_code == 200
    bundle=response.json()
    assert bundle['scope']=='USER_UPLOADS' and bundle['graph_status']=='NOT_REQUESTED'
    assert len(bundle['hits'])==2 and not bundle['graph_paths']
    hit=bundle['hits'][0]
    assert hit['title']=='private-guide.txt' and hit['location']=='section:1'
    assert hit['authority_type']=='PRIVATE_UPLOAD' and 'source_url' not in hit
    assert hit['document_version']==hashlib.sha256(jobs.source(job)[1]).hexdigest()
    evidence=[{k:hit[k] for k in ('evidence_ref','index_revision')}]
    assert http.post(BASE+'/validate',headers=AUTH,json={'evidence':evidence}).json()=={'valid':True}
    jobs.retry(job)
    assert http.post(BASE+'/validate',headers=AUTH,json={'evidence':evidence}).json()=={'valid':False}
    assert http.post(BASE+'/query',headers=AUTH,json=body).json()['hits']==[]
    graph.session.assert_not_called()


def test_graph_expands_to_non_seed_chunk_and_checks_literal_same_job_source(tmp_path):
    http,jobs,indexes,graph,job,chunks=setup_library(tmp_path)
    a,b=str(uuid.uuid4()),str(uuid.uuid4())
    graph.session.return_value.__enter__.return_value.run.return_value.data.return_value=[
        dict(jobId=job,source=a,source_name='Filter B-42',target=b,target_name='Valve C-55',
             type='uses',quote=chunks[1]['text'],chunkId=chunks[1]['id'],extractionMethod='rule-candidate'),
        dict(jobId='f'*32,source=a,source_name='secret',target=b,target_name='secret',
             type='uses',quote='hidden',chunkId=chunks[1]['id'],extractionMethod='rule-candidate')]
    bundle=http.post(BASE+'/query',headers=AUTH,json={'query':'Pump A-17 relationship','mode':'graph_assisted','top_k':2}).json()
    assert bundle['mode_used']=='graph_assisted'
    assert len(bundle['graph_paths'])==1
    path=bundle['graph_paths'][0]
    hit=next(h for h in bundle['hits'] if h['chunk_id']==chunks[1]['id'])
    assert hit['retrieval_source']=='graph' and path['evidence_refs']==[hit['evidence_ref']]
    assert path['review_status']=='UNREVIEWED' and path['quote'] in hit['text']
    assert 'hidden' not in json.dumps(bundle)
    jobs.delete(job,True)
    assert http.post(BASE+'/validate',headers=AUTH,json={'evidence':[{'evidence_ref':hit['evidence_ref'],'index_revision':hit['index_revision']}]}).json()=={'valid':False}


def test_graph_outage_keeps_vector_evidence_and_rejects_role_injection(tmp_path):
    http,jobs,indexes,graph,job,chunks=setup_library(tmp_path)
    graph.session.side_effect=RuntimeError('do-not-disclose-internal-key')
    body={'query':'Pump','mode':'graph_assisted','top_k':2}
    response=http.post(BASE+'/query',headers=AUTH,json=body)
    assert response.status_code==200
    result=response.json()
    assert result['hits'] and result['mode_used']=='vector'
    assert result['graph_status']=='UNAVAILABLE_OR_STALE' and result['graph_paths']==[]
    assert 'do-not-disclose' not in response.text
    for extra in ({'role':'ADMIN'},{'mode':'cypher'},{'top_k':50}):
        assert http.post(BASE+'/query',headers=AUTH,json={**body,**extra}).status_code==422


def test_explicit_filename_narrows_scope_and_missing_file_never_falls_back(tmp_path):
    http,jobs,indexes,graph,job,chunks=setup_library(tmp_path)
    other=jobs.enqueue('other-guide.txt',b'Unrelated private source')['id']
    chunk={'id':str(uuid.uuid4()),'location':'section:1','text':'Unrelated private source','metadata':{}}
    indexes.vectorize(other,'other-guide.txt',[chunk],[[1.,0.,0.]],3)
    with jobs.connect() as db:
        state=jobs.get(other);state.update(status='completed',updatedAt='generation-one')
        db.execute('UPDATE jobs SET status=?,state=?,details=? WHERE id=?',('completed',json.dumps(state),json.dumps({'chunks':[chunk]}),other))
    body={'query':'我上传的 private-guide.txt 记载了什么','mode':'vector','top_k':4}
    hits=http.post(BASE+'/query',headers=AUTH,json=body).json()['hits']
    assert hits and {h['document_id'] for h in hits}=={job}
    body['query']='我上传的 absent-file.txt 记载了什么'
    assert http.post(BASE+'/query',headers=AUTH,json=body).json()['hits']==[]


def test_graph_budget_prioritizes_described_relationships_over_co_mentions(tmp_path):
    http,jobs,indexes,graph,job,chunks=setup_library(tmp_path)
    noise=[dict(jobId=job,source=str(uuid.uuid4()),source_name='Pump A-17',target=str(uuid.uuid4()),
                target_name='Filter B-42',type='CO_OCCURS',quote=chunks[0]['text'],chunkId=chunks[0]['id']) for _ in range(8)]
    relation=dict(jobId=job,source=str(uuid.uuid4()),source_name='Filter B-42',target=str(uuid.uuid4()),
                  target_name='Valve C-55',type='uses',quote=chunks[1]['text'],chunkId=chunks[1]['id'])
    graph.session.return_value.__enter__.return_value.run.return_value.data.return_value=noise+[relation]
    bundle=http.post(BASE+'/query',headers=AUTH,json={'query':'Pump A-17 relationship','mode':'graph_assisted','top_k':2}).json()
    assert any(path['object_name']=='Valve C-55' for path in bundle['graph_paths'])
