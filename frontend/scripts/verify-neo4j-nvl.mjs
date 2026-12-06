import { fileURLToPath } from 'node:url'
// Live, authenticated verification. No network fixtures or synthetic graph data.
// Optional NVL_VERIFY_UPLOAD points to a real document to publish in the caller's private library.
import { chromium } from '@playwright/test'
import assert from 'node:assert/strict'
import { mkdir, writeFile } from 'node:fs/promises'
import { resolve, basename } from 'node:path'

const origin=process.env.NVL_VERIFY_ORIGIN||'http://127.0.0.1:5175'
const output=resolve(process.env.NVL_VERIFY_OUTPUT||fileURLToPath(new URL('../node_modules/.cache/mes/nvl-verification', import.meta.url)))
await mkdir(output,{recursive:true})
const evidence={checks:[],errors:[]}
const browser=await chromium.launch({channel:'msedge',headless:true,args:['--use-angle=d3d11','--enable-gpu','--ignore-gpu-blocklist']})
evidence.browser=browser.version()
const page=await browser.newPage({viewport:{width:1600,height:1000}})
page.setDefaultTimeout(20000)
page.on('pageerror',error=>evidence.errors.push(error.message))
const record=(name,data={})=>{evidence.checks.push({name,...data});console.log(JSON.stringify({name,...data}))}
const inspect=()=>page.evaluate(()=>({nodes:window.__Nvl_dumpNodes('mes-neo4j').map(({id,x,y,clientPosition,selected})=>({id,x,y,clientPosition,selected})),relationships:window.__Nvl_dumpRelationships('mes-neo4j'),zoom:window.__Nvl_getZoomLevel('mes-neo4j')}))
const snapshot=()=>page.evaluate(async()=>{
  const response=await fetch('/api/assistant-v2/knowledge/neo4j?scope=uploads',{headers:{Authorization:'Bearer '+sessionStorage.getItem('token')}})
  const result=await response.json()
  if(result.code!==200)throw new Error('Authorized Neo4j snapshot unavailable: '+result.code)
  return result.data
})
try{
  await page.goto(origin+'/login')
  await page.getByPlaceholder('用户名').fill(process.env.NVL_VERIFY_USER||'admin')
  await page.getByPlaceholder('密码').fill(process.env.NVL_VERIFY_PASSWORD||'123456')
  await page.getByRole('button',{name:'登录',exact:true}).click()
  await page.waitForURL(url=>!url.pathname.includes('/login'))
  await page.goto(origin+'/assistant')
  await page.getByRole('button',{name:'查看联合知识图'}).click()
  await page.getByRole('button',{name:'Neo4j',exact:true}).click()
  await page.waitForFunction(()=>window.__Nvl_dumpNodes?.('mes-neo4j')?.length>0)
  await page.waitForTimeout(1500)
  const actual=await snapshot(),initial=await inspect()
  const ids=new Set(actual.nodes.map(n=>n.id)),edges=new Map(actual.edges.map(e=>[e.id,e]))
  assert.ok(initial.nodes.every(n=>ids.has(n.id)))
  assert.ok(initial.relationships.every(e=>edges.has(e.id)&&edges.get(e.id).source===e.from&&edges.get(e.id).target===e.to))
  record('real-data-and-native-renderer',{databaseNodes:actual.nodes.length,databaseEdges:actual.edges.length,overviewNodes:initial.nodes.length})
  await page.getByRole('button',{name:'重置图谱视角'}).click()
  await page.waitForTimeout(700)
  await page.screenshot({path:resolve(output,'overview.png')})
  if(process.env.NVL_VERIFY_INTERACTIONS){
    const box=await page.locator('.neo-canvas').boundingBox()
    const visible=node=>node.clientPosition.x>100&&node.clientPosition.x<box.width-100&&node.clientPosition.y>70&&node.clientPosition.y<box.height-100
    let state=await inspect()
    const node=state.nodes.find(visible),point=node.clientPosition
    assert.ok(node)
    await page.mouse.move(box.x+point.x,box.y+point.y)
    await page.waitForFunction(()=>document.querySelector('.neo-hover')?.textContent.length>0)
    await page.mouse.click(box.x+point.x,box.y+point.y)
    await page.waitForFunction(id=>window.__Nvl_dumpNodes('mes-neo4j').some(n=>n.id===id&&n.selected),node.id)
    await page.mouse.move(box.x+point.x,box.y+point.y);await page.mouse.down()
    await page.mouse.move(box.x+point.x+70,box.y+point.y+35,{steps:12});await page.mouse.up()
    const moved=(await inspect()).nodes.find(n=>n.id===node.id)
    assert.ok(Math.hypot(moved.x-node.x,moved.y-node.y)>10)
    record('native-node-hover-click-drag')
    state=await inspect()
    await page.mouse.move(box.x+30,box.y+90);await page.mouse.down()
    await page.mouse.move(box.x+90,box.y+120,{steps:12});await page.mouse.up()
    const panned=await inspect(),reference=panned.nodes.find(n=>n.id===node.id)
    assert.ok(Math.abs(reference.clientPosition.x-moved.clientPosition.x)>20)
    record('native-canvas-pan')
    const pairs=new Map(),nodes=new Map(panned.nodes.map(n=>[n.id,n]))
    for(const edge of panned.relationships){const key=[edge.from,edge.to].sort().join('|');pairs.set(key,(pairs.get(key)||0)+1)}
    const edge=panned.relationships.find(e=>e.from!==e.to&&pairs.get([e.from,e.to].sort().join('|'))===1&&visible(nodes.get(e.from))&&visible(nodes.get(e.to)))
    assert.ok(edge,'Requires one visible real relationship without parallel edges')
    const a=nodes.get(edge.from).clientPosition,b=nodes.get(edge.to).clientPosition
    await page.mouse.click(box.x+(a.x+b.x)/2,box.y+(a.y+b.y)/2)
    await page.waitForFunction(id=>window.__Nvl_dumpRelationships('mes-neo4j').some(e=>e.id===id&&e.selected),edge.id)
    assert.ok((await page.locator('.neo-detail').innerText()).includes('关系详情'))
    record('native-relationship-click',{id:edge.id,type:edge.type})
    await page.screenshot({path:resolve(output,'relationship.png')})
  }
  const candidate=actual.nodes.find(n=>n.labels.includes('UploadEntity')&&n.properties.name==='YOLO-DEI')||actual.nodes.find(n=>n.labels.some(l=>l.endsWith('Entity')))
  assert.ok(candidate,'Requires at least one real entity')
  const keyword=candidate.properties.name
  await page.getByLabel('搜索已载入 Neo4j 图谱').fill(keyword)
  await page.locator('.neo-search-results button[data-node-id="'+candidate.id+'"]').click()
  await page.waitForTimeout(600)
  assert.ok((await page.locator('.neo-detail').innerText()).includes('Neo4j ID'))
  const beforeExpand=(await inspect()).nodes.length
  await page.getByRole('button',{name:'展开真实邻居',exact:true}).click()
  await page.waitForTimeout(600)
  const expanded=await inspect()
  const selectedId=expanded.nodes.find(n=>n.selected)?.id
  assert.ok(selectedId)
  const expectedNeighbors=actual.edges.filter(e=>e.source===selectedId||e.target===selectedId).flatMap(e=>[e.source,e.target])
  assert.ok(expectedNeighbors.every(id=>expanded.nodes.some(n=>n.id===id)))
  record('search-focus-and-real-neighbor-expansion',{before:beforeExpand,after:expanded.nodes.length})
  await page.getByRole('button',{name:'重置图谱视角'}).click()
  await page.waitForTimeout(500)
  await page.screenshot({path:resolve(output,'search-expanded.png')})
  await page.getByLabel('搜索已载入 Neo4j 图谱').fill('')
  await page.getByRole('button',{name:'收起扩展',exact:true}).click()
  await page.waitForTimeout(600)
  await page.mouse.move(650,500);await page.mouse.wheel(0,-220);await page.waitForTimeout(500)
  const beforeRefresh=await inspect()
  const canvas=await page.locator('.neo-canvas canvas').first().elementHandle()
  await page.getByRole('button',{name:'刷新',exact:true}).click()
  await page.waitForFunction(()=>document.querySelector('.neo-workspace')?.getAttribute('aria-busy')==='false')
  assert.equal(await canvas.evaluate(el=>el.isConnected),true)
  assert.equal((await inspect()).zoom,beforeRefresh.zoom)
  assert.deepEqual((await inspect()).nodes.filter(n=>n.selected).map(n=>n.id),beforeRefresh.nodes.filter(n=>n.selected).map(n=>n.id))
  await page.getByRole('button',{name:'隐藏详情',exact:true}).click();await page.waitForTimeout(350)
  assert.equal((await inspect()).zoom,beforeRefresh.zoom)
  await page.getByRole('button',{name:'显示详情',exact:true}).click();await page.waitForTimeout(350)
  assert.equal((await inspect()).zoom,beforeRefresh.zoom)
  record('refresh-and-detail-toggle-preserve-instance-camera-selection')
  await page.getByLabel('Neo4j 展示范围').selectOption('all')
  await page.waitForFunction(count=>window.__Nvl_dumpNodes('mes-neo4j').length===count,actual.nodes.length)
  assert.equal((await inspect()).relationships.length,actual.edges.length)
  assert.ok(await page.locator('.neo-canvas span').count()<=121,'Large graphs use native captions beyond the bounded HTML labels')
  record('all-loaded-records-preserved',{nodes:actual.nodes.length,edges:actual.edges.length})
  await page.getByLabel('Neo4j 展示范围').selectOption('overview')
  await page.getByLabel('NVL 官方布局').selectOption('hierarchical')
  await page.waitForTimeout(1200)
  assert.equal(await page.locator('.neo-render-error').count(),0)
  record('official-hierarchical-layout')
  await page.screenshot({path:resolve(output,'hierarchical.png')})
  await page.getByLabel('NVL 官方布局').selectOption('forceDirected')
  await page.waitForTimeout(1800)
  // User camera control must take priority over a delayed layout-completion fit.
  await page.getByRole('button',{name:'放大图谱',exact:true}).click()
  await page.waitForTimeout(600)

  if(process.env.NVL_VERIFY_UPLOAD){
    const file=resolve(process.env.NVL_VERIFY_UPLOAD),name=basename(file)
    const before=await snapshot(),camera=await inspect()
    await page.getByRole('button',{name:'我的私有库',exact:true}).first().click()
    const uploaded=page.waitForResponse(response=>response.url().endsWith('/knowledge/ingestion/jobs')&&response.request().method()==='POST')
    await page.locator('.dropzone input[type=file]').setInputFiles(file)
    const receipt=await (await uploaded).json()
    assert.equal(receipt.code,200)
    const id=receipt.data.id
    assert.ok(id)
    record('real-document-uploaded',{filename:name,jobId:id})
    await page.getByRole('button',{name:'Neo4j',exact:true}).click()
    let status
    for(let i=0;i<120;i++){
      status=await page.evaluate(async id=>{
        const response=await fetch('/api/assistant-v2/knowledge/ingestion/jobs/'+id,{headers:{Authorization:'Bearer '+sessionStorage.getItem('token')}})
        const result=await response.json();return {status:result.data?.status,error:result.data?.error}
      },id)
      if(['completed','failed'].includes(status.status))break
      await page.waitForTimeout(1500)
    }
    assert.equal(status.status,'completed',JSON.stringify(status))
    const after=await snapshot(),old=new Set(before.nodes.map(n=>n.id)),newIds=after.nodes.filter(n=>!old.has(n.id)).map(n=>n.id)
    assert.ok(newIds.length>0,'The selected real document must not already be published')
    await page.waitForFunction(ids=>ids.every(id=>window.__Nvl_dumpNodes('mes-neo4j').some(n=>n.id===id)),newIds,{timeout:15000})
    assert.equal(await canvas.evaluate(el=>el.isConnected),true)
    assert.equal((await inspect()).zoom,camera.zoom)
    record('published-real-document-incremental-update',{jobId:id,newNodes:newIds.length,oldNodes:before.nodes.length,newTotal:after.nodes.length,sameCanvas:true})
    await page.getByRole('button',{name:'重置图谱视角'}).click();await page.waitForTimeout(900)
    await page.screenshot({path:resolve(output,'incremental.png')})
  }
  await page.getByRole('button',{name:'公共知识库',exact:true}).click()
  await page.waitForFunction(()=>document.querySelector('.neo-workspace')?.getAttribute('aria-busy')==='false')
  record('public-scope',{display:(await page.locator('.neo-status').innerText()).slice(0,400)})
  await page.screenshot({path:resolve(output,'public.png')})
  await page.getByRole('button',{name:'图谱浏览',exact:true}).click()
  await page.waitForTimeout(700)
  record('other-graphrag-page-preserved',{text:(await page.locator('.graph-studio').innerText()).slice(0,800)})
  if(process.env.NVL_VERIFY_INTERACTIONS){
    await page.getByRole('button',{name:'切换为三维图谱',exact:true}).click()
    for(const mode of ['graph3d','galaxy','landscape']){
      await page.getByLabel('知识空间模式',{exact:true}).selectOption(mode)
      await page.locator('.kg-field canvas').first().waitFor({state:'visible',timeout:45000})
      await page.waitForTimeout(700)
      await page.screenshot({path:resolve(output,'graphrag-'+mode+'.png')})
      record('existing-visualization-mounted',{mode})
    }
  }
  assert.deepEqual(evidence.errors,[],'No page JavaScript exceptions')
  evidence.success=true
}catch(error){evidence.failure=error.stack;console.error(error);await page.screenshot({path:resolve(output,'failure.png')}).catch(()=>{});process.exitCode=1}
finally{await writeFile(resolve(output,'result.json'),JSON.stringify(evidence,null,2));await browser.close()}
