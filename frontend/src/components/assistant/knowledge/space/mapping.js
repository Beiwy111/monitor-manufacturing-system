// Every coordinate originates in a force layout or the backend's real embedding projection.
export const finitePoint = point => Array.isArray(point) && point.length === 3 && point.every(Number.isFinite)
export function forcePositions(graph, network) {
  const allowed=new Set(graph.nodes.map(node=>node.id)), positions=new Map()
  const rows=Array.isArray(network?.positions3d)?network.positions3d:network?.positions3d?.positions||[]
  for(const row of rows)if(allowed.has(row.id)&&finitePoint([row.x,row.y,row.z]))positions.set(row.id,[row.x,row.y,row.z])
  // Aggregated communities use the centroid of actual member coordinates, never an invented depth.
  for(const node of graph.nodes)if(node.type==='community'&&!positions.has(node.id)) {
    const members=(node.memberIds||node.members||[]).map(id=>rows.find(row=>row.id===id)).filter(row=>row&&finitePoint([row.x,row.y,row.z]))
    if(members.length)positions.set(node.id,['x','y','z'].map(axis=>members.reduce((sum,row)=>sum+row[axis],0)/members.length))
  }
  return positions
}
export function projectionFrame(space) {
  const points=(space?.points||[]).filter(point=>finitePoint(point.position))
  if(!points.length)return null
  const min=finitePoint(space.sourceBounds?.min)?[...space.sourceBounds.min]:[0,1,2].map(axis=>Math.min(...points.map(point=>point.position[axis])))
  const max=finitePoint(space.sourceBounds?.max)?[...space.sourceBounds.max]:[0,1,2].map(axis=>Math.max(...points.map(point=>point.position[axis])))
  const bounds=space.landscape?.bounds
  if(Array.isArray(bounds)&&bounds.length===4&&bounds.every(Number.isFinite)) {
    min[0]=Math.min(min[0],bounds[0]);max[0]=Math.max(max[0],bounds[1]);min[1]=Math.min(min[1],bounds[2]);max[1]=Math.max(max[1],bounds[3])
  }
  const center=min.map((value,axis)=>(value+max[axis])/2),scale=720/Math.max(...max.map((value,axis)=>value-min[axis]),.000001)
  return {center,scale}
}
export function terrainGrid(space) {
  const terrain=space?.landscape, size=terrain?.size
  const width=Array.isArray(size)?size[0]:size,height=Array.isArray(size)?size[1]:size
  if(!Number.isInteger(width)||!Number.isInteger(height)||width<2||height<2||width>256||height>256||
    !Array.isArray(terrain.bounds)||terrain.bounds.length!==4||!terrain.bounds.every(Number.isFinite))return null
  const heights=Array.isArray(terrain.heights?.[0])?terrain.heights.flat():terrain.heights
  if(!Array.isArray(heights)||heights.length!==width*height||!heights.every(value=>Number.isFinite(value)&&value>=0)||
    terrain.bounds[1]<=terrain.bounds[0]||terrain.bounds[3]<=terrain.bounds[2])return null
  return {...terrain,width,height,heights,max:Math.max(...heights,.000001)}
}
export function densityHeight(grid,x,y) {
  if(!grid)return 0
  const [xmin,xmax,ymin,ymax]=grid.bounds
  const gx=Math.max(0,Math.min(grid.width-1,(x-xmin)/(xmax-xmin)*(grid.width-1)))
  const gy=Math.max(0,Math.min(grid.height-1,(y-ymin)/(ymax-ymin)*(grid.height-1)))
  const x0=Math.floor(gx),y0=Math.floor(gy),x1=Math.min(x0+1,grid.width-1),y1=Math.min(y0+1,grid.height-1)
  const value=(x,y)=>grid.heights[y*grid.width+x],tx=gx-x0,ty=gy-y0
  return ((1-tx)*value(x0,y0)+tx*value(x1,y0))*(1-ty)+((1-tx)*value(x0,y1)+tx*value(x1,y1))*ty
}
const densityCache=new WeakMap()
export function filteredSemanticSpace(space) {
  if(space&&densityCache.has(space))return densityCache.get(space)
  const points=(space?.points||[]).filter(point=>finitePoint(point.position))
  const sourceCount=space?.sourcePointCount??(space?.clusters||[]).reduce((count,cluster)=>count+(Number(cluster.count)||0),0)
  const grid=terrainGrid(space)
  if(!grid||sourceCount<=points.length)return space
  // Rebuild visible density from the same PCA samples; hidden documents cannot leave mountain peaks.
  const size=Math.min(64,grid.width,grid.height),bounds=grid.bounds,[xmin,xmax,ymin,ymax]=bounds
  const span=Math.max(xmax-xmin,ymax-ymin),fallback=Math.max(span/42,span*.16*Math.pow(Math.max(1,points.length),-1/6))
  const suppliedBandwidth=Array.isArray(grid.bandwidth)&&grid.bandwidth.length===2&&grid.bandwidth.every(value=>Number.isFinite(value)&&value>0)
  const bandwidth=suppliedBandwidth?grid.bandwidth:[fallback,fallback]
  const heights=[],clusterIds=[]
  for(let row=0;row<size;row++)for(let col=0;col<size;col++) {
    const x=xmin+(xmax-xmin)*col/(size-1),y=ymin+(ymax-ymin)*row/(size-1),weights=new Map();let density=0
    for(const point of points){const distance=((x-point.position[0])/bandwidth[0])**2+((y-point.position[1])/bandwidth[1])**2
      // Older cached payloads have no bandwidth receipt; preserve their existing
      // three-sigma fallback. Current payloads use the exact full backend kernel.
      if(!suppliedBandwidth&&distance>9)continue
      const weight=Math.exp(-distance/2);density+=weight
      if(point.clusterId!=null){const key=String(point.clusterId);weights.set(key,(weights.get(key)||0)+weight)}
    }
    heights.push(density);clusterIds.push([...weights].sort((a,b)=>b[1]-a[1])[0]?.[0]??null)
  }
  const maximum=Math.max(...heights,1e-300)
  const filtered={...space,landscape:{...space.landscape,size,bounds,heights:heights.map(value=>value/maximum),clusterIds,bandwidth,sampleCount:points.length,peakCount:undefined},densityScope:'VISIBLE_PROJECTED_CHUNKS'}
  densityCache.set(space,filtered);return filtered
}
export function semanticPositions(graph,space,mode) {
  const allowed=new Set(graph.nodes.filter(node=>node.type==='chunk'||node.type==='vector').map(node=>node.id))
  const frame=projectionFrame(space),grid=terrainGrid(space),positions=new Map(),clusters=new Map()
  if(!frame||(mode==='landscape'&&!grid))return {positions,clusters,frame,grid}
  for(const point of space.points||[]) {
    if(!allowed.has(point.id)||!finitePoint(point.position))continue
    const [x,y,z]=point.position
    positions.set(point.id,[(x-frame.center[0])*frame.scale,
      // Lift the marker off the opaque mesh for depth visibility; the density
      // surface itself and the stored embedding coordinates remain unchanged.
      mode==='landscape'?densityHeight(grid,x,y)/grid.max*160-70+2.5:(z-frame.center[2])*frame.scale,
      -(y-frame.center[1])*frame.scale])
    if(point.clusterId!=null)clusters.set(point.id,String(point.clusterId))
  }
  return {positions,clusters,frame,grid}
}
export function modeTargets(graph,network,space,mode) {
  return ['galaxy','landscape'].includes(mode)?semanticPositions(graph,space,mode).positions:forcePositions(graph,network)
}
export function viewExtentPoints(targets,space,mode) {
  if(!['galaxy','landscape'].includes(mode))return [...targets.values()]
  const semantic=semanticPositions({nodes:(space?.points||[]).map(point=>({id:point.id,type:'chunk'}))},space,mode),points=[...semantic.positions.values()]
  if(mode==='landscape'&&semantic.grid&&semantic.frame){
    const {grid,frame}=semantic,[xmin,xmax,ymin,ymax]=grid.bounds
    for(const x of [xmin,xmax])for(const y of [ymin,ymax])for(const height of [-70,90])
      points.push([(x-frame.center[0])*frame.scale,height,-(y-frame.center[1])*frame.scale])
  }
  return points.length?points:[...targets.values()]
}
export function boundsOf(positions) {
  const points=[...positions.values()]
  if(!points.length)return {center:[0,0,0],radius:240}
  const min=[0,1,2].map(axis=>Math.min(...points.map(p=>p[axis]))),max=[0,1,2].map(axis=>Math.max(...points.map(p=>p[axis])))
  const center=min.map((value,axis)=>(value+max[axis])/2)
  return {center,radius:Math.max(65,...points.map(p=>Math.hypot(...p.map((v,axis)=>v-center[axis]))))}
}
// Animation origins are actual community/component centroids. These never replace stored coordinates.
export function entrancePositions(graph,targets,membership={}) {
  const parent=new Map([...targets.keys()].map(id=>[id,id]))
  const root=id=>{let value=id;while(parent.get(value)!==value)value=parent.get(value);while(id!==value){const next=parent.get(id);parent.set(id,value);id=next}return value}
  for(const edge of graph.edges)if(parent.has(edge.from)&&parent.has(edge.to)){const a=root(edge.from),b=root(edge.to);if(a!==b)parent.set(b,a)}
  const groups=new Map()
  for(const [id,point]of targets){const group=membership instanceof Map?membership.get(id):membership[id],key=group!=null?'community:'+group:'component:'+root(id)
    if(!groups.has(key))groups.set(key,{sum:[0,0,0],ids:[]});const entry=groups.get(key);point.forEach((value,axis)=>{entry.sum[axis]+=value});entry.ids.push(id)
  }
  const origins=new Map()
  for(const group of groups.values()){const center=group.sum.map(value=>value/group.ids.length);group.ids.sort().forEach((id,index)=>origins.set(id,{position:center,delay:(index%7)*32}))}
  return origins
}
export function curvePoint(from,to,t,bend=.11) {
  const dx=to[0]-from[0],dy=to[1]-from[1],dz=to[2]-from[2],length=Math.hypot(dx,dy,dz)
  // A geometry-derived perpendicular gives both directions the same physical curve.
  const axis=Math.abs(dy)<length*.85?[0,1,0]:[1,0,0]
  let nx=dy*axis[2]-dz*axis[1],ny=dz*axis[0]-dx*axis[2],nz=dx*axis[1]-dy*axis[0]
  const norm=Math.hypot(nx,ny,nz)||1;nx/=norm;ny/=norm;nz/=norm
  const arc=4*t*(1-t)*Math.min(45,length*bend)
  return [from[0]+dx*t+nx*arc,from[1]+dy*t+ny*arc,from[2]+dz*t+nz*arc]
}
