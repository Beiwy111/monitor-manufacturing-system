import { forceSimulation, forceManyBody, forceLink, forceCollide, forceX, forceY } from 'd3-force'

function components(graph){
  const parent=new Map(graph.nodes.map(n=>[n.id,n.id]))
  const root=id=>{let p=id;while(parent.get(p)!==p)p=parent.get(p);while(id!==p){const next=parent.get(id);parent.set(id,p);id=next}return p}
  const join=(a,b)=>{if(!parent.has(a)||!parent.has(b))return false;const x=root(a),y=root(b);if(x===y)return false;parent.set(y,x);return true}
  return {root,join}
}

// A view-only spanning forest. Never creates a semantic edge or alters the stored graph.
export function visibleRelations(graph,mode='overview',selection){
  if(mode==='all')return graph.edges
  const forest=components(graph),keep=new Set()
  const rank=e=>['HAS_CHUNK','PART_OF'].includes(e.type)?0:['SUBJECT_OF','OBJECT','SUPPORTED_BY'].includes(e.type)?1:e.type==='MENTIONED_IN'?2:3
  for(const edge of [...graph.edges].sort((a,b)=>rank(a)-rank(b)||a.id.localeCompare(b.id))){
    if(forest.join(edge.source,edge.target)||rank(edge)===1)keep.add(edge.id)
  }
  for(const edge of graph.edges){
    if(selection?.kind==='node'&&(edge.source===selection.id||edge.target===selection.id)||selection?.kind==='edge'&&edge.id===selection.id)keep.add(edge.id)
  }
  return graph.edges.filter(e=>keep.has(e.id))
}

export function edgeCurves(edges){
  const pairs=new Map(),result=new Map()
  for(const edge of edges){const key=JSON.stringify([edge.source,edge.target].sort());if(!pairs.has(key))pairs.set(key,[]);pairs.get(key).push(edge)}
  for(const group of pairs.values())group.forEach((edge,i)=>{
    result.set(edge.id,edge.source===edge.target ? .18 : (edge.source>edge.target?-1:1)*(group.length===1?0:(i/(group.length-1)-.5)*.36))
  })
  return result
}

export function layoutNeo4j(graph,aspect=1.6){
  if(!graph.nodes.length)return {nodes:[],groups:[]}
  const forest=components(graph)
  for(const e of graph.edges)forest.join(e.source,e.target)
  const groups=new Map()
  for(const n of [...graph.nodes].sort((a,b)=>a.id.localeCompare(b.id))){const key=forest.root(n.id);if(!groups.has(key))groups.set(key,[]);groups.get(key).push(n)}
  const boxes=[]
  for(const members of groups.values()){
    const ids=new Set(members.map(n=>n.id)),seen=new Set()
    const links=graph.edges.filter(e=>ids.has(e.source)&&ids.has(e.target)&&e.source!==e.target).filter(e=>{
      const key=JSON.stringify([e.source,e.target].sort());if(seen.has(key))return false;seen.add(key);return true
    }).map(e=>({source:e.source,target:e.target,type:e.type}))
    const points=members.map(n=>({id:n.id,r:n.labels.some(l=>l.endsWith('Document'))?24:15}))
    const simulation=forceSimulation(points).stop().force('charge',forceManyBody().strength(-95))
      .force('link',forceLink(links).id(n=>n.id).distance(e=>e.type==='EVIDENCED_RELATION'?62:46).strength(.15))
      .force('collision',forceCollide(n=>n.r+5).strength(1).iterations(4))
      .force('x',forceX(0).strength(.018)).force('y',forceY(0).strength(.018))
    simulation.tick(280);simulation.stop()
    // Resolve final numerical overlaps without running an endless live simulation.
    for(let pass=0;pass<18;pass++)for(let i=0;i<points.length;i++)for(let j=i+1;j<points.length;j++){
      const a=points[i],b=points[j],dx=b.x-a.x,dy=b.y-a.y,d=Math.hypot(dx,dy),minimum=a.r+b.r+4
      if(d<minimum){const ux=d>1e-6?dx/d:1,uy=d>1e-6?dy/d:0,move=(minimum-d)/2;a.x-=ux*move;a.y-=uy*move;b.x+=ux*move;b.y+=uy*move}
    }
    const minX=Math.min(...points.map(n=>n.x)),minY=Math.min(...points.map(n=>n.y))
    const width=Math.max(90,Math.max(...points.map(n=>n.x))-minX+88),height=Math.max(90,Math.max(...points.map(n=>n.y))-minY+88)
    boxes.push({id:members[0].id,points:points.map(n=>({id:n.id,x:n.x-minX+44,y:n.y-minY+44})),width,height})
  }
  boxes.sort((a,b)=>b.height-a.height||a.id.localeCompare(b.id))
  const area=boxes.reduce((s,b)=>s+b.width*b.height,0),widest=Math.max(...boxes.map(b=>b.width))
  let best
  for(const scale of [.75,.9,1,1.15,1.35,1.6,1.9]){
    const target=Math.max(widest,Math.sqrt(area*Math.max(.5,Math.min(3,aspect)))*scale)
    let x=0,y=0,row=0,width=0;const placed=[]
    for(const box of boxes){if(x&&x+box.width>target){x=0;y+=row+28;row=0}placed.push({...box,x,y});width=Math.max(width,x+box.width);x+=box.width+28;row=Math.max(row,box.height)}
    const height=y+row,score=Math.abs(Math.log(width/height/aspect))+(width*height/area-1)*.28
    if(!best||score<best.score)best={score,placed}
  }
  const rows=new Map(),width=Math.max(...best.placed.map(b=>b.x+b.width))
  for(const box of best.placed)rows.set(box.y,Math.max(rows.get(box.y)||0,box.x+box.width))
  for(const box of best.placed)box.x+=(width-rows.get(box.y))/2
  return {nodes:best.placed.flatMap(b=>b.points.map(n=>({id:n.id,x:n.x+b.x,y:n.y+b.y}))),groups:best.placed.map(({id,x,y,width,height})=>({id,x,y,width,height}))}
}
