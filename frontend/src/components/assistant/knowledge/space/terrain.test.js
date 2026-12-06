import test from 'node:test'
import assert from 'node:assert/strict'
import {createKnowledgeTerrain,densityColor,DENSITY_STOPS} from './terrain.js'
import {filteredSemanticSpace,semanticPositions,terrainGrid,densityHeight} from './mapping.js'

test('terrain color measures density consistently, independently of community identity',()=>{
 const make=cluster=>({points:[{id:'a',position:[0,0,0],clusterId:cluster}],landscape:{size:2,bounds:[-1,1,-1,1],heights:[0,.2,.7,1],clusterIds:Array(4).fill(cluster)}})
 const a=createKnowledgeTerrain(make('a')),b=createKnowledgeTerrain(make('b'))
 assert.deepEqual(a.geometry.attributes.color.array,b.geometry.attributes.color.array)
 assert.equal(a.material.depthWrite,true)
 assert.ok([...a.geometry.attributes.normal.array].filter((_,index)=>index%3===1).every(value=>value>0),'terrain normals face the lights above the surface')
 assert.equal(densityColor(0).getHexString(),DENSITY_STOPS[0].color.slice(1))
 assert.equal(densityColor(1).getHexString(),DENSITY_STOPS.at(-1).color.slice(1))
 assert.equal(a.geometry.attributes.position.count,4)
 a.geometry.dispose();a.material.dispose();b.geometry.dispose();b.material.dispose()
})

test('filtered density reuses the authorized bandwidth and reports only visible samples',()=>{
 const value={points:[{id:'a',position:[0,0,0],clusterId:'a'}],sourcePointCount:2,
  landscape:{size:64,bounds:[-1,1,-1,1],heights:Array(4096).fill(1),bandwidth:[.1,.2],peakCount:4,sampleCount:2}}
 const result=filteredSemanticSpace(value)
 assert.equal(result.landscape.size,64)
 assert.deepEqual(result.landscape.bandwidth,[.1,.2])
 assert.equal(result.landscape.sampleCount,1)
 assert.equal(result.landscape.peakCount,undefined)
 assert.ok(result.landscape.heights[0]<.001)
})

test('sample markers clear the opaque surface while keeping exact projected horizontal coordinates',()=>{
 const space={points:[{id:'sample',clusterId:'a',position:[0,0,0]}],landscape:{size:2,bounds:[-1,1,-1,1],heights:[0,.2,.7,1]}}
 const result=semanticPositions({nodes:[{id:'sample',type:'chunk'}]},space,'landscape')
 const point=result.positions.get('sample'),surface=densityHeight(terrainGrid(space),0,0)*160-70
 assert.equal(point[0],0);assert.equal(Math.abs(point[2]),0)
 assert.ok(point[1]>surface&&point[1]<=surface+4)
})
