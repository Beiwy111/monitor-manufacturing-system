import { uploadedKnowledgeGraph } from '../../../utils/workbenchGraph.js'
import { jobEvidence } from './knowledgeLibrary.js'

export const pendingIngestion = job => ['queued', 'running'].includes(job?.status)

// A completed listing is a baseline, never evidence of a completion event.
export function createCompletionTracker(published) {
  const seen = new Map()
  return {
    observe(rows, { submitted = false } = {}) {
      for (const row of rows) {
        if (!row?.id) continue
        const prior = seen.get(row.id)
        seen.set(row.id, row.status)
        if (row.status === 'completed' && (pendingIngestion({status:prior}) || (submitted && prior !== 'completed')))
          published({jobId:row.id, revision:row.updatedAt || undefined, filename:row.filename || ''})
      }
    },
    invalidate(id) { seen.delete(id) },
    reset() { seen.clear() },
  }
}

// Only the authorized completed-job endpoint supplies new graph records.
// Identity and view snapshots prevent late responses entering a changed scope.
export function createPublishedJobLoader({ readScope, request, apply }) {
  let generation = 0
  const pending = new Map(), completed = new Map()
  const keyOf = scope => JSON.stringify([scope.token,scope.canIngest,scope.source,scope.jobId,scope.query])
  function cancel(id) {
    if (id == null) generation++
    for (const [key, value] of pending) if (id == null || value.jobId === id) { value.controller.abort(); pending.delete(key) }
    for (const [key, value] of completed) if (id == null || value.jobId === id) completed.delete(key)
  }
  return { cancel,
    async load(event) {
      const scope = {...readScope()}, identity = keyOf(scope), current = generation
      if (!scope.canIngest || !scope.token || typeof event?.jobId !== 'string' || !event.jobId) return null
      const key = JSON.stringify([identity,event.jobId])
      if (pending.has(key) || (event.revision && completed.get(key)?.revision === event.revision)) return null
      const controller = new AbortController(), operation = {controller,jobId:event.jobId}
      pending.set(key, operation)
      try {
        const job = await request(scope.token,'/jobs/'+encodeURIComponent(event.jobId),'GET',controller.signal)
        if (controller.signal.aborted || current !== generation || identity !== keyOf(readScope())) return null
        if (job?.id !== event.jobId) throw new Error('入库资料编号不一致，请刷新。')
        const graph = uploadedKnowledgeGraph(jobEvidence(job))
        const revision = job.updatedAt || event.revision || JSON.stringify([job.counts,job.chunks,job.entities,job.relations])
        if (completed.get(key)?.revision === revision) return null
        const outsideScope = scope.source !== 'all' && !(scope.source === 'uploads' && !scope.query?.trim() && (!scope.jobId || scope.jobId === job.id))
        const result = {jobId:job.id,revision,filename:job.filename || '',nodeIds:graph.nodes.map(node=>node.id),
          documentId:JSON.stringify(['doc',job.id]),applied:!outsideScope,outsideScope}
        if (!outsideScope) apply(graph,job,result)
        completed.set(key,{jobId:job.id,revision})
        return result
      } catch (error) {
        if (controller.signal.aborted || current !== generation || identity !== keyOf(readScope())) return null
        throw error
      } finally { if (pending.get(key) === operation) pending.delete(key) }
    },
  }
}
