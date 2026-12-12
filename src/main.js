import Vue from 'vue'

import App from './App.vue'
import router from './router'
import { LN_DEMO, setupLinuxNativeDemo, readLinuxNativeGuestAck } from './lib/linux-native-demo'

import './assets/main.css'

/**
 * 调试/演示钩子：不改变任何插件 API。
 * 用法（WebView 控制台 / adb webview-eval）：
 *   await __LN_DEMO__.setup()
 *   await __LN_DEMO__.readAck()
 */
window.__LN_DEMO__ = {
  info: LN_DEMO,
  setup: setupLinuxNativeDemo,
  readAck: readLinuxNativeGuestAck
}

new Vue({
  router,
  render: (h) => h(App)
}).$mount('#app')

// CI / 自动化验证模式：构建时设置 VITE_AUTOTEST=1，App 启动后直接进插件测试页并自动跑用例
if (import.meta.env.VITE_AUTOTEST === '1') {
  router.replace('/plugin-test?autotest=1').catch(() => {})
}
