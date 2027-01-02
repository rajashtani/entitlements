import { defineConfig, type Plugin } from 'vite';
import react from '@vitejs/plugin-react';
import tailwindcss from '@tailwindcss/vite';
import { federation } from '@module-federation/vite';

/**
 * Serves dev/index.html at "/" during `vite` dev server while keeping project root at "."
 * so Module Federation still exposes `/remoteEntry.js` on port 5174 and production builds
 * exclude the standalone dev harness completely.
 */
function devHarnessHtmlPlugin(): Plugin {
  return {
    name: 'dev-harness-html',
    apply: 'serve',
    configureServer(server) {
      server.middlewares.use((req, _res, next) => {
        if (req.url === '/' || req.url === '/index.html') {
          req.url = '/dev/index.html';
        }
        next();
      });
    },
  };
}

export default defineConfig(({ command }) => ({
  plugins: [
    devHarnessHtmlPlugin(),
    react(),
    tailwindcss(),
    federation({
      name: 'mfeAdmin',
      filename: 'remoteEntry.js',
      exposes: {
        './MfeAdminRoot': './src/MfeAdminRoot.tsx',
      },
      shared: {
        react: { singleton: true },
        'react-dom': { singleton: true },
      },
    }),
  ],
  build: {
    target: 'esnext',
    ...(command === 'build'
      ? {
          rollupOptions: {
            input: './src/index.ts',
          },
        }
      : {}),
  },
  server: {
    port: 5174,
    origin: 'http://localhost:5174',
    cors: true,
    proxy: {
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true,
        configure: (proxy) => {
          proxy.on('proxyReq', (proxyReq) => {
            proxyReq.removeHeader('origin');
          });
        },
      },
    },
  },
  preview: {
    port: 5174,
    cors: true,
    proxy: {
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true,
        configure: (proxy) => {
          proxy.on('proxyReq', (proxyReq) => {
            proxyReq.removeHeader('origin');
          });
        },
      },
    },
  },
}));
