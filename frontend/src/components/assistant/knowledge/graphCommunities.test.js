import assert from 'node:assert/strict'
import test from 'node:test'
import { detectCommunities } from './graphCommunities.js'
import * as semantic from './graphCommunities.js'

test('claim projection retains the original relation and evidence without inventing multi-endpoint facts', () => {
  const claim = {id:'claim',type:'relation',label:'DETECTS',evidence:[{quote:'actual quote'}]}
  const nodes = ['a','b','c'].map(id=>({id,type:'entity'})).concat(claim)
  const edges = [{from:'a',to:'claim',label:'主语'},{from:'claim',to:'b',label:'宾语'}]
  const view = semantic.projectSemanticGraph(nodes,edges)
  assert.deepEqual(view.nodes.map(n=>n.id),['a','b','c'])
  assert.equal(view.edges[0].relationRecord,claim)
  assert.deepEqual(view.edges[0].originalEdges,edges)
  assert.equal(view.edges[0].from,'a')
  assert.equal(view.edges[0].to,'b')
  assert.equal(view.edges[0].label,'DETECTS')
  assert.equal(view.edges[0].evidence,claim.evidence)
  const ambiguous = semantic.projectSemanticGraph(nodes,[...edges,{from:'claim',to:'c',label:'宾语'}])
  assert.ok(ambiguous.nodes.includes(claim))
  assert.ok(!ambiguous.edges.some(edge=>edge.semanticProjection))
})

test('repeated claim nodes cannot become communities or name communities after predicates',()=>{
  const nodes=['a','b','c'].map(id=>({id,type:'entity',label:{a:'Optical inspection',b:'Surface defect',c:'Camera'}[id]}))
  const edges=[]
  for(let i=0;i<80;i++) { nodes.push({id:`r${i}`,type:'relation',label:'检测'});edges.push({from:'a',to:`r${i}`,label:'主语'},{from:`r${i}`,to:i%2?'b':'c',label:'宾语'}) }
  const result=detectCommunities(nodes,edges)
  assert.equal(result.communities.length,1)
  assert.notEqual(result.communities[0].label,'检测')
  assert.ok(result.communities[0].semanticMembers.every(id=>['a','b','c'].includes(id)))
})

test('source-only groups use document topics rather than page labels',()=>{
 const nodes=[{id:'document',type:'document',label:'Measurement repeatability'},{id:'chunk',type:'chunk',label:'page:5'}]
 const result=detectCommunities(nodes,[{from:'document',to:'chunk',label:'包含'}])
 assert.equal(result.communities[0].label,'Measurement repeatability')
})

test('topology discovers separate dense groups despite identical semantic labels', () => {
  assert.equal(typeof detectCommunities, 'function')
  const nodes = ['a','b','c','d','e','f','isolated'].map(id => ({ id, label: 'same', type: 'entity' }))
  const edges = [['a','b'],['b','c'],['a','c'],['d','e'],['e','f'],['d','f'],['c','d']]
    .map(([from,to], i) => ({ from,to,weight:i === 6 ? 0.05 : 3 }))
  const result = detectCommunities(nodes, edges)
  assert.equal(result.membership.a, result.membership.b)
  assert.equal(result.membership.d, result.membership.f)
  assert.notEqual(result.membership.a, result.membership.d)
  assert.equal(result.communities.flatMap(c => c.members).length, nodes.length)
  assert.deepEqual(result, detectCommunities([...nodes].reverse(), [...edges].reverse()))
})

test('parallel, self and dangling edges never create fake nodes or inflate neighbor degrees', () => {
  assert.equal(typeof detectCommunities, 'function')
  const result = detectCommunities([{id:'a'},{id:'b'},{id:'c'}], [
    {from:'a',to:'b'}, {from:'a',to:'b'}, {from:'a',to:'a'}, {from:'b',to:'missing'},
    {from:'b',to:'c',aggregationOnly:true},
  ])
  assert.deepEqual(result.degrees, {a:1,b:1,c:0})
  assert.equal(Object.keys(result.membership).length, 3)
})

test('document fanout cannot merge separate semantic communities', () => {
  const semantic=['a','b','c','d','e','f'].map(id=>({id,type:'entity'}))
  const links=[['a','b'],['b','c'],['c','a'],['d','e'],['e','f'],['f','d']].map(([from,to])=>({from,to}))
  const chunks=Array.from({length:80},(_,i)=>({id:`chunk${i}`,type:'chunk'}))
  const result=detectCommunities([...semantic,{id:'doc',type:'document'},...chunks],[...links,...chunks.flatMap((chunk,i)=>[
    {from:'doc',to:chunk.id,label:'包含'}, {from:chunk.id,to:i%2?'a':'d',label:'提及'},
  ])])
  assert.notEqual(result.membership.a,result.membership.d)
  assert.equal(result.membership.chunk0,result.membership.d)
  assert.equal(result.membership.chunk1,result.membership.a)
  assert.equal(result.communities.flatMap(group=>group.members).length,87)
})
