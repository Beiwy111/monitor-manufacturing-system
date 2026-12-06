import { test, expect } from '@playwright/test'

// Exercise the real Vue camera independently of the surrounding management dialog.
const ready = { ready: true, box: { x: 0.25, y: 0.2, width: 0.4, height: 0.5 } }

async function mountCamera(page, manualCapture = true) {
  await page.route('**/camera-component-test', route => route.fulfill({ contentType: 'text/html', body: '<div id="camera-test"></div>' }))
  await page.goto('/camera-component-test')
  await page.evaluate(async manual => {
    // Use Vite's resolved dependency URLs (including its version query) to avoid
    // installing a separate Pinia module instance from the one used by the API.
    const source = await (await fetch('/src/main.js')).text()
    const dependency = name => source.match(new RegExp(`from ["']([^"']*/${name}\\.js[^"']*)["']`))[1]
    const { createApp, h, reactive } = await import(dependency('vue'))
    const { createPinia } = await import(dependency('pinia'))
    const { default: ElementPlus } = await import(dependency('element-plus'))
    const { default: Camera } = await import('/src/components/face/FaceCamera.vue')
    window.cameraCaptures = []; window.cameraStops = 0
    window.cameraProps = reactive({ allowed: true, consentVersion: 'synthetic-test', manualCapture: manual })
    const canvas = document.createElement('canvas'); canvas.width = 640; canvas.height = 480
    const context = canvas.getContext('2d')
    window.paintCamera = color => { context.fillStyle = color; context.fillRect(0, 0, 640, 480) }
    window.paintCamera('#ff0000')
    Object.defineProperty(navigator.mediaDevices, 'getUserMedia', { configurable: true, value: async () => {
      const stream = canvas.captureStream(20)
      const timer = setInterval(() => context.fillRect(0, 0, 640, 480), 30)
      for (const track of stream.getTracks()) { const stop = track.stop.bind(track); track.stop = () => { window.cameraStops++; clearInterval(timer); stop() } }
      return stream
    } })
    const app = createApp({ render: () => h(Camera, { ...window.cameraProps, onCapture: (photo, box) => window.cameraCaptures.push({ photo, box }) }) })
    app.use(createPinia()); app.use(ElementPlus); app.mount('#camera-test')
    window.unmountCamera = () => app.unmount()
  }, manualCapture)
  await page.getByRole('button', { name: '开始自动检测', exact: true }).click()
}

test('manual capture waits for a click and validates the exact click frame serially', async ({ page }) => {
  const requests = []; let releaseLive, releaseCapture
  await page.route('**/api/auth/face/preview', async route => {
    requests.push(route.request().postDataJSON())
    if (requests.length === 3) await new Promise(resolve => { releaseLive = resolve })
    if (requests.length === 4) await new Promise(resolve => { releaseCapture = resolve })
    await route.fulfill({ json: { code: 200, data: ready } })
  })
  await mountCamera(page)
  await expect.poll(() => requests.length).toBe(3)
  expect(await page.evaluate(() => window.cameraCaptures.length)).toBe(0)
  await page.evaluate(() => window.paintCamera('#00ff00'))
  await page.waitForTimeout(100)
  await page.getByRole('button', { name: '拍照', exact: true }).click()
  await page.evaluate(() => window.paintCamera('#0000ff'))
  await page.waitForTimeout(100)
  expect(requests).toHaveLength(3)
  releaseLive()
  await expect.poll(() => requests.length).toBe(4)
  expect(await page.evaluate(() => window.cameraCaptures.length)).toBe(0)
  releaseCapture()
  await expect.poll(() => page.evaluate(() => window.cameraCaptures.length)).toBe(1)
  const capture = await page.evaluate(() => window.cameraCaptures[0])
  expect(capture.photo).toBe(requests[3].imageBase64)
  expect(capture.box).toEqual(ready.box)
  const pixel = await page.evaluate(async photo => {
    const img = new Image(); img.src = photo; await img.decode()
    const canvas = document.createElement('canvas'); canvas.width = canvas.height = 1
    const context = canvas.getContext('2d'); context.drawImage(img, 0, 0, 1, 1)
    return Array.from(context.getImageData(0, 0, 1, 1).data)
  }, capture.photo)
  expect(pixel[1]).toBeGreaterThan(240); expect(pixel[0]).toBeLessThan(15); expect(pixel[2]).toBeLessThan(15)
  expect(await page.evaluate(() => window.cameraStops)).toBeGreaterThan(0)
  await expect(page.locator('video')).toBeHidden()
})

for (const cancel of ['consent', 'unmount']) {
  test(`manual capture cannot emit after ${cancel} cancels validation`, async ({ page }) => {
    let count = 0, release
    await page.route('**/api/auth/face/preview', async route => {
      count++
      if (count === 2) await new Promise(resolve => { release = resolve })
      await route.fulfill({ json: { code: 200, data: ready } }).catch(() => {})
    })
    await mountCamera(page)
    await expect.poll(() => count).toBe(1)
    await expect(page.locator('.face-camera__box')).toBeVisible()
    await page.getByRole('button', { name: '拍照', exact: true }).click()
    await expect.poll(() => count).toBe(2)
    await page.evaluate(action => action === 'consent' ? window.cameraProps.allowed = false : window.unmountCamera(), cancel)
    release()
    await page.waitForTimeout(150)
    expect(await page.evaluate(() => window.cameraCaptures.length)).toBe(0)
    expect(await page.evaluate(() => window.cameraStops)).toBeGreaterThan(0)
  })
}

test('default mode still captures automatically after two stable frames', async ({ page }) => {
  await page.route('**/api/auth/face/preview', route => route.fulfill({ json: { code: 200, data: ready } }))
  await mountCamera(page, false)
  await expect(page.getByRole('button', { name: '拍照', exact: true })).toHaveCount(0)
  await expect.poll(() => page.evaluate(() => window.cameraCaptures.length)).toBe(1)
  expect(await page.evaluate(() => window.cameraStops)).toBeGreaterThan(0)
})

test('a rejected click frame is not emitted even after a good live preview, and can be retaken', async ({ page }) => {
  let count = 0
  await page.route('**/api/auth/face/preview', route => {
    count++
    return route.fulfill({ json: { code: 200, data: count === 2 ? { ready: false, message: '当前照片不清晰，请重新拍照。' } : ready } })
  })
  await mountCamera(page)
  await expect(page.locator('.face-camera__box')).toBeVisible()
  await page.getByRole('button', { name: '拍照', exact: true }).click()
  await expect(page.getByRole('status')).toContainText('当前照片不清晰')
  expect(await page.evaluate(() => window.cameraCaptures.length)).toBe(0)
  await expect(page.locator('video')).toBeVisible()
  await page.getByRole('button', { name: '拍照', exact: true }).click()
  await expect.poll(() => page.evaluate(() => window.cameraCaptures.length)).toBe(1)
})

test('revoking consent discards a click frame queued behind live detection', async ({ page }) => {
  let count = 0, release
  await page.route('**/api/auth/face/preview', async route => {
    count++
    if (count === 1) await new Promise(resolve => { release = resolve })
    await route.fulfill({ json: { code: 200, data: ready } }).catch(() => {})
  })
  await mountCamera(page)
  await expect.poll(() => count).toBe(1)
  await page.getByRole('button', { name: '拍照', exact: true }).click()
  await page.evaluate(() => { window.cameraProps.allowed = false })
  release()
  await page.waitForTimeout(200)
  expect(count).toBe(1)
  expect(await page.evaluate(() => window.cameraCaptures.length)).toBe(0)
  await page.evaluate(() => { window.cameraProps.allowed = true })
  await page.getByRole('button', { name: '开始自动检测', exact: true }).click()
  await expect.poll(() => count).toBeGreaterThanOrEqual(2)
  expect(await page.evaluate(() => window.cameraCaptures.length)).toBe(0)
  await expect(page.getByRole('button', { name: '拍照', exact: true })).toBeEnabled()
})
