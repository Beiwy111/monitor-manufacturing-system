import { uploadedKnowledgeGraph } from '../../../utils/workbenchGraph.js'
import { ingestionRequest } from './ingestion/ingestionApi.js'

export function jobEvidence(job, publishedOnly = true) {
  if (publishedOnly && job.status !== 'completed') throw new Error('资料尚未完成入库。')
  const chunks = job.chunks || []
  if (!job.id || !Array.isArray(chunks) || chunks.some(c => !c?.id || typeof c.text !== 'string') ||
      new Set(chunks.map(c => c.id)).size !== chunks.length ||
      (publishedOnly && (!Number.isInteger(job.counts?.chunks) || job.counts.chunks !== chunks.length))) {
    throw new Error('文件的解析片段未通过完整性核验，请重新加载。')
  }
  const entities = job.entities || [], relations = job.relations || []
  if (!Array.isArray(entities) || !Array.isArray(relations) || (publishedOnly &&
      (entities.length !== job.counts.entities || relations.length !== job.counts.relations))) {
    throw new Error('文件的实体关系未通过完整性核验，请重新加载。')
  }
  return { hits:chunks.map(c => ({ ...c, jobId:job.id, filename:job.filename, chunkId:c.id })),
    entities:entities.map(e => ({ ...e, jobId:job.id })), relations:relations.map(r => ({ ...r, jobId:job.id })) }
}

export function mergeKnowledgeGraphs(...graphs) {
  const nodes = new Map(), edges = new Map()
  for (const graph of graphs) {
    for (const node of graph?.nodes || []) {
      const prior = nodes.get(node.id)
      const sharedIdentity = prior?.type === 'entity' && node.type === 'entity' &&
        prior.alignmentStatus === 'EXACT_NORMALIZED' && node.alignmentStatus === 'EXACT_NORMALIZED' &&
        !!node.canonicalId && node.canonicalId === prior.canonicalId
      nodes.set(node.id, sharedIdentity ? mergeEntitySources(prior, node) : node)
    }
    for (const edge of graph?.edges || []) edges.set(JSON.stringify([edge.from,edge.to,edge.label]),edge)
  }
  return { nodes:[...nodes.values()], edges:[...edges.values()].filter(e => nodes.has(e.from) && nodes.has(e.to)) }
}

// The identical graph ID already includes its authority/release scope. Keep all
// source records when separate upload graphs contain that confirmed identity.
function mergeEntitySources(left, right) {
  const fields = ['sourceJobs', 'sourceEntityIds', 'fileTypes']
  const identityFields = node => JSON.stringify(Object.fromEntries(Object.entries(node)
    .filter(([key]) => key !== 'evidence' && !fields.includes(key)).sort(([a], [b]) => a.localeCompare(b))))
  const representative = identityFields(left).localeCompare(identityFields(right)) <= 0 ? left : right
  const evidence = new Map()
  for (const hit of [...(left.evidence || []), ...(right.evidence || [])]
    .sort((a, b) => JSON.stringify(a).localeCompare(JSON.stringify(b)))) {
    const key = hit.evidence_ref || JSON.stringify(hit)
    if (!evidence.has(key)) evidence.set(key, hit)
  }
  return { ...representative,
    sourceEntityIdsByJob: {...entitySources(left), ...entitySources(right)},
    ...Object.fromEntries(fields.map(key => [key, [...new Set([...(left[key] || []), ...(right[key] || [])])].sort()])),
    evidence: [...evidence].sort(([a], [b]) => a.localeCompare(b)).map(([, hit]) => hit),
  }
}

function entitySources(node) {
  if (node.sourceEntityIdsByJob) return node.sourceEntityIdsByJob
  return node.sourceJobs?.length === 1 ? {[node.sourceJobs[0]]:node.sourceEntityIds || []} : {}
}

export function removeUploadedJob(graph, jobId) {
  const nodes = []
  for (const node of graph.nodes) {
    const evidence = (node.evidence || []).filter(hit => hit.jobId !== jobId)
    if (evidence.length === (node.evidence || []).length) { nodes.push(node); continue }
    if (!evidence.length) continue
    const sources = {...entitySources(node)}; delete sources[jobId]
    const metadata = {...node.metadata}
    if (metadata['任务编号'] === jobId) {
      metadata['任务编号'] = evidence[0].jobId
      metadata['文件名'] = evidence[0].filename
      if (metadata['实体编号']) metadata['实体编号'] = sources[evidence[0].jobId]?.[0] || ''
    }
    nodes.push({...node,evidence,metadata,sourceEntityIdsByJob:sources,
      sourceJobs:[...new Set(evidence.map(hit=>hit.jobId).filter(Boolean))].sort(),
      sourceEntityIds:[...new Set(Object.values(sources).flat())].sort(),
      fileTypes:[...new Set(evidence.map(hit=>hit.filename?.match(/\.([^.]+)$/)?.[1]?.toUpperCase() || '未知格式'))].sort()})
  }
  const ids = new Set(nodes.map(node=>node.id))
  return {nodes,edges:graph.edges.filter(edge=>ids.has(edge.from)&&ids.has(edge.to))}
}

// Use the existing admin-authorized endpoint; never fetch private records for other users.
export async function readUploadedLibrary(token, signal, request = ingestionRequest) {
  const { jobs } = await request(token, '/jobs', 'GET', signal)
  if (!Array.isArray(jobs)) throw new Error('入库目录格式无效。')
  const completed = jobs.filter(job => job.status === 'completed')
  const graphs = new Array(completed.length)
  let cursor = 0
  await Promise.all(Array.from({ length:Math.min(3, completed.length) }, async () => {
    while (cursor < completed.length) {
      if (signal?.aborted) throw new DOMException('已取消', 'AbortError')
      const index = cursor++, id = completed[index].id
      const job = await request(token, '/jobs/' + encodeURIComponent(id), 'GET', signal)
      if (job.id !== id) throw new Error('入库资料编号不一致，请刷新。')
      graphs[index] = uploadedKnowledgeGraph(jobEvidence(job))
    }
  }))
  return { graph:mergeKnowledgeGraphs(...graphs), jobs:completed }
}
