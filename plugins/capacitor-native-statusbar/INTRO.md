# capacitor-native-statusbar · 插件概览

**一句话**：设置状态栏背景色和文字/图标亮暗样式；不依赖官方 `@capacitor/status-bar` 的
“改系统颜色”路径，Android 15+ 也能生效。

## 平台

- **Android**：自绘状态栏色块 + `WindowInsets`；兼容 edge-to-edge；
- **iOS**：在状态栏区域放一个自绘 `UIView`，并调用 Capacitor 的 `setStatusBarStyle`；
- **Web**：固定定位色带，仅开发预览。

## 核心 API

```ts
await NativeStatusBar.setBackgroundColor({ color: '#FF5722' });
await NativeStatusBar.setStyle({ style: 'dark' }); // light / dark / default
const info = await NativeStatusBar.getInfo();
// { color, style, height, usingOverlay, edgeToEdge, overlayInEdgeToEdge }
```

## 注意事项

- iOS 的 `overlayInEdgeToEdge` 只记录/返回，不改变是否绘制色块；系统状态栏是透明层，
  自绘背景始终在最上层。要真正“内容铺到状态栏下”，配合 `capacitor-webview-to-edge`
  并把背景设为透明；
- `setBackgroundColor` 传 `transparent`/`#00000000` 会移除色块；
- 与 `capacitor-fullscreen` 同用时，状态栏隐藏后自绘色块可能仍可见，见 fullscreen INTRO。

---

> **验证状态（2026-12-05）**：Android 真机（API 29）+ 模拟器（API 36）通过；iOS 由 CI 编译验证（除 `capacitor-linux` 外无 iOS 运行时 CI）。
