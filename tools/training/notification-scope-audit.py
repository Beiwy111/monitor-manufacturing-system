"""Read-only checks of delivered role/user notifications on the training stack."""
import argparse,csv,json,urllib.request,urllib.error
from pathlib import Path
import pymysql

def main():
    ap=argparse.ArgumentParser();ap.add_argument('--stage',type=Path,required=True);ap.add_argument('--accounts',type=Path,required=True);a=ap.parse_args();c=json.loads((a.stage/'stack-private.json').read_text(encoding='utf8'));assert c['project']=='mes-training-20261130'
    chain=json.loads((a.stage/'checks/task3-live-chain.json').read_text(encoding='utf8'));account=next(r for r in csv.DictReader(a.accounts.open(encoding='utf-8-sig')) if r['username']=='admin');tokens={};report={'cases':[]}
    def request(user,path,body=None):
        headers={'Content-Type':'application/json'}
        if user in tokens:headers['Authorization']='Bearer '+tokens[user]
        req=urllib.request.Request('http://127.0.0.1:28088'+path,data=json.dumps(body).encode() if body is not None else None,headers=headers)
        try:r=urllib.request.urlopen(req,timeout=10)
        except urllib.error.HTTPError as e:r=e
        return json.load(r)
    for user in ['li_manager','li_operator','huang_operator','chen_qc','zhou_warehouse']:
        login=request(user,'/auth/login',{'username':user,'password':account['password']});assert login.get('code')==200;tokens[user]=login['data']['token']
    for user,event in [('li_manager','production.plan.submitted'),('chen_qc','quality.inspection.submitted'),('zhou_warehouse','quality.inspection.passed')]:
        response=request(user,'/workbench/dashboard/notifications');assert response.get('code')==200,response
        aggregate=chain['plan'] if user=='li_manager' else chain['inspection'];assert any(r.get('businessType')==event and r.get('businessId')==aggregate for r in response['data'])
        report['cases'].append({'user':user,'eventType':event,'visible':True})
    target=chain['dispatches'][0]['id'];own=request('li_operator','/mes/notifications/inbox');other=request('huang_operator','/mes/notifications/inbox')
    assert any(r.get('dispatchNo')==target for r in own['data']);assert not any(r.get('dispatchNo')==target for r in other['data'])
    assert request('huang_operator','/mes/notifications/inbox?username=li_operator').get('code')==403
    report['cases'].append({'case':'assignee-only and forged username denied','passed':True})
    try:urllib.request.urlopen('http://127.0.0.1:28094/internal/notifications',timeout=5);raise AssertionError('Unsigned service read allowed')
    except urllib.error.HTTPError as e:assert e.code==401
    db=pymysql.connect(host='127.0.0.1',port=23306,user='mes_training_app',password=c['appPassword'],database='mes_training');q=db.cursor();q.execute('SELECT event_type,COUNT(*) FROM mes_event_outbox GROUP BY event_type');types=dict(q.fetchall());required=['production.plan.submitted','production.dispatch.created','production.reported','quality.inspection.submitted','quality.inspection.passed','warehouse.inbound.confirmed'];assert all(types.get(t,0)>0 for t in required);q.execute("SELECT COUNT(*) FROM sys_notification");history=q.fetchone()[0];original=json.loads((a.stage/'checks/initial-copy-verification.json').read_text(encoding='utf8'))['tables']['sys_notification']['rows'];assert history==original;db.close()
    report.update(success=True,eventTypes=types,legacyHistoryRows=history,legacyHistoryUnchanged=True,unsignedServiceRead=401)
    (a.stage/'checks/task3-scopes.json').write_text(json.dumps(report,indent=2),encoding='utf8');print(json.dumps({'success':True,'allSixBusinessEventTypes':True,'roleAndAccountScopesVerified':True,'legacyHistoryUnchanged':True}))
if __name__=='__main__':main()
