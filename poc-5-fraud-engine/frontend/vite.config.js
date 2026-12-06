import { defineConfig } from 'vite';

export default defineConfig({
  esbuild: { jsx: 'automatic' },
  server: {
    port: 3005,
    proxy: {
      '/api': 'http://localhost:8080',
    },
  },
});
