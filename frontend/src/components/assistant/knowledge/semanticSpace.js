// Spatial projections are display coordinates, never retrieval scores.
export function normalizeSemanticSpace(value) {
 if (!value || !Array.isArray(value.points) || value.points.length > 5000) throw new Error('语义空间数据格式无效。')
 const ids=new Set()
 const points=value.points.map(point=>{
  if(typeof point.id!=='string'||ids.has(point.id)||!Array.isArray(point.position)||point.position.length!==3||!point.position.every(Number.isFinite)) throw new Error('语义空间坐标无效。')
  ids.add(point.id)
  return {id:point.id,position:[...point.position],clusterId:String(point.clusterId??'')}
 })
 const clusters=(value.clusters||[]).map(cluster=>({id:String(cluster.id),label:String(cluster.label||''),count:cluster.count,centroid:cluster.centroid,
  keywords:Array.isArray(cluster.keywords)?cluster.keywords.map(String).slice(0,6):[],summary:String(cluster.summary||''),summaryKind:String(cluster.summaryKind||''),summaryChunkId:cluster.summaryChunkId,
  documentCount:cluster.documentCount,
  documents:(cluster.documents||[]).map(doc=>({id:String(doc.id),label:String(doc.label||''),count:doc.count,chunkIds:(doc.chunkIds||[]).filter(id=>ids.has(id))})),
  representatives:(cluster.representatives||[]).filter(row=>ids.has(row.id)).map(row=>({id:row.id,documentId:String(row.documentId||''),label:String(row.label||''),location:String(row.location||''),excerpt:String(row.excerpt||'').slice(0,280)})),
  representativeChunkIds:(cluster.representativeChunkIds||[]).filter(id=>ids.has(id))}))
 const known=new Set(clusters.map(cluster=>cluster.id))
 if(points.some(point=>!known.has(point.clusterId))) throw new Error('语义社区索引不完整。')
 const empty=['EMPTY','MODEL_MISMATCH'].includes(value.status)&&points.length===0
 const grid=empty?null:value.landscape
 if(grid && (!Number.isInteger(grid.size)||grid.size<2||grid.size>128||!Array.isArray(grid.heights)||grid.heights.length!==grid.size**2||!grid.heights.every(v=>Number.isFinite(v)&&v>=0)||!Array.isArray(grid.bounds)||grid.bounds.length!==4||!grid.bounds.every(Number.isFinite)||grid.bounds[0]>=grid.bounds[1]||grid.bounds[2]>=grid.bounds[3]||grid.bandwidth&&(!Array.isArray(grid.bandwidth)||grid.bandwidth.length!==2||!grid.bandwidth.every(v=>Number.isFinite(v)&&v>0)))) throw new Error('知识密度数据无效。')
 return {status:String(value.status||''),revision:String(value.revision||''),method:String(value.method||''),dimensions:3,cacheHit:!!value.cacheHit,total:value.total,
  points,clusters,landscape:grid?{size:grid.size,bounds:[...grid.bounds],heights:[...grid.heights],clusterIds:grid.clusterIds,
   bandwidth:grid.bandwidth?[...grid.bandwidth]:undefined,method:grid.method,normalization:grid.normalization,sampleCount:grid.sampleCount,peakCount:grid.peakCount,contourLevels:grid.contourLevels}:null,
  explainedVariance:value.explainedVariance,limitations:Array.isArray(value.limitations)?value.limitations.map(String):[]}
}
export function scopedSemanticSpace(value,nodes) {
 if(!value) return null
 const allowed=new Set(nodes.filter(n=>n.type==='chunk').map(n=>n.id))
 const points=value.points.filter(p=>allowed.has(p.id))
 const counts=new Map()
 for(const point of points) counts.set(point.clusterId,(counts.get(point.clusterId)||0)+1)
 const sourceBounds=value.points.length?{min:[0,1,2].map(axis=>Math.min(...value.points.map(p=>p.position[axis]))),max:[0,1,2].map(axis=>Math.max(...value.points.map(p=>p.position[axis])))}:null
 return {...value,points,sourceBounds,filtered:points.length!==value.points.length,sourcePointCount:value.points.length,
  clusters:value.clusters.filter(c=>counts.has(c.id)).map(c=>{
   const documents=(c.documents||[]).map(doc=>({...doc,chunkIds:doc.chunkIds.filter(id=>allowed.has(id))})).filter(doc=>doc.chunkIds.length).map(doc=>({...doc,count:doc.chunkIds.length}))
   const representatives=(c.representatives||[]).filter(row=>allowed.has(row.id))
   const summaryAllowed=allowed.has(c.summaryChunkId)
   return {...c,count:counts.get(c.id),documents,documentCount:documents.length,representatives,
    representativeChunkIds:(c.representativeChunkIds||[]).filter(id=>allowed.has(id)),
    summary:summaryAllowed?c.summary:(representatives[0]?.excerpt||''),summaryChunkId:summaryAllowed?c.summaryChunkId:representatives[0]?.id}
  })}
}
export function semanticScope(source,canIngest,jobId='') {
 const scope=source==='all'?'all':source==='uploads'?'uploads':'public'
 if(scope!=='public'&&!canIngest) throw new Error('当前账号没有入库资料读取权限。')
 return {scope,...(scope==='uploads'&&jobId?{jobId}: {})}
}
export async function readSemanticSpace(token,params,signal,request=fetch) {
 const response=await request('/api/assistant-v2/knowledge/space?'+new URLSearchParams(params),{signal,headers:{Authorization:'Bearer '+token}})
 if(response.status===401||response.status===403) throw new Error('语义空间访问权限已失效，请重新登录或切换资料范围。')
 if(!response.ok) throw new Error('语义空间暂不可用（'+response.status+'）。')
 const result=await response.json()
 if(result.code!==200||!result.data) throw new Error(result.message||'语义空间暂不可用。')
 return normalizeSemanticSpace(result.data)
}

