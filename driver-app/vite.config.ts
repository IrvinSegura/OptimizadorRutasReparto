import basicSsl from '@vitejs/plugin-basic-ssl'
import react from '@vitejs/plugin-react'
import { loadEnv } from 'vite'
import { VitePWA } from 'vite-plugin-pwa'
import { fileURLToPath } from 'node:url'
import { defineConfig } from 'vitest/config'

// Camera, GPS and the service worker need a secure origin. localhost is one; a phone on the LAN needs HTTPS, either
// from a tunnel (cloudflared, which gives a public https URL) or from DRIVER_APP_HTTPS=1 with a self-signed certificate
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, '.', '')
  const https = env.DRIVER_APP_HTTPS === '1'
  // The Android build (npm run android:sync) takes its server from the activation link; VITE_API_URL is only the one
  // for a driver who pastes the code alone, and Android only lets it reach https
  if (mode === 'android' && env.VITE_API_URL && !/^https:\/\//.test(env.VITE_API_URL)) {
    throw new Error('VITE_API_URL in driver-app/.env.android must start with https:// (see .env.android.example)')
  }
  return {
    plugins: [
      react(),
      ...(https ? [basicSsl()] : []),
      VitePWA({
        registerType: 'autoUpdate',
        includeAssets: ['icon.svg'],
        manifest: {
          name: 'Mi ruta',
          short_name: 'Mi ruta',
          description: 'La ruta del día para el chofer, con o sin señal',
          lang: 'es',
          start_url: '/',
          display: 'standalone',
          orientation: 'portrait',
          background_color: '#0b1d3a',
          theme_color: '#0b1d3a',
          icons: [{ src: 'icon.svg', sizes: 'any', type: 'image/svg+xml', purpose: 'any maskable' }],
        },
        workbox: {
          // Only the Latin font subset is precached (Spanish needs nothing else); other glyphs fall back offline
          globPatterns: ['**/*.{js,css,html,svg}', '**/inter-latin-wght-*.woff2'],
          // The shell is cached; the API never is: the app keeps its own data in IndexedDB
          navigateFallback: '/index.html',
          navigateFallbackDenylist: [/^\/api\//],
          // The route-change notices (public/push-sw.js) and the map without signal (public/map-sw.js)
          importScripts: ['push-sw.js', 'map-sw.js'],
        },
        devOptions: { enabled: env.DRIVER_APP_SW === '1', type: 'module' },
      }),
    ],
    // Code shared with the other apps (see shared/), compiled into each build
    resolve: { alias: { '@shared': fileURLToPath(new URL('../shared/src', import.meta.url)) } },
    server: {
      port: 5174,
      // npm workspaces install the packages in the root node_modules
      fs: { allow: ['.', '../shared', '../node_modules'] },
      strictPort: true,
      host: true,
      allowedHosts: ['.trycloudflare.com'],
      proxy: {
        '/api': { target: env.API_URL || 'http://localhost:8080' },
      },
    },
    preview: { port: 5174, host: true, proxy: { '/api': { target: env.API_URL || 'http://localhost:8080' } } },
    // MapLibre alone is about 1 MB and cannot be split; it sits in its own chunk that only the map screen loads
    build: { chunkSizeWarningLimit: 1_200 },
    test: { environment: 'jsdom' },
  }
})
