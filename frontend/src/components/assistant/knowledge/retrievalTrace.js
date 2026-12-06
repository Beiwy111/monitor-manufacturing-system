import { knowledgeEvidence, verifiedPublicBundle } from '../../../utils/workbenchEvidence.js'
import { knowledgeGraph } from '../../../utils/workbenchGraph.js'

const labels = { KNOWLEDGE_RETRIEVAL:'检索请求', VECTOR_SEARCH:'向量召回', ENTITY_MATCH:'实体匹配',
  GRAPH_EXPANSION:'图谱扩展', EVIDENCE_SELECTION:'证据筛选', CONTEXT_READY:'上下文就绪', ANSWER:'回答生成' }
const list = value => Array.isArray(value) ? value : []
const unique = values => [...new Set(values)]
const ids = value => unique(list(value).slice(0,64).filter(id => typeof id === 'string' && /^[A-Za-z0-9_:.-]{1,640}$/.test(id)))
const edgeKey = edge => JSON.stringify([edge.from,edge.to,edge.label])

// Shared by SSE state normalization and graph presentation. Only fixed public identity fields survive.
export function normalizeRetrievalReceipt(value) {
  if (!value || !Object.hasOwn(labels,value.stage) || !['RUNNING','COMPLETED','FAILED','SKIPPED'].includes(value.status) ||
      typeof value.receiptOnly !== 'boolean') return null
  const nodeIds = ids(value.nodeIds), allowed = new Set(nodeIds)
  return { id:value.stage, stage:value.stage, label:labels[value.stage], status:value.status, receiptOnly:value.receiptOnly,
    nodeIds, evidenceIds:ids(value.evidenceIds), documents:ids(value.documents).filter(id=>id.startsWith('doc:')),
    pathIds:ids(value.pathIds).filter(id=>id.startsWith('claim:')),
    hops:unique(list(value.hops).filter(hop=>hop === 1 || hop === 2)),
    edges:list(value.edges).slice(0,64).filter(edge=>allowed.has(edge?.from) && allowed.has(edge?.to) &&
      ['包含','主语','宾语','支持'].includes(edge.label)).map(({from,to,label})=>({from,to,label})) }
}

export function retrievalTrace(message, graph) { return buildTrace(message,graph,knowledgeEvidence(message?.result)) }

// A direct /explore call has no role agent or live workflow. Preserve that distinction.
export function retrievalReceiptTrace(bundle, graph) {
  const trace=buildTrace({status:'COMPLETED',result:{}},graph,bundle?[verifiedPublicBundle(bundle)]:[])
  return {...trace,source:trace.available?'receipt':trace.source}
}

function buildTrace(message, graph, bundles) {
  const invalidated = !!(message?.evidenceInvalidated || message?.workflow?.invalidated ||
    message?.result?.verdict === 'DATA_CHANGED' || message?.result?.historyEvidenceOmitted)
  const empty = { available:false, invalidated, source:'none', status:invalidated?'INVALIDATED':'NOT_OBSERVED',
    stages:[],nodeIds:[],edges:[],evidenceIds:[],documents:[],hops:[],paths:[] }
  if (!message || invalidated) return empty
  const verifiedGraph = knowledgeGraph(bundles)
  const displayGraph = graph || verifiedGraph
  const visible = new Set(displayGraph.nodes.map(node=>node.id)), edgeIds = new Set(displayGraph.edges.map(edgeKey))
  const aliases = new Map(), ambiguous = new Set()
  for (const node of displayGraph.nodes) {
    if (node.type !== 'entity' || node.alignmentStatus !== 'EXACT_NORMALIZED' || !node.canonicalId) continue
    const release = node.metadata?.['图谱版本']
    if (!release) continue
    for (const sourceId of list(node.sourceEntityIds)) {
      const original = `entity:${release}:${sourceId}`
      if (aliases.has(original) && aliases.get(original) !== node.id) ambiguous.add(original)
      else aliases.set(original,node.id)
    }
  }
  const displayId = id => !ambiguous.has(id) && aliases.has(id) ? aliases.get(id) : id
  const events = list(message.workflow?.events).filter(event=>event.kind === 'RETRIEVAL_STAGE')
  const stages = new Map()
  for (const event of events) {
    const stage = normalizeRetrievalReceipt(event.retrieval)
    if (!stage) continue
    stages.set(`${event.agentId}:${stage.id}`,{...stage,agentId:event.agentId,at:event.at,seq:event.seq})
  }
  // Older answers may have evidence but no stage observations. Present one result receipt only.
  if (!stages.size && bundles.length) {
    for (const bundle of bundles) {
      const stored = list(bundle.retrieval_stages).map(normalizeRetrievalReceipt).filter(Boolean)
      if (stored.length) for (const stage of stored) stages.set(`${bundle.agentId}:${stage.id}`,{...stage,agentId:bundle.agentId,at:bundle.retrieved_at})
      else {
        const resultGraph=knowledgeGraph([bundle])
        stages.set(`${bundle.agentId}:CONTEXT_READY`,{id:'CONTEXT_READY',stage:'CONTEXT_READY',label:'检索结果回执',
          status:['MATCHES','NO_MATCHES'].includes(bundle.status)?'COMPLETED':'FAILED',receiptOnly:true,
          nodeIds:resultGraph.nodes.map(node=>node.id),edges:resultGraph.edges,evidenceIds:bundle.hits.map(hit=>hit.evidence_ref),
          documents:resultGraph.nodes.filter(node=>node.type==='document').map(node=>node.id),
          pathIds:resultGraph.nodes.filter(node=>node.type==='relation').map(node=>node.id),
          hops:unique(bundle.paths.map(path=>path.hops).filter(hop=>hop===1||hop===2))})
      }
    }
  }
  if (!stages.size) return empty
  const finalRefs=new Set(bundles.flatMap(bundle=>bundle.hits.map(hit=>hit.evidence_ref)))
  const hasFinal = !!message.result
  const normalized = [...stages.values()].map(stage=>({...stage,
    // Catalog publication changes and filtered evidence must never highlight a stale identity.
    nodeIds:unique(stage.nodeIds.map(displayId).filter(id=>visible.has(id))),
    edges:stage.edges.map(edge=>({...edge,from:displayId(edge.from),to:displayId(edge.to)})).filter(edge=>edgeIds.has(edgeKey(edge))),
    documents:stage.documents.filter(id=>visible.has(id)),pathIds:stage.pathIds.filter(id=>visible.has(id)),
    evidenceIds:stage.evidenceIds.filter(id=>!hasFinal || finalRefs.has(id)),
    status:['INTERRUPTED','CANCELLED','FAILED'].includes(message.status) && stage.status==='RUNNING'?message.status:
      message.status==='COMPLETED' && stage.status==='RUNNING'?'NOT_OBSERVED':stage.status }))
  const nodes=unique(normalized.flatMap(stage=>stage.nodeIds)), edges=new Map(normalized.flatMap(stage=>stage.edges).map(edge=>[edgeKey(edge),edge]))
  const source=message.historyRestored || !events.length?'history':'live'
  const status=['INTERRUPTED','CANCELLED','FAILED'].includes(message.status)?message.status:
    normalized.some(stage=>stage.status==='RUNNING') && message.status==='RUNNING'?'RUNNING':
    normalized.some(stage=>stage.id==='CONTEXT_READY' && stage.status==='FAILED')?'UNAVAILABLE':
      normalized.some(stage=>stage.id==='ANSWER' && stage.status==='FAILED')?'FAILED':
      !nodes.length && bundles.length && bundles.every(bundle=>bundle.status==='NO_MATCHES')?'NO_MATCHES':'COMPLETED'
  return {available:true,invalidated:false,source,status,stages:normalized,nodeIds:nodes,edges:[...edges.values()],
    evidenceIds:unique(normalized.flatMap(stage=>stage.evidenceIds)),documents:unique(normalized.flatMap(stage=>stage.documents)),
    hops:unique(normalized.flatMap(stage=>stage.hops)),paths:unique(normalized.flatMap(stage=>stage.pathIds))}
}
