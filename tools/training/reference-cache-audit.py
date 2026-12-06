"""Read/change/recover reference data only in the guarded training stack."""
import argparse,csv,json,subprocess,time,urllib.request,urllib.error,urllib.parse,hashlib,socket
from pathlib import Path
import pymysql

def main():
    ap=argparse.ArgumentParser();ap.add_argument('--stage',type=Path,required=True);ap.add_argument('--accounts',type=Path,required=True);args=ap.parse_args();root=Path(__file__).resolve().parents[2];cfg=json.loads((args.stage/'stack-private.json').read_text(encoding='utf8'));assert cfg['project']=='mes-training-20261130' and cfg['database']=='mes_training'
    compose=['docker','compose','--env-file',str(args.stage/'stack.env'),'-f',str(root/'backend/deploy/training/compose.yaml')]
    account=next(r for r in csv.DictReader(args.accounts.open(encoding='utf-8-sig')) if r['username']=='admin');token=None;report={'cases':[]};original=None
    db=pymysql.connect(host='127.0.0.1',port=23306,user='mes_training_app',password=cfg['appPassword'],database='mes_training',autocommit=True,cursorclass=pymysql.cursors.DictCursor);q=db.cursor()
    def call(path,body=None):
        form=path=='/material/bom/update'
        encoded=(urllib.parse.urlencode({k:v for k,v in body.items() if v is not None}).encode() if form else json.dumps(body).encode()) if body is not None else None
        req=urllib.request.Request('http://127.0.0.1:28088'+path,data=encoded,headers={'Content-Type':'application/x-www-form-urlencoded' if form else 'application/json',**({'Authorization':'Bearer '+token} if token else {})})
        try:r=urllib.request.urlopen(req,timeout=30)
        except urllib.error.HTTPError as e:r=e
        raw=r.read();value=json.loads(raw) if raw.strip() else None
        if isinstance(value,list) or value is None:return value
        assert value.get('code')==200,{'path':path,'code':value.get('code'),'message':value.get('msg')};return value['data']
    def service(action):
        done=subprocess.run(compose+[action,'memcached'],stdout=subprocess.PIPE,stderr=subprocess.PIPE);assert done.returncode==0
    def sample():
        started=time.monotonic();value=call('/material/bom/list');return value,round((time.monotonic()-started)*1000,2)
    try:
        for i in range(40):
            try:login=call('/auth/login',{'username':'admin','password':account['password']});token=login['token'];break
            except Exception:
                if i==39:raise
                time.sleep(.5)
        q.execute("SELECT revision FROM mes_reference_revision WHERE ref_key='production-reference'");revision=q.fetchone()['revision']
        q.execute("SELECT user_id FROM user WHERE username='admin'");owner=q.fetchone()['user_id']
        key='mes:training:v1:production-reference:'+hashlib.sha256((str(owner)+':ADMIN|BomMapper.bomList:null|'+str(revision)).encode()).hexdigest()
        # Evict one owned cache key; never flush the cache or another environment.
        with socket.create_connection(('127.0.0.1',21211),timeout=2) as wire:wire.sendall(('delete '+key+'\r\n').encode());assert wire.recv(100).strip() in (b'DELETED',b'NOT_FOUND')
        before=call('/training/reference-cache');first,cold=sample();second,warm=sample();after=call('/training/reference-cache')
        assert first==second and after['hits']>before['hits'] and after['contentLoads']-before['contentLoads']==1,(before,after)
        report['cases'].append({'case':'real Memcached miss then hit','coldMs':cold,'warmMs':warm,'contentLoads':1,'passed':True})
        original=first[0];changed={**original,'remark':'TRAINING-CACHE-CHANGED'};call('/material/bom/update',changed)
        current,_=sample();assert next(r for r in current if r['bomId']==original['bomId'])['remark']=='TRAINING-CACHE-CHANGED'
        report['cases'].append({'case':'committed reference edit invalidates cached content','passed':True})
        service('stop');changed['remark']='TRAINING-CACHE-OFFLINE';call('/material/bom/update',changed);offline,latency=sample();assert next(r for r in offline if r['bomId']==original['bomId'])['remark']=='TRAINING-CACHE-OFFLINE'
        q.execute('SELECT COUNT(*) AS qty FROM mes_cache_invalidation');pending=q.fetchone()['qty'];assert pending>0
        service('start');recovered,_=sample();assert next(r for r in recovered if r['bomId']==original['bomId'])['remark']=='TRAINING-CACHE-OFFLINE'
        end=time.monotonic()+20
        while time.monotonic()<end:
            q.execute('SELECT COUNT(*) AS qty FROM mes_cache_invalidation')
            if q.fetchone()['qty']==0:break
            time.sleep(.25)
        else:raise AssertionError('Invalidation retry did not drain')
        report['cases'].append({'case':'cache outage falls back, durable retry drains, old values cannot reappear','fallbackMs':latency,'pendingInvalidations':pending,'passed':True})
        # The actual plan-preview entry runs reference cache inside the legacy workflow transaction.
        q.execute("SELECT order_no FROM customer_order WHERE audit_status IN ('APPROVED','PLAN_PENDING') ORDER BY order_id LIMIT 1");order=q.fetchone()['order_no']
        payload={'action':'loadManualPlanWizard','payload':{'orderId':order,'plannedQty':10}}
        call('/mes/action',payload);before=call('/training/reference-cache');call('/mes/action',payload);after=call('/training/reference-cache');assert after['hits']>before['hits'] and after['contentLoads']==before['contentLoads'],(before,after)
        report['cases'].append({'case':'actual manual planning preview uses warmed route/step references','passed':True})
        report.update(success=True,metrics=after)
    except Exception as error:report.update(success=False,error=str(error))
    finally:
        try:service('start')
        except Exception:pass
        if original is not None:
            try:call('/material/bom/update',original)
            except Exception:report['restorationFailed']=True;report['success']=False
        db.close();(args.stage/'checks/task4-live.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf8')
    print(json.dumps({'success':report.get('success'),'cases':len(report['cases']),'error':report.get('error')},ensure_ascii=False));return 0 if report.get('success') else 1
if __name__=='__main__':raise SystemExit(main())
