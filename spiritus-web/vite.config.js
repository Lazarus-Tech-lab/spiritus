import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
import { readFileSync } from 'node:fs';

// Фронт и API — один origin: в проде / и /api/** раздаёт nginx,
// Cookie refresh живёт на path /api/auth, CORS не нужен.
//
// Локальная разработка веба без стека: `npm run dev` на :9845,
// /api проксируется на удалённый API (самоподписанный сертификат → secure: false).
// Адрес API настраивается через WEB_DEV_API (env обязателен).
const pkg = JSON.parse(readFileSync(new URL('./package.json', import.meta.url), 'utf8'));

export default defineConfig({
  plugins: [react()],
  define: { __APP_VERSION__: JSON.stringify(pkg.version) },
  server: {
    port: 9845,
    host: true,
    proxy: {
      '/api': {
        target: process.env.WEB_DEV_API,
        changeOrigin: true,
        secure: false,
        credentials: 'include',
      },
    },
  },
  preview: {
    port: 9845,
    host: true,
  },
});
