<template>
  <aside class="terrain-legend" aria-label="知识地形密度与主题" data-testid="terrain-legend" @pointerdown.stop @wheel.stop>
    <header><strong>知识密度</strong><span>{{ space?.points?.length || 0 }} 个真实片段</span></header>
    <div class="density-ramp" :style="{ background: gradient }" aria-hidden="true" />
    <div class="density-ticks"><span>0 · 稀疏</span><span>0.5</span><span>1 · 密集</span></div>
    <p class="terrain-explanation">高度与颜色表示投影空间的相对密度，不代表知识质量或检索得分。</p>
    <div class="terrain-topics" aria-label="知识主题">
      <button v-for="topic in space?.clusters || []" :key="topic.id" type="button" :aria-pressed="activeId === topic.id" :title="topic.label" @click="selectTopic(topic)">
        <i :style="{ background: communityColor(topic.id) }" aria-hidden="true" />
        <span>{{ topic.label }}</span><b>{{ topic.count }}</b>
      </button>
    </div>
    <section v-if="active" class="terrain-topic-detail" aria-label="主题来源与代表片段">
      <div class="topic-heading"><strong>{{ active.label }}</strong><button type="button" aria-label="收起主题详情" @click="activeId = ''">×</button></div>
      <p class="topic-count">{{ active.count }} 个片段 · {{ active.documentCount || 0 }} 份文档 · 原文摘录</p>
      <p v-if="active.summary" class="topic-summary">{{ active.summary }}</p>
      <p v-else class="topic-summary">当前筛选范围内暂无代表原文，点击散点查看已授权片段。</p>
      <div v-if="active.documents?.length" class="topic-documents">
        <span>相关文档</span>
        <button v-for="doc in active.documents" :key="doc.id" type="button" @click="$emit('select-chunk', doc.chunkIds[0])">{{ doc.label }} <small>{{ doc.count }} 片段 ↗</small></button>
      </div>
      <div v-if="active.representatives?.length" class="topic-representatives">
        <span>代表片段 · 点击查看原文与关联实体</span>
        <button v-for="item in active.representatives" :key="item.id" type="button" @click="$emit('select-chunk', item.id)">
          <span>{{ item.excerpt || item.label }}</span><small>{{ item.label }}<template v-if="item.location"> · {{ item.location }}</template> ↗</small>
        </button>
      </div>
    </section>
    <footer>{{ space?.method || 'PCA' }} · {{ space?.landscape?.size || 0 }}×{{ space?.landscape?.size || 0 }} 密度网格<template v-if="variance !== null"> · 保留 {{ variance }}% 方差</template><br>主题为原文关键词统计；近邻不等于事实关系。</footer>
  </aside>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { communityColor } from './graphAppearance.js'
import { DENSITY_STOPS } from './space/terrain.js'
const props = defineProps({ space: Object })
const emit = defineEmits(['select-cluster', 'select-chunk'])
const activeId = ref('')
const active = computed(() => props.space?.clusters?.find(topic => topic.id === activeId.value))
const variance = computed(() => Array.isArray(props.space?.explainedVariance) ? Math.round(props.space.explainedVariance.slice(0, 2).reduce((sum, value) => sum + value, 0) * 100) : null)
const gradient = `linear-gradient(90deg, ${DENSITY_STOPS.map(stop => `${stop.color} ${stop.at * 100}%`).join(', ')})`
function selectTopic(topic) { activeId.value = activeId.value === topic.id ? '' : topic.id; if (activeId.value) emit('select-cluster', topic) }
watch(() => props.space?.revision, () => { activeId.value = '' })
</script>

<style scoped>
.terrain-legend{position:absolute;left:16px;bottom:52px;z-index:4;width:282px;max-width:calc(100% - 32px);max-height:calc(100% - 122px);overflow-y:auto;overflow-x:hidden;padding:14px 15px;border:1px solid #d8e4ed;border-radius:12px;background:rgba(255,255,255,.96);box-shadow:0 3px 16px #1536540d;color:#233e55;font-size:11px;box-sizing:border-box;overscroll-behavior:contain}
.terrain-legend>*{min-width:0;max-width:100%;box-sizing:border-box}.terrain-topics{grid-template-columns:minmax(0,1fr)}.terrain-topics button{min-width:0;max-width:100%;box-sizing:border-box}.terrain-topics span{min-width:0}.terrain-topics b{flex:none}.topic-heading strong{min-width:0;overflow-wrap:anywhere}.topic-heading button{flex:none}.topic-documents,.topic-representatives{grid-template-columns:minmax(0,1fr)}.topic-documents button,.topic-representatives button{min-width:0;max-width:100%;box-sizing:border-box}
header{display:flex;align-items:baseline;justify-content:space-between;gap:10px;margin-bottom:10px}header strong{font-size:13px}header>span{color:#526c80;font-variant-numeric:tabular-nums}.density-ramp{height:10px;border-radius:4px;border:1px solid #23476618}.density-ticks{display:flex;justify-content:space-between;margin-top:4px;color:#436076;font-size:10px}.terrain-explanation{margin:9px 0;line-height:1.6;color:#536d81}.terrain-topics{display:grid;gap:3px}.terrain-topics button{display:flex;align-items:center;gap:7px;width:100%;padding:6px 5px;text-align:left;border:1px solid transparent;border-radius:5px;background:transparent;color:#28455c;cursor:pointer;font:inherit}.terrain-topics button:hover,.terrain-topics button[aria-pressed=true]{background:#edf4fa;border-color:#bfd4e6}.terrain-topics i{width:7px;height:7px;flex:none;border-radius:50%}.terrain-topics span{flex:1;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.terrain-topics b{font-weight:500;font-variant-numeric:tabular-nums}.terrain-topic-detail{border-top:1px solid #dfe8f0;margin-top:10px;padding-top:10px}.topic-heading{display:flex;align-items:flex-start;gap:10px}.topic-heading strong{flex:1;line-height:1.5}.topic-heading button{border:0;background:transparent;font-size:18px;color:#516d83;cursor:pointer}.topic-count{margin:5px 0;color:#647c8e;font-size:10px}.topic-summary{margin:8px 0;line-height:1.7;overflow-wrap:anywhere}.topic-documents,.topic-representatives{display:grid;gap:6px;margin-top:10px}.topic-documents>span,.topic-representatives>span{font-weight:600;font-size:10px}.topic-documents button,.topic-representatives button{font:inherit;text-align:left;background:#f3f7fa;border:1px solid #e0eaf1;border-radius:6px;padding:7px;color:#32536d;line-height:1.55;cursor:pointer;overflow-wrap:anywhere}.topic-documents button:hover,.topic-representatives button:hover{border-color:#94b7d6}.topic-representatives button>span{display:-webkit-box;-webkit-box-orient:vertical;-webkit-line-clamp:3;overflow:hidden}small{display:block;font-size:10px;color:#617d92;margin-top:3px}footer{border-top:1px solid #e4ebf1;margin-top:10px;padding-top:8px;color:#6b8091;font-size:9px;line-height:1.6}
@media(max-width:720px){.terrain-legend{width:236px;left:10px;bottom:48px;padding:10px;max-height:42%}.terrain-explanation,footer{font-size:9px}}
</style>
