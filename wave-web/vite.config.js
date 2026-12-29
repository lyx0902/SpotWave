import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { fileURLToPath, URL } from 'node:url'

export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url))
    }
  },
  // Keep the isolation preview independent of the normal dev server and its API.
  ...(process.env.SPOTWAVE_ISOLATED_PREVIEW === '1' && {
    preview: {
      host: '127.0.0.1',
      port: 15173,
      strictPort: true,
      proxy: {
        '/api': {
          target: 'http://127.0.0.1:18081',
          changeOrigin: true,
          rewrite: path => path.replace(/^\/api/, '')
        },
        '/uploads': { target: 'http://127.0.0.1:18081', changeOrigin: true }
      }
    }
  }),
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
