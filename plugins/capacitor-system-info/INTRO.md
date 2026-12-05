# capacitor-system-info · 插件概览

**一句话**：13 个独立的只读系统/硬件信息 API：屏幕、视口、安全区、状态栏、导航栏、挖孔、
系统、WebView、内存、存储、电量、网络、App。

## 平台

Android / iOS 原生实现，Web 有浏览器降级；所有 API 只读、不申请运行时权限
（Android 仅声明普通权限 `ACCESS_NETWORK_STATE`）。

## 核心 API

```ts
await SystemInfo.getScreenInfo();       // { px, css, density, orientation, rotationDegrees, ... }
await SystemInfo.getViewport();
await SystemInfo.getSafeAreaInsets();   // { px, css }
await SystemInfo.getStatusBarInfo();
await SystemInfo.getNavigationBarInfo();
await SystemInfo.getCutoutInfo();
await SystemInfo.getSystemInfo();
await SystemInfo.getWebViewInfo();
await SystemInfo.getMemoryInfo();
await SystemInfo.getStorageInfo();
await SystemInfo.getBatteryInfo();
await SystemInfo.getNetworkInfo();
await SystemInfo.getAppInfo();
```

## 注意事项

- iOS 的屏幕 `px` 会按当前方向交换 `nativeBounds` 宽高，保持 `px = css × density`；
- 模拟器电量 `level` 常为 `-1`、`charging:false` 是系统行为，不是插件错误；
- iOS 没有系统导航栏/挖孔概念，对应 API 返回零值/`exists:false`；
- Android 的 `navigationBar.mode` 可能是 `gesture`/`three-button`，iOS 为 `gesture`。

---

> **验证状态（2026-12-05）**：Android 真机（API 29）+ 模拟器（API 36）通过；iOS 由 CI 编译验证（除 `capacitor-linux` 外无 iOS 运行时 CI）。
