<script setup>
import { nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { NVL } from '@neo4j-nvl/base'
import { ClickInteraction, DragNodeInteraction, HoverInteraction, PanInteraction, ZoomInteraction } from '@neo4j-nvl/interaction-handlers'
import { neo4jNodeName } from './neo4jGraph.js'
import { syncNvl, toNvl } from './neo4jNvl.js'

const props=defineProps({graph:Object,selected:Object,layout:{type:String,default:'forceDirected'},visible:Boolean,relationLabels:Boolean,viewKey:String})
const emit=defineEmits(['select','expand','metrics'])
const element=ref(null),busy=ref(false),error=ref(''),hover=ref(''),settled=ref(false)
let nvl,observer,handlers=[],snapshot=null,pendingFit=false,resizeTimer,highlightTimer,fitTimer,labelTimer,temporaryPins=[],lastScale=0
let newIds=new Set(),disposed=false,autoView=true
const labels=new Map()
const reduced=()=>window.matchMedia('(prefers-reduced-motion: reduce)').matches
const layoutOptions=layout=>layout==='hierarchical'?{direction:'right',packing:'bin'}:{seedingMethod:'circle'}
function keepUserView(){autoView=false;pendingFit=false;clearTimeout(fitTimer);clearTimeout(resizeTimer)}
function reset(orient=true){
  autoView=true
  const ids=[...(snapshot?.nodes.keys()||[])]
  if(!nvl||!props.visible||!ids.length)return
  let nodes=nvl.getNodes().filter(n=>Number.isFinite(n.x)&&Number.isFinite(n.y))
  if(!nodes.length)return
  if(orient&&settled.value&&props.layout==='forceDirected'&&!nodes.some(n=>n.pinned)){
    // Use the official position-update API to spread the finished NVL layout across
    // a wide viewport. One affine transform applies to the entire graph; no component
    // packing, force solver, new topology or third-party renderer is introduced.
    const minX=Math.min(...nodes.map(n=>n.x)),maxX=Math.max(...nodes.map(n=>n.x))
    const minY=Math.min(...nodes.map(n=>n.y)),maxY=Math.max(...nodes.map(n=>n.y))
    const desired=(element.value.clientWidth-210)/Math.max(1,element.value.clientHeight-180)
    const factor=Math.min(1.9,desired*(maxY-minY)/Math.max(1,maxX-minX))
    if(factor>1.08){
      const cx=(minX+maxX)/2
      nodes=nodes.map(n=>({...n,x:cx+(n.x-cx)*factor}))
      nvl.setNodePositions(nodes.map(({id,x,y})=>({id,x,y})))
    }
  }
  // Fit actual NVL positions, allowing room for full labels and the bottom controls.
  // This only sets the official camera limits; it never assigns node coordinates.
  const width=Math.max(...nodes.map(n=>n.x+n.size))-Math.min(...nodes.map(n=>n.x-n.size))
  const height=Math.max(...nodes.map(n=>n.y+n.size))-Math.min(...nodes.map(n=>n.y-n.size))
  const labelHeight=Math.max(36,...[...labels.values()].map(el=>el.firstChild.getBoundingClientRect().height))
  const scale=Math.max(.025,Math.min(1.6,(element.value.clientWidth-210)/Math.max(1,width),(element.value.clientHeight-2*labelHeight-100)/Math.max(1,height)))
  nvl.fit(ids,{animated:!reduced(),maxZoom:scale,minZoom:scale})
}
function finishLayout(){
  busy.value=false
  settled.value=true
  if(!nvl||disposed)return
  if(temporaryPins.length){nvl.unPinNode(temporaryPins);temporaryPins=[]}
  if(pendingFit){pendingFit=false;reset()}
  resizeLabels()
}
// NVL's official HTML overlay keeps selected names readable at overview zoom.
// NVL owns placement; these elements contain escaped text only, never graph geometry.
function resizeLabels(){
  if(!nvl)return
  const scale=Math.max(.025,nvl.getScale())
  lastScale=scale
  for(const [id,element] of labels){
    const node=snapshot?.nodes.get(id)
    if(!node)continue
    const text=element.firstChild
    text.style.fontSize=`${13/scale}px`
    // NVL anchors Node.html at the top-left of the node's diameter box.
    text.style.left=`${node.size}px`
    text.style.top=`${node.size*2+5/scale}px`
    text.style.maxWidth=`${(node.raw.labels.some(l=>l.endsWith('Document'))?190:120)/scale}px`
    text.style.padding=`${1/scale}px ${3/scale}px`
  }
  const captionSize=Math.min(5,10/(6*scale))
  nvl.updateElementsInGraph([],nvl.getRelationships().filter(edge=>edge.caption).map(edge=>({id:edge.id,captionSize})))
}
function styleSelection(){
  if(!nvl||!snapshot)return
  const near=new Set()
  if(props.selected?.kind==='node')near.add(props.selected.id)
  for(const edge of props.graph.edges){
    if(props.selected?.kind==='edge'&&edge.id===props.selected.id||props.selected?.kind==='node'&&(edge.source===props.selected.id||edge.target===props.selected.id)){
      near.add(edge.source);near.add(edge.target)
    }
  }
  const named=[...snapshot.nodes.values()].slice(0,120)
  const labelIds=new Set([...named.map(n=>n.id),...(props.selected?.kind==='node'?[props.selected.id]:[])])
  nvl.updateElementsInGraph([...snapshot.nodes.values()].map(node=>{
    if(labelIds.has(node.id)&&!labels.has(node.id)){
      const holder=document.createElement('div'),text=document.createElement('span')
      holder.style.cssText='position:relative;width:0;height:0;pointer-events:none'
      text.className='neo-node-label'
      text.dataset.nodeId=node.id
      text.style.cssText='position:absolute;left:0;transform:translateX(-50%);width:max-content;white-space:normal;overflow-wrap:anywhere;text-align:center;color:#172f4b;background:#fffffff2;border-radius:3px;line-height:1.3;font-family:inherit;font-weight:500;pointer-events:none'
      holder.append(text);labels.set(node.id,holder)
    }
    const html=labels.get(node.id)
    if(html){
      html.firstChild.textContent=neo4jNodeName(node.raw)
      html.firstChild.title=neo4jNodeName(node.raw)
      html.firstChild.style.display=labelIds.has(node.id)?'block':'none'
    }
    if(!labelIds.has(node.id))labels.delete(node.id)
    return {id:node.id,html:labelIds.has(node.id)?html:undefined,
    selected:props.selected?.kind==='node'&&props.selected.id===node.id,
    color:newIds.has(node.id)?'#e6a23c':node.color,
    caption:labelIds.has(node.id)?'':neo4jNodeName(node.raw),activated:near.has(node.id)}
  }),[...snapshot.relationships.values()].map(edge=>({id:edge.id,
    selected:props.selected?.kind==='edge'&&props.selected.id===edge.id,
    caption:props.relationLabels||snapshot.relationships.size<80||near.has(edge.from)&&near.has(edge.to)?edge.type:'',
    color:near.has(edge.from)&&near.has(edge.to)?'#174f94':edge.color,
    width:near.has(edge.from)&&near.has(edge.to)?3.2:edge.width})))
  resizeLabels()
}
function synchronize(){
  if(!nvl||!props.visible&&props.graph?.nodes?.length)return
  hover.value=''
  const next=toNvl(props.graph||{nodes:[],edges:[]})
  const initial=!snapshot?.nodes.size&&next.nodes.length>0
  const additions=next.nodes.filter(n=>!snapshot?.nodes.has(n.id))
  if(additions.length||next.nodes.length!==snapshot?.nodes.size||next.relationships.length!==snapshot?.relationships.size)settled.value=false
  if(initial)pendingFit=true
  // Hold explored positions while NVL lays out new neighbors.
  if(!initial&&additions.length&&props.layout==='forceDirected'){
    const ids=new Set(next.nodes.map(n=>n.id))
    const pins=nvl.getNodes().filter(n=>ids.has(n.id)&&!n.pinned).map(n=>n.id)
    temporaryPins.push(...pins)
    pins.forEach(id=>nvl.pinNode(id))
  }
  snapshot=syncNvl(nvl,snapshot,next)
  for(const id of labels.keys())if(!snapshot.nodes.has(id))labels.delete(id)
  clearTimeout(highlightTimer)
  newIds=new Set(initial?[]:snapshot.added)
  styleSelection()
  if(newIds.size)highlightTimer=setTimeout(()=>{newIds.clear();styleSelection()},2200)
  emit('metrics',{nodes:next.nodes.length,edges:next.relationships.length})
  clearTimeout(fitTimer)
  if(initial)fitTimer=setTimeout(()=>{if(pendingFit)reset(false)},350)
}
function zoom(factor){if(nvl){keepUserView();nvl.setZoom(nvl.getScale()*factor);resizeLabels()}}
async function focus(id){await nextTick();if(snapshot?.nodes.has(id)){keepUserView();nvl.fit([id],{animated:!reduced(),maxZoom:1.4})}}
onMounted(()=>{
  try{
    nvl=new NVL(element.value,[],[],{
      instanceId:'mes-neo4j',renderer:'canvas',layout:props.layout,layoutOptions:layoutOptions(props.layout),
      disableTelemetry:true,minZoom:.025,maxZoom:5,initialZoom:.9,maxFps:30,
      styling:{defaultRelationshipColor:'#536b87',nodeDefaultBorderColor:'#ffffff',selectedBorderColor:'#2563a6',selectedInnerBorderColor:'#ffffff',dropShadowColor:'#6089b9'},
    },{
      onLayoutComputing:value=>{busy.value=value},
      onLayoutDone:()=>queueMicrotask(finishLayout),
      onZoomTransitionDone:()=>resizeLabels(),
      onError:()=>{error.value='官方图谱组件无法绘制当前数据，请刷新后重试。'},
    })
    const click=new ClickInteraction(nvl,{selectOnClick:false})
    click.updateCallback('onNodeClick',node=>emit('select',{kind:'node',id:node.id}))
    click.updateCallback('onRelationshipClick',edge=>emit('select',{kind:'edge',id:edge.id}))
    click.updateCallback('onNodeDoubleClick',node=>emit('expand',node.id))
    click.updateCallback('onCanvasClick',()=>emit('select',null))
    const hovering=new HoverInteraction(nvl,{drawShadowOnHover:true})
    hovering.updateCallback('onHover',item=>{
      const node=snapshot?.nodes.get(item?.id),edge=snapshot?.relationships.get(item?.id)
      hover.value=node?neo4jNodeName(node.raw)+' · '+node.raw.labels.join(' / '):edge?edge.type+' · '+edge.from+' → '+edge.to:''
    })
    const zooming=new ZoomInteraction(nvl)
    zooming.updateCallback('onZoomAndPan',()=>{keepUserView();resizeLabels()})
    const panning=new PanInteraction(nvl),dragging=new DragNodeInteraction(nvl)
    panning.updateCallback('onPan',keepUserView)
    dragging.updateCallback('onDragStart',keepUserView)
    handlers=[click,hovering,zooming,panning,dragging]
    observer=new ResizeObserver(()=>{
      clearTimeout(resizeTimer)
      if(props.visible&&(pendingFit||autoView))resizeTimer=setTimeout(reset,150)
    })
    observer.observe(element.value)
    // Also cover programmatic/native fit transitions; update only when zoom actually changes.
    labelTimer=setInterval(()=>{if(props.visible&&nvl&&nvl.getScale()!==lastScale)resizeLabels()},100)
    synchronize()
  }catch(reason){error.value='NVL 初始化失败，请使用支持 Canvas 和 WebGL2 的现代浏览器。';console.error('NVL initialization failed',reason)}
})
watch(()=>props.graph,synchronize,{flush:'post'})
watch([()=>props.selected,()=>props.relationLabels],styleSelection,{flush:'post'})
watch(()=>props.visible,value=>{if(value)synchronize()},{flush:'post'})
watch(()=>props.layout,value=>{if(nvl){settled.value=false;pendingFit=true;nvl.setLayoutOptions(layoutOptions(value));nvl.setLayout(value)}})
// A deliberate scope/filter/view change fits the new view; publication/refresh does not.
watch(()=>props.viewKey,()=>{if(nvl){pendingFit=true;clearTimeout(fitTimer);fitTimer=setTimeout(reset,450)}},{flush:'post'})
onBeforeUnmount(()=>{
  disposed=true;clearTimeout(resizeTimer);clearTimeout(highlightTimer);clearTimeout(fitTimer)
  clearInterval(labelTimer)
  observer?.disconnect();handlers.forEach(handler=>handler.destroy());nvl?.destroy();nvl=null
  labels.clear()
})
defineExpose({zoom,reset,focus})
</script>
<template>
  <div class="neo-canvas-wrap" data-renderer="neo4j-nvl" :data-layout-settled="settled">
    <div ref="element" class="neo-canvas" aria-label="Neo4j 官方 NVL 图谱"/>
    <span v-if="busy" class="neo-layout-busy" role="status">正在布局…</span>
    <div v-if="hover" class="neo-hover" role="status">{{ hover }}</div>
    <div v-if="error" class="neo-render-error" role="alert">{{ error }}</div>
  </div>
</template>
<style scoped>
.neo-canvas-wrap{position:relative;width:100%;height:100%;min-height:220px;background:#fff}
.neo-canvas{position:absolute;inset:0;width:100%;height:100%;min-height:220px}
.neo-layout-busy{position:absolute;top:14px;left:16px;padding:5px 10px;border-radius:6px;background:#eff5fb;color:#456180;font-size:12px;pointer-events:none}
.neo-hover{position:absolute;top:14px;right:16px;max-width:350px;padding:8px 12px;background:#fff;box-shadow:0 3px 16px #1e35521f;border:1px solid #dce4ed;border-radius:6px;font-size:12px;color:#263b55;overflow-wrap:anywhere;pointer-events:none}
.neo-render-error{position:absolute;inset:0;display:grid;place-items:center;padding:30px;background:#fff;color:#a53939;font-size:13px}
</style>
