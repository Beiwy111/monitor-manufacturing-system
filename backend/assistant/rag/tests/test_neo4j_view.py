from types import SimpleNamespace
import pytest
from mes_knowledge.neo4j_view import upload_ids, safe_properties, graph_response


def jobs_for(rows):
    return SimpleNamespace(list=lambda: rows)


def test_upload_scope_uses_only_owners_completed_jobs_and_rejects_foreign_id():
    actor = jobs_for([{'id':'owned','status':'completed'}, {'id':'pending','status':'running'}])
    assert upload_ids(actor, None) == ['owned']
    assert upload_ids(actor, 'owned') == ['owned']
    for identifier in ['foreign', 'pending']:
        with pytest.raises(LookupError): upload_ids(actor, identifier)


def test_property_allowlist_drops_secrets_and_bounds_text_without_losing_evidence_ids():
    result = safe_properties({'name':'Mura', 'password':'secret', 'api_key':'secret',
                              'text':'x'*9000, 'chunkId':'original-chunk', 'reviewStatus':'UNREVIEWED'})
    assert 'password' not in result and 'api_key' not in result
    assert len(result['text']) == 1500 and result['textTruncated'] is True
    assert result['chunkId'] == 'original-chunk'


def test_graph_response_keeps_real_ids_and_parallel_edges_filters_dangling_edges():
    nodes=[{'id':'n1','labels':['UploadEntity'],'properties':{'name':'A'}},
           {'id':'n2','labels':['UploadEntity'],'properties':{'name':'B'}}]
    edges=[{'id':'r1','source':'n1','target':'n2','type':'EVIDENCED_RELATION','properties':{'kind':'CO_OCCURS'}},
           {'id':'r2','source':'n1','target':'n2','type':'EVIDENCED_RELATION','properties':{'quote':'different evidence'}},
           {'id':'r3','source':'n1','target':'outside','type':'MENTIONED_IN','properties':{}}]
    view=graph_response('uploads',[],nodes,edges,{'nodes':3,'edges':3,'documents':0})
    assert [e['id'] for e in view['edges']] == ['r1','r2']
    assert view['truncated'] and view['source']=='neo4j'
    assert view['counts']['nodes']==3 and len(view['nodes'])==2


def test_empty_database_response_has_no_fabricated_nodes():
    view=graph_response('uploads',[],[],[],{'nodes':0,'edges':0,'documents':0})
    assert view['status']=='EMPTY' and not view['truncated']


def test_route_credentials_owner_and_scope_injection_are_checked_before_query():
    from fastapi.testclient import TestClient
    from unittest.mock import patch
    from mes_knowledge.api import create_app
    public, private = 'public-key-for-neo4j-view-test', 'private-key-for-neo4j-view-test'
    client=TestClient(create_app(SimpleNamespace(),public,ingestion_key=private))
    url='/internal/knowledge/neo4j'
    with patch('mes_knowledge.neo4j_view.Neo4jView.get') as read:
        assert client.get(url).status_code==401
        assert client.get(url,headers={'Authorization':'Bearer '+public}).status_code==401
        headers={'Authorization':'Bearer '+private,'X-Knowledge-Owner':'42'}
        for query in ['scope=uploads&cypher=MATCH','scope=uploads&owner=1','scope=all','document_id=../secret']:
            assert client.get(url+'?'+query,headers=headers).status_code==422
        # FastAPI resolves the final scope first: its credential check must still deny this.
        assert client.get(url+'?scope=uploads&scope=public',headers=headers).status_code==401
        assert client.get(url,headers={'Authorization':'Bearer '+private}).status_code==422
        read.assert_not_called()
        read.return_value=graph_response('uploads',[],[],[],{'nodes':0,'edges':0,'documents':0})
        assert client.get(url,headers=headers).status_code==200
        read.assert_called_once_with('uploads',None,42)
        read.side_effect=LookupError('private database details')
        response=client.get(url+'?document_id='+'a'*32,headers=headers)
        assert response.status_code==404 and 'private database details' not in response.text
        read.side_effect=RuntimeError('secret connection details')
        response=client.get(url,headers=headers)
        assert response.status_code==503 and 'secret' not in response.text
