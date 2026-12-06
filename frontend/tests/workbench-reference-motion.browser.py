"""Reference motion acceptance on real Vue components. Fixture events are not business evidence.

Run from repo root: python frontend/tests/workbench-reference-motion.browser.py
Optional verify(token) captures the authenticated workbench; no credentials are stored here.
"""
import json
from pathlib import Path
from playwright.sync_api import sync_playwright

OUT = Path('backend/assistant/rag/data/motion-refresh')


def verify(token=None):
    OUT.mkdir(parents=True, exist_ok=True)
    report = {'fixtureOnly': True, 'errors': [], 'checks': []}
    with sync_playwright() as pw:
        browser = pw.chromium.launch(channel='chrome')
        context = browser.new_context(viewport={'width': 1440, 'height': 1000}, reduced_motion='no-preference')
        page = context.new_page()
        page.on('pageerror', lambda error: report['errors'].append(str(error)))
        page.goto('http://localhost:5173/login', wait_until='networkidle')
        if token:
            page.evaluate('(token)=>sessionStorage.setItem("token",token)', token)
            page.goto('http://localhost:5173/assistant', wait_until='networkidle')
            page.get_by_role('button', name='新对话', exact=True).click()
            page.locator('.welcome-orbit').wait_for()
            page.wait_for_timeout(1300)
            for width, height in [(1440,1000),(1920,1080),(390,844)]:
                page.set_viewport_size({'width':width,'height':height})
                if width==390:
                    page.get_by_role('button',name='收起 Agent 面板',exact=True).click()
                page.screenshot(path=str(OUT/f'welcome-{width}.png'))
                assert page.evaluate('document.documentElement.scrollWidth <= innerWidth'), width
            page.set_viewport_size({'width':1440,'height':1000})
            page.get_by_role('button',name='展开 Agent 面板',exact=True).click()
            target=page.locator('.suggestions button').first
            target.hover()
            page.wait_for_timeout(300)
            assert target.evaluate('e=>getComputedStyle(e).transform') != 'none'
            page.screenshot(path=str(OUT/'welcome-hover.png'))
            page.emulate_media(reduced_motion='reduce')
            assert target.evaluate('e=>getComputedStyle(e).transform') == 'none'
            assert page.locator('.orbit-track').first.evaluate('e=>getComputedStyle(e).animationName') == 'none'
            report['checks'].append('authenticated welcome: 1440/1920/390, hover, reduced motion, no overflow')
            page.emulate_media(reduced_motion='no-preference')

        # Controlled state changes use the actual components and the shared timeline projection.
        page.evaluate(r'''async()=>{
          // Use Vite's exact versioned Vue URL so components and harness share rendering scope.
          const source=await (await fetch('/src/components/assistant/AgentCollaborationStream.vue')).text();
          const vueUrl=source.match(/from\s+["']([^"']*\/vue\.js[^"']*)["']/)[1];
          const {createApp,h,reactive,ref}=await import(vueUrl);
          await import('/src/views/chat/workbench-theme.css');
          const [{default:Flow},{default:Calc},{default:Inspector},{default:Composer}]=await Promise.all([
            import('/src/components/assistant/AgentCollaborationStream.vue'),
            import('/src/components/assistant/ProductionCalculationFlow.vue'),
            import('/src/components/assistant/AgentInspector.vue'),
            import('/src/components/assistant/WorkbenchComposer.vue')]);
          document.body.innerHTML='<div id="motion-fixture"></div>';
          const mount=document.querySelector('#motion-fixture');
          const message=reactive({status:'RUNNING',agents:[],workflow:{events:[
            {seq:1,agentId:'SUP',toolCallId:'plan',kind:'STEP_COMPLETED',status:'COMPLETED',label:'规划查询步骤',detail:'受控界面测试：已收到规划事件'},
            {seq:2,agentId:'SUPPLY',toolCallId:'stock',kind:'STEP_STARTED',status:'RUNNING',label:'核对库存与物料',detail:'受控界面测试：等待工具结果',toolId:'TASK_INVENTORY'},
            {seq:3,agentId:'SUPPLY',kind:'CALCULATION',key:'material',status:'RUNNING',label:'物料约束核算',detail:'等待实际计算完成事件'}]}});
          const text=ref('');window.fixture={message,events:[]};
          createApp({setup:()=>()=>h('div',{class:'agent-workbench',style:'height:100vh;padding:32px;display:block;overflow:auto'},[
            h('p',{style:'margin:0 0 20px;color:#657187;font-size:12px'},'组件状态验收 · 受控事件，仅用于验证动画，不代表业务执行'),
            h('div',{style:'display:grid;grid-template-columns:minmax(0,1fr) 300px;gap:32px;max-width:1200px;margin:auto'},[
              h('main',{style:'min-width:0'},[h(Calc,{message}),h(Flow,{message}),h(Composer,{modelValue:text.value,busy:false,canSend:!!text.value,'onUpdate:modelValue':v=>text.value=v,onSend:()=>window.fixture.events.push('send'),'onPaste-files':f=>window.fixture.events.push(f.length)})]),
              h(Inspector,{message})])])}).mount(mount);
        }''')
        page.wait_for_timeout(450)
        assert page.locator('.collaboration-entry.working').count()==1
        a=page.locator('.collaboration-entry.working').evaluate('e=>getComputedStyle(e,"::after").backgroundPosition')
        page.wait_for_timeout(240)
        b=page.locator('.collaboration-entry.working').evaluate('e=>getComputedStyle(e,"::after").backgroundPosition')
        assert a!=b, 'connection must move while running'
        page.screenshot(path=str(OUT/'controlled-running.png'))
        node=page.locator('.calculation-node').element_handle()
        page.evaluate('''()=>{
          fixture.message.workflow.events.push({seq:4,agentId:'SUPPLY',toolCallId:'stock',kind:'STEP_COMPLETED',status:'COMPLETED',label:'核对库存与物料',detail:'受控测试完成事件'});
          fixture.message.workflow.events.push({seq:5,agentId:'SUPPLY',kind:'CALCULATION',key:'material',status:'COMPLETED',label:'物料约束核算',detail:'受控测试完成事件'});
          fixture.message.status='COMPLETED';
        }''')
        page.wait_for_timeout(500)
        assert not page.locator('.collaboration-entry.working').count()
        assert node.evaluate('e=>e===document.querySelector(".calculation-node")'), 'stable node identity'
        assert not page.locator('.calculation-node.running').count()
        assert page.locator('.collaboration-stream').get_attribute('open') is None
        report['checks'].append('running signal moves; completed events settle and collapse without replacing node')
        page.evaluate('''()=>{fixture.message.status='RUNNING';fixture.message.workflow.events.push(
          {seq:6,agentId:'PRODUCTION',toolCallId:'production',kind:'STEP_STARTED',status:'RUNNING',label:'受控取消测试'},
          {seq:7,agentId:'PRODUCTION',kind:'CALCULATION',key:'capacity',status:'RUNNING',label:'受控产能计算'}); }''')
        page.wait_for_timeout(50)
        page.emulate_media(reduced_motion='reduce')
        assert page.locator('.collaboration-entry.working').evaluate('e=>getComputedStyle(e,"::after").animationName')=='none'
        assert page.locator('.calculation-node.running').evaluate('e=>getComputedStyle(e,"::after").animationName')=='none'
        page.evaluate("fixture.message.status='CANCELLED'")
        page.wait_for_timeout(50)
        assert not page.locator('.collaboration-entry.working,.calculation-node.running').count()
        report['checks'].append('reduced motion and cancelled states have no moving signal')
        box=page.get_by_label('输入问题',exact=True)
        box.fill('中文输入测试')
        box.dispatch_event('keydown',{'key':'Enter','isComposing':True})
        assert page.evaluate('fixture.events.length')==0
        box.press('Shift+Enter')
        assert '\n' in box.input_value()
        box.press('Enter')
        assert page.evaluate('fixture.events')==['send']
        report['checks'].append('IME Enter protected, Shift+Enter newline, Enter sends')
        assert not report['errors'],report['errors']
        browser.close()
    report['passed']=True
    (OUT/'verification.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
    print(json.dumps(report,ensure_ascii=False))


if __name__=='__main__':
    verify()
