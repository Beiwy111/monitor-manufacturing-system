<script setup>
import { computed, nextTick, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import { CircleAlert, FolderSearch, LoaderCircle, PanelRightOpen, Share2 } from 'lucide-vue-next'
import { filterGraph, neighbors, nodeTypes, shortestPath } from '@/utils/workbenchGraph'
import { downloadSource } from './ingestion/ingestionApi'
import { scopeGraphByDocument } from './scopeByDocument'
import { retrievalTrace, retrievalReceiptTrace } from './retrievalTrace'
import './knowledge-studio.css'
import { useKnowledgeDatasets } from './useKnowledgeDatasets'
import { useSemanticSpace } from './useSemanticSpace'
import DynamicKnowledgeGraphCanvas from './DynamicKnowledgeGraphCanvas.vue'
import GraphToolbar from './GraphToolbar.vue'
import GraphNodeDetailPanel from './GraphNodeDetailPanel.vue'
import KnowledgeDatasetSidebar from './KnowledgeDatasetSidebar.vue'

const props = defineProps({ immersive:Boolean, message:Object, token:String, canIngest:Boolean, jobId:String, chunkId:String, nodeId:String, publication:{type:Array,default:()=>[]}, invalidation:{type:Array,default:()=>[]}, focusRequest:Object, visible:{type:Boolean,default:true} })
const { source, jobId, query, jobs, graph, catalog, publicResult, documents, documentId, notice, loading, error, jobsError, lastQuery, search, chooseJob, listJobs, applyPublishedJob, invalidatePublishedJob } = useKnowledgeDatasets(props)
const mode = ref('hybrid'), nodeType = ref(''), file = ref(''), hidden = ref([]), layout = ref('spatial')
const selectedId = ref(''), pins = ref([]), depth = ref(1), zoom = ref(1)
const searchHits = ref([])
const newNodeIds = ref([]), publicationNotice = ref(null)
let publicationSerial = 0, publicationEpoch = 0, alive = true
const invalidatedJobs = new Map()
const dimension = ref('2d'), display = ref(null), canvasScope = ref(0), revokedGraph = shallowRef(null)
const visualMode = ref('graph3d')
const sidebar = ref(!window.matchMedia('(max-width:760px)').matches)
const detailsOpen = ref(!window.matchMedia('(max-width:1000px)').matches)
const canvas = ref(null), detail = ref(null)
const downloading = ref(false), downloadError = ref('')
let download
const scopedDocument = ref('')
const scopedGraph = computed(() => scopeGraphByDocument(graph.value, scopedDocument.value))
// LOD applies the display mode after preserving real provenance connections.
const filtered = computed(() => filterGraph(scopedGraph.value, { mode:'hybrid', type:nodeType.value, file:file.value, hidden:hidden.value }))
const destination = ref('')
const path = computed(() => destination.value && selectedId.value ? shortestPath(filtered.value,selectedId.value,destination.value) : [])
const drawn = ref(filtered.value)
const {space:semanticSpace,loading:spaceLoading,error:spaceError,refresh:refreshSpace}=useSemanticSpace(props,{source,jobId,catalog,graph,drawn,visualMode,dimension,mode,loading})
const selectedProjection=computed(()=>semanticSpace.value?.points.find(point=>point.id===selectedId.value))
const selectedCluster=computed(()=>semanticSpace.value?.clusters.find(cluster=>cluster.id===selectedProjection.value?.clusterId))
const selected = computed(() => drawn.value.nodes.find(n => n.id === selectedId.value))
const adjacent = computed(() => selected.value ? neighbors(drawn.value, selectedId.value) : [])
const pinned = computed(() => pins.value.map(id => drawn.value.nodes.find(node => node.id === id)).filter(Boolean))
const trace = computed(() => revokedGraph.value ? retrievalTrace(null) : source.value==='search' ? retrievalReceiptTrace(publicResult?.value,graph.value) : retrievalTrace(props.message, graph.value))
const legend = computed(() => [...new Set(drawn.value.nodes.map(node => node.type))])
const allJobs = computed(() => source.value === 'uploads' && !jobId.value && !lastQuery.value)
const scopeTitle = computed(() => ({ all:'全部可访问资料', catalog:'公开知识库', search:'公开检索结果', turn:'当前回答证据', uploads:'入库资料' })[source.value])
const scopeChunks = computed(() => scopedGraph.value.nodes.filter(node => node.type === 'chunk').length)
const emptyText = computed(() => {
  if (loading.value) return '正在读取知识节点…'
  if (error.value) return error.value
  if (graph.value.nodes.length) return '当前筛选没有匹配节点。'
  if (source.value === 'catalog') return '当前发布版本没有公开文档。'
  if (source.value === 'search' && !notice.value) return '输入关键词检索公开资料。'
  if (source.value === 'turn' && !notice.value) return '本轮回答没有可展示的公开知识证据。'
  if (allJobs.value) return '当前没有已完成入库的文件。'
  return notice.value || '检索没有匹配到知识节点。'
})
function resetFilters() { mode.value='hybrid'; nodeType.value=''; file.value=''; hidden.value=[] }
function toggleRelation(rel) { hidden.value = hidden.value.includes(rel) ? hidden.value.filter(r=>r!==rel) : [...hidden.value,rel] }
function togglePin(id) { pins.value = pins.value.includes(id) ? pins.value.filter(p=>p!==id) : [...pins.value,id] }
function select(id) {
  if (selectedId.value !== id) destination.value=''
  selectedId.value = id; downloadError.value = ''; detailsOpen.value = true
  if (window.matchMedia('(max-width:760px)').matches) sidebar.value = false
  nextTick(() => detail.value?.showDetail())
}
async function focus(id) {
  let index = filtered.value.nodes.findIndex(node => node.id===id)
  if (index === -1) {
    resetFilters()
    index = filtered.value.nodes.findIndex(node => node.id===id)
  }
  if (index === -1) return
  if(dimension.value==='3d' && ['galaxy','landscape'].includes(visualMode.value) && !semanticSpace.value?.points.some(point=>point.id===id)) visualMode.value='graph3d'
  select(id)
  await nextTick()
  canvas.value?.focus(id)
}
async function receivePublication(event) {
  if (!alive || !event?.jobId || !props.canIngest || (invalidatedJobs.get(event.jobId) || 0) >= event.serial) return
  const serial=++publicationSerial, credential=props.token
  try {
    const update=await applyPublishedJob(event)
    if(serial!==publicationSerial||credential!==props.token||!props.canIngest||!update)return
    publicationNotice.value=update
    newNodeIds.value=update.applied?update.nodeIds:[]
    detailsOpen.value=true
  } catch(e) {
    if(serial===publicationSerial&&credential===props.token) publicationNotice.value={...event,error:e.message||'新增知识暂未同步，请重试。'}
  }
}
async function locatePublication(request=publicationNotice.value) {
  if(!request?.jobId||!props.canIngest)return
  const credential=props.token, epoch=publicationEpoch
  if(!graph.value.nodes.some(n=>n.evidence?.some(hit=>hit.jobId===request.jobId))){
    source.value='all';query.value='';await nextTick();await search()
  }
  if(!alive||epoch!==publicationEpoch||credential!==props.token||!props.canIngest)return
  const candidates=graph.value.nodes.filter(n=>n.evidence?.some(hit=>hit.jobId===request.jobId))
  const target=request.chunkId?candidates.find(n=>n.type==='chunk'&&n.evidence.some(hit=>hit.chunkId===request.chunkId)):candidates.find(n=>n.type==='document')
  if(!target)return
  // This is an explicit navigation action; automatic publication never clears filters.
  scopedDocument.value='';resetFilters();await nextTick();await focus(target.id)
}
function dismissPublication(){publicationNotice.value=null;newNodeIds.value=[]}
let publicationCursor=0, invalidationCursor=0, publicationQueue=Promise.resolve()
watch(()=>props.publication,events=>{
  const credential=props.token, epoch=publicationEpoch
  for(const event of events.filter(event=>event.serial>publicationCursor)){
    publicationCursor=event.serial
    publicationQueue=publicationQueue.then(()=>{if(alive&&epoch===publicationEpoch&&credential===props.token&&props.canIngest)return receivePublication(event)})
  }
},{flush:'post',immediate:true})
watch(()=>props.focusRequest,request=>{if(request)locatePublication(request)},{flush:'post'})
watch(()=>props.invalidation,async events=>{
  for(const event of events.filter(event=>event.serial>invalidationCursor)){
    invalidationCursor=event.serial
    invalidatedJobs.set(event.jobId,event.serial)
    publicationSerial++;dismissPublication()
    await invalidatePublishedJob(event)
  }
},{flush:'post'})
watch([()=>props.token,()=>props.canIngest],()=>{publicationEpoch++;publicationSerial++;dismissPublication()},{flush:'sync'})
function toggleSidebar() {
  sidebar.value = !sidebar.value
  if (sidebar.value && window.matchMedia('(max-width:760px)').matches) detailsOpen.value=false
}
async function downloadFile(hit) {
  if (!props.canIngest || downloading.value) return
  const request = download = new AbortController()
  downloading.value=true; downloadError.value=''
  try { await downloadSource(props.token,hit.jobId,hit.filename,request.signal) }
  catch (e) { if (!request.signal.aborted) downloadError.value=e.message }
  finally { if (request === download) downloading.value=false }
}
watch([source,jobId,documentId,()=>props.token,()=>props.canIngest,()=>source.value==='turn'?props.message?.id:null], (scope,previousScope) => {
  if (scope[3]!==previousScope[3] || scope[4]!==previousScope[4]) revokedGraph.value=graph.value
  canvasScope.value++
  scopedDocument.value=''; selectedId.value=''; pins.value=[]; destination.value=''; searchHits.value=[]; resetFilters()
  drawn.value={nodes:[],edges:[]}; display.value=null; download?.abort(); downloadError.value=''
}, {flush:'sync'})
watch(()=>source.value==='turn' && !!(props.message?.evidenceInvalidated || props.message?.workflow?.invalidated),invalidated=>{
  if (!invalidated) return
  drawn.value={nodes:[],edges:[]}; display.value=null; selectedId.value=''; pins.value=[]; destination.value=''
  download?.abort(); downloadError.value=''
},{flush:'sync'})
watch([filtered,loading], ([value,busy]) => {
  // Filter resets must not republish the old identity's in-memory records.
  if (revokedGraph.value === graph.value) return
  revokedGraph.value=null
  // Loading temporarily clears dataset records. Keep the same scope's viewport
  // and inspect state until the refreshed graph has actually arrived.
  if (busy && !value.nodes.length) return
  drawn.value=value
  const ids=new Set(value.nodes.map(node=>node.id))
  if (!ids.has(selectedId.value)) selectedId.value=''
  pins.value=pins.value.filter(id=>ids.has(id))
  if (!ids.has(destination.value)) destination.value=''
})
// A document jump arrives before its asynchronous job details. Resolve only in the requested job.
const pendingChunk = ref(props.chunkId)
const pendingNode = ref(props.nodeId)
if(pendingNode.value){source.value='turn';dimension.value='3d';visualMode.value='retrieval'}
watch([graph,drawn],()=>{
 if(pendingNode.value && drawn.value.nodes.some(node=>node.id===pendingNode.value)){
  const id=pendingNode.value;pendingNode.value='';nextTick(()=>focus(id))
 }
},{flush:'post',immediate:true})
watch(graph, value => {
  if (source.value !== 'uploads' || jobId.value !== props.jobId || !pendingChunk.value) return
  const node = value.nodes.find(n => n.type === 'chunk' && n.evidence.some(hit =>
    hit.jobId === props.jobId && hit.chunkId === pendingChunk.value))
  if (node) { pendingChunk.value = ''; focus(node.id) }
}, { flush:'post' })
watch(scopedDocument, () => { resetFilters(); pins.value=[]; selectedId.value=''; destination.value='' })
watch(pins, ids => { if (!ids.includes(destination.value)) destination.value='' })
onBeforeUnmount(() => {alive=false;publicationEpoch++;publicationSerial++;download?.abort()})
watch(() => props.visible, value => {
  if (!value) return
  if (source.value === 'uploads' && props.canIngest) { listJobs(); search() }
  if (['catalog','all'].includes(source.value)) search()
})
</script>

<template>
  <div class="kg-studio" :class="{'kg-immersive':immersive}">
    <KnowledgeDatasetSidebar v-if="sidebar" v-show="!immersive" :source="source" :mode="mode" :query="query" :graph="graph" :type="nodeType" :file="file"
      :hidden="hidden" :loading="loading" :jobs="jobs" :job-id="jobId" :can-ingest="canIngest" @source="source=$event" @mode="mode=$event"
      :scoped-document="scopedDocument" @scoped-document="scopedDocument=$event" :documents="documents" :document-id="documentId" @document="documentId=$event"
      @query="query=$event" @search="search" @type="nodeType=$event" @file="file=$event" @relation="toggleRelation" @job="chooseJob"/>
    <main class="kg-center">
      <div v-show="!immersive" class="kg-scope" role="status"><strong>{{ scopeTitle }}</strong>
        <span v-if="source==='catalog' && catalog">全库 {{ catalog.counts.documents }} 份文档 · {{ catalog.counts.chunks }} 个片段<template v-if="!documentId"> · {{ graph.nodes.length }} 个节点</template></span>
        <span v-if="source==='all'">含公开库与授权入库资料 · {{ graph.nodes.filter(n => n.type==='document').length }} 份文档</span>
        <span v-if="graph.nodes.length && (source!=='catalog' || documentId)">{{ documentId && source==='catalog' ? '所选文档' : '当前范围' }} {{ scopeChunks }} 个片段 · {{ scopedGraph.nodes.length }} 个节点</span>
      </div>
      <GraphToolbar v-show="!immersive" :sidebar-open="sidebar" :key="source+jobId" :nodes="drawn.nodes" :layout="layout" :zoom="zoom" :dimension="dimension" :visual-mode="visualMode" @visual-mode="visualMode=$event" @sidebar="toggleSidebar"
        @layout="layout=$event" @dimension="dimension=$event" @collapse="canvas?.collapse()" @focus="focus" @search-hits="searchHits=$event" @zoom="canvas?.zoom($event)" @reset="select(''); canvas?.reset()"/>
      <div class="kg-field">
        <div v-if="immersive" class="immersive-tools" role="group" aria-label="沉浸图谱工具"><button :aria-pressed="dimension==='2d'" @click="dimension='2d'">2D</button><button :aria-pressed="dimension==='3d'" @click="dimension='3d'">3D</button><button @click="select('');canvas?.reset()">恢复全局</button><span>{{Math.round(zoom*100)}}%</span></div>
        <button v-if="!detailsOpen&&!immersive" class="open-detail" title="打开图谱详情" aria-label="打开图谱详情" @click="detailsOpen=true"><PanelRightOpen/></button>
        <DynamicKnowledgeGraphCanvas v-if="drawn.nodes.length" :key="canvasScope" ref="canvas" :graph="drawn" :layout="layout" :selected="selectedId" :depth="depth" :path="path" :pins="pins"
          :dimension="dimension" :visual-mode="visualMode" :semantic-space="semanticSpace" :mode="mode" :trace="trace" :search-hits="searchHits" :new-node-ids="newNodeIds" :visible="visible" @select="select" @zoom="zoom=$event" @display="display=$event" @dimension="dimension=$event"/>
        <div v-if="dimension==='3d' && ['galaxy','landscape'].includes(visualMode)" class="space-status" role="status">
          <template v-if="mode==='graph'">GraphRAG 实体没有片段向量坐标。请选择三维图谱查看实体关系，或选择 RAG 查看语义空间。</template>
          <template v-else-if="spaceLoading">正在读取真实向量并计算空间投影…</template>
          <template v-else-if="spaceError">{{spaceError}} <button @click="refreshSpace">重试</button></template>
          <template v-else-if="semanticSpace?.status==='MODEL_MISMATCH'">所选资料使用不同的向量模型，无法合并投影。请切换到单一资料来源。</template>
          <template v-else-if="semanticSpace?.points.length">{{semanticSpace.method}} · {{semanticSpace.points.length}} 个实际片段 · 空间距离不作为检索评分</template>
          <template v-else>当前范围没有可用的向量投影。请选择含索引片段的资料。</template>
        </div>
        <div v-if="!drawn.nodes.length" class="kg-placeholder" role="status">
          <span class="empty-icon"><LoaderCircle v-if="loading" class="spin"/><CircleAlert v-else-if="error"/><FolderSearch v-else/></span>
          <p>{{ emptyText }}</p><button v-if="error" @click="search">重新加载</button>
          <button v-else-if="graph.nodes.length" @click="resetFilters">清除筛选</button>
          <button v-else-if="allJobs && !sidebar" @click="toggleSidebar">选择文件</button>
        </div>

      </div>
      <div v-if="error && drawn.nodes.length" class="kg-notice" role="alert">{{ error }} <button @click="search">重新加载全部来源</button></div>
      <div v-if="jobsError" class="kg-notice" role="alert">{{ jobsError }} <button @click="listJobs">重试文件列表</button></div>
      
      <footer v-if="drawn.nodes.length" v-show="!immersive">        <div class="kg-overview"><Share2/><span>{{ {hybrid:'混合图谱',rag:'文档片段图',graph:'实体关系图'}[mode] }}</span>
          <small v-if="display?.kind==='semantic'">{{display.nodes}} / {{display.total}} 个实际向量片段已展开 · 搜索或放大查看更多</small>
          <small v-else-if="display">{{ display.nodes ? drawn.nodes.length - display.hidden : 0 }} / {{ drawn.nodes.length }} 个原始节点已展开 · {{ display.hidden }} 个节点聚合 · {{ display.edges }} 条显示连线</small><small v-else>正在布局 {{drawn.nodes.length}} 个节点</small></div>
        <span v-if="display?.communities" class="kg-filter-count">{{display.communities}} 个社区</span>
        <span v-if="filtered.nodes.length !== scopedGraph.nodes.length" class="kg-filter-count">筛选前 {{ scopedGraph.nodes.length }} 个节点</span>
        <div class="kg-legend" aria-label="图例"><span v-for="kind in legend" :key="kind"><i :style="{ background:nodeTypes[kind].color }"/>{{ nodeTypes[kind].label }}</span></div>
        <details v-if="notice" class="release-info"><summary>数据来源</summary><div>{{ notice }}</div></details>
      </footer>
    </main>
    <GraphNodeDetailPanel v-if="detailsOpen" v-show="!immersive" ref="detail" :selected="selected" :nodes="drawn.nodes" :neighbors="adjacent" :pins="pinned" :depth="depth" :trace="trace"
      :publication="publicationNotice" :publication-visible="newNodeIds.some(id=>drawn.nodes.some(node=>node.id===id))" @locate-publication="locatePublication()" @dismiss-publication="dismissPublication" @retry-publication="receivePublication(publicationNotice)"
      :semantic-space="semanticSpace" :semantic-point="selectedProjection" :semantic-cluster="selectedCluster"
      :downloading="downloading" :download-error="downloadError" :destination="destination" :path="path" @destination="destination=$event"
      @download="downloadFile" @pin="togglePin" @depth="depth=$event; destination=''" @focus="focus" @hide="detailsOpen=false"/>
    <button v-if="sidebar&&!immersive" class="mobile-close" @click="sidebar=false">收起资料源</button>
  </div>
</template>

<style scoped>
.kg-studio {display:flex;position:relative;min-height:0;min-width:0;flex:1;height:100%;overflow:hidden}
.kg-studio :deep(*){box-sizing:border-box}
.kg-center {display:flex;flex:1 1 0;flex-direction:column;min-width:0;min-height:0;background:var(--ks-surface)}
.kg-scope {display:flex;align-items:baseline;flex-wrap:wrap;gap:4px 14px;min-height:55px;padding:14px 18px 8px;color:var(--ks-secondary);font-size:13px}
.kg-scope strong {color:var(--ks-strong);font-size:19px;line-height:1.35;font-weight:600}
.kg-field {position:relative;isolation:isolate;flex:1;min-height:0;overflow:hidden;background-color:#fbfcfe;background-image:radial-gradient(#d4dde8 .8px,transparent .9px);background-size:22px 22px}
.space-status{position:absolute;bottom:12px;left:12px;max-width:calc(100% - 60px);padding:6px 9px;border:1px solid #dce5ef;background:#fffffff0;border-radius:5px;color:#626b7a;font-size:12px;pointer-events:auto}.space-status button{border:0;background:transparent;color:#2457a6;cursor:pointer}
.kg-overview,.kg-pages,.kg-legend,.kg-legend span {display:flex;align-items:center;gap:6px}
.kg-overview {color:var(--ks-secondary);font-size:12px}.kg-overview small{font-size:12px;color:var(--ks-secondary)}
.kg-overview svg,.kg-pages svg,.open-detail svg {width:15px;height:15px}
.kg-center footer {position:relative;display:flex;align-items:center;flex-wrap:wrap;gap:6px 14px;min-height:38px;padding:6px 14px;border-top:1px solid var(--ks-border);font-size:12px;background:var(--ks-surface)}
.kg-legend {flex-wrap:wrap;gap:4px 9px;color:var(--ks-secondary)}.kg-legend i{width:7px;height:7px;border-radius:2px}
.kg-pages {margin-left:auto;white-space:nowrap;font-variant-numeric:tabular-nums}
.kg-pages button,.open-detail,.kg-placeholder button,.kg-notice button,.mobile-close {border:1px solid var(--ks-border);border-radius:4px;background:var(--ks-surface);color:var(--ks-deep);cursor:pointer;font:inherit}
.kg-pages button{display:grid;place-items:center;width:24px;height:24px}.kg-pages button:disabled{opacity:.4;cursor:default}
.open-detail,.mobile-close {position:absolute;z-index:2;display:flex;align-items:center;gap:6px;padding:6px 9px;font-size:13px}
.open-detail {right:12px;top:12px}.mobile-close{display:none}
.release-info {margin-left:auto;color:var(--ks-secondary)}.release-info summary{cursor:pointer}.release-info>div{position:absolute;z-index:3;right:8px;bottom:100%;max-width:min(420px,90%);padding:12px;background:white;border:1px solid var(--ks-border);border-radius:5px;overflow-wrap:anywhere}
.kg-placeholder {position:absolute;inset:15px;display:grid;align-content:center;justify-items:center;text-align:center;font-size:14px;color:var(--ks-secondary)}
.empty-icon {display:grid;place-items:center;width:42px;height:42px;border:1px solid var(--ks-border);border-radius:6px;background:var(--ks-soft);color:var(--ks-deep)}
.empty-icon svg{width:20px}.kg-placeholder p {max-width:410px;overflow-wrap:anywhere}
.kg-notice{padding:8px 14px;border-top:1px solid var(--ks-border);font-size:13px;color:var(--ks-text)}
.kg-placeholder button,.kg-notice button{padding:6px 10px}
.spin{animation:kg-rotate 1s linear infinite}@keyframes kg-rotate{to{transform:rotate(360deg)}}@media(prefers-reduced-motion:reduce){.spin{animation:none}}
@media(max-width:1150px){.kg-center footer{column-gap:10px}.kg-overview>span{display:none}}
@media(max-width:1000px){.kg-detail{position:absolute;right:0;top:0;bottom:0;width:min(320px,85%);z-index:3;box-shadow:-4px 0 12px #24344912}}
@media(max-width:760px){.kg-sidebar{position:absolute;left:0;top:0;bottom:0;width:min(260px,86%);z-index:4;padding-bottom:52px;box-shadow:3px 0 12px #24344914}.mobile-close{display:block;left:12px;bottom:8px;z-index:5}.kg-scope{padding:10px 12px 6px;min-height:45px}.kg-scope strong{font-size:17px}.kg-center footer{padding:5px 8px}.kg-legend{gap:6px}}
</style>

<style scoped>
.kg-immersive .kg-center{width:100%;flex:1}.immersive-tools{position:absolute;left:18px;top:16px;z-index:15;display:flex;align-items:center;gap:4px;background:#fffffff0;padding:4px;border:1px solid #cbd8e8;border-radius:6px}.immersive-tools button{border:0;background:transparent;color:#294b78;padding:6px 10px;cursor:pointer;font:inherit}.immersive-tools button[aria-pressed=true]{background:#e7efff;border-radius:4px}.immersive-tools span{font-size:12px;color:#52657c;padding:0 8px}
</style>
