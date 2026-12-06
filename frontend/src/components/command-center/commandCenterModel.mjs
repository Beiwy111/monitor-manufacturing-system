export function buildConnections(cities = [], selectedCode = '', origin = null) {
  const located = cities.filter(c => Number.isFinite(+c.longitude) && Number.isFinite(+c.latitude))
  const source = origin || located.find(c => c.code === selectedCode) || [...located].sort((a,b)=>(b.orderCount||0)-(a.orderCount||0))[0]
  if (!source) return []
  return located.filter(c => c.code !== source.code && (c.longitude !== source.longitude || c.latitude !== source.latitude))
    .map(to => ({ from: source, to, kind: origin ? 'distribution' : 'coverage' }))
}

export function selectedOrders(cities = [], code = '', all = []) {
  return cities.find(c => c.code === code)?.recentOrders || all
}

export function summarizeStages(workshops = []) {
  const stages = new Map()
  for (const ws of workshops) {
    if (!ws.parentStepKey) continue
    if (!stages.has(ws.parentStepKey)) stages.set(ws.parentStepKey, {
      key: ws.parentStepKey, name: ws.parentStepName, plannedQty: 0, completedQty: 0, running: 0, fault: 0, total: 0, workshops: [],
    })
    const stage = stages.get(ws.parentStepKey)
    for (const key of ['plannedQty', 'completedQty', 'running', 'fault', 'total']) stage[key] += Number(ws[key]) || 0
    stage.workshops.push(ws)
  }
  return [...stages.values()].map(s => ({ ...s, progress: s.plannedQty ? Math.min(100, Math.round(s.completedQty / s.plannedQty * 100)) : 0 }))
}

export function workshopSelectionDetails(workshops = [], selection = null) {
  if (!selection) return null
  if (selection.type === 'workshop') return workshops.find(w => w.key === selection.key) || null
  const stage=summarizeStages(workshops).find(s => s.key === selection.key)
  return stage ? { ...stage, isRunning: stage.workshops.some(w=>w.isRunning), status:stage.fault?'abnormal':'normal' } : null
}

let geography
export async function loadChina() {
  if (!geography) geography = fetch('/command-center/china.json').then(r => {
    if (!r.ok) throw new Error('地图资源加载失败')
    return r.json()
  }).catch(e => { geography = null; throw e })
  return geography
}
