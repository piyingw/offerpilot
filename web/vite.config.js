import { fileURLToPath } from 'node:url'
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

const proxy = { '/api': { target: process.env.CAREER_BACKEND_URL || 'http://127.0.0.1:8080' } }
export default defineConfig({
  plugins: [vue()],
  publicDir: fileURLToPath(new URL('../samples/', import.meta.url)),
  server: { host: '127.0.0.1', proxy, strictPort: true },
  preview: { host: '127.0.0.1', proxy, strictPort: true },
})
