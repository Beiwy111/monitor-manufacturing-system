import { nodeDiameter } from './graphLayout.js'
import { edgeKey } from './graphAppearance.js'

export const clampGraphZoom=value=>Math.max(.25,Math.min(5,Number(value)||1))
export const wheelZoomFactor=(delta,mode=0)=>Math.exp(-Math.max(-240,Math.min(240,delta*(mode===1?16:mode===2?160:1)))*.0018)
export const stepGraphZoom=(current,target,elapsed)=>clampGraphZoom(current+(clampGraphZoom(target)-current)*(1-Math.exp(-Math.max(0,elapsed)/85)))
function phaseOf(id){let hash=2166136261;for(const char of String(id))hash=Math.imul(hash^char.charCodeAt(0),16777619);return (hash>>>0)/4294967296*Math.PI*2}
export function nodeAmbientMotion(id,time,paused=false){
 if(paused)return {x:0,y:0,opacity:.5}
 const phase=phaseOf(id)
 return {x:Math.sin(time*.00112+phase)*2.3,y:Math.cos(time*.00091+phase)*2.3,opacity:.5+Math.sin(time*.0009+phase)*.15}
}
export function graphEntryOrigin(node,nodes,edges,previous,fallback){
 if(previous.has(node.id))return previous.get(node.id)
 const neighbors=edges.filter(edge=>(!edge.synthetic||edge.aggregationOnly)&&(edge.from===node.id||edge.to===node.id)).map(edge=>previous.get(edge.from===node.id?edge.to:edge.from)).filter(Boolean)
 const nearby=neighbors.length?neighbors:nodes.filter(other=>node.communityId!=null&&other.communityId===node.communityId).map(other=>previous.get(other.id)).filter(Boolean)
 return nearby.length?[nearby.reduce((sum,p)=>sum+p[0],0)/nearby.length,nearby.reduce((sum,p)=>sum+p[1],0)/nearby.length]:fallback
}
export function ambientGraphEdges(nodes,edges,limit=10){
 const ids=new Set(nodes.map(node=>node.id))
 return edges.filter(edge=>!edge.aggregationOnly&&!edge.synthetic&&edge.from!==edge.to&&ids.has(edge.from)&&ids.has(edge.to)).sort((a,b)=>phaseOf(edgeKey(a))-phaseOf(edgeKey(b))).slice(0,limit)
}
export function screenNodeDiameter(node,degree,selected,importance={},fit=1,clearance=Infinity){
 const base=node.type==='community'?Math.min(64,42+Math.sqrt(node.count||1)*1.6):nodeDiameter(node.type,degree,selected)
 const scale=Math.min(1,Math.max(.72,Math.sqrt(Math.max(.01,fit))))
 const emphasis=1+Math.min(1,importance.score||0)*.08+(importance.bridge ? .06 : 0)
 // Leave room for subpixel motion, selection emphasis and adjacent glyphs.
 return Math.max(2,Math.min(base*scale*emphasis,Math.max(2,clearance-6)/1.13,68))
}
