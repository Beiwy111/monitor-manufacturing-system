import test from 'node:test'
import assert from 'node:assert/strict'
import { clampGraphZoom, wheelZoomFactor, stepGraphZoom, nodeAmbientMotion, graphEntryOrigin, ambientGraphEdges, screenNodeDiameter } from './graphMotion.js'

test('wheel zoom is bounded, frame-rate independent and converges without overshoot',()=>{
 assert.equal(clampGraphZoom(50),5);assert.equal(clampGraphZoom(.01),.25)
 assert.ok(wheelZoomFactor(-120)>1);assert.ok(wheelZoomFactor(120)<1)
 const once=stepGraphZoom(1,3,32),twice=stepGraphZoom(stepGraphZoom(1,3,16),3,16)
 assert.ok(Math.abs(once-twice)<1e-9);assert.ok(once>1&&once<3)
 let zoom=1;for(let i=0;i<100;i++)zoom=stepGraphZoom(zoom,3,16)
 assert.ok(Math.abs(zoom-3)<.001)
})
test('ambient offsets stay within four pixels and pause for interaction or reduced motion',()=>{
 let peak=0
 for(let t=0;t<10000;t+=117){const motion=nodeAmbientMotion('node',t);peak=Math.max(peak,Math.hypot(motion.x,motion.y));assert.ok(Math.hypot(motion.x,motion.y)<4);assert.ok(motion.opacity>=.35&&motion.opacity<=.65)}
 assert.ok(peak>2)
 assert.deepEqual(nodeAmbientMotion('node',1000),nodeAmbientMotion('node',1000))
 assert.notDeepEqual(nodeAmbientMotion('node',1000),nodeAmbientMotion('other',1000))
 assert.deepEqual(nodeAmbientMotion('node',1000,true),{x:0,y:0,opacity:.5})
})
test('new nodes enter by actual connected anchors then community; old nodes retain position',()=>{
 const prior=new Map([['old',[100,200]],['peer',[300,400]]]),nodes=[{id:'old',communityId:'a'},{id:'peer',communityId:'b'},{id:'new',communityId:'a'}]
 assert.deepEqual(graphEntryOrigin(nodes[0],nodes,[],prior,[9,9]),[100,200])
 assert.deepEqual(graphEntryOrigin(nodes[2],nodes,[{from:'new',to:'peer'}],prior,[9,9]),[300,400])
 assert.deepEqual(graphEntryOrigin(nodes[2],nodes,[],prior,[9,9]),[100,200])
 assert.deepEqual(graphEntryOrigin({id:'unknown'},nodes,[],prior,[9,9]),[9,9])
})
test('decorative particles are bounded and use actual edges only; glyph sizes respect screen clearance',()=>{
 const nodes=['a','b','c'].map(id=>({id})),edges=[{from:'a',to:'b'},{from:'b',to:'c',synthetic:true},{from:'a',to:'c',aggregationOnly:true},{from:'a',to:'missing'}]
 assert.deepEqual(ambientGraphEdges(nodes,edges),[edges[0]])
 assert.ok(screenNodeDiameter({type:'entity'},4,false,{score:1},.4,100)>=24)
 assert.ok(screenNodeDiameter({type:'entity'},100,false,{bridge:true},1,25)<=19)
 assert.ok(screenNodeDiameter({type:'community',count:10000},100,false,{},1,100)<70)
})
