"""Real publish/update/hybrid read/role/browser/outage acceptance; training project only."""
import argparse,csv,json,subprocess,sys,time
from pathlib import Path
import requests
from playwright.sync_api import sync_playwright

def main():
    p=argparse.ArgumentParser();p.add_argument('--stage',type=Path,required=True);p.add_argument('--accounts',type=Path,required=True);p.add_argument('--resume',action='store_true');a=p.parse_args();root=Path(__file__).resolve().parents[2];c=json.loads((a.stage/'stack-private.json').read_text());assert c['project']=='mes-training-20261130' and c['database']=='mes_training'
    order=(a.stage/'checks/task13-order-id.txt').read_text().strip();password=next(r['password'] for r in csv.DictReader(a.accounts.open(encoding='utf-8-sig')) if r['username']=='admin');tokens={};report={'cases':[],'pageErrors':[],'orderId':order};base=['docker','compose','--env-file',str(a.stage/'stack.env'),'-f',str(root/'backend/deploy/training/compose.yaml'),'--profile','apps','--profile','assistant','--profile','graph'];maintenance=False
    def run(command,timeout=180):
        done=subprocess.run(command,capture_output=True,timeout=timeout)
        assert done.returncode==0,done.stdout.decode(errors='replace')[-1200:]+done.stderr.decode(errors='replace')[-1200:]
    def token(user):
        if user not in tokens:
            r=requests.post('http://127.0.0.1:28090/api/auth/login',json={'username':user,'password':password},timeout=10).json();assert r['code']==200;tokens[user]=r['data']['token']
        return tokens[user]
    def get(path,user='admin'):
        return requests.get('http://127.0.0.1:28090/api'+path,headers={'Authorization':'Bearer '+token(user)} if user else {},timeout=20).json()
    def graph():return get('/training/graph/'+order)
    def publish(label):
        nonlocal maintenance
        before=get('/training/graph/export/'+order);assert before['code']==200
        run(base+['-f',str(root/'backend/deploy/training/graph-maintenance.yaml'),'up','-d','--no-deps','--wait','--wait-timeout','100','neo4j']);maintenance=True
        run([str(root/'backend/assistant/rag/.venv/Scripts/python.exe'),str(root/'tools/training/publish-business-graph.py'),'--stage',str(a.stage),'--accounts',str(a.accounts),'--order-id',order,'--label',label])
        run(base+['up','-d','--no-deps','--wait','--wait-timeout','100','neo4j']);maintenance=False
        after=get('/training/graph/export/'+order);assert after['data']['fingerprint']==before['data']['fingerprint'],'Publishing changed SQL source'
        data=graph();deadline=time.monotonic()+45;transient=0
        while data['code']==503 and time.monotonic()<deadline:
            transient+=1;time.sleep(1);data=graph()
        assert data['code']==200,data;assert data['data']['sqlMatched'] and data['data']['readOnly'];report.setdefault('graphStartupRetries',[]).append(transient);return data['data']
    try:
        if a.resume:
            previous=json.loads((a.stage/'checks/task13-graph.json').read_text(encoding='utf8'));assert previous['orderId']==order and previous['cases'][0]['passed'];first={'generation':previous['cases'][0]['generation']};report['cases'].append(previous['cases'][0]);report['resumedAfterRecordedToolFailure']=True
        else:
            first=publish('initial');assert any(n['kind']=='Dispatch' for n in first['nodes']) and not any(n['kind']=='Receipt' for n in first['nodes']);report['cases'].append({'case':'initial dispatched snapshot published with immutable generation and exact SQL comparison','counts':[first['nodeCount'],first['edgeCount']],'generation':first['generation'],'passed':True})
        flow=json.loads((a.stage/'checks/task13-core-chain.json').read_text(encoding='utf8'))
        if a.resume and flow.get('phase')=='completed':
            assert flow['success'] and len(previous['cases'])>=3;report['cases']+=previous['cases'][1:3];final=graph();assert final['code']==200,final;final=final['data']
        else:
            run(base+['stop','neo4j']);assert graph()['code']==503
            run([sys.executable,str(root/'tools/training/core-flow-audit.py'),'--config',str(a.stage/'stack-audit.json'),'--accounts',str(a.accounts),'--output',str(a.stage/'checks/task13-core-chain.json'),'--http-port','28090','--resume','--verify-retries'],timeout=120)
            flow=json.loads((a.stage/'checks/task13-core-chain.json').read_text(encoding='utf8'));assert flow['success'] and flow['phase']=='completed';report['cases'].append({'case':'actual Neo4j stop does not block eight-stage production, inspection and unique 10-unit inbound','requests':len(flow['requests']),'passed':True})
            run(base+['up','-d','--no-deps','--wait','--wait-timeout','100','neo4j']);assert graph()['code']==409;report['cases'].append({'case':'old graph rejected as stale after source changes','passed':True})
            final=publish('updated')
        assert final['generation']!=first['generation'];assert {'Order','OrderItem','Plan','WorkOrder','Dispatch','Report','Inspection','Receipt'}<={n['kind'] for n in final['nodes']}
        assert any(e['type']=='INSPECTED_INBOUND' for e in final['edges']);receipt=next(n for n in final['nodes'] if n['kind']=='Receipt');assert float(receipt['properties']['quantity'])==10
        (a.stage/'checks/task13-hybrid-result.json').write_text(json.dumps(final,ensure_ascii=False,indent=2),encoding='utf8');report['cases'].append({'case':'updated generation covers all core stages; every SQL identity/status/quantity and canonical inspection-receipt edge agrees','counts':[final['nodeCount'],final['edgeCount']],'generation':final['generation'],'passed':True})
        assert get('/training/graph/'+order,'li_manager')['code']==200;assert get('/training/graph/'+order,'li_planner')['code']==200
        for user in ['li_operator','chen_qc','zhou_warehouse']:assert get('/training/graph/'+order,user)['code']==403
        assert get('/training/graph/'+order,None)['code']==401;assert get('/training/graph/9223372036854775806')['code']==403;assert get('/training/graph/export/'+order,'li_manager')['code']==403;report['cases'].append({'case':'anonymous, wrong roles, non-sample roots and non-admin exports denied','passed':True})
        sys.path.insert(0,str(root/'backend/assistant/rag/src'));from mes_knowledge.graph.business_store import BusinessGraphStore
        store=BusinessGraphStore('bolt://127.0.0.1:27687','neo4j',c['neo4jPassword'])
        try:
            assert store.readonly();denied=False
            try:
                with store.driver.session(database='neo4j') as session:session.run('CREATE (:TrainingShouldBeDenied)').consume()
            except Exception as e:denied='ReadOnly' in str(e) or 'read-only' in str(e)
            assert denied,'Graph DB accepted writes outside maintenance';report['cases'].append({'case':'database itself rejects graph writes outside maintenance','passed':True})
        finally:store.close()
        with sync_playwright() as pw:
            browser=pw.chromium.launch(headless=True);page=browser.new_page(viewport={'width':1600,'height':1100});page.on('pageerror',lambda e:report['pageErrors'].append(str(e)));page.goto('http://127.0.0.1:28090/login');page.get_by_placeholder('用户名',exact=True).fill('li_manager');page.get_by_placeholder('密码',exact=True).fill(password);page.locator('button[type=submit]').click();page.wait_for_function("!!sessionStorage.getItem('token')&&!location.pathname.includes('login')");page.goto('http://127.0.0.1:28090/production/work-order');page.get_by_role('button',name='关系追溯',exact=True).click();page.get_by_test_id('graph-verification').wait_for();page.locator('[data-renderer="neo4j-nvl"][data-layout-settled="true"]').wait_for(timeout=30000);assert page.locator('.neo-render-error').count()==0;assert page.locator('.neo-node-label').count()==final['nodeCount'];page.locator('summary').filter(has_text='来源核对明细').click();page.get_by_role('button',name='查看来源：').first.click();assert 'customer_order' in page.get_by_test_id('graph-provenance').inner_text();page.screenshot(path=str(a.stage/'checks/task13-graph-page.png'),full_page=True);browser.close()
        assert not report['pageErrors'];report['cases'].append({'case':'native manager page renders existing NVL graph and opens actual SQL source provenance','passed':True})
    except Exception as e:report['error']=str(e)
    finally:
        if maintenance:run(base+['up','-d','--no-deps','--wait','--wait-timeout','100','neo4j'])
        else:run(base+['start','neo4j'])
        report['success']='error' not in report and len(report['cases'])==7;(a.stage/'checks/task13-graph.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf8')
    print(json.dumps(report,ensure_ascii=False));return 0 if report['success'] else 1
if __name__=='__main__':raise SystemExit(main())
