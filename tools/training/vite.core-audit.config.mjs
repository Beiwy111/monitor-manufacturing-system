import base from '../../frontend/vite.config.js'
import { fileURLToPath } from 'node:url'
process.env.MES_SKIP_LOCAL_SERVICES = '1'
export default {
  ...base,
  root: fileURLToPath(new URL('../../frontend/', import.meta.url)),
  server: {
    ...base.server, host: '127.0.0.1', port: 25173, strictPort: true,
    // Never route a copied-data page into the original assistant environment.
    proxy: { '/api': { target: 'http://127.0.0.1:28088', changeOrigin: true, rewrite: p => p.replace(/^\/api/, '') } }
  }
}
