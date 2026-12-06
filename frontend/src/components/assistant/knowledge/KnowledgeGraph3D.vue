<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { KnowledgeSpaceScene } from './space/scene.js'
import KnowledgeTerrainLegend from './KnowledgeTerrainLegend.vue'
const props=defineProps({graph:{type:Object,default:()=>({nodes:[],edges:[]})},network:Object,layout:String,
  visualMode:{type:String,default:'graph3d'},semanticSpace:Object,selected:String,depth:Number,path:Array,trace:Object,
  visible:{type:Boolean,default:true}})
const emit=defineEmits(['select','zoom','unsupported'])
const host=ref(null),labels=ref(null),failed=ref(false),tooltip=ref(null)
let space,motion
const semantic=computed(()=>['galaxy','landscape'].includes(props.visualMode))
const notice=computed(()=>{
  if(!semantic.value)return ''
  if(!props.semanticSpace?.points?.length)return '当前范围暂无可核验的向量投影'
  const ids=new Set(props.graph.nodes.map(node=>node.id))
  if(!props.semanticSpace.points.some(point=>ids.has(point.id)))return '投影版本与当前知识范围不匹配'
  if(props.visualMode==='landscape'&&!props.semanticSpace.landscape)return '当前投影未提供知识密度曲面'
  return ''
})
function dataset(){return {graph:props.graph,network:props.network,semanticSpace:props.semanticSpace,visualMode:props.visualMode,
  selected:props.selected,depth:props.depth,path:props.path,trace:props.trace}}
function focus(id){space?.focus(id)}
function reset(){tooltip.value=null;space?.reset()}
function zoom(factor){space?.zoom(factor)}
function stats(){return space?.stats()||{nodes:0,mode:props.visualMode}}
defineExpose({focus,zoom,reset,stats})
function motionChange(){space?.setInteraction({});space?.schedule()}
onMounted(()=>{
  motion=window.matchMedia('(prefers-reduced-motion: reduce)');motion.addEventListener?.('change',motionChange)
  try{
    space=new KnowledgeSpaceScene(host.value,labels.value,{onSelect:(id,options)=>emit('select',id,options),onZoom:value=>emit('zoom',value),
      onHover:value=>{tooltip.value=value},onUnsupported:()=>{failed.value=true;emit('unsupported')},reduced:()=>motion.matches})
    space.setVisible(props.visible);space.setData(dataset())
  }catch(error){space?.dispose();space=null;failed.value=true;emit('unsupported')}
})
watch([()=>props.graph,()=>props.network,()=>props.semanticSpace,()=>props.visualMode],()=>{tooltip.value=null;space?.setData(dataset())},{flush:'post'})
watch([()=>props.selected,()=>props.depth,()=>props.path,()=>props.trace],()=>space?.setInteraction({selected:props.selected,depth:props.depth,path:props.path,trace:props.trace}),{flush:'post'})
watch(()=>props.visible,value=>space?.setVisible(value))
onBeforeUnmount(()=>{motion?.removeEventListener?.('change',motionChange);space?.dispose();space=null})
</script>
<template>
  <div ref="host" class="kg-three" :data-node-count="graph.nodes.length" :data-visual-mode="visualMode" role="img" aria-label="三维知识空间，拖动旋转，右键平移，滚轮缩放，点击节点查看来源">
    <canvas ref="labels" class="kg-labels" aria-hidden="true"/>
    <KnowledgeTerrainLegend v-if="visualMode==='landscape' && semanticSpace?.landscape" :space="semanticSpace"
      @select-chunk="id => { emit('select', id); focus(id) }" />
    <div v-if="tooltip" class="space-tooltip" :style="{left:Math.min(tooltip.x+14,(host?.clientWidth||800)-260)+'px',top:Math.max(12,tooltip.y-48)+'px'}">
      <strong>{{ tooltip.node.label || tooltip.node.title }}</strong>
      <span v-if="tooltip.node.type==='chunk'">知识片段 · 点击查看原文</span>
      <span v-else-if="tooltip.node.type==='community'">{{tooltip.node.count}} 个折叠节点 · 点击分批展开</span>
      <span v-else-if="tooltip.node.type==='document'">来源文档 · 点击查看详情</span>
    </div>
    <span v-if="failed" class="space-notice">当前设备暂不支持 WebGL，已返回二维视图。</span>
    <span v-else-if="notice" class="space-notice">{{ notice }}</span>
  </div>
</template>
<style scoped>
.kg-three{position:absolute;inset:0;cursor:grab;touch-action:none;background:#fafcfe;overflow:hidden}.kg-labels{position:absolute;inset:0;width:100%;height:100%;pointer-events:none}.space-tooltip{position:absolute;max-width:246px;pointer-events:none;padding:10px 13px;background:rgba(255,255,255,.94);border:1px solid #dbe7ef;border-radius:10px;box-shadow:0 8px 26px #385f8914;backdrop-filter:blur(12px);z-index:4}.space-tooltip strong{display:block;font-size:12px;line-height:1.6;font-weight:550;color:#314e69;max-height:58px;overflow:hidden}.space-tooltip span{display:block;font-size:10px;color:#8295a6;margin-top:3px}.space-notice{position:absolute;left:50%;top:48%;transform:translate(-50%,-50%);font-size:13px;color:#8495a5;background:#ffffffd9;border:1px solid #e5edf3;border-radius:12px;padding:14px 20px;white-space:nowrap;pointer-events:none}
</style>
