import test from 'node:test'
import assert from 'node:assert/strict'
import { highlightedEdge, edgeKey, positionMap, retrievalFlow } from './graphAppearance.js'
test('trace highlights only receipt edges, never incidental connectivity',()=>{
 const traversed={from:'a',to:'b',label:'支持'},extra={from:'b',to:'a',label:'支持'}
 const ids=new Set(['a','b']),edges=new Set([edgeKey(traversed)])
 assert.equal(highlightedEdge(traversed,true,edges,ids),true)
 assert.equal(highlightedEdge(extra,true,edges,ids),false)
 assert.equal(highlightedEdge(extra,false,edges,ids),true)
})
test('display aggregate avoids an entity at its centroid, without moving original nodes',()=>{
 const result={positions:[{id:'a',x:0,y:0},{id:'b',x:100,y:0},{id:'c',x:50,y:0}]}
 const graph={nodes:[{id:'c',type:'entity'},{id:'group',type:'community',memberIds:['a','b']}]}
 const map=positionMap(result,graph)
 assert.deepEqual(map.get('c'),[50,0])
 assert.ok(Math.hypot(map.get('group')[0]-50,map.get('group')[1])>=82)
})
test('worker projection coordinates are authoritative for aggregate nodes',()=>{
 const map=positionMap({positions:[{id:'group',x:100,y:200}]},{nodes:[{id:'group',type:'community',memberIds:['a']}]})
 assert.deepEqual(map.get('group'),[100,200])
})
test('only live observed stages animate; completion receipts and history remain static',()=>{
 const trace={source:'live',status:'RUNNING',stages:[{id:'ANSWER',status:'RUNNING',receiptOnly:false}]}
 assert.equal(retrievalFlow(trace).active,true)
 assert.equal(retrievalFlow(trace).direction,-1)
 assert.equal(retrievalFlow({...trace,source:'history'}).active,false)
 assert.equal(retrievalFlow({...trace,stages:[{id:'GRAPH_EXPANSION',status:'RUNNING',receiptOnly:true}]}).active,false)
})

