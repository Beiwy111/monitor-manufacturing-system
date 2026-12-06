"""Real-container regressions for reviewed cache/Unicode/quality/notification boundaries."""
import argparse,csv,datetime,json,subprocess,sys,threading,time,uuid
from pathlib import Path
from decimal import Decimal
import requests,pymysql,websocket

def main():
    p=argparse.ArgumentParser();p.add_argument('--stage',type=Path,required=True);p.add_argument('--accounts',type=Path,required=True);a=p.parse_args();root=Path(__file__).resolve().parents[2];c=json.loads((a.stage/'stack-private.json').read_text());assert c['project']=='mes-training-20261130' and c['database']=='mes_training';password=next(x['password'] for x in csv.DictReader(a.accounts.open(encoding='utf-8-sig')) if x['username']=='admin');tokens={};report={'cases':[],'requests':[]};peers={};stop=threading.Event();marker=uuid.uuid4().hex[:8];operator='训练张操作员_'+marker;manager='训练张主管_'+marker
    db=pymysql.connect(host='127.0.0.1',port=23306,user='mes_training_app',password=c['appPassword'],database='mes_training',autocommit=True,cursorclass=pymysql.cursors.DictCursor);q=db.cursor()
    def rows(sql,args=()):q.execute(sql,args);return q.fetchall()
    def clone_user(source,name):
        row=rows('SELECT * FROM user WHERE username=%s',(source,))[0];row.pop('user_id');row['username']=name;row['real_name']=name;row['status']=1;row['employee_no']='RV'+uuid.uuid4().hex[:12].upper()
        # Use the same known clone-only test credential, without outputting its hash.
        row['password_hash']=rows("SELECT password_hash FROM user WHERE username='admin'")[0]['password_hash'];q.execute('INSERT INTO user ('+','.join('`'+k+'`' for k in row)+') VALUES ('+','.join(['%s']*len(row))+')',list(row.values()))
    def token(user):
        if user not in tokens:
            r=requests.post('http://127.0.0.1:28090/api/auth/login',json={'username':user,'password':password},timeout=15).json();assert r['code']==200,r;tokens[user]=r['data']['token']
        return tokens[user]
    def call(user,path,body=None,method=None,port=28090,retries=2):
        r=requests.request(method or ('POST' if body is not None else 'GET'),f'http://127.0.0.1:{port}'+('/api' if port==28090 else '')+path,json=body,headers={'Authorization':'Bearer '+token(user)},timeout=25);value=r.json();report['requests'].append({'path':path,'port':port,'code':value.get('code')})
        if value.get('code')==503 and body is None and retries>0 and path.startswith(('/training/inventory-reference','/training/work-order-trace')):
            time.sleep(.2);return call(user,path,port=port,retries=retries-1)
        assert value.get('code')==200,{'path':path,'code':value.get('code'),'message':value.get('message')};return value['data']
    def revision():return rows("SELECT revision FROM mes_reference_revision WHERE ref_key='production-reference'")[0]['revision']
    def snapshot():return call('li_planner','/production/process/snapshot',port=28089)
    def mutate(path,body=None,method=None):
        snapshot();before=revision();result=call('li_planner',path,body,method,28088);assert revision()==before+1;return result,snapshot()
    def receive(name,connection):
        while not stop.is_set():
            try:
                text=connection.recv()
                if not text:break
                event=json.loads(text)
                if event['type']=='ping':connection.send(json.dumps({'type':'pong'}))
                elif event['type']=='business.changed':peers[name]['events'].append(event)
            except websocket.WebSocketTimeoutException:pass
            except Exception:break
    def connect(name,user,port):
        connection=websocket.create_connection(f'ws://127.0.0.1:{port}/training/events',origin='http://127.0.0.1:28090',timeout=5);connection.send(json.dumps({'type':'authenticate','token':token(user)}));assert json.loads(connection.recv())['type']=='ready';connection.settimeout(.25);peers[name]={'socket':connection,'events':[]};threading.Thread(target=receive,args=(name,connection),daemon=True).start()
    def run_flow(*flags):
        result=subprocess.run([sys.executable,str(root/'tools/training/core-flow-audit.py'),'--config',str(a.stage/'stack-audit.json'),'--accounts',str(a.accounts),'--output',str(a.stage/'checks/review-core-chain.json'),'--http-port','28090',*flags],capture_output=True,timeout=120);assert result.returncode==0,result.stdout.decode(errors='replace')[-1000:];return json.loads((a.stage/'checks/review-core-chain.json').read_text(encoding='utf8'))
    try:
        clone_user('chen_qc',operator);clone_user('li_manager',manager)
        route,_=mutate('/production/process/routes',{'materialId':9,'routeCode':'REVIEW-'+marker,'routeName':'Review source','versionNo':'V1','status':1});rid=route['routeId']
        step,_=mutate('/production/process/steps',{'routeId':rid,'stepNo':20,'stepCode':'REVIEW-'+marker,'stepName':'Review step','standardWorkHours':1,'qualityRequired':0,'status':1});sid=step['stepId']
        route['routeName']='Review updated';_,view=mutate('/production/process/routes',route);assert next(x for x in view['routes'] if x['routeId']==rid)['routeName']=='Review updated'
        step['stepName']='Review updated step';_,view=mutate('/production/process/steps',step);assert next(x for x in view['steps'] if x['stepId']==sid)['stepName']=='Review updated step'
        _,view=mutate('/production/process/steps/reorder',{'routeId':rid,'stepIds':[sid]});assert next(x for x in view['steps'] if x['stepId']==sid)['stepNo']==10
        _,view=mutate('/production/process/steps/'+str(sid),method='DELETE');assert next(x for x in view['steps'] if x['stepId']==sid)['status']==0
        _,view=mutate('/production/process/routes/'+str(rid),method='DELETE');assert next(x for x in view['routes'] if x['routeId']==rid)['status']==0;report['cases'].append({'case':'all five actual process-maintenance methods invalidate warmed cross-node route/step caches, including save and disable','passed':True})
        assert call(manager,'/training/inventory-reference')['rows'];report['cases'].append({'case':'real RMI accepts an unchanged signed Unicode manager identity','passed':True})
        flow=run_flow('--pause-after-dispatch');dispatch=flow['dispatches'][0]['id'];deadline=time.monotonic()+15
        event_id=str(uuid.uuid4());event={'eventId':event_id,'eventType':'system.notification','aggregateId':'REVIEW-'+marker,'schemaVersion':1,'traceId':uuid.uuid4().hex,'occurredAt':datetime.datetime.now(datetime.timezone.utc).isoformat().replace('+00:00','Z'),'recipients':[{'role':'QC','username':operator}],'data':{'title':'Unicode contract fixture','content':'Synthetic recipient contract acceptance; no production action','targetPath':'/quality/fp/inspection','kind':'system','level':'HIGH','businessType':'REVIEW_UNICODE','businessId':'REVIEW-'+marker}}
        published=requests.post('http://127.0.0.1:25673/api/exchanges/%2F/mes.training.events/publish',auth=(c.get('rabbitUser','mes_training'),c['rabbitPassword']),json={'routing_key':'system.notification','payload':json.dumps(event,ensure_ascii=False),'payload_encoding':'string','properties':{'delivery_mode':2,'content_type':'application/json'}},timeout=10);assert published.json()['routed']
        while True:
            inbox=call(operator,'/mes/notifications/inbox')
            own=next((n for n in inbox if n.get('businessId')=='REVIEW-'+marker),None)
            if own is not None:assert own['level']=='HIGH' and own['businessType']=='REVIEW_UNICODE';break
            assert time.monotonic()<deadline,'Unicode notification not delivered';time.sleep(.3)
        assert not any(n.get('businessId')=='REVIEW-'+marker for n in call('chen_qc','/mes/notifications/inbox'));report['cases'].append({'case':'synthetic broker contract fixture persists a targeted Unicode QC recipient with HIGH/business metadata, returned through real signed inbox only to that account','passed':True})
        for name,user,port in [('qcA','chen_qc',28088),('qcB','chen_qc',28089),('managerA','li_manager',28088),('managerB','li_manager',28089),('warehouse','zhou_warehouse',28089)]:connect(name,user,port)
        flow=run_flow('--resume','--pause-before-quality','--verify-retries');qi=rows('SELECT inspection_id,inspection_no FROM quality_inspection WHERE work_order_id=%s',(flow['workOrderId'],))[0];iid=qi['inspection_id'];number=qi['inspection_no']
        assert call(manager,'/training/work-order-trace?workOrderNo='+flow['workOrder']);report['cases'].append({'case':'real SOAP accepts the same signed Unicode identity and reads the new work-order trace','passed':True})
        for suffix,detail in [('fail',{'sampleQuantity':10,'qualifiedQuantity':9,'unqualifiedQuantity':1,'defectQuantity':1,'defectType':'外观','defectReason':'review fixture','severity':'GENERAL'}),('recheck',{'reason':'review fixture'}),('recheckFail',{'defectQuantity':1,'defectType':'外观','defectReason':'review fixture','severity':'GENERAL'})]:
            call('chen_qc','/quality/inspection/'+suffix,{'inspectionId':iid,'operator':'chen_qc','remark':'review fixture',**detail})
        deadline=time.monotonic()+15
        while not all(sum(e['eventType']=='quality.inspection.changed' and e['aggregateId']==number for e in peers[n]['events'])>=3 for n in ['qcA','qcB','managerA','managerB']):
            assert time.monotonic()<deadline,'Negative/recheck decisions not broadcast on both nodes';time.sleep(.2)
        assert not any(e['aggregateId']==number for e in peers['warehouse']['events']);assert rows("SELECT COUNT(*) n FROM inventory_transaction WHERE related_work_order_id=%s AND transaction_type='PRODUCT_IN'",(flow['workOrderId'],))[0]['n']==0
        report['cases'].append({'case':'failed/recheck/recheck-failed conclusions reach QC and manager on both nodes, with no warehouse release or stock receipt','passed':True})
        call('chen_qc','/quality/inspection/recheck',{'inspectionId':iid,'operator':'chen_qc','reason':'recheck nine samples under the existing batch-release rule'})
        call('chen_qc','/quality/inspection/updateSampling',{'inspectionId':iid,'operator':'chen_qc','sampleQuantity':9,'qualifiedQuantity':9,'unqualifiedQuantity':0})
        call('chen_qc','/quality/inspection/recheckPass',{'inspectionId':iid,'operator':'chen_qc','remark':'nine samples qualified; retain existing submitted-batch release rule'})
        tasks=call('zhou_warehouse','/mes/snapshot')['inboundTasks'];task=next(t for t in tasks if t.get('refNo')==number);slots=call('zhou_warehouse','/warehouse/slots/available?category=FINISHED');call('zhou_warehouse','/mes/action',{'action':'confirmInbound','payload':{'taskId':task['id'],'slotCode':slots[0]['slotCode']}})
        receipts=rows("SELECT transaction_no,quantity FROM inventory_transaction WHERE related_work_order_id=%s AND transaction_type='PRODUCT_IN'",(flow['workOrderId'],));assert len(receipts)==1 and receipts[0]['quantity']==Decimal(str(task['quantity']))==Decimal(10)
        report['cases'].append({'case':'nine qualified samples release the original ten-unit submitted batch under the existing rule, with exactly one manual ten-unit receipt; failed decisions released nothing','receipt':receipts[0]['transaction_no'],'quantity':str(receipts[0]['quantity']),'passed':True})
        report['fixture']={'order':flow['order'],'workOrder':flow['workOrder'],'inspection':number,'unicodeActorAccountsRetained':True}
    except Exception as error:report['error']=str(error)
    finally:
        stop.set()
        for peer in peers.values():peer['socket'].close()
        db.close();report['success']='error' not in report and len(report['cases'])==6;(a.stage/'checks/review-native-regressions.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf8')
    print(json.dumps({k:v for k,v in report.items() if k!='requests'},ensure_ascii=False));return 0 if report['success'] else 1
if __name__=='__main__':raise SystemExit(main())
