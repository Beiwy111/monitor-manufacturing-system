// Visual categories are not domain classifications; palette follows detected communities.
export const communityColors = ['#5279db','#279f9c','#9270cd','#c99442','#5b9c75','#627da9','#a36e90','#a47b54']
export function communityColor(id) {
  let h=0;for(const char of String(id||''))h=(h*31+char.charCodeAt(0))>>>0
  return communityColors[h%communityColors.length]
}
export function positionMap(result, graph) {
  const map=new Map((result?.positions||[]).map(p=>[p.id,[p.x,p.y]]))
  const occupied=graph.nodes.filter(n=>n.type!=='community').map(n=>map.get(n.id)).filter(Boolean)
  for(const node of graph.nodes) if(node.type==='community') {
    if(map.has(node.id))continue
    const points=(node.memberIds||node.members||[]).map(id=>map.get(id)).filter(Boolean)
    if(points.length){
      const center=[points.reduce((s,p)=>s+p[0],0)/points.length,points.reduce((s,p)=>s+p[1],0)/points.length]
      let candidate=center,step=0
      while(occupied.some(p=>Math.hypot(p[0]-candidate[0],p[1]-candidate[1])<82)){
        step++;const radius=Math.sqrt(step)*48,angle=step*2.39996323
        candidate=[center[0]+Math.cos(angle)*radius,center[1]+Math.sin(angle)*radius]
      }
      map.set(node.id,candidate);occupied.push(candidate)
    }
  }
  return map
}
export function edgeKey(edge){return JSON.stringify([edge.from,edge.to,edge.label||''])}
export function highlightedEdge(edge, traceAvailable, tracedEdges, selectedNodes){
  return traceAvailable ? tracedEdges.has(edgeKey(edge)) : selectedNodes.has(edge.from)&&selectedNodes.has(edge.to)
}
export function retrievalFlow(trace){
  const stage=(trace?.stages||[]).filter(s=>s.status==='RUNNING'&&!s.receiptOnly).at(-1)
  const active=trace?.source==='live'&&trace?.status==='RUNNING'&&!!stage
  const returning=['CONTEXT_READY','ANSWER'].includes(stage?.id)
  return {active,direction:returning?-1:1,color:returning?'#967cbb':stage?.id==='GRAPH_EXPANSION'?'#58a5a1':'#6c9ede'}
}
export function visibleEdgeBudget(edges, highlighted=new Set(),limit=5000) {
  if(edges.length<=limit)return edges
  const active=[],rest=[]
  for(const edge of edges)(highlighted.has(edge.from)||highlighted.has(edge.to)?active:rest).push(edge)
  const stride=Math.max(1,Math.ceil(rest.length/Math.max(1,limit-active.length)))
  return [...active,...rest.filter((_,i)=>i%stride===0)].slice(0,Math.max(limit,active.length))
}
