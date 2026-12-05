# capacitor-native-basics · 插件概览

**一句话**：三个最常用的原生基础能力：原生 Toast、设备信息、echo 自检。

## 平台

Android / iOS / Web 三端可用；iOS 已在模拟器 autotest 验证。

## 核心 API

```ts
await NativeBasics.showToast({ text: '已保存', duration: 'short' });
const info = await NativeBasics.getDeviceInfo();
// { platform, osVersion, model, manufacturer, isEmulator }
const { value } = await NativeBasics.echo({ value: 'ping' }); // 原样返回
```

## 使用场景

- 不引入第三方 UI 库时给用户一个系统 Toast；
- 启动日志/反馈里带上设备型号与系统版本；
- 作为插件桥接/权限/打包是否正常的冒烟测试。

---

> **验证状态（2026-12-05）**：Android 真机（API 29）+ 模拟器（API 36）通过；iOS 由 CI 编译验证（除 `capacitor-linux` 外无 iOS 运行时 CI）。
