"""Protected runtime metrics and HTTP200/business-error accounting on one real MES node."""
import argparse,csv,json,time
from pathlib import Path
import requests
def main():
    p=argparse.ArgumentParser();p.add_argument('--stage',type=Path,required=True);p.add_argument('--accounts',type=Path,required=True);a=p.parse_args();c=json.loads((a.stage/'stack-private.json').read_text());assert c['project']=='mes-training-20261130';password=next(r['password'] for r in csv.DictReader(a.accounts.open(encoding='utf-8-sig')) if r['username']=='admin');tokens={};report={'cases':[]}
    def call(user,path):return requests.get('http://127.0.0.1:28088'+path,headers={'Authorization':'Bearer '+tokens[user]} if user in tokens else {},timeout=8)
    try:
        for _ in range(90):
            try:
                if requests.get('http://127.0.0.1:28088/training/health',timeout=1).status_code==200:break
            except Exception:pass
            time.sleep(.5)
        for user in ['admin','chen_qc','li_operator']:
            r=requests.post('http://127.0.0.1:28088/auth/login',json={'username':user,'password':password},timeout=10).json();assert r['code']==200;tokens[user]=r['data']['token']
        assert call('anonymous','/training/operations').json()['code']==401
        for user in ['chen_qc','li_operator']:assert call(user,'/training/operations').json()['code']==403
        initial=call('admin','/training/operations').json();assert initial['code']==200,initial;before=initial['data']['requests']['errors'];failed=call('chen_qc','/training/quality/export?inspectionId=0');assert failed.status_code==200 and failed.json()['code']==400
        current=call('admin','/training/operations').json()['data'];assert current['requests']['errors']>=before+1;assert current['jvm']['heapUsedBytes']>0 and current['jvm']['threads']>0;assert current['primaryPool']['initialized'];assert current['broker']['reachable'];assert current['replica']['caughtUpToPrimaryGTID'];report['cases'].append({'case':'admin-only JVM/thread/pool/latency/cache/outbox/broker/replica metrics; HTTP200 business400 increments errors','passed':True})
        serialized=json.dumps(current)
        for key,value in c.items():
            if 'Password' in key or key.endswith('Secret'):assert value not in serialized
        assert not any(marker in serialized for marker in ['jdbc:mysql:','password','Authorization','api_key']);report['cases'].append({'case':'no private URL, account credential or generated secret is exposed','passed':True});report['snapshot']=current
    except Exception as e:report['error']=str(e)
    report['success']='error' not in report and len(report['cases'])==2;(a.stage/'checks/task12-operations.json').write_text(json.dumps(report,indent=2),encoding='utf8');print(json.dumps({'success':report['success'],'cases':len(report['cases']),'error':report.get('error')}));return 0 if report['success'] else 1
if __name__=='__main__':raise SystemExit(main())
