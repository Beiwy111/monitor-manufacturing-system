"""Maintenance publisher using the existing validator, immutable generations and graph store.

The graph must be the dedicated local training DB and explicitly in maintenance.
No production Cypher endpoint, automatic backfill, event sync or SQL writes are involved.
"""
import argparse,csv,json,sys,datetime
from pathlib import Path
import requests
ROOT=Path(__file__).resolve().parents[2]
sys.path.insert(0,str(ROOT/'backend/assistant/rag/src'))
from mes_knowledge.graph.business import sync_business
from mes_knowledge.graph.business_store import BusinessGraphStore

def main():
    p=argparse.ArgumentParser();p.add_argument('--stage',type=Path,required=True);p.add_argument('--order-id',type=int,required=True);p.add_argument('--accounts',type=Path,required=True);p.add_argument('--label',choices=['initial','updated','rebuild'],required=True);a=p.parse_args()
    c=json.loads((a.stage/'stack-private.json').read_text());assert c['project']=='mes-training-20261130' and c['database']=='mes_training'
    password=next(r['password'] for r in csv.DictReader(a.accounts.open(encoding='utf-8-sig')) if r['username']=='admin')
    login=requests.post('http://127.0.0.1:28090/api/auth/login',json={'username':'admin','password':password},timeout=10).json();assert login['code']==200
    response=requests.get(f'http://127.0.0.1:28090/api/training/graph/export/{a.order_id}',headers={'Authorization':'Bearer '+login['data']['token']},timeout=15).json();assert response['code']==200,response.get('message')
    packet=response['data'];store=BusinessGraphStore('bolt://127.0.0.1:27687','neo4j',c['neo4jPassword'])
    try:
        assert not store.readonly(),'Switch only the training Neo4j to graph-maintenance.yaml before publishing'
        directory=a.stage/'graph';directory.mkdir(exist_ok=True)
        receipt=sync_business(directory,store,packet['export'],str(a.order_id),synthetic=False)
        with store.driver.session(database='neo4j') as session:
            session.run('MATCH (g:GraphRelease {id:$g,status:"READY",scope_order_id:$order,domain:"business_reference"}) SET g.training_project=$project,g.training_source_hash=$hash,g.training_published_at=$time',g=receipt['graph_snapshot_id'],order=str(a.order_id),project=c['project'],hash=packet['fingerprint'],time=datetime.datetime.now(datetime.timezone.utc).isoformat()).consume()
        (a.stage/f'checks/task13-{a.label}-export.json').write_text(json.dumps(packet,ensure_ascii=False,indent=2),encoding='utf8')
        (a.stage/f'checks/task13-{a.label}-release.json').write_text(json.dumps(receipt,ensure_ascii=False,indent=2),encoding='utf8')
        print(json.dumps({'published':True,'generation':receipt['graph_snapshot_id'],'counts':receipt['counts'],'sqlSourceHash':packet['fingerprint'],'label':a.label}))
    finally:store.close()
if __name__=='__main__':main()
