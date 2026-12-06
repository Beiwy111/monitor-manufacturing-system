import test from 'node:test'
import assert from 'node:assert/strict'
import { retrievalTrace, retrievalReceiptTrace, normalizeRetrievalReceipt } from './retrievalTrace.js'
import { applyWorkbenchEvent, createAssistantMessage, restoreSessions } from '../../../utils/agentWorkbench.js'
import { knowledgeGraph } from '../../../utils/workbenchGraph.js'
import { verifiedPublicBundle } from '../../../utils/workbenchEvidence.js'

const hit={release_id:'release',evidence_ref:'release:P:c',document_id:'P',document_version:'version',chunk_id:'c',
  title:'Public paper',text:'Method detects Mura.',page_start:1,page_end:1,authority_type:'PUBLIC_RESEARCH',source_url:'https://example.org/paper'}
const path={claim_id:'C',subject_id:'METHOD',object_id:'MURA',relation:'DETECTS',quote:'detects Mura',page:1,
  document_id:'P',document_version:'version',graph_release_id:'graph',evidence_refs:[hit.evidence_ref],
  scope:'RESEARCH_ONLY',authority_type:'PUBLIC_RESEARCH',review_status:'SOURCE_VERIFIED',hops:1}
const bundle={agentId:'QUALITY',status:'MATCHES',release_id:'release',graph_release_id:'graph',mode_used:'graph_assisted',graph_status:'MATCHES',hits:[hit],graph_paths:[path]}
const graph=knowledgeGraph([verifiedPublicBundle(bundle)])
const receipt={stage:'GRAPH_EXPANSION',status:'COMPLETED',receiptOnly:true,nodeIds:graph.nodes.map(n=>n.id),
  edges:graph.edges,evidenceIds:[hit.evidence_ref],documents:['doc:P:version'],pathIds:['claim:graph:C'],hops:[1]}
const event={seq:1,kind:'RETRIEVAL_STAGE',agentId:'QUALITY',status:'COMPLETED',at:'2026-11-27T00:00:00Z',retrieval:receipt}

test('actual SSE observation survives state normalization and identifies directed graph edges',()=>{
  const message=createAssistantMessage()
  applyWorkbenchEvent(message,{type:'run',runId:'r'})
  applyWorkbenchEvent(message,{type:'workflow',runId:'r',invalidated:false,events:[event]})
  const trace=retrievalTrace(message,graph)
  assert.equal(trace.source,'live');assert.equal(trace.stages.length,1);assert.equal(trace.stages[0].receiptOnly,true)
  assert.deepEqual(new Set(trace.nodeIds),new Set(graph.nodes.map(n=>n.id)))
  assert.deepEqual(trace.edges,graph.edges);assert.deepEqual(trace.hops,[1])
  assert.equal(trace.edges.some(e=>e.from==='claim:graph:C'&&e.to==='entity:graph:MURA'),true)
})
test('absent observations do not invent stage playback; old verified answers expose only a receipt',()=>{
  assert.equal(retrievalTrace({status:'RUNNING'}).available,false)
  const trace=retrievalTrace({status:'COMPLETED',result:{knowledgeEvidence:[bundle]}})
  assert.equal(trace.source,'history');assert.deepEqual(trace.stages.map(s=>s.id),['CONTEXT_READY'])
  assert.equal(trace.stages[0].receiptOnly,true);assert.equal(trace.nodeIds.length,5)
})
test('standalone public search receipts have no invented agent or live execution',()=>{
  const {agentId,...standalone}=bundle
  const trace=retrievalReceiptTrace({...standalone,retrieval_stages:[receipt]},graph)
  assert.equal(trace.source,'receipt');assert.equal(trace.stages.length,1);assert.equal(trace.stages[0].agentId,undefined)
  assert.equal(trace.stages[0].receiptOnly,true);assert.equal(trace.nodeIds.length,5)
})
test('invalidations and omitted history clear all identities; publication changes cannot highlight absent nodes',()=>{
  for(const change of [{evidenceInvalidated:true},{workflow:{invalidated:true}},{result:{verdict:'DATA_CHANGED'}},{result:{historyEvidenceOmitted:true}}]) {
    const trace=retrievalTrace({workflow:{events:[event]},...change},graph)
    assert.equal(trace.invalidated,true);assert.deepEqual(trace.nodeIds,[]);assert.deepEqual(trace.edges,[])
  }
  assert.deepEqual(retrievalTrace({workflow:{events:[event]}},{nodes:[],edges:[]}).nodeIds,[])
})
test('unavailable and no matches remain truthful; forged source evidence cannot create graph highlighting',()=>{
  for(const [status,expected] of [['NO_MATCHES','NO_MATCHES'],['UNAVAILABLE','UNAVAILABLE']]) {
    const trace=retrievalTrace({result:{knowledgeEvidence:[{...bundle,status,hits:[],graph_paths:[]}]}})
    assert.equal(trace.status,expected);assert.deepEqual(trace.nodeIds,[])
  }
  assert.deepEqual(retrievalTrace({result:{knowledgeEvidence:[{...bundle,hits:[{...hit,authority_type:'HISTORICAL_RECORD'}]}]}}).nodeIds,[])
  const clean=normalizeRetrievalReceipt({...receipt,sql:'SECRET',edges:[...receipt.edges,{from:'foreign',to:'claim:graph:C',label:'支持'}]})
  assert.equal('sql' in clean,false);assert.equal(clean.edges.length,receipt.edges.length)
})
test('restored observed stages are labeled history and cannot restart a running stage',()=>{
  const value={version:1,sessions:[{id:'s',messages:[{id:'m',role:'assistant',status:'COMPLETED',runId:'r',text:'reply',
    workflow:{runId:'r',invalidated:false,events:[event]},result:{reply:'reply',knowledgeEvidence:[bundle]}}]}]}
  // restoreSessions accepts the sessions array serialized by the existing workbench.
  const restored=restoreSessions(JSON.stringify(value.sessions))[0].messages[0]
  assert.equal(retrievalTrace(restored,graph).source,'history')
})
test('confirmed fused entities map actual source ids and directed edges without merging unknown identities',()=>{
  const canonical='ce_'+'a'.repeat(32)
  const aligned={...path,object_canonical_id:canonical,object_alignment_status:'EXACT_NORMALIZED',
    object_alignment_scope:'public:display_reference',object_source_entity_ids:['MURA','MURA_ALIAS']}
  const fused=knowledgeGraph([verifiedPublicBundle({...bundle,graph_paths:[aligned]})])
  const trace=retrievalTrace({workflow:{events:[event]}},fused)
  assert.equal(trace.nodeIds.includes('entity:graph:'+canonical),true)
  assert.equal(trace.nodeIds.includes('entity:graph:MURA'),false)
  assert.equal(trace.edges.some(edge=>edge.to==='entity:graph:'+canonical&&edge.from==='claim:graph:C'),true)
})
