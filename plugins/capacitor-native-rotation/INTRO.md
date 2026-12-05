# capacitor-native-rotation · 插件概览

**一句话**：读取屏幕方向、监听旋转，并主动锁定横屏/竖屏/自动旋转。

## 平台

- **Android**：`OrientationEventListener` + `setRequestedOrientation`；
- **iOS**：读取 `UIWindowScene.interfaceOrientation`；iOS 16+ 用
  `requestGeometryUpdate` 锁定方向；
- **Web**：`screen.orientation` 降级（锁定通常不支持）。

## 核心 API

```ts
const s = await Rotation.getRotation(); // { orientation, rotationDegrees, isPortrait, isLandscape }
await Rotation.lock({ orientation: 'landscape' });
await Rotation.unlock();
const lock = await Rotation.getLock(); // { orientation, locked }
Rotation.addListener('rotationChanged', (s) => {});
```

## 注意事项

- iOS 16+ 调用锁定时如果 ViewController 还没挂到 `windowScene`，会 reject
  `ROTATION_UNAVAILABLE`；等页面 attach 后再调用；
- `requestGeometryUpdate` 失败会回滚锁定状态；
- Android 的锁定会改 Activity 的 requestedOrientation，退出页面时记得 `unlock()`。

---

> **验证状态（2026-12-05）**：Android 真机（API 29）+ 模拟器（API 36）通过；iOS 由 CI 编译验证（除 `capacitor-linux` 外无 iOS 运行时 CI）。
