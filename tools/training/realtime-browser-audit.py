"""Native role pages use real websocket invalidations, reconnect and HTTP polling fallback."""
import argparse,csv,json,subprocess,time
from pathlib import Path
from playwright.sync_api import sync_playwright
def main():
    p=argparse.ArgumentParser();p.add_argument('--stage',type=Path,required=True);p.add_argument('--accounts',type=Path,required=True);a=p.parse_args();root=Path(__file__).resolve().parents[2];cfg=json.loads((a.stage/'stack-private.json').read_text());assert cfg['project']=='mes-training-20261130';password=next(r['password'] for r in csv.DictReader(a.accounts.open(encoding='utf-8-sig')) if r['username']=='admin');base=['docker','compose','--env-file',str(a.stage/'stack.env'),'-f',str(root/'backend/deploy/training/compose.yaml')];report={'cases':[],'pageErrors':[]};pages={};responses={};stopped=None
    hook="""window.__realtime=[];window.__realtimeSockets=[];const Native=window.WebSocket;window.WebSocket=class extends Native{constructor(...args){super(...args);window.__realtimeSockets.push(this);this.addEventListener('message',e=>{try{const d=JSON.parse(e.data);if(d.type==='ready'||d.type==='business.changed')window.__realtime.push(d)}catch{}})}};"""
    with sync_playwright() as p:
        browser=p.chromium.launch(headless=True)
        try:
            for role,user,route in [('planner','li_planner','/dashboard/planner'),('manager','li_manager','/dashboard/manager'),('operator','li_operator','/production/my-dispatch'),('quality','chen_qc','/quality/fp/inspection'),('warehouse','zhou_warehouse','/warehouse/inbound-hub?tab=finished')]:
                report['activeRole']=role
                context=browser.new_context(viewport={'width':1440,'height':1000});context.add_init_script(hook);page=context.new_page();pages[role]=page;responses[role]=[];page.on('pageerror',lambda e:report['pageErrors'].append(str(e)))
                def response(r,role=role):
                    if '/api/' in r.url and r.request.method=='GET':responses[role].append({'path':r.url.split('/api/',1)[1].split('?',1)[0],'status':r.status,'primary':r.request.headers.get('x-mes-primary')=='true'})
                page.on('response',response);page.goto('http://127.0.0.1:28090/login');page.get_by_placeholder('用户名',exact=True).fill(user);page.get_by_placeholder('密码',exact=True).fill(password);page.locator('button[type=submit]').click();page.wait_for_function("!!sessionStorage.getItem('token')&&!location.pathname.includes('login')",timeout=30000);page.goto('http://127.0.0.1:28090'+route);page.wait_for_function("window.__realtime.some(e=>e.type==='ready')",timeout=15000)
            report['cases'].append({'case':'five native role pages authenticate real sockets','passed':True});counts={k:len(v) for k,v in responses.items()}
            r=subprocess.run(['python',str(root/'tools/training/core-flow-audit.py'),'--config',str(a.stage/'stack-audit.json'),'--accounts',str(a.accounts),'--output',str(a.stage/'checks/task10-browser-core-chain.json'),'--verify-retries','--http-port','28090'],capture_output=True,timeout=90);assert r.returncode==0,'Browser-observed core chain failed'
            for role,page in pages.items():
                page.wait_for_function("window.__realtime.some(e=>e.type==='business.changed')",timeout=15000);page.wait_for_timeout(1200);assert any(r['primary'] and r['status']==200 for r in responses[role][counts[role]:]),role
            report['cases'].append({'case':'committed handoffs trigger primary HTTP refreshes in all five native pages','events':{role:len(page.evaluate("window.__realtime.filter(e=>e.type==='business.changed')")) for role,page in pages.items()},'passed':True})
            manager=pages['manager'];old=manager.evaluate("window.__realtime.filter(e=>e.type==='ready').at(-1).instanceId");ready_count=manager.evaluate("window.__realtime.filter(e=>e.type==='ready').length");stopped=old;subprocess.run(base+['stop',old],check=True,capture_output=True,timeout=35);manager.wait_for_function("n=>window.__realtime.filter(e=>e.type==='ready').length>n",arg=ready_count,timeout=20000);new=manager.evaluate("window.__realtime.filter(e=>e.type==='ready').at(-1).instanceId");assert old!=new
            status=manager.evaluate("async()=>{const r=await fetch('/api/assistant-workbench/status',{headers:{Authorization:'Bearer '+sessionStorage.getItem('token')}});return r.status}");assert status==200,status
            report['cases'].append({'case':'native websocket reconnects to surviving node, restores reads and assistant authentication','from':old,'to':new,'assistantStatus':status,'passed':True})
            warehouse=pages['warehouse'];warehouse.route_web_socket('**/api/training/events',lambda ws:ws.close());warehouse.evaluate("window.__realtimeSockets.forEach(s=>s.close())");start=len(responses['warehouse']);warehouse.wait_for_timeout(16500);assert any(r['path']=='mes/notifications/inbox' and r['status']==200 for r in responses['warehouse'][start:]);report['cases'].append({'case':'HTTP notification polling continues when websocket reconnection is blocked','passed':True})
            folder=a.stage/'checks/task10-pages';folder.mkdir(exist_ok=True)
            for role,page in pages.items():page.screenshot(path=str(folder/(role+'.png')),full_page=True)
            assert not report['pageErrors'],report['pageErrors']
        except Exception as e:report['error']=str(e)
        finally:
            browser.close()
            if stopped:subprocess.run(base+['start',stopped],capture_output=True,timeout=30)
    report['success']='error' not in report and len(report['cases'])==4;(a.stage/'checks/task10-browser.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf8');print(json.dumps(report,ensure_ascii=False));return 0 if report['success'] else 1
if __name__=='__main__':raise SystemExit(main())
