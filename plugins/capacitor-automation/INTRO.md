# capacitor-automation · 插件概览

**一句话**：Android 无障碍自动化插件，提供控件树、点击/滑动、按键、截屏/OCR、root/Shizuku shell，
并支持 **音量上+音量下同时按住 1.5 秒** 的全局急停。

## 平台

| | Android | iOS |
|---|---|---|
| 状态 | ✅ 已实现（真机 API 29 验证） | ❌ `UNSUPPORTED_PLATFORM` 占位 |

iOS 普通 App 无法跨 App 注入事件；需要 XCUITest/WebDriverAgent 等外部 runner，和本插件不是同一架构。

## 核心 API

```ts
import { Automation } from 'capacitor-automation';

await Automation.getCapabilities();

const tree = await Automation.dumpTree({ maxNodes: 2000 });
await Automation.find({ text: '设置' });
await Automation.tapOn({ text: '设置' });
await Automation.tap({ x: 540, y: 1200 });
await Automation.swipe({ fromX: 540, fromY: 1800, toX: 540, toY: 600 });

await Automation.key({ name: 'home' });
await Automation.text({ text: 'hello' });

const shot = await Automation.screenshot();
const ocr = await Automation.ocr({ base64: shot.base64 });

const r = await Automation.shell({ command: 'id', backend: 'auto' });
// { code, stdout, stderr, backend:'root'|'shizuku', timedOut }

await Automation.emergencyStop();
await Automation.resetEmergencyStop();
```

## 权限

- 无障碍服务（必需，用户手动或 adb/root 开启）；
- 悬浮窗（可选）；
- root 或 Shizuku（特殊按键、shell、API 29 截屏）。

## 急停

实体键 **音量上 + 音量下同时按住 1.5 秒**；触发后所有 API 返回 `EMERGENCY_STOPPED`，
root/Shizuku 子进程被销毁，必须 `resetEmergencyStop()` 才能恢复。

## 代码

- Android：`android/src/main/java/capacitorautomation/`
- 测试页：本仓库 `/#/automation`
- 详细 API/限制：见 [README.md](README.md)
