import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { resolve } from 'node:path'

export default defineConfig({
  base: '/ui/',
  plugins: [vue()],
  build: {
    outDir: '../src/main/resources/static/ui',
    rollupOptions: {
      preserveEntrySignatures: 'strict',
      input: { app: resolve('index.html'), dashboard: resolve('dashboard.html'), 'input-tools': resolve('src/legacy-input.js'), 'search-tools': resolve('src/search-tools.js') },
      output: {
        entryFileNames: chunk => ['input-tools', 'search-tools'].includes(chunk.name) ? chunk.name + '.js' : 'assets/[name]-[hash].js',
        assetFileNames: asset => asset.names?.includes('input-tools.css') ? 'input-tools.css' : 'assets/[name]-[hash][extname]'
      }
    }
  },
  server: {
    proxy: {
      '/ai': 'http://127.0.0.1:8080'
    }
  }
})
