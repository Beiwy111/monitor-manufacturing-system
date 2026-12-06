import { defineConfig } from '@playwright/test'

export default defineConfig({
  testDir: './tests/chat',
  testMatch: 'attachments.spec.mjs',
  outputDir: './node_modules/.cache/mes/chat-attachment-tests',
  workers: 1,
  timeout: 30000,
  use: { baseURL: 'http://127.0.0.1:5191', browserName: 'chromium', channel: 'msedge', headless: true, viewport: { width: 1440, height: 900 } },
  webServer: { command: 'npm run dev -- --host 127.0.0.1 --port 5191 --strictPort', env: { MES_SKIP_LOCAL_SERVICES: '1' }, url: 'http://127.0.0.1:5191/login', timeout: 30000 },
})
