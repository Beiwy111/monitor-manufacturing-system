import { neo4jNodeAppearance, neo4jNodeName } from './neo4jGraph.js'

const kind=(node,name)=>node.labels.some(label=>label===name||label==='Upload'+name)

// Rank presentation relevance, never rewrite the stored records or infer new edges.
const domain=/缺陷|质检|检测|漏光|亮点|暗点|划伤|串扰|偏光|液晶|亮度|抽检|不良率|defect|mura|crosstalk|yolo|lcd|display|inspection|luminance|brightness/i
const noise=/^(?:P\d+|ARTICLE|KEYWORDS|REFERENCES|IEEE|Sensors|filter|实际|进行|相关|方法|结果|论文|页面|内容)$/i
function relevance(node){
  if(!kind(node,'Entity')||noise.test(neo4jNodeName(node)))return 0
  const type=node.properties.entityKind||node.properties.kind
  if(type==='Mention')return /^LCD$/i.test(neo4jNodeName(node))?12:0
  if(!type)return 0
  return (domain.test(neo4jNodeName(node))?30:0)+({DefectConcept:24,Method:18,Concept:8}[type]||0)
}
function coreIds(graph,limit,adjacent){
  const candidates=graph.nodes.filter(n=>relevance(n)>0)
  if(!candidates.length)return null
  const score=n=>relevance(n)+Math.log2(1+(adjacent.get(n.id)?.length||0))*2
  candidates.sort((a,b)=>score(b)-score(a)||a.id.localeCompare(b.id))
  const ids=new Set(),names=new Set()
  for(const node of candidates){
    const name=neo4jNodeName(node).toLocaleLowerCase()
    if(ids.size>=limit)break
    if(names.has(name))continue
    names.add(name);ids.add(node.id)
  }
  // Public knowledge uses real Claim nodes between entities; retain those bridges.
  for(const node of graph.nodes)if(kind(node,'Claim')&&ids.size<limit+12){
    const neighbors=new Set((adjacent.get(node.id)||[]).filter(id=>ids.has(id)))
    if(neighbors.size>=2)ids.add(node.id)
  }
  // A small number of actual evidence chunks connect otherwise isolated entities.
  // This preserves MENTIONED_IN, rather than inventing direct semantic relationships.
  const parents=new Map([...ids].map(id=>[id,id]))
  const root=id=>{while(parents.get(id)!==id)id=parents.get(id);return id}
  const join=(a,b)=>parents.set(root(a),root(b))
  for(const edge of graph.edges)if(ids.has(edge.source)&&ids.has(edge.target))join(edge.source,edge.target)
  const bridges=graph.nodes.filter(n=>kind(n,'Chunk')).map(node=>({node,neighbors:(adjacent.get(node.id)||[]).filter(id=>ids.has(id))}))
    .filter(row=>row.neighbors.length>=2).sort((a,b)=>b.neighbors.length-a.neighbors.length||a.node.id.localeCompare(b.node.id))
  for(const {node,neighbors} of bridges){
    if(ids.size>=limit+6)break
    if(new Set(neighbors.map(root)).size<2)continue
    ids.add(node.id);parents.set(node.id,node.id)
    for(const id of neighbors)join(node.id,id)
  }
  return ids
}
function coreEdges(edges,expanded,focus){
  const roots=new Set(expanded),kept=new Map(),extras=[]
  const score=e=>(e.properties.kind==='CO_OCCURS'?0:4)+(e.properties.quote?2:0)+(/VERIFIED/.test(e.properties.reviewStatus||e.properties.review_status||'')?3:0)
  for(const edge of edges){
    if(roots.has(edge.source)||roots.has(edge.target)||focus?.kind==='edge'&&focus.id===edge.id){extras.push(edge);continue}
    if(edge.source===edge.target)continue
    const key=JSON.stringify([edge.source,edge.target,edge.type,edge.properties.kind||''])
    if(!kept.has(key)||score(edge)>score(kept.get(key)))kept.set(key,edge)
  }
  return [...kept.values(),...extras]
}

export function includeNeo4jNeighbors(graph,subset,expanded=[]) {
  if(!graph||!expanded.length)return subset
  const ids=new Set(subset.nodes.map(n=>n.id)),roots=new Set(expanded)
  for(const edge of graph.edges)if(roots.has(edge.source)||roots.has(edge.target)){ids.add(edge.source);ids.add(edge.target)}
  return {...subset,nodes:graph.nodes.filter(n=>ids.has(n.id)),edges:graph.edges.filter(e=>ids.has(e.source)&&ids.has(e.target))}
}

// Presentation subset only: no positions, synthetic relationships or database mutations.
export function projectNeo4j(graph,{all=false,limit=28,expanded=[],added=[],focus=null}={}) {
  if(!graph)return {nodes:[],edges:[]}
  if(all)return graph
  const degree=new Map(),adjacent=new Map()
  for(const edge of graph.edges){
    for(const [a,b] of [[edge.source,edge.target],[edge.target,edge.source]]){
      degree.set(a,(degree.get(a)||0)+1)
      if(!adjacent.has(a))adjacent.set(a,[])
      if(!adjacent.get(a).includes(b))adjacent.get(a).push(b)
    }
  }
  const byId=new Map(graph.nodes.map(n=>[n.id,n]))
  const rank=node=>(kind(node,'Document')?1000:kind(node,'Entity')?100:0)+Math.log2(1+(degree.get(node.id)||0))
  const ranked=[...graph.nodes].sort((a,b)=>rank(b)-rank(a)||a.id.localeCompare(b.id))
  const core=coreIds(graph,limit,adjacent),ids=core||new Set()
  if(!core){
  // Sample across documents and their real paths instead of every spoke of one hub.
  const seeds=ranked.filter(n=>kind(n,'Document')).slice(0,Math.min(12,limit))
  for(const seed of seeds)ids.add(seed.id)
  const walks=seeds.map(seed=>{
    const visited=new Set([seed.id]),order=[]
    function walk(id,depth){
      if(depth===0||order.length>=limit)return
      const neighbors=[...new Set(adjacent.get(id)||[])].filter(id=>byId.has(id)&&!visited.has(id))
        .sort((a,b)=>rank(byId.get(b))-rank(byId.get(a))||a.localeCompare(b)).slice(0,2)
      for(const next of neighbors){visited.add(next);order.push(next);walk(next,depth-1)}
    }
    walk(seed.id,3)
    return order.slice(0,limit)
  })
  for(let round=0;round<limit&&ids.size<limit;round++)for(const walk of walks){
    if(ids.size>=limit)break
    if(walk[round])ids.add(walk[round])
  }
  for(const node of ranked){if(ids.size>=limit)break;ids.add(node.id)}
  }
  for(const id of added)if(byId.has(id))ids.add(id)
  for(const id of expanded){if(!byId.has(id))continue;ids.add(id);for(const neighbor of adjacent.get(id)||[])ids.add(neighbor)}
  if(focus?.kind==='node'&&byId.has(focus.id))ids.add(focus.id)
  if(focus?.kind==='edge'){
    const edge=graph.edges.find(e=>e.id===focus.id)
    if(edge){ids.add(edge.source);ids.add(edge.target)}
  }
  const edges=graph.edges.filter(e=>ids.has(e.source)&&ids.has(e.target))
  return {...graph,nodes:graph.nodes.filter(n=>ids.has(n.id)),edges:core?coreEdges(edges,expanded,focus):edges}
}

export function toNvl(graph) {
  const degree=new Map()
  for(const e of graph.edges)for(const id of [e.source,e.target])degree.set(id,(degree.get(id)||0)+1)
  return {
    nodes:graph.nodes.map(node=>({id:node.id,...neo4jNodeAppearance(node,degree.get(node.id)||0),
      size:neo4jNodeAppearance(node,degree.get(node.id)||0).size*2,
      caption:neo4jNodeName(node),
      captionAlign:'bottom',captionSize:1.2,raw:node})),
    relationships:graph.edges.map(edge=>({id:edge.id,from:edge.source,to:edge.target,type:edge.type,
      caption:edge.type,captionSize:.8,color:'#536b87',width:2.3,raw:edge})),
  }
}

// Removals handle withdrawals and filtered views. Upserts retain camera and physics state.
export function syncNvl(nvl,previous,next) {
  const nodes=new Map(next.nodes.map(n=>[n.id,n])),relationships=new Map(next.relationships.map(e=>[e.id,e]))
  const removedNodes=[...(previous?.nodes.keys()||[])].filter(id=>!nodes.has(id))
  const removedEdges=[...(previous?.relationships.keys()||[])].filter(id=>!relationships.has(id))
  if(removedEdges.length)nvl.removeRelationshipsWithIds(removedEdges)
  if(removedNodes.length)nvl.removeNodesWithIds(removedNodes)
  const changed=(rows,before)=>rows.filter(row=>JSON.stringify(before?.get(row.id))!==JSON.stringify(row))
  const changedNodes=changed(next.nodes,previous?.nodes),changedEdges=changed(next.relationships,previous?.relationships)
  const stripRaw=({raw,...value})=>value
  if(changedNodes.length||changedEdges.length)nvl.addAndUpdateElementsInGraph(changedNodes.map(stripRaw),changedEdges.map(stripRaw))
  return {nodes,relationships,added:next.nodes.filter(n=>!previous?.nodes.has(n.id)).map(n=>n.id)}
}
