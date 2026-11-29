import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { resolve } from 'path'
export default defineConfig({
  plugins: [vue()],
  build: { outDir: resolve(__dirname, '../backend/src/main/resources/static'), emptyOutDir: true },
  server: { port: 5173, proxy: { '/api': { target: 'http://localhost:8088', changeOrigin: true } } },
})
