// UI integration check against an existing Vite server; all graph requests are test fixtures.
import { chromium, expect } from '@playwright/test'
const base=process.env.NEO4J_UI_TEST_URL||'http://127.0.0.1:5173'
const browser=await chromium.launch({headless:true,...(process.env.NEO4J_UI_BROWSER_CHANNEL?{channel:process.env.NEO4J_UI_BROWSER_CHANNEL}:{})})
const page=await browser.newPage({viewport:{width:1440,height:900}})
const errors=[]
page.on('pageerror',error=>errors.push(error.message))
const requests=[]
let fail=false
let large=false
const fixture=scope=>({source:'neo4j',scope,status:'READY',revision:'test',documents:[{id:'doc-1',title:'Test document'},{id:'doc-2',title:'Another document'}],
  nodes:[{id:'4:test:1',labels:['Document'],properties:{title:'Test document'}},{id:'4:test:2',labels:['Entity'],properties:{name:'Valve',quote:'<img src=x onerror=alert(1)>'}},{id:'4:test:3',labels:['Entity'],properties:{name:'Motor'}}],
  edges:[{id:'5:test:1',source:'4:test:1',target:'4:test:2',type:'MENTIONS',properties:{reviewStatus:'UNREVIEWED'}},{id:'5:test:2',source:'4:test:1',target:'4:test:2',type:'SUPPORTED_BY',properties:{quote:'proof'}}],
  counts:{nodes:3,edges:2,documents:2},truncated:true,limits:{nodes:2000,edges:5000}})
const largeFixture=scope=>{
  const nodes=Array.from({length:335},(_,i)=>({id:'large:'+i,labels:['GraphNode',i%20===0?'Document':'Chunk'],properties:{name:'Node '+i,page:i}}))
  const edges=nodes.filter((_,i)=>i%20!==0).map(node=>({id:'edge:'+node.id,source:'large:'+(Math.floor(Number(node.id.split(':')[1])/20)*20),target:node.id,type:'HAS_CHUNK',properties:{}}))
  return {...fixture(scope),nodes,edges,counts:{nodes:nodes.length,edges:edges.length,documents:17},truncated:false}
}
await page.route('**/api/assistant-v2/knowledge/neo4j?**',async route=>{
  const request=route.request(),url=new URL(request.url());requests.push({scope:url.searchParams.get('scope'),documentId:url.searchParams.get('documentId'),authorization:request.headers().authorization})
  await route.fulfill({status:fail?503:200,contentType:'application/json',body:JSON.stringify({code:200,data:(large?largeFixture:fixture)(url.searchParams.get('scope'))})})
})
await page.route(base+'/__neo4j_ui_test',route=>route.fulfill({contentType:'text/html',body:`<!doctype html><html><head><style>body{margin:0}#app{height:100vh;display:flex}</style></head><body><div id="app" class="ks-workspace"></div><script type="module">
import {createApp,reactive,h} from '/node_modules/.vite/deps/vue.js';
import * as echarts from '/node_modules/.vite/deps/echarts_core.js';
import Pane from '/src/components/assistant/knowledge/Neo4jWorkspace.vue';
import '/src/components/assistant/knowledge/knowledge-studio.css';
window.chart=()=>echarts.getInstanceByDom(document.querySelector('.neo-canvas'));
window.state=reactive({token:'test-mes-token',visible:true,publication:[],invalidation:[]});
createApp({setup:()=>()=>h(Pane,window.state)}).mount('#app');
</script></body></html>`}))
try {
  await page.goto(base+'/__neo4j_ui_test')
  await expect(page.locator('.neo-status')).toContainText('已载入 3 个节点 · 2 条关系')
  await expect(page.locator('.neo-status')).toContainText('不代表数据库总量')
  expect(requests[0]).toEqual({scope:'uploads',documentId:null,authorization:'Bearer test-mes-token'})
  await page.locator('.neo-layout-busy').waitFor({state:'hidden'})
  const graphCounts=await page.evaluate(()=>{const series=window.chart().getModel().getSeriesByIndex(0);return [series.getGraph().nodes.length,series.getGraph().edges.length]})
  expect(graphCounts).toEqual([3,1])
  await page.getByLabel('Neo4j 关系展示',{exact:true}).selectOption('all')
  await expect.poll(()=>page.evaluate(()=>window.chart().getModel().getSeriesByIndex(0).getGraph().edges.length)).toBe(2)
  const point=await page.evaluate(()=>{const chart=window.chart(),graphic=chart.getModel().getSeriesByIndex(0).getGraph().getNodeById('4:test:2').getGraphicEl();const position=graphic.transformCoordToGlobal(0,0),rect=document.querySelector('.neo-canvas').getBoundingClientRect();return {x:position[0]+rect.x,y:position[1]+rect.y}})
  await page.mouse.click(point.x,point.y)
  await expect(page.getByRole('heading',{name:'节点详情'})).toBeVisible()
  await expect(page.locator('.neo-properties')).toContainText('<img src=x onerror=alert(1)>')
  await expect(page.locator('.neo-properties img')).toHaveCount(0)
  await page.evaluate(()=>window.chart().trigger('click',{dataType:'edge',data:{rawId:'5:test:2'}}))
  await expect(page.getByRole('heading',{name:'关系详情'})).toBeVisible()
  await expect(page.locator('.neo-detail')).toContainText('SUPPORTED_BY')
  await expect(page.locator('.neo-detail')).toContainText('proof')
  await page.getByRole('searchbox').fill('Motor')
  await expect(page.locator('.neo-status')).toContainText('搜索显示 1 个节点 · 0 条关系')
  await page.getByRole('searchbox').fill('missing')
  await expect(page.getByRole('heading',{name:'未找到匹配节点或关系'})).toBeVisible()
  await page.getByRole('button',{name:'清除搜索'}).click()
  await page.getByLabel('按文档筛选 Neo4j 图谱').selectOption('doc-2')
  await expect.poll(()=>requests.at(-1).documentId).toBe('doc-2')
  await expect(page.locator('.neo-status')).toContainText('已载入 3 个节点')
  await page.getByRole('button',{name:'公共知识库',exact:true}).click()
  await expect.poll(()=>requests.at(-1).scope).toBe('public')
  expect(requests.at(-1).documentId).toBe(null)
  await expect(page.locator('.neo-status')).toContainText('已载入 3 个节点')
  const before=requests.length
  await page.evaluate(()=>window.state.publication.push({id:'published'}))
  await expect.poll(()=>requests.length).toBe(before+1)
  await expect(page.locator('.neo-status')).toContainText('已载入 3 个节点')
  large=true
  await page.getByRole('button',{name:'刷新',exact:true}).click()
  await expect(page.locator('.neo-status')).toContainText('已载入 335 个节点')
  await page.locator('.neo-layout-busy').waitFor({state:'hidden'})
  const bounds=()=>page.evaluate(()=>{
    const chart=window.chart(),series=chart.getModel().getSeriesByIndex(0),nodes=series.getGraph().nodes
    const points=nodes.map(node=>node.getGraphicEl().transformCoordToGlobal(0,0))
    return {count:nodes.length,layout:series.get('layout'),outside:points.filter(([x,y])=>x<10||y<10||x>chart.getWidth()-10||y>chart.getHeight()-10).length}
  })
  await expect.poll(async()=>(await bounds()).outside).toBe(0)
  expect(await bounds()).toMatchObject({count:335,layout:'none'})
  await page.getByRole('button',{name:'放大图谱'}).click()
  await page.getByRole('button',{name:'重置图谱视角'}).click()
  await expect.poll(async()=>(await bounds()).outside).toBe(0)
  const priorWidth=await page.evaluate(()=>window.chart().getWidth())
  await page.setViewportSize({width:1120,height:700})
  await expect.poll(()=>page.evaluate(()=>window.chart().getWidth())).toBeLessThan(priorWidth)
  await expect.poll(async()=>(await bounds()).outside).toBe(0)
  fail=true
  await page.getByRole('button',{name:'刷新',exact:true}).click()
  await expect(page.getByRole('alert')).toContainText('503')
  expect(errors).toEqual([])
  console.log('Neo4j UI passed: real canvas nodes/parallel edges, node click, escaped properties, edge details, search, filters, refresh, 503 error; all 335 disconnected force-layout node centers fit after load, reset and resize.')
} finally {await browser.close()}

