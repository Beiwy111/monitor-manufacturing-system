"""Browser interaction with audited real exports. No database mutations or invented facts."""
import json
from pathlib import Path
from urllib.parse import parse_qs, urlsplit
from playwright.sync_api import sync_playwright, expect

folder=Path('backend/assistant/rag/data/graph-alignment-20261127')
catalog=json.loads((folder/'public-catalog.json').read_text(encoding='utf-8'))
job=json.loads((folder/'upload-89d71792072a459abdd9da935efe4763.json').read_text(encoding='utf-8'))
projection=Path('backend/assistant/rag/data/semantic-space-verification')
spaces={scope:json.loads((projection/f'semantic-space-{scope}.json').read_text(encoding='utf-8')) for scope in ['public','uploads','all']}
OUT=Path('backend/assistant/rag/data/knowledge-budget');OUT.mkdir(parents=True,exist_ok=True)
report={'source':'actual authorized catalog and upload export replay, no live database writes','checks':[],'errors':[]}
with sync_playwright() as pw:
 browser=pw.chromium.launch(channel='chrome')
 page=browser.new_page(viewport={'width':1920,'height':1080})
 page.on('pageerror',lambda e:report['errors'].append(str(e)))
 page.route('**/__budget_test',lambda r:r.fulfill(content_type='text/html',body='<meta charset="utf-8"><style>body{margin:0}#app{height:100vh;display:flex}</style><div id="app"></div>'))
 def respond(r,data):r.fulfill(json={'code':200,'data':data})
 def cat(r):
  args=parse_qs(urlsplit(r.request.url).query);start=int(args.get('offset',['0'])[0]);limit=int(args.get('limit',['100'])[0])
  data=dict(catalog);data['hits']=catalog['hits'][start:start+limit];data['graph_paths']=catalog['graph_paths'] if not start else []
  data['next_offset']=start+limit if start+limit<len(catalog['hits']) else None;respond(r,data)
 page.route('**/api/assistant-v2/knowledge/catalog?*',cat)
 page.route('**/ingestion/jobs',lambda r:respond(r,{'jobs':[job]}))
 page.route('**/ingestion/jobs/'+job['id'],lambda r:respond(r,job))
 page.route('**/api/assistant-v2/knowledge/space?*',lambda r:respond(r,spaces[parse_qs(urlsplit(r.request.url).query)['scope'][0]]))
 page.goto('http://127.0.0.1:5173/__budget_test')
 page.evaluate("""async()=>{
  const folder='/src/components/assistant/knowledge/',source=await(await fetch(folder+'KnowledgeGraph2D.vue')).text()
  const dep=name=>source.split('"').find(x=>x.includes('/deps/'+name+'.js'))
  const {createApp,h}=await import(dep('vue'))
  const {getInstanceByDom}=await import(dep('echarts_core'))
  const Studio=(await import(folder+'KnowledgeStudio.vue')).default
  window.app=createApp({render:()=>h(Studio,{canIngest:true,token:'authorized-export-replay'})});app.mount('#app')
  window.control=()=>document.querySelector('.kg-viewport').__vueParentComponent.exposed
  window.snapshot=()=>control().displayStats()
  window.chart=()=>getInstanceByDom(document.querySelector('.kg-chart'))
  window.pointOf=id=>{const node=chart().getModel().getSeriesByIndex(0).getGraph().getNodeById(id);return node.getGraphicEl()?.transformCoordToGlobal(0,0)||chart().convertToPixel({seriesIndex:0},node.getLayout())}
  window.overlaps=()=>{
   const graph=chart().getModel().getSeriesByIndex(0).getGraph(),rows=[]
   graph.eachNode(n=>{if(n.id.startsWith('__bounds'))return;const el=n.getGraphicEl(),p=el?.transformCoordToGlobal(0,0)||chart().convertToPixel({seriesIndex:0},n.getLayout()),s=n.getVisual('symbolSize'),scale=el?.getGlobalScale?.()||[1,1];rows.push({id:n.id,p,r:(Array.isArray(s)?Math.max(...s):s)/2*Math.min(Math.abs(scale[0]),Math.abs(scale[1]))})})
   let pairs=0;for(let i=0;i<rows.length;i++)for(let j=i+1;j<rows.length;j++)if(Math.hypot(rows[i].p[0]-rows[j].p[0],rows[i].p[1]-rows[j].p[1])<rows[i].r+rows[j].r)pairs++
   return {nodes:rows.length,pairs}
  }
 }""")
 def settled():
  page.wait_for_timeout(350)
  page.wait_for_function("document.querySelector('.kg-viewport')?.getAttribute('aria-busy')==='false'",timeout=90000)
  page.wait_for_timeout(800)
 def bounded(name):
  data=page.evaluate('snapshot()')
  assert len(data['nodes'])<=120,(name,len(data['nodes']))
  assert len(data['edges'])<=180,(name,len(data['edges']))
  report[name]={'nodes':len(data['nodes']),'edges':len(data['edges']),'aggregates':sum(n['type']=='community' for n in data['nodes']),'budget':data.get('budget')}
  return data
 def click_node(node_id):
  pos=page.evaluate('(id)=>pointOf(id)',node_id);box=page.locator('.kg-chart').bounding_box()
  page.mouse.click(box['x']+pos[0],box['y']+pos[1]);settled()
 page.locator('.kg-chart').wait_for();settled()
 initial=bounded('default')
 assert 60<=len(initial['nodes'])<=120
 report['default']['overlap']=page.evaluate('overlaps()')
 assert report['default']['overlap']['pairs']==0,report['default']
 page.screenshot(path=str(OUT/'default-2d.png'))
 report['checks'].append('Real combined graph has rich bounded default with no node-symbol overlaps')
 group=next(n for n in initial['nodes'] if n['type']=='community' and n.get('count',0)>16)
 before={n['id'] for n in initial['nodes'] if n['type']!='community'}
 click_node(group['id']);expanded=bounded('expanded')
 newly={n['id'] for n in expanded['nodes'] if n['type']!='community'}-before
 newly_in_group=newly.intersection(group['memberIds'])
 assert 0<expanded['budget']['expandedNodes']<=16,expanded['budget']
 assert 0<len(newly_in_group)<=48,(len(newly_in_group),group['id'])
 page.get_by_role('group',name='已展开的节点组').get_by_role('button').first.click();settled()
 assert not page.evaluate('snapshot().expansionCounts')
 report['checks'].append('Aggregate click releases at most16 group members plus bounded provenance; group can be folded independently')
 search=page.get_by_label('搜索图谱节点',exact=True)
 search.fill('Mura');settled()
 assert '无匹配' not in page.locator('.match-count').inner_text()
 searched=bounded('searched')
 expect(page.locator('.kg-detail')).to_contain_text('Mura')
 page.screenshot(path=str(OUT/'searched-2d.png'))
 report['checks'].append('Real Mura search reaches matching node, provenance details and bounded local display')
 search.fill('');settled()
 local=bounded('local')
 assert local['budget']['firstHopAdded']<=16
 assert local['budget']['localAdded']<=48
 blank=page.locator('.kg-chart').bounding_box();page.mouse.click(blank['x']+8,blank['y']+8);settled()
 assert page.get_by_label('定位节点',exact=True).input_value()==''
 assert not page.evaluate('snapshot().expansionCounts')
 report['checks'].append('Single-node inspection remains local; blank click restores global without resetting filters')
 initial=bounded('reset')
 page.get_by_role('button',name='切换为三维图谱',exact=True).click();page.locator('.kg-three').wait_for();settled()
 three=bounded('three')
 assert {n['id'] for n in initial['nodes']}=={n['id'] for n in three['nodes']}
 page.screenshot(path=str(OUT/'default-3d.png'))
 report['checks'].append('2D and3D default use identical budgeted node IDs')
 page.get_by_role('button',name='放大图',exact=True).click();page.get_by_role('button',name='放大图',exact=True).click();settled();bounded('zoomed3d')
 page.get_by_role('button',name='放大图',exact=True).click();settled();bounded('close3d')
 report['checks'].append('Near zoom stays bounded rather than expanding all662 nodes')
 page.get_by_label('知识空间模式',exact=True).select_option('galaxy');settled()
 projected=page.evaluate('control().stats()')
 assert 0<projected['nodes']<=120,projected
 report['semantic']=projected
 report['checks'].append('Real embedding galaxy also respects visual budget; full projection retained for searching')
 page.get_by_label('知识空间模式',exact=True).select_option('graph3d');page.get_by_role('button',name='切换为二维图谱',exact=True).click();settled()
 page.get_by_role('button',name='RAG',exact=True).click();settled();bounded('rag')
 page.get_by_role('button',name='GraphRAG',exact=True).click();settled();bounded('graph')
 page.screenshot(path=str(OUT/'graphrag-2d.png'))
 report['checks'].append('RAG/GraphRAG switches preserve bounded views and full detail search')
 page.evaluate('app.unmount()');assert page.locator('canvas').count()==0
 browser.close()
OUT.joinpath('browser-report.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
print(json.dumps(report,ensure_ascii=False));assert not report['errors'],report['errors']
