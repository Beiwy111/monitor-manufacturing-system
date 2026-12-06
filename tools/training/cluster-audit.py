"""Two real MES JVMs: shared images/session, CAS writes, proposal execution and leadership."""
import argparse,csv,json,uuid,time,concurrent.futures
from pathlib import Path
import requests,pymysql
def main():
    p=argparse.ArgumentParser();p.add_argument('--stage',type=Path,required=True);p.add_argument('--accounts',type=Path,required=True);a=p.parse_args();c=json.loads((a.stage/'stack-private.json').read_text());assert c['project']=='mes-training-20261130'
    password=next(r['password'] for r in csv.DictReader(a.accounts.open(encoding='utf-8-sig')) if r['username']=='admin');tokens={};report={'cases':[]};markers=[str(uuid.uuid4()),str(uuid.uuid4())]
    def call(port,user,method,path,body=None,**kwargs):
        r=requests.request(method,f'http://127.0.0.1:{port}'+path,json=body,headers={'Authorization':'Bearer '+tokens[user]} if user in tokens else {},timeout=20,**kwargs)
        return r.json()
    db=pymysql.connect(host='127.0.0.1',port=23306,user='mes_training_app',password=c['appPassword'],database='mes_training',autocommit=True,cursorclass=pymysql.cursors.DictCursor);q=db.cursor()
    def state():q.execute("SELECT state_json FROM mes_core_runtime_state WHERE state_key='core'");return json.loads(q.fetchone()['state_json'])
    before=state()
    try:
        for user in ['admin','li_planner']:
            for _ in range(50):
                try:r=call(28088,user,'POST','/auth/login',{'username':user,'password':password});assert r['code']==200;tokens[user]=r['data']['token'];break
                except Exception:time.sleep(.4)
            assert user in tokens
        assert call(28089,'admin','GET','/training/acceptance/leader-status')['code']==200
        from PIL import Image
        import io
        image=io.BytesIO();Image.new('RGB',(12,12),'white').save(image,format='PNG');session=str(uuid.uuid4());r=call(28088,'admin','POST','/training/acceptance/image',files={'file':('fixture.png',image.getvalue(),'image/png')},data={'sessionId':session});assert r['code']==200,r;ref=r['data']['imageRef']
        response=requests.post('http://127.0.0.1:28089/assistant-v2/images/continue',json={'sessionId':session,'imageRef':ref,'action':'compare','question':'核对这张图的记录'},headers={'Authorization':'Bearer '+tokens['admin']},timeout=10);assert response.status_code==200 and 'result' in response.text,response.text
        assert call(28089,'li_planner','POST','/assistant-v2/images/continue',{'sessionId':session,'imageRef':ref,'action':'compare','question':'核对'})['code']==404
        report['cases'].append({'case':'A stores image, B streams existing image follow-up; shared login valid, other account404','passed':True})
        with concurrent.futures.ThreadPoolExecutor(2) as pool:
            jobs=[pool.submit(call,port,'admin','POST','/training/acceptance/runtime/'+marker) for port,marker in zip([28088,28089],markers)];results=[j.result() for j in jobs]
        assert all(r['code']==200 for r in results),results;current=state();assert all('training-probe:'+m in current['extras'] for m in markers);assert sum(r['data']['attempts'] for r in results)>=3,results
        report['cases'].append({'case':'simultaneous runtime CAS conflict retries without losing either update','attempts':[r['data']['attempts'] for r in results],'passed':True})
        statuses=[call(port,'admin','GET','/training/acceptance/leader-status')['data']['leader'] for port in [28088,28089]];assert sum(statuses)==1,statuses
        report['cases'].append({'case':'one persistent SQL-session scheduler leader across two processes','leaders':statuses,'passed':True})
        for marker in markers:assert call(28088,'admin','DELETE','/training/acceptance/runtime/'+marker)['code']==200
        report['existingRuntimePreserved']=before==state();assert report['existingRuntimePreserved']
        q.execute("SELECT * FROM production_plan WHERE plan_status='DRAFT' ORDER BY plan_id LIMIT 1");fixture=q.fetchone();assert fixture;fixture.pop('plan_id');plan_no='PP-TRAIN-'+uuid.uuid4().hex[:12].upper();fixture['plan_no']=plan_no
        q.execute('INSERT INTO production_plan ('+','.join('`'+k+'`' for k in fixture)+') VALUES ('+','.join(['%s']*len(fixture))+')',list(fixture.values()))
        preview=call(28088,'li_planner','POST','/assistant-v2/operations/preview',{'text':'发布计划 '+plan_no,'sessionId':'training-'+uuid.uuid4().hex,'actionCode':'publishPlan','fields':{'planId':plan_no}});assert preview['code']==200 and preview['data']['status']=='PENDING',preview;proposal=preview['data']['confirmation']['proposalId']
        q.execute("SELECT state_version FROM mes_core_runtime_state WHERE state_key='core'");previous=q.fetchone()['state_version']
        with concurrent.futures.ThreadPoolExecutor(2) as pool:
            jobs=[pool.submit(call,port,'li_planner','POST','/assistant-v2/operations/'+proposal+'/decision',{'decision':'APPROVE'}) for port in [28088,28089]];results=[j.result() for j in jobs]
        assert all(r.get('code')==200 for r in results),results;assert sum(bool(r['data'].get('idempotent')) for r in results)==1,results
        q.execute("SELECT state_version FROM mes_core_runtime_state WHERE state_key='core'");assert q.fetchone()['state_version']==previous+1
        q.execute('SELECT plan_status FROM production_plan WHERE plan_no=%s',(plan_no,));assert q.fetchone()['plan_status']=='PUBLISHED'
        report['cases'].append({'case':'same real assistant PENDING proposal approved concurrently on A/B executes once','proposalId':proposal,'passed':True})
    except Exception as e:report['error']=str(e)
    finally:
        for marker in markers:
            try:call(28088,'admin','DELETE','/training/acceptance/runtime/'+marker)
            except Exception:pass
        report.setdefault('existingRuntimePreserved',before==state());report['success']='error' not in report and report['existingRuntimePreserved'] and len(report['cases'])==4;db.close();(a.stage/'checks/task7-live.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf8')
    print(json.dumps(report,ensure_ascii=False));return 0 if report['success'] else 1
if __name__=='__main__':raise SystemExit(main())
