<script setup>
import { computed, defineAsyncComponent, nextTick, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import KnowledgeGraph2D from './KnowledgeGraph2D.vue'
import { buildSemanticGraphLod } from './graphLod'
import { computeGraphImportance } from './graphImportance'
import { scopedSemanticSpace } from './semanticSpace'
import { incrementalPriorityIds } from './graphIncremental'
const KnowledgeGraph3D=defineAsyncComponent(()=>import('./KnowledgeGraph3D.vue'))
const props=defineProps({graph:{type:Object,required:true},layout:{type:String,default:'spatial'},selected:String,
 depth:{type:Number,default:1},path:{type:Array,default:()=>[]},pins:{type:Array,default:()=>[]},mode:{type:String,default:'hybrid'},dimension:{type:String,default:'2d'},
 trace:{type:Object,default:()=>({})},searchHits:{type:Array,default:()=>[]},newNodeIds:{type:Array,default:()=>[]},visible:{type:Boolean,default:true},visualMode:{type:String,default:'graph3d'},semanticSpace:Object})
const emit=defineEmits(['select','zoom','display','dimension'])
const host=ref(null),renderer=ref(null),network=shallowRef(null),projection=shallowRef(null),expansionCounts=ref({}),scale=ref(1),loading=ref(false),projecting=ref(false),error=ref('')
const emptyDisplay=()=>({nodes:[],edges:[],groups:[],hiddenCounts:{nodes:0}})
const renderedGraph=shallowRef(emptyDisplay())
const collapsed=ref(false)
const expandedLabels=ref({})
const expandedGroups=computed(()=>Object.keys(expansionCounts.value).filter(id=>expansionCounts.value[id]>0).map(id=>({id,label:expandedLabels.value[id]||'节点组'})))
const spaceLayout=shallowRef(null),spaceBusy=ref(false),spaceReady=ref(false)
const semanticView=computed(()=>props.dimension==='3d'&&['galaxy','landscape'].includes(props.visualMode))
const activeGraph=computed(()=>renderedGraph.value)
// LOD limits glyphs, not the density sample population. Permission/source filters
// have already scoped props.graph; hidden budget representatives must not erase peaks.
const visibleSemanticSpace=computed(()=>semanticView.value?scopedSemanticSpace(props.semanticSpace,props.graph.nodes):props.semanticSpace)
const semanticRepresentatives=computed(()=>semanticView.value?(props.semanticSpace?.clusters||[]).flatMap(cluster=>(cluster.representativeChunkIds||[]).slice(0,2)):[])
const importance=computed(()=>network.value?computeGraphImportance(props.graph.nodes,props.graph.edges,network.value):{})
const renderNetwork=computed(()=>network.value&&projection.value?{...network.value,...projection.value,positions3d:spaceLayout.value?.positions||[],bounds3d:spaceLayout.value?.bounds}:null)
let spaceWorker,spaceRevision=0,lastSpaceKey=''
function calculateSpace(){
 if(disposed||loading.value||props.dimension!=='3d'||!network.value)return
 const value=activeGraph.value,key=requestId+':'+projectionKey(value)
 if(lastSpaceKey===key)return
 spaceWorker?.terminate();const revision=++spaceRevision;spaceBusy.value=true;lastSpaceKey=key
 spaceWorker=new Worker(new URL('./graphLayout3D.worker.js',import.meta.url),{type:'module'})
 spaceWorker.onmessage=({data})=>{
  if(disposed||revision!==spaceRevision)return
  spaceWorker?.terminate();spaceWorker=null;spaceBusy.value=false
  if(data.error){lastSpaceKey='';error.value='三维布局计算失败，可重试。';return}
  spaceLayout.value=data.result;spaceReady.value=true;afterProjection()
 }
 spaceWorker.onerror=()=>{if(revision===spaceRevision){spaceWorker?.terminate();spaceWorker=null;spaceBusy.value=false;lastSpaceKey='';error.value='三维布局计算失败，可重试。'}}
 spaceWorker.postMessage({requestId:revision,nodes:value.nodes.map(({id,type,label,communityId})=>({id,type,label,communityId})),edges:value.edges.map(({from,to,label,weight,count,aggregationOnly})=>({from,to,label,weight,count,aggregationOnly})),
  options:{previous:spaceLayout.value?.positions,communities:network.value.communities,membership:network.value.membership,width:host.value?.clientWidth||900,height:host.value?.clientHeight||600}})
}
watch([activeGraph,network,()=>props.dimension],()=>{if(props.dimension==='2d'){spaceWorker?.terminate();spaceWorker=null;spaceRevision++;spaceBusy.value=false;lastSpaceKey=''}else calculateSpace()},{flush:'post'})
let worker,projectionWorker,projectionTimer,requestId=0,projectionId=0,disposed=false
let lastProjectionKey='',pendingProjectionKey='',pendingFocus='',resetProjection=false,resetCamera=false
const lodZoom=computed(()=>scale.value<0.65?0.5:scale.value<0.85?0.75:scale.value<1.35?1:scale.value<1.6?1.4:2)
const addedPriority=computed(()=>incrementalPriorityIds(props.graph.nodes,props.newNodeIds,importance.value,semanticView.value?'rag':props.mode))
const display=computed(()=>network.value ? {...buildSemanticGraphLod(props.graph.nodes,props.graph.edges,network.value,
 {mode:semanticView.value?'rag':props.mode,zoom:semanticView.value?Math.max(1.6,lodZoom.value):lodZoom.value,overview:collapsed.value,depth:props.depth,
  selected:props.selected,pinned:[...props.pins,...addedPriority.value,...semanticRepresentatives.value],expansionCounts:expansionCounts.value,path:props.path,
  searchHits:props.searchHits,retrievalHits:props.trace.nodeIds||[],importance:importance.value,
  width:host.value?.clientWidth||900,height:host.value?.clientHeight||600}),newNodeIds:props.newNodeIds} : emptyDisplay())
watch([renderedGraph,semanticView,()=>props.semanticSpace,()=>props.graph],([value,semantic])=>{
 const ids=new Set(props.graph.nodes.map(node=>node.id)),points=(props.semanticSpace?.points||[]).filter(point=>ids.has(point.id))
 const shown=new Set(value.nodes.map(node=>node.id)),visiblePoints=points.filter(point=>shown.has(point.id)).length
 emit('display',semantic?{kind:'semantic',nodes:visiblePoints,total:points.length,edges:0,hidden:props.graph.nodes.length-visiblePoints,communities:props.semanticSpace?.clusters?.length||0}:
  {nodes:value.nodes.length,edges:value.edges.length,hidden:value.hiddenCounts.nodes,communities:network.value?.communities?.length||0,budget:value.diagnostics})
},{immediate:true})

function projectionKey(value){
 return JSON.stringify([value.nodes.map(({id,type})=>[id,type]),value.edges.map(({from,to,label,weight,count,aggregationOnly})=>[from,to,label,weight,count,aggregationOnly])])
}
function stopProjection(){
 clearTimeout(projectionTimer);projectionWorker?.terminate();projectionWorker=null;projectionId++;pendingProjectionKey=''
}
async function afterProjection(){
 await nextTick()
 if(disposed)return
 if(resetCamera&&!spaceBusy.value){renderer.value?.reset();resetCamera=false}
 if(pendingFocus&&!spaceBusy.value&&activeGraph.value.nodes.some(node=>node.id===pendingFocus)){
  renderer.value?.focus(pendingFocus);pendingFocus=''
 }
}
function project(){
 if(disposed||loading.value||!network.value)return
 const value=display.value,key=projectionKey(value)
 if(!resetProjection&&key===lastProjectionKey){
  if(pendingProjectionKey){stopProjection();projecting.value=false}
  renderedGraph.value=value;afterProjection();return
 }
 if(!resetProjection&&key===pendingProjectionKey)return
 stopProjection();pendingProjectionKey=key;projecting.value=true
 const revision=projectionId,previous=resetProjection?undefined:projection.value?.positions
 resetProjection=false
 projectionTimer=setTimeout(()=>{
  if(disposed||revision!==projectionId)return
  projectionWorker=new Worker(new URL('./graphLayout.worker.js',import.meta.url),{type:'module'})
  projectionWorker.onmessage=({data})=>{
   if(disposed||revision!==projectionId)return
   projecting.value=false;projectionWorker?.terminate();projectionWorker=null;pendingProjectionKey=''
   if(data.error){error.value='图谱视图布局失败，可重试。';return}
   projection.value=data.result;lastProjectionKey=key
   // Keep current evidence objects if progress changed without topology changes.
   renderedGraph.value=projectionKey(display.value)===key?display.value:value
   afterProjection()
  }
  projectionWorker.onerror=()=>{
   if(disposed||revision!==projectionId)return
   projecting.value=false;error.value='图谱视图布局失败，可重试。';projectionWorker?.terminate();projectionWorker=null;pendingProjectionKey=''
  }
  projectionWorker.postMessage({kind:'projection',requestId:revision,
   nodes:value.nodes.map(({id,type,label,communityId})=>({id,type,label,communityId:communityId||network.value.membership[id]})),
   edges:value.edges.map(({from,to,label,weight,count,aggregationOnly})=>({from,to,label,weight,count,aggregationOnly})),
   options:{width:host.value?.clientWidth||900,height:host.value?.clientHeight||600,previous,membership:network.value.membership,communities:network.value.communities,importance:importance.value}})
 },45)
}
watch(display,project,{flush:'post'})
async function calculate(){
 spaceWorker?.terminate();spaceWorker=null;spaceRevision++;spaceBusy.value=false;lastSpaceKey=''
 const id=++requestId;worker?.terminate();stopProjection();projecting.value=false;error.value='';loading.value=true
 await nextTick();if(disposed||id!==requestId)return
 worker=new Worker(new URL('./graphLayout.worker.js',import.meta.url),{type:'module'})
 worker.onmessage=({data})=>{
  if(disposed||id!==requestId)return
  loading.value=false
  if(data.error){error.value='图谱布局计算失败，可重试。';worker?.terminate();worker=null;return}
  network.value=data.result
  worker?.terminate();worker=null;nextTick(project)
 }
 worker.onerror=()=>{if(id===requestId){loading.value=false;error.value='图谱布局计算失败，可重试。';worker?.terminate();worker=null}}
 worker.postMessage({kind:'metadata',requestId:id,nodes:props.graph.nodes.map(({id,type,label,entityKind,evidence})=>({id,type,label,entityKind,
  evidence:['entity','concept'].includes(type)?evidence?.map(({text,quote})=>({text,quote})):undefined})),edges:props.graph.edges.map(({from,to,label,weight})=>({from,to,label,weight})),
 options:{width:host.value?.clientWidth||900,height:host.value?.clientHeight||600,previous:network.value?.positions}})
}
watch(()=>props.graph,calculate,{immediate:true})
function choose(id){
 if(!id){pendingFocus='';emit('select','');reset();return}
 const node=activeGraph.value.nodes.find(n=>n.id===id)
 if(node?.type==='community'){
  pendingFocus=(node.memberIds||node.members||[])[0]||''
  collapsed.value=false
  expandedLabels.value={...expandedLabels.value,[node.id]:(node.label||'节点组').replace(/\s*\+\d+\s*$/,'')}
  expansionCounts.value={...expansionCounts.value,[node.id]:(expansionCounts.value[node.id]||0)+16};return
 }
 emit('select',id)
 pendingFocus=id
 nextTick(()=>{if(!projecting.value)afterProjection()})
}
async function focus(id){
 pendingFocus=id
 await nextTick();if(!projecting.value)afterProjection()
}
function zoom(factor){renderer.value?.zoom(factor)}
function foldGroup(id){const next={...expansionCounts.value};delete next[id];pendingFocus='';expansionCounts.value=next}
function reset(){collapsed.value=false;expansionCounts.value={};expandedLabels.value={};resetProjection=true;resetCamera=true;scale.value=1;emit('zoom',1);spaceLayout.value=null;lastSpaceKey='';nextTick(()=>{project();calculateSpace()})}
function collapse(){pendingFocus='';emit('select','');reset();collapsed.value=true}
function zoomed(value){scale.value=value;emit('zoom',value)}
watch(()=>props.dimension,()=>{spaceReady.value=false;scale.value=1;emit('zoom',1);nextTick(()=>renderer.value?.reset())},{flush:'sync'})
defineExpose({focus,zoom,reset,collapse,stats:()=>renderer.value?.stats?.(),displayStats:()=>({nodes:activeGraph.value.nodes.map(n=>({id:n.id,type:n.type,count:n.count,memberIds:n.memberIds})),edges:activeGraph.value.edges.map(e=>({from:e.from,to:e.to,aggregationOnly:e.aggregationOnly})),budget:activeGraph.value.diagnostics,expansionCounts:expansionCounts.value})})
onBeforeUnmount(()=>{disposed=true;requestId++;worker?.terminate();stopProjection();spaceRevision++;spaceWorker?.terminate()})
</script>
<template>
 <div ref="host" class="kg-viewport" :aria-busy="loading||projecting||spaceBusy" :data-total-nodes="graph.nodes.length" :data-visible-nodes="semanticView?activeGraph.nodes.filter(node=>visibleSemanticSpace?.points.some(point=>point.id===node.id)).length:activeGraph.nodes.length" :data-community-count="network?.communities.length||0">
  <component :is="dimension==='3d'?KnowledgeGraph3D:KnowledgeGraph2D" v-if="renderNetwork && (dimension!=='3d'||spaceReady)" ref="renderer" :graph="activeGraph" :network="renderNetwork" :layout="layout" :selected="selected" :depth="depth" :path="path" :trace="trace" :visible="visible" :visual-mode="visualMode" :semantic-space="visibleSemanticSpace" @select="choose" @zoom="zoomed" @unsupported="$emit('dimension','2d')"/>
  <span v-if="loading||projecting||spaceBusy" class="layout-busy" role="status" aria-label="正在计算图谱布局"></span>
  <div v-if="expandedGroups.length" class="expanded-groups" role="group" aria-label="已展开的节点组">
   <button v-for="group in expandedGroups" :key="group.id" :aria-label="'收起 '+group.label" :title="'收起 '+group.label" @click.stop="foldGroup(group.id)">{{group.label}} <span aria-hidden="true">×</span></button>
  </div>
  <button v-if="error" class="layout-error" @click="calculate">{{error}}</button>
 </div>
</template>
<style scoped>
.kg-viewport{position:absolute;inset:0;overflow:hidden}.layout-busy{position:absolute;right:16px;bottom:16px;width:18px;height:18px;border:2px solid #dce7f6;border-top-color:#6e97c6;border-radius:50%;animation:layout-turn 1s linear infinite;pointer-events:none}.layout-error{position:absolute;bottom:16px;left:16px;background:white;color:#59677a;border:1px solid #dce4ed;padding:7px 12px;cursor:pointer}
.expanded-groups{position:absolute;left:12px;bottom:12px;display:flex;flex-wrap:wrap;gap:5px;max-width:75%;max-height:70px;overflow:auto}.expanded-groups button{max-width:180px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;border:1px solid #d8e3ee;background:#fffffff0;color:#526981;font:inherit;font-size:11px;padding:4px 8px;border-radius:5px;cursor:pointer}.expanded-groups button span{margin-left:6px}.expanded-groups button:hover{background:#edf4fa}
@keyframes layout-turn{to{transform:rotate(360deg)}}@media(prefers-reduced-motion:reduce){.layout-busy{animation:none}}
</style>
