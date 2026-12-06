"""Stop/restart only the recorded training integration JVM and verify safe fallback."""
import argparse,csv,json,subprocess,time,urllib.request,pymysql
from pathlib import Path

def main():
    ap=argparse.ArgumentParser();ap.add_argument('--stage',type=Path,required=True);ap.add_argument('--accounts',type=Path,required=True);a=ap.parse_args();root=Path(__file__).resolve().parents[2];cfg=json.loads((a.stage/'stack-private.json').read_text(encoding='utf8'));assert cfg['project']=='mes-training-20261130'
    account=next(r for r in csv.DictReader(a.accounts.open(encoding='utf-8-sig')) if r['username']=='admin');token=None;report={'cases':[]}
    def call(path,body=None):
        req=urllib.request.Request('http://127.0.0.1:28088'+path,data=json.dumps(body).encode() if body is not None else None,headers={'Content-Type':'application/json',**({'Authorization':'Bearer '+token} if token else {})});return json.load(urllib.request.urlopen(req,timeout=10))
    try:
        token=call('/auth/login',{'username':'li_planner','password':account['password']})['data']['token']
        # Resolve the recorded PID again in one PowerShell process before stopping it.
        script="param($stage);$p=Get-Content -LiteralPath (Join-Path $stage 'checks/integration-process.json') -Raw|ConvertFrom-Json;$running=Get-CimInstance Win32_Process -Filter ('ProcessId='+$p.pid);if($running.CommandLine -notlike '*all-tasks-20261130-115612*integration-service-1.0.0.jar*'){throw 'Unexpected integration process'};Stop-Process -Id $p.pid"
        stop=a.stage/'checks/stop-integration-owned.ps1';stop.write_text(script,encoding='utf8');done=subprocess.run(['powershell','-NoProfile','-ExecutionPolicy','Bypass','-File',str(stop),str(a.stage)],stdout=subprocess.PIPE,stderr=subprocess.PIPE);assert done.returncode==0
        started=time.monotonic();stock=call('/training/inventory-reference');stock_ms=round((time.monotonic()-started)*1000,2);assert stock.get('code')==503,stock
        started=time.monotonic();trace=call('/training/work-order-trace?workOrderNo=WO-MISSING');soap_ms=round((time.monotonic()-started)*1000,2);assert trace.get('code')==503,trace
        db=pymysql.connect(host='127.0.0.1',port=23306,user='mes_training_app',password=cfg['appPassword'],database='mes_training');q=db.cursor();q.execute("SELECT order_no FROM customer_order WHERE audit_status IN ('APPROVED','PLAN_PENDING') ORDER BY order_id LIMIT 1");order=q.fetchone()[0];db.close()
        wizard=call('/mes/action',{'action':'loadManualPlanWizard','payload':{'orderId':order,'plannedQty':10}});assert wizard.get('code')==200 and wizard['data'].get('inventoryReferenceUnavailable') is True,wizard
        report['cases'].append({'case':'RMI/SOAP disconnects return bounded 503 and manual planning keeps authoritative local checks','rmiMs':stock_ms,'soapMs':soap_ms,'passed':True})
    except Exception as e:report['error']=str(e)
    finally:
        # Windows background process trees can inherit pipe handles: never wait for EOF
        # on PIPE when launching a persistent JVM through PowerShell.
        with (a.stage/'checks/integration-restart.log').open('wb') as log:
            done=subprocess.run(['powershell','-NoProfile','-ExecutionPolicy','Bypass','-File',str(root/'tools/training/Start-TrainingIntegration.ps1'),'-Stage',str(a.stage)],stdout=log,stderr=log,timeout=20)
        if done.returncode==0:
            end=time.monotonic()+30
            while time.monotonic()<end:
                try:
                    recovered=call('/training/inventory-reference')
                    soap_recovered=call('/training/work-order-trace?workOrderNo=WO-MISSING')
                    if recovered.get('code')==200 and soap_recovered.get('code')==404:report['cases'].append({'case':'new independent JVM restores RMI lookup and SOAP service','passed':True});break
                except Exception:pass
                time.sleep(.25)
        report['success']='error' not in report and len(report['cases'])==2
        (a.stage/'checks/task5-outage.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf8')
    print(json.dumps({'success':report.get('success'),'cases':len(report['cases']),'error':report.get('error')},ensure_ascii=False));return 0 if report['success'] else 1
if __name__=='__main__':raise SystemExit(main())
