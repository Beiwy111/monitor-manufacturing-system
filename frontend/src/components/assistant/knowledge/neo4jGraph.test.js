import test from 'node:test'
import assert from 'node:assert/strict'
import { effectScope, nextTick, reactive } from 'vue'
import { normalizeNeo4jGraph, filterNeo4jGraph, readNeo4jGraph, neo4jNodeName, neo4jNodeAppearance } from './neo4jGraph.js'
import { useNeo4jGraph } from './useNeo4jGraph.js'
import { configureSessionExpiry } from '../../../utils/sessionExpiry.js'

const fixture = (scope = 'uploads') => ({ source:'neo4j',scope,status:'READY',revision:'release-1',
  documents:[{id:'doc-1',title:'Pump manual'}],
  nodes:[{id:'4:db:1',labels:['Document'],properties:{title:'Pump manual'}},
    {id:'4:db:2',labels:['Entity'],properties:{name:'Valve',quote:'<img src=x onerror=alert(1)>'}},
    {id:'4:db:3',labels:['Entity'],properties:{name:'Motor'}}],
  edges:[{id:'5:db:1',source:'4:db:1',target:'4:db:2',type:'MENTIONS',properties:{reviewStatus:'UNREVIEWED'}},
    {id:'5:db:2',source:'4:db:1',target:'4:db:2',type:'SUPPORTED_BY',properties:{quote:'proof'}}],
  counts:{nodes:3,edges:2,documents:1},truncated:false,limits:{nodes:2000,edges:5000} })

test('same-scope refresh retains snapshot until replacement; document change clears it immediately',async()=>{
  let resolve
  const props=reactive({token:'token',visible:true,publication:[],invalidation:[]})
  const owner=effectScope()
  const state=owner.run(()=>useNeo4jGraph(props,()=>new Promise(r=>{resolve=r})))
  try{
    resolve(fixture());await nextTick();await nextTick()
    const previous=state.graph.value
    state.refresh()
    assert.equal(state.graph.value,previous)
    resolve({...fixture(),revision:'new'});await nextTick();await nextTick()
    assert.equal(state.graph.value.revision,'new')
    state.documentId.value='doc-1'
    assert.equal(state.graph.value,null)
  }finally{owner.stop()}
})

test('failed authorization refresh and invalidation clear document titles as well as graph records',async()=>{
  let resolve,reject
  const props=reactive({token:'token',visible:true,publication:[],invalidation:[]})
  const owner=effectScope()
  const state=owner.run(()=>useNeo4jGraph(props,()=>new Promise((yes,no)=>{resolve=yes;reject=no})))
  try{
    resolve(fixture());await nextTick();await nextTick()
    const refresh=state.refresh();reject(new Error('403'));await refresh
    assert.deepEqual(state.documents.value,[])
    assert.equal(state.graph.value,null)
    state.refresh();resolve(fixture());await nextTick();await nextTick()
    props.invalidation.push({id:'withdrawn'})
    assert.deepEqual(state.documents.value,[])
    assert.equal(state.graph.value,null)
  }finally{owner.stop()}
})

test('node labels summarize semantic identity without rendering multiline chunk content',()=>{
  const chunk={id:'4:test:1',labels:['UploadNode','UploadChunk'],properties:{id:'chunk-000123',location:'第 2 页',text:'Long paragraph\n'.repeat(100)}}
  assert.equal(neo4jNodeName(chunk),'证据 · 第 2 页')
  assert.equal(neo4jNodeName({...chunk,properties:{id:'chunk-000123',text:'Long paragraph'}}),'证据 · 原文片段')
  assert.equal(neo4jNodeName({...chunk,properties:{page:3,text:'Long paragraph'}}),'证据 · 第 3 页')
  assert.equal(neo4jNodeName({id:'doc',labels:['GraphNode','Document'],properties:{title:'Manual\nwith a long title that must not cover other nodes'}}),'Manual with a long title that must not cover other nodes')
  assert.equal(neo4jNodeName({id:'claim',labels:['GraphNode','Claim'],properties:{relation:'CAUSES',quote:'Full lengthy evidence'}}),'关系 · CAUSES')
  assert.equal(neo4jNodeName({id:'e',labels:['UploadNode','UploadEntity'],properties:{name:'Pressure\n valve'}}),'Pressure valve')
  assert.equal(chunk.properties.text.length,1500,'presentation never mutates original properties')
})

test('document display names remove file numbering and verification prefixes without changing raw data',()=>{
  const doc={id:'d',labels:['UploadDocument'],properties:{name:'Engine-Rebuild-Verification-P01-YOLO-DEI.pdf'}}
  assert.equal(neo4jNodeName(doc),'YOLO-DEI')
  assert.equal(neo4jNodeName({...doc,properties:{name:'P02-Mura.pdf'}}),'Mura')
  assert.equal(neo4jNodeName({...doc,properties:{name:'01-Display-Quality-Inspection.pdf'}}),'Display Quality Inspection')
  assert.equal(doc.properties.name,'Engine-Rebuild-Verification-P01-YOLO-DEI.pdf')
})

test('appearance ignores shared storage labels and distinguishes document/entity/chunk sizes',()=>{
  const doc={labels:['UploadNode','UploadDocument']},chunk={labels:['UploadNode','UploadChunk']},entity={labels:['UploadNode','UploadEntity']}
  const documentStyle=neo4jNodeAppearance(doc,5),chunkStyle=neo4jNodeAppearance(chunk,5),entityStyle=neo4jNodeAppearance(entity,5)
  assert.notEqual(documentStyle.color,chunkStyle.color)
  assert.notEqual(chunkStyle.color,entityStyle.color)
  assert.ok(documentStyle.size>entityStyle.size&&entityStyle.size>chunkStyle.size)
  assert.deepEqual(neo4jNodeAppearance({labels:['UploadChunk','UploadNode']},5),chunkStyle)
  assert.ok(neo4jNodeAppearance(entity,100).size>neo4jNodeAppearance(entity,0).size)
  assert.ok(neo4jNodeAppearance(entity,10000).size<=28,'high degree does not produce giant hitboxes')
})

test('raw graph retains element IDs, parallel relationship types and all properties without synthesizing nodes',()=>{
  const graph=normalizeNeo4jGraph(fixture())
  assert.deepEqual(graph.nodes.map(n=>n.id),['4:db:1','4:db:2','4:db:3'])
  assert.deepEqual(graph.edges.map(e=>e.id),['5:db:1','5:db:2'])
  assert.equal(graph.nodes[1].properties.quote,'<img src=x onerror=alert(1)>')
  assert.equal(graph.edges[0].properties.reviewStatus,'UNREVIEWED')
  assert.throws(()=>normalizeNeo4jGraph({...fixture(),edges:[{...fixture().edges[0],target:'missing'}]}))
})

test('search finds relationship properties and includes only actual endpoints and relationships',()=>{
  const graph=normalizeNeo4jGraph(fixture())
  const result=filterNeo4jGraph(graph,'proof')
  assert.deepEqual(result.nodes.map(n=>n.id),['4:db:1','4:db:2'])
  assert.deepEqual(result.edges.map(e=>e.id),['5:db:1','5:db:2'])
  assert.equal(filterNeo4jGraph(graph,'does-not-exist').nodes.length,0)
  assert.equal(filterNeo4jGraph(graph,'VALVE').nodes[0].id,'4:db:2')
})

test('request passes MES authentication and encoded document scope; envelope 401 expires current login',async()=>{
  let current='token',expired=0
  const cleanup=configureSessionExpiry({getToken:()=>current,clearSession:()=>{current=''},onExpired:()=>expired++})
  try {
    const graph=await readNeo4jGraph('token',{scope:'uploads',documentId:'id / 1'},undefined,async(url,options)=>{
      assert.equal(url,'/api/assistant-v2/knowledge/neo4j?scope=uploads&documentId=id+%2F+1')
      assert.equal(options.headers.Authorization,'Bearer token')
      return {ok:true,status:200,json:async()=>({code:200,data:fixture()})}
    })
    assert.equal(graph.source,'neo4j')
    await assert.rejects(()=>readNeo4jGraph('token',{scope:'public'},undefined,async()=>({ok:true,status:200,json:async()=>({code:401})})))
    assert.equal(expired,1)
  } finally { cleanup() }
})

test('scope changes abort old reads and late responses cannot replace current graph; hidden events refresh on return',async()=>{
  const pending=[]
  const request=(token,params,signal)=>new Promise(resolve=>pending.push({token,params,signal,resolve}))
  const props=reactive({token:'token',visible:true,publication:[],invalidation:[]})
  const owner=effectScope()
  const state=owner.run(()=>useNeo4jGraph(props,request))
  try {
    assert.equal(pending[0].params.scope,'uploads')
    state.scope.value='public'; await nextTick()
    assert.equal(pending[0].signal.aborted,true)
    pending[1].resolve(fixture('public')); await nextTick(); await nextTick()
    pending[0].resolve(fixture()); await nextTick(); await nextTick()
    assert.equal(state.graph.value.scope,'public')
    props.visible=false; await nextTick()
    props.publication.push({id:'new'}); await nextTick()
    assert.equal(pending.length,2)
    props.visible=true; await nextTick()
    assert.equal(pending.length,3)
    props.token='replacement'; await nextTick()
    assert.equal(pending[2].signal.aborted,true)
    assert.equal(state.graph.value,null)
    owner.stop()
    assert.equal(pending[3].signal.aborted,true)
    pending[3].resolve(fixture('public')); await nextTick(); await nextTick()
    assert.equal(state.graph.value,null)
  } finally {owner.stop()}
})
