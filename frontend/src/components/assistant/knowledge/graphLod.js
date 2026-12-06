import { edgeWeight, isProvenanceEdge, realGraphEdges, projectSemanticGraph } from './graphCommunities.js'
import { computeGraphImportance, isGraphSource } from './graphImportance.js'

const ids = value => (Array.isArray(value) ? value : value == null ? [] : [value]).map(entry => typeof entry === 'object' ? entry?.id : entry)
const limit = (value, fallback, maximum) => Number.isFinite(Number(value)) ? Math.max(0, Math.min(maximum, Math.floor(Number(value)))) : fallback

// Shared 2D/3D adapter; the caller keeps the untouched raw graph for details.
// Source claims reappear for inspection, real retrieval paths and expansion.
export function buildSemanticGraphLod(nodes, edges, communityData = {}, options = {}) {
  if(options.mode==='rag')return buildGraphLod(nodes,edges,communityData,options)
  const retain=new Set([...ids(options.selected),...ids(options.pinned),...ids(options.path),...ids(options.searchHits),...ids(options.retrievalHits)])
  const selected=new Set(ids(options.selected))
  for(const edge of realGraphEdges(nodes,edges))if(selected.has(edge.from)||selected.has(edge.to)){
    retain.add(edge.from);retain.add(edge.to)
  }
  const expanded=Object.entries(options.expansionCounts||{}).filter(([,count])=>count>0).map(([id])=>id)
  for(const node of nodes)if(node.type==='relation'){
    const group=communityData.membership?.[node.id]
    if(expanded.some(id=>id===group||id===`aggregate:${group}`||id.startsWith(`aggregate:${group}:`)))retain.add(node.id)
  }
  const semantic=projectSemanticGraph(nodes,edges,{retainRelationIds:[...retain]})
  const view=buildGraphLod(semantic.nodes,semantic.edges,communityData,options)
  const collapsedRelations=nodes.length-semantic.nodes.length
  const originalVisible=new Set(view.nodes.filter(node=>!node.synthetic).map(node=>node.id))
  const visibleRawEdges=edges.filter(edge=>originalVisible.has(edge.from)&&originalVisible.has(edge.to)&&view.edges.includes(edge)).length
  return {...view,totalNodes:nodes.length,totalEdges:edges.length,
    hiddenCounts:{...view.hiddenCounts,nodes:nodes.length-originalVisible.size,edges:edges.length-visibleRawEdges,
      byType:{...view.hiddenCounts.byType,relation:(view.hiddenCounts.byType.relation||0)+collapsedRelations}},
    diagnostics:{...view.diagnostics,collapsedRelations},collapsedRelationIds:[...semantic.relationRecords.keys()]}
}

// A bounded display projection: factual nodes and edges retain source identity.
export function buildGraphLod(nodes, edges, communityData = {}, options = {}) {
  const { mode = 'hybrid', zoom = 1, depth = 1 } = options
  const membership = communityData.membership || {}, communities = communityData.communities || []
  const byId = new Map(nodes.map(node => [node.id, node])), links = realGraphEdges(nodes, edges)
  const adaptiveBudget = options.width && options.height ? Math.max(90, Math.min(150, Math.round(options.width * options.height / 6500))) : 120
  const maxNodes = limit(options.budgets?.nodes ?? options.budgets?.maxNodes, adaptiveBudget, 150)
  const maxEdges = limit(options.budgets?.edges ?? options.budgets?.maxEdges, 180, 180)
  const firstHopLimit = limit(options.budgets?.firstHop, 16, 16)
  const localLimit = Number(depth) >= 2 ? limit(options.budgets?.local, 48, 48) : firstHopLimit
  const target = Math.min(maxNodes, options.overview ? 90 : zoom >= 1.6 ? 150 : zoom >= 1.3 ? 120 : zoom < 0.65 ? 90 : 120)
  const selected = new Set(ids(options.selected).filter(id => byId.has(id)))
  const pinned = new Set(ids(options.pinned)), path = new Set(ids(options.path))
  const search = new Set(ids(options.searchHits)), retrieval = new Set(ids(options.retrievalHits))
  const staticImportance = options.importance || computeGraphImportance(nodes, links, communityData)
  const importance = Object.fromEntries(nodes.map(node => {
    const base = staticImportance[node.id] || {}, id = node.id
    const priority = selected.has(id) || pinned.has(id) ? 5 : search.has(id) ? 4 : retrieval.has(id) || path.has(id) ? 3 : 0
    return [id, { ...base, priority, selected: selected.has(id), pinned: pinned.has(id), search: search.has(id), retrieval: retrieval.has(id), path: path.has(id) }]
  }))
  const compare = (a, b) => importance[b].priority - importance[a].priority || Number(!!importance[a].incidental) - Number(!!importance[b].incidental) || Number(importance[b].bridge) - Number(importance[a].bridge) ||
    (importance[b].centrality || 0) - (importance[a].centrality || 0) || Number(importance[b].representative) - Number(importance[a].representative) ||
    (importance[b].typePriority || 0) - (importance[a].typePriority || 0) || (importance[b].score || 0) - (importance[a].score || 0) || String(a).localeCompare(String(b))
  const ordered = [...byId.keys()].sort(compare)
  const adjacent = new Map(nodes.map(node => [node.id, []]))
  for (const edge of links) { adjacent.get(edge.from).push(edge); adjacent.get(edge.to).push(edge) }

  const componentParent = new Map(nodes.map(node => [node.id, node.id]))
  const componentRoot = id => {
    let current = id
    while (componentParent.get(current) !== current) current = componentParent.get(current)
    let child = id
    while (componentParent.get(child) !== current) { const next = componentParent.get(child); componentParent.set(child, current); child = next }
    return current
  }
  for (const edge of links) {
    const a = componentRoot(edge.from), b = componentRoot(edge.to)
    if (a !== b) componentParent.set(String(a).localeCompare(String(b)) > 0 ? a : b, String(a).localeCompare(String(b)) > 0 ? b : a)
  }
  const communityComponents = new Map()
  for (const id of byId.keys()) {
    const group = membership[id] ?? 'unassigned'
    if (!communityComponents.has(group)) communityComponents.set(group, new Set())
    communityComponents.get(group).add(componentRoot(id))
  }

  // Partition before hiding records so expansion retains stable aggregate IDs.
  const buckets = new Map()
  const partitionOrder = [...byId.keys()].sort((a, b) => (staticImportance[b]?.score || 0) - (staticImportance[a]?.score || 0) || String(a).localeCompare(String(b)))
  for (const id of partitionOrder) {
    const node = byId.get(id), communityId = membership[id] ?? 'unassigned'
    const aggregateKind = ['chunk', 'vector'].includes(node.type) ? 'chunks' : 'community'
    const componentId = componentRoot(id)
    const suffix = communityComponents.get(communityId).size > 1 ? `:component:${encodeURIComponent(componentId)}` : ''
    const key = (aggregateKind === 'chunks' ? `aggregate:chunks:${communityId}` : `aggregate:${communityId}`) + suffix
    if (!buckets.has(key)) buckets.set(key, { id: key, communityId, componentId, aggregateKind, members: [] })
    buckets.get(key).members.push(id)
  }
  const groupLimit = Math.max(1, Math.min(32, Math.floor(maxNodes / 3)))
  let partitions = [...buckets.values()]
  if (partitions.length > groupLimit) {
    const components = new Map()
    for (const group of partitions) {
      if (!components.has(group.componentId)) components.set(group.componentId, new Map())
      const groups = components.get(group.componentId)
      // Consolidate chunk and semantic summaries only inside the same real
      // community before giving up any of its topology.
      if (!groups.has(group.communityId)) groups.set(group.communityId, { ...group,
        id: `aggregate:${group.communityId}:component:${encodeURIComponent(group.componentId)}`, aggregateKind: 'community', members: [] })
      groups.get(group.communityId).members.push(...group.members)
    }
    const allocations = [...components].map(([componentId, groups]) => {
      const orderedGroups = [...groups.values()]
      const largest = Math.max(...orderedGroups.map(group => group.members.length), 1)
      const strength = group => Math.max(...group.members.map(id => staticImportance[id]?.score || 0)) * 2 + Math.log1p(group.members.length) / Math.log1p(largest)
      orderedGroups.sort((a, b) => strength(b) - strength(a) || String(a.id).localeCompare(String(b.id)))
      return { componentId, groups: orderedGroups, slots: 1, size: orderedGroups.reduce((sum, group) => sum + group.members.length, 0) }
    })
    // Every independent source gets one slot. Extra slots go proportionally to
    // larger components, retaining their strongest real communities separately.
    for (let free = groupLimit - allocations.length; free > 0; free--) {
      const candidate = allocations.filter(entry => entry.slots < entry.groups.length)
        .sort((a, b) => b.size / (b.slots + 1) - a.size / (a.slots + 1) || String(a.componentId).localeCompare(String(b.componentId)))[0]
      if (!candidate) break
      candidate.slots++
    }
    partitions = allocations.flatMap(({ componentId, groups, slots }) => {
      if (groups.length <= slots) return groups
      const retained = groups.slice(0, slots - 1)
      return [...retained, { id: `aggregate:component:${encodeURIComponent(componentId)}:tail`, componentId,
        communityId: null, aggregateKind: 'tail', members: groups.slice(slots - 1).flatMap(group => group.members) }]
    })
  }
  if (partitions.length > groupLimit) {
    const tail = partitions.splice(Math.max(0, groupLimit - 1))
    partitions.push({ id: 'aggregate:tail', communityId: null, componentId: null, aggregateKind: 'tail', members: tail.flatMap(group => group.members).sort(compare) })
  }
  const reserve = Math.min(maxNodes, partitions.length), capacity = Math.max(0, maxNodes - reserve)
  const keep = new Set(), reasons = new Map()
  const add = (id, reason, cap = capacity) => {
    if (!byId.has(id) || keep.has(id) || keep.size >= cap) return false
    keep.add(id); reasons.set(id, reason); return true
  }
  // Connect each chosen semantic seed to an already visible seed through the
  // original semantic graph. A low centrality intermediate is not expendable.
  // Evidence fan-out never creates a semantic route between unrelated records.
  const addConnected = (id, reason, cap = capacity) => {
    if (keep.has(id) || isGraphSource(byId.get(id))) return add(id,reason,cap)
    const parents = new Map([[id,null]]), queue=[id]
    let targetId=null
    for(let i=0;i<queue.length && targetId===null;i++) {
      const current=queue[i]
      if(current!==id && keep.has(current) && !isGraphSource(byId.get(current))) { targetId=current;break }
      const neighbors=(adjacent.get(current)||[]).filter(edge=>!isProvenanceEdge(edge)).map(edge=>edge.from===current?edge.to:edge.from)
        .filter(other=>!parents.has(other)&&!isGraphSource(byId.get(other))).sort(compare)
      for(const other of neighbors)if(!parents.has(other)){parents.set(other,current);queue.push(other)}
    }
    const route=[]
    if(targetId!==null)for(let current=targetId;current!==null;current=parents.get(current))if(!keep.has(current))route.push(current)
    if(!route.length)return add(id,reason,cap)
    if(keep.size+route.length>cap)return false
    for(const member of route.reverse())add(member,member===id?reason:'connector',cap)
    return true
  }
  const priorityIds = ordered.filter(id => importance[id].priority > 0)
  for (const id of priorityIds) add(id, 'priority')

  // Exploration is local, with a shared neighbor cap across all selected seeds.
  let frontier = [...selected].filter(id => keep.has(id)), localAdded = 0, firstHopAdded = 0
  for (let hop = 0; hop < Math.min(2, Math.max(1, Number(depth) || 1)) && frontier.length; hop++) {
    const candidates = new Set()
    for (const id of frontier) for (const edge of adjacent.get(id)) {
      const other = edge.from === id ? edge.to : edge.from
      if (!keep.has(other)) candidates.add(other)
    }
    const next = []
    for (const id of [...candidates].sort(compare)) {
      if (localAdded >= localLimit || (hop === 0 && firstHopAdded >= firstHopLimit)) break
      if (add(id, 'neighbor')) { next.push(id); localAdded++; if (hop === 0) firstHopAdded++ }
    }
    frontier = next
  }

  if (!selected.size) {
    const baseCapacity = Math.max(keep.size, Math.min(capacity, target - reserve))
    const eligible = id => {
      const node = byId.get(id)
      if (mode === 'rag') return isGraphSource(node)
      if (node.type === 'document') return mode !== 'graph'
      if (isGraphSource(node)) return mode !== 'graph' && zoom >= 1.6
      if (zoom < 0.65) return false
      return !options.overview || importance[id].representative
    }
    const claims = new Set()
    const candidates = ordered.filter(eligible).filter(id => {
      if (byId.get(id).type !== 'relation') return true
      const neighbors = adjacent.get(id).filter(edge => !isProvenanceEdge(edge)).map(edge => edge.from === id ? edge.to : edge.from).sort()
      const signature = JSON.stringify([byId.get(id).label, neighbors])
      if (!neighbors.length || claims.has(signature)) return false
      claims.add(signature); return true
    })
    const quota = Math.min(16, Math.floor(baseCapacity / 3))
    let representatives = 0
    // Source and community quotas are small reservations, then importance fills
    // the remainder. This keeps one high-degree upload from hiding all sources.
    for (const id of candidates.filter(id => byId.get(id).type === 'document').slice(0, quota)) add(id, 'representative', baseCapacity)
    for (const id of candidates) if (importance[id].representative && representatives < quota) {
      if (addConnected(id, 'representative', baseCapacity)) representatives++
    }
    for (const id of candidates.filter(id => importance[id].bridge && !importance[id].incidental)) addConnected(id, 'bridge', baseCapacity)
    const claimLimit = Math.max(1, Math.floor(baseCapacity / 5))
    let claimCount = [...keep].filter(id => byId.get(id).type === 'relation').length
    for (const id of candidates) {
      if (byId.get(id).type === 'relation' && claimCount >= claimLimit) continue
      if (addConnected(id, 'rank', baseCapacity) && byId.get(id).type === 'relation') claimCount++
    }
  }

  const expanded = new Set(ids(options.expanded))
  const evictRanked = () => {
    const victim = [...keep].reverse().find(id => ['rank', 'representative', 'bridge'].includes(reasons.get(id)))
    if (victim != null) { keep.delete(victim); reasons.delete(victim) }
  }
  for (const group of partitions) {
    const legacy = expanded.has(group.id) || expanded.has(group.communityId) || expanded.has(`aggregate:${group.communityId}`)
    const count = limit(options.expansionCounts?.[group.id], legacy ? 16 : 0, capacity)
    const candidates = group.members.filter(id => !keep.has(id)).slice(0, count)
    for (const id of candidates) {
      if (keep.size >= capacity) evictRanked()
      add(id, 'expanded')
    }
  }

  // One best evidence route per inspected record, then its source document.
  // Tracing upstream never traverses a document's sibling chunks.
  const traceEdges = new Set()
  const traceQueue = [...keep].filter(id => ['priority', 'neighbor', 'expanded'].includes(reasons.get(id)))
  for (let i = 0; i < traceQueue.length; i++) {
    const id = traceQueue[i], current = byId.get(id)
    const upstream = adjacent.get(id).filter(edge => {
      const other = byId.get(edge.from === id ? edge.to : edge.from)
      return isProvenanceEdge(edge) && ((other.type === 'document' && current.type !== 'document') ||
        (other.type === 'chunk' && !isGraphSource(current)))
    }).sort((a, b) => {
      const aId = a.from === id ? a.to : a.from, bId = b.from === id ? b.to : b.from
      return Number(keep.has(bId)) - Number(keep.has(aId)) || compare(aId, bId)
    })
    for (const edge of upstream.slice(0, 1)) {
      const other = edge.from === id ? edge.to : edge.from
      if (!keep.has(other) && keep.size >= capacity) evictRanked()
      if (add(other, 'provenance')) traceQueue.push(other)
      if (keep.has(other)) traceEdges.add(edge)
    }
  }

  const visible = nodes.filter(node => keep.has(node.id)), mapping = {}, byType = {}
  for (const node of visible) mapping[node.id] = node.id
  const communityLookup = new Map(communities.map(group => [group.id, group]))
  for (const group of partitions) {
    const memberIds = group.members.filter(id => !keep.has(id))
    if (!memberIds.length || visible.length >= maxNodes) continue
    const memberLabels = [...new Set(memberIds.map(id=>byId.get(id)).filter(node=>['entity','concept','document'].includes(node.type)).map(node=>node.label).filter(Boolean))]
    const label = group.aggregateKind === 'tail' ? `独立分组${memberLabels.length ? ' · '+memberLabels[0] : ''}` : group.aggregateKind === 'chunks' ? '证据片段' : communityLookup.get(group.communityId)?.label || memberLabels[0] || '知识分组'
    visible.push({ id: group.id, type: 'community', label: `${label} +${memberIds.length}`, communityId: group.communityId,
      aggregateKind: group.aggregateKind, componentId: group.componentId, memberIds, count: memberIds.length, synthetic: true, aggregationOnly: true,
      detail: `显示聚合 · ${memberIds.length} 个节点（不代表业务事实）` })
    for (const id of memberIds) mapping[id] = group.id
  }
  for (const node of nodes) if (!keep.has(node.id)) byType[node.type || 'unknown'] = (byType[node.type || 'unknown'] || 0) + 1
  const groups = communities.map(group => ({ ...group, expanded: expanded.has(group.id) || partitions.some(part => part.communityId === group.id && options.expansionCounts?.[part.id] > 0),
    hiddenCount: (group.members || []).filter(id => !keep.has(id)).length }))

  const direct = [], aggregated = new Map()
  for (const edge of links) {
    const from = mapping[edge.from], to = mapping[edge.to]
    if (from === edge.from && to === edge.to) { direct.push(edge); continue }
    if (!from || !to || from === to || from === 'aggregate:tail' || to === 'aggregate:tail') continue
    const key = JSON.stringify([from, to])
    if (!aggregated.has(key)) aggregated.set(key, { id: `aggregate-edge:${key}`, from, to, label: '聚合连接', type: 'aggregation',
      synthetic: true, aggregationOnly: true, count: 0, originalEdges: [] })
    const link = aggregated.get(key)
    link.count++; link.originalEdges.push(edge)
  }
  const edgeScore = edge => {
    const original = edge.aggregationOnly ? edge.originalEdges : [edge]
    let bridge = 0, confidence = null, weight = 0
    for (const factual of original) {
      if (!isProvenanceEdge(factual) && !isGraphSource(byId.get(factual.from)) && !isGraphSource(byId.get(factual.to)) &&
        membership[factual.from] != null && membership[factual.to] != null && membership[factual.from] !== membership[factual.to]) bridge = 60
      // Unknown confidence is neutral; never create or attach a factual score.
      const observed = factual.confidence == null ? NaN : Number(factual.confidence)
      if (Number.isFinite(observed)) confidence = Math.max(confidence ?? -10, Math.max(-10, Math.min(10, (observed - 0.5) * 20)))
      weight = Math.max(weight, edgeWeight(factual))
    }
    return (traceEdges.has(edge) ? 1000 : 0) + (path.has(edge.from) && path.has(edge.to) ? 2000 : 0) + bridge + (confidence ?? 0) + weight +
      (importance[edge.from]?.priority || 0) * 10 + (importance[edge.to]?.priority || 0) * 10 +
      (importance[edge.from]?.score || 0) + (importance[edge.to]?.score || 0)
  }
  const edgeScores = new Map([...direct, ...aggregated.values()].map(edge => [edge, edgeScore(edge)]))
  const candidates = [...direct, ...aggregated.values()].sort((a, b) => edgeScores.get(b) - edgeScores.get(a) ||
    Number(!!a.aggregationOnly) - Number(!!b.aggregationOnly) || String(a.id ?? `${a.from}:${a.to}`).localeCompare(String(b.id ?? `${b.from}:${b.to}`)))
  // A maximum-priority spanning forest keeps every displayed component legible
  // before filling the remaining budget with redundant dense-region edges.
  const parent = new Map(visible.map(node => [node.id, node.id]))
  const root = id => { let current = id; while (parent.get(current) !== current) current = parent.get(current); return current }
  const chosen = new Set()
  for (const edge of candidates) {
    if (chosen.size >= maxEdges) break
    const a = root(edge.from), b = root(edge.to)
    if (a !== b || traceEdges.has(edge) || (path.has(edge.from) && path.has(edge.to))) {
      chosen.add(edge); parent.set(a, b)
    }
  }
  for (const edge of candidates) { if (chosen.size >= maxEdges) break; chosen.add(edge) }
  const visibleEdges = [...chosen], shownDirect = visibleEdges.filter(edge => !edge.aggregationOnly).length
  return { nodes: visible, edges: visibleEdges, groups, mapping, importance,
    hiddenCounts: { nodes: nodes.length - keep.size, edges: links.length - shownDirect, byType },
    totalNodes: nodes.length, totalEdges: edges.length,
    diagnostics: { nodeBudget: maxNodes, edgeBudget: maxEdges, visibleNodes: visible.length, visibleEdges: visibleEdges.length,
      omittedPriorityNodes: priorityIds.filter(id => !keep.has(id)).length, firstHopAdded, localAdded,
      expandedNodes: [...reasons.values()].filter(reason => reason === 'expanded').length,
      provenanceNodes: [...reasons.values()].filter(reason => reason === 'provenance').length,
      omittedDisplayEdges: Math.max(0, candidates.length - visibleEdges.length), aggregateNodes: visible.length - keep.size } }
}
