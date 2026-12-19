import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { bridge } from './server/bridge'

const port = Number(process.env.XQ_PORT || 5217)
export default defineConfig({
  plugins: [vue(), bridge(port)],
  server: {
    host: '127.0.0.1',
    port,
    strictPort: true,
    cors: false,
    hmr: { path: '/vite-hmr' },
    watch: { ignored: ['**/evidence/**', '**/test/**'] },
    fs: { strict: true },
  },
})
