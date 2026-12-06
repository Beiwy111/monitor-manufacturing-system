<template>
  <aside ref="drawer" class="face-person-drawer" aria-label="人员详情" @keydown.esc.stop="$emit('close')" tabindex="-1">
    <header><span>人员详情</span><el-button text circle :icon="Close" aria-label="关闭人员详情" @click="$emit('close')" /></header>
    <div class="drawer-content" v-loading="loading">
      <el-alert v-if="error" :title="error" type="error" :closable="false" />
      <template v-if="status">
        <div class="drawer-person"><el-avatar :size="42">{{ (account.realName || account.username || '?').slice(0, 1) }}</el-avatar><div><h3>{{ account.realName || account.username }}</h3><span>{{ account.username }}</span></div></div>
        <div class="drawer-subline"><span>{{ account.department || '未分配部门' }}</span><span class="face-state" :class="faceState(status).type"><i />{{ faceState(status).text }}</span></div>
        <section><h4>人脸身份</h4><dl><div><dt>绑定版本</dt><dd>{{ status.bindingRevision ? `V${status.bindingRevision}` : '—' }}</dd></div><div><dt>授权时间</dt><dd>{{ faceTime(status.consentAt) }}</dd></div><div><dt>最近更新</dt><dd>{{ faceTime(status.updatedAt) }}</dd></div></dl><p class="drawer-note">此处不展示历史原图</p><p v-if="status.pendingCleanup" class="drawer-warning">{{ status.pendingCleanup }} 项远端样本待清理</p></section>
        <section><h4>管理操作</h4><div class="drawer-actions"><el-button type="primary" :disabled="!canCapture" @click="$emit('action', 'capture')">{{ status.enrolled ? '更新人脸信息' : '录入人脸信息' }}</el-button><el-button v-if="status.enrolled" :disabled="!canCapture" @click="$emit('action', 'capture')">重新采集</el-button><el-button v-if="isSelf && status.enrolled" :disabled="!canCapture" @click="$emit('action', 'test')">匹配测试</el-button></div><p v-if="!canCapture" class="drawer-warning">{{ unavailableReason }}</p><el-button v-if="canDelete" link type="danger" @click="$emit('action', 'delete')">{{ status.enrolled ? '删除人脸绑定' : '重试远端清理' }}</el-button></section>
        <section><div class="drawer-section-title"><h4>最近操作</h4><el-button link type="primary" @click="$emit('action', 'audit')">查看全部</el-button></div><FaceAuditPanel :key="auditRevision" :user-id="isSelf ? null : account.userId" compact /></section>
      </template>
    </div>
  </aside>
</template>
<script setup>
import { computed, onMounted, ref } from 'vue'
import { Close } from '@element-plus/icons-vue'
import FaceAuditPanel from './FaceAuditPanel.vue'
import { faceState, faceTime } from './facePresentation'
const props = defineProps({ status: Object, loading: Boolean, error: String, canCapture: Boolean, canDelete: Boolean, isSelf: Boolean, unavailableReason: String, auditRevision: Number })
defineEmits(['close', 'action'])
const account = computed(() => props.status?.account || {})
const drawer = ref(null)
onMounted(() => drawer.value?.focus({ preventScroll: true }))
</script>
<style scoped>
.face-person-drawer{position:absolute;inset:0 0 0 auto;width:min(400px,100%);z-index:5;background:#fff;border-left:1px solid #e5e9ef;display:flex;flex-direction:column;box-shadow:-8px 0 24px #20334d0a;outline:none}
header{height:52px;flex-shrink:0;display:flex;align-items:center;justify-content:space-between;padding:0 20px;border-bottom:1px solid #edf0f4;font-size:13px;font-weight:600}.drawer-content{padding:22px;overflow:auto;flex:1;min-height:0}.drawer-person{display:flex;gap:12px;align-items:center}.el-avatar{background:#edf3fc;color:#4775af}.drawer-person h3{margin:0 0 4px;font-size:17px;color:#172033}.drawer-person span,.drawer-subline{font-size:12px;color:#5e6d84}.drawer-subline{display:flex;justify-content:space-between;margin:18px 0 22px;gap:12px}section{border-top:1px solid #edf0f4;padding:18px 0}h4{font-size:12px;font-weight:600;color:#596779;margin:0 0 16px}dl{margin:0}dl>div{display:flex;justify-content:space-between;gap:12px;margin:12px 0;font-size:12px}dt{color:#5e6d84}dd{margin:0;color:#172033}.drawer-note{font-size:12px;color:#5e6d84;margin:16px 0 0}.drawer-warning{font-size:12px;color:#a56d24;line-height:1.7}.drawer-actions{display:flex;gap:8px;flex-wrap:wrap;margin-bottom:16px}.drawer-actions .el-button{margin:0;font-size:12px}.drawer-section-title{display:flex;justify-content:space-between;align-items:baseline}.drawer-section-title .el-button{font-size:12px}.face-state{display:inline-flex;align-items:center;gap:7px;color:#657187}.face-state i{width:6px;height:6px;border-radius:50%;background:#a4adba}.face-state.success i{background:#2aa77b}.face-state.warning i{background:#d59a35}.face-state.danger i{background:#de6262}
</style>
