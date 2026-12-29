import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { fileURLToPath, URL } from 'node:url'

const previewBackend = process.env.SPOTWAVE_ISOLATED_PREVIEW === '1'
  ? 'http://127.0.0.1:18081'
  : 'http://127.0.0.1:8080'

export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url))
    }
  },
  // Preview the built UI through OpenResty on the existing CORS allowlist.
  preview: {
    host: '127.0.0.1',
    port: 15173,
    strictPort: true,
    proxy: {
      '/api': {
        target: previewBackend,
        changeOrigin: true,
        rewrite: path => path.replace(/^\/api/, '')
      },
      '/uploads': { target: previewBackend, changeOrigin: true }
    }
  },
  server: {
    port: 5173,
    proxy: {
      '/api': {
        target: 'http://127.0.0.1:8081',
        changeOrigin: true,
        rewrite: (path) => path.replace(/^\/api/, '')
      },
      '/uploads': {
        target: 'http://127.0.0.1:8081',
        changeOrigin: true
      }
    }
  }
})
