import react from '@vitejs/plugin-react'
import { loadEnv } from 'vite'
import { fileURLToPath } from 'node:url'
import { defineConfig } from 'vitest/config'

// The page customers open from a notice: /s/<token>. It talks to the API on the same origin, through this proxy
// while developing and through the reverse proxy in production
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, '.', '')
  const api = { '/api': { target: env.API_URL || 'http://localhost:8080' } }
  return {
    plugins: [react()],
    // Code shared with the other apps (see shared/), compiled into each build
    resolve: { alias: { '@shared': fileURLToPath(new URL('../shared/src', import.meta.url)) } },
    server: {
      port: 5175,
      strictPort: true,
      // npm workspaces install the packages in the root node_modules
      fs: { allow: ['.', '../shared', '../node_modules'] },
      host: true,
      allowedHosts: ['.trycloudflare.com'],
      proxy: api,
    },
    preview: { port: 5175, host: true, proxy: api },
    // MapLibre alone is about 1 MB and cannot be split; it sits in its own chunk that only the map screen loads
    build: { chunkSizeWarningLimit: 1_200 },
    test: { environment: 'jsdom' },
  }
})
