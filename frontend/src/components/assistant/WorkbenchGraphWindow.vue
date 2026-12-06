<script setup>
import { computed, defineAsyncComponent, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { Expand, Minimize, X, Workflow } from 'lucide-vue-next'
import KnowledgeStudioHeader from './knowledge/KnowledgeStudioHeader.vue'
import { canOpenNeo4j } from './knowledge/neo4jGuide.js'
import './knowledge/knowledge-studio.css'
const WorkflowStudio = defineAsyncComponent(() => import('./workflow/WorkflowStudio.vue'))
const KnowledgeStudio = defineAsyncComponent(() => import('./knowledge/KnowledgeStudio.vue'))
const IngestionWorkspace = defineAsyncComponent(() => import('./knowledge/ingestion/KnowledgeIngestionWorkspace.vue'))
const Neo4jWorkspace = defineAsyncComponent(() => import('./knowledge/Neo4jWorkspace.vue'))
const props = defineProps({ mode: String, message: Object, token: String, canIngest: Boolean, roleCode:String, nodeId:String })
const emit = defineEmits(['close'])
const dialog = ref(null)
const maximized = ref(false), immersive = ref(false)
let priorOverflow, priorFocus
let backgroundElements=[]
const tab = ref('graph')
const publication = ref([]), invalidation = ref([]), focusRequest = ref(null)
let graphEventSerial = 0
const uploadOpened = ref(false)
const neo4jOpened = ref(false)
const isWorkflow = computed(() => props.mode === 'workflow')
const canInspectNeo4j = computed(() => !!props.token && canOpenNeo4j(props.roleCode, window.location.hostname))
function changeTab(value) {
  if (value === 'upload') { openUpload(); return }
  tab.value = value === 'neo4j' && canInspectNeo4j.value ? 'neo4j' : 'graph'
  if (tab.value === 'neo4j') neo4jOpened.value = true
}
function openUpload() { uploadOpened.value = true; tab.value = 'upload' }
function showGraph(id, chunkId = '') {
  focusRequest.value = {jobId:id,chunkId,serial:++graphEventSerial}
  tab.value = 'graph'
}
onMounted(() => {
  priorFocus=document.activeElement
  if(isWorkflow.value)dialog.value.showModal()
  else {
    priorOverflow=document.body.style.overflow;document.body.style.overflow='hidden'
    backgroundElements=[...document.body.children].filter(element=>element!==dialog.value&&!element.contains(dialog.value)).map(element=>[element,element.inert])
    backgroundElements.forEach(([element])=>{element.inert=true});dialog.value.focus()
  }
})
onBeforeUnmount(() => {if(isWorkflow.value)dialog.value?.close();else {document.body.style.overflow=priorOverflow||'';backgroundElements.forEach(([element,inert])=>{element.inert=inert})}priorFocus?.focus?.()})
watch(() => props.token, () => emit('close'))
watch(canInspectNeo4j, allowed => { if (!allowed && tab.value === 'neo4j') tab.value = 'graph' })
watch(() => props.canIngest, allowed => { if (!allowed) { tab.value = 'graph'; uploadOpened.value = false; publication.value = []; invalidation.value = []; focusRequest.value = null } })
</script>
<template>
  <Teleport to="body"><component :is="isWorkflow?'dialog':'section'" ref="dialog" tabindex="-1" role="dialog" aria-modal="true" class="graph-studio" :class="{maximized,immersive,'ks-workspace':!isWorkflow}" :aria-label="isWorkflow ? 'Dify 工作流' : '联合知识图'" @cancel.prevent="emit('close')" @keydown.esc="immersive?immersive=false:emit('close')">
    <KnowledgeStudioHeader v-if="!isWorkflow" v-show="!immersive" :tab="tab" :can-ingest="canIngest" :can-inspect-neo4j="canInspectNeo4j" :maximized="immersive"
      @view="changeTab" @maximize="immersive=!immersive" @close="emit('close')"/>
    <header v-else class="studio-top">
      <span class="studio-glyph"><Workflow/></span>
      <h2>Dify 工作流</h2>
      <span class="studio-source">仓库 DSL</span>
      <div class="studio-actions"><button :aria-label="maximized?'退出全屏':'全屏查看'" :title="maximized?'退出全屏':'全屏查看'" @click="maximized=!maximized"><Minimize v-if="maximized"/><Expand v-else/></button>
      <button aria-label="关闭窗口" title="关闭窗口" @click="emit('close')"><X/></button></div>
    </header>
    <div v-if="isWorkflow" class="studio-pane"><WorkflowStudio :message="message"/></div>
    <template v-else>
      <div v-show="tab==='graph'" class="studio-pane"><KnowledgeStudio :message="message" :token="token" :immersive="immersive" :can-ingest="canIngest" :publication="publication" :invalidation="invalidation" :focus-request="focusRequest" :node-id="props.nodeId" :visible="tab==='graph'"/></div>
      <div v-if="canIngest && uploadOpened" v-show="tab==='upload'" class="studio-pane"><IngestionWorkspace :token="token" :can-ingest="canIngest" :visible="tab==='upload'" @graph="showGraph" @published="publication=[...publication,{...$event,serial:++graphEventSerial}]" @invalidated="invalidation=[...invalidation,{...$event,serial:++graphEventSerial}]"/></div>
      <div v-if="canInspectNeo4j && neo4jOpened" v-show="tab==='neo4j'" class="studio-pane"><Neo4jWorkspace :token="token" :visible="tab==='neo4j'" :publication="publication" :invalidation="invalidation"/></div>
    </template>
    <div v-if="immersive&&!isWorkflow" class="immersive-exit"><button aria-label="退出图谱沉浸模式" title="退出图谱沉浸模式" @click="immersive=false"><Minimize/></button><button aria-label="关闭知识工作台" title="关闭知识工作台" @click="emit('close')"><X/></button></div>
  </component></Teleport>
</template>
<style scoped>
.graph-studio{position:fixed;inset:0;margin:auto;box-sizing:border-box;width:calc(100vw - 42px);max-width:1900px;height:calc(100dvh - 42px);max-height:none;padding:0;overflow:hidden;border:1px solid #d7dde5;border-radius:16px;color:#242c38;background:white;font:14px/1.5 var(--aw-font-sans,system-ui);box-shadow:0 22px 85px #13253a26}
.graph-studio[open]{display:flex;flex-direction:column}.graph-studio::backdrop{background:#19253759}.graph-studio.maximized{width:100vw;max-width:none;height:100dvh;border-radius:0;border:0}
.studio-top{display:flex;align-items:center;gap:12px;height:57px;flex:none;padding:0 18px;border-bottom:1px solid #e1e6ec;background:white}
.studio-top h2{margin:0;font-size:16px;font-weight:550;letter-spacing:0}.studio-glyph{width:32px;height:32px;display:grid;place-items:center;background:#eef2fc;border-radius:9px;color:#4b5f98}.studio-top svg{width:17px;height:17px}
.studio-source{font-size:12px;color:#657186;border-left:1px solid #dce1e8;padding-left:12px}.studio-tabs,.studio-actions{display:flex;gap:4px}.studio-tabs{margin-left:13px;border-left:1px solid #e1e6ec;padding-left:16px}.studio-actions{margin-left:auto}
.studio-top button{background:transparent;color:#546075;border:0;border-radius:7px;padding:7px;display:inline-flex;align-items:center;justify-content:center;gap:6px;font:inherit;font-size:13px;cursor:pointer}.studio-tabs button{padding:6px 11px}.studio-top button:hover{background:#f4f6f8}.studio-top button[aria-pressed=true]{color:#414d7c;background:#edf0f8;font-weight:500}
.studio-pane{flex:1;display:flex;min-width:0;min-height:0;position:relative;overflow:hidden}
@media(max-width:760px){.graph-studio{width:100vw;height:100dvh;border:0;border-radius:0}.studio-top{gap:6px;padding:0 8px}.studio-tabs{margin:0;padding-left:5px}.studio-tabs button{padding:5px}.studio-glyph{display:none}}
.graph-studio.ks-workspace{border:1px solid var(--ks-border);border-radius:9px;color:var(--ks-text);font:400 14px/1.55 var(--ks-font);box-shadow:0 12px 40px #14254226;background:var(--ks-surface)}
.graph-studio.ks-workspace.maximized{border:0;border-radius:0}
@media(max-width:760px){.graph-studio.ks-workspace{border-radius:0;border:0}}
</style>

<style scoped>
.graph-studio.ks-workspace{display:flex;flex-direction:column;position:fixed;inset:0;width:100vw;height:100dvh;max-width:none;max-height:none;margin:0;padding:0;border:0;border-radius:0;box-shadow:none;z-index:3000;outline:none}
.immersive-exit{position:absolute;right:18px;top:16px;z-index:20;display:flex;gap:6px}
.immersive-exit button{display:grid;place-items:center;background:#fff;border:1px solid #cbd8e8;color:#24466e;border-radius:6px;width:36px;height:36px;cursor:pointer}.immersive-exit svg{width:18px;height:18px}
</style>
