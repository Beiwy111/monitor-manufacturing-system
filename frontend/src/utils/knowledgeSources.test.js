import test from 'node:test'
import assert from 'node:assert/strict'
import { approvedSopSources, knowledgeSources, resultCsv } from './knowledgeSources.js'
import { knowledgeEvidence } from './workbenchEvidence.js'

test('uploaded citations retain source order, location and unreviewed graph evidence', () => {
  const doc='a'.repeat(32), version='b'.repeat(64), chunk='12345678-1234-4234-9234-123456789abc'
  const hit={document_id:doc,release_id:doc,chunk_id:chunk,document_version:version,evidence_ref:`upload:${doc}:${chunk}:${version}`,
    authority_type:'PRIVATE_UPLOAD',scope:'USER_UPLOADS',owner_id:1,index_revision:'one',title:'内部资料.txt',text:'Pump A uses Valve B.',location:'section:2',location_type:'document',page_start:1,page_end:1}
  const path={claim_id:'claim',graph_release_id:doc,document_id:doc,document_version:version,subject_name:'Pump A',object_name:'Valve B',relation:'uses',quote:hit.text,
    evidence_refs:[hit.evidence_ref],authority_type:'PRIVATE_UPLOAD',scope:'USER_UPLOADS',owner_id:1,review_status:'UNREVIEWED'}
  const message={result:{knowledgeEvidence:[{agentId:'QUALITY',status:'MATCHES',mode_used:'graph_assisted',graph_status:'MATCHES',hits:[hit],graph_paths:[path]}]}}
  const sources=knowledgeSources(message)
  assert.equal(sources.length,1);assert.equal(sources[0].id,'S1');assert.equal(sources[0].location,'section:2')
  assert.equal(sources[0].documentId,doc);assert.equal(sources[0].url,undefined)
  const bundle=knowledgeEvidence(message.result)[0]
  assert.equal(bundle.hits.length,1);assert.equal(bundle.paths.length,1);assert.equal(bundle.paths[0].review_status,'UNREVIEWED')
  path.quote='forged quote'
  assert.equal(knowledgeEvidence(message.result)[0].paths.length,0)
})

test('approved SOP citations require a version and section and disappear when invalidated', () => {
  const hit = { evidence_ref:'sop:station:3', title:'装配作业规程', version:'3', section:'4.2', text:'内部段落' }
  const message = { result:{ approvedSopEvidence:[{ status:'MATCHES', hits:[hit, hit, {...hit, version:''}] }] } }
  assert.deepEqual(approvedSopSources(message), [{ ref:hit.evidence_ref, title:hit.title, section:'4.2', version:'3' }])
  assert.deepEqual(approvedSopSources({...message, evidenceInvalidated:true}), [])
})

test('sources preserve versioned references and reject unsafe URLs or invalidated evidence', () => {
  const hit = { evidence_ref:'r:p:c', title:'LCD paper', source_url:'https://example.org/paper', page_start:3, text:'source' }
  const message={ result:{ knowledgeEvidence:[{ hits:[hit,hit,{...hit,evidence_ref:'x',source_url:'javascript:alert(1)'}] }] } }
  assert.equal(knowledgeSources(message).length,1)
  assert.equal(knowledgeSources(message)[0].page,3)
  assert.deepEqual(knowledgeSources({...message,evidenceInvalidated:true}),[])
})
test('CSV preserves every field and row, escapes quotes and neutralizes spreadsheet formulas', () => {
  const csv=resultCsv({result:{facts:{order:{overview:{rows:[{name:'=SUM(A1)',memo:'a,"b"',quantity:12},{name:'普通',extra:'新字段'}]}}}}})
  assert.ok(csv.startsWith('\ufeff'))
  assert.ok(csv.includes("'=SUM(A1)"))
  assert.ok(csv.includes('a,""b""'))
  assert.ok(csv.includes('extra'))
  assert.ok(csv.includes('新字段'))
  assert.equal(resultCsv({evidenceInvalidated:true,result:{facts:{}}}),null)
})
