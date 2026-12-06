/** Keep a retry identity until the same business submission receives a success. */
export function createWorkReportRetry() {
  const pendingByDispatch = new Map()
  return {
    prepare(fields) {
      const signature = JSON.stringify([fields.dispatchId, fields.reportQty, fields.startTime, fields.endTime, fields.remark || ''])
      let pending = pendingByDispatch.get(fields.dispatchId)
      if (!pending || pending.signature !== signature) {
        const requestId = globalThis.crypto?.randomUUID?.() || `${Date.now()}-${Math.random().toString(36).slice(2)}`
        pending = { signature, requestId, fields: { ...fields } }
        pendingByDispatch.set(fields.dispatchId, pending)
      }
      return { ...fields, requestId: pending.requestId }
    },
    hasPendingFor(dispatchId) {
      return pendingByDispatch.has(dispatchId)
    },
    restore(dispatchId) {
      const pending = pendingByDispatch.get(dispatchId)
      return pending ? { ...pending.fields } : null
    },
    complete(requestId) {
      for (const [dispatchId, pending] of pendingByDispatch) {
        if (pending.requestId === requestId) pendingByDispatch.delete(dispatchId)
      }
    }
  }
}
