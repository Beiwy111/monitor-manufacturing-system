import assert from 'node:assert/strict'
import test from 'node:test'
import { nodeDiameter, spatialLayout } from './graphLayout.js'
import * as layout from './graphLayout.js'

test('independent communities occupy two-dimensional neighborhoods instead of shelves',()=>{
 const nodes=Array.from({length:32},(_,i)=>({id:`isolated${i}`,type:'entity'}))
 const result=layout.computeGraphLayout(nodes,[],{width:1200,height:800})
 const yLevels=new Set(result.positions.map(point=>Math.round(point.y)))
 assert.ok(yLevels.size>20,'independent groups must not be placed into mechanical rows')
})

test('collision clearance includes actual large rendered glyph diameters',()=>{
 const nodes=[{id:'a',type:'entity',symbolSize:150},{id:'b',type:'entity',symbolSize:120},{id:'c',type:'entity',symbolSize:100}]
 const result=layout.computeGraphLayout(nodes,[{from:'a',to:'b'},{from:'a',to:'c'}])
 for(let i=0;i<nodes.length;i++)for(let j=i+1;j<nodes.length;j++) {
 const a=result.positions.find(p=>p.id===nodes[i].id),b=result.positions.find(p=>p.id===nodes[j].id)
 assert.ok(Math.hypot(a.x-b.x,a.y-b.y)>=(nodes[i].symbolSize+nodes[j].symbolSize)/2+8)
 }
})

test('a document with many chunks gets repeatable, separated positions across the viewport', () => {
  const nodes = Array.from({ length: 24 }, (_, i) => ({ id: String(i) }))
  const edges = nodes.slice(1).map(node => ({ from: '0', to: node.id }))
  const points = spatialLayout(nodes, edges, 620, 430)
  assert.deepEqual(points, spatialLayout(nodes, edges, 620, 430))
  assert.deepEqual(new Set(points.keys()), new Set(nodes.map(n => n.id)))
  const coords = [...points.values()]
  const distances = coords.flatMap(([x, y], i) =>
    coords.slice(i + 1).map(([nx, ny]) => Math.hypot(x - nx, y - ny)))
  assert.ok(Math.min(...distances) > 52)
  assert.ok(coords.every(([x, y]) => Number.isFinite(x) && Number.isFinite(y)))
})

test('large graphs gain world space, collision clearance and serializable community output', () => {
  assert.equal(typeof layout.computeGraphLayout, 'function')
  for (const count of [1000,3000]) {
    const nodes = Array.from({length:count},(_,i)=>({id:String(i),type:i%25===0?'document':'chunk'}))
    const edges = nodes.slice(1).map((node,i)=>({from:String(Math.floor(i/25)*25),to:node.id,label:'包含'}))
    const start = performance.now()
    const result = layout.computeGraphLayout(nodes,edges,{width:1000,height:700})
    assert.equal(result.positions.length,count)
    assert.ok(result.width>1000 || result.height>700)
    assert.ok(performance.now()-start<15000, `${count} node layout exceeded 15 seconds`)
    const buckets = new Map()
    for (const point of result.positions) {
      assert.ok(Number.isFinite(point.x) && Number.isFinite(point.y))
      const x=Math.floor(point.x/52), y=Math.floor(point.y/52)
      for(let dx=-1;dx<=1;dx++) for(let dy=-1;dy<=1;dy++) {
        for(const other of buckets.get(`${x+dx},${y+dy}`)||[]) assert.ok(Math.hypot(point.x-other.x,point.y-other.y)>51, 'nodes must not overlap')
      }
      const key=`${x},${y}`
      if(!buckets.has(key)) buckets.set(key,[])
      buckets.get(key).push(point)
    }
    assert.deepEqual(JSON.parse(JSON.stringify(result)),result)
  }
})

test('existing node anchors are unchanged when another component is added', () => {
  assert.equal(typeof layout.computeGraphLayout, 'function')
  const nodes=[{id:'a'},{id:'b'},{id:'c'}], edges=[{from:'a',to:'b'},{from:'b',to:'c'}]
  const first=layout.computeGraphLayout(nodes,edges,{width:600,height:400})
  const second=layout.computeGraphLayout([...nodes,{id:'new'}],edges,{width:600,height:400,previous:first})
  for(const point of first.positions) assert.deepEqual(second.positions.find(p=>p.id===point.id),point)
})

test('equivalent node and edge ordering produces the same spatial layout', () => {
  const nodes=['a','b','c','d','e'].map(id=>({id,type:'entity'}))
  const edges=[['a','b'],['b','c'],['b','d'],['d','e'],['e','a']].map(([from,to])=>({from,to}))
  assert.deepEqual(layout.computeGraphLayout(nodes,edges),layout.computeGraphLayout([...nodes].reverse(),[...edges].reverse()))
})

test('worker protocol returns matching request ids and serializable errors', async () => {
  const oldSelf=globalThis.self, replies=[]
  globalThis.self={postMessage:message=>replies.push(message)}
  try {
    await import('./graphLayout.worker.js')
    globalThis.self.onmessage({data:{requestId:7,nodes:[{id:'a'}],edges:[],options:{width:400,height:300}}})
    globalThis.self.onmessage({data:{requestId:8,nodes:null,edges:[]}})
    globalThis.self.onmessage({data:{requestId:9,kind:'projection',nodes:[{id:'a',type:'document'},{id:'group',type:'community'}],edges:[{from:'a',to:'group',aggregationOnly:true,count:20}],options:{width:400,height:300}}})
    assert.equal(replies[0].requestId,7)
    assert.deepEqual(replies[0].result.positions,[{id:'a',x:200,y:150}])
    assert.equal(replies[1].requestId,8)
    assert.equal(typeof replies[1].error,'string')
    assert.equal(replies[2].requestId,9)
    assert.equal(replies[2].result.positions.length,2)
    assert.equal(replies[2].result.communities,undefined,'display springs must not replace semantic communities')
    assert.deepEqual(JSON.parse(JSON.stringify(replies)),replies)
  } finally {
    if(oldSelf===undefined) delete globalThis.self
    else globalThis.self=oldSelf
  }
})

test('LOD projection lays out aggregate connections compactly and keeps expanded anchors',()=>{
  assert.equal(typeof layout.computeDisplayLayout,'function')
  const nodes=[{id:'doc',type:'document'},{id:'aggregate:g',type:'community'}]
  const edges=[{from:'doc',to:'aggregate:g',count:500,aggregationOnly:true}]
  const compact=layout.computeDisplayLayout(nodes,edges,{width:900,height:600})
  assert.equal(compact.width,900)
  assert.equal(compact.height,600)
  assert.ok(compact.positions.every(p=>p.x>200&&p.x<700&&p.y>150&&p.y<450))
  assert.ok(Math.hypot(compact.positions[0].x-compact.positions[1].x,compact.positions[0].y-compact.positions[1].y)>80)
  const expandedNodes=[nodes[0],...Array.from({length:12},(_,i)=>({id:`chunk${i}`,type:'chunk'}))]
  const expanded=layout.computeDisplayLayout(expandedNodes,expandedNodes.slice(1).map(n=>({from:'doc',to:n.id,label:'包含'})),{width:900,height:600,previous:compact.positions})
  assert.deepEqual(expanded.positions.find(p=>p.id==='doc'),compact.positions.find(p=>p.id==='doc'))
  assert.ok(expanded.positions.every(p=>p.x>=50&&p.y>=50))
  assert.deepEqual(Object.keys(compact).sort(),['height','positions','width'])
})

test('disconnected nodes, cycles, self-links and dangling links retain one position per real node', () => {
  const nodes = ['a', 'b', 'c', 'd', 'e', 'f'].map(id => ({ id }))
  const edges = [['a', 'b'], ['b', 'c'], ['c', 'a'], ['d', 'e'], ['f', 'f'], ['f', 'absent']]
    .map(([from, to]) => ({ from, to }))
  const points = spatialLayout(nodes, edges, 500, 320)
  assert.equal(points.size, 6)
  assert.equal(new Set([...points.values()].map(p => p.join(','))).size, 6)
  assert.deepEqual([...spatialLayout([{ id: 'alone' }], [], 500, 320).values()], [[250, 160]])
  assert.equal(spatialLayout([], [], 500, 320).size, 0)
})

test('node size reflects semantic type, connection count and selection', () => {
  assert.ok(nodeDiameter('document', 1) > nodeDiameter('chunk', 1))
  assert.ok(nodeDiameter('entity', 6) > nodeDiameter('entity', 1))
  assert.ok(nodeDiameter('entity', 6, true) > nodeDiameter('entity', 6))
  assert.ok(nodeDiameter('document', 300) <= 52)
})

test('large PDF overview preserves every node with bounded layout work',()=>{
  const nodes=Array.from({length:2400},(_,i)=>({id:String(i)}))
  const edges=nodes.slice(1).map(n=>({from:'0',to:n.id}))
  const positions=spatialLayout(nodes,edges,1200,800)
  assert.equal(positions.size,2400)
  assert.ok([...positions.values()].every(([x,y])=>Number.isFinite(x)&&Number.isFinite(y)))
})

test('display geometry honors supplied communities and rejects unbacked synthetic springs',()=>{
 const nodes=Array.from({length:40},(_,i)=>({id:String(i),type:'entity',communityId:i<20?'left':'right'})),edges=[]
 for(let start=0;start<40;start+=20)for(let i=start;i<start+20;i++)for(let j=i+1;j<start+20;j++)edges.push({from:String(i),to:String(j)})
 edges.push({from:'19',to:'20'})
 const result=layout.computeDisplayLayout(nodes,edges)
 const groups=['left','right'].map(group=>result.positions.filter(p=>nodes.find(n=>n.id===p.id).communityId===group))
 const midpoint=points=>({x:points.reduce((s,p)=>s+p.x,0)/points.length,y:points.reduce((s,p)=>s+p.y,0)/points.length})
 const mids=groups.map(midpoint),distance=(a,b)=>Math.hypot(a.x-b.x,a.y-b.y)
 const radius=groups.reduce((sum,g,i)=>sum+g.reduce((s,p)=>s+distance(p,mids[i]),0),0)/40
 assert.ok(distance(...mids)>radius*2.1,'supplied community neighborhoods should remain distinct')
 const bare=[{id:'a'},{id:'b'}]
 assert.deepEqual(layout.computeDisplayLayout(bare,[{from:'a',to:'b',synthetic:true}]),layout.computeDisplayLayout(bare,[]))
})
