import { test } from 'node:test'
import assert from 'node:assert/strict'
import { buildConnections, selectedOrders, summarizeStages, workshopSelectionDetails } from '../src/components/command-center/commandCenterModel.mjs'

const cities = [
  { code: '440300', name: '深圳市', longitude: 114, latitude: 22, orderCount: 5, recentOrders: [{ orderNo: 'SZ1' }] },
  { code: '110000', name: '北京市', longitude: 116, latitude: 40, orderCount: 2, recentOrders: [{ orderNo: 'BJ1' }] },
]
test('coverage arcs originate at a real observation city and never connect to themselves', () => {
  const arcs = buildConnections(cities, '110000', null)
  assert.equal(arcs.length, 1)
  assert.equal(arcs[0].from.name, '北京市')
  assert.equal(arcs[0].to.name, '深圳市')
  assert.equal(arcs[0].kind, 'coverage')
  assert.deepEqual(buildConnections([], '', null), [])
})
test('an explicitly configured factory creates factory-to-customer connections', () => {
  const arcs = buildConnections(cities, '', { name: '实际工厂', longitude: 120, latitude: 30 })
  assert.equal(arcs.length, 2)
  assert.equal(arcs[0].from.name, '实际工厂')
  assert.equal(arcs[0].kind, 'distribution')
})
test('selected city orders exclude other cities and unknown selection resets globally', () => {
  assert.deepEqual(selectedOrders(cities, '110000', [{ orderNo: 'GLOBAL' }]), [{ orderNo: 'BJ1' }])
  assert.deepEqual(selectedOrders(cities, 'gone', [{ orderNo: 'GLOBAL' }]), [{ orderNo: 'GLOBAL' }])
})
test('factory load sums workshop quantities without assigning activity to idle lines', () => {
  const stages = summarizeStages([
    { key: 'a', parentStepKey: 'assembly', parentStepName: '整机组装', plannedQty: 10, completedQty: 3, running: 1, fault: 0, total: 2, isRunning: true },
    { key: 'b', parentStepKey: 'assembly', parentStepName: '整机组装', plannedQty: 20, completedQty: 2, running: 0, fault: 1, total: 2, isRunning: false },
  ])
  assert.equal(stages[0].plannedQty, 30)
  assert.equal(stages[0].completedQty, 5)
  assert.equal(stages[0].running, 1)
  assert.equal(stages[0].fault, 1)
  assert.equal(stages[0].progress, 17)
  assert.deepEqual(summarizeStages([]), [])
})
test('default observation node uses order volume and selected workshop follows current snapshot', () => {
  const arcs=buildConnections([{...cities[0],orderCount:1},{...cities[1],orderCount:9}], '', null)
  assert.equal(arcs[0].from.name,'北京市')
  const selection={type:'workshop',key:'a'}
  const first=[{key:'a',name:'组装一车间',parentStepKey:'assembly',parentStepName:'整机组装',completedQty:2,isRunning:true,running:1}]
  assert.equal(workshopSelectionDetails(first,selection).completedQty,2)
  const refreshed=[{...first[0],completedQty:10,isRunning:false,running:1}]
  assert.equal(workshopSelectionDetails(refreshed,selection).completedQty,10)
  assert.equal(workshopSelectionDetails(refreshed,{type:'stage',key:'assembly'}).isRunning,false)
  assert.equal(workshopSelectionDetails([],selection),null)
})
