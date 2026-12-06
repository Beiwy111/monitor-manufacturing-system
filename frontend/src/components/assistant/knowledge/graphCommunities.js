import { UndirectedGraph } from 'graphology'
import louvain from 'graphology-communities-louvain'

const evidenceTypes = new Set(['document', 'chunk', 'vector'])
const provenanceLabels = new Set(['包含', '支持', '提及', '向量化', 'contains', 'supports', 'mentions', 'provenance'])
export const isSemanticEntity = node => !node?.type || ['entity', 'concept'].includes(node.type)
// Context, not a domain-name allowlist, distinguishes experimental apparatus
// and bibliography from the subject matter. This only affects display ranking.
export function semanticContextWeight(node) {
  const kind = String(node?.entityKind || node?.entity_type || node?.metadata?.['实体类型'] || '').toLowerCase()
  if (/publication|venue|bibliograph|conference|journal|hardware|operating.system|processor|memory|出版社|期刊|会议|硬件|操作系统/.test(kind)) return 0.12
  const label = String(node?.label || '').trim().toLowerCase()
  if (label.length < 2) return 1
  const sourceTexts=(node.evidence||[]).map(item=>String(item.quote||item.text||'')).filter(text=>text.toLowerCase().includes(label))
  const bibliography=sourceTexts.filter(text=>(text.match(/\[(?:CrossRef|PubMed)\]/g)||[]).length>=2 && /(?:^|\n)\s*\d+\.\s+[A-Z]/.test(text)).length
  if(sourceTexts.length && bibliography/sourceTexts.length>=0.8)return 0.2
  const contexts = (node.evidence || []).flatMap(item => String(item.quote || item.text || '').split(/[。\n]|(?<=[.!?])\s+/))
    .filter(line => line.toLowerCase().includes(label))
  if (!contexts.length) return 1
  const incidental = contexts.filter(line => /\b(?:proceedings|conference|journal|references|bibliography|publisher|published|vol\.|pp\.|doi\b|ISBN|CPU|GPU|GHz|RAM|operating system|processor|memory|hardware|workstation|running on|implemented on)\b|参考文献|运行环境|实验环境|操作系统|内存|处理器|显卡/i.test(line)).length
  return incidental / contexts.length >= 0.8 ? 0.25 : 1
}

/** A display-only projection of a reified claim, retaining its complete source.
 * Only explicit subject/object roles assert the original predicate. A plain
 * incoming/outgoing path is labelled as a path and never promoted to a fact.
 */
export function projectSemanticGraph(nodes, edges, options = {}) {
  const byId = new Map(nodes.map(node => [node.id, node])), links = realGraphEdges(nodes, edges)
  const incident = new Map(nodes.map(node => [node.id, []]))
  for (const edge of links) { incident.get(edge.from).push(edge); incident.get(edge.to).push(edge) }
  const retained = new Set(options.retainRelationIds || []), projected = [], removed = new Set(), relationRecords = new Map()
  for (const node of nodes) {
    if (node.type !== 'relation' || retained.has(node.id)) continue
    const originalEdges = incident.get(node.id), semantic = originalEdges.filter(edge => !isProvenanceEdge(edge))
    const incoming = semantic.filter(edge => edge.to === node.id && isSemanticEntity(byId.get(edge.from)))
    const outgoing = semantic.filter(edge => edge.from === node.id && isSemanticEntity(byId.get(edge.to)))
    if (incoming.length !== 1 || outgoing.length !== 1 || semantic.length !== 2 || incoming[0].from === outgoing[0].to) continue
    const explicit = ['主语','subject'].includes(incoming[0].label) && ['宾语','object'].includes(outgoing[0].label)
    projected.push({ id:`semantic:${node.id}`, from:incoming[0].from, to:outgoing[0].to,
      label:explicit ? node.label : '折叠路径（2 跳）', type:explicit ? 'semantic-relation' : 'collapsed-path',
      semanticProjection:true, collapsedPath:!explicit, relationId:node.id, relationRecord:node,
      originalEdges, evidence:node.evidence || [], provenance:node.provenance,
      pathNodeIds:[incoming[0].from,node.id,outgoing[0].to], weight:explicit ? (/共现|CO_OCCURS/.test(node.label) ? 0.45 : 2) : 0.6 })
    removed.add(node.id); relationRecords.set(node.id,node)
  }
  return { nodes:nodes.filter(node => !removed.has(node.id)),
    edges:[...links.filter(edge => !removed.has(edge.from) && !removed.has(edge.to)),...projected], relationRecords }
}
export const isProvenanceEdge = edge => edge.provenance === true || provenanceLabels.has(edge.label) || edge.type === 'provenance'
export function edgeWeight(edge) {
  const explicit = Number(edge.weight)
  return Number.isFinite(explicit) && explicit > 0 ? Math.min(20, explicit) : isProvenanceEdge(edge) ? 0.65 : 2
}
export function realGraphEdges(nodes, edges) {
  const ids = new Set(nodes.map(node => node.id))
  return edges.filter(edge => !edge.aggregationOnly && !edge.synthetic && edge.from !== edge.to && ids.has(edge.from) && ids.has(edge.to))
}

function partition(ids, edges) {
  const graph = new UndirectedGraph()
  for (const id of ids) graph.addNode(id)
  for (const edge of edges) {
    if (!graph.hasNode(edge.from) || !graph.hasNode(edge.to)) continue
    if (graph.hasEdge(edge.from, edge.to)) graph.updateEdgeAttribute(edge.from, edge.to, 'weight', w => w + edgeWeight(edge))
    else graph.addEdge(edge.from, edge.to, { weight: edgeWeight(edge) })
  }
  const labels = graph.size ? louvain(graph, { randomWalk: false, resolution: 1, getEdgeWeight: 'weight' }) : Object.fromEntries(ids.map((id, i) => [id, i]))
  const groups = new Map()
  for (const id of ids) {
    if (!groups.has(labels[id])) groups.set(labels[id], [])
    groups.get(labels[id]).push(id)
  }
  return [...groups.values()].map(members => members.sort())
}

// Semantic links determine Louvain communities. Evidence fan-out is attached
// afterwards, so a large PDF cannot overwhelm the entity/claim structure.
export function detectCommunities(nodes, edges) {
  const ordered = [...new Map(nodes.map(node => [node.id, node])).values()].sort((a, b) => String(a.id).localeCompare(String(b.id)))
  const byId = new Map(ordered.map(node => [node.id, node]))
  const links = realGraphEdges(ordered, edges).sort((a, b) => JSON.stringify([a.from, a.to, edgeWeight(a)]).localeCompare(JSON.stringify([b.from, b.to, edgeWeight(b)])))
  const adjacency = new Map(ordered.map(node => [node.id, new Map()]))
  for (const edge of links) {
    adjacency.get(edge.from).set(edge.to, (adjacency.get(edge.from).get(edge.to) || 0) + edgeWeight(edge))
    adjacency.get(edge.to).set(edge.from, (adjacency.get(edge.to).get(edge.from) || 0) + edgeWeight(edge))
  }
  const degrees = Object.fromEntries(ordered.map(node => [node.id, adjacency.get(node.id).size]))
  const semantic = ordered.filter(isSemanticEntity).map(node => node.id)
  const projected = projectSemanticGraph(ordered,links)
  const semanticLinks = projected.edges.filter(edge => !isProvenanceEdge(edge) && isSemanticEntity(byId.get(edge.from)) && isSemanticEntity(byId.get(edge.to)))
    .map(edge => ({...edge,weight:edgeWeight(edge) * Math.sqrt(semanticContextWeight(byId.get(edge.from)) * semanticContextWeight(byId.get(edge.to)))}))
  const seeds = partition(semantic.length ? semantic : ordered.map(node => node.id), semantic.length ? semanticLinks : links)
  const assigned = new Map(), groups = new Map()
  for (const members of seeds) {
    const id = `community:${encodeURIComponent(members[0])}`
    groups.set(id, [...members])
    for (const member of members) assigned.set(member, id)
  }
  // Attach whole breadth-first layers together to avoid input-order dependence.
  let frontier = [...assigned.keys()]
  while (frontier.length) {
    const votes = new Map()
    for (const source of frontier) for (const [target, weight] of adjacency.get(source)) {
      if (assigned.has(target)) continue
      if (!votes.has(target)) votes.set(target, new Map())
      const community = assigned.get(source), scores = votes.get(target)
      scores.set(community, (scores.get(community) || 0) + weight)
    }
    frontier = []
    for (const [id, scores] of [...votes].sort(([a], [b]) => String(a).localeCompare(String(b)))) {
      const winner = [...scores].sort((a, b) => b[1] - a[1] || a[0].localeCompare(b[0]))[0][0]
      assigned.set(id, winner)
      groups.get(winner).push(id)
      frontier.push(id)
    }
  }
  const remaining = ordered.filter(node => !assigned.has(node.id)).map(node => node.id)
  for (const members of partition(remaining, links)) {
    const id = `community:${encodeURIComponent(members[0])}`
    groups.set(id, members)
    for (const member of members) assigned.set(member, id)
  }
  const communities = [...groups].sort(([a], [b]) => a.localeCompare(b)).map(([id, members]) => {
    members.sort()
    const semanticMembers = members.filter(member => isSemanticEntity(byId.get(member)))
    const documents = members.filter(member => byId.get(member).type==='document')
    const ranked = [...(semanticMembers.length ? semanticMembers : documents.length ? documents : members)].sort((a,b) =>
      semanticContextWeight(byId.get(b)) - semanticContextWeight(byId.get(a)) ||
      Number(evidenceTypes.has(byId.get(a).type)) - Number(evidenceTypes.has(byId.get(b).type)) || degrees[b] - degrees[a] || String(a).localeCompare(String(b)))
    const names = [...new Set(ranked.map(member => byId.get(member)?.label).filter(Boolean))].slice(0,2)
    return { id, members, semanticMembers, label: names.join(' · ') || String(ranked[0]) }
  })
  return { communities, membership: Object.fromEntries(ordered.map(node => [node.id, assigned.get(node.id)])), degrees }
}
