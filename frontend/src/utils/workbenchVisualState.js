// Visual state only. Never dispatch tools or synthesize progress from a timer.
export function corePhase(message, busy, input) {
  if (busy) return message?.routing || message?.directChat ? 'thinking' : 'working'
  if (input) return 'typing'
  const production = message?.productionFlow, order = message?.orderFlow
  if(message?.evidenceInvalidated || message?.workflow?.invalidated || message?.result?.verdict==='DATA_CHANGED' ||
    production?.status==='FAILED' || production?.uncertainDecision || production?.result?.allDone===false || order?.needsRecovery) return 'error'
  if (['FAILED', 'INTERRUPTED'].includes(message?.status)) return 'error'
  if (['PENDING', 'NEEDS_INPUT', 'PREPARING'].includes(production?.status) || ['READY','COLLECTING'].includes(order?.orderDraft?.status)) return 'waiting'
  if (production?.status==='REJECTED' || ['CANCELLED','EXPIRED'].includes(order?.orderDraft?.status) || message?.result?.historyEvidenceOmitted) return 'idle'
  return message?.status === 'COMPLETED' ? 'complete' : 'idle'
}

export function observedNetwork(model) {
  if (!model || model.invalidated || model.omitted) return { nodes: [], edges: [] }
  const nodes = (model.roles || []).filter(role => !['UNCALLED','UNKNOWN','WAITING','INVALIDATED'].includes(role.status))
    .map(role => ({ ...role, active: !!model.live && role.status === 'RUNNING',
      toolActive: !!model.live && (role.steps || []).some(step => step.status === 'RUNNING') }))
  const ids = new Set(nodes.map(node => node.agentId))
  const edges = new Map()
  let planned = false
  for (const event of model.events || []) {
    if(event.kind === 'PLAN_CONFIRMED' && event.agentId === 'SUP' && event.status === 'COMPLETED') planned = true
    // NaturalLanguageRuntime starts only roles in the confirmed Supervisor plan.
    // A completed lifecycle is a returned role receipt, not proof of a business write.
    // Merely listing a role in the plan never creates a dispatch edge.
    if(planned && ids.has('SUP') && ids.has(event.agentId) && event.agentId !== 'SUP') {
      if(event.kind === 'AGENT_STARTED') edges.set(`SUP>${event.agentId}`,
        {key:`SUP>${event.agentId}`,from:'SUP',to:event.agentId,sequence:event.seq,kind:'dispatch'})
      if(event.kind === 'AGENT_COMPLETED' && event.status === 'COMPLETED') edges.set(`${event.agentId}>SUP`,
        {key:`${event.agentId}>SUP`,from:event.agentId,to:'SUP',sequence:event.seq,kind:'return'})
    }
    if (event.kind !== 'HANDOFF' || !ids.has(event.fromAgent) || !ids.has(event.toAgent) || event.fromAgent === event.toAgent) continue
    const key = `${event.fromAgent}>${event.toAgent}`
    edges.set(key, { key, from: event.fromAgent, to: event.toAgent, sequence: event.seq,kind:event.toAgent==='SUP'?'return':'handoff' })
  }
  return { nodes, edges: [...edges.values()] }
}
