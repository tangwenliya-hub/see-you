import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import Components from 'unplugin-vue-components/vite'
import AutoImport from 'unplugin-auto-import/vite'
import { ElementPlusResolver } from 'unplugin-vue-components/resolvers'

export default defineConfig({
  plugins: [
    vue(),
    // ===== Element Plus 按需引入 =====
    // 原先 main.js 全量 app.use(ElementPlus) + 全量 CSS，首屏要下载
    // vendor-element JS 964KB + CSS 364KB（公网经 Cloudflare 时卡在加载页的主因）。
    // 这两个插件扫描源码，只把用到的 15 个 el-* 组件 / 3 个 El* API 打进 bundle。
    Components({
      resolvers: [ElementPlusResolver()],
      dts: false, // JS 项目不需要生成 components.d.ts
    }),
    AutoImport({
      resolvers: [ElementPlusResolver()],
      dts: false,
    }),
  ],
  resolve: { alias: { '@': '/src' } },
  build: {
    rollupOptions: {
      output: {
        // 手动分包：把不常变动的第三方库拆成独立 chunk。
        // 好处：业务代码迭代后浏览器只需重新下载业务 chunk，
        // element-plus / vue / echarts 命中浏览器缓存。
        manualChunks(id) {
          if (id.includes('node_modules')) {
            // Element Plus 不再强制合并成一个 chunk：
            // 按需引入后，让 Rollup 按引用关系自动分包 —— 只有首页/登录页用到的
            // el-button/el-input 等进首屏，后台专用的 el-table/el-pagination 等
            // 只在该页面被访问时才加载，避免首屏白等 800KB。
            if (id.includes('element-plus') || id.includes('@element-plus')) return undefined
            if (id.includes('echarts') || id.includes('zrender')) return 'vendor-echarts'
            if (id.includes('vue') || id.includes('pinia')) return 'vendor-vue'
            return 'vendor-misc'
          }
        },
      },
    },
  },
  server: {
    port: 5173,
    // 代理后端！前端 /api/* → 后端 http://127.0.0.1:8081/*
    // ⚠️ 这里必须写 127.0.0.1 而不是 localhost：
    //    localhost 在部分环境下先解析成 IPv6 的 ::1，而 http-proxy 不做 IPv4 回退，
    //    Java 进程重启后偶发「::1 拒绝连接」，整个后台所有接口 502，页面表现为全是 0/空白。
    proxy: {
      '/api': {
        target: 'http://127.0.0.1:8081',
        changeOrigin: true,
        rewrite: (p) => p.replace(/^\/api/, ''),
      },
      // 文件上传后访问图片的代理
      '/upload': {
        target: 'http://127.0.0.1:8081',
        changeOrigin: true,
      },
      // WebSocket 实时推送
      '/ws': {
        target: 'ws://127.0.0.1:8081',
        ws: true,
        changeOrigin: true,
      },
    },
  },
})