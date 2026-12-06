import { artifactPath } from '../artifactPath.mjs'
import { test, expect } from '@playwright/test'

// UI contract tests only. No webcam or real biometric is accessed; all /api requests are intercepted.
const session = { userId: 901, username: 'fiction_ui_admin', realName: '虚构测试管理员', roleId: 1, roleCode: 'ADMIN', roleName: '管理员' }
const capabilities = { enabled: true, configured: true, loginAllowed: true, demoOnly: true, livenessRequired: true, livenessAvailable: true, livenessMethod: 'RGB_PASSIVE', consentVersion: 'face-demo-2026-11-v5', notice: '合成测试环境：仅处理程序生成的非人脸图案，不能作为真实识别验收。' }
const readyFrame = { ready: true, message: '清晰人脸', box: { x: 0.25, y: 0.2, width: 0.4, height: 0.5 } }
const loginConsent = '我已阅读说明，同意连续检测并自动验证本次人脸'

test.beforeEach(async ({ page }) => {
  // Existing optional web fonts must not make local auth checks depend on Internet availability.
  await page.route(url => url.protocol === 'https:', route => route.abort())
})

test('wide verification keeps camera controls visible and privacy details collapsed', async ({ page }) => {
  await mockApi(page)
  await page.setViewportSize({ width: 1280, height: 800 })
  await page.goto('/login')
  await page.getByRole('button', { name: '人脸登录', exact: true }).click()
  const dialog = page.locator('.face-auth-dialog')
  await expect(dialog).toBeVisible()
  expect((await dialog.boundingBox()).width).toBeGreaterThan(1000)
  await expect(page.getByRole('button', { name: '开启摄像头并验证', exact: true })).toBeDisabled()
  await expect(dialog.locator('.face-login-safety')).toHaveCount(0)
  expect(await dialog.locator('.el-dialog__body').evaluate(el => el.scrollHeight <= el.clientHeight + 1)).toBeTruthy()
  await expect(dialog.locator('.face-login-scan')).toHaveCount(0)
  await page.getByText('隐私与采集说明', { exact: true }).click()
  await expect(dialog.getByText('原始图像与留存', { exact: true })).toBeVisible()
  await expect(dialog.getByText('照片或视频可能通过验证', { exact: false })).toBeVisible()
})

async function mockApi(page, options = {}) {
  const calls = []
  calls.maxPreviewConcurrency = 0
  let previewCount = 0, pendingPreviews = 0
  let status = { enrolled: true, state: 'ACTIVE', bindingRevision: 4, updatedAt: '2026-11-14T10:00:00', pendingCleanup: 0, demoOnly: true, ...options.status }
  await page.route(url => url.hostname === '127.0.0.1' && url.pathname.startsWith('/api/'), async route => {
    const request = route.request(), path = new URL(request.url()).pathname.replace(/^\/api/, '')
    let body = null
    try { body = request.postDataJSON() } catch {}
    calls.push({ path, method: request.method(), body })
    let data = {}
    if (path === '/auth/face/capabilities') data = { ...capabilities, ...options.capabilities }
    else if (path === '/auth/face/preview') {
      const frames = options.previewResults || [readyFrame]
      data = frames[Math.min(previewCount++, frames.length - 1)]
      pendingPreviews++; calls.maxPreviewConcurrency = Math.max(calls.maxPreviewConcurrency, pendingPreviews)
      if (options.previewDelayMs) await new Promise(resolve => setTimeout(resolve, options.previewDelayMs))
      pendingPreviews--
    }
    else if (path === '/auth/face/challenge') { if (options.challengeDelayMs) await new Promise(resolve => setTimeout(resolve, options.challengeDelayMs)); data = { challengeId: 'fictional-one-time-challenge' } }
    else if (path === '/auth/face/me/test') data = { similarity: 0.11, threshold: 0.85, matched: false, bindingRevision: 4, demoOnly: true }
    else if (path === '/auth/face/login' || path === '/auth/login') { if (options.loginDelayMs) await new Promise(resolve => setTimeout(resolve, options.loginDelayMs)); data = { token: 'fictional-ui-session-token', demoOnly: true } }
    else if (path === '/auth/userInfo') { if (options.profileDelayMs) await new Promise(resolve => setTimeout(resolve, options.profileDelayMs)); data = session }
    else if (path === '/auth/menus') { if (options.menusDelayMs) await new Promise(resolve => setTimeout(resolve, options.menusDelayMs)); data = [] }
    else if (/^\/auth\/face\/(me|users\/\d+)$/.test(path)) {
      if (request.method() === 'DELETE') status = { enrolled: false, state: 'NONE', pendingCleanup: 1, demoOnly: true }
      if (request.method() === 'PUT') status = { ...status, enrolled: true, state: 'ACTIVE', bindingRevision: status.bindingRevision + 1 }
      data = status
    } else if (path === '/system/user/list') data = [{ userId: 902, username: 'fiction_ui_bob', realName: '虚构测试用户', roleId: 2, status: 1 }]
    else if (path === '/system/role/list') data = [{ roleId: 1, roleCode: 'ADMIN', roleName: '管理员', status: 1 }, { roleId: 2, roleCode: 'OPERATOR', roleName: '操作员', status: 1 }]
    else if (/list|views|notices|menus|notifications/.test(path)) data = []
    const code = path === '/auth/face/login' ? (options.faceLoginCode || 200) : path === '/auth/face/preview' ? (options.previewCode || 200) : 200
    await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ code, message: code === 200 ? 'TEST DOUBLE' : (options.errorMessage || '人脸验证未通过'), data: code === 200 ? data : null }) })
  })
  return calls
}
async function syntheticCamera(page, denied = false, permissionDelay = 0) {
  await page.addInitScript(({ deny, delay }) => {
    window.__faceTracksStopped = 0; window.__faceCameraOpens = 0
    Object.defineProperty(navigator.mediaDevices, 'getUserMedia', { configurable: true, value: async () => {
      window.__faceCameraOpens++; if (deny) throw new DOMException('Synthetic permission denial', 'NotAllowedError')
      if (delay) await new Promise(resolve => setTimeout(resolve, delay))
      const canvas = document.createElement('canvas'); canvas.width = 640; canvas.height = 480
      const context = canvas.getContext('2d')
      const draw = () => {
        context.fillStyle = '#768a9d'; context.fillRect(0, 0, 640, 480)
        context.fillStyle = '#e2e8f0'; context.font = '24px sans-serif'; context.fillText('SYNTHETIC TEST - NOT A FACE', 115, 240)
      }
      draw()
      const stream = canvas.captureStream(10), timer = setInterval(draw, 80)
      for (const track of stream.getTracks()) { const original = track.stop.bind(track); track.stop = () => { window.__faceTracksStopped++; clearInterval(timer); original() } }
      return stream
    } })
  }, { deny: denied, delay: permissionDelay })
}

async function openLoginCamera(page) {
  await page.getByRole('button', { name: '人脸登录', exact: true }).click()
  await page.getByPlaceholder('先输入已录入人脸的账号').fill(session.username)
  await page.getByText(loginConsent, { exact: true }).click()
  await page.getByRole('button', { name: '开启摄像头并验证', exact: true }).click()
}

test('unconfigured face feature keeps password login usable', async ({ page }) => {
  const calls = await mockApi(page, { capabilities: { configured: false, loginAllowed: false } })
  await page.goto('/login?redirect=%2Fassistant', { waitUntil: 'domcontentloaded' })
  await page.getByRole('button', { name: '人脸登录', exact: true }).click()
  await expect(page.getByText('当前尚未开放人脸登录', { exact: false })).toBeVisible()
  await expect(page.getByRole('button', { name: '开启摄像头并验证' })).toBeDisabled()
  await page.getByRole('button', { name: '返回密码登录' }).click()
  await page.getByPlaceholder('用户名', { exact: true }).fill(session.username)
  await page.getByPlaceholder('密码', { exact: true }).fill('fictional-password')
  await page.getByRole('button', { name: '登录', exact: true }).click()
  await expect(page).toHaveURL(/\/assistant$/)
  expect(calls.some(call => call.path === '/auth/login')).toBeTruthy()
})

test('camera permission failure is explained without breaking password login', async ({ page }) => {
  await mockApi(page); await syntheticCamera(page, true); await page.goto('/login', { waitUntil: 'domcontentloaded' })
  await page.getByRole('button', { name: '人脸登录', exact: true }).click()
  await page.getByPlaceholder('先输入已录入人脸的账号').fill(session.username)
  await page.getByText(loginConsent, { exact: true }).click()
  await page.getByRole('button', { name: '开启摄像头并验证' }).click()
  await expect(page.getByText('摄像头权限未授予', { exact: false })).toBeVisible()
  await expect(page.getByRole('button', { name: '重新验证' })).toBeEnabled()
})

test('unavailable anti-spoof service prevents capture and keeps password fallback', async ({ page }) => {
  const calls = await mockApi(page, { capabilities: { loginAllowed: false, livenessAvailable: false } })
  await syntheticCamera(page)
  await page.goto('/login', { waitUntil: 'domcontentloaded' })
  await page.getByRole('button', { name: '人脸登录', exact: true }).click()
  await expect(page.getByText('活体检测服务暂不可用，请使用密码登录。', { exact: true })).toBeVisible()
  await expect(page.getByRole('button', { name: '开启摄像头并验证' })).toBeDisabled()
  expect(await page.evaluate(() => window.__faceCameraOpens)).toBe(0)
  expect(calls.some(call => call.path === '/auth/face/login')).toBeFalsy()
  await page.getByRole('button', { name: '返回密码登录' }).click()
  await expect(page.getByPlaceholder('密码', { exact: true })).toBeVisible()
})

test('anti-spoof rejection shows real backend feedback and never creates a session', async ({ page }) => {
  const message = '活体检测未通过，请本人面对摄像头重试，或使用密码登录'
  const calls = await mockApi(page, { faceLoginCode: 401, errorMessage: message, loginDelayMs: 700 })
  await syntheticCamera(page)
  await page.goto('/login', { waitUntil: 'domcontentloaded' })
  await openLoginCamera(page)
  await expect(page.getByText('正在进行活体检测与身份匹配', { exact: true })).toBeVisible()
  await expect(page.getByText(message, { exact: true })).toBeVisible()
  await expect(page).toHaveURL(/\/login$/)
  expect(await page.evaluate(() => sessionStorage.getItem('token'))).toBeNull()
  expect(await page.evaluate(() => window.__faceTracksStopped)).toBeGreaterThan(0)
  await page.waitForTimeout(1100)
  expect(calls.filter(call => call.path === '/auth/face/login')).toHaveLength(1)
  await expect(page.getByRole('button', { name: '重新验证', exact: true })).toBeEnabled()
})

test('two stable frames automatically log in once and release the camera', async ({ page }) => {
  await page.addInitScript(() => { window.__faceSuccessSeen = false; new MutationObserver(() => { if (document.querySelector('.face-login-success')) window.__faceSuccessSeen = true }).observe(document, { childList: true, subtree: true }) })
  const calls = await mockApi(page); await syntheticCamera(page); await page.goto('/login?redirect=%2Fassistant', { waitUntil: 'domcontentloaded' })
  await page.getByRole('button', { name: '人脸登录', exact: true }).click()
  await page.getByPlaceholder('先输入已录入人脸的账号').fill(session.username)
  await expect(page.getByRole('button', { name: '开启摄像头并验证' })).toBeDisabled()
  await page.getByText(loginConsent, { exact: true }).click(); await page.getByRole('button', { name: '开启摄像头并验证' }).click()
  await expect(page.getByRole('button', { name: '拍摄', exact: true })).toHaveCount(0)
  await expect(page).toHaveURL(/\/assistant$/)
  const request = calls.find(call => call.path === '/auth/face/login')
  expect(request.body.username).toBe(session.username)
  expect(request.body.consent).toBe(true)
  expect(request.body.imageBase64).toMatch(/^data:image\/jpeg;base64,/)
  expect(request.body.challengeId).toBe('fictional-one-time-challenge')
  expect(await page.evaluate(() => sessionStorage.getItem('token'))).toBe('fictional-ui-session-token')
  expect(await page.evaluate(() => window.__faceSuccessSeen)).toBeTruthy()
  expect(await page.evaluate(() => JSON.stringify({ ...localStorage, ...sessionStorage }))).not.toContain('data:image')
  expect(calls.filter(call => call.path === '/auth/face/preview')).toHaveLength(2)
  expect(calls.filter(call => call.path === '/auth/face/login')).toHaveLength(1)
  expect(await page.evaluate(() => window.__faceTracksStopped)).toBeGreaterThan(0)
})

test('closing the capture dialog releases an active synthetic camera', async ({ page }) => {
  await mockApi(page, { previewResults: [{ ready: false, message: '未检测到人脸' }] }); await syntheticCamera(page); await page.goto('/login', { waitUntil: 'domcontentloaded' })
  await openLoginCamera(page)
  await expect.poll(() => page.locator('.face-camera video').evaluate(video => video.videoWidth)).toBeGreaterThan(0)
  await page.getByRole('button', { name: '返回密码登录' }).click()
  await expect.poll(() => page.evaluate(() => window.__faceTracksStopped)).toBeGreaterThan(0)
})

test('a rejected face pauses without automatic login retries or a browser session', async ({ page }) => {
  const calls = await mockApi(page, { faceLoginCode: 401 }); await syntheticCamera(page)
  await page.goto('/login', { waitUntil: 'domcontentloaded' })
  await openLoginCamera(page)
  await expect(page.getByText('人脸验证未通过', { exact: true })).toBeVisible()
  expect(await page.evaluate(() => sessionStorage.getItem('token'))).toBeNull()
  await expect(page).toHaveURL(/\/login$/)
  await page.waitForTimeout(1400)
  expect(calls.filter(call => call.path === '/auth/face/login')).toHaveLength(1)
  expect(calls.filter(call => call.path === '/auth/face/preview')).toHaveLength(2)
})

test('a face login revokes its issued token if MES cannot load the user profile', async ({ page }) => {
  const calls = await mockApi(page)
  await page.route('**/api/auth/userInfo', route => route.fulfill({
    json: { code: 503, message: '虚构测试用户资料暂不可用', data: null }
  }))
  await syntheticCamera(page)
  await page.goto('/login', { waitUntil: 'domcontentloaded' })
  await openLoginCamera(page)
  await expect.poll(() => calls.filter(call => call.path === '/auth/logout').length).toBe(1)
  await expect(page).toHaveURL(/\/login$/)
  expect(await page.evaluate(() => sessionStorage.getItem('token'))).toBeNull()
})

test('no face and moving faces reset stability before automatic login', async ({ page }) => {
  const moved = { ...readyFrame, box: { ...readyFrame.box, x: 0.55 } }
  const calls = await mockApi(page, { previewResults: [readyFrame, { ready: false, message: '画面中只能有一张人脸' }, readyFrame, moved, moved] })
  await syntheticCamera(page); await page.goto('/login?redirect=%2Fassistant', { waitUntil: 'domcontentloaded' }); await openLoginCamera(page)
  await expect(page.getByText('画面中只能有一张人脸', { exact: true })).toBeVisible()
  expect(calls.filter(call => call.path === '/auth/face/login')).toHaveLength(0)
  await expect(page).toHaveURL(/\/assistant$/, { timeout: 12000 })
  expect(calls.filter(call => call.path === '/auth/face/preview')).toHaveLength(5)
  expect(calls.filter(call => call.path === '/auth/face/login')).toHaveLength(1)
})

test('slow preview requests remain serial', async ({ page }) => {
  const calls = await mockApi(page, { previewDelayMs: 1300 })
  await syntheticCamera(page); await page.goto('/login?redirect=%2Fassistant', { waitUntil: 'domcontentloaded' }); await openLoginCamera(page)
  await expect(page).toHaveURL(/\/assistant$/, { timeout: 12000 })
  expect(calls.maxPreviewConcurrency).toBe(1)
  expect(calls.filter(call => call.path === '/auth/face/login')).toHaveLength(1)
})

test('revoking consent cancels in-flight detection and prevents late submission', async ({ page }) => {
  const calls = await mockApi(page, { previewDelayMs: 1800 })
  await syntheticCamera(page); await page.goto('/login', { waitUntil: 'domcontentloaded' }); await openLoginCamera(page)
  await expect.poll(() => calls.filter(call => call.path === '/auth/face/preview').length).toBe(1)
  await page.getByText(loginConsent, { exact: true }).click()
  await expect.poll(() => page.evaluate(() => window.__faceTracksStopped)).toBeGreaterThan(0)
  await page.waitForTimeout(2300)
  expect(calls.filter(call => call.path === '/auth/face/preview')).toHaveLength(1)
  expect(calls.filter(call => call.path === '/auth/face/login')).toHaveLength(0)
  await expect(page.getByRole('button', { name: '重新验证' })).toBeDisabled()
})

test('closing while camera permission is pending releases the eventual stream', async ({ page }) => {
  const calls = await mockApi(page)
  await syntheticCamera(page, false, 1000); await page.goto('/login', { waitUntil: 'domcontentloaded' }); await openLoginCamera(page)
  await expect(page.getByText('正在请求摄像头权限…', { exact: true })).toBeVisible()
  await page.getByRole('button', { name: '返回密码登录' }).click()
  await expect.poll(() => page.evaluate(() => window.__faceTracksStopped)).toBeGreaterThan(0)
  expect(calls.filter(call => call.path === '/auth/face/preview')).toHaveLength(0)
})

test('preview rate limits stop the camera without trying to authenticate', async ({ page }) => {
  const calls = await mockApi(page, { previewCode: 429 })
  await syntheticCamera(page); await page.goto('/login', { waitUntil: 'domcontentloaded' }); await openLoginCamera(page)
  await expect(page.getByText('检测已暂停。', { exact: true })).toBeVisible()
  expect(await page.evaluate(() => window.__faceTracksStopped)).toBeGreaterThan(0)
  await page.waitForTimeout(1200)
  expect(calls.filter(call => call.path === '/auth/face/preview')).toHaveLength(1)
  expect(calls.filter(call => call.path === '/auth/face/login')).toHaveLength(0)
})



test('consent gates the camera and real negative detection drives the overlay without fabricated results', async ({ page }) => {
  const calls = await mockApi(page, { previewResults: [{ ready: false, message: '画面中只能有一张人脸' }] })
  await syntheticCamera(page); await page.goto('/login')
  await page.getByRole('button', { name: '人脸登录', exact: true }).click()
  await page.getByPlaceholder('先输入已录入人脸的账号').fill(session.username)
  await expect(page.getByRole('button', { name: '开启摄像头并验证' })).toBeDisabled()
  expect(await page.evaluate(() => window.__faceCameraOpens)).toBe(0)
  expect(calls.filter(c => c.path.endsWith('/preview'))).toHaveLength(0)
  await page.getByText(loginConsent, { exact: true }).click()
  await page.getByRole('button', { name: '开启摄像头并验证' }).click()
  await expect(page.getByText('检测到多张人脸', { exact: true })).toBeVisible()
  await expect(page.locator('.face-login-guide')).toHaveClass(/multiple/)
  await expect(page.locator('.face-login-guide')).not.toHaveClass(/has-detection/)
  await expect(page.locator('.face-login-scan')).toBeVisible()
  if (process.env.FACE_LOGIN_SCREENSHOTS) await page.locator('.face-auth-dialog').screenshot({ path: artifactPath('face-login-live/multiple-synthetic.png') })
  await page.getByRole('button', { name: '停止检测', exact: true }).click()
  await expect(page.locator('.face-login-scan')).toHaveCount(0)
  expect(await page.evaluate(() => window.__faceTracksStopped)).toBeGreaterThan(0)
  expect(calls.filter(c => c.path.endsWith('/face/login'))).toHaveLength(0)
})

for (const stage of ['challenge', 'login', 'profile', 'menus']) {
  test(`stopping during ${stage} prevents late session activation`, async ({ page }) => {
    const options = stage === 'challenge' ? { challengeDelayMs: 1600 } : stage === 'login' ? { loginDelayMs: 1600 } : stage === 'profile' ? { profileDelayMs: 1600 } : { menusDelayMs: 1600 }
    const calls = await mockApi(page, options)
    await syntheticCamera(page); await page.goto('/login'); await openLoginCamera(page)
    const pendingPath = stage === 'profile' ? '/auth/userInfo' : stage === 'menus' ? '/auth/menus' : `/auth/face/${stage}`
    await expect.poll(() => calls.some(c => c.path === pendingPath)).toBeTruthy()
    await expect(page.getByText('正在进行活体检测与身份匹配', { exact: true })).toBeVisible()
    await expect(page.locator('.face-login-scan')).toHaveCount(0)
    if (process.env.FACE_LOGIN_SCREENSHOTS && stage === 'login') await page.locator('.face-auth-dialog').screenshot({ path: artifactPath('face-login-live/matching-synthetic.png') })
    if (stage === 'profile') await page.locator('.face-auth-dialog .el-dialog__headerbtn').click()
    else await page.getByRole('button', { name: '停止检测', exact: true }).click()
    await page.waitForTimeout(1900)
    const stored = await page.evaluate(() => ({ token: sessionStorage.getItem('token'), profile: sessionStorage.getItem('userInfo'), menus: sessionStorage.getItem('menus') }))
    expect(stored).toEqual({ token: null, profile: null, menus: null })
    await expect(page).toHaveURL(/\/login$/)
    if (stage === 'challenge') expect(calls.filter(c => c.path === '/auth/face/login')).toHaveLength(0)
    if (['profile', 'menus'].includes(stage)) expect(calls.filter(c => c.path === '/auth/logout')).toHaveLength(1)
  })
}

test('camera guide follows real mirrored coordinates and stops on close', async ({ page }) => {
  const moved = { ...readyFrame, box: { ...readyFrame.box, x: .5 } }
  const calls = await mockApi(page, { previewDelayMs: 900, previewResults: [readyFrame, moved, readyFrame] })
  await syntheticCamera(page); await page.goto('/login'); await openLoginCamera(page)
  await expect(page.locator('.face-login-guide.has-detection')).toBeVisible()
  await expect(page.locator('.face-login-placeholder')).toHaveCount(0)
  await expect(page.locator('.face-login-guide.has-detection')).toHaveCSS('border-top-color', 'rgb(52, 211, 153)')
  const box = await page.locator('.face-login-guide').getAttribute('style')
  expect(box).toContain('left: 35%'); expect(box).toContain('top: 20%'); expect(box).toContain('width: 40%')
  await expect.poll(() => page.locator('.face-login-guide').evaluate(el => parseFloat(el.style.left))).toBeCloseTo(10)
  if (process.env.FACE_LOGIN_SCREENSHOTS) await page.locator('.face-auth-dialog').screenshot({ path: artifactPath('face-login-live/detection-synthetic.png') })
  await page.locator('.face-auth-dialog .el-dialog__headerbtn').click()
  await expect(page.locator('.face-login-scan')).toHaveCount(0)
  await page.waitForTimeout(1600)
  expect(calls.filter(c => c.path === '/auth/face/login')).toHaveLength(0)
})
