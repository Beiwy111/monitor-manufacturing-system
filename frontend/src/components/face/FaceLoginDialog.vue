<template>
  <el-dialog :model-value="modelValue" title="人脸身份验证" width="min(1100px, 92vw)" top="5dvh" class="face-auth-dialog" destroy-on-close :close-on-click-modal="false" @update:model-value="close" @open="load" @closed="renderCamera = false">
    <template #header><div class="face-login-heading"><svg viewBox="0 0 32 32" fill="none" aria-hidden="true"><path d="M10 4H5v5m17-5h5v5M5 23v5h5m17-5v5h-5M11 12v3m10-3v3m-10 6c3 2 7 2 10 0M16 12v6h2" /></svg><div><h2>人脸身份验证</h2><p>确认账号，使用已绑定的人脸登录 MES</p></div></div></template>
    <div class="face-login-layout">
      <section class="face-login-preview" aria-label="人脸摄像头预览">
        <div class="face-login-preview-heading"><span>人脸采集</span><span class="face-login-local-note"><el-icon><VideoCamera /></el-icon>实时预览</span></div>
        <FaceCamera v-if="renderCamera" ref="camera" :key="account" verification :allowed="canStart" :processing="busy" :feedback="feedback" :consent-version="capabilities.consentVersion" @capture="submit" @state="cameraChanged" />
        <p class="face-login-position">请独自正视镜头，保持光线均匀、面部清晰</p>
      </section>
      <section class="face-login-controls" aria-label="账号验证流程">
        <div class="face-login-control-heading"><h3>验证登录身份</h3><span>使用已录入人脸的 MES 账号</span></div>
        <el-form label-position="top" @submit.prevent="start"><el-form-item label="MES 账号"><el-input v-model.trim="account" autocomplete="username" :maxlength="64" :disabled="busy || succeeded" placeholder="先输入已录入人脸的账号" :prefix-icon="User" /></el-form-item></el-form>
        <div class="face-login-status" :class="{ 'is-error': error || cameraState.phase === 'error', 'is-success': succeeded }" role="status" aria-live="polite"><span class="face-login-state-icon"><el-icon v-if="succeeded"><Check /></el-icon><i v-else-if="busy || cameraState.streaming || cameraState.phase === 'permission'" class="face-login-spinner" /><el-icon v-else><InfoFilled /></el-icon></span><div><strong>{{ statusTitle }}</strong><p>{{ statusMessage }}</p></div></div>
        <ol class="face-login-steps" aria-label="身份验证步骤"><li v-for="(step, index) in steps" :key="step" :class="stepState(index)" :aria-current="stepState(index) === 'active' ? 'step' : undefined"><span><el-icon v-if="stepState(index) === 'done'"><Check /></el-icon><el-icon v-else-if="stepState(index) === 'failed'"><Close /></el-icon><i v-else-if="stepState(index) === 'active'" class="face-login-spinner" /><i v-else class="face-login-step-dot" /></span>{{ step }}</li></ol>
        <el-checkbox v-model="consent" :disabled="!capabilities.loginAllowed || loading || succeeded" class="face-login-consent">我已阅读说明，同意连续检测并自动验证本次人脸</el-checkbox>
        <div class="face-login-buttons"><el-button type="primary" :disabled="!canStart || running || busy || succeeded" @click="start">{{ busy ? '正在验证' : running ? (cameraState.phase === 'permission' ? '正在开启摄像头' : '正在检测') : attempted ? '重新验证' : '开启摄像头并验证' }}</el-button><el-button v-if="running || busy" @click="cancel">停止检测</el-button></div>
        <el-button class="face-login-password" link @click="close">返回密码登录<el-icon><ArrowRight /></el-icon></el-button>
      </section>
    </div>
    <details class="face-login-privacy"><summary>隐私与采集说明<el-icon><ArrowDown /></el-icon></summary><div class="face-login-privacy-content">
      <section><h4>摄像头与检测</h4><p>确认授权并点击按钮后才开启摄像头。页面逐帧提交图像，由 CompreFace 检测面部质量；连续两次检测到稳定、清晰的单人脸后，后端对提交画面进行 RGB 静默活体检测，再与所填账号已有绑定进行匹配。两项均通过才能登录。绿色跟随框和扫描动画仅表示人脸定位与检测，不代表活体已通过。</p></section>
      <section><h4>原始图像与留存</h4><p>本次登录不会录入或替换人脸绑定。临时图像仅用于本轮检测与匹配，页面不将其写入本地存储或日志；停止或退出时清理。本机活体检测服务仅在内存中处理图像，不保存照片或特征向量。CompreFace 的图像处理和留存取决于现有部署配置。系统保留登录操作审计。</p></section>
      <section><h4>授权与撤回</h4><p>可取消勾选、停止检测或关闭窗口，立即结束采集。已录入的人脸信息可登录后在人脸信息管理中心删除。未同意时仍可使用密码登录。</p></section>
      <section><h4>安全局限与设备权限</h4><p>RGB 静默活体检测用于识别照片、屏幕翻拍等攻击，但受摄像头与光线影响，仍有误判可能；高质量照片或视频可能通过验证。建议管理员优先使用密码登录；敏感操作按现有功能要求再次验证。请使用 localhost 或 HTTPS，并允许浏览器及系统访问摄像头；设备被占用时关闭其他采集程序后重试。</p></section>
    </div></details>
  </el-dialog>
</template>
<script setup>
import '@/styles/workspace-fonts.css'
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { ArrowDown, ArrowRight, Check, Close, InfoFilled, User, VideoCamera } from '@element-plus/icons-vue'
import { faceCapabilities, createFaceChallenge, faceLogin } from '@/api/face'
import { logout as revokeToken } from '@/api/auth'
import { useUserStore } from '@/stores/user'
import FaceCamera from './FaceCamera.vue'
const props = defineProps({ modelValue: Boolean, username: { type: String, default: '' } })
const emit = defineEmits(['update:modelValue', 'success'])
const account = ref(''), consent = ref(false), error = ref(''), loading = ref(false), busy = ref(false), capabilities = ref({}), camera = ref(null), succeeded = ref(false), attempted = ref(false)
const renderCamera = ref(false), cameraOpened = ref(false)
const cameraState = ref({ phase: 'idle', streaming: false, message: '' })
const userStore = useUserStore(), steps = ['开启摄像头', '人脸检测', '活体与匹配', '登录成功']
let dialogGeneration = 0, attemptGeneration = 0, controller, pendingToken = null
const running = computed(() => cameraState.value.streaming || cameraState.value.phase === 'permission')
const canStart = computed(() => props.modelValue && !!account.value && consent.value && !!capabilities.value.loginAllowed && !busy.value && !loading.value && !succeeded.value)
const feedback = computed(() => succeeded.value ? 'success' : busy.value ? 'matching' : error.value ? 'failed' : '')
const statusTitle = computed(() => succeeded.value ? '身份验证成功' : busy.value ? '正在进行活体检测与身份匹配' : error.value ? '验证未完成' : loading.value ? '正在读取服务状态' : ({ idle: '准备验证', permission: '正在请求摄像头权限…', waiting: '等待检测人脸', 'no-face': '未检测到人脸', multiple: '检测到多张人脸', quality: '请调整拍摄条件', ready: '已检测到清晰人脸', captured: '人脸检测完成', stopped: '检测已停止', error: '检测已暂停。' })[cameraState.value.phase] || '准备验证')
const statusMessage = computed(() => succeeded.value ? '正在进入 MES 工作台' : error.value || (busy.value ? '后端正在检查画面真伪并核对账号身份，请稍候。' : loading.value ? '请稍候…' : cameraState.value.message || (capabilities.value.livenessAvailable ? '确认账号并同意采集后，将进行活体检测与身份验证。' : '确认账号并同意本次采集后，即可开始。')))
function stepState(index) {
  if (succeeded.value) return 'done'
  if (busy.value) return index < 2 ? 'done' : index === 2 ? 'active' : 'pending'
  if (error.value) return index === 2 && attempted.value ? 'failed' : 'pending'
  const phase = cameraState.value.phase
  if (phase === 'permission') return index === 0 ? 'active' : 'pending'
  if (phase === 'error') return cameraOpened.value ? (index === 0 ? 'done' : index === 1 ? 'failed' : 'pending') : index === 0 ? 'failed' : 'pending'
  if (cameraState.value.streaming) return index === 0 ? 'done' : index === 1 ? (['multiple', 'quality', 'no-face'].includes(phase) ? 'failed' : 'active') : 'pending'
  return 'pending'
}
function cameraChanged(state) { cameraState.value = !attempted.value && state.phase === 'idle' ? { ...state, message: '' } : state; if (state.streaming) cameraOpened.value = true }
function retireToken(token) { if (!token) return; if (userStore.token === token) userStore.logout(); else revokeToken(token).catch(() => {}) }
function invalidate() { attemptGeneration++; controller?.abort(); controller = null; camera.value?.cancel(); if (pendingToken) { retireToken(pendingToken); pendingToken = null }; busy.value = false }
function cancel() { invalidate(); error.value = ''; cameraState.value = { phase: 'stopped', streaming: false, message: '已停止检测。点击重新验证可再次开始。' } }
function close() { invalidate(); emit('update:modelValue', false) }
function start() { if (!canStart.value || running.value) return; error.value = ''; attempted.value = true; cameraOpened.value = false; camera.value?.start() }
watch(() => props.modelValue, open => { if (!open) { dialogGeneration++; invalidate(); consent.value = false } })
watch(consent, value => { if (!value && (running.value || busy.value)) cancel() }, { flush: 'sync' })
watch(account, () => { if (running.value || busy.value) cancel(); cameraState.value = { phase: 'idle', streaming: false, message: '' } })
async function load() {
  invalidate(); renderCamera.value = true; cameraOpened.value = false; const current = ++dialogGeneration
  account.value = props.username; consent.value = false; error.value = ''; loading.value = true; succeeded.value = false; attempted.value = false; capabilities.value = {}; cameraState.value = { phase: 'idle', streaming: false, message: '' }
  try { const result = await faceCapabilities(); if (current !== dialogGeneration) return; capabilities.value = result; if (!result.loginAllowed) error.value = result.enabled && result.configured && result.livenessRequired && !result.livenessAvailable ? '活体检测服务暂不可用，请使用密码登录。' : '当前尚未开放人脸登录，请继续使用密码登录，或联系管理员配置服务。' }
  catch (err) { if (current === dialogGeneration) error.value = err.message || '无法获取人脸服务状态，请使用密码登录。' }
  finally { if (current === dialogGeneration) loading.value = false }
}
async function submit(photo) {
  if (!canStart.value || !photo) return
  const current = ++attemptGeneration, dialog = dialogGeneration, username = account.value
  const requestController = new AbortController(); controller = requestController
  const isCurrent = () => current === attemptGeneration && dialog === dialogGeneration && props.modelValue && consent.value
  let issuedToken
  busy.value = true; error.value = ''
  try {
    const { challengeId } = await createFaceChallenge(username, requestController.signal)
    if (!isCurrent()) return
    const result = await faceLogin({ username, challengeId, imageBase64: photo, consent: true, consentVersion: capabilities.value.consentVersion }, requestController.signal)
    photo = null; issuedToken = result.token
    if (!isCurrent()) { retireToken(issuedToken); return }
    pendingToken = issuedToken
    await userStore.acceptLoginToken(issuedToken, { isCurrent, signal: requestController.signal })
    if (!isCurrent()) return
    pendingToken = null; succeeded.value = true
    await nextTick()
    // Let the success state participate in the existing dialog leave transition; no artificial delay.
    if (isCurrent()) { emit('update:modelValue', false); emit('success') }
  } catch (err) {
    if (issuedToken && userStore.token === issuedToken) retireToken(issuedToken)
    if (isCurrent()) error.value = err.message || '验证失败，请重新开始或使用密码登录。'
  } finally { photo = null; if (current === attemptGeneration) { pendingToken = null; busy.value = false; controller = null } }
}
onBeforeUnmount(invalidate)
</script>
<style scoped src="./face-login.css"></style>
