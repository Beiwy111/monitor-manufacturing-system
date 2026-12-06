import assert from 'node:assert/strict'
import test from 'node:test'
import { existsSync, readFileSync } from 'node:fs'
import { buildGraphLod } from './graphLod.js'
import * as lod from './graphLod.js'
import { detectCommunities } from './graphCommunities.js'
import { knowledgeGraph, uploadedKnowledgeGraph } from '../../../utils/workbenchGraph.js'
import { verifiedPublicRecords } from '../../../utils/workbenchEvidence.js'
import { jobEvidence, mergeKnowledgeGraphs } from './knowledgeLibrary.js'
const nodes = [
  {id:'doc',type:'document'}, {id:'c1',type:'chunk',evidence:[{page:1}]},
  {id:'c2',type:'chunk'}, {id:'e1',type:'entity'}, {id:'claim',type:'relation'},
  {id:'e2',type:'entity'}, {id:'c3',type:'chunk'},
]
const edges = [
  {id:'dc1',from:'doc',to:'c1',label:'包含'}, {id:'dc2',from:'doc',to:'c2',label:'包含'},
  {id:'evidence',from:'c1',to:'claim',label:'支持',evidence:[{page:1}]},
  {id:'subject',from:'e1',to:'claim',label:'主语'}, {id:'object',from:'claim',to:'e2',label:'宾语'},
  {id:'dc3',from:'doc',to:'c3',label:'包含'},
]
const communities = {communities:[{id:'g1',members:['doc','c1','c2','c3']},{id:'g2',members:['e1','claim','e2']}],membership:{doc:'g1',c1:'g1',c2:'g1',c3:'g1',e1:'g2',claim:'g2',e2:'g2'}}

test('semantic display hides reified claims while preserving raw totals and inspection paths',()=>{
 const view=lod.buildSemanticGraphLod(nodes,edges,communities,{mode:'graph'})
 assert.ok(!view.nodes.some(node=>node.id==='claim'))
 assert.ok(view.edges.some(edge=>edge.relationId==='claim'))
 assert.equal(view.totalNodes,nodes.length)
 assert.equal(view.hiddenCounts.nodes,nodes.length-view.nodes.filter(node=>!node.synthetic).length)
 const inspected=lod.buildSemanticGraphLod(nodes,edges,communities,{mode:'graph',path:['e1','claim','e2'],selected:'claim'})
 assert.equal(inspected.nodes.find(node=>node.id==='claim'),nodes[4])
 assert.ok(inspected.edges.includes(edges[3]))
 assert.ok(inspected.edges.includes(edges[4]))
})

test('ranked endpoints retain their real low-ranked connecting path under a tight node budget',()=>{
 const all=['a','b','middle1','middle2',...Array.from({length:30},(_,i)=>`d${i}`)].map(id=>({id,type:'entity'}))
 const links=[['a','middle1'],['middle1','middle2'],['middle2','b'],...all.slice(4).map(n=>['a',n.id])].map(([from,to])=>({from,to}))
 const importance=Object.fromEntries(all.map(n=>[n.id,{score:n.id==='a'||n.id==='b'?1:n.id.startsWith('middle')?0:0.8,centrality:n.id==='a'||n.id==='b'?1:n.id.startsWith('middle')?0:0.8,typePriority:2}]))
 const result=buildGraphLod(all,links,{}, {importance,budgets:{nodes:10,edges:20}})
 for(const id of ['a','b','middle1','middle2']) assert.ok(result.nodes.some(n=>n.id===id),id)
 for(const edge of links.slice(0,3)) assert.ok(result.edges.includes(edge))
})

test('hybrid overview aggregates hidden chunks without inventing business relationships', () => {
  assert.equal(typeof buildGraphLod, 'function')
  const result = buildGraphLod(nodes,edges,communities,{mode:'hybrid',zoom:0.5})
  assert.equal(result.nodes.filter(n=>n.type==='chunk').length,0)
  const group = result.nodes.find(n=>n.type==='community' && n.memberIds.includes('c1'))
  assert.ok(group)
  assert.equal(result.mapping.c1,group.id)
  assert.ok(result.edges.filter(e=>e.aggregationOnly).every(e=>e.originalEdges.length>0 && e.type==='aggregation'))
  assert.equal(result.hiddenCounts.byType.chunk,3)
  assert.ok(result.edges.every(e=>result.nodes.some(n=>n.id===e.from) && result.nodes.some(n=>n.id===e.to)))
})

test('selection and path reveal real evidence chains including their source document', () => {
  assert.equal(typeof buildGraphLod, 'function')
  const result = buildGraphLod(nodes,edges,communities,{mode:'graph',zoom:0.3,selected:'claim',path:['e1','claim','e2']})
  for (const id of ['doc','c1','claim','e1','e2']) assert.ok(result.nodes.some(n=>n.id===id),id)
  assert.equal(result.edges.find(e=>e.id==='evidence'),edges[2])
  assert.equal(result.nodes.find(n=>n.id==='c1'),nodes[1])
  assert.ok(!result.nodes.some(n=>n.id==='c3'), 'source document expansion must not reveal every sibling chunk')
})

test('expanded groups and RAG preserve document/chunk records', () => {
  assert.equal(typeof buildGraphLod, 'function')
  const expanded = buildGraphLod(nodes,edges,communities,{zoom:0.2,expanded:['g1']})
  for(const id of ['doc','c1','c2','c3']) assert.ok(expanded.nodes.some(n=>n.id===id))
  const rag = buildGraphLod(nodes,edges,communities,{mode:'rag',zoom:0.2})
  assert.equal(rag.nodes.filter(n=>n.type==='chunk').length,3)
})

test('graph mode zooms from community summaries into semantic records', () => {
  const overview=buildGraphLod(nodes,edges,communities,{mode:'graph',zoom:0.3})
  assert.equal(overview.nodes.filter(n=>n.type==='entity').length,0)
  assert.ok(overview.nodes.some(n=>n.type==='community'))
  const detail=buildGraphLod(nodes,edges,communities,{mode:'graph',zoom:1})
  assert.equal(detail.nodes.filter(n=>n.type==='entity').length,2)
  assert.ok(!detail.nodes.some(n=>n.type==='chunk'))
})

test('inspection depth reveals the second-hop semantic neighborhood and pins remain visible',()=>{
  const one=buildGraphLod(nodes,edges,communities,{mode:'graph',zoom:0.3,selected:'e1',depth:1})
  const two=buildGraphLod(nodes,edges,communities,{mode:'graph',zoom:0.3,selected:'e1',depth:2})
  assert.ok(!one.nodes.some(n=>n.id==='e2'))
  assert.ok(two.nodes.some(n=>n.id==='e2'))
  assert.ok(buildGraphLod(nodes,edges,communities,{zoom:0.3,pinned:['c3']}).nodes.some(n=>n.id==='c3'))
})

test('large overview remains rich and bounded through every zoom level',()=>{
  const entities=Array.from({length:200},(_,i)=>({id:`e${i}`,type:'entity'}))
  const chunks=Array.from({length:40},(_,i)=>({id:`c${i}`,type:'chunk'}))
  const all=[{id:'d',type:'document'},...entities,...chunks]
  const links=[...entities.slice(1).map((node,i)=>({from:`e${i}`,to:node.id})),...chunks.map(n=>({from:'d',to:n.id,label:'包含'}))]
  const membership=Object.fromEntries(all.map(n=>[n.id,n.type==='entity'?`g${Math.floor(Number(n.id.slice(1))/20)}`:'g0']))
  const communities=Array.from({length:10},(_,i)=>({id:`g${i}`,members:all.filter(n=>membership[n.id]===`g${i}`).map(n=>n.id)}))
  const overview=buildGraphLod(all,links,{membership,communities},{zoom:1})
  assert.ok(overview.nodes.length>=60 && overview.nodes.length<=120)
  assert.equal(overview.nodes.filter(n=>n.type==='document').length,1)
  assert.equal(overview.totalNodes,241)
  assert.ok(overview.nodes.some(n=>n.type==='community'&&n.memberIds.some(id=>id.startsWith('e'))))
  const semantic=buildGraphLod(all,links,{membership,communities},{zoom:1.35})
  assert.ok(semantic.nodes.length<=120)
  assert.equal(semantic.nodes.filter(n=>n.type==='chunk').length,0)
  assert.ok(buildGraphLod(all,links,{membership,communities},{zoom:1.6}).nodes.length<=120)
})

test('3000 disconnected communities never exceed the budget or lose hidden membership',()=>{
  const all=Array.from({length:3000},(_,i)=>({id:`n${i}`,type:'entity'}))
  const membership=Object.fromEntries(all.map(n=>[n.id,n.id]))
  const result=buildGraphLod(all,[],{membership},{zoom:3})
  assert.ok(result.nodes.length>=60 && result.nodes.length<=120)
  assert.equal(Object.keys(result.mapping).length,3000)
  assert.ok(result.nodes.some(n=>n.aggregateKind==='tail'))
  assert.equal(result.nodes.filter(n=>!n.synthetic).length+result.hiddenCounts.nodes,3000)
})

test('high degree focus releases at most 16 first-hop and 48 two-hop neighbors',()=>{
  const all=[{id:'doc',type:'document'},...Array.from({length:500},(_,i)=>({id:`c${i}`,type:'chunk'}))]
  const links=all.slice(1).map(n=>({from:'doc',to:n.id,label:'包含'}))
  for(const depth of [1,2]) {
    const view=buildGraphLod(all,links,{}, {selected:'doc',depth,zoom:2})
    assert.ok(view.nodes.filter(n=>!n.synthetic).length<= (depth===1?17:49))
    assert.ok(view.nodes.some(n=>n.id==='doc'))
  }
})

test('dense graph edge cap includes aggregation edges and preserves original edge identity',()=>{
  const all=Array.from({length:220},(_,i)=>({id:`n${i}`,type:'entity'}))
  const links=all.flatMap((n,i)=>all.slice(i+1).map(m=>({from:n.id,to:m.id,label:'relates'})))
  const result=buildGraphLod(all,links,{}, {zoom:2})
  assert.ok(result.edges.length<=180)
  assert.ok(result.edges.length>=80)
  for(const edge of result.edges) {
    if(edge.aggregationOnly) assert.ok(edge.originalEdges.length && edge.originalEdges.every(original=>links.includes(original)))
    else assert.ok(links.includes(edge))
  }
})

test('search, retrieval and pinned hidden targets remain visible without source mutation',()=>{
  const all=Array.from({length:600},(_,i)=>Object.freeze({id:`n${i}`,type:i>300?'chunk':'entity',evidence:[{source_id:`s${i}`}]}))
  const result=buildGraphLod(all,[],{}, {searchHits:['n599'],retrievalHits:['n598'],pinned:['n597']})
  for(const id of ['n599','n598','n597']) assert.equal(result.nodes.find(n=>n.id===id),all.find(n=>n.id===id))
  assert.equal(result.importance.n599.search,true)
  assert.equal(result.importance.n598.retrieval,true)
  assert.ok(result.nodes.length<=120)
})

test('aggregate expansion releases pages and leaves a stable reachable remainder',()=>{
  const all=[{id:'doc',type:'document'},...Array.from({length:300},(_,i)=>({id:`c${i}`,type:'chunk'}))]
  const links=all.slice(1).map(n=>({from:'doc',to:n.id,label:'包含'}))
  const membership=Object.fromEntries(all.map(n=>[n.id,'g']))
  const initial=buildGraphLod(all,links,{membership})
  const group=initial.nodes.find(n=>n.aggregateKind==='chunks')
  assert.ok(group)
  const page=buildGraphLod(all,links,{membership},{expansionCounts:{[group.id]:16}})
  assert.equal(page.nodes.filter(n=>n.type==='chunk').length,16)
  assert.equal(page.nodes.find(n=>n.id===group.id).count,284)
  const next=buildGraphLod(all,links,{membership},{expansionCounts:{[group.id]:32}})
  assert.equal(next.nodes.filter(n=>n.type==='chunk').length,32)
  assert.equal(next.nodes.find(n=>n.id===group.id).count,268)
})

test('explicit budgets remain hard bounds even with excessive selected and search IDs',()=>{
  const all=Array.from({length:300},(_,i)=>({id:`n${i}`,type:'entity'}))
  const result=buildGraphLod(all,[],{}, {selected:all.map(n=>n.id),searchHits:all.map(n=>n.id),budgets:{nodes:30,edges:20}})
  assert.ok(result.nodes.length<=30)
  assert.ok(result.edges.length<=20)
  assert.ok(result.diagnostics.omittedPriorityNodes>0)
})

test('search priority cannot reshuffle stable aggregate partitions',()=>{
  const all=Array.from({length:300},(_,i)=>({id:`c${i}`,type:'chunk'}))
  const membership=Object.fromEntries(all.map(n=>[n.id,`g${n.id}`]))
  const initial=buildGraphLod(all,[],{membership})
  const search=buildGraphLod(all,[],{membership},{searchHits:['c299']})
  for(const node of all.filter(n=>n.id!=='c299')) assert.equal(search.mapping[node.id],initial.mapping[node.id],node.id)
})

test('display aggregation cannot connect unrelated source components',()=>{
  const all=Array.from({length:40},(_,i)=>[{id:`d${i}`,type:'document'},{id:`c${i}`,type:'chunk'}]).flat()
  const links=Array.from({length:40},(_,i)=>({from:`d${i}`,to:`c${i}`,label:'包含'}))
  const membership=Object.fromEntries(all.map(n=>[n.id,n.id]))
  const result=buildGraphLod(all,links,{membership})
  const aggregateNeighbors=new Map()
  for(const edge of result.edges.filter(edge=>edge.aggregationOnly)) {
    for(const original of edge.originalEdges) {
      const source=original.from
      for(const id of [edge.from,edge.to].filter(id=>id.startsWith('aggregate:'))) {
        if(!aggregateNeighbors.has(id)) aggregateNeighbors.set(id,new Set())
        aggregateNeighbors.get(id).add(source)
      }
    }
  }
  for(const sources of aggregateNeighbors.values()) assert.equal(sources.size,1)
  assert.ok(result.nodes.length<=120)
})

test('edge budget retains a spanning view before filling dense regions',()=>{
  const all=Array.from({length:90},(_,i)=>({id:`n${i}`,type:'entity'}))
  const dense=all.slice(0,25).flatMap((node,i)=>all.slice(i+1,25).map(other=>({from:node.id,to:other.id})))
  const sparse=all.slice(25).map((node,i)=>({from:i===0?'n24':`n${i+24}`,to:node.id}))
  const result=buildGraphLod(all,[...dense,...sparse],{}, {zoom:2})
  const connected=new Set(result.edges.flatMap(edge=>[edge.from,edge.to]))
  assert.ok(result.nodes.filter(n=>!n.synthetic).every(n=>connected.has(n.id)))
})

test('real cross-community bridge survives a dense core and explicit weak confidence',()=>{
  const all=Array.from({length:80},(_,i)=>({id:`n${i}`,type:'entity'}))
  const dense=all.slice(0,60).flatMap((node,i)=>all.slice(i+1,60).map(other=>({from:node.id,to:other.id,confidence:0.1})))
  const bridge={from:'n59',to:'n60',confidence:0.95}
  const links=[...dense,bridge,...all.slice(61).map(n=>({from:'n60',to:n.id}))]
  const membership=Object.fromEntries(all.map((n,i)=>[n.id,i<60?'a':'b']))
  const result=buildGraphLod(all,links,{membership},{zoom:2})
  assert.ok(result.edges.includes(bridge))
  assert.equal(result.importance.n59.bridge,true)
  assert.ok(result.edges.length<=180)
})

const fixtureRoot = new URL('../../../../../backend/assistant/rag/data/graph-alignment-20261127/', import.meta.url)
const publicFixture = new URL('public-catalog.json', fixtureRoot)
const uploadFixture = new URL('upload-89d71792072a459abdd9da935efe4763.json', fixtureRoot)
test('actual catalog and upload preserve bounded projections and source evidence', {
  skip: !existsSync(publicFixture) || !existsSync(uploadFixture) ? 'Local audited source snapshots are unavailable' : false,
},()=>{
  const pub=knowledgeGraph([verifiedPublicRecords(JSON.parse(readFileSync(publicFixture,'utf8')),true,true)])
  const upload=uploadedKnowledgeGraph(jobEvidence(JSON.parse(readFileSync(uploadFixture,'utf8'))))
  const graph=mergeKnowledgeGraphs(pub,upload)
  const communities=detectCommunities(graph.nodes,graph.edges)
  const view=buildGraphLod(graph.nodes,graph.edges,communities)
  assert.equal(graph.nodes.length,662)
  assert.ok(view.nodes.length>=60 && view.nodes.length<=120)
  assert.ok(view.edges.length>=80 && view.edges.length<=180)
  assert.ok(view.nodes.filter(n=>n.type==='entity').length>view.nodes.filter(n=>n.type==='relation').length,'core entities should dominate repeated claim records')
  assert.ok(view.nodes.filter(n=>n.type==='document').length>=10,'independent source documents need representation')
  const summaries=view.nodes.filter(n=>n.aggregationOnly)
  assert.ok(summaries.filter(n=>n.communityId!=null).length>=8,'large source components retain several real communities')
  assert.ok(Math.max(...summaries.map(n=>n.count))<200,'one source summary cannot swallow the upload community structure')
  const bridge=graph.nodes.find(n=>n.canonicalId==='ce_ba0ff1865a7b2f5cecee21f3c0878eb8')
  assert.ok(bridge)
  assert.equal(view.nodes.find(n=>n.id===bridge.id),bridge)
  assert.equal(view.importance[bridge.id].bridge,true)
  const hiddenChunk=graph.nodes.find(n=>n.type==='chunk' && view.mapping[n.id]!==n.id)
  const search=buildGraphLod(graph.nodes,graph.edges,communities,{searchHits:[hiddenChunk.id]})
  assert.equal(search.nodes.find(n=>n.id===hiddenChunk.id),hiddenChunk)
  assert.ok(search.edges.some(edge=>graph.edges.includes(edge) && (edge.from===hiddenChunk.id || edge.to===hiddenChunk.id)))
})

test('explicit collapse can aggregate a small semantic graph while default view stays expanded',()=>{
  const normal=buildGraphLod(nodes,edges,communities,{zoom:1})
  const collapsed=buildGraphLod(nodes,edges,communities,{zoom:1,overview:true})
  assert.equal(normal.nodes.filter(n=>['entity','relation'].includes(n.type)).length,3)
  assert.ok(collapsed.nodes.filter(n=>['entity','relation'].includes(n.type)).length<3)
})
