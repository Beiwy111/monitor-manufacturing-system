import test from 'node:test'
import assert from 'node:assert/strict'
import { forcePositions, modeTargets, semanticPositions, projectionFrame, terrainGrid, densityHeight, filteredSemanticSpace, curvePoint, entrancePositions, viewExtentPoints } from './mapping.js'
import { KnowledgeCamera } from './camera.js'
import { PerspectiveCamera, Vector3 } from 'three'

const graph={nodes:[{id:'chunk:1',type:'chunk'},{id:'chunk:2',type:'chunk'},{id:'entity:1',type:'entity'}],edges:[]}
test('semantic camera includes the complete authorized surface even when glyphs are budgeted',()=>{
 const space={points:[{id:'a',position:[0,0,0]},{id:'b',position:[1,1,0]}],landscape:{size:2,bounds:[-2,2,-2,2],heights:[0,0,0,1]}}
 const targets=new Map([['a',[0,0,0]]]),extent=viewExtentPoints(targets,space,'landscape')
 assert.equal(extent.length,10)
 assert.equal(Math.min(...extent.map(point=>point[0])),-360)
 assert.equal(Math.max(...extent.map(point=>point[0])),360)
 assert.deepEqual(viewExtentPoints(targets,space,'graph3d'),[[0,0,0]])
})
const space={revision:'release:model',sourcePointCount:2,points:[{id:'chunk:1',position:[-1,0,2],clusterId:'a'},
  {id:'chunk:2',position:[1,0,-2],clusterId:'b'}],clusters:[{id:'a',count:1},{id:'b',count:1}],
  landscape:{size:3,bounds:[-2,2,-2,2],heights:[0,0,0,1,2,1,0,0,0],clusterIds:Array(9).fill('a')}}
test('force mode accepts actual finite XYZ only and never manufactures depth from 2D caches',()=>{
  assert.equal(forcePositions(graph,{positions:[{id:'chunk:1',x:2,y:3}]}).size,0)
  const positions=forcePositions(graph,{positions3d:[{id:'chunk:1',x:2,y:3,z:8},{id:'foreign',x:1,y:1,z:1},{id:'chunk:2',x:2,y:NaN,z:8}]})
  assert.deepEqual([...positions],[['chunk:1',[2,3,8]]])
})
test('semantic modes use exact authorized chunk identities and keep a shared PCA frame',()=>{
  const galaxy=semanticPositions(graph,{...space,points:[...space.points,{id:'entity:1',position:[5,5,5]}]},'galaxy')
  assert.deepEqual([...galaxy.positions.keys()],['chunk:1','chunk:2'])
  const landscape=semanticPositions(graph,space,'landscape')
  const originalGalaxy=semanticPositions(graph,space,'galaxy')
  for(const id of landscape.positions.keys()){assert.equal(landscape.positions.get(id)[0],originalGalaxy.positions.get(id)[0]);assert.equal(landscape.positions.get(id)[2],originalGalaxy.positions.get(id)[2])}
  assert.equal(modeTargets(graph,{},null,'galaxy').size,0)
  assert.equal(modeTargets(graph,{}, {...space,landscape:null},'landscape').size,0)
})
test('density interpolation uses supplied samples and rejects invalid grids',()=>{
  const grid=terrainGrid(space)
  assert.equal(densityHeight(grid,0,0),2);assert.equal(densityHeight(grid,-1,0),1.5)
  assert.equal(terrainGrid({...space,landscape:{...space.landscape,heights:[0,NaN]}}),null)
})
test('document filters preserve the original full projection coordinate frame',()=>{
  const complete={...space,sourceBounds:{min:[-1,0,-2],max:[1,0,2]}}
  assert.deepEqual(projectionFrame({...complete,points:[space.points[0]]}),projectionFrame(complete))
  assert.deepEqual(semanticPositions(graph,{...complete,points:[space.points[0]]},'galaxy').positions.get('chunk:1'),semanticPositions(graph,complete,'galaxy').positions.get('chunk:1'))
})
test('filtering recomputes real density so hidden document peaks disappear',()=>{
  const original={...space,landscape:{size:33,bounds:[-2,2,-2,2],heights:Array(33*33).fill(5)}}
  const filtered=filteredSemanticSpace({...original,points:[space.points[0]]})
  assert.equal(filtered.points[0],space.points[0]);assert.deepEqual(filtered.landscape.bounds,original.landscape.bounds)
  const grid=terrainGrid(filtered)
  assert.ok(densityHeight(grid,-1,0)>.9);assert.ok(densityHeight(grid,1,0)<.001)
  assert.equal(filtered.densityScope,'VISIBLE_PROJECTED_CHUNKS')
  assert.deepEqual(filteredSemanticSpace({...original,points:[]}).landscape.heights,Array(33*33).fill(0))
})
test('curves preserve both actual endpoints and have a geometric arc',()=>{
  const from=[1,2,3],to=[70,30,-15]
  assert.deepEqual(curvePoint(from,to,0),from);assert.deepEqual(curvePoint(from,to,1),to)
  assert.notDeepEqual(curvePoint(from,to,.5),from.map((value,index)=>(value+to[index])/2))
})
test('entrance origins use actual connected-member centroids and keep unrelated records separate',()=>{
  const targets=new Map([['a',[0,0,0]],['b',[20,40,60]],['isolated',[80,20,10]]])
  const origins=entrancePositions({edges:[{from:'a',to:'b'}]},targets)
  assert.deepEqual(origins.get('a').position,[10,20,30]);assert.deepEqual(origins.get('b').position,[10,20,30])
  assert.deepEqual(origins.get('isolated').position,targets.get('isolated'))
  assert.deepEqual(targets.get('b'),[20,40,60]);assert.ok([...origins.values()].every(origin=>origin.delay<250))
})
test('camera focus interpolates position and orbit target; manual stop halts the motion',()=>{
  const camera=new PerspectiveCamera(43,1,.5,10000),controls={target:new Vector3()};camera.position.set(0,0,800)
  const motion=new KnowledgeCamera(camera,controls,()=>false);motion.bounds({center:[0,0,0],radius:300});motion.focus(new Vector3(50,30,20))
  const start=motion.motion.start;motion.update(start+400)
  assert.ok(controls.target.x>0&&controls.target.x<50);assert.ok(camera.position.z<800)
  motion.stop();const position=camera.position.clone();assert.equal(motion.update(start+900),false);assert.deepEqual(camera.position,position)
})
