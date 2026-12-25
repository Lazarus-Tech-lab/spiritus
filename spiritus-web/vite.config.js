import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// Фронт и API — один origin: в проде / и /api/** раздаёт nginx,
// Cookie refresh живёт на path /api/auth, CORS не нужен.
//
// Локальная разработка веба без стека: `npm run dev` на :9845,
// /api проксируется на удалённый API (самоподписанный сертификат → secure: false).
// Адрес API настраивается через WEB_DEV_API (по умолчанию — рабочий сервер).
export default defineConfig({
  plugins: [react()],
  server: {
    port: 9845,
    host: true,
    proxy: {
      '/api': {
        target: process.env.WEB_DEV_API || 'https://185.34.155.83:7788',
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
