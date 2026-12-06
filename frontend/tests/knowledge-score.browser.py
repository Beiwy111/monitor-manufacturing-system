"""Display a real authenticated MES query receipt; never synthesize its scores."""
import json
from pathlib import Path
from playwright.sync_api import sync_playwright,expect
root=Path('backend/assistant/rag/data/semantic-space-verification')
result=json.loads((root/'score-mes-result.json').read_text(encoding='utf-8'))
scored=next(hit for hit in result['hits'] if 'score' in hit)
unscored=next(hit for hit in result['hits'] if hit['retrieval_source']=='graph' and 'score' not in hit)
errors=[]
with sync_playwright() as pw:
 browser=pw.chromium.launch(channel='chrome')
 page=browser.new_page(viewport={'width':800,'height':950})
 page.on('pageerror',lambda error:errors.append(str(error)))
 page.route('**/__actual_scores',lambda route:route.fulfill(content_type='text/html',body='<meta charset="utf-8"><div id="app"></div>'))
 page.goto('http://127.0.0.1:5173/__actual_scores')
 page.evaluate("""async(bundle)=>{
  const folder='/src/components/assistant/knowledge/',source=await(await fetch(folder+'GraphNodeDetailPanel.vue')).text()
  const {createApp,h,reactive}=await import(source.split('"').find(x=>x.includes('/deps/vue.js')))
  const {verifiedPublicBundle}=await import('/src/utils/workbenchEvidence.js')
  const {knowledgeGraph,neighbors}=await import('/src/utils/workbenchGraph.js')
  const Panel=(await import(folder+'GraphNodeDetailPanel.vue')).default
  const graph=knowledgeGraph([verifiedPublicBundle(bundle)])
  window.state=reactive({id:''});window.actualGraph=graph
  const app=createApp({render:()=>h(Panel,{nodes:graph.nodes,selected:graph.nodes.find(n=>n.id===state.id),neighbors:state.id?neighbors(graph,state.id):[],pins:[],depth:1,path:[],trace:{},onFocus:id=>state.id=id})})
  app.mount('#app')
 }""",result)
 page.get_by_label('定位节点',exact=True).select_option('chunk:'+scored['evidence_ref'])
 expect(page.locator('.node-head')).to_contain_text('向量相似度：'+format(scored['score'],'.4f'))
 expect(page.locator('.node-head')).to_contain_text('非正确率或概率')
 expect(page.locator('.node-head')).to_contain_text('本次召回第 '+str(scored['retrieval_rank'])+' 位')
 page.screenshot(path=str(root/'actual-score-detail.png'))
 page.get_by_label('定位节点',exact=True).select_option('chunk:'+unscored['evidence_ref'])
 expect(page.locator('.node-head')).to_contain_text('图谱扩展命中；无独立向量评分')
 expect(page.locator('.node-head')).not_to_contain_text('向量相似度：')
 assert not errors,errors
 browser.close()
report={'source':'actual authenticated MES normalized receipt','scored':scored['score'],'rank':scored['retrieval_rank'],'graphOnlyUnscored':True,'errors':errors}
(root/'score-browser-verification.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
print(json.dumps(report,ensure_ascii=False))

