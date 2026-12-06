<template>
  <section class="face-capture-panel">
    <div class="capture-heading"><div><h3>{{ testing ? '匹配测试' : '采集与更新人脸' }}</h3><p>{{ testing ? '仅比较当前账号，不修改绑定或创建登录会话。' : '开启摄像头 → 拍照检测 → 核对照片 → 确认保存' }}</p></div><el-tag :type="photo ? 'warning' : 'info'">{{ busy ? '保存中' : photo ? '待确认' : '待采集' }}</el-tag></div>
    <el-alert v-if="error" :title="error" type="error" :closable="false" show-icon />
    <div class="capture-grid">
      <div class="capture-stage">
        <FaceCamera v-if="!photo && !comparisonFrame" :key="cameraKey" :manual-capture="!testing" :confirmation-required="!testing" :allowed="allowed" :processing="busy" :consent-version="capabilities.consentVersion" :start-label="testing ? '开始匹配测试' : '开启摄像头'" @capture="onCapture" @started="error = ''" />
        <figure v-else class="capture-preview"><img :src="photo || comparisonFrame" :alt="testing ? '本次匹配测试实际发送的画面，仅保存在页面内存中' : '本次采集照片，确认后才会保存'" /><figcaption>{{ testing ? '本次测试实际使用的照片，仅保留在本次页面内存中。' : '请核对照片与右侧目标账号，尚未提交保存。' }}</figcaption></figure>
        <div v-if="comparison" class="capture-comparison" role="status"><span>匹配分数 <strong>{{ comparison.similarity.toFixed(5) }}</strong></span><span>当前阈值 <strong>{{ comparison.threshold.toFixed(5) }}</strong></span><el-tag :type="comparison.matched ? 'success' : 'info'">{{ comparison.matched ? '通过' : '拒绝' }}</el-tag></div>
        <div v-if="photo || comparisonFrame" class="capture-actions"><el-button :disabled="busy" @click="retake">重新拍摄</el-button></div>
      </div>
      <aside class="capture-checklist">
        <span class="capture-eyebrow">本次操作的目标账号</span><h3>{{ account.realName || account.username }}</h3><p class="capture-account">{{ account.username }} <span>· ID {{ account.userId }}</span></p>
        <p class="capture-notice">{{ delegated ? '由管理员代为操作。必须取得目标用户的明确授权，操作将记录你的身份与目标账号。' : '仅管理当前登录账号。更新失败时，原有人脸绑定会保留。' }}</p>
        <el-checkbox v-if="delegated" v-model="targetConfirmed" :disabled="busy">我确认正在为此目标账号采集人脸</el-checkbox>
        <el-form label-position="top" @submit.prevent><el-form-item :label="delegated ? '当前管理员密码' : '当前账号密码'"><el-input v-model="password" type="password" show-password autocomplete="current-password" :maxlength="128" placeholder="输入当前登录账号密码" :disabled="busy" /></el-form-item></el-form>
        <el-checkbox v-model="consent" :disabled="busy || !available">{{ testing ? '我已取得本次参与者授权，同意连续检测并进行匹配测试' : delegated ? '目标用户已知情并明确授权本次人脸采集与更新' : '我已阅读说明，同意采集并在确认后保存本人人脸' }}</el-checkbox>
        <el-collapse class="capture-privacy"><el-collapse-item title="查看人脸信息使用说明" name="notice"><p>{{ capabilities.notice }}</p></el-collapse-item></el-collapse>
        <template v-if="photo"><el-checkbox v-model="confirmed" :disabled="busy">我确认照片中的人脸属于以上账号本人</el-checkbox><el-button type="primary" class="capture-save" :loading="busy" :disabled="!canSave" @click="save">确认保存</el-button></template>
        <p class="capture-warning">录入与匹配测试不执行活体检查。人脸检测通过不代表已完成活体认证；登录须另行通过活体与身份验证。</p>
      </aside>
    </div>
  </section>
</template>
<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { enrollFace, testFaceMatch } from '@/api/face'
import FaceCamera from './FaceCamera.vue'
const props = defineProps({ account: { type: Object, required: true }, capabilities: { type: Object, required: true }, targetUserId: { type: [Number, String], default: null }, testing: Boolean, available: Boolean })
const emit = defineEmits(['saved', 'busy'])
const password = ref(''), consent = ref(false), targetConfirmed = ref(false), confirmed = ref(false), photo = ref(''), error = ref(''), busy = ref(false), comparison = ref(null), comparisonFrame = ref(''), cameraKey = ref(0)
const delegated = computed(() => props.targetUserId != null)
const allowed = computed(() => props.available && !!password.value && consent.value && (!delegated.value || targetConfirmed.value) && !busy.value)
const canSave = computed(() => allowed.value && !!photo.value && confirmed.value && !props.testing)
let generation = 0
function clearImage() { photo.value = ''; confirmed.value = false; comparisonFrame.value = ''; comparison.value = null }
function retake() { clearImage(); cameraKey.value++; error.value = '' }
watch([password, consent, targetConfirmed], () => { if (!busy.value) { clearImage(); cameraKey.value++ } }, { flush: 'sync' })
watch(() => props.account.userId, () => { generation++; clearImage(); password.value = ''; consent.value = false; targetConfirmed.value = false; cameraKey.value++ })
onBeforeUnmount(() => { generation++; clearImage(); password.value = ''; consent.value = false })
function onCapture(frame) { if (!allowed.value) return; if (props.testing) { runTest(frame); return }; photo.value = frame; confirmed.value = false }
async function save() {
  if (!canSave.value) return
  const current = generation, targetId = delegated.value ? props.targetUserId : null
  const body = { imageBase64: photo.value, password: password.value, consent: true, consentVersion: props.capabilities.consentVersion }
  if (delegated.value) { body.targetUserId = Number(props.account.userId); body.subjectConsent = true }
  busy.value = true; emit('busy', true); error.value = ''
  try { const status = await enrollFace(body, targetId); if (current === generation) emit('saved', status) }
  catch (err) { if (current === generation) error.value = err.message || '保存失败，原绑定未被替换，请重新采集后重试。' }
  finally { body.imageBase64 = ''; body.password = ''; clearImage(); password.value = ''; consent.value = false; busy.value = false; emit('busy', false) }
}
async function runTest(frame) {
  if (delegated.value || busy.value) return
  const current = generation; busy.value = true; emit('busy', true); error.value = ''
  try { const result = await testFaceMatch({ imageBase64: frame, password: password.value, consent: true, consentVersion: props.capabilities.consentVersion }); if (current === generation) { comparison.value = result; comparisonFrame.value = frame } }
  catch (err) { if (current === generation) error.value = err.message || '匹配测试失败' }
  finally { password.value = ''; frame = null; busy.value = false; emit('busy', false) }
}
</script>
<style scoped>
.capture-heading { display:flex; justify-content:space-between; align-items:center; gap:12px; margin-bottom:20px; }.capture-heading h3 { margin:0 0 6px; font-size:18px; }.capture-heading p { margin:0; color:#64748b; font-size:13px; }.capture-grid { display:grid; grid-template-columns:minmax(0,1.7fr) minmax(260px,1fr); gap:24px; }.capture-stage { min-width:0; padding:18px; border:1px solid #e2e8f0; border-radius:14px; background:#f8fafc; }.capture-checklist { padding:22px; background:white; border:1px solid #e2e8f0; border-radius:14px; }.capture-eyebrow { color:#64748b; font-size:12px; }.capture-checklist h3 { margin:10px 0 7px; font-size:21px; }.capture-account { margin:0 0 18px; color:#334155; overflow-wrap:anywhere; }.capture-account span { color:#94a3b8; font-size:12px; }.capture-notice,.capture-warning { font-size:12px; color:#64748b; line-height:1.8; }.capture-warning { color:#a16207; margin:18px 0 0; }.capture-checklist .el-form { margin:20px 0 10px; }.capture-checklist .el-checkbox { height:auto; white-space:normal; align-items:flex-start; margin:8px 0; }.capture-checklist :deep(.el-checkbox__label) { white-space:normal; line-height:1.7; }.capture-checklist :deep(.el-checkbox__input) { margin-top:4px; }.capture-privacy { margin:14px 0; }.capture-privacy p { color:#64748b; font-size:12px; line-height:1.8; margin:0; }.capture-save { width:100%; margin:15px 0 0; }.capture-preview { margin:0; }.capture-preview img { width:100%; display:block; max-height:410px; object-fit:contain; transform:scaleX(-1); border-radius:10px; }.capture-preview figcaption { color:#64748b; font-size:12px; margin-top:12px; line-height:1.7; }.capture-actions { text-align:center; margin-top:18px; }.capture-comparison { display:flex; flex-wrap:wrap; align-items:center; justify-content:center; gap:18px; padding:18px 0; font-size:13px; }.capture-comparison strong { display:block; margin-top:6px; font-size:22px; }
@media(max-width:760px) { .capture-grid { grid-template-columns:minmax(0,1fr); }.capture-checklist { order:-1; }.capture-stage,.capture-checklist { padding:14px; }.capture-heading { align-items:flex-start; } }
</style>
