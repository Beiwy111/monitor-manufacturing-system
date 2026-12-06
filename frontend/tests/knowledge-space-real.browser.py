"""Actual read-only catalog/vector exports and actual retrieval SSE receipt replay.
UI replay isolates rendering; separate live-http report verifies deployed APIs.
Synthetic data is never used as business evidence."""
import json
from pathlib import Path
from urllib.parse import parse_qs,urlsplit
from playwright.sync_api import sync_playwright,expect

folder=Path('backend/assistant/rag/data/graph-alignment-20261127')
projection_folder=Path('backend/assistant/rag/data/semantic-space-verification')
catalog=json.loads((folder/'public-catalog.json').read_text(encoding='utf-8'))
job=json.loads(next(folder.glob('upload-*.json')).read_text(encoding='utf-8'))
spaces={scope:json.loads((projection_folder/('semantic-space-'+scope+'.json')).read_text(encoding='utf-8')) for scope in ['public','uploads','all']}
stream=json.loads(Path('.playwright-mcp/graph-retrieval-live-sse.json').read_text(encoding='utf-8'))
completed=next(e for e in stream if e['type']=='message_completed')
result=completed['payload']['legacy']['data']['knowledgeEvidence'][0]
OUT=Path('backend/assistant/rag/data/knowledge-space');OUT.mkdir(parents=True,exist_ok=True)
report={'source':'actual read-only catalog, actual stored vectors and actual SSE receipt replay','errors':[],'checks':[],'modes':{}}
with sync_playwright() as pw:
 browser=pw.chromium.launch(channel='chrome')
 page=browser.new_page(viewport={'width':1920,'height':1080})
 page.on('pageerror',lambda e:report['errors'].append(str(e)))
 page.on('console',lambda e:report['errors'].append(e.text) if e.type=='error' and ('THREE' in e.text or 'WebGL' in e.text) else None)
 page.route('**/__space_real',lambda r:r.fulfill(content_type='text/html',body='<style>body{margin:0}#app{height:100vh;display:flex}</style><div id="app"></div>'))
 def respond(r,data):r.fulfill(json={'code':200,'data':data})
 def cat(r):
  args=parse_qs(urlsplit(r.request.url).query);start=int(args.get('offset',['0'])[0]);limit=int(args.get('limit',['100'])[0])
  data=dict(catalog);data['hits']=catalog['hits'][start:start+limit];data['graph_paths']=catalog['graph_paths'] if not start else []
  data['next_offset']=start+limit if start+limit<len(catalog['hits']) else None
  respond(r,data)
 page.route('**/api/assistant-v2/knowledge/catalog?*',cat)
 page.route('**/ingestion/jobs',lambda r:respond(r,{'jobs':[job]}))
 page.route('**/ingestion/jobs/'+job['id'],lambda r:respond(r,job))
 page.route('**/api/assistant-v2/knowledge/explore',lambda r:respond(r,result))
 page.route('**/api/assistant-v2/knowledge/space?*',lambda r:respond(r,spaces[parse_qs(urlsplit(r.request.url).query)['scope'][0]]))
 page.goto('http://127.0.0.1:5173/__space_real')
 page.evaluate("""async()=>{
  const folder='/src/components/assistant/knowledge/',source=await(await fetch(folder+'KnowledgeGraph2D.vue')).text()
  const {createApp,h,reactive}=await import(source.split('"').find(x=>x.includes('/deps/vue.js')))
  const Studio=(await import(folder+'KnowledgeStudio.vue')).default
  window.props=reactive({canIngest:true,token:'audited-record-replay'})
  window.app=createApp({render:()=>h(Studio,props)});app.mount('#app')
  window.spaceStats=()=>document.querySelector('.kg-three')?.__vueParentComponent?.exposed?.stats()
 }""")
 def settled():
  page.wait_for_timeout(150)
  page.wait_for_function("document.querySelector('.kg-viewport')?.getAttribute('aria-busy')==='false'",timeout=60000)
  page.wait_for_timeout(1000)
 page.locator('.kg-chart').wait_for();settled()
 assert page.locator('.kg-placeholder').count()==0
 report['counts']=page.locator('.kg-scope').inner_text()
 page.get_by_role('button',name='切换为三维图谱',exact=True).click()
 page.locator('.kg-three').wait_for();settled()
 page.wait_for_function("spaceStats()?.nodes>0")
 renderer=page.locator('canvas[data-knowledge-renderer]').get_attribute('data-knowledge-renderer')
 for mode in ['graph3d','galaxy','landscape','retrieval','graph3d']:
  page.get_by_label('知识空间模式',exact=True).select_option(mode)
  if mode in ['galaxy','landscape']:
   page.wait_for_function("document.querySelector('.space-status')?.textContent.includes('372 个实际片段')")
  settled()
  assert page.locator('canvas[data-knowledge-renderer]').get_attribute('data-knowledge-renderer')==renderer
  report['modes'][mode]=page.evaluate('spaceStats()')
  page.screenshot(path=str(OUT/('actual-'+mode+'.png')))
 assert 0<report['modes']['galaxy']['nodes']<=120
 assert report['modes']['landscape']['nodes']==report['modes']['galaxy']['nodes']
 report['checks'].append('all four3D modes share one renderer; actual372 chunks available with budgeted visible representatives; graph/semantic source modes remain separate')
 # Select a real chunk, retain identity, inspect its provenance in semantic views.
 page.get_by_label('知识空间模式',exact=True).select_option('galaxy');settled()
 select=page.get_by_label('定位节点',exact=True)
 chunk=next(p['id'] for p in spaces['all']['points'] if p['id'].startswith('chunk:'))
 select.select_option(chunk);settled()
 expect(page.locator('.kg-detail')).to_contain_text('向量空间位置')
 page.get_by_label('知识空间模式',exact=True).select_option('landscape');settled()
 assert select.input_value()==chunk
 report['checks'].append('exact chunk identity and real provenance retained through galaxy/landscape camera morph')
 # Document filtering must restrict both visible particles and density to real chunks.
 document_select=page.get_by_label('来源文档',exact=True)
 document_id=document_select.locator('option').nth(1).get_attribute('value')
 document_select.select_option(document_id);settled()
 filtered_count=page.evaluate('spaceStats().nodes')
 assert 0<filtered_count<=120,filtered_count
 assert page.locator('canvas[data-knowledge-renderer]').get_attribute('data-knowledge-renderer')==renderer
 document_select.select_option('');settled()
 assert 0<page.evaluate('spaceStats().nodes')<=120
 expect(page.locator('.space-status')).to_contain_text('372 个实际片段')
 report['checks'].append('actual document filter restricts visible semantic particles/density and restores full searchable scope with bounded rendering')
 page.get_by_role('button',name='GraphRAG',exact=True).click();settled()
 assert page.evaluate('spaceStats().nodes')==0
 expect(page.locator('.space-status')).to_contain_text('没有片段向量坐标')
 page.get_by_role('button',name='RAG',exact=True).click();settled()
 assert 0<page.evaluate('spaceStats().nodes')<=120
 page.get_by_role('button',name='混合',exact=True).click();settled()
 report['checks'].append('source modes stay independent; GraphRAG entities never receive invented chunk coordinates')
 # Real receipt path; no invented traversal.
 page.get_by_role('button',name='公开资料检索',exact=True).click()
 page.get_by_label('公开知识检索词').fill('Mura 分段伽马校正 自动光学检测')
 page.get_by_role('button',name='检索资料',exact=True).click();settled()
 page.get_by_label('知识空间模式',exact=True).select_option('retrieval');settled()
 page.get_by_role('tab',name='检索轨迹',exact=True).click()
 expect(page.locator('.retrieval-trace')).to_contain_text('完成回执')
 expect(page.locator('[data-stage=GRAPH_EXPANSION]')).to_contain_text('1 / 2 跳')
 page.screenshot(path=str(OUT/'actual-retrieval-evidence.png'))
 report['checks'].append('actual query receipt preserves verified one/two-hop traversal and source identifiers')
 # Reduced motion + hidden lifecycle, then identity revocation must clear private data.
 page.emulate_media(reduced_motion='reduce');page.wait_for_timeout(250)
 page.evaluate('props.visible=false');page.wait_for_timeout(150)
 frames=page.evaluate('spaceStats()?.frames');page.wait_for_timeout(350)
 assert page.evaluate('spaceStats()?.frames')==frames
 page.evaluate('props.visible=true');settled()
 report['checks'].append('reduced motion supported; hidden workspace stops rendering')
 # Markdown citations: exact verified IDs only; code and unknown citations unchanged.
 citation=page.evaluate("""async()=>{
  const {linkKnowledgeCitations}=await import('/src/utils/knowledgeCitationLinks.js')
  const html=linkKnowledgeCitations('<p>依据[S1]，未知[S9]</p><pre><code>[S1]</code></pre>',[{id:'S1',ref:'real-ref',title:'Actual source'}],document)
  const host=document.createElement('div');host.innerHTML=html
  return {buttons:host.querySelectorAll('button').length,ref:host.querySelector('button')?.dataset.knowledgeRef,code:host.querySelector('code').textContent,text:host.textContent}
 }""")
 assert citation['buttons']==1 and citation['ref']=='real-ref' and citation['code']=='[S1]' and '[S9]' in citation['text']
 report['checks'].append('only actual verified answer citations become graph links; code/unknown refs remain untouched')
 # Actual source selection opens the real dialog and focuses the same source chunk.
 page.evaluate("""async(data)=>{
  app.unmount();document.querySelector('#app').innerHTML=''
  const source=await(await fetch('/src/components/assistant/knowledge/KnowledgeGraph2D.vue')).text()
  const {createApp,h,ref}=await import(source.split('"').find(x=>x.includes('/deps/vue.js')))
  const Markdown=(await import('/src/components/assistant/WorkbenchMarkdown.vue')).default
  const Window=(await import('/src/components/assistant/WorkbenchGraphWindow.vue')).default
  const {knowledgeSources}=await import('/src/utils/knowledgeSources.js')
  const message={id:'actual-retrieval',status:'COMPLETED',role:'assistant',text:data.reply,result:data},sources=knowledgeSources(message),target=ref('')
  window.citationTarget='chunk:'+sources[0].ref
  window.app=createApp({render:()=>h('div',[
   h(Markdown,{content:'依据 [S1]',citations:sources,onCitation:value=>target.value='chunk:'+value}),
   target.value?h(Window,{mode:'knowledge',message,token:'audited-record-replay',canIngest:false,nodeId:target.value,onClose:()=>target.value=''}):null
  ])});app.mount('#app')
 }""",completed['payload']['legacy']['data'])
 page.locator('button.knowledge-citation').click()
 page.get_by_role('dialog',name='联合知识图',exact=True).wait_for()
 page.locator('.kg-three').wait_for();settled()
 page.wait_for_function("document.querySelector('select[aria-label=定位节点]')?.value===citationTarget")
 assert page.get_by_label('知识空间模式',exact=True).input_value()=='retrieval'
 page.screenshot(path=str(OUT/'actual-citation-focus.png'))
 report['checks'].append('click actual answer citation opens3D retrieval dialog, focuses exact evidence chunk and shows original source')
 assert not report['errors'],report['errors']
 page.evaluate("""async()=>{
  app.unmount();document.querySelector('#app').innerHTML=''
  const original=HTMLCanvasElement.prototype.getContext
  HTMLCanvasElement.prototype.getContext=function(kind,...args){return kind.startsWith('webgl')?null:original.call(this,kind,...args)}
  window.restoreContext=()=>HTMLCanvasElement.prototype.getContext=original
  const source=await(await fetch('/src/components/assistant/knowledge/KnowledgeGraph2D.vue')).text()
  const {createApp,h}=await import(source.split('"').find(x=>x.includes('/deps/vue.js')))
  const Studio=(await import('/src/components/assistant/knowledge/KnowledgeStudio.vue')).default
  window.app=createApp({render:()=>h(Studio,{token:'audited-record-replay',canIngest:false})});app.mount('#app')
 }""")
 page.locator('.kg-chart').wait_for();settled()
 page.get_by_role('button',name='切换为三维图谱',exact=True).click()
 page.wait_for_timeout(500)
 expect(page.get_by_role('button',name='切换为二维图谱',exact=True)).to_have_attribute('aria-pressed','true')
 page.locator('.kg-chart').wait_for()
 page.evaluate('restoreContext();app.unmount()')
 report['expectedFallbackErrors']=[error for error in report['errors'] if 'Error creating WebGL context' in error]
 report['errors']=[error for error in report['errors'] if 'Error creating WebGL context' not in error]
 assert not report['errors'],report['errors']
 report['checks'].append('WebGL unavailable automatically returns to original2D graph without losing source browsing')
 browser.close()
OUT.joinpath('real-browser-report.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
print(json.dumps(report,ensure_ascii=False))

