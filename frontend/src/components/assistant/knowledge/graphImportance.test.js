import assert from 'node:assert/strict'
import test from 'node:test'
import { computeGraphImportance } from './graphImportance.js'

test('bibliography-only hubs rank below actual semantic subjects without discarding records',()=>{
 const nodes=[{id:'venue',type:'entity',label:'Journal',entityKind:'publication_venue'}, {id:'core',type:'entity',label:'Quality process'}, ...Array.from({length:12},(_,i)=>({id:`e${i}`,type:'entity'}))]
 const edges=[...nodes.slice(2).map(n=>({from:'venue',to:n.id,label:'published in'})),{from:'core',to:'e0',label:'controls'}]
 const rank=computeGraphImportance(nodes,edges,{membership:Object.fromEntries(nodes.map(n=>[n.id,'g']))})
 assert.ok(rank.core.score>rank.venue.score)
 assert.equal(rank.venue.incidental,true)
})

test('reference-list extraction is context-only even when venue names lack explicit entity kinds',()=>{
 const n={id:'venue',type:'entity',label:'Example Transactions',evidence:[{text:'7. Smith, A.; Jones, B. Visual inspection. Example Transactions 2024, 3, 12–20. [CrossRef]\n8. Brown, C. Imaging. Other Journal 2025, 4, 20–25. [CrossRef]'}]}
 assert.equal(computeGraphImportance([n],[]).venue.incidental,true)
})

test('only real semantic community crossings earn bridge priority',()=>{
  const nodes=['a','b','c','d','doc'].map(id=>Object.freeze({id,type:id==='doc'?'document':'entity'}))
  const edges=[{from:'a',to:'b'},{from:'b',to:'c'}, {from:'doc',to:'d',label:'提及'},
    {from:'a',to:'d',synthetic:true}, {from:'c',to:'d',aggregationOnly:true}]
  const rank=computeGraphImportance(nodes,edges,{membership:{a:'x',b:'x',c:'y',d:'z',doc:'x'}})
  assert.equal(rank.b.bridge,true)
  assert.equal(rank.c.bridge,true)
  assert.equal(rank.doc.bridge,false)
  assert.equal(rank.d.bridge,false)
  assert.ok(rank.b.score>rank.a.score)
  assert.deepEqual(rank,computeGraphImportance([...nodes].reverse(),[...edges].reverse(),{membership:{a:'x',b:'x',c:'y',d:'z',doc:'x'}}))
})

test('document fanout does not outrank semantic connections',()=>{
  const nodes=[{id:'doc',type:'document'}, {id:'a',type:'entity'}, {id:'b',type:'entity'},
    ...Array.from({length:500},(_,i)=>({id:`c${i}`,type:'chunk'}))]
  const edges=[{from:'a',to:'b'},...nodes.slice(3).map(n=>({from:'doc',to:n.id,label:'包含'}))]
  const rank=computeGraphImportance(nodes,edges)
  assert.ok(rank.a.score>rank.doc.score)
  assert.ok(rank.a.score>rank.c0.score)
  for(const value of Object.values(rank)) assert.ok(value.score>=0 && value.score<=1)
})

test('repeated claim records are not promoted to entity bridge cores',()=>{
  const nodes=[{id:'a',type:'entity'}, {id:'b',type:'entity'}, {id:'claim',type:'relation'}]
  const rank=computeGraphImportance(nodes,[{from:'a',to:'claim'},{from:'claim',to:'b'}],{membership:{a:'a',claim:'c',b:'b'}})
  assert.equal(rank.a.bridge,true)
  assert.equal(rank.b.bridge,true)
  assert.equal(rank.claim.bridge,false)
})
