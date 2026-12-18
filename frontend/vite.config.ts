import { fileURLToPath, URL } from 'node:url'

import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import tailwindcss from '@tailwindcss/vite'
import vueDevTools from 'vite-plugin-vue-devtools'

// https://vite.dev/config/
export default defineConfig({
  plugins: [vue(), tailwindcss(), vueDevTools()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  server: {
    // Dev only: forward API calls to Spring Boot so the browser sees one origin (same as prod, ADR-002).
    proxy: {
      '/api': 'http://localhost:8080',
      // The local profile serves Actuator on its own port, bound to 127.0.0.1 (application.yml).
      '/actuator': 'http://127.0.0.1:8081',
    },
  },
})
