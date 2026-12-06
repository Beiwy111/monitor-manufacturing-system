import { fileURLToPath } from 'node:url'
// Read-only verification against the existing authenticated MES / Neo4j data.
import { chromium } from '@playwright/test'
import { mkdir, writeFile } from 'node:fs/promises'
import assert from 'node:assert/strict'
const output=process.env.NVL_CLARITY_OUTPUT||fileURLToPath(new URL('../node_modules/.cache/mes/nvl-clarity', import.meta.url))
const origin=process.env.NVL_VERIFY_ORIGIN||'http://127.0.0.1:5175'
await mkdir(output,{recursive:true})
const browser=await chromium.launch({channel:'msedge',headless:true,args:['--use-angle=d3d11','--enable-gpu','--ignore-gpu-blocklist']})
const page=await browser.newPage({viewport:{width:1600,height:1000}})
const report={views:[],errors:[]}
page.on('pageerror',e=>report.errors.push(e.message))
try{
  await page.goto(origin+'/login')
  await page.getByPlaceholder('用户名').fill(process.env.NVL_VERIFY_USER||'admin')
  await page.getByPlaceholder('密码').fill(process.env.NVL_VERIFY_PASSWORD||'123456')
  await page.getByRole('button',{name:'登录',exact:true}).click()
  await page.waitForURL(url=>!url.pathname.includes('/login'))
  await page.goto(origin+'/assistant')
  await page.getByRole('button',{name:'查看联合知识图'}).click()
  await page.getByRole('button',{name:'Neo4j',exact:true}).click()
  for(const scope of ['uploads','public']){
    if(scope==='public')await page.getByRole('button',{name:'公共知识库',exact:true}).click()
    await page.waitForFunction(()=>document.querySelector('.neo-workspace')?.getAttribute('aria-busy')==='false'&&window.__Nvl_dumpNodes?.('mes-neo4j')?.length>0)
    if(process.env.NVL_CLARITY_LAYOUT&&await page.getByLabel('NVL 官方布局').inputValue()!==process.env.NVL_CLARITY_LAYOUT){
      await page.evaluate(()=>{window.__clarityLayoutDone=false;window.__Nvl_registerDoneCallback(()=>{window.__clarityLayoutDone=true},'mes-neo4j')})
      await page.getByLabel('NVL 官方布局').selectOption(process.env.NVL_CLARITY_LAYOUT)
      await page.waitForFunction(()=>window.__clarityLayoutDone,{},{timeout:45000})
    }
    await page.waitForFunction(()=>document.querySelector('.neo-canvas-wrap')?.dataset.layoutSettled==='true',{},{timeout:45000})
    await page.waitForTimeout(700)
    const initialSpanX=await page.evaluate(()=>{
      const nodes=window.__Nvl_dumpNodes('mes-neo4j'),xs=nodes.map(n=>n.clientPosition.x)
      return (Math.max(...xs)-Math.min(...xs))/document.querySelector('.neo-canvas').clientWidth
    })
    await page.getByRole('button',{name:'重置图谱视角'}).click()
    await page.waitForTimeout(1000)
    const result=await page.evaluate(()=>{
      const nodes=window.__Nvl_dumpNodes('mes-neo4j'),edges=window.__Nvl_dumpRelationships('mes-neo4j')
      const box=document.querySelector('.neo-canvas').getBoundingClientRect()
      const labels=[...document.querySelectorAll('.neo-node-label')].map(el=>{const r=el.getBoundingClientRect();return {id:el.dataset.nodeId,text:el.textContent,left:r.left-box.left,top:r.top-box.top,right:r.right-box.left,bottom:r.bottom-box.top,clipped:el.scrollWidth>el.clientWidth+1||el.scrollHeight>el.clientHeight+1}})
      const xs=nodes.map(n=>n.clientPosition.x),ys=nodes.map(n=>n.clientPosition.y)
      return {nodes:nodes.length,edges:edges.length,labels,width:box.width,height:box.height,spanX:(Math.max(...xs)-Math.min(...xs))/box.width,spanY:(Math.max(...ys)-Math.min(...ys))/box.height,edgeColors:[...new Set(edges.map(e=>e.color))],positions:nodes.map(({id,x,y,size,pinned})=>({id,x,y,size,pinned}))}
    })
    report.views.push({scope,initialSpanX,...result})
    assert.equal(result.labels.length,result.nodes,'Every core node has a full label')
    assert.ok(result.labels.every(l=>l.text&&!l.text.includes('…')&&!l.clipped))
    assert.ok(result.labels.every(l=>l.left>=0&&l.right<=result.width&&l.top>=0&&l.bottom<=result.height),'Labels remain within the canvas')
    if(!process.env.NVL_CLARITY_LAYOUT)assert.ok(result.spanX>.7&&result.spanY>.6,'Core knowledge makes use of both viewport dimensions')
    await page.screenshot({path:output+'/'+scope+'.png'})
    console.log(JSON.stringify({scope,nodes:result.nodes,edges:result.edges,spanX:result.spanX,spanY:result.spanY,labels:result.labels.length}))
  }
  assert.deepEqual(report.errors,[])
  report.success=true
}catch(error){report.failure=error.stack;console.error(error);await page.screenshot({path:output+'/clarity-failure.png'});process.exitCode=1}
finally{await writeFile(output+'/clarity-result.json',JSON.stringify(report,null,2));await browser.close()}
