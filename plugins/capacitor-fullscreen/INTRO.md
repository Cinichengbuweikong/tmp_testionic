# capacitor-fullscreen · 插件概览

**一句话**：隐藏状态栏和底部 Home Indicator，让页面进入沉浸式全屏。

## 平台

- **iOS**：通过 Capacitor 的 `statusBarVisible` + Home Indicator 自动隐藏实现；
- **Android**：隐藏系统状态栏/导航栏（沉浸式），需要宿主配置相应 WindowInsets；
- **Web**：降级为记录状态 + 全屏 API（若浏览器允许）。

## 核心 API

```ts
await Fullscreen.enable();        // 进入全屏
await Fullscreen.disable();       // 退出全屏
await Fullscreen.setFullscreen({ enabled: true });
await Fullscreen.toggle();
const s = await Fullscreen.isFullscreen(); // { fullscreen, statusBarHidden, navigationBarHidden }
Fullscreen.addListener('fullscreenChanged', (s) => {});
```

## 与其它插件的关系

- 和 `capacitor-webview-to-edge` 不同：**Fullscreen 隐藏系统栏**，WebViewToEdge 只让内容
  延伸到仍然可见的系统栏下面；
- 和 `capacitor-native-statusbar` 同时用时，NativeStatusBar 自绘的状态栏背景层可能仍然可见，
  出现“状态栏内容没了但色块还在”的现象。需要背景色时请自行组合 webview-to-edge，
  或不要用 NativeStatusBar 设置背景。

## 注意事项

- 进入/退出全屏是异步的；连续调用 `toggle()` 已做串行化，避免读到旧状态。
- 退出后恢复的是进入前的系统栏状态，不是强制“显示”。

---

> **验证状态（2026-12-05）**：Android 真机（API 29）+ 模拟器（API 36）通过；iOS 由 CI 编译验证（除 `capacitor-linux` 外无 iOS 运行时 CI）。
