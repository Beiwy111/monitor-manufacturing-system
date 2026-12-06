import { forceSimulation, forceManyBody, forceLink, forceCollide, forceX, forceY, forceZ } from 'd3-force-3d'
import { detectCommunities, edgeWeight, isProvenanceEdge } from './graphCommunities.js'

const axes = ['x', 'y', 'z']
const baseRadius = { document:30, entity:26, concept:24, relation:23, chunk:19, vector:19, tag:20, community:44 }
const compareId = (a,b) => String(a).localeCompare(String(b))
const finitePoint = point => point && axes.every(axis => Number.isFinite(point[axis]))

function priorPositions(previous) {
  const entries = previous instanceof Map ? [...previous].map(([id,p]) => Array.isArray(p) ? {id,x:p[0],y:p[1],z:p[2]} : {...p,id}) :
    Array.isArray(previous) ? previous : previous?.positions || []
  return new Map(entries.filter(finitePoint).map(({id,x,y,z}) => [id,{id,x,y,z}]))
}

// Low-discrepancy spherical seeds fill a volume before all three coordinates
// evolve under real 3D forces. No 2D projection or random Z offset is involved.
function volumePoint(index, scale) {
  const vertical = 2 * (((index + 0.5) * 0.7548776662466927) % 1) - 1
  const azimuth = 2 * Math.PI * (((index + 0.5) * 0.5698402909980532) % 1)
  const radius = scale * Math.cbrt(index + 1), ring = Math.sqrt(1 - vertical * vertical)
  return { x:radius * ring * Math.cos(azimuth), y:radius * ring * Math.sin(azimuth), z:radius * vertical }
}

function boundsOf(points) {
  if (!points.length) return {min:[0,0,0],max:[0,0,0]}
  const min = [Infinity,Infinity,Infinity], max = [-Infinity,-Infinity,-Infinity]
  for (const point of points) for (let i=0;i<3;i++) {
    const padding = (point.radius || 0) + 12
    min[i] = Math.min(min[i], point[axes[i]] - padding)
    max[i] = Math.max(max[i], point[axes[i]] + padding)
  }
  return {min,max}
}

// D3's octree collision force is soft. This spatial hash enforces final sphere
// clearance after convergence, moving only new nodes when prior anchors exist.
function separate(points, anchored) {
  const cellSize = 2 * Math.max(1,...points.map(p=>p.radius)) + 8
  const buckets = new Map(), key = (x,y,z) => `${x},${y},${z}`
  function available(point) {
    const [x,y,z] = axes.map(axis=>Math.floor(point[axis]/cellSize))
    for (let dx=-1;dx<=1;dx++) for (let dy=-1;dy<=1;dy++) for (let dz=-1;dz<=1;dz++) {
      for (const other of buckets.get(key(x+dx,y+dy,z+dz)) || []) {
        if (Math.hypot(point.x-other.x,point.y-other.y,point.z-other.z) < point.radius+other.radius+8) return false
      }
    }
    return true
  }
  const ordered = [...points].sort((a,b)=>Number(anchored.has(b.id))-Number(anchored.has(a.id)) || compareId(a.id,b.id))
  for (const point of ordered) {
    // Stable valid anchors stay exact; only a conflicting legacy anchor may
    // move, so enlarged glyphs or merged components cannot keep an overlap.
    if (!anchored.has(point.id) || !available(point)) {
      const original = {x:point.x,y:point.y,z:point.z}
      for (let attempt=0;!available(point);attempt++) {
        const offset = volumePoint(attempt, cellSize * 0.55)
        for (const axis of axes) point[axis] = original[axis] + offset[axis]
      }
    }
    const bucket = key(...axes.map(axis=>Math.floor(point[axis]/cellSize)))
    if (!buckets.has(bucket)) buckets.set(bucket,[])
    buckets.get(bucket).push(point)
  }
}

function simulate(ids, links, byId, adjacency, membership, previous) {
  const groupMembers = new Map()
  for (const id of ids) {
    const group = membership.get(id) || '__component'
    if (!groupMembers.has(group)) groupMembers.set(group,[])
    groupMembers.get(group).push(id)
  }
  const groups = [...groupMembers.keys()].sort(compareId), centers = new Map(), indexInGroup = new Map()
  const anchors = ids.filter(id=>previous.has(id)).map(id=>previous.get(id))
  const base = Object.fromEntries(axes.map(axis=>[axis,anchors.length ? anchors.reduce((sum,p)=>sum+p[axis],0)/anchors.length : 0]))
  groups.forEach((group,index)=>{
    const saved = groupMembers.get(group).filter(id=>previous.has(id)).map(id=>previous.get(id))
    const offset = groups.length===1 ? {x:0,y:0,z:0} : volumePoint(index, Math.cbrt(ids.length/groups.length) * 100)
    centers.set(group,Object.fromEntries(axes.map(axis=>[axis,saved.length ? saved.reduce((sum,p)=>sum+p[axis],0)/saved.length : base[axis]+offset[axis]])))
    groupMembers.get(group).forEach((id,i)=>indexInGroup.set(id,i))
  })
  // Settle the community envelopes in three dimensions before settling their
  // members. Source components never become rows/layers of boxed mini-graphs.
  const envelopes=groups.map(id=>({id,...centers.get(id),radius:Math.cbrt(groupMembers.get(id).length)*72}))
  const communityLinks=new Map()
  for(const edge of links){
    const from=membership.get(edge.from)||'__component',to=membership.get(edge.to)||'__component'
    if(from===to)continue
    const pair=[from,to].sort(compareId),key=JSON.stringify(pair)
    if(!communityLinks.has(key))communityLinks.set(key,{source:pair[0],target:pair[1],weight:0})
    communityLinks.get(key).weight+=edge.layoutWeight
  }
  if(envelopes.length>1 && !anchors.length){
    forceSimulation(envelopes,3).stop().force('charge',forceManyBody().strength(point=>-point.radius*12))
      .force('links',forceLink([...communityLinks.values()]).id(point=>point.id).distance(edge=>edge.source.radius+edge.target.radius+50).strength(edge=>Math.min(0.15,Math.log1p(edge.weight)*0.035)))
      .force('collision',forceCollide(point=>point.radius+16).iterations(3))
      .force('x',forceX(0).strength(0.025)).force('y',forceY(0).strength(0.035)).force('z',forceZ(0).strength(0.03))
      .alphaDecay(0.04).velocityDecay(0.5).tick(150)
    separate(envelopes,new Set())
    for(const point of envelopes)centers.set(point.id,{x:point.x,y:point.y,z:point.z})
  }
  const points = ids.map(id=>{
    const center = centers.get(membership.get(id) || '__component'), offset = volumePoint(indexInGroup.get(id),64)
    const point = {id,radius:Number(byId.get(id).radius)>0?Number(byId.get(id).radius):(baseRadius[byId.get(id).type] || 24)+Math.min(6,Math.sqrt(adjacency.get(id).size)*1.1),center,
      x:center.x+offset.x,y:center.y+offset.y,z:center.z+offset.z}
    if (previous.has(id)) {
      Object.assign(point,previous.get(id))
      point.fx=point.x;point.fy=point.y;point.fz=point.z
    }
    return point
  })
  if (points.length>1 && anchors.length!==points.length) {
    const springs = links.map(edge=>({source:edge.from,target:edge.to,weight:edge.layoutWeight,evidence:isProvenanceEdge(edge),aggregate:edge.aggregationOnly===true,cross:membership.get(edge.from)!==membership.get(edge.to)}))
    const batches=points.length>500 && groups.length>1 ? groups.map(group=>points.filter(point=>(membership.get(point.id)||'__component')===group)) : [points]
    for(const batch of batches) {
    const batchIds=new Set(batch.map(point=>point.id))
    const batchSprings=springs.filter(edge=>batchIds.has(edge.source)&&batchIds.has(edge.target)).map(edge=>({...edge}))
    const simulation = forceSimulation(batch,3).stop()
      .force('charge',forceManyBody().strength(point=>-220*(1+Math.min(1,Math.sqrt(adjacency.get(point.id).size)*0.1))).theta(0.95).distanceMin(20))
      .force('links',forceLink(batchSprings).id(point=>point.id).distance(edge=>edge.cross?Math.hypot(...axes.map(axis=>edge.source.center[axis]-edge.target.center[axis])):edge.aggregate?132:edge.evidence?112:94)
        .strength(edge=>(edge.cross?0.025:Math.min(0.5,edge.weight*0.13))/Math.sqrt(Math.max(1,Math.max(adjacency.get(edge.source.id).size,adjacency.get(edge.target.id).size)/10))))
      .force('collision',forceCollide(point=>point.radius+4).iterations(points.length>500?1:2))
      .force('community-x',forceX(point=>point.center.x).strength(groups.length>1?0.045:0.014))
      .force('community-y',forceY(point=>point.center.y).strength(groups.length>1?0.045:0.014))
      .force('community-z',forceZ(point=>point.center.z).strength(groups.length>1?0.045:0.014))
      .velocityDecay(0.44).alphaDecay(0.045).alphaMin(0.001)
    const maximum = points.length>500?50:170
    for (let ticks=0;ticks<maximum;ticks+=10) {
      simulation.tick(10)
      if (ticks>=70 && simulation.alpha()<0.025 && batch.every(p=>Math.hypot(p.vx,p.vy,p.vz)<0.045)) break
    }
  }
  }
  const anchored = new Set(anchors.map(p=>p.id))
  separate(points,anchored)
  return {points,anchored:anchors.length>0,bounds:boundsOf(points)}
}

/** Pure, serializable native 3D geometry. Run in graphLayout3D.worker.js.
 * `aggregationOnly` explicitly authorizes a display spring; no generated edge,
 * partition or inferred business relationship is returned or written anywhere.
 */
export function computeGraphLayout3D(nodes, edges, options = {}) {
  if (!Array.isArray(nodes) || !Array.isArray(edges)) throw new TypeError('3D layout requires node and edge arrays')
  const ordered = [...new Map(nodes.map(node=>[node.id,node])).values()].sort((a,b)=>compareId(a.id,b.id))
  if (!ordered.length) return {positions:[],bounds:{min:[0,0,0],max:[0,0,0]}}
  const byId = new Map(ordered.map(node=>[node.id,node])), adjacency = new Map(ordered.map(node=>[node.id,new Set()]))
  const links = edges.filter(edge=>edge.from!==edge.to && byId.has(edge.from) && byId.has(edge.to) && (!edge.synthetic || edge.aggregationOnly===true))
    .map(edge=>({...edge,layoutWeight:edge.aggregationOnly ? Math.min(4,Math.log2(1+Math.max(1,Number(edge.count)||1))) : edgeWeight(edge)}))
    .sort((a,b)=>compareId(a.from,b.from)||compareId(a.to,b.to)||compareId(a.label||'',b.label||'')||a.layoutWeight-b.layoutWeight)
  for (const edge of links) {adjacency.get(edge.from).add(edge.to);adjacency.get(edge.to).add(edge.from)}
  const membership = new Map(Object.entries(options.membership || detectCommunities(ordered,links).membership))
  for (const group of options.communities || []) for (const id of group.members || []) membership.set(id,group.id)
  for (const node of ordered) {
    const group = node.communityId || options.membership?.[node.id]
    if (group !== undefined && group !== null) membership.set(node.id,group)
  }
  const previous = priorPositions(options.previous), anchored = new Set(ordered.filter(node=>previous.has(node.id)).map(node=>node.id))
  const points = simulate(ordered.map(node=>node.id),links,byId,adjacency,membership,previous).points
  separate(points,anchored)
  if (!anchored.size) {
    const bounds = boundsOf(points), center = bounds.min.map((n,i)=>(n+bounds.max[i])/2)
    for (const point of points) for (let i=0;i<3;i++) point[axes[i]]-=center[i]
  }
  if (points.some(point=>!finitePoint(point))) throw new Error('3D layout could not produce finite coordinates')
  return {positions:points.sort((a,b)=>compareId(a.id,b.id)).map(({id,x,y,z})=>({id,x,y,z})),bounds:boundsOf(points)}
}
