<script setup>
import { computed, nextTick, ref, watch } from 'vue'
import { Database, Minus, Plus, RefreshCw, Search, Scan, X } from 'lucide-vue-next'
import Neo4jGraphCanvas from './Neo4jGraphCanvas.vue'
import { filterNeo4jGraph, neo4jNodeName } from './neo4jGraph.js'
import { useNeo4jGraph } from './useNeo4jGraph.js'
import { nativeBrowserUrl } from './neo4jGuide.js'
import { projectNeo4j, includeNeo4jNeighbors } from './neo4jNvl.js'

const props=defineProps({token:String,visible:{type:Boolean,default:true},publication:Array,invalidation:Array})
const {scope,documentId,graph,documents,loading,error,refresh}=useNeo4jGraph(props)
const query=ref(''),selection=ref(null),canvas=ref(null),layout=ref('forceDirected')
const viewMode=ref('overview'),typeFilter=ref(''),detailOpen=ref(true),expanded=ref([]),added=ref([])
const relationLabels=ref(false)
const metrics=ref({nodes:0,edges:0,groups:0}),relationLimit=ref(12)
const filtered=computed(()=>{
  const result=filterNeo4jGraph(graph.value,query.value)
  if(!typeFilter.value)return result
  const nodes=result.nodes.filter(n=>n.labels.includes(typeFilter.value)),ids=new Set(nodes.map(n=>n.id))
  return {...result,nodes,edges:result.edges.filter(e=>ids.has(e.source)&&ids.has(e.target))}
})
const shown=computed(()=>projectNeo4j(includeNeo4jNeighbors(graph.value,filtered.value,expanded.value),{all:viewMode.value==='all'||!!query.value.trim(),expanded:expanded.value,added:added.value,focus:selection.value}))
const selected=computed(()=>selection.value?(selection.value.kind==='edge'?graph.value?.edges:graph.value?.nodes)?.find(row=>row.id===selection.value.id):null)
const isEdge=computed(()=>selection.value?.kind==='edge')
const properties=computed(()=>Object.entries(selected.value?.properties||{}))
const textTruncated=computed(()=>properties.value.some(([key,value])=>key.endsWith('Truncated')&&value===true))
const propertyText=value=>typeof value==='string'?value:JSON.stringify(value,null,2)
const labelTypes=computed(()=>[...new Set((graph.value?.nodes||[]).flatMap(node=>node.labels))].filter(l=>!['GraphNode','UploadNode'].includes(l)))
const related=computed(()=>selected.value&&!isEdge.value?graph.value.edges.filter(e=>e.source===selected.value.id||e.target===selected.value.id):[])
const relatedName=edge=>{const id=edge.source===selected.value?.id?edge.target:edge.source;const node=graph.value?.nodes.find(n=>n.id===id);return node?neo4jNodeName(node):id}
function select(value){selection.value=value;if(value)detailOpen.value=true}
function expand(id){expanded.value=[...new Set([...expanded.value,id])];select({kind:'node',id})}
function collapse(){expanded.value=[];added.value=[];viewMode.value='overview'}
async function focusNode(id){select({kind:'node',id});await nextTick();canvas.value?.focus(id)}
watch(selection,()=>{relationLimit.value=12})
watch([scope,documentId,()=>props.token],()=>{query.value='';selection.value=null;expanded.value=[];added.value=[];typeFilter.value='';viewMode.value='overview'},{flush:'sync'})
watch(graph,(value,previous)=>{
  if(!value){selection.value=null;expanded.value=[];added.value=[];return}
  if(previous){
    const old=new Set(previous.nodes.map(n=>n.id)),current=new Set(value.nodes.map(n=>n.id))
    added.value=[...new Set([...added.value,...value.nodes.filter(n=>!old.has(n.id)).map(n=>n.id)])].filter(id=>current.has(id))
    expanded.value=expanded.value.filter(id=>current.has(id))
  }
  if(!selected.value)selection.value=null
})
</script>

<template>
  <section class="neo-workspace" aria-label="Neo4j 原始图谱" :aria-busy="loading">
    <header class="neo-intro"><Database/><div><h3>Neo4j 原始图谱</h3><p>直接查看已发布资料在数据库中的节点、关系与属性</p></div><span class="neo-readonly">Neo4j NVL · 只读</span></header>
    <div class="neo-toolbar">
      <div class="neo-scopes" role="group" aria-label="Neo4j 数据来源">
        <button :aria-pressed="scope==='uploads'" @click="scope='uploads'">我的私有库</button>
        <button :aria-pressed="scope==='public'" @click="scope='public'">公共知识库</button>
      </div>
      <label class="neo-doc"><span>文档</span><select v-model="documentId" :disabled="loading&&!documents.length" aria-label="按文档筛选 Neo4j 图谱"><option value="">全部已发布文档</option><option v-for="doc in documents" :key="doc.id" :value="doc.id">{{ doc.title || doc.id }}</option></select></label>
      <label class="neo-search"><Search/><input v-model="query" type="search" placeholder="搜索已载入的名称、关系或属性" aria-label="搜索已载入 Neo4j 图谱" @keydown.enter="filtered.nodes[0] && focusNode(filtered.nodes[0].id)"/></label>
      <select v-model="typeFilter" aria-label="按节点标签筛选"><option value="">所有节点类型</option><option v-for="label in labelTypes" :key="label" :value="label">{{ label }}</option></select>
      <button :aria-pressed="detailOpen" @click="detailOpen=!detailOpen">{{ detailOpen?'隐藏详情':'显示详情' }}</button>
      <button :disabled="loading" @click="refresh"><RefreshCw :class="{spinning:loading}"/>{{ loading?'读取中':'刷新' }}</button>
      <a class="neo-native-link" :href="nativeBrowserUrl(scope)" target="_blank" rel="noopener noreferrer">原生控制台 ↗</a>
    </div>
    <div class="neo-status" role="status" aria-live="polite">
      <span v-if="loading">正在读取{{ scope==='uploads'?'我的私有库':'公共知识库' }}的真实图谱…</span>
      <span v-else-if="graph">已载入 {{ graph.nodes.length }} 个节点 · {{ graph.edges.length }} 条关系<span v-if="query.trim()">；搜索显示 {{ shown.nodes.length }} 个节点 · {{ shown.edges.length }} 条关系</span> · {{ documents.length }} 份可选文档<span v-if="graph.counts">；当前范围总计 {{ graph.counts.nodes }} 节点 / {{ graph.counts.edges }} 关系</span></span>
      <span v-else>图谱尚未载入</span>
      <span v-if="graph&&metrics.nodes" class="neo-view-count">画布 {{ metrics.nodes }} 节点 / {{ metrics.edges }} 关系 · {{ viewMode==='all'?'全部已载入图谱':'核心知识概览' }}<template v-if="metrics.nodes<(graph?.nodes.length||0)">（其他节点与重复证据连线按需展开）</template></span>
      <span v-if="graph?.truncated" class="neo-limit">已达到返回上限（{{ graph.limits?.nodes || 2000 }} 节点 / {{ graph.limits?.edges || 5000 }} 关系），请选择单篇文档查看。当前数量不代表数据库总量。</span>
    </div>
    <div v-if="query.trim() && filtered.nodes.length" class="neo-search-results" aria-label="Neo4j 搜索结果"><button v-for="node in filtered.nodes.slice(0,8)" :key="node.id" :data-node-id="node.id" @click="focusNode(node.id)">{{ neo4jNodeName(node) }} ↗</button><span v-if="filtered.nodes.length>8">另有 {{ filtered.nodes.length-8 }} 个匹配节点</span></div>
    <div class="neo-content">
      <div class="neo-stage">
        <Neo4jGraphCanvas ref="canvas" :graph="shown" :selected="selection" :layout="layout" :visible="visible" :relation-labels="relationLabels" :view-key="JSON.stringify([scope,documentId,viewMode,typeFilter,query])" @select="select" @expand="expand" @metrics="metrics=$event"/>
        <div v-if="(loading&&!graph)||error||!shown.nodes.length" class="neo-overlay">
          <template v-if="loading"><RefreshCw class="spinning"/><h4>正在载入图谱</h4></template>
          <template v-else-if="error"><Database/><h4>暂时无法读取图谱</h4><p role="alert">{{ error }}</p><button @click="refresh">重试</button><button v-if="documentId" @click="documentId=''">查看全部文档</button></template>
          <template v-else-if="query.trim()&&graph?.nodes.length"><Search/><h4>未找到匹配节点或关系</h4><p>搜索仅覆盖本次载入的数据及其属性。</p><button @click="query=''">清除搜索</button></template>
          <template v-else><Database/><h4>{{ documentId?'这份文档暂无可显示的图谱':'当前知识库暂无可显示的图谱' }}</h4><p>{{ scope==='uploads'?'资料发布后，可在这里查看实际入库的节点和关系。':'公共知识库尚未返回可显示的节点和关系。' }}</p><button v-if="documentId" @click="documentId=''">查看全部文档</button><button v-if="scope==='uploads'" @click="scope='public'">查看公共知识库</button></template>
        </div>
        <div v-if="shown.nodes.length" class="neo-controls"><button aria-label="放大图谱" @click="canvas?.zoom(1.25)"><Plus/></button><button aria-label="缩小图谱" @click="canvas?.zoom(.8)"><Minus/></button><button aria-label="重置图谱视角" @click="canvas?.reset()"><Scan/></button><select v-model="viewMode" aria-label="Neo4j 展示范围"><option value="overview">核心知识概览</option><option value="all">全部已载入图谱</option></select><select v-model="layout" aria-label="NVL 官方布局"><option value="forceDirected">力导向布局</option><option value="hierarchical">层次布局</option><option value="circular">环形布局</option></select><button class="neo-collapse" @click="collapse">收起扩展</button><button class="neo-collapse" :aria-pressed="relationLabels" @click="relationLabels=!relationLabels">关系名称</button></div>
        <div v-if="shown.nodes.length" class="neo-hint">滚轮缩放 · 拖动平移或节点 · 双击节点展开真实邻居</div>
      </div>
      <aside v-if="detailOpen" class="neo-detail" aria-label="Neo4j 节点与关系详情">
        <template v-if="selected">
          <div class="neo-detail-title"><h4>{{ isEdge?'关系详情':'节点详情' }}</h4><button aria-label="关闭图谱详情" @click="detailOpen=false"><X/></button></div>
          <h3>{{ isEdge?selected.type:neo4jNodeName(selected) }}</h3>
          <dl class="neo-identity"><dt>Neo4j ID</dt><dd>{{ selected.id }}</dd><template v-if="isEdge"><dt>起点</dt><dd><button class="neo-id-link" @click="selection={kind:'node',id:selected.source}">{{ selected.source }}</button></dd><dt>终点</dt><dd><button class="neo-id-link" @click="selection={kind:'node',id:selected.target}">{{ selected.target }}</button></dd></template><template v-else><dt>标签</dt><dd>{{ selected.labels.join(' · ') || '无标签' }}</dd></template></dl>
          <div v-if="!isEdge" class="neo-detail-actions"><button @click="expand(selected.id)">展开真实邻居</button><button @click="focusNode(selected.id)">定位节点</button><button v-if="expanded.includes(selected.id)" @click="expanded=expanded.filter(id=>id!==selected.id)">收起此扩展</button></div>
          <h4>原始属性</h4><p v-if="textTruncated" class="neo-limit">部分长文本仅显示返回的片段，Truncated 标记表示该属性未完整返回。</p><dl v-if="properties.length" class="neo-properties"><template v-for="[key,value] in properties" :key="key"><dt>{{ key }}</dt><dd>{{ propertyText(value) }}</dd></template></dl><p v-else>该记录没有属性。</p>
          <template v-if="related.length"><h4>真实关联 · {{ related.length }}</h4><div class="neo-related"><button v-for="edge in related.slice(0,relationLimit)" :key="edge.id" @click="selection={kind:'edge',id:edge.id}"><span>{{ edge.type }}</span><span>{{ relatedName(edge) }}</span></button><button v-if="related.length>relationLimit" @click="relationLimit+=12">查看更多关联</button></div></template>
        </template>
        <template v-else><h4>Neo4j 数据溯源</h4><p>节点和连线由后端直接读取 Neo4j，保留数据库原始 ID。图谱由 Neo4j 官方 NVL 渲染和布局，交互使用官方处理器。</p><div class="neo-legend"><span><i style="background:#4c78a8"/>文档</span><span><i style="background:#62a695"/>索引片段</span><span><i style="background:#8b7daf"/>实体</span><span><i style="background:#b48a55"/>关系声明</span></div><p>概览优先展示缺陷、检测方法及其真实关系，只保留连接核心实体所需的证据片段。双击节点可展开当前已载入的邻居，或切换「全部已载入图谱」。</p><p>布局采用官方力导向算法，不把独立文档强行连接；共现不代表因果。入库后新增节点会短暂呈现金色。</p><p class="neo-detail-note">仅展示当前账号有权读取的已发布资料。搜索只覆盖本次载入范围。点击节点或连线可核对 ID、标签、属性和证据。</p></template>
      </aside>
    </div>
  </section>
</template>

<style scoped>
.neo-search-results{display:flex;gap:6px;align-items:center;flex-wrap:wrap;padding:8px 24px;border-bottom:1px solid var(--ks-border);font-size:12px}.neo-detail-actions{display:flex;gap:6px;flex-wrap:wrap;margin:12px 0}.neo-controls .neo-collapse{width:auto;padding:5px 9px}
.neo-native-link{color:var(--ks-secondary);font-size:12px;text-decoration:none;white-space:nowrap;padding:7px}.neo-native-link:hover{text-decoration:underline}
.neo-view-count{color:#315d87}.neo-legend{display:flex;flex-wrap:wrap;gap:12px;margin:20px 0;font-size:12px}.neo-legend span{display:flex;align-items:center;gap:6px}.neo-legend i{width:10px;height:10px;border-radius:50%}.neo-related{display:flex;flex-direction:column;gap:5px;margin:12px 0}.neo-related button{display:flex;flex-direction:column;align-items:flex-start;text-align:left;overflow-wrap:anywhere}.neo-related button span:first-child{font-size:10px;color:#718397}
.neo-workspace{width:100%;min-height:0;display:flex;flex-direction:column;color:var(--ks-text);background:#fff}.neo-intro{display:flex;gap:12px;align-items:center;padding:18px 24px 10px;flex:none}.neo-intro>svg{width:27px;height:27px;color:var(--ks-brand)}h3{font-size:18px;font-weight:550;margin:0}h4{font-size:14px;font-weight:550;margin:0}p{color:var(--ks-secondary);font-size:12px;line-height:1.7;margin:5px 0}.neo-readonly{margin-left:auto;border:1px solid var(--ks-border);border-radius:5px;padding:3px 8px;color:var(--ks-secondary);font-size:12px}
.neo-toolbar{display:flex;align-items:center;gap:12px;flex-wrap:wrap;padding:8px 24px 12px;flex:none}button,select,input{font:inherit;color:var(--ks-text);font-size:12px}button,select{border:1px solid var(--ks-border);background:#fff;border-radius:5px;padding:7px 10px}button{display:inline-flex;align-items:center;justify-content:center;gap:6px;cursor:pointer}button svg{width:15px;height:15px}button:hover,button[aria-pressed=true]{background:var(--ks-hover);border-color:var(--ks-brand);color:var(--ks-deep)}button:disabled{opacity:.6;cursor:wait}button:focus-visible,input:focus-visible,select:focus-visible{outline:2px solid var(--ks-brand);outline-offset:2px}.neo-scopes{display:flex;gap:4px}.neo-doc{display:flex;gap:7px;align-items:center;font-size:12px}.neo-doc select{max-width:240px}.neo-search{display:flex;gap:7px;align-items:center;border:1px solid var(--ks-border);border-radius:5px;padding:6px 9px;flex:1;min-width:190px}.neo-search svg{width:15px;height:15px;color:var(--ks-secondary)}.neo-search input{border:0;outline:none;width:100%;background:transparent}.neo-status{display:flex;gap:8px;flex-wrap:wrap;padding:8px 24px;color:var(--ks-secondary);font-size:12px;background:#f8fafc;border-block:1px solid var(--ks-border);flex:none;min-height:18px}.neo-limit{color:#986916}
.neo-content{display:flex;flex:1;min-height:0;overflow:hidden}.neo-stage{flex:1;min-width:0;position:relative}.neo-overlay{position:absolute;inset:0;background:#ffffffed;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:10px;padding:30px;text-align:center}.neo-overlay>svg{width:29px;height:29px;color:var(--ks-secondary)}.neo-overlay p{max-width:480px}.neo-controls{position:absolute;bottom:36px;left:18px;display:flex;gap:5px;align-items:center}.neo-controls button{width:31px;height:31px;padding:5px}.neo-controls select{padding:5px}.neo-hint{position:absolute;bottom:12px;left:18px;color:#7b8798;font-size:11px;pointer-events:none}.neo-detail{box-sizing:border-box;width:290px;flex:none;padding:20px;border-left:1px solid var(--ks-border);overflow:auto;background:#fff}.neo-detail h3{font-size:16px;line-height:1.6;overflow-wrap:anywhere;white-space:pre-wrap;margin:12px 0}.neo-detail-title{display:flex;align-items:center;justify-content:space-between}.neo-detail-title button{padding:4px;border:0}.neo-identity,.neo-properties{font-size:12px;margin:12px 0 20px}.neo-identity dt,.neo-properties dt{color:#7b8798;margin:12px 0 4px}.neo-identity dd,.neo-properties dd{margin:0;white-space:pre-wrap;overflow-wrap:anywhere;line-height:1.7}.neo-properties dd{padding:8px;background:#f8fafc;border-radius:4px}.neo-id-link{max-width:100%;text-align:left;overflow-wrap:anywhere;white-space:normal;padding:3px 5px;color:var(--ks-brand)}.neo-labels{display:flex;gap:6px;flex-wrap:wrap;margin:16px 0}.neo-labels span{font-size:11px;border:1px solid var(--ks-border);border-radius:4px;padding:3px 6px}.neo-detail-note{border-top:1px solid var(--ks-border);padding-top:12px}.spinning{animation:neo-spin 1.1s linear infinite}@keyframes neo-spin{to{transform:rotate(360deg)}}
@media(max-width:900px){.neo-intro{padding:14px 12px 6px}.neo-toolbar{padding:8px 12px}.neo-status{padding:8px 12px}.neo-detail{width:240px;padding:14px}.neo-doc select{max-width:180px}}@media(max-width:600px){.neo-content{flex-direction:column;overflow:auto}.neo-stage{min-height:330px}.neo-detail{width:100%;max-height:240px;border-left:0;border-top:1px solid var(--ks-border)}.neo-doc{flex:1}.neo-doc select{width:100%}.neo-search{flex-basis:65%}.neo-hint{right:12px;font-size:10px}}@media(prefers-reduced-motion:reduce){.spinning{animation:none}}
</style>
