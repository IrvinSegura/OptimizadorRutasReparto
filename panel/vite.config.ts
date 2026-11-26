import react from '@vitejs/plugin-react'
import { fileURLToPath } from 'node:url'
import { loadEnv } from 'vite'
import { defineConfig } from 'vitest/config'

// The API is served under the panel's own origin: the refresh cookie is SameSite=Strict and lives on /api/v1/auth
export default defineConfig(({ mode }) => ({
  plugins: [react()],
  // Code shared with the other apps (see shared/), compiled into each build
  resolve: { alias: { '@shared': fileURLToPath(new URL('../shared/src', import.meta.url)) } },
  server: {
    port: 5173,
    strictPort: true,
    // npm workspaces install the packages in the root node_modules
    fs: { allow: ['.', '../shared', '../node_modules'] },
    proxy: {
      '/api': { target: loadEnv(mode, '.', '').API_URL || 'http://localhost:8080' },
    },
  },
  // Lazy screens import MapLibre; bundling it up front saves a dev-server reload the first time a map opens
  optimizeDeps: { include: ['maplibre-gl'] },
  // MapLibre alone is about 1 MB; it sits in its own chunk that only the map screens load
  build: { chunkSizeWarningLimit: 1_200 },
  test: {
    environment: 'jsdom',
  },
}))
