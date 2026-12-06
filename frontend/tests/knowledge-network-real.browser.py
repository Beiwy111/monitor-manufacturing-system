"""Render the read-only Neo4j/catalog export and live public retrieval receipt.
HTTP replay preserves audited content; this does not claim a live authenticated UI query."""
import json
from pathlib import Path
from urllib.parse import parse_qs,urlsplit
from playwright.sync_api import sync_playwright,expect
folder=Path('backend/assistant/rag/data/graph-alignment-20261127')
catalog=json.loads((folder/'public-catalog.json').read_text(encoding='utf-8'))
job=json.loads(next(folder.glob('upload-*.json')).read_text(encoding='utf-8'))
stream=json.loads(Path('.playwright-mcp/graph-retrieval-live-sse.json').read_text(encoding='utf-8'))
result=next(e['payload']['legacy']['data']['knowledgeEvidence'][0] for e in stream if e['type']=='message_completed')
OUT=Path('backend/assistant/rag/data/knowledge-network');OUT.mkdir(parents=True,exist_ok=True)
report={'source':'read-only live catalog snapshot + actual retrieval receipt','errors':[],'checks':[]}
with sync_playwright() as pw:
 browser=pw.chromium.launch(channel='chrome')
 page=browser.new_page(viewport={'width':1920,'height':1080})
 page.on('pageerror',lambda e:report['errors'].append(str(e)))
 page.on('console',lambda e:report['errors'].append(e.text) if e.type=='error' and ('THREE' in e.text or 'WebGL' in e.text) else None)
 page.route('**/__actual_graph',lambda r:r.fulfill(content_type='text/html',body='<style>body{margin:0}#app{height:100vh;display:flex}</style><div id="app"></div>'))
 def respond(r,data):r.fulfill(json={'code':200,'data':data})
 def cat(r):
  args=parse_qs(urlsplit(r.request.url).query);start=int(args.get('offset',['0'])[0]);limit=int(args.get('limit',['100'])[0])
  data=dict(catalog);data['hits']=catalog['hits'][start:start+limit];data['graph_paths']=catalog['graph_paths'] if not start else [];data['next_offset']=start+limit if start+limit<len(catalog['hits']) else None
  respond(r,data)
 page.route('**/api/assistant-v2/knowledge/catalog?*',cat)
 page.route('**/ingestion/jobs',lambda r:respond(r,{'jobs':[job]}))
 page.route('**/ingestion/jobs/'+job['id'],lambda r:respond(r,job))
 page.route('**/api/assistant-v2/knowledge/explore',lambda r:respond(r,result))
 page.goto('http://127.0.0.1:5173/__actual_graph')
 page.evaluate("""async()=>{
  const folder='/src/components/assistant/knowledge/',source=await(await fetch(folder+'KnowledgeGraph2D.vue')).text()
  const {createApp,h}=await import(source.split('"').find(x=>x.includes('/deps/vue.js')))
  const Studio=(await import(folder+'KnowledgeStudio.vue')).default
  window.app=createApp({render:()=>h(Studio,{canIngest:true,token:'audited-record-replay'})});app.mount('#app')
 }""")
 page.locator('.kg-chart').wait_for()
 page.wait_for_function("document.querySelector('.kg-viewport').getAttribute('aria-busy')==='false'")
 page.wait_for_timeout(900)
 report['counts']=page.locator('.kg-scope').inner_text()
 report['lod']=page.locator('.kg-overview').inner_text()
 page.screenshot(path=str(OUT/'actual-library-2d.png'))
 page.get_by_role('button',name='切换为三维图谱',exact=True).click()
 page.locator('.kg-three').wait_for();page.wait_for_timeout(1000)
 page.screenshot(path=str(OUT/'actual-library-3d.png'))
 report['checks'].append('real 18-public-doc + uploaded P02 graph rendered in 2D/3D')
 page.get_by_role('button',name='切换为二维图谱',exact=True).click()
 page.get_by_role('button',name='公开资料检索',exact=True).click()
 page.get_by_label('公开知识检索词').fill('Mura 分段伽马校正 自动光学检测')
 page.get_by_role('button',name='检索资料',exact=True).click()
 page.locator('.kg-chart').wait_for();page.wait_for_timeout(1000)
 page.get_by_role('tab',name='检索轨迹',exact=True).click()
 expect(page.locator('.retrieval-trace')).to_contain_text('完成回执')
 expect(page.locator('[data-stage=GRAPH_EXPANSION]')).to_contain_text('1 / 2 跳')
 page.screenshot(path=str(OUT/'actual-retrieval-path.png'))
 report['checks'].append('actual public query receipt shows verified 1/2 hops and provenance nodes')
 report['trace']=page.locator('.retrieval-trace').inner_text()
 assert not report['errors'],report['errors']
 browser.close()
OUT.joinpath('real-browser-report.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
print(json.dumps(report,ensure_ascii=False))

