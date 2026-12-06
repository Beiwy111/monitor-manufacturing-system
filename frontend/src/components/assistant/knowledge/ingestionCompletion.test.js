import test from 'node:test'
import assert from 'node:assert/strict'
import { createCompletionTracker, createPublishedJobLoader } from './ingestionCompletion.js'
import { uploadedKnowledgeGraph } from '../../../utils/workbenchGraph.js'
import { jobEvidence, mergeKnowledgeGraphs, removeUploadedJob } from './knowledgeLibrary.js'

// Mock authorized API jobs using the production job schema; these are test records.
const job = (id, updatedAt = 'revision-1') => ({ id, filename:id+'.pdf', status:'completed', updatedAt,
  counts:{chunks:1,entities:1,relations:0},chunks:[{id:'chunk',text:'Shared concept',metadata:{}}],
  entities:[{id:'entity-'+id,name:'Shared concept',chunkIds:['chunk'],entityKind:'Concept',
    canonicalId:'ce_'+'a'.repeat(32),alignmentStatus:'EXACT_NORMALIZED',alignmentScope:'admin_uploads'}],relations:[] })

test('completion tracker only announces observed pending transitions or a newly submitted completed job',()=>{
  const events=[],tracker=createCompletionTracker(event=>events.push(event))
  tracker.observe([job('old'),{...job('new'),status:'running'}])
  tracker.observe([job('old'),job('new')]);tracker.observe([job('new')])
  assert.deepEqual(events.map(e=>e.jobId),['new'])
  tracker.observe([job('immediate')],{submitted:true})
  tracker.observe([job('immediate')]);assert.equal(events.length,2)
  tracker.invalidate('new');tracker.observe([{...job('new'),status:'queued'}]);tracker.observe([job('new','revision-2')])
  assert.equal(events.length,3)
  tracker.reset();tracker.observe([job('new','revision-2')]);assert.equal(events.length,3)
})

test('published loader validates real response, deduplicates revisions and refuses stale account responses',async()=>{
  let scope={token:'account-a',canIngest:true,source:'all',jobId:'',query:''},calls=0,applied=[]
  const loader=createPublishedJobLoader({readScope:()=>scope,request:async()=>{calls++;return job('new')},apply:(graph,data)=>applied.push({graph,data})})
  const result=await loader.load({jobId:'new',revision:'revision-1'})
  assert.equal(result.applied,true);assert.equal(result.documentId,JSON.stringify(['doc','new']))
  assert.equal(result.nodeIds.length,3);assert.equal(applied.length,1)
  assert.equal(await loader.load({jobId:'new',revision:'revision-1'}),null);assert.equal(calls,1)
  let resolve
  const delayed=createPublishedJobLoader({readScope:()=>scope,request:()=>new Promise(r=>resolve=r),apply:()=>assert.fail('stale account write')})
  const pending=delayed.load({jobId:'new'});scope={...scope,token:'account-b'};resolve(job('new'))
  assert.equal(await pending,null)
  const broken=createPublishedJobLoader({readScope:()=>scope,request:async()=>({...job('new'),counts:{chunks:2,entities:1,relations:0}}),apply:()=>assert.fail('invalid job write')})
  await assert.rejects(broken.load({jobId:'new'}),/完整性/)
})

test('excluded upload scope returns truthful job IDs without altering the current graph',async()=>{
  const loader=createPublishedJobLoader({readScope:()=>({token:'authorized',canIngest:true,source:'uploads',jobId:'other',query:''}),
    request:async()=>job('new'),apply:()=>assert.fail('outside scope mutation')})
  const result=await loader.load({jobId:'new'})
  assert.equal(result.outsideScope,true);assert.equal(result.applied,false);assert.equal(result.nodeIds.length,3)
})

test('invalidating one upload removes its evidence and edges while preserving shared confirmed identity',()=>{
  const graph=mergeKnowledgeGraphs(...['a','b'].map(id=>uploadedKnowledgeGraph(jobEvidence(job(id)))))
  const before=JSON.stringify(graph),result=removeUploadedJob(graph,'a'),entity=result.nodes.find(n=>n.type==='entity')
  assert.deepEqual(entity.evidence.map(e=>e.jobId),['b'])
  assert.deepEqual(entity.sourceJobs,['b']);assert.deepEqual(entity.sourceEntityIds,['entity-b'])
  assert.equal(result.nodes.length,3);assert.equal(result.edges.length,2)
  assert.equal(JSON.stringify(graph),before)
})
