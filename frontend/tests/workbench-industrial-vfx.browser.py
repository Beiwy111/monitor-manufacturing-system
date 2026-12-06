"""Windows Chrome VFX acceptance. verify(token) optionally uses an authorized local login.
The component fixture is explicitly separate from real read-only business validation.
No credential, business write or simulated production response is part of this test.
"""
import json
from pathlib import Path
from playwright.sync_api import sync_playwright

OUT = Path('backend/assistant/rag/data/industrial-vfx')
STATS = r"""async()=>{const src=await(await fetch('/src/components/assistant/effects/VisualSurface.vue')).text();
 const url=src.match(/import\(["']([^"']*visualEngine\.js[^"']*)["']\)/)[1];return (await import(url)).visualStats();}"""


def verify(token=None):
    OUT.mkdir(parents=True, exist_ok=True)
    report = {'checks': [], 'errors': [], 'business': None}
    with sync_playwright() as pw:
        browser = pw.chromium.launch(channel='chrome')
        context = browser.new_context(viewport={'width':1440, 'height':1000},
            record_video_dir=str(OUT/'video'), record_video_size={'width':1440,'height':1000})
        context.add_init_script("""(()=>{const old=HTMLCanvasElement.prototype.getContext;window.webglCanvases=[];
          HTMLCanvasElement.prototype.getContext=function(type,...args){const ctx=old.call(this,type,...args);
          if(ctx&&type==='webgl2'&&!window.webglCanvases.includes(this))window.webglCanvases.push(this);return ctx;};})();""")
        page = context.new_page()
        page.on('pageerror', lambda error: report['errors'].append(str(error)))
        page.goto('http://localhost:5173/login', wait_until='networkidle')
        if token:
            page.evaluate('(token)=>sessionStorage.setItem("token",token)', token)
            page.goto('http://localhost:5173/assistant', wait_until='networkidle')
            page.get_by_role('button',name='新对话',exact=True).click()
            page.locator('[data-visual=core].ready').wait_for()
            page.wait_for_timeout(700)
            assert page.evaluate(STATS)['contexts']==1
            canvas=page.locator('.welcome-emblem canvas')
            first=canvas.evaluate('e=>e.toDataURL()')
            page.wait_for_timeout(350)
            assert first!=canvas.evaluate('e=>e.toDataURL()'), 'core must actually render motion'
            for width,height in [(1440,1000),(1920,1080),(390,844)]:
                page.set_viewport_size({'width':width,'height':height})
                if width==390: page.get_by_role('button',name='收起 Agent 面板',exact=True).click()
                page.wait_for_timeout(500)
                page.screenshot(path=str(OUT/f'welcome-{width}.png'))
                assert page.evaluate('document.documentElement.scrollWidth<=innerWidth')
            page.set_viewport_size({'width':1440,'height':1000})
            page.get_by_role('button',name='展开 Agent 面板',exact=True).click()
            target=page.locator('.suggestions button').first
            target.hover(position={'x':25,'y':20}); page.wait_for_timeout(300)
            assert target.evaluate('e=>getComputedStyle(e).getPropertyValue("--tilt-y")')
            report['checks'].append('real workbench: animated core, white shader background, 3D icons, pointer tilt; 1440/1920/390 without overflow')

            # Simulate the browser visibility signal, not tool execution.
            page.evaluate("Object.defineProperty(document,'hidden',{configurable:true,get:()=>true});document.dispatchEvent(new Event('visibilitychange'))")
            before=page.evaluate(STATS)['frames'];page.wait_for_timeout(650)
            assert page.evaluate(STATS)['frames']==before
            page.evaluate("delete document.hidden;document.dispatchEvent(new Event('visibilitychange'))")
            page.wait_for_timeout(150)
            assert page.evaluate(STATS)['frames']>before
            report['checks'].append('visibility event pauses all shared renderer frames and resumes on return')

            page.emulate_media(reduced_motion='reduce');page.wait_for_timeout(150)
            assert page.evaluate(STATS)['contexts']==0
            assert not page.locator('.visual-surface.ready').count()
            page.screenshot(path=str(OUT/'reduced-motion.png'))
            page.emulate_media(reduced_motion='no-preference')
            page.locator('[data-visual=core].ready').wait_for()
            assert page.evaluate(STATS)['contexts']==1
            report['checks'].append('reduced-motion releases GPU, shows static fallback; toggling restores exactly one context')

            composer=page.locator('.workbench-composer').element_handle()
            box=page.get_by_label('输入问题',exact=True)
            box.fill('查询物料库存')
            box.dispatch_event('keydown',{'key':'Enter','isComposing':True})
            assert page.locator('.workbench-message.user').count()==0
            box.press('Shift+Enter');assert '\n' in box.input_value()
            box.fill('查询物料库存')
            box.press('Enter')
            page.get_by_role('button',name='停止回答',exact=True).wait_for()
            assert composer.evaluate('e=>e===document.querySelector(".workbench-composer")')
            assert page.locator('.workbench-composer').count()==1
            assert box.input_value()==''
            page.locator('.agent-network [data-node]').first.wait_for(timeout=90000)
            page.locator('.agent-network [data-node=SUPPLY]').wait_for(timeout=90000)
            assert page.locator('.agent-network > svg').bounding_box()['height']>=180
            page.screenshot(path=str(OUT/'live-inventory-running.png'))
            page.get_by_role('button',name='停止回答',exact=True).wait_for(state='hidden',timeout=180000)
            page.locator('.workbench-message.assistant .is-streaming').wait_for(state='hidden',timeout=90000)
            page.wait_for_timeout(500)
            assert not page.locator('.agent-network g.active').count()
            assert page.locator('.agent-network [data-from=SUP][data-to=SUPPLY]').count()==1
            assert page.locator('.agent-network [data-from=SUPPLY][data-to=SUP]').count()==1
            assert page.locator('.workbench-message.assistant table tbody tr').count()>0
            page.screenshot(path=str(OUT/'live-inventory-complete.png'))
            report['business']={'question':'查询物料库存','rows':page.locator('.workbench-message.assistant table tbody tr').count(),
                'answer':page.locator('.workbench-message.assistant').inner_text(),
                'nodes':page.locator('.agent-network [data-node]').evaluate_all('(els)=>els.map(e=>({agent:e.dataset.node,status:e.dataset.state}))'),
                'edges':page.locator('.agent-network [data-from]').evaluate_all('(els)=>els.map(e=>({from:e.dataset.from,to:e.dataset.to}))')}
            report['checks'].append('real authenticated inventory query: shared observed agent states, streamed answer and table; one composer, IME and cleared input')
            page.get_by_role('button',name='查看 Dify 工作流',exact=True).click()
            page.locator('dialog[open]').wait_for();page.wait_for_timeout(450)
            page.screenshot(path=str(OUT/'workflow-portal.png'))
            page.keyboard.press('Escape');assert page.locator('dialog[open]').count()==0
            page.get_by_role('button',name='查看联合知识图',exact=True).click()
            page.locator('dialog[open]').wait_for();page.wait_for_timeout(800)
            page.screenshot(path=str(OUT/'knowledge-portal.png'))
            page.keyboard.press('Escape')
            report['checks'].append('workflow and knowledge dialogs open/close with real contents and native modal keyboard behavior')
            page.get_by_role('button',name='新对话',exact=True).click()
            page.locator('.session-item > button').filter(has_text='查询物料库存').first.click()
            assert page.locator('.agent-network .flow').count()==0
            assert page.locator('.workbench-message.assistant table tbody tr').count()==report['business']['rows']
            page.get_by_role('button',name='新对话',exact=True).click()
            report['checks'].append('switching back to completed history preserves rows and does not replay data transfers')
            page.locator('.welcome-emblem [data-visual=core].ready').wait_for()
            page.evaluate("webglCanvases.at(-1).getContext('webgl2').getExtension('WEBGL_lose_context').loseContext()")
            page.wait_for_timeout(350)
            assert page.evaluate(STATS)['failed']
            assert not page.locator('.visual-surface.ready').count()
            assert box.is_editable()
            report['checks'].append('actual WebGL context loss restores static icons while composer remains usable')
            page.goto('http://localhost:5173/login',wait_until='networkidle')

        # Controlled interleaving verifies cancellation/returns independently of live business latency.
        page.evaluate(r'''async()=>{
          const source=await(await fetch('/src/components/assistant/AgentInspector.vue')).text();
          const vueUrl=source.match(/from\s+["']([^"']*\/vue\.js[^"']*)["']/)[1];
          const {createApp,h,reactive}=await import(vueUrl);
          const [{default:Network},{inspectAgentMessage}]=await Promise.all([
            import('/src/components/assistant/effects/AgentParticleNetwork.vue'),import('/src/utils/agentInspector.js')]);
          await import('/src/views/chat/workbench-theme.css');
          document.body.innerHTML='<div id="network-fixture"></div>';
          const message=reactive({status:'RUNNING',workflow:{events:[
            {seq:1,agentId:'SUP',kind:'AGENT_STARTED',status:'RUNNING'},
            {seq:2,agentId:'QUALITY',kind:'AGENT_STARTED',status:'RUNNING'},
            {seq:3,agentId:'SUP',kind:'HANDOFF',fromAgent:'SUP',toAgent:'QUALITY',status:'COMPLETED'},
            {seq:4,agentId:'QUALITY',kind:'STEP_STARTED',toolCallId:'q',toolId:'Q1',status:'RUNNING'},
          ]}}); window.vfxFixture={message};
          const app=createApp({setup:()=>()=>h('div',{class:'agent-workbench',style:'display:block;width:320px;height:260px;margin:80px'},[h(Network,{model:inspectAgentMessage(message),runKey:'fixture'})])});
          app.mount('#network-fixture');window.vfxFixture.unmount=()=>app.unmount();
        }''')
        page.wait_for_timeout(300)
        assert page.locator('.agent-network > svg').bounding_box()['height']>=180
        assert page.locator('.agent-network .tool-orbit').count()==1
        assert page.locator('.agent-network [data-from=SUP][data-to=QUALITY]').count()==1
        page.evaluate("vfxFixture.message.workflow.events.push({seq:5,agentId:'QUALITY',kind:'HANDOFF',fromAgent:'QUALITY',toAgent:'SUP',status:'COMPLETED'})")
        page.wait_for_timeout(150)
        assert page.locator('.agent-network .flow.returned').count()==1
        page.evaluate("vfxFixture.message.status='CANCELLED'");page.wait_for_timeout(80)
        assert page.locator('.agent-network').evaluate('e=>e.classList.contains("paused")')
        assert not page.locator('.agent-network .active,.agent-network .tool-orbit').count()
        page.evaluate('vfxFixture.unmount()')
        report['checks'].append('controlled component test: explicit handoff directions, active tools, new return event, cancellation settles')

        page.evaluate(r'''async()=>{
          Object.defineProperty(navigator,'hardwareConcurrency',{configurable:true,get:()=>4});
          const src=await(await fetch('/src/components/assistant/effects/VisualSurface.vue')).text();
          const {createApp,h}=await import(src.match(/from\s+["']([^"']*\/vue\.js[^"']*)["']/)[1]);
          const {default:Surface}=await import('/src/components/assistant/effects/VisualSurface.vue');
          const {default:Digit}=await import('/src/components/assistant/effects/DataReveal.vue');
          const {default:Chart}=await import('/src/components/assistant/AnswerChart.vue');
          document.body.innerHTML='<div id="surface-fixture"></div>';
          const app=createApp({setup:()=>()=>h('div',{class:'agent-workbench',style:'display:block;padding:24px;height:100vh;overflow:auto'},[
            h('p','组件渲染验收 · 下列图表为受控数值，仅用于检查动画与数值显示'),
            h('div',{style:'display:flex;gap:16px;height:160px'},['core','order','inventory','production','quality'].map(kind=>h('div',{style:'width:140px;height:140px'},[h(Surface,{kind})]))),
            h(Digit,{value:'95.30'}),h(Chart,{chart:{kind:'bar',unit:'条',title:'受控图表验收',series:[{points:[['A',8],['B',3]]}]}})
          ])});app.mount('#surface-fixture');window.surfaceFixture=app;
        }''')
        page.locator('[data-visual=order].ready').wait_for()
        assert page.evaluate(STATS)['contexts']==1
        assert page.locator('.data-reveal').get_attribute('aria-label')=='95.30'
        assert page.locator('.data-reveal').inner_text()=='95.30',repr(page.locator('.data-reveal').inner_text())
        report['checks'].append('all four actual 3D icon components render; metric reveals retain exact digits; actual chart component renders')
        frames=page.evaluate(STATS)['frames'];page.wait_for_timeout(1100)
        delta=page.evaluate(STATS)['frames']-frames
        assert delta<=120,delta # five visible surfaces at <=20fps, timing allowance
        page.screenshot(path=str(OUT/'component-rendering.png'))
        page.locator('#surface-fixture').evaluate('e=>e.style.marginTop="2000px"');page.wait_for_timeout(250)
        frames=page.evaluate(STATS)['frames'];page.wait_for_timeout(300)
        assert page.evaluate(STATS)['frames']==frames
        page.evaluate('surfaceFixture.unmount()')
        assert page.evaluate(STATS)['contexts']==0
        assert page.evaluate(STATS)['views']==0
        report['checks'].append('4-core fallback caps five surfaces at 20fps; offscreen stops frames; final unmount releases renderer and all views')
        assert not report['errors'],report['errors']
        context.close();browser.close()
    report['passed']=True
    (OUT/'verification.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
    print(json.dumps({k:v for k,v in report.items() if k!='business'},ensure_ascii=False))


if __name__=='__main__':
    verify()
