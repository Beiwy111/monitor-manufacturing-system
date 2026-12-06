import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { parse, compileScript } from '@vue/compiler-sfc'
import * as vue from 'vue'
import * as icons from 'lucide-vue-next'
import { renderToString } from '@vue/server-renderer'
import * as graphUtilities from '../../../utils/workbenchGraph.js'
import * as documentScope from './scopeByDocument.js'
import * as traceUtilities from './retrievalTrace.js'
import { useSemanticSpace } from './useSemanticSpace.js'

function component(file, additions = {}) {
  const { descriptor } = parse(readFileSync(new URL(file,import.meta.url),'utf8'))
  const code=compileScript(descriptor,{id:'graph-ui-test',inlineTemplate:true}).content
    .replace(/^import\s*\{([^}]+)\}\s*from\s*['"]([^'"]+)['"];?\s*$/gm,(_,bindings,from)=>`const {${bindings.replace(/\bas\b/g,':')}} = deps[${JSON.stringify(from)}];`)
    .replace(/^import\s+(\w+)\s+from\s*['"]([^'"]+)['"];?\s*$/gm,(_,name,from)=>`const ${name}=deps[${JSON.stringify(from)}];`)
    .replace(/^import\s*['"][^'"]+['"];?\s*$/gm,'')
    .replace('export default','return')
  return new Function('deps',code)({vue,'lucide-vue-next':icons,...additions})
}

test('Neo4j navigation is opt-in and does not inherit upload permission',async()=>{
  const header=component('./KnowledgeStudioHeader.vue')
  const ordinary=await renderToString(vue.createSSRApp(header,{tab:'graph',canIngest:true}))
  assert.ok(ordinary.includes('我的私有库'))
  assert.ok(!ordinary.includes('Neo4j'))
  const admin=await renderToString(vue.createSSRApp(header,{tab:'neo4j',canIngest:true,canInspectNeo4j:true}))
  assert.match(admin, /aria-pressed="true"[^>]*>[\s\S]*?Neo4j/)
})

test('toolbar exposes accessible dimension selection and community collapse',async()=>{
  const toolbar=component('./GraphToolbar.vue')
  const html=await renderToString(vue.createSSRApp(toolbar,{nodes:[],layout:'spatial',zoom:1,dimension:'3d'}))
  assert.match(html,/aria-label="切换为三维图谱"[^>]*aria-pressed="true"/)
  assert.match(html,/aria-label="折叠所有社区"/)
})

test('retrieval panel distinguishes completion receipts from live stages and escapes labels',async()=>{
  const panel=component('./RetrievalTracePanel.vue')
  const trace={available:true,source:'live',status:'RUNNING',nodeIds:['entity:1'],edges:[],evidenceIds:['e1'],documents:[],hops:[],paths:[],stages:[
    {id:'VECTOR_SEARCH',agentId:'QUALITY',label:'向量召回',status:'COMPLETED',receiptOnly:true,nodeIds:['entity:1']},
    {id:'ANSWER',agentId:'QUALITY',label:'回答生成',status:'RUNNING',receiptOnly:false,nodeIds:[]},
  ]}
  const html=await renderToString(vue.createSSRApp(panel,{trace,nodes:[{id:'entity:1',label:'<script>unsafe</script>'}]}))
  assert.match(html,/完成回执/)
  assert.match(html,/实时事件/)
  assert.match(html,/正在执行/)
  assert.match(html,/&lt;script&gt;unsafe/)
  assert.doesNotMatch(html,/<script>/)
  const empty=await renderToString(vue.createSSRApp(panel,{trace:{available:false,invalidated:true},nodes:[]}))
  assert.match(empty,/已失效/)
  assert.doesNotMatch(empty,/向量召回|图谱扩展/)
})

test('node details show only actual returned scoring and label cosine separately from probabilities',async()=>{
 const empty={render:()=>vue.h('div')}
 const panel=component('./GraphNodeDetailPanel.vue',{'@/utils/workbenchGraph':graphUtilities,'./EvidencePanel.vue':empty,'./RetrievalTracePanel.vue':empty})
 const node={id:'chunk:test',type:'chunk',label:'Actual fragment',detail:'Source',metadata:{},evidence:[{score:.81234,score_kind:'cosine',retrieval_rank:2,retrieval_source:'vector'}]}
 const props={selected:node,nodes:[node],neighbors:[],pins:[],depth:1,path:[]}
 const scored=await renderToString(vue.createSSRApp(panel,props))
 assert.match(scored,/向量相似度：0\.8123/);assert.match(scored,/非正确率或概率/);assert.match(scored,/本次召回第 2 位/)
 const unscored=await renderToString(vue.createSSRApp(panel,{...props,selected:{...node,evidence:[{retrieval_source:'graph'}]}}))
 assert.match(unscored,/图谱扩展命中；无独立向量评分/);assert.doesNotMatch(unscored,/0\.8123|向量相似度：/)
})

test('studio preserves selection, mode and dimension through a same-scope refresh, with evidence available to LOD',async()=>{
  const oldWindow=globalThis.window
  globalThis.window={matchMedia:()=>({matches:false})}
  const data={nodes:[{id:'doc',type:'document',label:'Document',evidence:[]},{id:'entity',type:'entity',label:'Entity',evidence:[]}],edges:[{from:'doc',to:'entity',label:'提及'}]}
  const dataset={source:vue.ref('catalog'),jobId:vue.ref(''),query:vue.ref(''),jobs:vue.ref([]),graph:vue.ref(data),catalog:vue.ref(null),documents:vue.ref([]),documentId:vue.ref(''),notice:vue.ref(''),loading:vue.ref(false),error:vue.ref(''),jobsError:vue.ref(''),lastQuery:vue.ref(''),search:()=>{},chooseJob:()=>{},listJobs:()=>{}}
  const captured={}
  function boundary(name,props,events){return {props,emits:events,setup(values,{emit,expose}){const entry=captured[name]={values,emit,mounted:true};vue.onBeforeUnmount(()=>{entry.mounted=false});expose({showDetail(){},focus(){},collapse(){}});return()=>vue.h('div')}}}
  const studio=component('./KnowledgeStudio.vue',{
    '@/utils/workbenchGraph':graphUtilities,'./scopeByDocument':documentScope,'./retrievalTrace':traceUtilities,
    './useKnowledgeDatasets':{useKnowledgeDatasets:()=>dataset},'./ingestion/ingestionApi':{downloadSource:()=>{}},
    './useSemanticSpace':{useSemanticSpace},
    './DynamicKnowledgeGraphCanvas.vue':boundary('canvas',['graph','selected','mode','dimension','trace','pins','depth','path','visible','searchHits'],['select','zoom','display','dimension']),
    './GraphToolbar.vue':boundary('toolbar',['dimension','layout','nodes','zoom'],['dimension','layout','focus','searchHits','collapse','zoom','reset','sidebar']),
    './GraphNodeDetailPanel.vue':boundary('detail',['selected','nodes','trace'],['pin','focus','hide','depth','destination','download']),
    './KnowledgeDatasetSidebar.vue':boundary('sidebar',['mode'],['mode','type','source','query','file','scoped-document','document','relation','job','search']),
  })
  // v-show operates on the host element's CSSStyleDeclaration even with a
  // custom Vue renderer; an ordinary DOM element starts with an empty display.
  const node=type=>({type,children:[],props:{},style:{display:''},parent:null})
  const renderer=vue.createRenderer({createElement:node,createText:node,createComment:node,
    setText:(el,text)=>{el.text=text},setElementText:(el,text)=>{el.text=text},patchProp:(el,key,old,value)=>{el.props[key]=value},
    insert:(el,parent,anchor)=>{el.parent=parent;const index=parent.children.indexOf(anchor);if(index<0)parent.children.push(el);else parent.children.splice(index,0,el)},
    remove:el=>{if(el.parent)el.parent.children.splice(el.parent.children.indexOf(el),1)},parentNode:el=>el.parent,nextSibling:el=>el.parent?.children[el.parent.children.indexOf(el)+1]})
  const rootProps=vue.reactive({token:'test',visible:true,message:{id:'message',status:'RUNNING',workflow:{events:[]}}})
  const app=renderer.createApp({setup:()=>()=>vue.h(studio,rootProps)})
  try{
    app.mount(node('root'))
    captured.canvas.emit('select','entity');captured.sidebar.emit('mode','graph');captured.toolbar.emit('dimension','3d')
    await vue.nextTick()
    assert.equal(captured.canvas.values.selected,'entity')
    assert.equal(captured.canvas.values.mode,'graph')
    captured.toolbar.emit('searchHits',['doc'])
    await vue.nextTick()
    assert.deepEqual(captured.canvas.values.searchHits,['doc'],'search priorities reach the shared 2D/3D selector')
    assert.ok(captured.canvas.values.graph.nodes.some(n=>n.id==='doc'),'provenance must reach LOD in graph mode')
    dataset.loading.value=true;dataset.graph.value={nodes:[],edges:[]}
    await vue.nextTick()
    assert.equal(captured.detail.values.selected.id,'entity')
    dataset.graph.value={nodes:[...data.nodes,{id:'other',type:'entity',label:'Other',evidence:[]}],edges:data.edges};dataset.loading.value=false
    await vue.nextTick()
    assert.equal(captured.canvas.values.selected,'entity')
    assert.equal(captured.canvas.values.mode,'graph')
    assert.equal(captured.canvas.values.dimension,'3d')
    assert.deepEqual(captured.canvas.values.searchHits,['doc'],'same-scope refresh keeps active search priority')
    assert.equal(captured.canvas.values.graph.nodes.length,3)
    const unchangedGraph=captured.canvas.values.graph
    rootProps.message.workflow.events.push({seq:1,kind:'RETRIEVAL_STAGE',agentId:'QUALITY',retrieval:{stage:'KNOWLEDGE_RETRIEVAL',status:'RUNNING',receiptOnly:false,nodeIds:[]}})
    await vue.nextTick()
    assert.equal(captured.canvas.values.graph,unchangedGraph,'trace progress must not restart layout')
    rootProps.token='replacement-session'
    await vue.nextTick()
    assert.equal(captured.canvas.mounted,false,'identity change must remove the old rendered dataset')
    assert.equal(captured.detail.values.selected,undefined)
    dataset.source.value='uploads'
    await vue.nextTick()
    assert.equal(captured.detail.values.selected,undefined)
  }finally{app.unmount();if(oldWindow===undefined)delete globalThis.window;else globalThis.window=oldWindow}
})
