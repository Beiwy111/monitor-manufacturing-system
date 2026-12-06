import { edgeWeight, isProvenanceEdge, realGraphEdges, projectSemanticGraph, semanticContextWeight } from './graphCommunities.js'

const sourceTypes = new Set(['document', 'chunk', 'vector'])
export const isGraphSource = node => sourceTypes.has(node?.type)

// Cacheable topology-only metadata. The LOD adds interaction priorities without
// ever decorating or mutating the factual records supplied by the caller.
export function computeGraphImportance(nodes, edges, communityData = {}) {
  const byId = new Map(nodes.map(node => [node.id, node])), membership = communityData.membership || {}
  const metadata = Object.fromEntries(nodes.map(node => [node.id, {
    weightedDegree: 0, semanticDegree: 0, bridge: false, bridgeScore: 0,
    representative: false, contextWeight:semanticContextWeight(node), incidental:semanticContextWeight(node)<1,
    typePriority: isGraphSource(node) ? node.type === 'document' ? 1 : 0 : node.type==='relation' ? 0.5 : 2,
  }]))
  const crossGroups = new Map(nodes.map(node => [node.id, new Set()]))
  const projected = projectSemanticGraph(nodes, edges)
  for (const edge of realGraphEdges(nodes, projected.edges)) {
    const semantic = !isProvenanceEdge(edge) && !isGraphSource(byId.get(edge.from)) && !isGraphSource(byId.get(edge.to))
    for (const [id, other] of [[edge.from, edge.to], [edge.to, edge.from]]) {
      const relevance = metadata[id].contextWeight * metadata[other].contextWeight
      metadata[id].weightedDegree += edgeWeight(edge) * (semantic ? relevance : 0.03)
      if (semantic) metadata[id].semanticDegree += edgeWeight(edge) * relevance
      if (semantic && membership[id] != null && membership[other] != null && membership[id] !== membership[other]) crossGroups.get(id).add(membership[other])
    }
  }
  let maxSemantic = 1, maxCross = 1
  for (const node of nodes) {
    maxSemantic = Math.max(maxSemantic, metadata[node.id].semanticDegree)
    maxCross = Math.max(maxCross, crossGroups.get(node.id).size)
  }
  const representatives = new Map()
  for (const node of [...nodes].sort((a, b) => String(a.id).localeCompare(String(b.id)))) {
    const value = metadata[node.id], group = membership[node.id], prior = representatives.get(group)
    // Claim records can sit on community boundaries because they reify a
    // relation. Their entity endpoints, not every repeated claim, are cores.
    value.bridge = crossGroups.get(node.id).size > 0 && ['entity', 'concept'].includes(node.type)
    value.bridgeScore = crossGroups.get(node.id).size / maxCross
    value.centrality = Math.log1p(value.semanticDegree) / Math.log1p(maxSemantic) * value.contextWeight
    if (group != null && (!prior || value.typePriority > metadata[prior].typePriority ||
      (value.typePriority === metadata[prior].typePriority && value.weightedDegree > metadata[prior].weightedDegree))) representatives.set(group, node.id)
  }
  for (const id of representatives.values()) metadata[id].representative = true
  for (const value of Object.values(metadata)) {
    value.score = ((value.bridge ? 0.45 : 0) + value.centrality * 0.3 + (value.representative ? 0.1 : 0) + value.typePriority * 0.05) * value.contextWeight
    value.reasons = [value.bridge && 'bridge', value.centrality > 0 && 'centrality', value.representative && 'representative'].filter(Boolean)
  }
  return metadata
}
