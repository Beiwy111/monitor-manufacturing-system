import test from 'node:test'
import assert from 'node:assert/strict'
import {normalizeSemanticSpace,scopedSemanticSpace,semanticScope,readSemanticSpace} from './semanticSpace.js'
const value=()=>({status:'READY',method:'PCA',revision:'v1',points:[{id:'chunk:release:doc:1',position:[1,2,3],clusterId:'c'}],clusters:[{id:'c',label:'Mura',count:1}],landscape:{size:2,bounds:[-1,1,-1,1],heights:[0,1,0,0],clusterIds:['c','c','c','c']}})
test('only valid finite exact-ID projection and known clusters are accepted',()=>{
 assert.equal(normalizeSemanticSpace(value()).points.length,1)
 for(const change of [
 v=>v.points.push(v.points[0]),v=>v.points[0].position[0]=NaN,v=>v.points[0].clusterId='unknown',v=>v.landscape.heights.pop(),v=>v.landscape.heights[0]=-1,
 ]){const v=value();change(v);assert.throws(()=>normalizeSemanticSpace(v))}
})
test('filter projection by authorized chunk IDs, no fuzzy ID or entity mapping',()=>{
 const v=normalizeSemanticSpace(value())
 assert.equal(scopedSemanticSpace(v,[{type:'chunk',id:'chunk:other:doc:1'}]).points.length,0)
 assert.equal(scopedSemanticSpace(v,[{type:'entity',id:v.points[0].id}]).points.length,0)
 const result=scopedSemanticSpace(v,[{type:'chunk',id:v.points[0].id}])
 assert.equal(result.sourcePointCount,1);assert.deepEqual(result.points[0].position,[1,2,3])
 assert.deepEqual(scopedSemanticSpace(v,[]).clusters,[])
})
test('unavailable or incompatible embeddings remain explicitly empty without synthetic positions',()=>{
 for(const status of ['EMPTY','MODEL_MISMATCH']){
  const result=normalizeSemanticSpace({status,points:[],clusters:[],landscape:{size:0,bounds:[],heights:[]}})
  assert.equal(result.status,status);assert.equal(result.landscape,null);assert.deepEqual(result.points,[])
 }
})
test('public and private scope authorization is enforced before fetching',()=>{
 assert.deepEqual(semanticScope('turn',false,'private'),{scope:'public'})
 assert.deepEqual(semanticScope('uploads',true,'job'),{scope:'uploads',jobId:'job'})
 assert.throws(()=>semanticScope('all',false))
 assert.throws(()=>semanticScope('uploads',false))
})
test('request passes cancellation and handles permission loss without stale payload',async()=>{
 const controller=new AbortController()
 const response=await readSemanticSpace('token',{scope:'public'},controller.signal,async(url,options)=>{
  assert.equal(url,'/api/assistant-v2/knowledge/space?scope=public')
  assert.equal(options.signal,controller.signal)
  return {ok:true,status:200,json:async()=>({code:200,data:value()})}
 })
 assert.equal(response.points.length,1)
 await assert.rejects(readSemanticSpace('token',{scope:'public'},controller.signal,async()=>({status:403,ok:false})),/权限/)
})

test('topic metadata keeps exact evidence and removes filtered source excerpts and counts',()=>{
 const raw=value();raw.points.push({id:'hidden',position:[2,3,4],clusterId:'c'})
 Object.assign(raw.clusters[0],{count:2,keywords:['Mura defects'],documentCount:2,summary:'Hidden source text',summaryChunkId:'hidden',summaryKind:'EXTRACTIVE',
  documents:[{id:'d1',label:'Visible source',chunkIds:[raw.points[0].id],count:1},{id:'d2',label:'Hidden source',chunkIds:['hidden'],count:1}],
  representatives:[{id:'hidden',documentId:'d2',excerpt:'Hidden source text'},{id:raw.points[0].id,documentId:'d1',excerpt:'Visible source text'}],representativeChunkIds:['hidden',raw.points[0].id]})
 Object.assign(raw.landscape,{bandwidth:[.1,.2],method:'GAUSSIAN_KDE_CV',sampleCount:2})
 const normalized=normalizeSemanticSpace(raw)
 assert.deepEqual(normalized.landscape.bandwidth,[.1,.2]);assert.equal(normalized.clusters[0].documentCount,2)
 const filtered=scopedSemanticSpace(normalized,[{type:'chunk',id:raw.points[0].id}])
 assert.equal(filtered.clusters[0].documentCount,1)
 assert.deepEqual(filtered.clusters[0].documents.map(doc=>doc.id),['d1'])
 assert.equal(filtered.clusters[0].summary,'Visible source text')
 assert.deepEqual(filtered.clusters[0].representativeChunkIds,[raw.points[0].id])
 assert.ok(!JSON.stringify(filtered.clusters).includes('Hidden source'))
})

test('density metadata rejects malformed bandwidth and inverted bounds',()=>{
 for(const change of [v=>v.landscape.bandwidth=[0,.1],v=>v.landscape.bounds=[1,-1,0,1]]){
  const raw=value();change(raw);assert.throws(()=>normalizeSemanticSpace(raw))
 }
})

