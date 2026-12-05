# capacitor-set-force-dark · 插件概览

**一句话**：统一控制 WebView 的“强制暗色”行为，并把 `data-theme`/`color-scheme`
注入页面，避免 MIUI 等 ROM 把页面颜色反坏。

## 平台

- **Android**：设置 WebView `forceDark` / `algorithmicDarkening`（按系统版本）；
- **iOS**：没有 forceDark 概念，只做主题注入 + `overrideUserInterfaceStyle`；
- **Web**：注入 `data-theme`/`color-scheme`，不控制浏览器暗色算法。

## 核心 API

```ts
await SetForceDark.setTheme({ theme: 'dark' }); // light / dark / system
const t = await SetForceDark.getTheme();
await SetForceDark.setForceDark({ enabled: true }); // Android 实际生效；iOS no-op
const info = await SetForceDark.getInfo();
// { isDark, themeInjected, forceDarkEnabled, isForced, webViewUserAgent, requestedTheme }
SetForceDark.addListener('themeChanged', (t) => {});
```

## 注意事项

- iOS 的 `setForceDark` 是 no-op，`getInfo().forceDarkEnabled` 只反映设置值，不改变渲染；
- 主题注入在页面 reload 后可能丢失，重新调用 `setTheme()`/`getInfo()` 或监听 `themeChanged` 处理；
- 页面 CSS 用 `html[data-theme='dark']` 比 `prefers-color-scheme` 更可控。

---

> **验证状态（2026-12-05）**：Android 真机（API 29）+ 模拟器（API 36）通过；iOS 由 CI 编译验证（除 `capacitor-linux` 外无 iOS 运行时 CI）。
