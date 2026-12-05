# capacitor-keyboard-avoiding · 插件概览

**一句话**：监听软键盘高度/视口变化，并可让 WebView 自动缩到键盘上方，避免输入框被遮挡。

## 平台

- **iOS**：监听 `UIKeyboardWillChangeFrame`，调整 `WKWebView.scrollView.contentInset`；
- **Android**：`WindowInsets` / adjustResize 路径；
- **Web**：VisualViewport 降级，能拿到键盘高度则派发事件，否则高度为 0。

## 核心 API

```ts
await KeyboardAvoiding.enable();            // 开启自动避让
await KeyboardAvoiding.disable();
await KeyboardAvoiding.setEnabled({ enabled: true });
const s = await KeyboardAvoiding.getState(); // { visible, height, heightPx, viewportHeight, autoAvoid, ... }
KeyboardAvoiding.addListener('keyboardChanged', (s) => {});
```

## 注意事项

- 自动避让会改 WebView 的 `contentInset`，和 `webview-to-edge` / 其它修改 inset 的插件可能互相覆盖；
  插件在 disable 时会恢复开启前的 baseline，但多个插件同时改 inset 时仍建议只启用一个。
- iOS 上键盘高度是 CSS px（pt），Android 是 dp，使用前按平台换算。
- 页面自己的 `position: fixed` 底部栏需要监听 `keyboardChanged` 自己做位移，插件只保证 WebView 可视区域。

---

> **验证状态（2026-12-05）**：Android 真机（API 29）+ 模拟器（API 36）通过；iOS 由 CI 编译验证（除 `capacitor-linux` 外无 iOS 运行时 CI）。
