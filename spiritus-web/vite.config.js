import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// Бэкенд не настраивает CORS, а refresh-cookie живёт на path /api/auth.
// Поэтому клиент ходит в same-origin /api, а Vite проксирует:
//   /api/*          -> spiritus-app         (REST, по умолчанию localhost:8080)
//   /api/events/*   -> spiritus-notification (SSE, по умолчанию localhost:8081)
// В docker-compose цели задаются через VITE_API_PROXY_TARGET / VITE_SSE_PROXY_TARGET.
const apiTarget = process.env.VITE_API_PROXY_TARGET || 'http://localhost:8080';
const sseTarget = process.env.VITE_SSE_PROXY_TARGET || 'http://localhost:8081';

const proxy = {
  '/api/events/stream': {
    target: sseTarget,
    changeOrigin: true,
  },
  '/api': {
    target: apiTarget,
    changeOrigin: true,
  },
};

export default defineConfig({
  plugins: [react()],
  server: {
    port: 9845,
    host: true,
    proxy,
  },
  preview: {
    port: 9845,
    host: true,
    proxy,
  },
});
