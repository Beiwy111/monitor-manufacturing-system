"""Check legacy write boundaries and durable tasks across an audit JVM restart."""
import argparse
import concurrent.futures
import csv
import importlib.util
import json
from pathlib import Path
import subprocess
import time
import urllib.request

HERE=Path(__file__).resolve().parent


def module(filename,name):
    spec=importlib.util.spec_from_file_location(name,HERE/filename)
    result=importlib.util.module_from_spec(spec);spec.loader.exec_module(result);return result


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--config',type=Path,required=True);p.add_argument('--accounts',type=Path,required=True)
    p.add_argument('--flow',type=Path,action='append',required=True)
    p.add_argument('--legacy-json',type=Path,required=True)
    p.add_argument('--output',type=Path,required=True)
    p.add_argument('--phase',choices=['prepare','verify'],required=True)
    args=p.parse_args();config=json.loads(args.config.read_text(encoding='utf-8-sig'))
    db=module('core-runtime-migration.py','migration').connect_audit(config)
    guard=module('core-performance-baseline.py','performance');guard.validate_http_target(config)
    accounts={r['username']:r for r in csv.DictReader(args.accounts.open(encoding='utf-8-sig'))}
    flows=[json.loads(f.read_text(encoding='utf-8')) for f in args.flow]
    assert all(f['success'] and f['pausedBeforeInbound'] for f in flows)
    legacy=json.loads(args.legacy_json.read_text(encoding='utf-8-sig'))
    tokens={};result={'phase':args.phase,'requests':[]}

    def request(user,path,body=None,method=None):
        if user and user not in tokens and path!='/auth/login':
            login=request(user,'/auth/login',{'username':user,'password':accounts.get(user,accounts['admin'])['password']})
            assert login['code']==200;tokens[user]=login['data']['token']
        headers={'Content-Type':'application/json'}
        if user in tokens:headers['Authorization']='Bearer '+tokens[user]
        req=urllib.request.Request('http://127.0.0.1:28088'+path,headers=headers,method=method,
            data=json.dumps(body,ensure_ascii=False).encode() if body is not None else None)
        start=time.perf_counter()
        with urllib.request.urlopen(req,timeout=120) as response:data=json.load(response)
        result['requests'].append({'path':path,'user':user,'code':data.get('code'),'ms':round((time.perf_counter()-start)*1000,2)})
        return data

    def document():
        db.rollback()
        with db.cursor() as q:q.execute("SELECT state_json FROM mes_core_runtime_state WHERE state_key='core'");return json.loads(q.fetchone()[0])
    def legacy_preserved(state):
        tasks={t['id']:t for t in state['inboundTasks']}
        for old in legacy['inboundTasks']:assert tasks[old['id']]==old, 'Imported legacy task changed'
    try:
        state=document();legacy_preserved(state)
        if args.phase=='prepare':
            # All old raw writes, including historical GET writers, must leave every table unchanged.
            request('admin','/auth/login',{'username':'admin','password':accounts['admin']['password']})
            before=guard.db_fingerprint(db)
            paths=['/production/'+entity+'/'+verb for entity in ['plan','planItem','workOrder','dispatch','report','progress'] for verb in ['insert','update','delete']]
            paths+=['/material/'+entity+'/'+verb for entity in ['inventory','transaction'] for verb in ['insert','update','delete']]
            paths+=['/quality/'+entity+'/'+verb for entity in ['inspection','nonconforming'] for verb in ['insert','update','delete']]
            for path in paths:
                for method in ['GET','POST']:
                    assert request('admin',path,{} if method=='POST' else None,method)['code']==409,path
            assert request(None,'/mes/action',{'action':'createDispatch','roleKey':'admin'})['code']==401
            assert request('li_operator','/mes/action',{'action':'createDispatch','operator':'admin','roleKey':'manager','payload':{}})['code']==403
            assert request('zhou_warehouse','/quality/inspection/pass',{'inspectionId':1,'operator':'admin'})['code']==403
            assert request('admin','/mes/admin/release-occupancy',{})['code']==409
            after=guard.db_fingerprint(db);assert before==after
            result['legacyWriteAttempts']=len(paths)*2;result['boundaryDatabaseUnchanged']=True
            redis_cli=r'C:/Program Files/Redis-7.4.0-Windows-x64-msys2-with-Service/redis-cli.exe'
            info=subprocess.check_output([redis_cli,'-p','26379','INFO','server']).decode()
            assert 'tcp_port:26379' in info and 'computer-training-backup/' in info.replace('\\','/')
            # A deliberately wrong cache document and then an absent key cannot replace durable tasks.
            subprocess.run([redis_cli,'-p','26379','-x','SET','mes:runtime:state'],input=b'{"inboundTasks":[],"issueTasks":[]}',check=True,stdout=subprocess.PIPE)
            subprocess.run([redis_cli,'-p','26379','DEL','mes:runtime:state'],check=True,stdout=subprocess.PIPE)
            assert document()==state
            result['auditCacheKeyDeleted']=True;result['durableStateUnchanged']=True
        else:
            snapshot=request('zhou_warehouse','/mes/snapshot')['data']
            tasks={t['id']:t for t in snapshot['inboundTasks']}
            pending=[f['pendingInboundTask'] for f in flows]
            for expected in pending:
                assert tasks[expected['id']]==expected, 'Pending ID/quantity/source changed after restart'
            slots=request('zhou_warehouse','/warehouse/slots/available?category=FINISHED')['data']
            assert len(slots)>=len(pending)
            # Pre-login before starting concurrent requests; no shared token initialization race.
            tokens['zhou_warehouse']
            def confirm(index):
                return request('zhou_warehouse','/mes/action',{'action':'confirmInbound','operator':'forged_name','roleKey':'admin',
                    'payload':{'taskId':pending[index]['id'],'slotCode':slots[index]['slotCode']}})
            with concurrent.futures.ThreadPoolExecutor(max_workers=len(pending)) as pool:
                outcomes=list(pool.map(confirm,range(len(pending))))
            assert all(o['code']==200 for o in outcomes),[(o.get('code'),o.get('msg')) for o in outcomes]
            db.rollback()
            with db.cursor() as q:
                for flow in flows:
                    q.execute("SELECT t.quantity,u.username FROM inventory_transaction t JOIN `user` u ON u.user_id=t.handled_by JOIN quality_inspection qi ON t.transaction_no=CONCAT('ITQI',qi.inspection_id) WHERE qi.inspection_no=%s",(flow['inspection'],))
                    receipts=q.fetchall();assert len(receipts)==1 and receipts[0][0]==10 and receipts[0][1]=='zhou_warehouse'
            final=document();legacy_preserved(final)
            result['restartPreservedPendingTasks']=len(pending)
            result['independentInspectionInboundsSucceeded']=len(outcomes)
            result['receiptQuantityAndTrustedHandlerVerified']=True
        result['legacyTasksPreserved']=len(legacy['inboundTasks']);result['success']=True
    except Exception as error:
        result['success']=False;result['error']=str(error)
    finally:
        db.close();args.output.parent.mkdir(parents=True,exist_ok=True)
        args.output.write_text(json.dumps(result,ensure_ascii=False,indent=2),encoding='utf-8')
    print(json.dumps({k:v for k,v in result.items() if k!='requests'},ensure_ascii=False))
    return 0 if result['success'] else 1


if __name__=='__main__':raise SystemExit(main())
