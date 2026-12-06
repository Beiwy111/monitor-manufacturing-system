<script setup>
import { ref, onMounted, onBeforeUnmount } from 'vue'
const props=defineProps({kind:{type:String,default:'core'},state:{type:String,default:'idle'}})
const canvas=ref(null),ready=ref(false)
let handle,disposed=false,generation=0,media,area
async function activate(){
  const version=++generation;handle?.dispose();handle=null;ready.value=false
  if(media.matches || disposed)return
  try{
    const {attachVisual}=await import('./visualEngine')
    if(disposed || version!==generation)return
    handle=attachVisual(canvas.value,props.kind,()=>props.state,()=>{ready.value=true},()=>{ready.value=false})
  }catch{ready.value=false}
}
function pointer(event){
  if(!handle || !area || media.matches || event.pointerType==='touch')return
  const r=area.getBoundingClientRect()
  handle.pointer((event.clientX-r.left)/r.width*2-1,(event.clientY-r.top)/r.height*2-1)
}
function leave(){handle?.pointer(0,0)}
onMounted(()=>{
  media=matchMedia('(prefers-reduced-motion: reduce)');media.addEventListener('change',activate)
  area=canvas.value.closest('.chat-stage') || canvas.value.parentElement
  area.addEventListener('pointermove',pointer,{passive:true});area.addEventListener('pointerleave',leave)
  activate()
})
onBeforeUnmount(()=>{disposed=true;generation++;handle?.dispose();media?.removeEventListener('change',activate);area?.removeEventListener('pointermove',pointer);area?.removeEventListener('pointerleave',leave)})
</script>
<template>
  <span class="visual-surface" :class="[kind,{ready}]" :data-visual="kind" aria-hidden="true">
    <span class="visual-fallback"><slot /></span><canvas ref="canvas" />
  </span>
</template>
<style scoped>
.visual-surface{display:block;position:relative;width:100%;height:100%;pointer-events:none}
canvas,.visual-fallback{position:absolute;inset:0;width:100%;height:100%}
canvas{opacity:0;transition:opacity .5s ease}
.ready canvas{opacity:1}.ready .visual-fallback{opacity:0}
.visual-fallback{display:grid;place-items:center;transition:opacity .4s}
.aurora .visual-fallback{background:radial-gradient(ellipse at 20% 30%,#f5f9ff,transparent 60%),radial-gradient(ellipse at 85% 70%,#f9f7ff,transparent 60%)}
@media(prefers-reduced-motion:reduce){canvas{display:none}.visual-fallback{transition:none}}
</style>
