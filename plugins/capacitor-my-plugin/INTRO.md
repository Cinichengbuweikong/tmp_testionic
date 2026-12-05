# capacitor-my-plugin · 插件概览

**一句话**：仓库里的最小 Capacitor 插件模板，三端实现 `hello()`，用于学习和复制结构。

## 平台

- **Android**：`MyPlugin.java`（`@CapacitorPlugin`）；
- **iOS**：`MyPlugin.swift`（`CAPBridgedPlugin` + `Package.swift`）；
- **Web**：`web.ts` 降级实现。

## 核心 API

```ts
const { message } = await MyPlugin.hello({ name: 'Capacitor' });
// iOS/Android/Web 都返回 "Hello <name> from <platform>Plugin!"
```

`name` 缺省为 `world`。

## 用途

- 作为新插件的目录/命名/注册/测试模板；
- 验证 `npx cap sync`、SPM/CocoaPods、Capacitor 8 的 `CAPBridgedPlugin` 接线；
- 不包含业务能力，不要在生产里依赖。

---

> **验证状态（2026-12-05）**：Android 真机（API 29）+ 模拟器（API 36）通过；iOS 由 CI 编译验证（除 `capacitor-linux` 外无 iOS 运行时 CI）。
