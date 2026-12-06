import json
from test_upload_chat import setup_library, AUTH, BASE


def owner(user):
    return {**AUTH, 'X-Knowledge-Owner':str(user)}


def test_owner_required_and_all_private_routes_hide_foreign_jobs(tmp_path):
    http,jobs,indexes,graph,job,chunks=setup_library(tmp_path)
    assert http.get(BASE+'/jobs',headers={'Authorization':AUTH['Authorization']}).status_code==422
    assert len(http.get(BASE+'/jobs',headers=owner(1)).json()['jobs'])==1
    assert http.get(BASE+'/jobs',headers=owner(2)).json()['jobs']==[]
    for method,path in [('GET',''),('GET','/source'),('POST','/retry'),('DELETE',''),('DELETE','/document')]:
        assert http.request(method,BASE+'/jobs/'+job+path,headers=owner(2)).status_code==404
    assert http.post(BASE+'/search',headers=owner(2),json={'query':'Pump','jobId':job}).status_code==404
    query={'query':'Pump','mode':'graph_assisted','top_k':4}
    assert http.post(BASE+'/query',headers=owner(2),json=query).json()['hits']==[]
    hit=http.post(BASE+'/query',headers=owner(1),json=query).json()['hits'][0]
    assert hit['scope']=='USER_UPLOADS' and hit['owner_id']==1
    evidence=[{k:hit[k] for k in ('evidence_ref','index_revision')}]
    assert http.post(BASE+'/validate',headers=owner(2),json={'evidence':evidence}).json()=={'valid':False}
    assert http.get('/internal/knowledge/space?scope=uploads&job_id='+job,headers=owner(2)).status_code==404
    assert http.get(BASE+'/library',headers=owner(2)).json()['owner_id']==2
    assert jobs.get(job)['status']=='completed'


def test_owner_persists_across_retry_and_reopen(tmp_path):
    http,jobs,indexes,graph,job,chunks=setup_library(tmp_path)
    other=jobs.enqueue('user-two.txt',b'User two guide',owner_id=2)['id']
    with jobs.connect() as db:
        state=jobs.get(other);state['status']='failed'
        db.execute('UPDATE jobs SET status=?,state=? WHERE id=?',('failed',json.dumps(state),other))
    assert http.post(BASE+'/jobs/'+other+'/retry',headers=owner(2)).status_code==202
    assert http.get(BASE+'/jobs/'+other,headers=owner(1)).status_code==404
    assert {x['id'] for x in http.get(BASE+'/jobs',headers=owner(2)).json()['jobs']}=={other}
