import test from 'node:test'
import assert from 'node:assert/strict'
import { Scene, Vector3 } from 'three'
import { CurvedKnowledgeEdges } from './curvedEdges.js'
import { curvePoint } from './mapping.js'
import { KnowledgeSpaceScene } from './scene.js'

test('allocation-free edge updates preserve exact curve shape and directed endpoints',()=>{
  const scene=new Scene(),edges=new CurvedKnowledgeEdges(scene)
  const edge={from:'a',to:'b',label:'支持'},graph={nodes:[],edges:[edge]}
  edges.build(graph,{membership:{}},{edges:[edge]})
  const from=[10,25,-8],to=[120,-20,95]
  const positions=new Map([['a',{position:new Vector3(...from)}],['b',{position:new Vector3(...to)}]])
  edges.update(positions,100,1,{},true,true)
  const values=edges.line.geometry.attributes.position.array
  for(let step=0;step<edges.steps;step++)for(let end=0;end<2;end++){
    const expected=curvePoint(from,to,(step+end)/edges.steps),offset=(step*2+end)*3
    expected.forEach((value,axis)=>assert.ok(Math.abs(value-values[offset+axis])<.00002))
  }
  edges.dispose();assert.equal(scene.children.length,0)
})
test('flow markers can only use real directed graph edges, never inferred or aggregate links',()=>{
  const scene=new Scene(),edges=new CurvedKnowledgeEdges(scene),actual={from:'a',to:'b',label:'主语'}
  edges.build({nodes:[],edges:[actual,{from:'a',to:'c',label:'聚合',aggregationOnly:true}]},{},
    {edges:[actual,{from:'b',to:'a',label:'主语'},{from:'a',to:'c',label:'聚合'},{from:'x',to:'b',label:'支持'}]})
  assert.deepEqual(edges.flowEdges,[actual]);edges.dispose()
})
test('explicit browsing focuses selected neighbors after retrieval without changing actual flow edges',()=>{
  const selectedEdge={from:'selected',to:'neighbor',label:'支持'},retrievedEdge={from:'hit',to:'claim',label:'主语'}
  const graph={nodes:['selected','neighbor','hit','claim'].map(id=>({id})),edges:[selectedEdge,retrievedEdge]}
  const trace={available:true,nodeIds:['hit','claim'],edges:[retrievedEdge]}
  const context={hover:'',options:{graph,selected:'selected',depth:1,trace}}
  const active=KnowledgeSpaceScene.prototype.active.call(context)
  assert.deepEqual([...active],['selected','neighbor'])
  const scene=new Scene(),edges=new CurvedKnowledgeEdges(scene);edges.build(graph,{},trace);edges.style(active,trace,'retrieval',true)
  assert.ok(edges.line.geometry.attributes.aOpacity.array[0]>.6)
  assert.ok(edges.line.geometry.attributes.aOpacity.array[edges.steps*2]<.1)
  assert.deepEqual(edges.flowEdges,[retrievedEdge]);edges.dispose()
})
test('late semantic data fits the camera while graph LOD worker gaps preserve manual zoom',()=>{
  const graph={nodes:[{id:'chunk:a',type:'chunk'}],edges:[]}
  const fixture=mode=>({options:{visualMode:mode},initial:false,targetCount:0,records:new Map(),reduced:()=>true,
    edges:{build(){}},scene:{add(){}},buildNodes(){},buildClusters(){},applyStyle(){},schedule(){},fits:0,
    cameraMotion:{bounds(){},reset(){}}})
  const graphScene=fixture('graph3d');graphScene.cameraMotion.reset=()=>graphScene.fits++
  KnowledgeSpaceScene.prototype.setData.call(graphScene,{graph,visualMode:'graph3d',network:{positions3d:[{id:'chunk:a',x:10,y:20,z:30}]}})
  assert.equal(graphScene.fits,0)
  const galaxy=fixture('galaxy');galaxy.cameraMotion.reset=()=>galaxy.fits++
  KnowledgeSpaceScene.prototype.setData.call(galaxy,{graph,visualMode:'galaxy',network:{},semanticSpace:{revision:'ready',points:[{id:'chunk:a',position:[1,2,3],clusterId:'c'}]}})
  assert.equal(galaxy.fits,1)
})
