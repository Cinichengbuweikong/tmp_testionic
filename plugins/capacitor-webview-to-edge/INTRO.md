# capacitor-webview-to-edge · 插件概览

**一句话**：让 WebView 内容延伸到状态栏/导航栏下面（edge-to-edge），并把安全区数值通过
CSS 变量和 API 交给页面；系统栏仍然可见。

## 平台

- **Android**：处理 edge-to-edge / WindowInsets；
- **iOS**：WebView 本身已铺满；`enable()` 把 `contentInset` 归零，`disable()` 把安全区加回；
- **Web**：只能读取 `env(safe-area-inset-*)`，无原生开关。

## 核心 API

```ts
await WebViewToEdge.enable();       // 内容贴边
await WebViewToEdge.disable();      // 内容让出状态栏/Home Indicator
await WebViewToEdge.setEnabled({ enabled: true });
const { enabled } = await WebViewToEdge.isEnabled();
const insets = await WebViewToEdge.getInsets(); // { top,right,bottom,left } CSS px
WebViewToEdge.addListener('insetsChanged', (i) => {});
```

页面配合：

```css
.header { padding-top: var(--safe-area-inset-top, env(safe-area-inset-top, 0px)); }
```

## 注意事项

- 它**不隐藏**系统栏；要隐藏请用 `capacitor-fullscreen`；
- **和 NativeStatusBar 同时用时看起来可能“没生效”**：NativeStatusBar 画的不透明色块会盖住
  铺到状态栏下面的内容。要把状态栏背景设为透明、用 Fullscreen，或去掉页面自己的 padding；
- iOS 第一次调用前保持 App 初始布局；`disable()` 会显式把安全区加回 `contentInset`；
- 页面整页 reload 后 CSS 变量需要重新注入（重新调用 `getInsets()`/`enable()`）。

---

> **验证状态（2026-12-05）**：Android 真机（API 29）+ 模拟器（API 36）通过；iOS 由 CI 编译验证（除 `capacitor-linux` 外无 iOS 运行时 CI）。
