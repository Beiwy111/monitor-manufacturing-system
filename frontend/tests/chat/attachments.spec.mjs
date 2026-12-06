import { test, expect } from '@playwright/test'

const user = { userId: 991, username: 'attachment_fixture', realName: '附件交互测试', roleId: 1, roleCode: 'ADMIN', roleKey: 'admin', dashboardPath: '/dashboard/admin' }

async function setup(page, options = {}) {
  const calls = []
  let active = 0, maxActive = 0
  await page.addInitScript(value => {
    sessionStorage.setItem('token', 'attachment-test-only')
    sessionStorage.setItem('userInfo', JSON.stringify(value))
    sessionStorage.setItem('menus', '[]'); sessionStorage.setItem('menuVersion', '25')
    window.__attachmentCreated = []; window.__attachmentRevoked = []
    const create = URL.createObjectURL.bind(URL), revoke = URL.revokeObjectURL.bind(URL)
    URL.createObjectURL = blob => { const url = create(blob); window.__attachmentCreated.push(url); return url }
    URL.revokeObjectURL = url => { window.__attachmentRevoked.push(url); revoke(url) }
  }, user)
  await page.route(url => url.protocol === 'https:', route => route.abort())
  await page.route(url => url.pathname.startsWith('/api/'), async route => {
    const request = route.request(), path = new URL(request.url()).pathname
    let data = [], code = 200
    if (path === '/api/auth/userInfo') data = user
    else if (path === '/api/assistant-workbench/status') data = { configured: true, naturalLanguage: true, directChat: true, authorizationStamp: 'attachment-test' }
    else if (path === '/api/assistant-v2/orders/status') data = { available: false }
    else if (path === '/api/assistant-v2/images/ask') {
      const body = request.postDataBuffer()
      const filename = body.toString().match(/name="file"; filename="([^"]+)"/)?.[1]
      calls.push({ filename, body }); active++; maxActive = Math.max(active, maxActive)
      const number = calls.length
      if (options.delay) await new Promise(resolve => setTimeout(resolve, options.delay))
      active--
      if (number === options.failAt) code = 503
      data = { answer: `已分析 ${filename}`, imageRef: `fixture-image-${number}` }
    }
    await route.fulfill({ json: { code, data: code === 200 ? data : null, message: code === 200 ? 'OK' : '测试图片服务暂不可用' } }).catch(() => {})
  })
  await page.goto('/assistant', { waitUntil: 'domcontentloaded' })
  await expect(page.getByRole('textbox', { name: '输入问题', exact: true })).toBeVisible()
  const encoded = await page.evaluate(() => {
    const canvas = document.createElement('canvas'); canvas.width = 320; canvas.height = 180
    const ctx = canvas.getContext('2d'); ctx.fillStyle = '#dbeafe'; ctx.fillRect(0, 0, 320, 180)
    ctx.fillStyle = '#2563eb'; ctx.fillRect(100, 35, 120, 110)
    return canvas.toDataURL('image/png').split(',')[1]
  })
  const files = ['one.png', 'two.png', 'three.png'].map(name => ({ name, mimeType: 'image/png', buffer: Buffer.from(encoded, 'base64') }))
  return { calls, files, maxActive: () => maxActive }
}

test('native picker selects multiple square thumbnails with corner remove buttons', async ({ page }, testInfo) => {
  const { files } = await setup(page)
  const chooserPromise = page.waitForEvent('filechooser')
  await page.getByRole('button', { name: '附加图片或文本资料' }).click()
  const chooser = await chooserPromise
  expect(chooser.isMultiple()).toBeTruthy()
  await chooser.setFiles(files.slice(0, 2))
  const tiles = page.locator('.image-attachment')
  await expect(tiles).toHaveCount(2)
  for (const tile of await tiles.all()) {
    const box = await tile.boundingBox(), button = await tile.getByRole('button').boundingBox()
    expect(Math.abs(box.width - box.height)).toBeLessThan(1)
    expect(button.x).toBeGreaterThan(box.x + box.width / 2)
    expect(button.x + button.width).toBeLessThanOrEqual(box.x + box.width)
    expect(button.y).toBeLessThan(box.y + 8)
    expect(await tile.locator('img').evaluate(el => getComputedStyle(el).objectFit)).toBe('cover')
  }
  await page.locator('.composer-area').screenshot({ path: testInfo.outputPath('square-previews.png') })
  await page.getByRole('button', { name: '移除图片 one.png', exact: true }).click()
  await expect(tiles).toHaveCount(1)
  await page.getByLabel('选择图片或文本资料').setInputFiles(files[2])
  await expect(tiles).toHaveCount(2)
  await expect(page.getByRole('button', { name: '移除图片 two.png', exact: true })).toBeVisible()
  expect(await page.evaluate(() => window.__attachmentRevoked.length)).toBe(1)
  await page.setViewportSize({ width: 390, height: 844 })
  await expect(tiles).toHaveCount(2)
  const area = await page.locator('.composer-area').boundingBox()
  expect(area.x + area.width).toBeLessThanOrEqual(390)
})

test('sending selected images uploads every original exactly once in order', async ({ page }) => {
  const state = await setup(page, { delay: 100 })
  await page.getByLabel('选择图片或文本资料').setInputFiles(state.files)
  await page.getByRole('textbox', { name: '输入问题', exact: true }).fill('检查这些图片')
  await page.getByRole('button', { name: '发送问题', exact: true }).click()
  await expect(page.locator('.answer-content').last()).toContainText('已分析 three.png')
  expect(state.calls.map(c => c.filename)).toEqual(state.files.map(f => f.name))
  expect(state.maxActive()).toBe(1)
  for (const call of state.calls) expect(call.body.includes(state.files[0].buffer)).toBeTruthy()
  await expect(page.locator('.image-attachment')).toHaveCount(0)
  await page.getByRole('button', { name: '新对话', exact: true }).click()
  const urls = await page.evaluate(() => ({ created: window.__attachmentCreated, revoked: window.__attachmentRevoked }))
  expect([...urls.revoked].sort()).toEqual([...urls.created].sort())
  expect(await page.evaluate(() => JSON.stringify({ ...localStorage, ...sessionStorage }))).not.toContain('blob:')
})

test('YOLO upload reuses quality preprocessing and keeps the original separately', async ({ page }) => {
  const state = await setup(page)
  const prepared = await page.evaluate(async file => {
    const { compressImageForYolo } = await import('/src/utils/visionImage.js')
    const result = await compressImageForYolo(new File([new Uint8Array(file.bytes)], file.name, { type: 'image/png' }))
    return [...new Uint8Array(await result.arrayBuffer())]
  }, { name: state.files[0].name, bytes: [...state.files[0].buffer] })
  await page.getByLabel('选择图片或文本资料').setInputFiles(state.files.slice(0, 1))
  await page.getByRole('textbox', { name: '输入问题', exact: true }).fill('帮我对以上屏幕照片用YOLO去质检')
  await page.getByRole('button', { name: '发送问题', exact: true }).click()
  await expect.poll(() => state.calls.length).toBe(1)
  const body = state.calls[0].body
  expect(body.includes(Buffer.from('name="detectionFile"; filename="one.jpg"'))).toBeTruthy()
  expect(body.includes(Buffer.from(prepared))).toBeTruthy()
  expect(body.includes(state.files[0].buffer)).toBeTruthy()
})

test('sent originals remain in user history across session switches and reload, and delete with the session', async ({ page }, testInfo) => {
  const { files } = await setup(page)
  await page.getByLabel('选择图片或文本资料').setInputFiles(files)
  await page.getByRole('textbox', { name: '输入问题', exact: true }).fill('保留这些屏幕照片')
  await page.getByRole('button', { name: '发送问题', exact: true }).click()
  await expect(page.locator('.answer-content').last()).toContainText('已分析 three.png')
  const images = page.locator('.user-bubble .sent-image img')
  await expect(images).toHaveCount(3)
  await expect.poll(() => images.evaluateAll(nodes => nodes.every(img => img.complete && img.naturalWidth === 320))).toBeTruthy()
  await page.getByRole('button', { name: '查看图片 one.png', exact: true }).click()
  await expect(page.locator('.el-image-viewer__wrapper')).toBeVisible()
  await page.keyboard.press('Escape')
  await page.getByRole('button', { name: '新对话', exact: true }).click()
  await expect(images).toHaveCount(0)
  await page.locator('.session-item').filter({ hasText: '保留这些屏幕照片' }).click()
  await expect(images).toHaveCount(3)
  await page.reload()
  await page.locator('.session-item').filter({ hasText: '保留这些屏幕照片' }).click()
  await expect.poll(() => images.evaluateAll(nodes => nodes.length === 3 && nodes.every(img => img.complete && img.naturalWidth === 320))).toBeTruthy()
  const storage = await page.evaluate(() => JSON.stringify({ ...localStorage, ...sessionStorage }))
  expect(storage).not.toContain('data:image')
  expect(storage).not.toContain('blob:')
  await page.locator('.user-bubble').scrollIntoViewIfNeeded()
  await page.screenshot({ path: testInfo.outputPath('sent-photos-restored.png') })
  await page.setViewportSize({ width: 390, height: 844 })
  await page.getByRole('button', { name: '关闭 Agent 面板', exact: true }).click()
  await page.locator('.user-bubble').scrollIntoViewIfNeeded()
  const bounds = await page.locator('.user-bubble').boundingBox()
  expect(bounds.x + bounds.width).toBeLessThanOrEqual(390)
  await page.screenshot({ path: testInfo.outputPath('sent-photos-mobile.png') })
  await page.setViewportSize({ width: 1440, height: 900 })
  await page.locator('.session-item').filter({ hasText: '保留这些屏幕照片' }).getByRole('button', { name: '删除此会话' }).click()
  await expect(images).toHaveCount(0)
  await expect.poll(() => page.evaluate(async () => {
    const db = await new Promise((resolve, reject) => { const r = indexedDB.open('mes-chat-images', 1); r.onsuccess = () => resolve(r.result); r.onerror = () => reject(r.error) })
    return await new Promise(resolve => { const r = db.transaction('images').objectStore('images').count(); r.onsuccess = () => { db.close(); resolve(r.result) } })
  })).toBe(0)
})

test('saved photos are scoped to account and conversation with independent cleanup', async ({ page }) => {
  await setup(page)
  const result = await page.evaluate(async () => {
    const { saveChatImages, readChatImage, pruneChatImages } = await import('/src/utils/chatImages.js')
    const blob = new File(['private test image'], 'private.png', { type: 'image/png' })
    const image = { id: 'private-image', name: blob.name, type: blob.type, size: blob.size, file: blob }
    await saveChatImages('account-a', 'session-a', [image])
    const same = await readChatImage('account-a', 'session-a', image.id)
    const otherAccount = await readChatImage('account-b', 'session-a', image.id)
    const otherSession = await readChatImage('account-a', 'session-b', image.id)
    await pruneChatImages('account-b', [])
    const retained = await readChatImage('account-a', 'session-a', image.id)
    await pruneChatImages('account-a', [])
    const removed = await readChatImage('account-a', 'session-a', image.id)
    return { same: await same.text(), otherAccount, otherSession, retained: !!retained, removed }
  })
  expect(result).toEqual({ same: 'private test image', otherAccount: null, otherSession: null, retained: true, removed: null })
})

test('unavailable browser storage preserves sent previews with a visible retention warning', async ({ page }) => {
  const { files } = await setup(page)
  await page.evaluate(() => { indexedDB.open = () => { throw new DOMException('Storage unavailable', 'QuotaExceededError') } })
  await page.getByLabel('选择图片或文本资料').setInputFiles(files.slice(0, 1))
  await page.getByRole('button', { name: '发送问题', exact: true }).click()
  await expect(page.locator('.answer-content').last()).toContainText('已分析 one.png')
  await expect(page.locator('.user-bubble .sent-image img')).toHaveCount(1)
  await expect(page.getByText('图片仅在当前页面可用，浏览器未能保存，请勿关闭页面。', { exact: true })).toBeVisible()
})

test('a failed batch preserves failed and unsent images without repeating completed uploads', async ({ page }) => {
  const state = await setup(page, { failAt: 2 })
  await page.getByLabel('选择图片或文本资料').setInputFiles(state.files)
  await page.getByRole('button', { name: '发送问题', exact: true }).click()
  await expect(page.locator('.image-attachment')).toHaveCount(2)
  expect(state.calls.map(c => c.filename)).toEqual(['one.png', 'two.png'])
  await expect(page.getByRole('button', { name: '移除图片 two.png', exact: true })).toBeVisible()
  await page.getByRole('button', { name: '发送问题', exact: true }).click()
  await expect(page.locator('.answer-content').last()).toContainText('已分析 three.png')
  expect(state.calls.map(c => c.filename)).toEqual(['one.png', 'two.png', 'two.png', 'three.png'])
})

test('stopping a batch prevents the next upload and restores pending thumbnails', async ({ page }) => {
  const state = await setup(page, { delay: 2000 })
  await page.getByLabel('选择图片或文本资料').setInputFiles(state.files.slice(0, 2))
  await page.getByRole('button', { name: '发送问题', exact: true }).click()
  await expect.poll(() => state.calls.length).toBe(1)
  await page.getByRole('button', { name: '停止回答', exact: true }).click()
  await expect(page.locator('.image-attachment')).toHaveCount(2)
  await page.waitForTimeout(2200)
  expect(state.calls).toHaveLength(1)
})

test('invalid image does not prevent other selected images and text remains editable', async ({ page }) => {
  const { files } = await setup(page)
  await page.getByLabel('选择图片或文本资料').setInputFiles([
    files[0], { name: 'too-large.png', mimeType: 'image/png', buffer: Buffer.alloc(6 * 1024 * 1024 + 1) }, files[1],
    { name: 'notes.txt', mimeType: 'text/plain', buffer: Buffer.from('检查屏幕边缘') },
  ])
  await expect(page.locator('.image-attachment')).toHaveCount(2)
  await expect(page.getByRole('textbox', { name: '输入问题', exact: true })).toHaveValue('资料：notes.txt\n检查屏幕边缘')
})

test('pasted images can be removed together by starting a new conversation', async ({ page }) => {
  const { files } = await setup(page)
  await page.getByRole('textbox', { name: '输入问题', exact: true }).evaluate((el, files) => {
    const clipboardData = new DataTransfer()
    for (const file of files) clipboardData.items.add(new File([new Uint8Array(file.bytes)], file.name, { type: 'image/png' }))
    el.dispatchEvent(new ClipboardEvent('paste', { clipboardData, bubbles: true, cancelable: true }))
  }, files.slice(0, 2).map(file => ({ name: file.name, bytes: [...file.buffer] })))
  await expect(page.locator('.image-attachment')).toHaveCount(2)
  await page.getByRole('button', { name: '新对话', exact: true }).click()
  await expect(page.locator('.image-attachment')).toHaveCount(0)
  expect(await page.evaluate(() => window.__attachmentRevoked.length)).toBe(2)
})
