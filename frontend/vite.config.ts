import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
import { VitePWA } from 'vite-plugin-pwa';

export default defineConfig({
  plugins: [
    react(),
    VitePWA({
      registerType: 'autoUpdate',
      includeAssets: ['icons/icon.svg', 'icons/icon-maskable.svg'],
      manifest: {
        name: 'Krikbuzz Live',
        short_name: 'Krikbuzz',
        description: 'Real-time cricket match centre with live scores, commentary, predictions, and AI.',
        theme_color: '#0A0F1F',
        background_color: '#0A0F1F',
        display: 'standalone',
        start_url: '/',
        icons: [
          {
            src: '/icons/icon.svg',
            sizes: 'any',
            type: 'image/svg+xml',
            purpose: 'any',
          },
          {
            src: '/icons/icon-maskable.svg',
            sizes: 'any',
            type: 'image/svg+xml',
            purpose: 'maskable',
          },
        ],
      },
      workbox: {
        // Precache app shell and lightweight graphics (exclude large mp4 hero video)
        globPatterns: ['**/*.{js,css,html,svg,png,jpg,jpeg,webp,woff2}'],
        globIgnores: ['**/videos/**'],
        navigateFallback: '/index.html',
        navigateFallbackDenylist: [/^\/api\//, /^\/ws/],
        runtimeCaching: [
          {
            // Latest /api/matches (public GET only, never caches Authorization headers or writes)
            urlPattern: ({ request, url }) =>
              request.method === 'GET' &&
              !request.headers.get('authorization') &&
              url.pathname === '/api/matches',
            handler: 'NetworkFirst',
            options: {
              cacheName: 'krikbuzz-matches-cache',
              networkTimeoutSeconds: 4,
              cacheableResponse: { statuses: [200] },
              expiration: {
                maxEntries: 5,
                maxAgeSeconds: 60 * 60 * 24,
              },
            },
          },
          {
            // Latest /api/matches/:id/balls (public GET only, never caches Authorization headers or writes)
            urlPattern: ({ request, url }) =>
              request.method === 'GET' &&
              !request.headers.get('authorization') &&
              /^\/api\/matches\/[^/]+\/balls$/.test(url.pathname),
            handler: 'NetworkFirst',
            options: {
              cacheName: 'krikbuzz-balls-cache',
              networkTimeoutSeconds: 4,
              cacheableResponse: { statuses: [200] },
              expiration: {
                maxEntries: 10,
                maxAgeSeconds: 60 * 60 * 24,
              },
            },
          },
        ],
      },
    }),
  ],
  server: {
    port: 5173,
  },
});
