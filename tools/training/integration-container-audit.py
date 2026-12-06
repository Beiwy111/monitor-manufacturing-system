"""Bounded failure and recovery of only the training RMI/SOAP container."""
import argparse,csv,json,subprocess,time
from pathlib import Path
import requests,pymysql
def main():
    p=argparse.ArgumentParser();p.add_argument('--stage',type=Path,required=True);p.add_argument('--accounts',type=Path,required=True);a=p.parse_args();root=Path(__file__).resolve().parents[2];c=json.loads((a.stage/'stack-private.json').read_text());assert c['project']=='mes-training-20261130';password=next(r['password'] for r in csv.DictReader(a.accounts.open(encoding='utf-8-sig')) if r['username']=='admin');base=['docker','compose','--env-file',str(a.stage/'stack.env'),'-f',str(root/'backend/deploy/training/compose.yaml')];report={'cases':[]}
    token=requests.post('http://127.0.0.1:28088/auth/login',json={'username':'li_planner','password':password},timeout=10).json()['data']['token'];headers={'Authorization':'Bearer '+token}
    def get(path):return requests.get('http://127.0.0.1:28088'+path,headers=headers,timeout=8).json()
    try:
        assert get('/training/inventory-reference')['code']==200
        subprocess.run(base+['stop','integration-service'],check=True,capture_output=True,timeout=30);start=time.monotonic();assert get('/training/inventory-reference')['code']==503;rmi=round((time.monotonic()-start)*1000,2);start=time.monotonic();assert get('/training/work-order-trace?workOrderNo=WO-MISSING')['code']==503;soap=round((time.monotonic()-start)*1000,2)
        with pymysql.connect(host='127.0.0.1',port=23306,user='mes_training_read',password=c['readPassword'],database='mes_training') as db:
            q=db.cursor();q.execute("SELECT order_no FROM customer_order WHERE audit_status IN ('APPROVED','PLAN_PENDING') ORDER BY order_id LIMIT 1");order=q.fetchone()[0]
        wizard=requests.post('http://127.0.0.1:28088/mes/action',headers=headers,json={'action':'loadManualPlanWizard','payload':{'orderId':order,'plannedQty':10}},timeout=8).json();assert wizard['code']==200 and wizard['data']['inventoryReferenceUnavailable'];report['cases'].append({'case':'actual container stop: RMI/SOAP bounded503, planning preview retains primary checks','rmiMs':rmi,'soapMs':soap,'passed':True})
        subprocess.run(base+['start','integration-service'],check=True,capture_output=True,timeout=30)
        end=time.monotonic()+40
        while time.monotonic()<end:
            try:
                if get('/training/inventory-reference')['code']==200 and get('/training/work-order-trace?workOrderNo=WO-MISSING')['code']==404:break
            except Exception:pass
            time.sleep(.5)
        else:raise AssertionError('RMI/SOAP did not recover')
        report['cases'].append({'case':'same core JVM rediscovers restarted RMI endpoint and SOAP responds again','passed':True})
    except Exception as e:report['error']=str(e)
    finally:subprocess.run(base+['start','integration-service'],capture_output=True,timeout=30)
    report['success']='error' not in report and len(report['cases'])==2;(a.stage/'checks/task12-integration-faults.json').write_text(json.dumps(report,indent=2),encoding='utf8');print(json.dumps(report));return 0 if report['success'] else 1
if __name__=='__main__':raise SystemExit(main())
