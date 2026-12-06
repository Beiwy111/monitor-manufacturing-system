import { notifySessionExpired } from '../../../utils/sessionExpiry.js'

export function normalizeNeo4jGraph(value) {
  const invalid=()=>{throw new Error('Neo4j 返回的图谱格式不完整，请刷新重试。')}
  if(value?.source!=='neo4j'||!['public','uploads'].includes(value.scope)||!Array.isArray(value.nodes)||!Array.isArray(value.edges)||!Array.isArray(value.documents)||value.nodes.length>2000||value.edges.length>5000) invalid()
  const ids=new Set(),edgeIds=new Set()
  for(const node of value.nodes){
    if(typeof node.id!=='string'||!node.id||ids.has(node.id)||!Array.isArray(node.labels)||!node.properties||typeof node.properties!=='object') invalid()
    ids.add(node.id)
  }
  for(const edge of value.edges){
    if(typeof edge.id!=='string'||!edge.id||edgeIds.has(edge.id)||!ids.has(edge.source)||!ids.has(edge.target)||typeof edge.type!=='string'||!edge.properties||typeof edge.properties!=='object') invalid()
    edgeIds.add(edge.id)
  }
  return value
}

export function neo4jNodeName(node) {
  const p=node.properties
  const kind=neo4jNodeKind(node),shortId=String(p.chunk_id||p.chunkId||p.id||node.id).slice(-12)
  let name
  if(kind==='chunk') name='证据 · '+(p.location?String(p.location).replace(/^page:(\d+)$/i,'第 $1 页'):(p.page!==undefined&&p.page!==null?'第 '+p.page+' 页':'原文片段'))
  else if(kind==='claim') name='关系 · '+(p.relation||p.kind||p.name||shortId)
  else if(kind==='document') {
    name=p.title||p.name||p.id||node.id
    if(!p.title||/\.(pdf|docx?|pptx?|xlsx?|txt|md|markdown|html?|csv)$/i.test(name)) name=String(name).replace(/\.(pdf|docx?|pptx?|xlsx?|txt|md|markdown|html?|csv)$/i,'')
      .replace(/^Engine[-_ ]Rebuild[-_ ]Verification[-_ ]/i,'').replace(/^(?:P\d+|\d{1,3}|admin[-_]\d+)[-_ ]+/i,'')
      .replace(/(?<=[a-z])-(?=[A-Z])/g,' ')
  }
  else name=p.name||p.title||p.id||node.id
  return String(name).replace(/\s+/g,' ').trim()
}

function neo4jNodeKind(node) {
  const labels=(node.labels||[]).map(label=>String(label).replace(/^Upload/,'').toLowerCase())
  return ['document','chunk','claim','entity'].find(kind=>labels.includes(kind))||'other'
}

export function neo4jNodeAppearance(node,degree=0) {
  const kind=neo4jNodeKind(node)
  const colors={document:'#4c78a8',chunk:'#62a695',entity:'#8b7daf',claim:'#b48a55'}
  let color=colors[kind]
  if(!color){
    const label=(node.labels||[]).find(label=>!['GraphNode','UploadNode','BusinessNode'].includes(label))||'Node'
    let hash=0;for(const character of label)hash=(hash*31+character.charCodeAt(0))>>>0
    color=['#6c9cad','#a97685','#7c8b75'][hash%3]
  }
  const size=({document:24,entity:16,chunk:10,claim:14,other:14}[kind])+Math.min(4,Math.log2(1+Math.max(0,degree))*.8)
  return {color,size}
}

export function filterNeo4jGraph(graph,query='') {
  if(!graph) return {nodes:[],edges:[]}
  const needle=query.trim().toLocaleLowerCase()
  if(!needle) return graph
  const matches=item=>JSON.stringify(item).toLocaleLowerCase().includes(needle)
  const ids=new Set(graph.nodes.filter(matches).map(n=>n.id))
  for(const edge of graph.edges.filter(matches)){ids.add(edge.source);ids.add(edge.target)}
  return {...graph,nodes:graph.nodes.filter(n=>ids.has(n.id)),edges:graph.edges.filter(e=>ids.has(e.source)&&ids.has(e.target))}
}

export async function readNeo4jGraph(token,{scope,documentId},signal,request=fetch) {
  const params=new URLSearchParams({scope})
  if(documentId) params.set('documentId',documentId)
  const response=await request('/api/assistant-v2/knowledge/neo4j?'+params,{signal,headers:{Authorization:'Bearer '+token}})
  if(response.status===401){notifySessionExpired(token,401);throw new Error('登录已过期，请重新登录。')}
  if(response.status===403) throw new Error('当前账号没有读取此图谱的权限。')
  if(!response.ok) throw new Error('Neo4j 图谱暂不可用（'+response.status+'），请稍后重试。')
  const result=await response.json()
  if(Number(result.code)===401){notifySessionExpired(token,401);throw new Error('登录已过期，请重新登录。')}
  if(Number(result.code)!==200||!result.data) throw new Error(result.message||'Neo4j 图谱读取失败。')
  const graph=normalizeNeo4jGraph(result.data)
  if(graph.scope!==scope) throw new Error('图谱来源不一致，请刷新重试。')
  return graph
}
