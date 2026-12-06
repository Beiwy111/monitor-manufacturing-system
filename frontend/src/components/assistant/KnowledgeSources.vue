<script setup lang="ts">
import { computed, ref } from 'vue'
import { knowledgeSources, approvedSopSources } from '@/utils/knowledgeSources'
import { downloadSource } from './knowledge/ingestion/ingestionApi'
const props = defineProps<{ message: any, token?: string }>()
const emit=defineEmits<{locate:[ref:string]}>()
const sources = computed(() => knowledgeSources(props.message))
const procedures = computed(() => approvedSopSources(props.message))
const downloading = ref(false), error = ref('')
async function download(source: any) {
  if (downloading.value) return
  downloading.value = true; error.value = ''
  try { await downloadSource(props.token, source.documentId, source.title) }
  catch { error.value = '原文件暂不可下载，请确认文档仍存在且账号有访问权限。' }
  finally { downloading.value = false }
}
</script>
<template>
  <details v-if="sources.length || procedures.length" class="sources-panel"><summary>知识来源 <span>{{ sources.length + procedures.length }} 项</span></summary>
  <ul class="knowledge-sources" aria-label="知识回答来源">
    <li v-for="source in sources" :key="source.ref"><button class="locate-source" @click="emit('locate',source.ref)" :aria-label="'在图谱中定位 '+source.title">[{{source.id}}]</button>
      <button v-if="source.documentId" class="locate-source" :disabled="downloading" @click="download(source)">{{ source.type }} · {{ source.title }} · {{ source.location }} · 下载原文件</button>
      <a v-else :href="source.url" target="_blank" rel="noopener noreferrer">{{ source.type }} · {{ source.title }} · {{ source.location || `第 ${source.page} 页` }}</a></li>
    <li v-for="source in procedures" :key="source.ref">厂内 SOP · {{ source.title }} · {{ source.version }} · {{ source.section }}</li>
  </ul>
  <p v-if="error" role="alert">{{ error }}</p>
  </details>
</template>
<style scoped>
.knowledge-sources { margin:12px 0; padding:0; list-style:none; font-size:13px; line-height:1.7; overflow-wrap:anywhere; }
.sources-panel { margin:10px 0; font-size:13px; }
.sources-panel summary { cursor:pointer; }
.sources-panel summary span { margin-left:5px; color:var(--aw-muted); }
.locate-source{border:0;background:#edf3fb;color:#315e9e;border-radius:4px;padding:2px 5px;cursor:pointer;font:inherit}
a { color:var(--aw-muted); text-decoration:none; } a:hover { color:var(--aw-text); text-decoration:underline; }
</style>
