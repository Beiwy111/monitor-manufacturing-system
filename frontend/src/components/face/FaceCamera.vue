<template>
  <div class="face-camera" :class="{ 'face-camera--manual': manualCapture, 'face-camera--verification': verification }">
    <div class="face-camera__viewport" :style="{ aspectRatio }">
      <video v-show="stream" ref="video" autoplay muted playsinline aria-label="摄像头实时预览" />
      <template v-if="verification">
        <div v-if="!stream" class="face-login-placeholder" aria-hidden="true"><svg viewBox="0 0 240 280" fill="none">
          <g stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
            <circle cx="120" cy="94" r="36" fill="#ffffff60" />
            <path d="M53 218v-13c0-32 30-53 67-53s67 21 67 53v13" />
          </g>
        </svg></div>
        <div class="face-login-guide" :class="[feedback || phase, { 'has-detection': stream && box, 'is-scanning': !!stream }]" :style="stream && box ? boxStyle : {}" aria-hidden="true"><i v-for="corner in 4" :key="corner" /><div class="face-login-oval"><span v-if="stream" class="face-login-scan" /></div></div>
        <div v-if="feedback === 'success'" class="face-login-success" role="status"><svg viewBox="0 0 48 48" fill="none" aria-hidden="true"><circle cx="24" cy="24" r="22" /><path d="m14 24 7 7 14-15" /></svg><strong>身份验证成功</strong></div>
        <span class="face-login-video-label"><i :class="{ live: stream }" />{{ stream ? '摄像头已开启' : opening ? '正在请求摄像头权限' : feedback === 'matching' ? '画面已采集 · 正在验证' : feedback === 'success' ? '验证完成 · 摄像头已关闭' : '摄像头未启动' }}</span>
      </template>
      <template v-else><div v-if="stream && box" class="face-camera__box" :style="boxStyle" aria-hidden="true" /><p v-if="!stream">请独自正视镜头，保持光线均匀、面部清晰</p><span v-if="stream" class="face-camera__badge">{{ manualCapture ? (capturePending ? '正在验证照片' : '实时检测中') : `自动检测中 · ${stableFrames}/2` }}</span></template>
    </div>
    <template v-if="!verification"><p class="face-camera__status" role="status" aria-live="polite">{{ message }}</p>
    <el-alert v-if="error" :title="error" type="warning" :closable="false" show-icon />
    <div class="face-camera__actions">
      <el-button v-if="!stream && !opening" type="primary" :disabled="!allowed || processing" @click="start">{{ startLabel }}</el-button>
      <el-button v-if="manualCapture && stream" type="primary" :disabled="!allowed || processing || capturePending" :loading="capturePending" @click="capture">拍照</el-button>
      <el-button v-if="stream || opening" @click="cancel">停止检测</el-button>
      <span v-if="opening">正在请求摄像头权限…</span>
      <span v-if="processing">检测已通过，正在提交，请稍候…</span>
    </div>
    <p class="face-camera__hint"><template v-if="manualCapture">实时检测会提示面部位置；准备好后点击「拍照」。照片检测通过后，请核对照片和账号，确认后才会保存绑定。</template><template v-else>连续两次检测到清晰且位置稳定的单人脸后自动采集，无需拍摄按钮。{{ confirmationRequired ? '请核对采集照片和账号，确认后才会保存绑定。' : '采集完成后自动提交验证。' }}</template> 自动检测不代表活体检测。</p>
    <p class="face-camera__hint">Windows 11：设置 → 隐私和安全性 → 摄像头，允许桌面应用访问；同时允许浏览器站点使用摄像头。请使用 localhost 或 HTTPS。</p>
    </template>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, shallowRef, watch } from 'vue'
import { previewFace } from '@/api/face'

const props = defineProps({
  allowed: { type: Boolean, default: false },
  processing: { type: Boolean, default: false },
  manualCapture: { type: Boolean, default: false },
  verification: Boolean,
  feedback: { type: String, default: '' },
  confirmationRequired: { type: Boolean, default: false },
  consentVersion: { type: String, default: '' },
  startLabel: { type: String, default: '开始自动检测' }
})
const emit = defineEmits(['capture', 'started', 'state'])
const video = ref(null), stream = shallowRef(null), error = ref(''), opening = ref(false)
const message = ref(props.manualCapture ? '完成授权后开启摄像头，准备好后点击拍照。' : '完成授权后点击开始，将自动检测并采集画面。'), box = ref(null), stableFrames = ref(0), aspectRatio = ref('4 / 3')
const capturePending = ref(false)
const phase = ref('idle')
watch([opening, stream, message, error, phase], () => emit('state', { phase: opening.value ? 'permission' : error.value ? 'error' : phase.value, streaming: !!stream.value, message: error.value || message.value }), { flush: 'post' })
const boxStyle = computed(() => box.value ? {
  left: `${(1 - box.value.x - box.value.width) * 100}%`, top: `${box.value.y * 100}%`,
  width: `${box.value.width * 100}%`, height: `${box.value.height * 100}%`
} : {})
let generation = 0, frameTimer, deadlineTimer, requestController, frames = 0, pendingPhoto = null

function stop() {
  phase.value = 'idle'
  generation++
  clearTimeout(frameTimer); clearTimeout(deadlineTimer)
  requestController?.abort(); requestController = null
  pendingPhoto = null; capturePending.value = false
  stream.value?.getTracks().forEach(track => track.stop())
  stream.value = null; box.value = null; stableFrames.value = 0
  if (video.value) video.value.srcObject = null
  opening.value = false
}
function cancel() { stop(); phase.value = 'stopped'; message.value = '已停止检测。点击开始可重新检测。' }
function active(current) { return current === generation && props.allowed && !props.processing && !document.hidden && !!stream.value }
function validBox(value) {
  return value && ['x', 'y', 'width', 'height'].every(key => Number.isFinite(value[key])) &&
    value.x >= 0 && value.y >= 0 && value.width > 0 && value.height > 0 &&
    value.x + value.width <= 1.001 && value.y + value.height <= 1.001
}
function stable(previous, current) {
  if (!previous) return false
  const width = Math.max(0, Math.min(previous.x + previous.width, current.x + current.width) - Math.max(previous.x, current.x))
  const height = Math.max(0, Math.min(previous.y + previous.height, current.y + current.height) - Math.max(previous.y, current.y))
  const intersection = width * height
  return intersection / (previous.width * previous.height + current.width * current.height - intersection) >= 0.65
}
function snapshot() {
  const element = video.value
  if (!element?.videoWidth || !element.videoHeight) return null
  const scale = Math.min(1, 1280 / element.videoWidth, 960 / element.videoHeight)
  const canvas = document.createElement('canvas')
  canvas.width = Math.round(element.videoWidth * scale); canvas.height = Math.round(element.videoHeight * scale)
  canvas.getContext('2d').drawImage(element, 0, 0, canvas.width, canvas.height)
  return canvas.toDataURL('image/jpeg', 0.9)
}
function capture() {
  if (!props.manualCapture || !active(generation) || capturePending.value) return
  try {
    // Freeze the click-time frame, even when live detection is still in flight.
    pendingPhoto = snapshot()
    if (!pendingPhoto) { message.value = '画面尚未准备好，请稍后拍照。'; return }
    capturePending.value = true
    clearTimeout(frameTimer)
    message.value = '正在验证本次拍摄的照片…'
    if (!requestController) inspect(generation)
  } catch {
    pendingPhoto = null; capturePending.value = false
    error.value = '无法采集当前画面，请停止后重新开启摄像头。'
  }
}
async function inspect(current) {
  if (!active(current)) return
  if (!props.manualCapture && frames >= 30) { stop(); phase.value = 'stopped'; message.value = '本轮检测已结束，请调整光线和位置后重新开始。'; return }
  const explicitCapture = pendingPhoto !== null
  let photo = pendingPhoto, controller = null, delay = 900
  pendingPhoto = null
  try {
    if (!explicitCapture) photo = snapshot()
    if (!photo) { delay = 300; return }
    frames++
    controller = new AbortController(); requestController = controller
    const result = await previewFace({ imageBase64: photo, consent: true, consentVersion: props.consentVersion }, controller.signal)
    if (!active(current)) return
    // A queued manual snapshot takes priority over this older live result.
    if (pendingPhoto !== null) return
    if (result.ready && validBox(result.box)) {
      phase.value = 'ready'
      stableFrames.value = stable(box.value, result.box) ? stableFrames.value + 1 : 1
      box.value = result.box
      message.value = props.manualCapture ? '已检测到清晰人脸，准备好后点击拍照。' : `已检测到清晰人脸，请保持稳定（${stableFrames.value}/2）`
      if (explicitCapture || (!props.manualCapture && stableFrames.value >= 2)) {
        const capturedBox = { ...box.value }
        stop(); message.value = props.manualCapture ? '照片检测通过，请核对照片和账号后确认绑定。' : props.confirmationRequired ? '已自动采集，请核对照片和账号后确认绑定。' : '检测已通过，正在自动提交。'
        phase.value = 'captured'
        emit('capture', photo, capturedBox)
        return
      }
    } else {
      stableFrames.value = 0; box.value = null
      message.value = result.message || '未检测到合适的人脸，请调整位置和光线。'
      phase.value = /未检测到人脸/.test(result.message || '') ? 'no-face' : /只能有一张|多张/.test(result.message || '') ? 'multiple' : 'quality'
    }
  } catch (err) {
    if (!active(current)) return
    stop(); error.value = err.message || '人脸检测暂不可用，请稍后重新开始。'
    message.value = '检测已暂停。'
  } finally {
    photo = null
    if (requestController === controller) requestController = null
    if (active(current)) {
      if (explicitCapture) capturePending.value = false
      // Both live detection and the queued click frame share one serial lane.
      frameTimer = setTimeout(() => inspect(current), pendingPhoto !== null ? 0 : delay)
    }
  }
}
async function start() {
  if (!props.allowed || props.processing || opening.value || stream.value || document.hidden) return
  stop(); error.value = ''; message.value = '正在开启摄像头…'; frames = 0
  if (!window.isSecureContext || !navigator.mediaDevices?.getUserMedia) {
    error.value = '当前地址无法使用摄像头，请通过 localhost 或 HTTPS 访问。'
    return
  }
  opening.value = true
  const current = ++generation
  deadlineTimer = setTimeout(() => {
    if (current !== generation) return
    stop(); error.value = '摄像头开启超时，请检查设备与权限后重试。'
  }, 15000)
  let acquired
  try {
    acquired = await navigator.mediaDevices.getUserMedia({ video: { facingMode: 'user', width: { ideal: 640 }, height: { ideal: 480 } }, audio: false })
    if (current !== generation || !props.allowed || document.hidden) { acquired.getTracks().forEach(track => track.stop()); return }
    stream.value = acquired
    await nextTick()
    if (!video.value || current !== generation) { acquired.getTracks().forEach(track => track.stop()); return }
    video.value.srcObject = acquired
    await video.value.play()
    if (!active(current)) { acquired.getTracks().forEach(track => track.stop()); return }
    aspectRatio.value = `${video.value.videoWidth || 640} / ${video.value.videoHeight || 480}`
    message.value = '正在检测，请独自正视镜头…'
    phase.value = 'waiting'
    emit('started')
    clearTimeout(deadlineTimer)
    deadlineTimer = setTimeout(() => { if (active(current)) { stop(); phase.value = 'stopped'; message.value = '检测超过一分钟，已自动停止，请调整后重新开始。' } }, 60000)
    frameTimer = setTimeout(() => inspect(current), 350)
  } catch (err) {
    acquired?.getTracks().forEach(track => track.stop())
    if (current !== generation) return
    stop()
    error.value = ({ NotAllowedError: '摄像头权限未授予，请检查浏览器与 Windows 摄像头权限。', NotFoundError: '未找到可用摄像头。', NotReadableError: '摄像头被其他程序占用，请关闭占用程序后重试。' })[err.name] || '摄像头启动失败，请检查设备后重试。'
  } finally { if (current === generation) opening.value = false }
}
function hidden() { if (document.hidden && (stream.value || opening.value)) cancel() }
watch(() => props.allowed, allowed => {
  if (!allowed) { stop(); message.value = props.processing ? '检测已通过，正在自动提交。' : '已停止检测。完成授权后可重新开始。' }
}, { flush: 'sync' })
watch(() => props.consentVersion, () => { stop(); message.value = '授权说明已更新，请重新确认后开启摄像头。' }, { flush: 'sync' })
watch(() => props.processing, (processing, previous) => {
  if (processing) stop()
  if (!processing && previous) message.value = '本轮检测已结束，需要重试时请重新开始。'
})
onMounted(() => document.addEventListener('visibilitychange', hidden))
onBeforeUnmount(() => { stop(); document.removeEventListener('visibilitychange', hidden) })
defineExpose({ start, cancel })
</script>

<style scoped>
.face-camera { margin-top: 14px; min-width: 0; }
.face-camera__viewport { position: relative; box-sizing: border-box; display: flex; align-items: center; justify-content: center; width: 100%; max-width: 440px; margin: auto; background: #fff; border: 1px solid #dbe3ef; border-radius: 12px; overflow: hidden; }
.face-camera--manual .face-camera__viewport { max-width: 760px; }
.face-camera__viewport video { position: absolute; inset: 0; display: block; width: 100%; height: 100%; object-fit: contain; transform: scaleX(-1); }
.face-camera__viewport p { padding: 24px; color: #64748b; text-align: center; line-height: 1.8; }
.face-camera__box { position: absolute; box-sizing: border-box; border: 3px solid #34d399; border-radius: 12px; pointer-events: none; }
.face-camera__badge { position: absolute; left: 12px; bottom: 12px; padding: 5px 10px; border-radius: 20px; color: white; background: #0f172acc; font-size: 12px; }
.face-camera__status { min-height: 22px; color: #334155; font-size: 13px; line-height: 1.6; text-align: center; }
.face-camera__actions { display: flex; align-items: center; justify-content: center; flex-wrap: wrap; margin-top: 12px; gap: 10px; font-size: 13px; }
.face-camera__hint { color: #64748b; font-size: 12px; line-height: 1.7; }
</style>
<style scoped src="./face-login-camera.css"></style>
