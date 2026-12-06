<script setup>
import { computed, ref, watch } from 'vue'
import { ElImageViewer } from 'element-plus'
import { readChatImage } from '@/utils/chatImages'

const props = defineProps({ images: Array, owner: [String, Number], sessionId: String })
const loaded = ref([])
const preview = ref(-1)
const urls = computed(() => loaded.value.map(image => image.url).filter(Boolean))
watch(() => [props.owner, props.sessionId, props.images], async (_, __, cleanup) => {
  let cancelled = false
  const created = []
  cleanup(() => { cancelled = true; created.forEach(url => URL.revokeObjectURL(url)) })
  preview.value = -1
  loaded.value = (props.images || []).map(image => ({ ...image, url: '', unavailable: false }))
  await Promise.all(loaded.value.map(async image => {
    try {
      const blob = await readChatImage(props.owner, props.sessionId, image.id)
      if (cancelled) return
      if (!blob) throw new Error('Missing image')
      image.url = URL.createObjectURL(blob)
      created.push(image.url)
    } catch { if (!cancelled) image.unavailable = true }
  }))
}, { immediate: true })
</script>

<template>
  <div class="sent-images" aria-label="已发送图片">
    <button v-for="image in loaded" :key="image.id" class="sent-image" type="button"
      :disabled="!image.url" :aria-label="`查看图片 ${image.name}`" :title="image.name"
      @click="preview = urls.indexOf(image.url)">
      <img v-if="image.url" :src="image.url" :alt="image.name" />
      <span v-else>{{ image.unavailable ? '图片暂不可用' : '加载图片…' }}</span>
    </button>
  </div>
  <ElImageViewer v-if="preview >= 0" :url-list="urls" :initial-index="preview" teleported @close="preview = -1" />
</template>

<style scoped>
.sent-images { display:flex; flex-wrap:wrap; justify-content:flex-end; gap:8px; margin-bottom:10px; white-space:normal; }
.sent-image { display:block; flex:0 0 112px; width:112px; height:112px; padding:0; overflow:hidden; border:1px solid var(--mes-border-subtle); border-radius:9px; background:var(--aw-bg); color:var(--aw-muted); cursor:zoom-in; }
.sent-image img { display:block; width:100%; height:100%; object-fit:cover; }
.sent-image span { font-size:12px; }
.sent-image:focus-visible { outline:2px solid var(--mes-accent); outline-offset:2px; }
.sent-image:disabled { cursor:default; }
@media (max-width:600px) { .sent-image { flex-basis:84px; width:84px; height:84px; } }
</style>
