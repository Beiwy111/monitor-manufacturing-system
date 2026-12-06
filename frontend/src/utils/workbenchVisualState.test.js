import test from 'node:test'
import assert from 'node:assert/strict'
import { corePhase, observedNetwork } from './workbenchVisualState.js'

test('core distinguishes composing, routing, business execution and unconfirmed writes', () => {
  assert.equal(corePhase(null, false, 'hello'), 'typing')
  assert.equal(corePhase({ routing: true }, true, ''), 'thinking')
  assert.equal(corePhase({ directChat: true }, true, ''), 'thinking')
  assert.equal(corePhase({ status: 'COMPLETED', productionFlow: { status: 'PENDING' } }, false, ''), 'waiting')
  assert.equal(corePhase({ status: 'FAILED' }, false, ''), 'error')
  assert.equal(corePhase({ status: 'CANCELLED' }, false, ''), 'idle')
})

test('received preview response is not a successful business operation',()=>{
 for(const productionFlow of [{status:'FAILED'},{status:'EXECUTED',result:{allDone:false}},
   {status:'PENDING',uncertainDecision:'APPROVE'}]) {
   assert.equal(corePhase({status:'COMPLETED',productionFlow},false,''),'error')
 }
 for(const status of ['READY','COLLECTING']) assert.equal(corePhase({status:'COMPLETED',orderFlow:{orderDraft:{status}}},false,''),'waiting')
 assert.equal(corePhase({status:'COMPLETED',orderFlow:{needsRecovery:true}},false,''),'error')
 assert.equal(corePhase({status:'COMPLETED',productionFlow:{status:'REJECTED'}},false,''),'idle')
 assert.equal(corePhase({status:'COMPLETED',evidenceInvalidated:true},false,''),'error')
})
test('planned agents and service-only observations do not invent a topology', () => {
  const roles = [{agentId:'SUP',status:'UNCALLED'}, {agentId:'QUALITY',status:'WAITING'}]
  assert.deepEqual(observedNetwork({ roles, events: [], live: true }).nodes, [])
  assert.deepEqual(observedNetwork({ roles, events: [{agentId:'SERVICE'}], live: true }).edges, [])
})
test('only explicit handoffs create directed edges; history and cancellation stop all motion', () => {
  const model = {live:true, roles:[{agentId:'SUP',name:'Supervisor',status:'RUNNING',steps:[]},
    {agentId:'QUALITY',name:'质量检验',status:'RUNNING',steps:[{status:'RUNNING'}]}], events:[
    {seq:1,kind:'AGENT_STARTED',agentId:'QUALITY'},
    {seq:2,kind:'HANDOFF',fromAgent:'SUP',toAgent:'QUALITY'},
    {seq:3,kind:'HANDOFF',fromAgent:'QUALITY',toAgent:'SUP'},
  ]}
  const network = observedNetwork(model)
  assert.equal(network.nodes.length, 2)
  assert.equal(network.nodes.find(n=>n.agentId==='QUALITY').toolActive,true)
  assert.deepEqual(network.edges.map(e=>[e.from,e.to]), [['SUP','QUALITY'],['QUALITY','SUP']])
  assert.equal(network.edges[1].sequence,3)
  model.live=false
  assert.ok(observedNetwork(model).nodes.every(n=>!n.active && !n.toolActive))
  assert.ok(observedNetwork({...model,invalidated:true}).nodes.length===0)
})

test('confirmed Supervisor planning plus actual task lifecycle supplies dispatch and return edges',()=>{
 const model={live:true,roles:[{agentId:'SUP',status:'RECORDED'},{agentId:'SUPPLY',status:'RUNNING'}],events:[
  {seq:1,kind:'PLAN_CONFIRMED',agentId:'SUP',status:'COMPLETED'},
 ]}
 assert.equal(observedNetwork(model).edges.length,0)
 model.events.push({seq:2,kind:'AGENT_STARTED',agentId:'SUPPLY',status:'RUNNING'})
 assert.deepEqual(observedNetwork(model).edges.map(e=>[e.from,e.to,e.kind]),[['SUP','SUPPLY','dispatch']])
 model.events.push({seq:3,kind:'AGENT_COMPLETED',agentId:'SUPPLY',status:'FAILED'})
 assert.equal(observedNetwork(model).edges.length,1,'failure must not produce successful return')
 model.events.push({seq:4,kind:'AGENT_COMPLETED',agentId:'SUPPLY',status:'COMPLETED'})
 assert.deepEqual(observedNetwork(model).edges.at(-1),{key:'SUPPLY>SUP',from:'SUPPLY',to:'SUP',sequence:4,kind:'return'})
})
