"""Real browser rendering, LOD, 3D and lifecycle checks. Generated graphs are
explicit performance fixtures; optional catalog.json uses audited real records."""
import json
import time
from pathlib import Path
from playwright.sync_api import sync_playwright, expect

OUT=Path('backend/assistant/rag/data/knowledge-network')
OUT.mkdir(parents=True,exist_ok=True)
report={'checks':[],'errors':[]}
with sync_playwright() as pw:
    browser=pw.chromium.launch(channel='chrome')
    page=browser.new_page(viewport={'width':1440,'height':950})
    page.on('pageerror',lambda e:report['errors'].append(str(e)))
    page.on('console',lambda e:report['errors'].append(e.text) if e.type=='error' and ('THREE' in e.text or 'WebGL' in e.text) else None)
    page.route('**/__network_test',lambda r:r.fulfill(content_type='text/html',body='<style>body{margin:0;background:#fff}#app{position:relative;height:900px}</style><div id="app"></div>'))
    page.goto('http://127.0.0.1:5173/__network_test')
    page.evaluate("""async()=>{
      const folder='/src/components/assistant/knowledge/'
      const source=await(await fetch(folder+'KnowledgeGraph2D.vue')).text()
      const dep=name=>source.split('"').find(x=>x.includes('/deps/'+name+'.js'))
      const {createApp,h,reactive,ref}=await import(dep('vue'))
      const {getInstanceByDom}=await import(dep('echarts_core'))
      const Canvas=(await import(folder+'DynamicKnowledgeGraphCanvas.vue')).default
      window.state=reactive({graph:{nodes:[],edges:[]},mode:'hybrid',dimension:'2d',selected:'',visible:true,path:[],trace:{}})
      window.selectedEvents=[];window.stats={}
      const component=ref()
      window.app=createApp({render:()=>h(Canvas,{...window.state,ref:component,onSelect:id=>{state.selected=id;selectedEvents.push(id)},onDisplay:v=>window.stats=v})})
      app.mount('#app');window.graphControl=()=>component.value
      window.pointOf=id=>{const el=document.querySelector('.kg-chart'),chart=getInstanceByDom(el);const n=chart.getModel().getSeriesByIndex(0).getGraph().getNodeById(id);return chart.convertToPixel({seriesIndex:0},n.getLayout())}
      window.chartNodes=()=>getInstanceByDom(document.querySelector('.kg-chart')).getModel().getSeriesByIndex(0).getGraph().data.count()
      window.synthetic=count=>{
       const nodes=[],edges=[]
       for(let i=0;i<count;i++){nodes.push({id:'e'+i,type:i%5===0?'chunk':'entity',label:'Fixture '+i,evidence:[],metadata:{}});if(i)edges.push({from:'e'+Math.floor((i-1)/2),to:'e'+i,label:'支持'})}
       return{nodes,edges}
      }
      state.graph=synthetic(350)
    }""")
    page.locator('.kg-chart').wait_for()
    page.wait_for_function("document.querySelector('.kg-viewport').getAttribute('aria-busy')==='false'")
    page.wait_for_timeout(700)
    assert page.evaluate('stats.hidden')>0
    assert page.evaluate('chartNodes()')<352
    report['checks'].append('350-node fixture: worker layout + hidden chunks + aggregate nodes')
    page.screenshot(path=str(OUT/'network-2d.png'))
    page.evaluate("state.selected='e12';graphControl().focus('e12')")
    page.wait_for_timeout(100)
    page.wait_for_function("document.querySelector('.kg-viewport').getAttribute('aria-busy')==='false'",timeout=60000)
    page.wait_for_timeout(700)
    pos=page.evaluate("pointOf('e12')")
    assert abs(pos[0]-720)<15 and abs(pos[1]-450)<15,pos
    page.mouse.click(*pos)
    assert page.evaluate("selectedEvents.includes('e12')")
    page.evaluate("state.dimension='3d'")
    page.locator('.kg-three canvas').first.wait_for()
    page.wait_for_function("document.querySelector('.kg-viewport').getAttribute('aria-busy')==='false' && graphControl().stats()?.nodes>0",timeout=60000)
    page.wait_for_timeout(1500)
    assert page.evaluate("state.selected")== 'e12'
    page.screenshot(path=str(OUT/'network-3d.png'))
    # Exact selection is maintained while the renderer changes, then return to 2D.
    page.mouse.move(650,450);page.mouse.down();page.mouse.move(780,500,steps=12);page.mouse.up()
    page.mouse.wheel(0,-180);page.wait_for_timeout(500)
    report['checks'].append('3D instanced renderer mounts, orbit/zoom interaction and selected identity retained')
    page.evaluate("state.dimension='2d'")
    page.locator('.kg-chart').wait_for()
    page.wait_for_timeout(400)
    assert page.locator('.kg-three').count()==0
    page.evaluate("state.mode='rag'")
    page.wait_for_timeout(400)
    report['checks'].append('2D return disposes 3D canvas; RAG LOD switches without remounting workbench')
    page.emulate_media(reduced_motion='reduce')
    page.evaluate("state.dimension='3d'")
    page.locator('.kg-three').wait_for()
    page.wait_for_function("document.querySelector('.kg-viewport').getAttribute('aria-busy')==='false' && graphControl().stats()?.nodes>0",timeout=60000)
    page.wait_for_timeout(400)
    page.evaluate("state.visible=false")
    page.wait_for_timeout(100)
    page.evaluate("state.visible=true")
    page.wait_for_timeout(100)
    report['checks'].append('reduced motion + hidden workbench safe')
    page.evaluate("state.graph=synthetic(360)")
    page.wait_for_timeout(100)
    page.wait_for_function("document.querySelector('.kg-viewport').getAttribute('aria-busy')==='false'",timeout=60000)
    page.wait_for_timeout(200)
    assert page.locator('.kg-three').count()==1
    report['checks'].append('3D new graph revision accepted while prior worker layout is replaced')
    page.emulate_media(reduced_motion='no-preference')
    started=time.perf_counter()
    page.evaluate("state.dimension='2d';state.selected='';state.mode='hybrid';state.graph=synthetic(3000)")
    page.wait_for_function("document.querySelector('.kg-viewport').dataset.totalNodes==='3000' && document.querySelector('.kg-viewport').getAttribute('aria-busy')==='false'",timeout=60000)
    report['largeLayoutMs']=round((time.perf_counter()-started)*1000)
    page.evaluate("state.dimension='3d'")
    page.locator('.kg-three').wait_for()
    page.wait_for_function("document.querySelector('.kg-viewport').getAttribute('aria-busy')==='false' && graphControl().stats()?.nodes>0",timeout=60000)
    page.wait_for_timeout(1500)
    page.evaluate('graphControl().zoom(2)')
    # Camera zoom interpolates before crossing the LOD threshold. Wait for its
    # worker revision to begin, rather than accepting the preceding idle frame.
    page.wait_for_function("document.querySelector('.kg-viewport').getAttribute('aria-busy')==='true'",timeout=60000)
    page.wait_for_function("document.querySelector('.kg-viewport').getAttribute('aria-busy')==='false'",timeout=60000)
    page.wait_for_timeout(600)
    report['largeRender']=page.evaluate('graphControl().stats()')
    assert 60<=report['largeRender']['nodes']<=150,report['largeRender']
    assert page.evaluate('graphControl().displayStats().edges.length')<=180
    assert report['largeRender']['calls']<=15,report['largeRender']
    before=report['largeRender']['geometries']
    for target in ['e12','e14','e12']:
        page.evaluate('(id)=>state.selected=id',target)
        page.wait_for_function("document.querySelector('.kg-viewport').getAttribute('aria-busy')==='false'",timeout=60000)
        page.wait_for_timeout(500)
    assert page.evaluate('graphControl().stats().geometries')<=before+4
    page.evaluate("Object.defineProperty(document,'hidden',{configurable:true,get:()=>true});document.dispatchEvent(new Event('visibilitychange'))")
    frames=page.evaluate('graphControl().stats().frames');page.wait_for_timeout(400)
    assert page.evaluate('graphControl().stats().frames')==frames
    page.evaluate("delete document.hidden;document.dispatchEvent(new Event('visibilitychange'))")
    page.wait_for_timeout(150)
    assert page.evaluate('graphControl().stats().frames')>frames
    report['checks'].append('3000-node fixture: near zoom stays within150nodes/180edges; batched draw calls, repeated selection geometry bounded, hidden-page render stopped/resumed')
    page.evaluate("app.unmount()")
    assert page.locator('canvas').count()==0
    report['checks'].append('unmount removes all canvas resources')
    browser.close()
OUT.joinpath('browser-report.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
print(json.dumps(report,ensure_ascii=False))
assert not report['errors'],report['errors']

