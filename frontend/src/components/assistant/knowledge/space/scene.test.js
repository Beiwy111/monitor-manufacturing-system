import test from 'node:test'
import assert from 'node:assert/strict'
import { Scene, Vector3 } from 'three'
import { KnowledgeSpaceScene, nodeSceneRadius, applyNodeFloat } from './scene.js'

test('3D glyph sizing promotes readable important nodes within collision clearance',()=>{
 const normal=nodeSceneRadius({type:'entity'},3,{},1,false)
 const important=nodeSceneRadius({type:'entity'},3,{score:1,bridge:true},1,false)
 assert.ok(normal>=8)
 assert.ok(important>normal)
 assert.ok(nodeSceneRadius({type:'community',count:10000},100,{},20,true,22)<=22)
})

test('search highlights connected actual edges independently of retrieval receipts',()=>{
 const graph={nodes:[{id:'a'},{id:'b'}],edges:[{from:'a',to:'b'}],importance:{a:{search:true}}}
 const context={hover:'',options:{graph,trace:{nodeIds:[],edges:[]}}}
 assert.deepEqual([...KnowledgeSpaceScene.prototype.active.call(context)].sort(),['a','b'])
})

test('microfloat changes display positions only and settles exactly when paused',()=>{
 const record={node:{id:'stable'},position:new Vector3(),basePosition:new Vector3(10,20,30),target:new Vector3(10,20,30)}
 const before=record.target.clone()
 applyNodeFloat(record,1000,false,false)
 assert.ok(record.position.distanceTo(record.target)>0)
 assert.ok(record.position.distanceTo(record.target)<4)
 assert.deepEqual(record.target,before)
 assert.deepEqual(record.basePosition,before)
 applyNodeFloat(record,1000,false,true)
 assert.deepEqual(record.position,before)
 record.selected=true
 applyNodeFloat(record,2000,false,false,2)
 assert.deepEqual(record.position,before)
})

test('decorative particles use only a bounded real-edge subset separate from retrieval flow',()=>{
 const graph={nodes:['a','b','c'].map(id=>({id})),edges:[{from:'a',to:'b'},{from:'b',to:'c',aggregationOnly:true},{from:'c',to:'a',synthetic:true}]}
 const context={scene:new Scene(),options:{graph},records:new Map(),edges:{flowEdges:[]}}
 KnowledgeSpaceScene.prototype.buildAmbient.call(context)
 assert.deepEqual(context.ambientEdges,[graph.edges[0]])
 assert.equal(context.ambientPoints.userData.decorative,true)
 assert.deepEqual(context.edges.flowEdges,[])
 context.ambientPoints.geometry.dispose();context.ambientPoints.material.dispose()
})
