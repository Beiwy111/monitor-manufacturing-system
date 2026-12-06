<script setup>
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { init, use } from 'echarts/core'
import { GraphChart } from 'echarts/charts'
import { TooltipComponent } from 'echarts/components'
import { LabelLayout } from 'echarts/features'
import { CanvasRenderer } from 'echarts/renderers'
import { layoutGraph, neighborhood } from '@/utils/workbenchGraph'
import { graphSymbol } from './graphSymbols'
import { communityColor, edgeKey, highlightedEdge, positionMap, retrievalFlow, visibleEdgeBudget } from './graphAppearance'
import { graphLabelPriority, graphLabelEligible, graphLabelText, placeGraphLabels } from './graphLabels'
import { clampGraphZoom, wheelZoomFactor, stepGraphZoom, nodeAmbientMotion, graphEntryOrigin, ambientGraphEdges, screenNodeDiameter } from './graphMotion'
use([GraphChart, TooltipComponent, LabelLayout, CanvasRenderer])
const props=defineProps({graph:Object,network:Object,layout:String,selected:String,depth:Number,path:Array,trace:Object,visible:{type:Boolean,default:true}})
const emit=defineEmits(['select','zoom'])
const element=ref(null), effects=ref(null)
let chart,observer,frame,resizeFrame,focusFrame,entryFrame,last=0,points=new Map(),first=true,lastNetwork,disposed=false,lastLayout,hover=''
let zoomFrame,zoomTarget=1,zoomOrigin=[0,0],zoomTime=0,pointerStart=null,dragged=false,pressing=false,ambientEdges=[],lastRenderedIds=new Set(),motionElements=new Map(),entryUntil=0
const reduced=matchMedia('(prefers-reduced-motion: reduce)')
const seriesId='knowledge'
const series=()=>chart?.getModel()?.getSeriesByIndex(0)
const pixel=id=>{
 const node=series()?.getGraph().getNodeById(id),graphic=node?.getGraphicEl()
 if(graphic?.transformCoordToGlobal)return graphic.transformCoordToGlobal(0,0)
 const point=node?.getLayout()
 return point && chart.convertToPixel({seriesId},point)
}
function tooltip({data,dataType}){
 const el=document.createElement('div')
 el.style.cssText='max-width:280px;white-space:normal;line-height:1.6'
 el.textContent=dataType==='edge'? data.name : data.name+(data.count?' · '+data.count+' 个聚合节点':'')
 return el
}
function highlighted(){
 const traced=props.trace?.nodeIds||[]
 return new Set(traced.length?traced:props.path?.length?props.path:[...neighborhood(props.graph,props.selected,props.depth||1)])
}
function render(reset=false){
 if(!chart||!element.value?.clientWidth)return
 cancelAnimationFrame(entryFrame)
 reset=reset||lastLayout!==props.layout
 const previous=new Map(points),oldGraph=series()?.getGraph(),preservedId=!reset&&props.graph.nodes.find(node=>lastRenderedIds.has(node.id))?.id
 const previousPoint=preservedId&&oldGraph?.getNodeById(preservedId)?.getLayout()
 const cameraAnchor=previousPoint&&chart.convertToPixel({seriesId},previousPoint)
 const scaleBefore=previousPoint&&Math.hypot(...chart.convertToPixel({seriesId},[previousPoint[0]+1,previousPoint[1]]).map((v,i)=>v-cameraAnchor[i]))
 applyAmbientMotion(0,true)
 lastLayout=props.layout
 const {nodes}=props.graph, active=highlighted()
 points=positionMap(props.network,props.graph)
 if(props.layout==='layered'){
  const layered=layoutGraph(nodes,props.graph.edges)
  points=new Map(layered.nodes.map(n=>[n.id,[n.y,n.x]]))
 }else if(props.layout==='circular'){
  const radius=Math.max(200,nodes.length*9)
  points=new Map(nodes.map((n,i)=>[n.id,[radius+Math.cos(i/nodes.length*Math.PI*2)*radius,radius+Math.sin(i/nodes.length*Math.PI*2)*radius]]))
 }
 const values=[...points.values()]
 const worldW=Math.max(props.network.width,...values.map(p=>p[0]+50)),worldH=Math.max(props.network.height,...values.map(p=>p[1]+50))
 // The projection worker packs only the currently expanded representation.
 // Scale glyphs with the world so large representations remain separable.
 const zoomBefore=series()?.get('zoom')||1
 const fit=cameraAnchor&&scaleBefore>0?scaleBefore/zoomBefore:Math.min((chart.getWidth()-80)/worldW,(chart.getHeight()-80)/worldH,1)
 const retainedView=cameraAnchor&&scaleBefore>0?{zoom:zoomBefore,center:[
  previousPoint[0]-(cameraAnchor[0]-chart.getWidth()/2)/scaleBefore,
  previousPoint[1]-(cameraAnchor[1]-chart.getHeight()/2)/scaleBefore]}:{}
 const w=worldW*fit,h=worldH*fit
 const degree=props.network.degrees
 const clearance=new Map(nodes.map(node=>{const p=points.get(node.id);return [node.id,p?Math.min(Infinity,...nodes.filter(other=>other.id!==node.id).map(other=>{const q=points.get(other.id);return q?Math.hypot(p[0]-q[0],p[1]-q[1])*fit:Infinity})):Infinity]}))
 const data=nodes.map((n,i)=>{
  const chosen=n.id===props.selected,dim=active.size&&!active.has(n.id)
  const color=communityColor(n.communityId||props.network.membership[n.id])
  const p=points.get(n.id)||[worldW/2,worldH/2]
  const size=screenNodeDiameter(n,degree[n.id]||0,chosen,props.graph.importance?.[n.id],fit,clearance.get(n.id))
  return {id:n.id,name:n.label,count:n.count,x:p[0],y:p[1],
   symbol:graphSymbol(n.type,chosen,color),symbolSize:size,
   itemStyle:{opacity:dim?.22:1},
   label:{show:false,
    fontSize:13,fontWeight:chosen?500:400,color:'#334155',width:140,opacity:dim?.3:1},
   emphasis:{scale:1.13},animationDelay:Math.min(i*8,360)}
 })
 // Invisible bounds keep the projection stable while LOD expands/collapses.
 data.push({id:'__bounds_min',x:0,y:0,symbolSize:0,label:{show:false},silent:true},
 {id:'__bounds_max',x:worldW,y:worldH,symbolSize:0,label:{show:false},silent:true})
 const traceEdges=new Set((props.trace?.edges||[]).map(edgeKey))
 const links=visibleEdgeBudget(props.graph.edges,active).map(e=>{
  const hot=highlightedEdge(e,props.trace?.available,traceEdges,active)
  return {source:e.from,target:e.to,relationId:e.relationId,name:e.aggregationOnly?'聚合连接 · '+e.count+' 条原始关系':e.label,
   lineStyle:{color:hot?'#5a8ed0':communityColor(props.network.membership[e.from]),width:hot?1.8:.8,
    opacity:hot?.86:active.size?.09:.32,type:e.aggregationOnly?'dashed':'solid',curveness:.06},
   label:{show:false,formatter:e.label}}
 })
 const entering=first&&!reduced.matches
 const newIds=new Set((props.graph.newNodeIds||[]).filter(id=>!lastRenderedIds.has(id))),incremental=!first&&!reduced.matches&&newIds.size>0
 const initial=entering||incremental?data.map(n=>{
  if(n.id.startsWith('__bounds')||!entering&&!newIds.has(n.id))return n
  const node=nodes.find(node=>node.id===n.id),origin=graphEntryOrigin(node,nodes,props.graph.edges,previous,[n.x,n.y])
  return {...n,x:origin[0],y:origin[1],itemStyle:{...n.itemStyle,opacity:0}}
 }):data
 ambientEdges=ambientGraphEdges(nodes,props.graph.edges)
 chart.setOption({animation:!reduced.matches,animationDuration:first?850:0,animationDurationUpdate:reduced.matches?0:550,animationEasingUpdate:'cubicInOut',
 tooltip:{formatter:tooltip,confine:true,borderColor:'#dbe5f1',backgroundColor:'rgba(255,255,255,.96)',textStyle:{fontSize:13,color:'#334155'}},
 series:[{id:seriesId,type:'graph',layout:'none',data:initial,links,left:(chart.getWidth()-w)/2,top:(chart.getHeight()-h)/2,width:w,height:h,
  roam:'move',draggable:true,nodeScaleRatio:1,scaleLimit:{min:.25,max:5},...(reset?{zoom:1,center:null}:retainedView),
  edgeSymbol:['none','arrow'],edgeSymbolSize:[0,3],
  label:{position:'bottom',distance:1,overflow:'truncate',lineHeight:18,textBorderColor:'#fff',textBorderWidth:3},
  labelLayout:{hideOverlap:true},edgeLabel:{fontSize:11,color:'#526b8a',backgroundColor:'#ffffffdf',padding:2},
  emphasis:{focus:'adjacency',label:{show:false},lineStyle:{width:2,opacity:1}},
  blur:{itemStyle:{opacity:.22},lineStyle:{opacity:.08},label:{opacity:.2}}
 }]},{notMerge:false})
 if(entering||incremental){entryUntil=performance.now()+750;entryFrame=requestAnimationFrame(()=>{if(chart)chart.setOption({series:[{id:seriesId,data}]})})}
 lastRenderedIds=new Set(nodes.map(node=>node.id))
 first=false;lastNetwork=props.network
 draw(performance.now())
}
function draw(time){
 if(!effects.value||!chart)return
 const ctx=effects.value.getContext('2d'),w=chart.getWidth(),h=chart.getHeight()
 const dpr=Math.min(devicePixelRatio,1.5)
 if(effects.value.width!==Math.round(w*dpr)||effects.value.height!==Math.round(h*dpr)){effects.value.width=Math.round(w*dpr);effects.value.height=Math.round(h*dpr)}
 ctx.setTransform(dpr,0,0,dpr,0,0);ctx.clearRect(0,0,w,h)
 const active=highlighted()
 for(const n of props.graph.nodes){
  const p=pixel(n.id);if(!p||p[0]<-90||p[0]>w+90||p[1]<-90||p[1]>h+90)continue
  const hub=n.type==='community'||props.graph.importance?.[n.id]?.bridge||props.network.degrees[n.id]>5&&n.type==='entity'
  const radius=n.type==='community'?52:hub?32:20,motion=nodeAmbientMotion(n.id,time,reduced.matches)
  const g=ctx.createRadialGradient(...p,4,...p,radius)
  g.addColorStop(0,communityColor(n.communityId||props.network.membership[n.id])+(hub?'20':'12'));g.addColorStop(1,'#ffffff00')
  ctx.globalAlpha=active.size&&!active.has(n.id)?.18:motion.opacity
  ctx.fillStyle=g;ctx.beginPath();ctx.arc(...p,radius,0,Math.PI*2);ctx.fill()
 }
 ctx.globalAlpha=1
 // Muted ambient dots decorate actual visible links; they never imply retrieval execution.
 const flow=retrievalFlow(props.trace)
 if(!reduced.matches&&!flow.active){
  ambientEdges.forEach((edge,index)=>{
   const a=pixel(edge.from),b=pixel(edge.to);if(!a||!b)return
   const inspected=hover?edge.from===hover||edge.to===hover:active.has(edge.from)&&active.has(edge.to)
   const t=(time*.000035+index*.173)%1,control=[(a[0]+b[0])/2+(b[1]-a[1])*.06,(a[1]+b[1])/2-(b[0]-a[0])*.06]
   const x=(1-t)**2*a[0]+2*t*(1-t)*control[0]+t*t*b[0],y=(1-t)**2*a[1]+2*t*(1-t)*control[1]+t*t*b[1]
   ctx.fillStyle=inspected?'#789abd':'#9aaec3';ctx.globalAlpha=inspected ? .52 : (active.size||hover) ? .10 : .28;ctx.beginPath();ctx.arc(x,y,inspected?1.6:1.15,0,Math.PI*2);ctx.fill()
  });ctx.globalAlpha=1
 }
 // Only a genuinely running receipt phase has moving data. Historical paths stay highlighted.
 if(!reduced.matches&&flow.active){
  const actual=new Set(props.graph.edges.filter(e=>!e.aggregationOnly).map(edgeKey))
  for(const e of (props.trace.edges||[]).filter(e=>actual.has(edgeKey(e))).slice(0,80)){
   const a=pixel(e.from),b=pixel(e.to);if(!a||!b)continue
   const phase=(time*.00045)%1,t=flow.direction<0?1-phase:phase,x=a[0]+(b[0]-a[0])*t,y=a[1]+(b[1]-a[1])*t
   ctx.fillStyle=flow.color;ctx.shadowBlur=7;ctx.shadowColor=flow.color;ctx.beginPath();ctx.arc(x,y,2.2,0,Math.PI*2);ctx.fill();ctx.shadowBlur=0
  }
 }
 drawLabels(ctx,w,h,active)
}
function drawLabels(ctx,width,height,active){
 ctx.font='12px "MES Inter","Microsoft YaHei",sans-serif';ctx.textAlign='center';ctx.textBaseline='middle'
 const candidates=props.graph.nodes.map(node=>{
  const p=pixel(node.id),metadata=props.graph.importance?.[node.id]||{},graphic=series()?.getGraph().getNodeById(node.id)?.getGraphicEl()
  const bounds=graphic?.getBoundingRect().clone();if(bounds)bounds.applyTransform(graphic.getComputedTransform())
  const priority=graphLabelPriority(node,metadata,{selected:props.selected,hover,active})
  return {id:node.id,x:p?.[0],y:p?.[1],radius:bounds?Math.max(bounds.width,bounds.height)/2:12,text:graphLabelText(node),priority,
   eligible:graphLabelEligible(node,metadata,{selected:props.selected,hover})&&(priority>0||node.type!=='chunk'&&node.type!=='vector'||(series()?.get('zoom')||1)>1.5),
   dim:active.size&&!active.has(node.id)}
 })
 const labels=placeGraphLabels(candidates,{width,height,measure:text=>ctx.measureText(text).width,maxLabels:Math.min(48,Math.max(14,Math.floor(width*height/14000)))})
 element.value.dataset.labelCount=String(labels.length)
 for(const label of labels){
  const x=label.x+label.width/2,y=label.y+label.height/2
  ctx.globalAlpha=label.dim?.35:1;ctx.lineWidth=4;ctx.strokeStyle='rgba(255,255,255,.96)';ctx.strokeText(label.text,x,y)
  ctx.fillStyle=label.priority>=2000?'#345f8e':'#526579';ctx.fillText(label.text,x,y)
 }
 ctx.globalAlpha=1
}
function tick(t){
 frame=null
 if(document.hidden||!props.visible||reduced.matches)return
 frame=requestAnimationFrame(tick)
 if(t-last<40)return
 last=t;applyAmbientMotion(t);draw(t)
}
function applyAmbientMotion(time,paused=false){
 if(!chart)return
 const pause=paused||reduced.matches||pressing||time<entryUntil
 const graph=series()?.getGraph(),offsets=new Map()
 for(const node of props.graph.nodes){
  const item=graph?.getNodeById(node.id),graphic=item?.getGraphicEl(),base=item?.getLayout();if(!graphic||!base)continue
  const motion=nodeAmbientMotion(node.id,time,pause||node.id===props.selected||node.id===hover),transform=graphic.getComputedTransform(),scale=Math.max(.001,transform?Math.hypot(transform[0],transform[1]):1)
  const offset=[motion.x/scale,motion.y/scale];offsets.set(node.id,offset)
  graphic.attr({x:base[0]+offset[0],y:base[1]+offset[1]})
 }
 // Offset renderer geometry only; the settled layout, drag positions and camera remain unchanged.
 // ECharts updates arrowheads from this same line path, and pixel() follows the node group.
 graph?.eachEdge(edge=>{
  const layout=edge.getLayout(),line=edge.getGraphicEl()?.getLinePath?.();if(!layout||!line)return
  const a=offsets.get(edge.node1.id)||[0,0],b=offsets.get(edge.node2.id)||[0,0]
  line.setShape({x1:layout[0][0]+a[0],y1:layout[0][1]+a[1],x2:layout[1][0]+b[0],y2:layout[1][1]+b[1],
   cpx1:layout[2]?layout[2][0]+(a[0]+b[0])/2:NaN,cpy1:layout[2]?layout[2][1]+(a[1]+b[1])/2:NaN})
 })
}
function resume(){cancelAnimationFrame(frame);frame=null;cancelAnimationFrame(zoomFrame);zoomFrame=null;zoomTarget=series()?.get('zoom')||1;applyAmbientMotion(0,true);if(!document.hidden&&props.visible){draw(performance.now());if(!reduced.matches)frame=requestAnimationFrame(tick)}}
function roam(fields){chart?.dispatchAction({type:'graphRoam',seriesId,...fields})}
function animateZoom(time){
 zoomFrame=null;if(!chart||document.hidden||!props.visible)return
 const current=series()?.get('zoom')||1,next=stepGraphZoom(current,zoomTarget,zoomTime?Math.min(50,time-zoomTime):16);zoomTime=time
 roam({zoom:next/current,originX:zoomOrigin[0],originY:zoomOrigin[1]})
 if(Math.abs(next-zoomTarget)>.001)zoomFrame=requestAnimationFrame(animateZoom)
 else{roam({zoom:zoomTarget/next,originX:zoomOrigin[0],originY:zoomOrigin[1]});zoomTime=0}
}
function queueZoom(factor,origin){
 if(!chart)return;cancelAnimationFrame(focusFrame)
 zoomTarget=clampGraphZoom((zoomFrame?zoomTarget:series()?.get('zoom')||1)*factor);zoomOrigin=origin
 if(reduced.matches){roam({zoom:zoomTarget/(series()?.get('zoom')||1),originX:origin[0],originY:origin[1]});return}
 if(!zoomFrame){zoomTime=0;zoomFrame=requestAnimationFrame(animateZoom)}
}
function wheel(event){
 if(!chart||!props.visible)return
 event.preventDefault();event.stopImmediatePropagation()
 const rect=element.value.getBoundingClientRect();queueZoom(wheelZoomFactor(event.deltaY,event.deltaMode),[event.clientX-rect.left,event.clientY-rect.top])
}
function pointerDown(event){pointerStart=[event.clientX,event.clientY];dragged=false;pressing=true;cancelAnimationFrame(focusFrame);cancelAnimationFrame(zoomFrame);zoomFrame=null;applyAmbientMotion(0,true)}
function pointerMove(event){if(pointerStart&&Math.hypot(event.clientX-pointerStart[0],event.clientY-pointerStart[1])>5)dragged=true}
function pointerUp(){pointerStart=null;pressing=false}
function zoom(factor){if(chart)queueZoom(factor,[chart.getWidth()/2,chart.getHeight()/2])}
function focus(id){
 cancelAnimationFrame(focusFrame)
 const p=pixel(id);if(!p)return
 const dx=chart.getWidth()/2-p[0],dy=chart.getHeight()/2-p[1]
 if(reduced.matches){roam({dx,dy});return}
 const start=performance.now();let prev=0
 function move(t){const k=Math.min(1,(t-start)/420),value=1-(1-k)**3;roam({dx:dx*(value-prev),dy:dy*(value-prev)});prev=value;if(k<1)focusFrame=requestAnimationFrame(move)}
 focusFrame=requestAnimationFrame(move)
}
function reset(){cancelAnimationFrame(zoomFrame);zoomFrame=null;zoomTarget=1;render(true);emit('zoom',1)}
defineExpose({zoom,focus,reset})
onMounted(()=>{
 chart=init(element.value,null,{renderer:'canvas',devicePixelRatio:Math.min(devicePixelRatio,1.5)})
 chart.on('click',p=>{if(dragged)return;if(p.dataType==='node'&&!p.data.id.startsWith('__bounds'))emit('select',p.data.id);else if(p.dataType==='edge'&&p.data.relationId)emit('select',p.data.relationId)})
 chart.getZr().on('click',event=>{if(!dragged&&!event.target)emit('select','')})
 chart.on('mouseover',p=>{if(p.dataType==='node'){hover=p.data.id;draw(performance.now())}})
 chart.on('mouseout',()=>{hover='';draw(performance.now())})
 chart.on('rendered',()=>draw(performance.now()))
 chart.on('graphroam',()=>{const zoom=series()?.get('zoom')||1;element.value.dataset.zoom=String(zoom);emit('zoom',zoom);draw(performance.now())})
 element.value.addEventListener('wheel',wheel,{passive:false,capture:true});element.value.addEventListener('pointerdown',pointerDown,true)
 window.addEventListener('pointermove',pointerMove,true);window.addEventListener('pointerup',pointerUp,true)
 observer=new ResizeObserver(()=>{cancelAnimationFrame(resizeFrame);resizeFrame=requestAnimationFrame(()=>{
  // v-show hides the graph while uploading. Resizing ECharts to zero here
  // corrupts its retained view transform and shrinks the graph on return.
  if(disposed||!props.visible||!element.value?.clientWidth||!element.value?.clientHeight)return
  chart.resize();render()
 })});observer.observe(element.value)
 render(true);resume();document.addEventListener('visibilitychange',resume);reduced.addEventListener('change',resume)
})
watch([()=>props.graph,()=>props.network,()=>props.layout,()=>props.selected,()=>props.depth,()=>props.path,()=>props.trace],()=>render(),{flush:'post'})
watch(()=>props.visible,resume)
onBeforeUnmount(()=>{disposed=true;observer?.disconnect();document.removeEventListener('visibilitychange',resume);reduced.removeEventListener('change',resume);element.value?.removeEventListener('wheel',wheel,true);element.value?.removeEventListener('pointerdown',pointerDown,true);window.removeEventListener('pointermove',pointerMove,true);window.removeEventListener('pointerup',pointerUp,true);cancelAnimationFrame(frame);cancelAnimationFrame(entryFrame);cancelAnimationFrame(resizeFrame);cancelAnimationFrame(focusFrame);cancelAnimationFrame(zoomFrame);motionElements.clear();chart?.dispose();chart=null})
</script>
<template><div class="kg-renderer"><div ref="element" class="kg-chart" :data-node-count="graph.nodes.length" :data-edge-count="graph.edges.length" role="img" aria-label="二维交互知识网络，可搜索、缩放和点击社区展开；环境粒子仅为装饰，不表示检索状态"/><canvas ref="effects" class="kg-light" aria-hidden="true"/></div></template>
<style scoped>
.kg-renderer,.kg-chart,.kg-light{position:absolute;inset:0}.kg-chart{touch-action:none}.kg-light{width:100%;height:100%;pointer-events:none;mix-blend-mode:multiply}
</style>

