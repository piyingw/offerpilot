import { fileURLToPath } from 'node:url'
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

const proxy = { '/api': { target: process.env.CAREER_BACKEND_URL || 'http://127.0.0.1:8080' } }
export default defineConfig({
  plugins: [vue()],
  publicDir: process.env.VITE_ACCOUNT_MODE === 'true' ? false : fileURLToPath(new URL('../samples/', import.meta.url)),
  server: { host: '127.0.0.1', proxy, strictPort: true, fs: {
    deny: ['.env', '.env.*', '*.{crt,pem}', '**/.git/**', '**/.secrets/**', '**/.account-runtime/**'],
  } },
  preview: { host: '127.0.0.1', proxy, strictPort: true },
})
