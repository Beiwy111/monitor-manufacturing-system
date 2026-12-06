import test from 'node:test'
import assert from 'node:assert/strict'
import { createWorkReportRetry } from './workReportRetry.js'

test('retry keeps the same report request id after a failed response', () => {
  const retry = createWorkReportRetry()
  const fields = { dispatchId: 'DT1', reportQty: 3, startTime: '08:00', endTime: '09:00', remark: '' }
  const first = retry.prepare(fields)
  const second = retry.prepare({ ...fields })
  assert.ok(first.requestId)
  assert.equal(first.requestId, second.requestId)
})

test('a successful submission or edited report gets a new request id', () => {
  const retry = createWorkReportRetry()
  const first = retry.prepare({ dispatchId: 'DT1', reportQty: 3 })
  const edited = retry.prepare({ dispatchId: 'DT1', reportQty: 4 })
  assert.notEqual(edited.requestId, first.requestId)
  retry.complete(edited.requestId)
  assert.notEqual(retry.prepare({ dispatchId: 'DT1', reportQty: 4 }).requestId, edited.requestId)
})

test('late success from another request does not discard the pending retry id', () => {
  const retry = createWorkReportRetry()
  const pending = retry.prepare({ dispatchId: 'DT1', reportQty: 4 })
  retry.complete('old-request')
  assert.equal(retry.prepare({ dispatchId: 'DT1', reportQty: 4 }).requestId, pending.requestId)
})

test('an unacknowledged report stays pending for its dispatch until success', () => {
  const retry = createWorkReportRetry()
  assert.equal(retry.hasPendingFor('DT1'), false)
  const pending = retry.prepare({ dispatchId: 'DT1', reportQty: 3 })
  assert.equal(retry.hasPendingFor('DT1'), true)
  assert.equal(retry.hasPendingFor('DT2'), false)
  retry.complete(pending.requestId)
  assert.equal(retry.hasPendingFor('DT1'), false)
})

test('switching A to B and back restores A payload and keeps its original retry id', () => {
  const retry = createWorkReportRetry()
  const fieldsA = { dispatchId: 'A', reportQty: 3, startTime: '08:00', endTime: '09:00', remark: 'A report' }
  const first = retry.prepare(fieldsA)
  retry.prepare({ dispatchId: 'B', reportQty: 8, startTime: '10:00', endTime: '11:00', remark: 'B report' })
  const restored = retry.restore('A')
  assert.deepEqual(restored, fieldsA)
  assert.equal(retry.prepare(restored).requestId, first.requestId)
})

test('restored form is independent and acknowledging another station does not discard it', () => {
  const retry = createWorkReportRetry()
  const first = retry.prepare({ dispatchId: 'A', reportQty: 3 })
  const second = retry.prepare({ dispatchId: 'B', reportQty: 8 })
  const form = retry.restore('A')
  form.reportQty = 999
  assert.equal(retry.restore('A').reportQty, 3)
  retry.complete(second.requestId)
  assert.equal(retry.prepare(retry.restore('A')).requestId, first.requestId)
  retry.complete(first.requestId)
  assert.equal(retry.restore('A'), null)
})
