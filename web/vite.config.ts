import react from '@vitejs/plugin-react';
import { defineConfig, loadEnv } from 'vite';

// The proxy adds each organisation's token, so tokens never reach the browser.
// For that reason the dashboard only listens on this computer.
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, '..', '');
  const org = (prefix: string, target: string, token = '') => ({
    target, changeOrigin: true,
    rewrite: (path: string) => path.replace(prefix, '/api/v1'),
    headers: { Authorization: `Bearer ${token}` },
  });
  return {
    plugins: [react()],
    server: {
      host: '127.0.0.1', port: 5173,
      proxy: {
        '/api/org-a': org('/api/org-a', env.CORE_A ?? 'http://localhost:8081', env.ADMIN_TOKEN_A),
        '/api/org-b': org('/api/org-b', env.CORE_B ?? 'http://localhost:8082', env.ADMIN_TOKEN_B),
      },
    },
  };
});
