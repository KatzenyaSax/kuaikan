import { fileURLToPath, URL } from 'node:url'
import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'

// 本地开发通过 Vite proxy 打服务器上的真后端。
// P1 的 refresh token 放在 httpOnly cookie 里，所以必须 changeOrigin + 转发 cookie。
const API_TARGET = process.env.VITE_API_TARGET ?? 'https://www.katzenyasax.top'

export default defineConfig({
  plugins: [react(), tailwindcss()],

  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  server: {
    port: 5173,
    // 端口被占时直接失败，而不是静默换到下一个可用端口。
    // 静默漂移会让"我明明起了 dev server 但请求打到了旧进程"这种问题极难排查。
    strictPort: true,
    proxy: {
      '/api': {
        target: API_TARGET,
        changeOrigin: true,
        secure: true,
        cookieDomainRewrite: '',
      },
      // P4 的 SSE 会用到；Vite proxy 默认会缓冲，届时在这里加
      // configure: (proxy) => { ... 关闭缓冲 ... }
    },
  },
  build: {
    outDir: 'dist',
    sourcemap: false,
    target: 'es2022',
    cssCodeSplit: true,
    rollupOptions: {
      output: {
        manualChunks(id) {
          if (!id.includes('node_modules')) return undefined
          if (id.includes('/react-dom/') || id.includes('/react/') || id.includes('/scheduler/')) {
            return 'vendor-react'
          }
          if (id.includes('/react-router')) {
            return 'vendor-router'
          }
          if (id.includes('/@tanstack/react-query')) {
            return 'vendor-query'
          }
          if (id.includes('/lucide-react/')) {
            return 'vendor-icons'
          }
          if (
            id.includes('/react-markdown/') ||
            id.includes('/remark-') ||
            id.includes('/rehype-') ||
            id.includes('/unified/') ||
            id.includes('/mdast-') ||
            id.includes('/micromark') ||
            id.includes('/hast-') ||
            id.includes('/unist-') ||
            id.includes('/vfile') ||
            id.includes('/property-information/') ||
            id.includes('/comma-separated-tokens/') ||
            id.includes('/space-separated-tokens/')
          ) {
            return 'vendor-markdown'
          }
          return undefined
        },
      },
    },
  },
})
