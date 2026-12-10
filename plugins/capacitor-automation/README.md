# capacitor-automation

Android 无障碍自动化插件：**控件树 / 点击 / 滑动 / 全局按键 / 截屏 / OCR / shell**，
并用实体键组合提供全局急停。

> 目前**只实现 Android**。iOS 是 `UNSUPPORTED_PLATFORM` 占位（iOS 普通 App 没有等价的跨 App 自动化 API）。

## 1. 能力

| 能力 | 实现 |
|---|---|
| 跨 App 点击 / 滑动 / 长按 | `AccessibilityService.dispatchGesture` |
| 节点查找 / 点击 | `AccessibilityNodeInfo`（text/id/description/className/bounds） |
| 返回/Home/最近任务 | `performGlobalAction` |
| 特殊按键 | root 或 Shizuku 的 `input keyevent` |
| 文本输入 | 无障碍 `ACTION_SET_TEXT` |
| 截屏 | root / Shizuku 的 `screencap`（Android 10/API 29 本机路径） |
| OCR | ML Kit 中文文字识别（离线模型） |
| 当前 App/控件方位 | `dumpTree()` 的 `bounds`（屏幕像素） |
| shell | root / Shizuku 执行受控命令 |
| 全局急停 | 音量上 + 音量下同时按住 1.5 秒 |

## 2. 安装

```bash
npm install ./plugins/capacitor-automation
npx cap sync android
```

插件会合并一个 `AccessibilityService` 和一个 Shizuku `provider` 到 App manifest。

## 3. 权限

### 无障碍

```ts
await Automation.openAccessibilitySettings();
```

用户需要手动开启 **Capacitor 自动化**。也可以用 adb/root 在开发机上自动开启：

```bash
adb shell settings put secure enabled_accessibility_services \
  com.myapp.testionic/capacitorautomation.AutomationAccessibilityService
adb shell settings put secure accessibility_enabled 1
```

> 部分 ROM（MIUI/HyperOS）安装/更新 App 后会重置无障碍；重新执行上面的命令即可。

### 悬浮窗（可选）

```ts
await Automation.openOverlaySettings();
```

### root / Shizuku

- root：插件自动探测 `su`（`su` / `/sbin/su` / `/system/bin/su` 等）；
- Shizuku：需要安装 Shizuku 并以 root 启动，然后：

```ts
await Automation.requestShizukuPermission(); // 弹 Shizuku 授权
```

授权后 `getCapabilities()` 里 `shizukuAuthorized: true`。

## 4. 急停（重要）
**实体键：同时按住音量上 + 音量下 1.5 秒。** 触发时会弹出 Toast「急停已触发：自动化已全部停止」，并设置全局急停标记。

- 由无障碍服务的 `canRequestFilterKeyEvents` 接收；
- 触发后 `EmergencyStop` 置位，所有自动化 API 立即返回 `EMERGENCY_STOPPED`；
- 正在执行的 root/Shizuku 子进程会被销毁；
- 必须显式解除：

```ts
await Automation.resetEmergencyStop();
```

也可以 API 触发：

```ts
await Automation.emergencyStop();
```

急停不会关闭无障碍服务；它只是阻断自动化，保证用户仍能操作设备。

## 5. API

所有方法返回 Promise；坐标均为**屏幕像素**（`0..screen.width-1` / `0..screen.height-1`）。

### 能力/权限

```ts
const caps = await Automation.getCapabilities();
// {
//   platform:'android', accessibility:true, accessibilityEnabled:true,
//   gestures:true, overlay:true, screenshot:true, ocr:true,
//   root:true, shizuku:true, shizukuAuthorized:true,
//   keyInjection:'root'|'shizuku'|'accessibility'|'none',
//   emergencyStop:true, sdkInt:29
// }

await Automation.isAccessibilityEnabled(); // {enabled}
await Automation.isRootAvailable();         // {available}
await Automation.requestShizukuPermission(); // {granted}
await Automation.getScreenInfo();           // {width,height,density,rotation}
```

### 控件树

```ts
const tree = await Automation.dumpTree({
  maxDepth: 30,
  maxNodes: 2000,
  visibleOnly: true,
});
// tree.screen = {width,height,density,rotation}
// tree.packageName
// tree.nodes = [{id?,text?,description?,className?,bounds:{x,y,width,height},
//                clickable,scrollable,editable,enabled,visible,children?}]

const { nodes } = await Automation.find({ text: '设置', exact: false, index: 0 });
```

`bounds` 是 `AccessibilityNodeInfo.getBoundsInScreen()`，可直接用于 `tap`。

### 点击/滑动

```ts
await Automation.tap({ x: 540, y: 1200 });
await Automation.tapOn({ text: '设置' });       // 找到节点并点击（clickable 祖先/中心）
await Automation.swipe({ fromX: 540, fromY: 1800, toX: 540, toY: 600, durationMs: 300 });
await Automation.longPress({ x: 540, y: 1200, durationMs: 700 });
```

无障碍不可用时，`tap/swipe` 会尝试 root/Shizuku 的 `input tap/swipe`。

### 文本/按键

```ts
await Automation.text({ text: 'hello' }); // 当前焦点输入框；优先 ACTION_SET_TEXT
await Automation.key({ name: 'home' });
await Automation.key({ name: 'back' });
await Automation.key({ name: 'enter' });
await Automation.key({ name: 'tab' });
```

key 名称：`back/home/recents/notifications/enter/tab/escape/space/backspace/delete/up/down/left/right/end/pageup/pagedown/power/volume_up/volume_down/f1..f12`。

- `back/home/recents/notifications` 优先走无障碍 `performGlobalAction`；
- 其他键走 root/Shizuku `input keyevent`；
- 返回 `{backend}` 告诉实际使用的后端。
- `text()` 对 WebView/自绘输入框会回退到 root/Shizuku `input text`：先 End + Backspace 清空当前输入框再输入（原生输入框优先 `ACTION_SET_TEXT`，直接替换）。

### 截屏 / OCR

```ts
const shot = await Automation.screenshot();
// {format:'png', width, height, base64, path}
// 可直接拼 data:image/png;base64,...

const ocr = await Automation.ocr({
  // 可选：只识别某个屏幕区域，减少 OCR 时间
  region: { x: 0, y: 0, width: 1080, height: 600 },
  // 可选：缩放最大宽度，默认 540；越小越快
  maxWidth: 540,
});
// {text, blocks:[{text,bounds,confidence}], timings:{screenshotMs,ocrMs,totalMs,scale}}
```

OCR 使用 ML Kit 中文模型，首次识别可能需要下载模型；之后离线可用。识别器会复用，
连续 OCR 不会重复初始化模型；`screenshot` 走 `screencap` raw RGBA，避免 PNG 编解码。

**速度参考（Redmi K30S / Android 10）**：1080×2400 全屏默认 `maxWidth:540` 约
0.55–0.85s（截图 ~0.3–0.5s + OCR ~0.3–0.55s）。需要快速操作时优先用
`dumpTree/find/tapOn`（无障碍树，毫秒级），OCR 只用于识别树里没有的文字/截图内容。

### shell

```ts
const r = await Automation.shell({
  command: 'id; getprop ro.product.model',
  backend: 'auto', // auto | root | shizuku
  timeoutMs: 20000,
});
// {code, stdout, stderr, backend:'root'|'shizuku', timedOut}
```

`auto` 优先 root，root 不可用时才用 Shizuku。

> **安全警告**：shell 是任意命令执行能力。不要在 UI 里直接暴露给不可信输入；不要执行会清数据/改系统分区的命令。插件只负责执行，不负责审计命令。

### 急停 API

```ts
await Automation.emergencyStop();
await Automation.isEmergencyStopped(); // {stopped}
await Automation.resetEmergencyStop(); // {stopped:false}

Automation.addListener('emergencyStop', (e) => {
  // e.stopped = true, e.reason = 'volume-up+volume-down'
});
```

## 5.1 与 capacitor-background-keepalive 配合

本 App 已内置 `capacitor-background-keepalive`。从自动化页点「后台保活」，或：

```ts
import { BackgroundKeepalive } from 'capacitor-background-keepalive';

const st = await BackgroundKeepalive.start({
  mode: 'auto',
  keepScreenOn: true,
  notification: {
    title: 'Android 自动化',
    text: '保持脚本运行',
    subText: 'capacitor-automation',
  },
});
// st.running=true, st.notificationVisible=true
```

Android 会显示一条低优先级常驻通知（可能在通知栏「静音通知」里）。它能让进程保持
前台服务优先级，实测切到 ACFun 后插件 API/OCR 仍可调用；但 WebView 的 JS 定时器在
后台仍可能被系统节流（实测约为前台速度的 1/3），长时间无人值守建议把循环放进原生
任务/前台服务，而不是依赖 JS `setInterval`。

## 5.2 原生场景 runner

`runScenario` 把步骤交给插件 native 线程执行，**不依赖 WebView JS**；适合配合
`capacitor-background-keepalive` 在切到其他 App 后继续跑。

```ts
await Automation.runScenario({
  name: 'demo',
  steps: [
    { type: 'shell', command: 'input keyevent 3' },
    { type: 'wait', ms: 1000 },
    { type: 'tap', x: 540, y: 1200 },
    { type: 'findTap', text: '登录', exact: true },
    { type: 'ocrTap', text: '赞', match: 'exact', index: 0 },
    { type: 'text', text: 'hello' },
    { type: 'swipe', fromX: 540, fromY: 1900, toX: 540, toY: 600 },
    { type: 'key', name: 'home' },
    { type: 'log', text: 'done' },
  ],
});

const s = await Automation.getScenarioStatus();
// {running,name,status,index,total,type,stopReason,elapsedMs}
await Automation.stopScenario();
```

### `ocrTap` 多候选设计

同一页面经常有多个「赞」「关注」「播放」等相同文字。`ocrTap` 会收集**所有**匹配候选，
按阅读顺序（从上到下、同一行从左到右）排序，再用 `index` 选择：

```ts
{ type: 'ocrTap', text: '赞', match: 'exact', index: 1 } // 第二个「赞」
{ type: 'ocrTap', text: '赞', index: -1 }                // 最后一个
```

| 参数 | 作用 |
|---|---|
| `text` | 要匹配的文字 |
| `match` | `contains`（默认）/ `exact` / `regex` |
| `granularity` | `line`（默认，按 OCR 行）/ `block`（整块）/ `element`（同一行内多个元素） |
| `index` | 候选择一，`0` 开始；负数从末尾选 |
| `caseSensitive` | 默认 `false` |
| `region` | 只识别屏幕某区域，减少耗时 |
| `maxWidth` | OCR 缩放宽度，默认 540 |
| `timeoutMs` / `intervalMs` | 等待出现并轮询，默认 3s / 300ms |
| `offsetX` / `offsetY` | 相对候选中心的点击偏移 |
| `optional` | 找不到时跳过而不是让场景失败 |
| `tap` | `false` 时只匹配并写日志，不点击 |

每个 `ocrTap` 都会在 `scenarioProgress.message` 中写：

```text
ocrTap「赞」候选 3，选 #1 @742,1586（2 次 OCR）
```

这样能直接看到 OCR 找到几个同名候选、最终选了哪一个；`tap:false` 可用于先探测布局。
如果所有候选都来自同一行且 OCR 把它们合成一个 line，用 `granularity:'element'` 再试。

事件：`scenarioStarted` / `scenarioProgress` / `scenarioFinished`。每一步开始前都会检查
急停标记；按音量上+下 1.5s 后场景立即变成 `status:'stopped', stopReason:'emergency'`，
正在执行的 root/Shizuku 子进程也会被杀掉。

## 5.3 选择无障碍树还是 OCR

先做轻量探测，不要整页 OCR：

```ts
const info = await Automation.getForegroundInfo();
// {packageName, webView, nodeCount, textNodeCount, clickableNodeCount, recommended}

if (info.recommended === 'tree') {
  const hit = await Automation.find({ text: '登录' });
  if (hit.nodes.length) await Automation.tapOn({ text: '登录' });
} else {
  const ocr = await Automation.ocr({ maxWidth: 540 });
  // 用 ocr.blocks 的 bounds 点击
}
```

实测：

- `getForegroundInfo()` 约 **12ms**；
- 无障碍树里有目标节点时，`find` 约 **6–20ms**，`tapOn` 同量级；
- WebView 内容有时只暴露一个 `android.webkit.WebView` 容器（实测 `nodeCount=3`、`textNodeCount=0`），这时 `recommended='ocr'`；
- 全屏 OCR 约 **0.8–0.95s**，局部 `region` 可再降。

因此：**原生控件/ExoPlayer/Compose 等优先树；WebView 先 probe，有 DOM 文本用树，否则 OCR；
Canvas/视频帧/游戏直接 OCR**。`find` 不依赖 OCR，但 WebView 不保证暴露 DOM，必须用
`getForegroundInfo().recommended` 判断，而不是假设“Capacitor 一定只能 OCR”。

## 6. 示例

```ts
import { Automation } from 'capacitor-automation';

const caps = await Automation.getCapabilities();
if (!caps.accessibilityEnabled) {
  await Automation.openAccessibilitySettings();
  return;
}

// 等“设置”出现并点击
for (let i = 0; i < 20; i++) {
  const r = await Automation.tapOn({ text: '设置' }).catch(() => ({ tapped: false }));
  if (r.tapped) break;
  await new Promise((resolve) => setTimeout(resolve, 500));
}

// 截图 + OCR 找文字
const shot = await Automation.screenshot();
const { blocks } = await Automation.ocr({ base64: shot.base64 });
const target = blocks.find((b) => b.text.includes('确定'));
if (target) {
  await Automation.tap({
    x: target.bounds.x + target.bounds.width / 2,
    y: target.bounds.y + target.bounds.height / 2,
  });
}
```

## 7. 已知限制

- **截屏**：本机 API 29 使用 root/Shizuku `screencap`；`FLAG_SECURE` 窗口会黑屏/失败；
- **控件树**：游戏/Canvas/部分 Flutter/React Native 自绘界面可能只有少量节点，需要 OCR/视觉兜底；
- **WebView**：是否暴露 DOM 取决于 WebView/页面无障碍设置；自己 App 内更推荐直接用 JS/DOM；
- **按键组合**：Android 10 的 `input` 不支持 `keycombination`，复杂组合键需要更底层的 `sendevent`；
- **Google Play**：无障碍自动化用途审核严格，通常需要企业分发/侧载；Android 13+ 侧载 App 还要允许“受限设置”；
- **急停依赖无障碍按键过滤**：无障碍服务被系统关闭时实体键急停不可用。

## 8. 验证

- Android 真机（Redmi K30S / Android 10 / API 29）：
  - `dumpTree`、`tapOn`、`swipe`、root/Shizuku `key`、`shell`；
  - `screenshot` + ML Kit OCR；
  - `emergencyStop` API；
  - 音量上+下同时按住 1.5 秒 → `isEmergencyStopped() === true`。
- 插件测试页：`/#/automation`（本仓库 App）。

## 9. 目录

```
plugins/capacitor-automation/
├─ android/src/main/java/capacitorautomation/
│  ├─ AutomationPlugin.java
│  ├─ AutomationAccessibilityService.java
│  ├─ EmergencyStop.java
│  ├─ RootShell.java
│  └─ ShizukuShell.java
├─ android/src/main/res/xml/automation_accessibility_service.xml
├─ src/definitions.ts / index.ts / web.ts
└─ ios/Sources/AutomationPlugin/AutomationPlugin.swift  # stub
```
