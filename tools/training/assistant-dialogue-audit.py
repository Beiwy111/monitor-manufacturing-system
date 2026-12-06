"""Fresh browser context, real existing assistant, queries and unconfirmed preview only."""
import argparse,csv,json,time
from pathlib import Path
from playwright.sync_api import sync_playwright

def main():
    parser=argparse.ArgumentParser();parser.add_argument('--accounts',type=Path,required=True);parser.add_argument('--output',type=Path,required=True);parser.add_argument('--dispatch',default='');parser.add_argument('--confirmation-text');parser.add_argument('--base-url',default='http://127.0.0.1:5173');parser.add_argument('--confirmation-only',action='store_true')
    args=parser.parse_args();args.output.mkdir(parents=True,exist_ok=True)
    assert args.base_url in ('http://127.0.0.1:5173','http://127.0.0.1:28090')
    admin=next(r for r in csv.DictReader(args.accounts.open(encoding='utf-8-sig')) if r['username']=='admin')
    report={'originalServicesRestarted':False,'businessWritesConfirmed':False,'cases':[],'pageErrors':[]}
    with sync_playwright() as p:
        browser=p.chromium.launch(headless=True);context=browser.new_context(viewport={'width':1440,'height':1000},reduced_motion='reduce')
        context.add_init_script("""window.__gateWire=[]; const raw=window.fetch.bind(window);window.fetch=async(...a)=>{const r=await raw(...a);const u=String(a[0]);if(/(chat-entry|runs\\/stream|tasks\\/stream|operations\\/preview|orders\\/turn)/.test(u)){const c=r.clone();(async()=>{if(c.headers.get('content-type')?.includes('application/json')){window.__gateWire.push({type:'json-response',path:u,data:await c.json()});return}const reader=c.body.getReader(),d=new TextDecoder();let b='';while(true){const v=await reader.read();b+=d.decode(v.value||new Uint8Array(),{stream:!v.done});let i;while((i=b.indexOf('\\n'))>=0){let l=b.slice(0,i).trim();b=b.slice(i+1);if(l.startsWith('data:'))l=l.slice(5).trim();if(l&&l!='[DONE]'){try{window.__gateWire.push(JSON.parse(l))}catch{}}}if(v.done)break}})().catch(e=>window.__gateWire.push({type:'capture-error',message:String(e)}));}return r};""")
        page=context.new_page();page.on('pageerror',lambda e:report['pageErrors'].append(str(e)))
        try:
            page.goto(args.base_url+'/assistant',wait_until='domcontentloaded')
            page.get_by_placeholder('用户名',exact=True).fill(admin['username']);page.get_by_placeholder('密码',exact=True).fill(admin['password']);page.locator('button[type=submit]').click()
            page.wait_for_function("!!sessionStorage.getItem('token') && !location.pathname.includes('login')",timeout=45000)
            page.goto(args.base_url+'/assistant',wait_until='networkidle')
            questions=[('ordinary','请用一个简单例子解释生产计划和派工有什么区别，控制在三句话。'),('inventory','查询所有库存'),('confirmation',args.confirmation_text or '提醒派工 '+args.dispatch)]
            if args.confirmation_only:questions=questions[-1:]
            for index,(name,text) in enumerate(questions):
                if index:page.get_by_role('button',name='新对话',exact=False).click()
                page.evaluate('window.__gateWire=[]');start=time.monotonic()
                page.get_by_label('输入问题',exact=True).fill(text);page.get_by_label('发送问题',exact=True).click()
                last='';stable=0
                while time.monotonic()-start<180:
                    page.wait_for_timeout(300)
                    bubbles=page.locator('.workbench-message.assistant')
                    reply=bubbles.last.inner_text() if bubbles.count() else ''
                    busy=page.get_by_label('停止回答',exact=True).count()>0
                    stable=stable+1 if reply and reply==last and not busy else 0;last=reply
                    if stable>=5:break
                wire=page.evaluate('window.__gateWire');entry={'name':name,'query':text,'seconds':round(time.monotonic()-start,2),'reply':last,'eventTypes':sorted({str(e.get('type')) for e in wire})}
                (args.output/(name+'-events.json')).write_text(json.dumps(wire,ensure_ascii=False,indent=2),encoding='utf-8')
                page.screenshot(path=str(args.output/(name+'.png')),full_page=True)
                if name=='confirmation':
                    entry['requiresConfirmation']=bool(page.get_by_role('button',name='确认执行',exact=False).count() or page.get_by_role('button',name='确认提醒',exact=False).count())
                    entry['confirmButtonLabels']=page.locator('button').all_text_contents()
                entry['hasReply']=bool(last.strip());report['cases'].append(entry)
            report['completed']=all(x['hasReply'] and (x['name']!='confirmation' or x.get('requiresConfirmation')) for x in report['cases']) and not report['pageErrors']
        except Exception as error:report['completed']=False;report['error']=str(error);page.screenshot(path=str(args.output/'failure.png'),full_page=True)
        finally:context.close();browser.close();(args.output/'dialogue.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
    print(json.dumps({'completed':report.get('completed'),'cases':len(report['cases']),'error':report.get('error')},ensure_ascii=False))
    return 0 if report.get('completed') else 1
if __name__=='__main__':raise SystemExit(main())
