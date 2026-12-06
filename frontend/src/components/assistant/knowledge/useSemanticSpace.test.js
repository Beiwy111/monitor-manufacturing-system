import test from 'node:test'
import assert from 'node:assert/strict'
import { createRenderer, h, nextTick, reactive, ref, shallowRef } from 'vue'
import { useSemanticSpace } from './useSemanticSpace.js'

const chunk = (id='chunk:verified-new:doc:1',release='verified-new') => ({id,type:'chunk',evidence:[{release_id:release}]})
const payload = (revision,ids=['chunk:verified-new:doc:1']) => ({
  status:'READY',revision,method:'PCA',dimensions:3,total:ids.length,
  points:ids.map((id,index)=>({id,position:[index+1,index+2,index+3],clusterId:'topic'})),
  clusters:[{id:'topic',label:'Verified topic',count:ids.length,centroid:[1,2,3]}],
  landscape:{size:2,bounds:[0,4,0,4],heights:[0,1,0,0],clusterIds:['topic','topic','topic','topic']},
})

async function settle(){
  // Resolve fetch, response.json, normalization and the mounted composable's continuation.
  for(let index=0;index<6;index++)await Promise.resolve()
  await nextTick()
}

function mountSpace(t,{source='catalog',canIngest=true,jobId='',nodes=[chunk()]}={}){
  const requests=[]
  // Keep aborted responses resolvable: a response already in flight must still
  // be rejected by the composable's identity/revision guards when it arrives.
  t.mock.method(globalThis,'fetch',(url,options)=>new Promise((resolve,reject)=>{
    requests.push({url,options,reject,reply:data=>resolve({ok:true,status:200,json:async()=>({code:200,data})})})
  }))
  const props=reactive({token:'session-one',canIngest})
  const graph=shallowRef({nodes,edges:[]})
  const inputs={source:ref(source),jobId:ref(jobId),catalog:ref({release_id:'cached-old'}),graph,
    drawn:shallowRef(graph.value),visualMode:ref('galaxy'),dimension:ref('3d'),loading:ref(false)}
  const node=type=>({type,children:[],parent:null})
  const renderer=createRenderer({
    createElement:node,createText:node,createComment:node,
    setText:(element,text)=>{element.text=text},setElementText:(element,text)=>{element.text=text},
    patchProp(){},insert:(element,parent)=>{element.parent=parent;parent.children.push(element)},
    remove:element=>{if(element.parent)element.parent.children.splice(element.parent.children.indexOf(element),1)},
    parentNode:element=>element.parent,nextSibling:element=>element.parent?.children[element.parent.children.indexOf(element)+1],
  })
  let state,closed=false
  const app=renderer.createApp({setup(){state=useSemanticSpace(props,inputs);return()=>h('div')}})
  app.mount(node('root'))
  function unmount(){if(!closed){closed=true;app.unmount()}}
  t.after(unmount)
  return {state,props,inputs,requests,unmount}
}

test('late responses from the former token cannot replace the new identity projection',async t=>{
  const {state,props,requests}=mountSpace(t)
  assert.equal(requests.length,1)
  props.token='session-two'
  assert.equal(requests[0].options.signal.aborted,true)
  assert.equal(state.space.value,null)
  assert.equal(requests.length,2)
  assert.equal(requests[1].options.headers.Authorization,'Bearer session-two')
  requests[1].reply(payload('new-identity'))
  await settle()
  assert.equal(state.space.value.revision,'new-identity')
  requests[0].reply(payload('former-identity'))
  await settle()
  assert.equal(state.space.value.revision,'new-identity')
  assert.equal(state.loading.value,false)
  assert.equal(state.error.value,'')
})

test('permission downgrade synchronously clears private coordinates and blocks further private requests',async t=>{
  const {state,props,requests}=mountSpace(t,{source:'uploads',jobId:'job-one'})
  requests[0].reply(payload('private-space'))
  await settle()
  assert.equal(state.space.value.revision,'private-space')
  props.canIngest=false
  // No nextTick: the former permission's coordinates must disappear immediately.
  assert.equal(state.space.value,null)
  assert.equal(requests[0].options.signal.aborted,true)
  assert.equal(requests.length,1)
  assert.equal(state.loading.value,false)
  assert.match(state.error.value,/权限/)
  props.canIngest=true
  assert.equal(requests.length,2)
  props.canIngest=false
  assert.equal(requests[1].options.signal.aborted,true)
  requests[1].reply(payload('late-private-space'))
  await settle()
  assert.equal(state.space.value,null)
  assert.equal(requests.length,2)
})

test('search and answer scopes pin their verified evidence release instead of the cached catalog',async t=>{
  for(const source of ['search','turn'])await t.test(source,child=>{
    const {requests}=mountSpace(child,{source})
    const parameters=new URL(requests[0].url,'https://local.test').searchParams
    assert.equal(parameters.get('scope'),'public')
    assert.equal(parameters.get('releaseId'),'verified-new')
    assert.equal(parameters.has('jobId'),false)
  })
  await t.test('mixed answer releases do not silently fall back to the unrelated catalog',child=>{
    const {requests}=mountSpace(child,{source:'turn',nodes:[chunk(),chunk('chunk:other:doc:2','other')]})
    const parameters=new URL(requests[0].url,'https://local.test').searchParams
    assert.equal(parameters.get('scope'),'public')
    assert.equal(parameters.has('releaseId'),false)
  })
})

test('changing upload job aborts the prior scope and ignores its late response',async t=>{
  const {state,inputs,requests}=mountSpace(t,{source:'uploads',jobId:'job-one'})
  inputs.jobId.value='job-two'
  assert.equal(requests[0].options.signal.aborted,true)
  const parameters=new URL(requests[1].url,'https://local.test').searchParams
  assert.equal(parameters.get('scope'),'uploads')
  assert.equal(parameters.get('jobId'),'job-two')
  assert.equal(parameters.has('releaseId'),false)
  requests[0].reply(payload('old-job'))
  await settle()
  assert.equal(state.space.value,null)
  assert.equal(state.loading.value,true,'a stale response must not finish the new job request')
  requests[1].reply(payload('current-job'))
  await settle()
  assert.equal(state.space.value.revision,'current-job')
})

test('disabling semantic mode and unmounting cancel work and prevent late data or errors',async t=>{
  const {state,inputs,requests,unmount}=mountSpace(t)
  inputs.dimension.value='2d'
  assert.equal(requests[0].options.signal.aborted,true)
  assert.equal(state.space.value,null)
  assert.equal(state.loading.value,false)
  requests[0].reply(payload('late-disabled'))
  await settle()
  assert.equal(state.space.value,null)
  inputs.dimension.value='3d'
  requests[1].reply(payload('ready-again'))
  await settle()
  assert.equal(state.space.value.revision,'ready-again')
  inputs.visualMode.value='graph3d'
  assert.equal(state.space.value,null)
  inputs.visualMode.value='landscape'
  assert.equal(requests.length,3)
  unmount()
  assert.equal(requests[2].options.signal.aborted,true)
  assert.equal(state.space.value,null)
  requests[2].reject(new Error('late request failure'))
  await settle()
  assert.equal(state.space.value,null)
  assert.equal(state.error.value,'')
})

test('local document filtering scopes existing coordinates without another network request',async t=>{
  const one=chunk(),two=chunk('chunk:verified-new:doc:2')
  const {state,inputs,requests}=mountSpace(t,{nodes:[one,two]})
  requests[0].reply(payload('one-projection',[one.id,two.id]))
  await settle()
  inputs.drawn.value={nodes:[two],edges:[]}
  assert.deepEqual(state.space.value.points.map(point=>point.id),[two.id])
  assert.equal(state.space.value.sourcePointCount,2)
  assert.equal(state.space.value.clusters[0].count,1)
  assert.equal(requests.length,1)
  inputs.visualMode.value='landscape'
  await nextTick()
  assert.equal(requests.length,1,'galaxy and landscape reuse the same scoped projection')
})

test('same-scope graph growth retains verified coordinates until the replacement arrives',async t=>{
  const one=chunk(),two=chunk('chunk:verified-new:doc:2')
  const {state,inputs,requests}=mountSpace(t)
  requests[0].reply(payload('existing',[one.id]))
  await settle()
  inputs.graph.value={nodes:[one,two],edges:[]}
  inputs.drawn.value=inputs.graph.value
  assert.equal(state.space.value?.revision,'existing')
  assert.equal(state.loading.value,true)
  requests[1].reply(payload('incremental',[one.id,two.id]))
  await settle()
  assert.equal(state.space.value.points.length,2)
  inputs.catalog.value={release_id:'new-release'}
  assert.equal(state.space.value,null,'release changes must invalidate the previous projection synchronously')
})
