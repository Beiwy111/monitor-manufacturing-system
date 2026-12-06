import test from 'node:test'
import assert from 'node:assert/strict'
import { layoutNeo4j, visibleRelations, edgeCurves } from './neo4jLayout.js'

function fixture(){
  const nodes=[],edges=[]
  for(let c=0;c<6;c++){
    const doc=`d${c}`;nodes.push({id:doc,labels:['UploadDocument'],properties:{name:doc}})
    for(let i=0;i<90;i++){
      const id=`${c}:${i}`;nodes.push({id,labels:[i<20?'UploadChunk':'UploadEntity'],properties:{name:id}})
      edges.push({id:`r${c}:${i}`,source:i<20?doc:id,target:i<20?id:`${c}:${i%20}`,type:i<20?'HAS_CHUNK':'MENTIONED_IN'})
      if(i>=20)for(let j=0;j<3;j++)edges.push({id:`extra${c}:${i}:${j}`,source:id,target:`${c}:${(i+j+1)%20}`,type:'MENTIONED_IN'})
    }
  }
  return {nodes,edges}
}
test('large disconnected graph preserves all real IDs, separates components and nodes, is deterministic',()=>{
  const graph=fixture(),before=JSON.stringify(graph)
  const layout=layoutNeo4j(graph,1.6)
  assert.equal(layout.nodes.length,546)
  assert.equal(layout.groups.length,6)
  assert.deepEqual(layout.nodes.map(n=>n.id).sort(),graph.nodes.map(n=>n.id).sort())
  assert.ok(layout.nodes.every(n=>Number.isFinite(n.x)&&Number.isFinite(n.y)))
  for(let i=0;i<layout.nodes.length;i++)for(let j=i+1;j<layout.nodes.length;j++){
    const a=layout.nodes[i],b=layout.nodes[j]
    assert.ok(Math.hypot(a.x-b.x,a.y-b.y)>=18,`${a.id}/${b.id} overlap`)
  }
  for(let i=0;i<layout.groups.length;i++)for(let j=i+1;j<layout.groups.length;j++){
    const a=layout.groups[i],b=layout.groups[j]
    assert.ok(a.x+a.width<=b.x||b.x+b.width<=a.x||a.y+a.height<=b.y||b.y+b.height<=a.y,'component rectangles overlap')
  }
  assert.equal(JSON.stringify(graph),before)
  assert.deepEqual(layoutNeo4j(graph,1.6),layout)
})
test('overview retains a real spanning backbone, selected node reveals all its original edges, full mode retains parallel IDs',()=>{
  const graph=fixture(),overview=visibleRelations(graph,'overview',null)
  assert.equal(overview.length,540)
  const ids=new Set(graph.edges.map(e=>e.id));assert.ok(overview.every(e=>ids.has(e.id)))
  const selected=visibleRelations(graph,'overview',{kind:'node',id:'0:21'})
  assert.ok(graph.edges.filter(e=>e.source==='0:21'||e.target==='0:21').every(e=>selected.includes(e)))
  assert.deepEqual(visibleRelations(graph,'all',null),graph.edges)
})
test('parallel relationships never produce enormous arcs or lose edge identity',()=>{
  const edges=Array.from({length:80},(_,i)=>({id:String(i),source:i%2?'a':'b',target:i%2?'b':'a'}))
  const curves=edgeCurves(edges)
  assert.equal(curves.size,80)
  assert.ok([...curves.values()].every(x=>Math.abs(x)<=.18))
})
