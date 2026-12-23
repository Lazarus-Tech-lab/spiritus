import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// Прокси нет (#275): фронт и API — один origin. Фронт раздаётся тем же nginx,
// что и бэк: nginx/location / -> spiritus-web:9845, /api/** -> бэкенд.
// Cookie refresh живёт на path /api/auth, CORS не нужен.
//
// Локальная разработка — через общий стек: `docker compose up --build`
// (фронт на https://localhost:7788/). `npm run dev` без стека API не видит.
export default defineConfig({
  plugins: [react()],
  server: {
    port: 9845,
    host: true,
  },
  preview: {
    port: 9845,
    host: true,
  },
});
