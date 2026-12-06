"""Real sockets on two nodes observe a full committed production chain, never rollback data."""
import argparse,csv,json,subprocess,time,threading,uuid,datetime
from pathlib import Path
import requests,pymysql,websocket
def main():
    p=argparse.ArgumentParser();p.add_argument('--stage',type=Path,required=True);p.add_argument('--accounts',type=Path,required=True);a=p.parse_args();root=Path(__file__).resolve().parents[2];c=json.loads((a.stage/'stack-private.json').read_text());assert c['project']=='mes-training-20261130';password=next(r['password'] for r in csv.DictReader(a.accounts.open(encoding='utf-8-sig')) if r['username']=='admin');tokens={};peers={};report={'cases':[]};stop=threading.Event()
    def login(user):
        r=requests.post('http://127.0.0.1:28088/auth/login',json={'username':user,'password':password},timeout=10).json();assert r['code']==200;tokens[user]=r['data']['token']
    def receive(name,socket):
        while not stop.is_set():
            try:
                data=socket.recv()
                if not data:break
                e=json.loads(data)
                if e['type']=='ping':socket.send(json.dumps({'type':'pong'}))
                elif e['type']=='business.changed':e['_receivedAt']=time.time();peers[name]['events'].append(e)
            except websocket.WebSocketTimeoutException:pass
            except Exception:break
    def connect(name,user,port):
        socket=websocket.create_connection(f'ws://127.0.0.1:{port}/training/events',origin='http://127.0.0.1:28090',timeout=5);socket.send(json.dumps({'type':'authenticate','token':tokens[user]}));ready=json.loads(socket.recv());assert ready['type']=='ready';socket.settimeout(.3);peers[name]={'socket':socket,'events':[],'node':ready['instanceId']};thread=threading.Thread(target=receive,args=(name,socket),daemon=True);thread.start();peers[name]['thread']=thread
    db=pymysql.connect(host='127.0.0.1',port=23306,user='mes_training_app',password=c['appPassword'],database='mes_training',autocommit=True,cursorclass=pymysql.cursors.DictCursor);q=db.cursor()
    try:
        for user in ['admin','li_manager','li_planner','li_operator','wu_operator','chen_qc','zhou_warehouse']:login(user)
        for name,user,port in [('managerA','li_manager',28088),('managerB','li_manager',28089),('planner','li_planner',28089),('operator','li_operator',28088),('otherOperator','wu_operator',28089),('quality','chen_qc',28089),('warehouse','zhou_warehouse',28088)]:connect(name,user,port)
        assert peers['managerA']['node']!=peers['managerB']['node'];report['cases'].append({'case':'authenticated role sockets established on both distinct MES nodes','nodes':{k:v['node'] for k,v in peers.items()},'passed':True})
        anonymous=websocket.create_connection('ws://127.0.0.1:28089/training/events',origin='http://127.0.0.1:28090',timeout=8);start=time.monotonic();message=anonymous.recv();assert message=='',message;anonymous.close();report['cases'].append({'case':'unauthenticated socket receives no business data and closes','closedAfterSeconds':round(time.monotonic()-start,2),'passed':True})
        marker=str(uuid.uuid4());q.execute("SELECT state_version,state_json FROM mes_core_runtime_state WHERE state_key='core'");before=q.fetchone();r=requests.post('http://127.0.0.1:28088/training/acceptance/rollback/'+marker,headers={'Authorization':'Bearer '+tokens['admin']},timeout=5).json();assert r['code']==200;time.sleep(2.2);q.execute("SELECT state_version,state_json FROM mes_core_runtime_state WHERE state_key='core'");assert q.fetchone()==before;q.execute('SELECT COUNT(*) n FROM mes_event_outbox WHERE aggregate_id=%s',(marker,));assert q.fetchone()['n']==0;assert not any(e['aggregateId']==marker for v in peers.values() for e in v['events']);report['cases'].append({'case':'runtime write and outbox append rolled back together; no socket receives a rollback event','passed':True})
        chain=a.stage/'checks/task10-core-chain.json';r=subprocess.run(['python',str(root/'tools/training/core-flow-audit.py'),'--config',str(a.stage/'stack-audit.json'),'--accounts',str(a.accounts),'--output',str(chain),'--verify-retries','--http-port','28090'],capture_output=True,timeout=90);assert r.returncode==0,'Native core chain failed: inspect task10-core-chain.json';flow=json.loads(chain.read_text(encoding='utf8'));aggregates={flow['plan'],*[t['id'] for t in flow['dispatches']],flow['workOrder']}
        end=time.monotonic()+15
        while time.monotonic()<end:
            types={e['eventType'] for e in peers['managerA']['events']}
            if 'warehouse.inbound.confirmed' in types and any(e['eventType']=='quality.inspection.passed' for e in peers['warehouse']['events']):break
            time.sleep(.2)
        expected={'production.plan.submitted','production.dispatch.created','production.reported','quality.inspection.submitted','quality.inspection.passed','warehouse.inbound.confirmed'}
        for name in ['managerA','managerB']:assert expected<={e['eventType'] for e in peers[name]['events']},(name,[e['eventType'] for e in peers[name]['events']])
        idsA={e['eventId'] for e in peers['managerA']['events']};idsB={e['eventId'] for e in peers['managerB']['events']};assert idsA==idsB and len(idsA)>=20
        own=flow['dispatches'][0]['id'];assigned=[e for e in peers['operator']['events'] if e['eventType']=='production.dispatch.created'];assert len(assigned)==1 and assigned[0]['aggregateId']==own;assert not peers['otherOperator']['events'];assert any(e['eventType']=='quality.inspection.submitted' for e in peers['quality']['events'])
        for v in peers.values():
            for e in v['events']:assert set(e)=={'type','eventId','eventType','aggregateId','occurredAt','traceId','_receivedAt'}
        latencies=[round((e['_receivedAt']-datetime.datetime.fromisoformat(e['occurredAt'].replace('Z','+00:00')).timestamp())*1000,2) for e in peers['managerA']['events']]
        report['cases'].append({'case':'six committed handoffs broadcast independently to both nodes; operator/account and QC/warehouse scope enforced','managerEventIds':len(idsA),'operatorEvents':len(assigned),'otherOperatorEvents':0,'maxObservedCommitToPushMs':max(latencies),'passed':True})
        # Logging out invalidates an existing socket, not just a future handshake.
        r=requests.post('http://127.0.0.1:28088/auth/logout',headers={'Authorization':'Bearer '+tokens['wu_operator']},timeout=5);time.sleep(3);assert not peers['otherOperator']['thread'].is_alive();report['cases'].append({'case':'logout revokes the existing websocket session','passed':True})
    except Exception as e:report['error']=str(e)
    finally:
        stop.set()
        for v in peers.values():v['socket'].close();v['thread'].join(1)
        db.close();report['success']='error' not in report and len(report['cases'])==5;(a.stage/'checks/task10-realtime.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf8')
    print(json.dumps(report,ensure_ascii=False));return 0 if report['success'] else 1
if __name__=='__main__':raise SystemExit(main())
