<template>
  <section class="face-audit">
    <div v-if="!compact" class="face-audit-heading"><div><h3>操作记录</h3><p>记录操作人员、目标账号、时间与处理结果，不包含照片或人脸特征。</p></div><el-button :loading="loading" @click="load">刷新记录</el-button></div>
    <el-alert v-if="error" :title="error" type="error" :closable="false" show-icon />
    <div v-if="compact" class="face-audit-timeline" v-loading="loading"><p v-if="!loading && !error && !result.items?.length">暂无操作记录</p><article v-for="item in result.items || []" :key="item.id"><div><strong>{{ auditEvent(item.eventType) }}</strong><span>{{ auditResult(item.resultCode) }}</span></div><small>{{ item.actorName || item.actorUsername || '系统' }} · {{ faceTime(item.createdAt) }}</small></article></div>
    <el-table v-else v-loading="loading" :data="result.items || []" empty-text="暂无操作记录" :max-height="380">
      <el-table-column label="操作时间" min-width="165"><template #default="{ row }">{{ faceTime(row.createdAt) }}</template></el-table-column>
      <el-table-column label="操作人员" min-width="140"><template #default="{ row }">{{ row.actorName || row.actorUsername || (row.actorUserId ? `用户 ${row.actorUserId}` : '系统') }}</template></el-table-column>
      <el-table-column label="目标账号" min-width="150"><template #default="{ row }">{{ row.targetUsername || row.targetName || row.targetUserId || '—' }}</template></el-table-column>
      <el-table-column label="操作类型" min-width="135"><template #default="{ row }">{{ auditEvent(row.eventType) }}</template></el-table-column>
      <el-table-column label="操作结果" min-width="190"><template #default="{ row }">{{ auditResult(row.resultCode) }}</template></el-table-column>
    </el-table>
    <el-pagination v-if="!compact" v-model:current-page="page" :page-size="10" :total="result.total || 0" layout="total, prev, pager, next" @current-change="load" />
  </section>
</template>
<script setup>
import { onBeforeUnmount, ref, watch } from 'vue'
import { faceAudit } from '@/api/face'
import { auditEvent, auditResult, faceTime } from './facePresentation'
const props = defineProps({ userId: { type: [Number, String], default: null }, compact: Boolean })
const page = ref(1), result = ref({}), loading = ref(false), error = ref('')
let generation = 0
async function load() {
  const current = ++generation; loading.value = true; error.value = ''
  try { const data = await faceAudit(props.userId, { page: page.value, pageSize: props.compact ? 4 : 10 }); if (current === generation) result.value = data }
  catch (err) { if (current === generation) { result.value = {}; error.value = err.message || '操作记录加载失败' } }
  finally { if (current === generation) loading.value = false }
}
watch(() => props.userId, () => { page.value = 1; result.value = {}; load() }, { immediate: true })
onBeforeUnmount(() => generation++)
</script>
<style scoped>
.face-audit-timeline{min-height:50px}.face-audit-timeline article{padding:0 0 16px 12px;border-left:1px solid #e6ebf2}.face-audit-timeline article>div{display:flex;justify-content:space-between;gap:10px;font-size:12px}.face-audit-timeline strong{font-weight:500;color:#172033}.face-audit-timeline span{color:#809084}.face-audit-timeline small{display:block;font-size:12px;color:#5e6d84;margin-top:6px}.face-audit-timeline p{font-size:12px}
.face-audit-heading { display:flex; justify-content:space-between; gap:14px; align-items:center; margin-bottom:20px; }.face-audit h3 { margin:0 0 6px; font-size:16px; }.face-audit p { margin:0; color:#657187; font-size:13px; line-height:1.7; }.face-audit .el-pagination { margin-top:18px; overflow:auto; }
</style>
