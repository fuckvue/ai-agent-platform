import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig({
  base: '/ui/',
  plugins: [vue()],
  build: {
    outDir: '../src/main/resources/static/ui'
  },
  server: {
    proxy: {
      '/ai': 'http://127.0.0.1:8080'
    }
  }
})
