import { createApp } from 'vue'
import { createPinia } from 'pinia'
import { provideGlobalConfig } from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import { initUserStorageSync } from './stores/user'
import { initPetSync } from './stores/pet'
import App from './App.vue'
import router from './router'
// Element Plus 组件样式已改由 unplugin-vue-components 按需注入（见 vite.config.js），
// 不再全量引入 element-plus/dist/index.css（364KB，首屏渲染阻塞）。
// 但深色主题变量是全局 CSS 变量，必须保留全量引入，否则 el-dialog/el-select 深色下仍是白底。
import 'element-plus/theme-chalk/dark/css-vars.css'
import './styles/el-plus-theme.css'
import './styles/el-feedback.css'
import './styles/jelly-confirm.css'
import AppIcon from './components/AppIcon.vue'

// 生产环境静音调试日志（60+ 处 console.log 是开发期排查用的，不该带到用户控制台）
if (import.meta.env.PROD) {
  console.log = () => {}
  console.debug = () => {}
}

const app = createApp(App)
// 全站统一线性图标：全局注册，模板里直接写 <AppIcon name="moon" />，各页面不用 import
app.component('AppIcon', AppIcon)
app.use(createPinia())   // 必须在 router/组件挂载前：登录态 store 要在路由守卫里就能用
initUserStorageSync()    // 跨标签页同步登录态（A 标签登出 → B 标签立即生效）
initPetSync()            // 桌宠联动：日记保存 / 切回页面 / 开关跨标签同步
app.use(router)
// 全局中文语言包：第三个参数 true 让 ElMessage/ElMessageBox 这类命令式 API
// 也拿到中文（它们脱离组件树，<el-config-provider> 包裹不到），按钮不再显示 OK/Cancel。
provideGlobalConfig({ locale: zhCn }, app, true)
app.mount('#app')