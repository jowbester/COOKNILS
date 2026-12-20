import { defineConfig } from 'vite'
import { svelte } from '@sveltejs/vite-plugin-svelte'

// Im Entwicklungsmodus gehen API-Aufrufe an den lokal laufenden Server (Port 8080)
export default defineConfig({
  plugins: [svelte()],
  server: {
    proxy: {
      '/api': 'http://localhost:8080',
      '/images': 'http://localhost:8080',
    },
  },
  build: {
    target: 'safari16',
    chunkSizeWarningLimit: 2000,
  },
})
