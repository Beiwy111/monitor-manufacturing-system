import test from 'node:test'
import assert from 'node:assert/strict'
import { incrementalPriorityIds } from './graphIncremental.js'
test('publication brings a bounded representative batch including actual chunks without flooding a large existing graph',()=>{
 const nodes=[{id:'old',type:'document'},{id:'doc',type:'document'},...Array.from({length:200},(_,i)=>({id:'c'+i,type:'chunk'})),...Array.from({length:50},(_,i)=>({id:'e'+i,type:'entity'}))]
 const added=nodes.slice(1).map(n=>n.id), result=incrementalPriorityIds(nodes,added,{e8:{score:1}})
 assert.ok(result.includes('doc'));assert.ok(result.includes('e8'));assert.ok(result.some(id=>id.startsWith('c')))
 assert.ok(result.length<=16);assert.ok(!result.includes('old'))
 assert.ok(incrementalPriorityIds(nodes,added,{},'graph').every(id=>id.startsWith('e')))
 assert.ok(incrementalPriorityIds(nodes,added,{},'rag').every(id=>id==='doc'||id.startsWith('c')))
 assert.deepEqual(incrementalPriorityIds(nodes,['unavailable']),[])
})
