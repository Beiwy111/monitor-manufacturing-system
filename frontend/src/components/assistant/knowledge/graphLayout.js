import { forceSimulation, forceManyBody, forceLink, forceCollide, forceX, forceY } from 'd3-force'
import { detectCommunities, edgeWeight, isProvenanceEdge, realGraphEdges } from './graphCommunities.js'

const goldenAngle = Math.PI * (3 - Math.sqrt(5))
const spacing = 58
const baseSizes = { document: 40, entity: 32, concept: 31, relation: 27, vector: 26, chunk: 23, tag: 22, community: 46 }
export function nodeDiameter(type, degree, selected = false) {
  return (baseSizes[type] || 28) + Math.min(12, Math.sqrt(Math.max(0, degree || 0)) * 2.2) + (selected ? 7 : 0)
}

function previousPositions(previous) {
  if (previous instanceof Map) return new Map([...previous].map(([id, p]) => [id, Array.isArray(p) ? { id, x: p[0], y: p[1] } : p]).filter(([,p])=>Number.isFinite(p?.x)&&Number.isFinite(p?.y)))
  return new Map((Array.isArray(previous) ? previous : previous?.positions || []).filter(p => Number.isFinite(p.x) && Number.isFinite(p.y)).map(p => [p.id, p]))
}

// A hard, size-aware pass complements D3's soft collision force. Existing
// anchors remain exact; newly introduced records move around them.
function clearCollisions(points, anchored = new Set(), gap = spacing, positiveOnly = false) {
  const cell = Math.max(gap, ...points.map(point => (point.radius || 0) * 2 + 12))
  const buckets = new Map(), key = (x,y) => `${x},${y}`
  const free = point => {
    if (positiveOnly && (point.x < 50 || point.y < 50)) return false
    const bx=Math.floor(point.x/cell), by=Math.floor(point.y/cell)
    for(let dx=-1;dx<=1;dx++)for(let dy=-1;dy<=1;dy++)for(const other of buckets.get(key(bx+dx,by+dy)) || []) {
      if(Math.hypot(point.x-other.x,point.y-other.y)<Math.max(gap,(point.radius||0)+(other.radius||0)+12)) return false
    }
    return true
  }
  for(const point of [...points].sort((a,b)=>Number(anchored.has(b.id))-Number(anchored.has(a.id)))) {
    const x=point.x,y=point.y
    if(!anchored.has(point.id))for(let attempt=1;!free(point);attempt++) {
      const radius=Math.sqrt(attempt)*Math.max(gap,point.radius||0)*0.65
      point.x=x+Math.cos(attempt*goldenAngle)*radius
      point.y=y+Math.sin(attempt*goldenAngle)*radius
    }
    const bucket=key(Math.floor(point.x/cell),Math.floor(point.y/cell))
    if(!buckets.has(bucket))buckets.set(bucket,[])
    buckets.get(bucket).push(point)
  }
}

export function computeGraphLayout(nodes, edges, options = {}) {
  const width=Math.max(1,Number(options.width)||1000),height=Math.max(1,Number(options.height)||700)
  const gap=Math.max(spacing,Number(options.nodeSpacing)||spacing)
  const ordered=[...new Map(nodes.map(node=>[node.id,node])).values()].sort((a,b)=>String(a.id).localeCompare(String(b.id)))
  const analysis=detectCommunities(ordered,edges),membership={...analysis.membership,...options.membership}
  for(const group of options.communities||[])for(const id of group.members||[])membership[id]=group.id
  for(const node of ordered)if(node.communityId!=null)membership[node.id]=node.communityId
  if(!ordered.length)return {positions:[],...analysis,width,height}
  const links=realGraphEdges(ordered,edges).sort((a,b)=>JSON.stringify([a.from,a.to,a.label,edgeWeight(a)]).localeCompare(JSON.stringify([b.from,b.to,b.label,edgeWeight(b)])))
  const adjacency=new Map(ordered.map(node=>[node.id,[]])),byNode=new Map(ordered.map(node=>[node.id,node]))
  for(const edge of links){adjacency.get(edge.from).push(edge.to);adjacency.get(edge.to).push(edge.from)}
  const groups=new Map()
  for(const node of ordered){
    const id=membership[node.id]??`independent:${node.id}`
    if(!groups.has(id))groups.set(id,{id,members:[],links:[]})
    groups.get(id).members.push(node.id)
  }
  for(const edge of links)if(membership[edge.from]===membership[edge.to])groups.get(membership[edge.from])?.links.push(edge)
  // Stage 1: each actual semantic community settles independently. Concentric
  // importance seeds keep cores central; local springs preserve real topology.
  const blocks=[...groups.values()].sort((a,b)=>String(a.id).localeCompare(String(b.id))).map(group=>{
    const ranked=[...group.members].sort((a,b)=>(options.importance?.[b]?.score||0)-(options.importance?.[a]?.score||0)||adjacency.get(b).length-adjacency.get(a).length||String(a).localeCompare(String(b)))
    const local=ranked.map((id,i)=>{
      const node=byNode.get(id),rendered=Number(node.symbolSize || node.diameter || options.nodeSizes?.[id])
      return {id,radius:(Number.isFinite(rendered)&&rendered>0?rendered:nodeDiameter(node.type,analysis.degrees[id]))/2,
        x:Math.cos(i*goldenAngle)*Math.sqrt(i)*gap,y:Math.sin(i*goldenAngle)*Math.sqrt(i)*gap}
    })
    if(local.length>1){
      const springs=group.links.map(edge=>({source:edge.from,target:edge.to,weight:edgeWeight(edge),evidence:isProvenanceEdge(edge)}))
      forceSimulation(local).stop().force('charge',forceManyBody().strength(-150).theta(0.95))
        .force('links',forceLink(springs).id(point=>point.id).distance(edge=>edge.evidence?96:78).strength(edge=>Math.min(0.32,edge.weight*0.12)))
        .force('collision',forceCollide(point=>Math.max(gap/2,point.radius+6)).iterations(3))
        .force('x',forceX(0).strength(0.035)).force('y',forceY(0).strength(0.035))
        .velocityDecay(0.45).alphaDecay(0.04).tick(local.length>1500?105:140)
    }
    clearCollisions(local,new Set(),gap)
    const cx=local.reduce((sum,p)=>sum+p.x,0)/local.length,cy=local.reduce((sum,p)=>sum+p.y,0)/local.length
    for(const point of local){point.x-=cx;point.y-=cy}
    return {...group,points:local,radius:Math.max(...local.map(point=>Math.hypot(point.x,point.y)+point.radius))+18}
  })
  // Stage 2: communities are variable-radius bodies. Real cross-community
  // relations supply springs; unrelated groups only participate in geometry.
  // This replaces component shelves, so disconnected records cannot form rows.
  const aspect=Math.max(0.65,Math.min(2,width/height)),averageRadius=Math.sqrt(blocks.reduce((sum,b)=>sum+b.radius*b.radius,0)/blocks.length)
  blocks.forEach((block,i)=>{block.x=Math.cos(i*goldenAngle)*Math.sqrt(i)*averageRadius*2*Math.sqrt(aspect);block.y=Math.sin(i*goldenAngle)*Math.sqrt(i)*averageRadius*2/Math.sqrt(aspect)})
  const cross=new Map()
  for(const edge of links){
    const from=membership[edge.from],to=membership[edge.to]
    if(from===to||!groups.has(from)||!groups.has(to))continue
    const pair=[from,to].sort(),key=JSON.stringify(pair)
    if(!cross.has(key))cross.set(key,{source:pair[0],target:pair[1],weight:0})
    cross.get(key).weight+=edgeWeight(edge)
  }
  if(blocks.length>1)forceSimulation(blocks).stop()
    .force('charge',forceManyBody().strength(block=>-block.radius*18).theta(0.9))
    .force('links',forceLink([...cross.values()]).id(block=>block.id).distance(link=>link.source.radius+link.target.radius+42).strength(link=>Math.min(0.16,0.035*Math.log1p(link.weight))))
    .force('collision',forceCollide(block=>block.radius+16).iterations(4))
    .force('x',forceX(0).strength(0.055/aspect)).force('y',forceY(0).strength(0.055*aspect))
    .velocityDecay(0.5).alphaDecay(0.035).tick(180)
  clearCollisions(blocks,new Set(),24)
  const positions=blocks.flatMap(block=>block.points.map(point=>({...point,x:point.x+block.x,y:point.y+block.y})))
  const minX=Math.min(...positions.map(p=>p.x)),minY=Math.min(...positions.map(p=>p.y))
  const extentX=Math.max(...positions.map(p=>p.x))-minX,extentY=Math.max(...positions.map(p=>p.y))-minY
  const dx=Math.max(50,(width-extentX)/2)-minX,dy=Math.max(50,(height-extentY)/2)-minY
  for(const point of positions){point.x+=dx;point.y+=dy}
  const previous=previousPositions(options.previous),anchored=new Set()
  for(const point of positions)if(previous.has(point.id)){Object.assign(point,previous.get(point.id));anchored.add(point.id)}
  if(anchored.size){
    for(const point of positions)if(!anchored.has(point.id)){
      const neighbors=adjacency.get(point.id).filter(id=>previous.has(id)).map(id=>previous.get(id))
      const nearby=neighbors.length?neighbors:positions.filter(p=>anchored.has(p.id)&&membership[p.id]===membership[point.id])
      if(nearby.length){point.x=nearby.reduce((sum,p)=>sum+p.x,0)/nearby.length;point.y=nearby.reduce((sum,p)=>sum+p.y,0)/nearby.length}
    }
    clearCollisions(positions,anchored,gap,options.positiveOnly===true)
  }
  positions.sort((a,b)=>String(a.id).localeCompare(String(b.id)))
  const byId=new Map(positions.map(point=>[point.id,point]))
  const labels=new Map([...(analysis.communities||[]),...(options.communities||[])].map(group=>[group.id,group.label]))
  const communities=blocks.map(group=>{
    const x=group.members.reduce((sum,id)=>sum+byId.get(id).x,0)/group.members.length,y=group.members.reduce((sum,id)=>sum+byId.get(id).y,0)/group.members.length
    return {id:group.id,members:group.members,label:labels.get(group.id)||String(group.id),x,y,radius:group.radius}
  })
  return {...analysis,membership,communities,positions:positions.map(({id,x,y})=>({id,x,y})),
    width:Math.max(width,...positions.map(p=>p.x+50)),height:Math.max(height,...positions.map(p=>p.y+50))}
}

// Legacy callers receive the same Map interface, now in natural world units.
export function spatialLayout(nodes, edges, width, height) {
  return new Map(computeGraphLayout(nodes, edges, { width, height }).positions.map(p => [p.id, [p.x, p.y]]))
}

// This projection is display geometry only. Aggregate links may exert springs,
// but their temporary partition is never returned as semantic graph metadata.
export function computeDisplayLayout(nodes, edges, options = {}) {
  const displayEdges = edges.filter(edge=>!edge.synthetic||edge.aggregationOnly).map(edge => ({ from:edge.from, to:edge.to, label:edge.label,
    weight:edge.aggregationOnly ? Math.min(3, Math.log2(1 + (edge.count || 1))) : edge.weight }))
  const { positions } = computeGraphLayout(nodes, displayEdges, { ...options, nodeSpacing:82, positiveOnly:true })
  const viewportWidth = Math.max(1, Number(options.width) || 1000), viewportHeight = Math.max(1, Number(options.height) || 700)
  if (!positions.length) return {positions,width:viewportWidth,height:viewportHeight}
  const previous = previousPositions(options.previous)
  if (!positions.some(point => previous.has(point.id))) {
    const minX = Math.min(...positions.map(p=>p.x)), minY = Math.min(...positions.map(p=>p.y))
    const extentX = Math.max(...positions.map(p=>p.x)) - minX, extentY = Math.max(...positions.map(p=>p.y)) - minY
    const dx = Math.max(50, (viewportWidth - extentX) / 2) - minX
    const dy = Math.max(50, (viewportHeight - extentY) / 2) - minY
    for (const point of positions) { point.x += dx; point.y += dy }
  }
  return { positions, width:Math.max(viewportWidth,...positions.map(p=>p.x+50)),height:Math.max(viewportHeight,...positions.map(p=>p.y+50)) }
}
