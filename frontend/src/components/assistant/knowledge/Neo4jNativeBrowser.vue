<script setup>
import { computed, ref } from 'vue'
import { ExternalLink, RefreshCw, Copy } from 'lucide-vue-next'
import { nativeBrowserUrl, neo4jQueries, neo4jSources } from './neo4jGuide.js'

const scope=ref('uploads'),queryId=ref('chunks'),generation=ref(0),copyStatus=ref('')
const source=computed(()=>neo4jSources.find(s=>s.id===scope.value))
const examples=computed(()=>neo4jQueries(scope.value))
const url=computed(()=>nativeBrowserUrl(scope.value,queryId.value))
async function copy(){
  try{await navigator.clipboard.writeText(examples.value.find(q=>q.id===queryId.value).query);copyStatus.value='已复制，可粘贴到原生查询框'}
  catch{copyStatus.value='复制失败，请使用下方原生查询框'}
}
</script>

<template>
  <section class="neo-native" aria-label="Neo4j 原生 Browser">
    <div class="native-toolbar">
      <strong>Neo4j Browser</strong>
      <label>连接<select v-model="scope" aria-label="原生 Neo4j 数据库"><option value="uploads">上传资料库 · 17688</option><option value="public">公开知识库 · 17687</option></select></label>
      <label>查询示例<select v-model="queryId" aria-label="原生 Neo4j 查询示例"><option v-for="example in examples" :key="example.id" :value="example.id">{{ example.title }}</option></select></label>
      <button @click="copy"><Copy/>复制查询</button>
      <button @click="generation++"><RefreshCw/>重新载入</button>
      <a :href="url" target="_blank" rel="noopener noreferrer"><ExternalLink/>独立窗口</a>
    </div>
    <p class="native-note">原生数据库控制台 · 当前目标 {{ source.bolt }} · 使用 Neo4j 账号登录，权限与数据范围以该账号为准。示例仅填入编辑器，点击 Run 执行。<span role="status">{{ copyStatus }}</span></p>
    <iframe :key="generation" :src="url" title="Neo4j Browser 原生界面" referrerpolicy="no-referrer" sandbox="allow-scripts allow-same-origin allow-forms allow-popups allow-downloads" allow="clipboard-read; clipboard-write; fullscreen"/>
  </section>
</template>

<style scoped>
.neo-native{display:flex;flex-direction:column;flex:1;min-width:0;min-height:0;background:#fff;color:#243248}.native-toolbar{display:flex;flex-wrap:wrap;align-items:center;gap:10px;padding:12px 18px;border-bottom:1px solid #e0e7f0}.native-toolbar strong{font-size:14px;margin-right:10px}.native-toolbar label{display:flex;align-items:center;gap:6px;font-size:12px;color:#617187}.native-toolbar select,.native-toolbar button,.native-toolbar a{font:inherit;font-size:12px;border:1px solid #d8e1ed;border-radius:5px;background:#fff;color:#29496d;padding:6px 9px}.native-toolbar button,.native-toolbar a{display:inline-flex;align-items:center;gap:5px;text-decoration:none;cursor:pointer}.native-toolbar svg{width:14px;height:14px}.native-toolbar a{margin-left:auto}.native-toolbar select{max-width:260px}.native-note{margin:0;padding:8px 18px;color:#66768b;font-size:12px;line-height:1.6;background:#f7f9fc}.native-note span{margin-left:12px;color:#216c58}iframe{width:100%;flex:1;min-height:300px;border:0;background:#fff}button:focus-visible,a:focus-visible,select:focus-visible{outline:2px solid #365cbe;outline-offset:2px}
</style>
