<template>
  <el-dialog :model-value="modelValue" title="人脸信息管理中心" width="min(1200px, 96vw)" top="5vh" class="face-center-dialog" destroy-on-close :close-on-click-modal="false" :close-on-press-escape="!busy && !selected" :show-close="!busy" @update:model-value="emit('update:modelValue', $event)" @open="open">
    <template #header><div class="face-center-heading"><div class="face-center-icon"><el-icon :size="24"><UserFilled /></el-icon></div><div><h2>人脸信息管理中心</h2></div></div></template>
    <div class="face-center-shell">
    <nav class="face-center-nav" aria-label="人脸管理视图">
      <span class="face-nav-label">身份管理</span>
      <button :class="{ active: section === 'self' && !['audit', 'service'].includes(stage) }" :disabled="busy" @click="showSelf"><el-icon><User /></el-icon>我的人脸信息</button>
      <button v-if="isAdmin" :class="{ active: section === 'people' }" :disabled="busy" @click="showPeople"><el-icon><Collection /></el-icon>人员管理</button>
      <button :class="{ active: section === 'self' && stage === 'audit' }" :disabled="busy" @click="showOwnAudit"><el-icon><Document /></el-icon>操作审计</button>
      <button :class="{ active: section === 'self' && stage === 'service' }" :disabled="busy" @click="showService"><el-icon><Connection /></el-icon>识别服务状态</button>
    </nav>
    <div class="face-center-body" :class="{ 'is-directory': section === 'people' && stage === 'overview' }">
      <el-alert v-if="notice" :title="notice" type="success" :closable="true" show-icon @close="notice = ''" />
      <div v-if="section === 'people'" v-show="stage === 'overview'" class="face-directory-workspace">
        <FacePeoplePanel ref="directory" :current-user-id="user.userInfo?.userId" :selected-id="selected" :capture-available="!!capabilities.enabled && !!capabilities.configured" @select="selectPerson" />
        <Transition name="face-drawer"><FacePersonDrawer v-if="selected && stage === 'overview'" :status="status" :loading="loading" :error="error" :can-capture="canCapture" :can-delete="canDelete" :is-self="!otherUser" :unavailable-reason="unavailableReason" :audit-revision="directoryRevision" @close="closePerson" @action="personAction" /></Transition>
      </div>
      <template v-if="section !== 'people' || stage !== 'overview'">
        <div v-if="selected" class="face-target-strip"><el-button link type="primary" :disabled="busy" @click="showPeople"><el-icon><ArrowLeft /></el-icon>返回人员列表</el-button><strong>{{ account.realName || account.username || targetName }}</strong><span>{{ account.username }} · ID {{ selected }}</span></div>
        <el-alert v-if="error" :title="error" type="error" :closable="false" show-icon />
        <div v-if="loading" class="face-loading"><el-skeleton :rows="7" animated /></div>
        <div v-else-if="!status" class="face-empty"><el-empty description="暂时无法读取人脸信息" /><el-button @click="load">重新加载</el-button></div>
        <template v-else>
          <div v-if="stage !== 'overview' && stage !== 'service' && !(section === 'self' && stage === 'audit')" class="face-stage-back"><el-button :disabled="busy" @click="stage = 'overview'">返回详情</el-button><span>{{ account.username }} · {{ account.realName || '未填写姓名' }}</span></div>
          <FaceCapturePanel v-if="stage === 'capture' || stage === 'test'" :key="String(selected || 'me') + stage" :account="account" :capabilities="capabilities" :target-user-id="otherUser ? selected : null" :testing="stage === 'test'" :available="canCapture" @busy="busy = $event" @saved="saved" />
          <FaceAuditPanel v-else-if="stage === 'audit'" :user-id="otherUser ? selected : null" />
          <section v-else-if="stage === 'service'" class="face-service-card face-service-page"><div class="face-card-title"><h3>CompreFace 服务</h3><el-button link type="primary" :loading="checkingService" @click="checkService">检查连接</el-button></div><div class="face-service-state"><span class="face-service-dot" :class="{ online: service?.state === 'AVAILABLE' }" /><strong>{{ serviceLabel }}</strong><small v-if="service?.checkedAt">{{ faceTime(service.checkedAt) }}</small></div><p>{{ service?.message || '点击检查连接，读取服务实际状态。' }}</p><el-alert v-if="status.serviceMismatch" title="当前绑定属于另一服务配置。请恢复原服务地址及密钥后更新或清理。" type="warning" :closable="false" /><p v-if="!capabilities.enabled || !capabilities.configured">仍可删除已有绑定；识别服务恢复后继续清理远端样本。</p></section>
          <div v-else class="face-overview-grid">
            <section class="face-identity-card">
              <div class="face-card-title"><h3>人脸身份</h3><el-tag :type="bindingState.type" effect="light">{{ bindingState.text }}</el-tag></div>
              <div class="face-binding-visual" aria-label="人脸绑定状态，不是历史人脸照片"><div class="face-binding-symbol"><el-icon :size="62"><User /></el-icon><span class="face-binding-check" :class="{ active: status.enrolled }"><el-icon><Check v-if="status.enrolled" /><Minus v-else /></el-icon></span></div><strong>{{ status.enrolled ? '已建立人脸绑定' : status.state === 'ENROLLING' ? '人脸信息正在更新' : '尚未绑定人脸' }}</strong><span>此处不展示历史原图</span><p>此处展示绑定状态。重新采集后可预览本次照片。</p></div>
              <div class="face-card-meta"><div><span>绑定账号</span><strong>{{ account.username }}</strong></div><div><span>模板版本</span><strong>{{ status.bindingRevision ? `V${status.bindingRevision}` : '—' }}</strong></div></div>
              <div class="face-primary-actions"><el-button type="primary" :disabled="!canCapture" @click="stage = 'capture'">{{ status.enrolled ? '更新人脸信息' : '录入人脸信息' }}</el-button><el-button :disabled="!canCapture" @click="stage = 'capture'">重新采集</el-button></div>
              <el-button v-if="!otherUser" class="face-match-button" link type="primary" :disabled="!canCapture || !status.enrolled" @click="stage = 'test'">匹配测试</el-button>
              <p v-if="!canCapture" class="face-operation-hint">{{ unavailableReason }}</p>
            </section>
            <div class="face-details-stack">
              <section class="face-info-card"><div class="face-card-title"><h3>账号信息</h3><el-button link type="primary" @click="stage = 'audit'">操作记录</el-button></div><dl class="face-account-grid"><div><dt>所属账号</dt><dd>{{ account.username }}</dd></div><div><dt>用户姓名</dt><dd>{{ account.realName || '未填写' }}</dd></div><div><dt>用户角色</dt><dd>{{ account.roleName || '未分配' }}</dd></div><div><dt>所属部门</dt><dd>{{ account.department || '未分配' }}</dd></div><div><dt>授权时间</dt><dd>{{ faceTime(status.consentAt) }}</dd></div><div><dt>最近更新时间</dt><dd>{{ faceTime(status.updatedAt) }}</dd></div><div><dt>绑定状态</dt><dd>{{ bindingState.text }}<span v-if="status.pendingCleanup"> · {{ status.pendingCleanup }} 项待清理</span></dd></div><div><dt>绑定版本</dt><dd>{{ status.bindingRevision || '—' }}</dd></div></dl></section>
              <section class="face-service-card"><div class="face-card-title"><h3>CompreFace 服务</h3><el-button link type="primary" :loading="checkingService" @click="checkService">检查连接</el-button></div><div class="face-service-state"><span class="face-service-dot" :class="{ online: service?.state === 'AVAILABLE' }" /><strong>{{ serviceLabel }}</strong><small v-if="service?.checkedAt">{{ faceTime(service.checkedAt) }}</small></div><p>{{ service?.message || '点击检查连接，读取服务实际状态。' }}</p><el-alert v-if="status.serviceMismatch" title="当前绑定属于另一服务配置。请恢复原服务地址及密钥后更新或清理。" type="warning" :closable="false" /><p v-if="!capabilities.enabled || !capabilities.configured">仍可删除已有绑定；识别服务恢复后继续清理远端样本。</p></section>
              <section class="face-danger-card"><div><h3>删除人脸信息</h3><p>仅撤销人脸登录，账号和密码登录不受影响。</p><p v-if="status.pendingCleanup" class="face-cleanup-note">尚有 {{ status.pendingCleanup }} 项远端样本待清理，不能视为数据已完全删除。</p></div><el-button type="danger" plain :disabled="!canDelete" @click="openDelete">{{ status.enrolled ? '删除人脸绑定' : status.pendingCleanup ? '重试远端清理' : '删除人脸绑定' }}</el-button></section>
            </div>
          </div>
        </template>
      </template>
      <div v-if="section !== 'people' && stage !== 'audit'" class="face-center-footnote"><el-icon><InfoFilled /></el-icon><span>登录活体检查与本页录入、匹配测试分别执行。请保留密码登录方式；敏感操作须身份验证并记录审计。</span></div>
    </div>
    </div>

  </el-dialog>
  <el-dialog class="face-center-confirmation" v-model="deleteVisible" :title="retryCleanup ? '重试远端清理' : '删除人脸绑定'" width="min(460px, 94vw)" append-to-body :close-on-click-modal="false" :close-on-press-escape="!busy" :show-close="!busy" @closed="clearDelete">
    <div class="face-delete-target"><strong>{{ account.realName || account.username }}</strong><span>{{ account.username }} · ID {{ account.userId }}</span></div><p class="face-delete-explain">{{ retryCleanup ? '重新请求清理对应人脸样本，后台重试间隔仍然有效。' : '确认后将撤销此账号的人脸登录并请求删除对应样本，不会删除账号或影响密码登录。' }}</p>
    <el-alert v-if="deleteError" :title="deleteError" type="error" :closable="false" show-icon />
    <el-form label-position="top" @submit.prevent="remove"><el-form-item :label="otherUser ? '验证当前管理员密码（不是目标用户密码）' : '验证当前登录账号密码'"><el-input v-model="deletePassword" type="password" show-password autocomplete="current-password" :maxlength="128" :disabled="busy" placeholder="输入当前登录账号密码" /></el-form-item><el-checkbox v-model="deleteConfirmed" :disabled="busy">我确认删除以上账号的人脸绑定</el-checkbox></el-form>
    <template #footer><el-button :disabled="busy" @click="deleteVisible = false">取消</el-button><el-button type="danger" :loading="busy" :disabled="!deletePassword || !deleteConfirmed || busy" @click="remove">{{ retryCleanup ? '确认重试' : '确认删除' }}</el-button></template>
  </el-dialog>
</template>
<script setup>
import '@/styles/workspace-fonts.css'
import { computed, nextTick, ref, watch } from 'vue'
import { ArrowLeft, Check, Collection, Connection, Document, InfoFilled, Minus, User, UserFilled } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import { deleteFace, faceCapabilities, faceServiceStatus, faceStatus } from '@/api/face'
import FacePeoplePanel from './FacePeoplePanel.vue'
import FacePersonDrawer from './FacePersonDrawer.vue'
import FaceAuditPanel from './FaceAuditPanel.vue'
import FaceCapturePanel from './FaceCapturePanel.vue'
import { faceState, faceTime } from './facePresentation'
const props = defineProps({ modelValue: Boolean, targetUserId: { type: [Number, String], default: null }, targetName: { type: String, default: '' } })
const emit = defineEmits(['update:modelValue'])
const user = useUserStore(), section = ref('self'), selected = ref(null), stage = ref('overview'), status = ref(null), capabilities = ref({}), service = ref(null)
const loading = ref(false), checkingService = ref(false), busy = ref(false), error = ref(''), notice = ref(''), directoryRevision = ref(0)
const directory = ref(null)
const deleteVisible = ref(false), deletePassword = ref(''), deleteConfirmed = ref(false), deleteError = ref(''), retryCleanup = ref(false)
const isAdmin = computed(() => user.roleKey === 'admin')
const otherUser = computed(() => selected.value != null && String(selected.value) !== String(user.userInfo?.userId))
const account = computed(() => status.value?.account || (otherUser.value ? { userId: selected.value, realName: props.targetName } : user.userInfo || {}))
const bindingState = computed(() => faceState(status.value))
const canCapture = computed(() => !!status.value && !!capabilities.value.enabled && !!capabilities.value.configured && status.value.state !== 'ENROLLING' && !status.value.pendingCleanup && !status.value.serviceMismatch && account.value.accountStatus !== 0)
const canDelete = computed(() => !!status.value && status.value.state !== 'ENROLLING' && (status.value.enrolled || status.value.pendingCleanup > 0))
const unavailableReason = computed(() => status.value?.state === 'ENROLLING' ? '正在更新人脸，请稍后刷新状态。' : status.value?.pendingCleanup ? '旧样本仍待清理，完成后可重新采集。' : status.value?.serviceMismatch ? '请先恢复绑定对应的识别服务配置。' : account.value.accountStatus === 0 ? '该账号已停用，不能录入人脸。' : '识别服务未启用或未配置，暂不能采集。')
const serviceLabel = computed(() => checkingService.value ? '正在检查…' : ({ AVAILABLE: '识别接口可连接', UNAVAILABLE: '连接异常', DISABLED: '服务未启用', NOT_CONFIGURED: '服务未配置' })[service.value?.state] || '尚未检查')
let generation = 0, serviceGeneration = 0, returnFocus = null
function clearDelete() { deletePassword.value = ''; deleteConfirmed.value = false; deleteError.value = '' }
function resetContext() { generation++; stage.value = 'overview'; status.value = null; error.value = ''; notice.value = ''; deleteVisible.value = false; clearDelete() }
function open() { resetContext(); selected.value = isAdmin.value && props.targetUserId != null && String(props.targetUserId) !== String(user.userInfo?.userId) ? props.targetUserId : null; section.value = selected.value ? 'people' : 'self'; load(); checkService() }
watch(() => props.modelValue, visible => { if (!visible) { resetContext(); serviceGeneration++; service.value = null } })
watch(() => props.targetUserId, () => { if (props.modelValue && !busy.value) open() })
watch([() => user.userInfo?.userId, () => user.roleKey], () => { if (props.modelValue) { resetContext(); emit('update:modelValue', false) } })
function showSelf() { if (busy.value) return; resetContext(); selected.value = null; section.value = 'self'; load() }
async function showPeople() {
  if (busy.value || !isAdmin.value) return
  resetContext(); selected.value = null; section.value = 'people'
  if (capabilities.value.configured === undefined) {
    const current = generation
    try { const data = await faceCapabilities(); if (current === generation && props.modelValue) capabilities.value = data } catch { /* Details load retries capabilities before any capture. */ }
  }
}
function closePerson() { if (busy.value || deleteVisible.value) return; resetContext(); selected.value = null; nextTick(() => { if (returnFocus?.isConnected) returnFocus.focus({ preventScroll: true }) }) }
function showOwnAudit() { showSelf(); stage.value = 'audit' }
function showService() { showSelf(); stage.value = 'service'; checkService() }
function personAction(action) { if (busy.value) return; if (action === 'delete') openDelete(); else if (action === 'audit') stage.value = 'audit'; else if (action === 'capture' && canCapture.value) stage.value = 'capture'; else if (action === 'test' && !otherUser.value && canCapture.value && status.value?.enrolled) stage.value = 'test' }
async function selectPerson(row, action) { if (!isAdmin.value || busy.value) return; returnFocus = document.activeElement; resetContext(); selected.value = row.account.userId; const ok = await load(); if (!ok) return; personAction(action) }
async function load() {
  const current = ++generation, target = otherUser.value ? selected.value : null
  loading.value = true; error.value = ''
  try { const [caps, data] = await Promise.all([faceCapabilities(), faceStatus(target)]); if (current !== generation || !props.modelValue) return false; capabilities.value = caps; status.value = data; return true }
  catch (err) { if (current === generation) { status.value = null; error.value = err.message || '人脸信息加载失败' }; return false }
  finally { if (current === generation) loading.value = false }
}
async function checkService() {
  const current = ++serviceGeneration; checkingService.value = true
  try { const data = await faceServiceStatus(); if (current === serviceGeneration) service.value = data }
  catch { if (current === serviceGeneration) service.value = { state: 'UNAVAILABLE', message: '无法获取服务状态，请稍后重试。' } }
  finally { if (current === serviceGeneration) checkingService.value = false }
}
function saved(data) { status.value = data; stage.value = 'overview'; if (section.value === 'people') { directoryRevision.value++; directory.value?.refresh(selected.value) }; notice.value = data.pendingCleanup ? '人脸信息已保存，旧样本正在清理。' : '人脸信息已保存。' }
function openDelete() { if (!canDelete.value || busy.value) return; clearDelete(); retryCleanup.value = !status.value.enrolled; deleteVisible.value = true }
async function remove() {
  if (busy.value || !deletePassword.value || !deleteConfirmed.value || !canDelete.value) return
  const current = generation, target = otherUser.value ? selected.value : null
  busy.value = true; deleteError.value = ''
  try { const data = await deleteFace(deletePassword.value, target); if (current !== generation || !props.modelValue) return; status.value = data; deleteVisible.value = false; directoryRevision.value++; directory.value?.refresh(selected.value); notice.value = data.pendingCleanup ? '本地绑定已撤销，远端数据待清理。服务恢复后会继续重试。' : '人脸绑定已删除，识别服务已确认样本清理。密码登录不受影响。' }
  catch (err) { if (current === generation) deleteError.value = err.message || '删除失败，请重试' }
  finally { deletePassword.value = ''; deleteConfirmed.value = false; busy.value = false }
}
</script>
<style scoped src="./face-center.css"></style>
