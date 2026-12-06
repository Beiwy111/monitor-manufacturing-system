import { artifactPath } from '../artifactPath.mjs'
import { test, expect } from '@playwright/test'

const admin = { userId: 901, username: 'fiction_admin', realName: '测试管理员', roleId: 1, roleCode: 'ADMIN', roleName: '管理员', department: '信息部', accountStatus: 1 }
const operator = { userId: 902, username: 'fiction_operator', realName: '测试操作员', roleId: 2, roleCode: 'OPERATOR', roleName: '操作员', department: '生产部', accountStatus: 1 }
const caps = { enabled: true, configured: true, loginAllowed: true, consentVersion: 'face-demo-2026-11-v4', notice: '仅用于本 MES 的人脸录入和验证。未提供可靠活体检测。' }
const consentText = '我已阅读说明，同意采集并在确认后保存本人人脸'
const delegateConsent = '目标用户已知情并明确授权本次人脸采集与更新'

async function setup(page, options = {}) {
  const current = options.ordinary ? operator : admin
  const calls = []
  const states = new Map([admin, operator].map(account => [account.userId, { account, enrolled: true, state: 'ACTIVE', managementState: 'BOUND', bindingRevision: 4, consentAt: '2026-11-14T09:00:00', updatedAt: '2026-11-14T10:00:00', pendingCleanup: 0, ...options.status }]))
  await page.route(url => url.protocol === 'https:', route => route.abort())
  await page.addInitScript(value => {
    sessionStorage.setItem('token', 'face-center-test-session')
    sessionStorage.setItem('userInfo', JSON.stringify({ ...value, roleKey: value.roleCode.toLowerCase(), dashboardPath: '/dashboard/admin' }))
    sessionStorage.setItem('menus', '[]'); sessionStorage.setItem('menuVersion', '25')
    window.__faceTracksStopped = 0
    Object.defineProperty(navigator.mediaDevices, 'getUserMedia', { configurable: true, value: async () => {
      const canvas = document.createElement('canvas'); canvas.width = 640; canvas.height = 480
      const ctx = canvas.getContext('2d'); ctx.fillStyle = '#9aaec4'; ctx.fillRect(0, 0, 640, 480)
      ctx.fillStyle = '#ffffff'; ctx.font = '24px sans-serif'; ctx.fillText('SYNTHETIC - NOT A FACE', 120, 240)
      const stream = canvas.captureStream(10)
      const timer = setInterval(() => { ctx.fillStyle = '#9aaec4'; ctx.fillRect(0, 0, 640, 480); ctx.fillStyle = '#ffffff'; ctx.fillText('SYNTHETIC - NOT A FACE', 120, 240) }, 80)
      for (const track of stream.getTracks()) { const original = track.stop.bind(track); track.stop = () => { window.__faceTracksStopped++; clearInterval(timer); original() } }
      return stream
    } })
  }, current)
  await page.route(url => url.pathname.startsWith('/api/'), async route => {
    const req = route.request(), url = new URL(req.url()), path = url.pathname.replace(/^\/api/, '')
    let body = null; try { body = req.postDataJSON() } catch {}
    calls.push({ path, method: req.method(), body, query: Object.fromEntries(url.searchParams) })
    let data = {}, code = 200
    if (path === '/auth/userInfo') data = current
    else if (path === '/auth/face/capabilities') data = { ...caps, ...options.capabilities }
    else if (path === '/auth/face/service-status') data = { state: options.capabilities?.enabled === false ? 'DISABLED' : 'AVAILABLE', checkedAt: '2026-11-28T10:00:00', message: '识别接口连接正常；未验证检测准确率。' }
    else if (path === '/auth/face/users') data = { items: [states.get(902)], total: 41, page: Number(url.searchParams.get('page') || 1), pageSize: 10, summary: { total: 12, bound: 8, unbound: 3, abnormal: 1 }, departments: ['生产部', '信息部'] }
    else if (path.endsWith('/audit')) data = { items: [{ id: 1, actorUserId: 901, actorName: '测试管理员', actorUsername: 'fiction_admin', targetUserId: 902, targetName: '测试操作员', targetUsername: 'fiction_operator', eventType: 'ADMIN_UPDATE', resultCode: 'ACTIVE', createdAt: '2026-11-14T10:00:00' }], total: 1, page: 1, pageSize: 10 }
    else if (path === '/auth/face/preview') data = { ready: true, message: '清晰单人脸', box: { x: .25, y: .2, width: .4, height: .5 } }
    else if (path === '/auth/face/me/test') data = { similarity: .11, threshold: .85, matched: false, bindingRevision: 4 }
    else if (/^\/auth\/face\/(me|users\/\d+)$/.test(path)) {
      const id = path.endsWith('/me') ? current.userId : Number(path.split('/').pop())
      const state = states.get(id)
      if (req.method() === 'PUT') {
        if (options.saveFailure) code = 503
        else Object.assign(state, { enrolled: true, state: 'ACTIVE', managementState: 'BOUND', bindingRevision: 5 })
      }
      if (req.method() === 'DELETE') Object.assign(state, { enrolled: false, state: 'NONE', managementState: options.pendingCleanup === 0 ? 'UNBOUND' : 'ERROR', pendingCleanup: options.pendingCleanup ?? 1, consentAt: null })
      data = state
    } else if (path === '/system/user/list') data = [{ ...operator, status: 1 }]
    else if (path === '/system/role/list') data = [{ ...admin, status: 1 }, { ...operator, status: 1 }]
    else if (/list|views|notices|menus|notifications/.test(path)) data = []
    await route.fulfill({ json: { code, data: code === 200 ? data : null, message: code === 200 ? 'OK' : '人脸服务暂不可用，更新失败' } })
  })
  await page.goto('/system/user', { waitUntil: 'domcontentloaded' })
  await page.locator('.header-user__trigger').click()
  await page.getByText('我的人脸信息', { exact: true }).click()
  await expect(page.getByRole('heading', { name: '人脸信息管理中心' })).toBeVisible()
  return calls
}

async function capture(page, delegated = false) {
  await page.getByRole('button', { name: /^(更新|录入)人脸信息$/ }).click()
  await page.getByPlaceholder('输入当前登录账号密码').fill('fictional-password')
  if (delegated) {
    await page.getByText('我确认正在为此目标账号采集人脸', { exact: true }).click()
    await page.getByText(delegateConsent, { exact: true }).click()
  } else await page.getByText(consentText, { exact: true }).click()
  await page.getByRole('button', { name: '开启摄像头', exact: true }).click()
  await expect.poll(() => page.locator('.face-camera video').evaluate(video => video.videoWidth)).toBeGreaterThan(0)
  await expect(page.getByRole('button', { name: '拍照', exact: true })).toBeEnabled()
  await page.getByRole('button', { name: '拍照', exact: true }).click()
  await expect(page.getByAltText('本次采集照片，确认后才会保存')).toBeVisible()
}

test('ordinary user sees a wide self overview and no personnel management entry', async ({ page }) => {
  const calls = await setup(page, { ordinary: true })
  await expect(page.getByRole('button', { name: '人员管理', exact: true })).toHaveCount(0)
  await expect(page.getByText('此处不展示历史原图', { exact: true })).toBeVisible()
  const bounds = await page.locator('.face-center-dialog').boundingBox()
  expect(bounds.width).toBeGreaterThan(1000)
  expect(calls.filter(c => c.path.startsWith('/auth/face/users'))).toHaveLength(0)
  await expect(page.locator('.face-center-dialog')).not.toContainText('2026-11-14T')
})

test('admin directory uses backend statistics and filters and opens an identified target', async ({ page }) => {
  const calls = await setup(page)
  await page.getByRole('button', { name: '人员管理', exact: true }).click()
  await expect(page.getByRole('tab', { name: /全部人员/ })).toContainText('12')
  await expect(page.locator('.face-stat-grid')).toHaveCount(0)
  await page.getByPlaceholder('搜索姓名或账号...').fill('operator')
  await expect.poll(() => calls.filter(c => c.path === '/auth/face/users').at(-1)?.query.keyword).toBe('operator')
  await page.getByRole('button', { name: '管理', exact: true }).click()
  await expect(page.locator('.face-center-dialog')).toContainText('fiction_operator')
  await page.getByRole('button', { name: '查看全部', exact: true }).click()
  await expect(page.locator('.face-person-drawer')).toHaveCount(0)
  await expect(page.getByText('管理员更新', { exact: true })).toBeVisible()
  expect(calls.some(c => c.path === '/auth/face/users/902/audit')).toBeTruthy()
})

test('self manual capture saves exactly the confirmed frame and clears temporary data', async ({ page }) => {
  const calls = await setup(page, { ordinary: true })
  await capture(page)
  const image = await page.getByAltText('本次采集照片，确认后才会保存').getAttribute('src')
  expect(calls.filter(c => c.method === 'PUT')).toHaveLength(0)
  await expect(page.getByRole('button', { name: '确认保存', exact: true })).toBeDisabled()
  await page.getByText('我确认照片中的人脸属于以上账号本人', { exact: true }).click()
  await page.getByRole('button', { name: '确认保存', exact: true }).click()
  await expect(page.getByText('人脸信息已保存', { exact: false })).toBeVisible()
  expect(calls.find(c => c.method === 'PUT')).toMatchObject({ path: '/auth/face/me', body: { imageBase64: image, consent: true } })
  await expect(page.getByAltText('本次采集照片，确认后才会保存')).toHaveCount(0)
  const storage = await page.evaluate(() => JSON.stringify({ ...localStorage, ...sessionStorage }))
  expect(storage).not.toContain('data:image'); expect(storage).not.toContain('fictional-password')
})

test('admin enrollment requires target acknowledgement and saves only the selected account', async ({ page }) => {
  const calls = await setup(page)
  await page.getByRole('button', { name: '人员管理', exact: true }).click()
  await page.getByRole('button', { name: '管理', exact: true }).click()
  await capture(page, true)
  await page.getByText('我确认照片中的人脸属于以上账号本人', { exact: true }).click()
  await page.getByRole('button', { name: '确认保存', exact: true }).click()
  await expect(page.locator('.face-person-drawer')).toContainText('V5')
  expect(calls.filter(c => c.method === 'PUT')).toHaveLength(1)
  expect(calls.find(c => c.method === 'PUT')).toMatchObject({ path: '/auth/face/users/902', body: { targetUserId: 902, subjectConsent: true, password: 'fictional-password' } })
})

test('first enrollment waits for photo and explicit confirmation before creating a binding', async ({ page }) => {
  const calls = await setup(page, { ordinary: true, status: { state: 'NONE', enrolled: false, managementState: 'UNBOUND', bindingRevision: 0, consentAt: null } })
  await capture(page)
  expect(calls.filter(c => c.method === 'PUT')).toHaveLength(0)
  await page.getByText('我确认照片中的人脸属于以上账号本人', { exact: true }).click()
  await page.getByRole('button', { name: '确认保存', exact: true }).click()
  await expect(page.getByText('人脸信息已保存', { exact: false })).toBeVisible()
  expect(calls.filter(c => c.method === 'PUT')).toHaveLength(1)
})

test('failed update preserves displayed binding and discard releases camera without writing', async ({ page }) => {
  const calls = await setup(page, { ordinary: true, saveFailure: true })
  await capture(page)
  await page.getByText('我确认照片中的人脸属于以上账号本人', { exact: true }).click()
  await page.getByRole('button', { name: '确认保存', exact: true }).click()
  await expect(page.getByText('人脸服务暂不可用，更新失败', { exact: true })).toBeVisible()
  await expect(page.getByAltText('本次采集照片，确认后才会保存')).toHaveCount(0)
  await page.getByRole('button', { name: '返回详情', exact: true }).click()
  await expect(page.getByText('已绑定', { exact: true }).first()).toBeVisible()
  expect(calls.filter(c => c.method === 'DELETE')).toHaveLength(0)
})

test('disabled service permits password-confirmed self deletion and shows deferred cleanup', async ({ page }) => {
  const calls = await setup(page, { ordinary: true, capabilities: { enabled: false, configured: false } })
  await page.getByRole('button', { name: '删除人脸绑定', exact: true }).click()
  const dialog = page.getByRole('dialog', { name: '删除人脸绑定' })
  await expect(dialog.getByRole('button', { name: '确认删除', exact: true })).toBeDisabled()
  await dialog.getByPlaceholder('输入当前登录账号密码').fill('fictional-password')
  await dialog.getByText('我确认删除以上账号的人脸绑定', { exact: true }).click()
  await dialog.getByRole('button', { name: '确认删除', exact: true }).click()
  await expect(page.getByText('本地绑定已撤销，远端数据待清理', { exact: false })).toBeVisible()
  expect(calls.filter(c => c.method === 'DELETE').map(c => c.path)).toEqual(['/auth/face/me'])
})

test('mobile center stays within the viewport', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 })
  await setup(page, { ordinary: true })
  const bounds = await page.locator('.face-center-dialog').boundingBox()
  expect(bounds.x).toBeGreaterThanOrEqual(0); expect(bounds.width).toBeLessThanOrEqual(390)
  expect(await page.locator('.face-center-body').evaluate(el => el.scrollWidth <= el.clientWidth + 1)).toBeTruthy()
  if (process.env.FACE_CENTER_SCREENSHOTS) await page.locator('.face-center-dialog').screenshot({ path: artifactPath('face-center-mobile.png') })
})

test('admin deletion can be cancelled and never affects the administrator binding', async ({ page }) => {
  const calls = await setup(page, { pendingCleanup: 0 })
  await page.getByRole('button', { name: '人员管理', exact: true }).click()
  await page.getByRole('button', { name: '测试操作员的更多操作' }).click()
  await page.getByRole('menuitem', { name: '删除人脸绑定', exact: true }).click()
  const dialog = page.getByRole('dialog', { name: '删除人脸绑定' })
  await expect(dialog).toContainText('fiction_operator')
  await dialog.getByRole('button', { name: '取消', exact: true }).click()
  expect(calls.filter(c => c.method === 'DELETE')).toHaveLength(0)
  await page.getByRole('button', { name: '删除人脸绑定', exact: true }).click()
  await dialog.getByPlaceholder('输入当前登录账号密码').fill('fictional-admin-password')
  await dialog.getByText('我确认删除以上账号的人脸绑定', { exact: true }).click()
  await dialog.getByRole('button', { name: '确认删除', exact: true }).click()
  await expect(page.getByText('人脸绑定已删除', { exact: false })).toBeVisible()
  expect(calls.filter(c => c.method === 'DELETE')).toMatchObject([{ path: '/auth/face/users/902', body: { password: 'fictional-admin-password' } }])
})

test('reshooting or leaving capture discards the frame without changing any binding', async ({ page }) => {
  const calls = await setup(page, { ordinary: true })
  await capture(page)
  await page.getByRole('button', { name: '重新拍摄', exact: true }).click()
  await expect(page.getByAltText('本次采集照片，确认后才会保存')).toHaveCount(0)
  await page.getByRole('button', { name: '开启摄像头', exact: true }).click()
  await expect(page.getByRole('button', { name: '拍照', exact: true })).toBeVisible()
  const stopped = await page.evaluate(() => window.__faceTracksStopped)
  await page.getByRole('button', { name: '返回详情', exact: true }).click()
  await expect.poll(() => page.evaluate(() => window.__faceTracksStopped)).toBeGreaterThan(stopped)
  await page.getByRole('button', { name: '更新人脸信息', exact: true }).click()
  await expect(page.getByPlaceholder('输入当前登录账号密码')).toHaveValue('')
  expect(calls.filter(c => ['PUT', 'DELETE'].includes(c.method))).toHaveLength(0)
})

test('match testing retains its result without replacing a binding or creating a session', async ({ page }) => {
  const calls = await setup(page, { ordinary: true })
  await page.getByRole('button', { name: '匹配测试', exact: true }).click()
  await page.getByPlaceholder('输入当前登录账号密码').fill('fictional-password')
  await page.getByText('我已取得本次参与者授权，同意连续检测并进行匹配测试', { exact: true }).click()
  await page.getByRole('button', { name: '开始匹配测试', exact: true }).click()
  await expect(page.getByText('0.11000', { exact: true })).toBeVisible()
  await expect(page.getByText('拒绝', { exact: true })).toBeVisible()
  await expect(page.getByPlaceholder('输入当前登录账号密码')).toHaveValue('')
  const frame = await page.getByAltText('本次匹配测试实际发送的画面，仅保存在页面内存中').getAttribute('src')
  expect(calls.find(c => c.path.endsWith('/me/test')).body.imageBase64).toBe(frame)
  expect(calls.filter(c => c.method === 'PUT' || c.path.endsWith('/face/login'))).toHaveLength(0)
})

test('directory filters and pagination send the selected department state and sort', async ({ page }) => {
  const calls = await setup(page)
  if (process.env.FACE_CENTER_SCREENSHOTS) await page.locator('.face-center-dialog').screenshot({ path: artifactPath('face-center-desktop.png') })
  await page.getByRole('button', { name: '人员管理', exact: true }).click()
  await page.getByText('全部部门', { exact: true }).click()
  await page.getByRole('option', { name: '生产部', exact: true }).click()
  await page.getByRole('tab', { name: /^已绑定/ }).click()
  await expect.poll(() => calls.filter(c => c.path === '/auth/face/users').at(-1)?.query).toMatchObject({ department: '生产部', state: 'BOUND', page: '1' })
  await page.locator('.face-directory-toolbar').getByText('最近更新优先', { exact: true }).click()
  await page.getByRole('option', { name: '最早更新优先', exact: true }).click()
  await expect.poll(() => calls.filter(c => c.path === '/auth/face/users').at(-1)?.query.sort).toBe('updatedAtAsc')
  await page.locator('.face-pagination').getByRole('button', { name: 'Go to next page' }).click()
  await expect.poll(() => calls.filter(c => c.path === '/auth/face/users').at(-1)?.query.page).toBe('2')
  if (process.env.FACE_CENTER_SCREENSHOTS) await page.locator('.face-center-dialog').screenshot({ path: artifactPath('face-center-people.png') })
})


test('drawer preserves search and page and unbound menu omits delete', async ({ page }) => {
  const calls = await setup(page, { status: { enrolled: false, managementState: 'UNBOUND', state: 'NONE' } })
  await page.getByRole('button', { name: '人员管理', exact: true }).click()
  await page.getByPlaceholder('搜索姓名或账号...').fill('operator')
  await expect.poll(() => calls.filter(c => c.path === '/auth/face/users').at(-1)?.query.keyword).toBe('operator')
  await page.locator('.face-pagination').getByRole('button', { name: 'Go to next page' }).click()
  await expect.poll(() => calls.filter(c => c.path === '/auth/face/users').at(-1)?.query.page).toBe('2')
  const requests = calls.filter(c => c.path === '/auth/face/users').length
  await page.locator('.face-person-name').click()
  await expect(page.locator('.face-person-drawer')).toContainText('fiction_operator')
  await page.getByRole('button', { name: '关闭人员详情' }).click()
  await expect(page.locator('.face-person-drawer')).toHaveCount(0)
  await expect(page.getByPlaceholder('搜索姓名或账号...')).toHaveValue('operator')
  expect(calls.filter(c => c.path === '/auth/face/users')).toHaveLength(requests)
  await page.getByRole('button', { name: '测试操作员的更多操作' }).click()
  await expect(page.getByRole('menuitem', { name: '删除人脸绑定', exact: true })).toHaveCount(0)
  await expect(page.getByRole('menuitem', { name: '人脸匹配测试', exact: true })).toHaveCount(0)
})

test('ordinary navigation reads only own audit and real service status', async ({ page }) => {
  const calls = await setup(page, { ordinary: true })
  await page.getByRole('button', { name: '操作审计', exact: true }).click()
  await expect(page.getByRole('button', { name: '刷新记录' })).toBeVisible()
  await page.getByRole('button', { name: '识别服务状态', exact: true }).click()
  await expect(page.getByText('识别接口可连接', { exact: true })).toBeVisible()
  expect(calls.some(c => c.path === '/auth/face/me/audit')).toBeTruthy()
  expect(calls.filter(c => c.path.startsWith('/auth/face/users'))).toHaveLength(0)
})
