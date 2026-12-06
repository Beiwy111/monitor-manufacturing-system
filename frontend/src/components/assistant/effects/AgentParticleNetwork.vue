<script setup>
import { computed, ref, watch, onMounted, onBeforeUnmount, useId } from 'vue'
import { observedNetwork } from '@/utils/workbenchVisualState'
import { agentStateText } from '@/utils/agentInspector'
import AgentAvatar from '../AgentAvatar.vue'
const props=defineProps({model:{type:Object,required:true},runKey:{type:String,default:''}})
const host=ref(null),visible=ref(false),foreground=ref(true),reduced=ref(false),flashes=ref(new Set())
const unique=useId().replaceAll(':',''),network=computed(()=>observedNetwork(props.model))
const motion=computed(()=>props.model.live&&visible.value&&foreground.value&&!reduced.value)
const nodes=computed(()=>{
  const list=network.value.nodes,others=list.filter(n=>n.agentId!=='SUP')
  return list.map(n=>{
    const angle=others.indexOf(n)/Math.max(1,others.length)*Math.PI*2-Math.PI/2
    return {...n,x:n.agentId==='SUP'||list.length===1?150:150+Math.cos(angle)*102,
      y:n.agentId==='SUP'||list.length===1?105:105+Math.sin(angle)*75}
  })
})
const edges=computed(()=>network.value.edges.map(edge=>{
  const a=nodes.value.find(n=>n.agentId===edge.from),b=nodes.value.find(n=>n.agentId===edge.to)
  const dx=b.x-a.x,dy=b.y-a.y,l=Math.hypot(dx,dy),ux=dx/l,uy=dy/l
  return {...edge,path:`M${a.x+ux*19},${a.y+uy*19} Q${(a.x+b.x)/2-dy*.09},${(a.y+b.y)/2+dx*.09} ${b.x-ux*23},${b.y-uy*23}`,
    active:edge.kind!=='return'&&b.active,returned:edge.to==='SUP'}
}))
let observer,media,timer
watch(()=>({run:props.runKey,edges:network.value.edges.map(e=>`${e.key}:${e.sequence}`)}),(next,prev)=>{
  clearTimeout(timer);flashes.value=new Set()
  // Existing history never replays an imagined return. Only newly received handoffs pulse.
  if(!props.model.live||!prev||next.run!==prev.run)return
  flashes.value=new Set(next.edges.filter(k=>!prev.edges.includes(k)))
  timer=setTimeout(()=>{flashes.value=new Set()},1200)
})
function visibility(){foreground.value=!document.hidden}
function preference(){reduced.value=media.matches}
onMounted(()=>{
  media=matchMedia('(prefers-reduced-motion: reduce)');preference();media.addEventListener('change',preference)
  observer=new IntersectionObserver(([entry])=>{visible.value=entry.isIntersecting});observer.observe(host.value)
  visibility();document.addEventListener('visibilitychange',visibility)
})
onBeforeUnmount(()=>{clearTimeout(timer);observer?.disconnect();media?.removeEventListener('change',preference);document.removeEventListener('visibilitychange',visibility)})
</script>
<template>
  <div ref="host" class="agent-network" :class="{paused:!motion}" :hidden="!nodes.length" aria-label="已观测到的 Agent 协作网络">
    <svg viewBox="0 0 300 220" role="img" aria-label="实际 Agent 调用及信息交接方向">
      <defs><marker :id="unique+'arrow'" viewBox="0 0 8 8" refX="7" refY="4" markerWidth="5" markerHeight="5" orient="auto-start-reverse"><path d="M0 0L8 4L0 8" fill="none" stroke="#7b96c8" /></marker></defs>
      <ellipse class="orbit" cx="150" cy="105" rx="103" ry="76" />
      <ellipse class="orbit inner" cx="150" cy="105" rx="52" ry="36" />
      <g v-for="edge in edges" :key="edge.key" :data-from="edge.from" :data-to="edge.to">
        <title>{{ edge.kind==='dispatch'?'已观测任务启动':edge.kind==='return'?'已收到角色结果':'已观测证据交接' }}</title>
        <path class="connection" :d="edge.path" :marker-end="`url(#${unique}arrow)`" />
        <path v-if="edge.active || flashes.has(`${edge.key}:${edge.sequence}`)" class="flow" :class="{returned:edge.returned}" :d="edge.path" />
      </g>
      <g v-for="node in nodes" :key="node.agentId" :transform="`translate(${node.x} ${node.y})`" :data-node="node.agentId" :data-state="node.status" :class="{active:node.active}">
        <title>{{ node.name }} · {{ agentStateText(node.status) }}</title>
        <circle class="node-glow" r="25" />
        <circle v-if="node.active" class="ripple" r="20" />
        <circle v-if="node.toolActive" class="tool-orbit" r="22" />
        <foreignObject x="-16" y="-16" width="32" height="32"><AgentAvatar :agent-id="node.agentId" /></foreignObject>
        <circle class="status-dot" cx="14" cy="12" r="3.5" :class="node.status.toLowerCase()" />
        <text y="31" text-anchor="middle">{{ node.agentId==='SUP'?'Supervisor':node.name.replace(' Agent','') }}</text>
      </g>
    </svg>
  </div>
</template>
<style scoped>
.agent-network{position:relative;overflow:hidden;margin:0 0 14px;background:radial-gradient(ellipse at 50% 45%,#eaf1ffb3,transparent 68%);border-bottom:1px solid var(--aw-border)}
.agent-network[hidden]{display:none}.agent-network svg{display:block;width:100%;height:220px;overflow:visible}
.orbit{fill:none;stroke:#cbd9f0;stroke-width:.7;stroke-dasharray:2 7;opacity:.55}.inner{stroke-dasharray:1 5;opacity:.35}
.connection{fill:none;stroke:#b2c5e6;stroke-width:1}.flow{fill:none;stroke:#4b82f5;stroke-width:2;stroke-dasharray:4 12;filter:drop-shadow(0 0 3px #74a5ff);animation:agent-transfer 1.3s linear infinite}.returned{stroke:#39a6a0;animation-duration:1s}
.node-glow{fill:#fff;stroke:#dce6f8;stroke-width:1}.active .node-glow{fill:#edf4ff;filter:drop-shadow(0 0 7px #75a7ff77)}
.ripple{fill:none;stroke:#679bfb;opacity:.5;animation:network-ripple 2s ease-out infinite;transform-box:fill-box;transform-origin:center}
.tool-orbit{fill:none;stroke:#4c83ed;stroke-width:1.4;stroke-dasharray:25 18;animation:tool-turn 3s linear infinite;transform-origin:0 0}
text{fill:var(--aw-muted);font:400 10px var(--aw-font-sans)}.status-dot{fill:#a5b4c9;stroke:#fff;stroke-width:1.4}.running{fill:#4d83ed}.completed{fill:#36968a}.failed,.interrupted{fill:#ca6d57}
.paused *{animation-play-state:paused!important}.paused .flow{display:none}
@keyframes agent-transfer{to{stroke-dashoffset:-64}}@keyframes network-ripple{to{transform:scale(1.55);opacity:0}}@keyframes tool-turn{to{transform:rotate(360deg)}}
@media(prefers-reduced-motion:reduce){*{animation:none!important}.flow,.ripple{display:none}}
</style>
