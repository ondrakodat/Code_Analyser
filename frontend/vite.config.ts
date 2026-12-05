import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig(({ mode }) => {
  const { API_PORT, CODE_VISUALISER_API_TARGET } = loadEnv(mode, '../', [
    'API_PORT',
    'CODE_VISUALISER_API_TARGET',
  ])
  const proxy = {
    '/api/v1': {
      target: CODE_VISUALISER_API_TARGET || `http://127.0.0.1:${API_PORT || 8080}`,
    },
  }
  return {
    plugins: [vue()],
    server: { host: '127.0.0.1', proxy },
    preview: { host: '127.0.0.1', proxy },
  }
})
