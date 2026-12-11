# capacitor-automation

Android-only Capacitor 自动化插件：

- 无障碍节点树、点击、滑动、长按、文本输入、特殊按键
- 截屏 + 本地 ML Kit 中文 OCR
- root / Shizuku / App 本地三种 shell
- 音量上 + 音量下全局急停（Toast + 100ms 震动）
- **native scenario runner**：步骤在原生线程执行，WebView 切到后台也能继续
- 支持 `findTap` 和 `ocrTap`，`ocrTap` 支持多候选选择

> 当前版本：`0.1.0`  
> Android：`minSdk 24` / `compileSdk 36` / `targetSdk 36`  
> Capacitor：`>= 8.0.0`  
> iOS：只有静态 stub，所有方法返回 `UNSUPPORTED_PLATFORM`；Web 不可用。  
> 源码包默认**不包含** `node_modules/`、`dist/`、`android/build/`，移动后需要重新安装和构建。

---

## 1. 安装

```bash
cd plugins/capacitor-automation
npm install
npm run build        # 生成 dist/

cd ../..
npm install ./plugins/capacitor-automation
npx cap sync android
```

插件会向 App manifest 合并：

- `AccessibilityService`
- `SYSTEM_ALERT_WINDOW` / `VIBRATE` 等权限
- Shizuku `provider`（authority: `${applicationId}.shizuku`）

### iOS

`ios/Sources/AutomationPlugin/AutomationPlugin.swift` 是 25 个方法的 stub，只用于
Capacitor iOS 工程的静态编译；实际调用返回 `UNSUPPORTED_PLATFORM`。业务代码必须用
`getCapabilities()` 判断平台，不能假设 iOS 可用。

---

## 2. 快速开始

```ts
import { Automation } from 'capacitor-automation';

const caps = await Automation.getCapabilities();

if (caps.platform !== 'android' || !caps.accessibilityEnabled) {
  await Automation.openAccessibilitySettings();
  throw new Error('请先开启无障碍服务');
}

// 优先使用无障碍树
const info = await Automation.getForegroundInfo();
if (info.recommended === 'tree') {
  const hit = await Automation.find({ text: '登录' });
  if (hit.nodes.length) {
    await Automation.tapOn({ text: '登录' });
  }
}

// 树里没有文字 / WebView 没暴露 DOM 时再用 OCR
const ocr = await Automation.ocr({ maxWidth: 540 });
const target = ocr.blocks.find((b) => b.text.includes('确定'));
if (target) {
  await Automation.tap({
    x: target.bounds.x + target.bounds.width / 2,
    y: target.bounds.y + target.bounds.height / 2,
  });
}
```

---

## 3. API 索引

| 方法 | 返回 | 作用 |
|---|---|---|
| `getCapabilities()` | `AutomationCapabilities` | 能力与权限探测 |
| `isAccessibilityEnabled()` | `{enabled:boolean}` | 无障碍服务是否开启 |
| `openAccessibilitySettings()` | `void` | 打开系统无障碍设置 |
| `openOverlaySettings()` | `void` | 打开悬浮窗权限设置 |
| `requestShizukuPermission()` | `{granted:boolean}` | 发起 Shizuku 授权 |
| `isRootAvailable()` | `{available:boolean}` | root 是否可用 |
| `getScreenInfo()` | `AutomationScreen` | 屏幕尺寸/密度/旋转 |
| `getForegroundInfo()` | `ForegroundInfo` | 轻量探测当前窗口，推荐 tree/ocr |
| `dumpTree(options?)` | `AutomationTree` | 导出无障碍节点树 |
| `find(options)` | `{nodes: AutomationNode[]}` | 查找节点（不自动点击） |
| `tap(options)` | `void` | 按屏幕坐标点击 |
| `tapOn(options)` | `{tapped, node?}` | 查找节点并点击 |
| `swipe(options)` | `void` | 滑动 |
| `longPress(options)` | `void` | 长按 |
| `text(options)` | `TextResult` | 向当前焦点输入框写文本 |
| `key(options)` | `{backend}` | 注入特殊按键 |
| `screenshot(options?)` | `AutomationScreenshot` | 截屏为 PNG base64 |
| `ocr(options?)` | `OcrResult` | 本地 ML Kit OCR |
| `shell(options)` | `ShellResult` | root/Shizuku/App shell |
| `isEmergencyStopped()` | `{stopped:boolean}` | 急停状态 |
| `resetEmergencyStop()` | `{stopped:false}` | 清除急停标志 |
| `emergencyStop()` | `void` | 手动触发急停 |
| `runScenario(options)` | `{started,name,steps}` | 启动 native 场景 |
| `stopScenario()` | `{stopping:boolean}` | 停止当前场景 |
| `getScenarioStatus()` | `ScenarioStatus` | 读取场景状态 |
| `addListener(...)` | `PluginListenerHandle` | 监听急停/场景事件 |

---

## 4. 能力与权限 API

### `getCapabilities(): Promise<AutomationCapabilities>`

```ts
const caps = await Automation.getCapabilities();
```

| 字段 | 类型 | 意义 |
|---|---|---|
| `platform` | `'android' \| 'ios' \| 'web'` | 当前平台；Android 才有实现 |
| `accessibility` | `boolean` | 插件是否提供 AccessibilityService 实现 |
| `accessibilityEnabled` | `boolean` | 无障碍服务当前是否在系统里开启 |
| `gestures` | `boolean` | 是否支持 `dispatchGesture`（Android N+） |
| `overlay` | `boolean` | 是否有 `SYSTEM_ALERT_WINDOW` 权限 |
| `screenshot` | `boolean` | 当前是否可截屏；本机 API 29 下依赖 root/Shizuku |
| `ocr` | `boolean` | 是否有 ML Kit OCR 实现 |
| `root` | `boolean` | 是否找到可执行的 root `su` |
| `shizuku` | `boolean` | Shizuku 服务是否在运行 |
| `shizukuAuthorized` | `boolean` | 当前 App 是否已获得 Shizuku 权限 |
| `appShell` | `boolean` | 是否支持不需要 root/Shizuku 的 App 本地 shell |
| `shellBackends` | `('root' \| 'shizuku' \| 'app')[]` | 当前实际可用的 shell 后端，按优先级 |
| `keyInjection` | `KeyInjectionBackend` | 特殊按键首选后端：`none`/`accessibility`/`root`/`shizuku` |
| `emergencyStop` | `boolean` | 是否支持实体键急停 |
| `sdkInt` | `number?` | Android API level |

`getCapabilities()` 会做 root 探测，可能触发 Magisk 的 root 授权提示。

### `isAccessibilityEnabled(): Promise<{enabled:boolean}>`

读取系统当前是否启用本插件的无障碍服务。不会打开设置页。

### `openAccessibilitySettings(): Promise<void>`

打开 `ACTION_ACCESSIBILITY_SETTINGS`。返回只表示页面已打开，不代表用户已开启。

### `openOverlaySettings(): Promise<void>`

打开当前 App 的悬浮窗权限页。返回只表示页面已打开。

### `requestShizukuPermission(): Promise<{granted:boolean}>`

在 Activity 上发起 Shizuku 授权 UI。**返回值是调用瞬间的当前授权状态**，不是用户
在弹出的对话框里操作后的结果；用户操作后应再次调用 `getCapabilities()` 或
`requestShizukuPermission()` 查询。没有 Activity 时会 reject `NO_ACTIVITY`。

### `isRootAvailable(): Promise<{available:boolean}>`

检查 `su` 是否可执行。候选路径包括 `su`、`/sbin/su`、`/system/bin/su`、
`/system/xbin/su`、`/debug_ramdisk/su`。

---

## 5. 屏幕、窗口与节点树

### `getScreenInfo(): Promise<AutomationScreen>`

| 字段 | 类型 | 意义 |
|---|---|---|
| `width` | `number` | 真实屏幕宽度（px） |
| `height` | `number` | 真实屏幕高度（px） |
| `density` | `number` | 密度倍率 |
| `rotation` | `number` | Surface rotation：`0/1/2/3` |

### `getForegroundInfo(): Promise<ForegroundInfo>`

轻量探测当前活动窗口，不返回完整树；最多遍历约 600 个节点。

| 字段 | 类型 | 意义 |
|---|---|---|
| `packageName` | `string` | 当前窗口包名 |
| `webView` | `boolean` | 树里是否出现 `WebView` 类 |
| `nodeCount` | `number` | 采样节点数 |
| `textNodeCount` | `number` | 带 text/description 的节点数 |
| `clickableNodeCount` | `number` | 可点击节点数 |
| `treeAvailable` | `boolean` | 是否存在活动窗口节点 |
| `recommended` | `'tree' \| 'ocr'` | 推荐策略：有文本优先 tree；WebView 无文本推荐 ocr；无文本无点击推荐 ocr |

注意：`recommended` 只是启发式建议。WebView 的 DOM 可能完全不暴露，也可能暴露
部分节点；代码应在 `find` 返回空后 fallback OCR。

### `dumpTree(options?): Promise<AutomationTree>`

| 参数 | 类型 | 默认 | 意义 |
|---|---|---|---|
| `maxDepth` | `number` | `30` | 最大递归深度 |
| `maxNodes` | `number` | `2000` | 最大节点数 |
| `visibleOnly` | `boolean` | `true` | 是否只导出可见节点 |

```ts
interface AutomationTree {
  packageName?: string;
  screen: AutomationScreen;
  nodes: AutomationNode[];
}
```

### `AutomationNode` 字段

| 字段 | 类型 | 意义 |
|---|---|---|
| `id` | `string?` | `viewIdResourceName` |
| `text` | `string?` | 节点文本 |
| `description` | `string?` | contentDescription |
| `className` | `string?` | 控件类名 |
| `packageName` | `string?` | 所属包名 |
| `bounds` | `AutomationBounds` | 屏幕坐标 `{x,y,width,height}` |
| `clickable` | `boolean` | 是否可点击 |
| `scrollable` | `boolean` | 是否可滚动 |
| `editable` | `boolean` | 是否可编辑 |
| `enabled` | `boolean` | 是否启用 |
| `visible` | `boolean` | 是否对用户可见 |
| `children` | `AutomationNode[]?` | 子节点（递归结构） |

### `find(options): Promise<{nodes: AutomationNode[]}>`

| 参数 | 类型 | 默认 | 意义 |
|---|---|---|---|
| `text` | `string?` | - | 匹配文本 |
| `id` | `string?` | - | 匹配 view id |
| `description` | `string?` | - | 匹配 contentDescription |
| `className` | `string?` | - | 匹配类名 |
| `exact` | `boolean` | `false` | true=完全相等，false=包含（不区分大小写） |
| `index` | `number?` | - | **`find` 当前忽略此字段；`tapOn` 使用它** |

`find` 只返回匹配节点，不点击。内部最多收集 500 个节点。

> `FindOptions.index` 是共享类型字段；`find()` 返回全部匹配，`tapOn()` 才按 index 选一个。

---

## 6. 手势与输入 API

所有坐标单位都是**屏幕像素**，左上角为 `(0,0)`。

### `tap(options): Promise<void>`

```ts
await Automation.tap({ x: 540, y: 1200 });
```

| 参数 | 类型 | 必填 | 意义 |
|---|---|---|---|
| `x` | `number` | 是 | 屏幕 x |
| `y` | `number` | 是 | 屏幕 y |

先尝试无障碍 `dispatchGesture`，失败时回退 root/Shizuku `input tap`。

### `tapOn(options): Promise<{tapped:boolean; node?:AutomationNode}>`

参数与 `FindOptions` 相同：

```ts
const r = await Automation.tapOn({ text: '确定', exact: true, index: 0 });
```

- 先找节点；优先点击节点的可点击祖先；
- 若无障碍点击失败，按节点中心用 root/Shizuku 回退；
- `index` 越界会被夹到最后一个匹配；
- 返回 `tapped` 和实际匹配到的 `node`（没有匹配时 `node` 省略）。

### `swipe(options): Promise<void>`

| 参数 | 类型 | 默认 | 意义 |
|---|---|---|---|
| `fromX` | `number` | 必填 | 起点 x |
| `fromY` | `number` | 必填 | 起点 y |
| `toX` | `number` | 必填 | 终点 x |
| `toY` | `number` | 必填 | 终点 y |
| `durationMs` | `number` | `300` | 滑动时长 |

无障碍失败时回退 root/Shizuku `input swipe`。

### `longPress(options): Promise<void>`

| 参数 | 类型 | 默认 | 意义 |
|---|---|---|---|
| `x` | `number` | 必填 | 屏幕 x |
| `y` | `number` | 必填 | 屏幕 y |
| `durationMs` | `number` | `600` | 按住时长 |

只走无障碍 `dispatchGesture`；不提供 root 回退。

### `text(options): Promise<TextResult>`

| 参数 | 类型 | 意义 |
|---|---|---|
| `text` | `string` | 要写入当前焦点输入框的文本 |

返回：

```ts
interface TextResult {
  ok: boolean;
  backend?: 'accessibility' | 'root' | 'shizuku';
}
```

流程：

1. 找 `FOCUS_INPUT` / 当前聚焦的可编辑节点；
2. 优先 `ACTION_SET_TEXT`（直接替换）；
3. WebView/自绘输入框不支持时回退 root/Shizuku `input text`，先按 End + Backspace
   清空当前输入，再输入新文本；此路径最多删除约 60 个字符；
4. App 本地 shell 不能注入文本；没有 root/Shizuku 且无障碍失败时返回 `ok:false`。

### `key(options): Promise<{backend:KeyInjectionBackend}>`

| 参数 | 类型 | 意义 |
|---|---|---|
| `name` | `string` | 按键名（不区分大小写） |

支持：

```text
back, home, recents, notifications
enter, tab, escape/esc, space, backspace, delete/del
up, down, left, right, end, pageup, pagedown
power, volume_up, volume_down
f1 ... f12
```

- `back` / `home` / `recents` / `notifications` 先尝试无障碍 `performGlobalAction`；
- 其他键走 root/Shizuku `input keyevent`；
- 返回 `backend`：`accessibility` / `root` / `shizuku`；
- App 本地 shell 不能注入按键。

---

## 7. 截屏与 OCR

### `screenshot(options?): Promise<AutomationScreenshot>`

`options.format` 目前只支持 `'png'`；不传或传其他值仍按 PNG 处理。

| 字段 | 类型 | 意义 |
|---|---|---|
| `format` | `'png'` | 固定 `png` |
| `width` | `number` | 图片宽度 |
| `height` | `number` | 图片高度 |
| `base64` | `string` | PNG base64，不含 `data:` 前缀 |
| `path?` | `string` | 原生临时文件路径；**不同实现可能是 raw/PNG，优先使用 base64** |

实现：root/Shizuku `screencap` 读 raw RGBA，再压缩为 PNG。**本机 API 29 没有
MediaProjection/无障碍原生截屏回退**；没有 root/Shizuku 时截屏失败。`FLAG_SECURE`
窗口会黑屏。

### `ocr(options?): Promise<OcrResult>`

| 参数 | 类型 | 默认 | 意义 |
|---|---|---|---|
| `base64` | `string?` | - | 直接传 PNG base64，不再截屏 |
| `path` | `string?` | - | **预留字段，当前实现不读取；请使用 base64** |
| `region` | `AutomationBounds?` | 全屏 | 只识别这个屏幕区域 |
| `maxWidth` | `number` | `540` | 送入 ML Kit 前缩放的最大宽度 |
| `languages` | `string[]?` | - | 预留字段，当前固定中文模型（同时支持英文） |

返回：

```ts
interface OcrResult {
  text: string;
  blocks: OcrBlock[];
  timings?: OcrTimings;
}

interface OcrBlock {
  text: string;
  bounds: AutomationBounds;
  confidence?: number;
}

interface OcrTimings {
  screenshotMs: number;
  ocrMs: number;
  totalMs: number;
  scale: number;
}
```

OCR 使用 ML Kit `text-recognition-chinese:16.0.1`，本地识别，不联网。识别器复用；
`maxWidth` 越小越快，但小字容易丢。`region` 用屏幕坐标裁剪，能明显降低耗时。

**实测**：1080×2400、`maxWidth:540` 全屏约 **0.55–0.95s**（截图 + OCR）；局部
`region` 更低。需要快速操作时优先无障碍树。

---

## 8. Shell

### `shell(options): Promise<ShellResult>`

| 参数 | 类型 | 默认 | 意义 |
|---|---|---|---|
| `command` | `string` | 必填 | 交给 `sh -c` 的命令 |
| `timeoutMs` | `number` | `15000` | 超时，范围 1000..120000 |
| `backend` | `'auto' \| 'root' \| 'shizuku' \| 'app' \| 'local'` | `auto` | 执行后端 |

返回：

```ts
interface ShellResult {
  code: number;       // 进程退出码；超时/不可用可能为 -1
  stdout: string;
  stderr: string;
  backend: 'root' | 'shizuku' | 'app';
  timedOut: boolean;
}
```

### 后端与限制

| backend | 身份 / 前提 | 能做什么 | 主要限制 |
|---|---|---|---|
| `root` | UID 0，Magisk `su` | 完整 root 命令、`input`、`screencap`、`settings`、`appops`、访问 `/data` | 受 SELinux/Magisk policy 限制；不要做破坏性系统操作 |
| `shizuku` | Shizuku 服务运行且 App 已授权 | adb/shell 级命令；通常可 `input`、`screencap`、`pm`、`settings` | 身份取决于 Shizuku 启动方式；不能保证访问其他 App 私有数据 |
| `app` / `local` | 不需要 root/Shizuku，App 自身 UID 启动 `/system/bin/sh` | sh 内建、`id`、`getprop`、App 可访问文件 | 不能 `su`；不能 `input` 注入；不能 `screencap`；不能改安全设置；不能访问其他 App 私有目录 |
| `auto` | root → Shizuku → app | 尽量选最高权限可用后端 | 返回的 `backend` 是实际后端；`app` 权限最低 |

- `auto` 只在后端**不可用**时回退，不会因为 root 命令本身失败而静默降级；
- `app` 模式下某些命令（如 `input`）可能返回 `code=0` 但没有实际效果，以 `stderr` 和屏幕结果为准；
- 急停会终止 root/Shizuku/App shell 子进程；
- shell 是任意命令执行能力，不要把不可信输入直接传进来。

App shell 示例：

```ts
const r = await Automation.shell({
  command: 'id; echo APP_OK; getprop ro.product.model',
  backend: 'app',
});
// uid=10368(u0_a368) ... APP_OK ...
```

---

## 9. 急停

### 触发

- 实体键：音量上 + 音量下同时按住 **1.5s**；
- API：`emergencyStop()`；
- 触发后显示 Toast「急停已触发：自动化已全部停止」，并短促震动 **100ms**；
- 所有自动化 API（tap/find/text/ocr/shell/runner 等）立即 reject `EMERGENCY_STOPPED`；
- 正在执行的 root/Shizuku/App shell 进程会被终止；
- native runner 状态变为 `stopped`，`stopReason` 为 `emergency`。

实体键急停依赖无障碍服务的 `canRequestFilterKeyEvents`；无障碍服务关闭时无法触发。

### `isEmergencyStopped(): Promise<{stopped:boolean}>`

查询标志；急停期间也允许调用。

### `resetEmergencyStop(): Promise<{stopped:false}>`

清除急停标志。`resetEmergencyStop` 本身不会被 `EMERGENCY_STOPPED` 阻止。

### `emergencyStop(): Promise<void>`

手动触发，和实体键效果一致（包括 Toast/震动/杀进程）。

### 事件

```ts
const handle = await Automation.addListener('emergencyStop', (e) => {
  // e.stopped = true
  // e.reason = 'volume-up+volume-down'
});

await handle.remove();
```

| 字段 | 类型 | 意义 |
|---|---|---|
| `stopped` | `boolean` | 是否已急停，当前为 true |
| `reason` | `string?` | 触发原因，实体键为 `volume-up+volume-down` |

---

## 10. Native Scenario Runner

`runScenario` 把步骤放到插件 native 线程执行，**不依赖 WebView JS**。配合
`capacitor-background-keepalive`，切到其他 App 后仍可继续执行。

### `runScenario(options): Promise<{started:boolean; name:string; steps:number}>`

| 参数 | 类型 | 默认 | 意义 |
|---|---|---|---|
| `name` | `string?` | `scenario` | 场景名，用于状态/日志 |
| `steps` | `ScenarioStep[]` | 必填 | 步骤列表，不能为空 |

可能的 reject：

- `EMERGENCY_STOPPED`
- `SCENARIO_EMPTY`
- `SCENARIO_RUNNING`（已有场景在运行）

### `stopScenario(): Promise<{stopping:boolean}>`

请求停止当前场景；会 interrupt 线程并杀掉 shell 子进程。返回 `stopping:false`
表示当前没有活动场景。

### `getScenarioStatus(): Promise<ScenarioStatus>`

```ts
interface ScenarioStatus {
  running: boolean;
  name?: string;
  status?: 'idle' | 'running' | 'completed' | 'stopped' | 'failed';
  index?: number;       // 当前/最后步骤下标
  total?: number;       // 步骤总数
  type?: string;        // 当前/最后步骤类型
  stopReason?: string;  // api | emergency
  elapsedMs?: number;
  message?: string;     // 完成/失败/停止说明
}
```

### 步骤类型

| type | 字段 | 意义 |
|---|---|---|
| `wait` | `ms: number` | 等待，急停可分片中断 |
| `shell` | `command: string`、`timeoutMs?`、`backend?`、`optional?` | 执行 shell；`optional` 允许非 0 退出码继续 |
| `tap` | `x: number`、`y: number` | 屏幕坐标点击 |
| `findTap` | `text?`、`id?`、`description?`、`className?`、`index?`、`exact?`、`optional?` | 无障碍树查找并点击 |
| `ocrTap` | 见下方 | OCR 查找并点击，支持多候选 |
| `swipe` | `fromX`、`fromY`、`toX`、`toY`、`durationMs?` | 滑动 |
| `key` | `name: string` | 特殊按键 |
| `text` | `text: string` | 当前焦点输入框写文本 |
| `screenshot` | 无 | 执行一次截屏并记录尺寸 |
| `log` | `text: string` | 写日志到 `scenarioProgress.message` |

### `findTap` 字段

| 字段 | 类型 | 默认 | 意义 |
|---|---|---|---|
| `text` | `string?` | - | 匹配文本 |
| `id` | `string?` | - | view id |
| `description` | `string?` | - | contentDescription |
| `className` | `string?` | - | 类名 |
| `index` | `number` | `0` | 多个匹配时选第几个 |
| `exact` | `boolean` | `false` | 完全相等/包含 |
| `optional` | `boolean` | `false` | 找不到时跳过而不是失败 |

### `ocrTap` 字段

| 字段 | 类型 | 默认 | 意义 |
|---|---|---|---|
| `text` | `string` | 必填 | 要查找的文字 |
| `match` | `'contains' \| 'exact' \| 'regex'` | `contains` | 匹配方式 |
| `granularity` | `'line' \| 'block' \| 'element'` | `line` | OCR 候选粒度 |
| `index` | `number` | `0` | 候选择一；负数从末尾选 |
| `caseSensitive` | `boolean` | `false` | 是否区分大小写 |
| `region` | `AutomationBounds?` | 全屏 | 只 OCR 屏幕区域 |
| `maxWidth` | `number` | `540` | OCR 缩放宽度 |
| `timeoutMs` | `number` | `3000` | 等待文字出现的最长时间 |
| `intervalMs` | `number` | `300` | OCR 轮询间隔 |
| `offsetX` / `offsetY` | `number` | `0` | 点击相对候选中心的偏移 |
| `optional` | `boolean` | `false` | 找不到时跳过 |
| `tap` | `boolean` | `true` | false=只匹配/写日志，不点击 |

候选按**阅读顺序**排序：先 y 从上到下，同一行再 x 从左到右；用 `text + bounds`
去重。`index` 0 开始，负数从末尾。日志示例：

```text
ocrTap「赞」候选 3，选 #1 @742,1586（2 次 OCR）
```

限制：OCR 可能把同一行多个控件合为一个候选；`exact`/`region`/`granularity:'element'`
可缓解，无法保证拆分同一行相同文字。

### 事件

```ts
const h1 = await Automation.addListener('scenarioStarted', (e) => {
  // {name,total}
});
const h2 = await Automation.addListener('scenarioProgress', (e) => {
  // ScenarioStatus + message
});
const h3 = await Automation.addListener('scenarioFinished', (e) => {
  // ScenarioStatus + message
});
```

### 示例

```ts
await Automation.runScenario({
  name: 'demo',
  steps: [
    { type: 'wait', ms: 1000 },
    { type: 'findTap', text: '登录', exact: true, optional: true },
    { type: 'text', text: 'hello' },
    { type: 'ocrTap', text: '确定', match: 'exact', index: 0, timeoutMs: 3000 },
    { type: 'swipe', fromX: 540, fromY: 1900, toX: 540, toY: 600 },
    { type: 'key', name: 'home' },
    { type: 'log', text: 'done' },
  ],
});

console.log(await Automation.getScenarioStatus());
await Automation.stopScenario();
```

运行期间每一步都会检查急停；实体键急停后场景停止，`stopReason` 为 `emergency`。

---

## 11. 类型参考

```ts
type AutomationPlatform = 'android' | 'ios' | 'web';
type KeyInjectionBackend = 'none' | 'accessibility' | 'root' | 'shizuku';

interface AutomationBounds {
  x: number;
  y: number;
  width: number;
  height: number;
}

interface AutomationScreen {
  width: number;
  height: number;
  density: number;
  rotation: number;
}

interface ForegroundInfo {
  packageName: string;
  webView: boolean;
  nodeCount: number;
  textNodeCount: number;
  clickableNodeCount: number;
  treeAvailable: boolean;
  recommended: 'tree' | 'ocr';
}

interface FindOptions {
  text?: string;
  id?: string;
  description?: string;
  className?: string;
  exact?: boolean;
  index?: number;
}

interface TapOptions { x: number; y: number; }
interface SwipeOptions { fromX: number; fromY: number; toX: number; toY: number; durationMs?: number; }
interface LongPressOptions { x: number; y: number; durationMs?: number; }
interface TextOptions { text: string; }
interface KeyOptions { name: string; }
```

完整类型定义以 [`src/definitions.ts`](src/definitions.ts) 为准。

---

## 12. 无障碍树还是 OCR？

推荐顺序：

1. `getForegroundInfo()` 轻量探测；
2. `recommended === 'tree'`：`find` / `tapOn` / runner 的 `findTap`；
3. `find` 匹配为空，或 WebView 只暴露容器：`ocr` / `ocrTap`；
4. Canvas、视频帧、游戏、`FLAG_SECURE`：只能按实际 OCR 结果处理。

实测（Redmi K30S / Android 10）：

| 路径 | 耗时 |
|---|---|
| `getForegroundInfo()` | ~12ms |
| 树 `find` / `findTap` | ~6–20ms（有节点时） |
| 全屏 OCR `maxWidth:540` | ~0.55–0.95s |
| native runner 20 个 `log` 步骤 | native ~3ms，含轮询 wall ~69ms |
| 20 次 JS→native bridge | ~200ms |

Capacitor WebView 不是“必然只能 OCR”：有时 WebView 会暴露 DOM 无障碍节点；
但也经常只有 `android.webkit.WebView` 容器（实测 nodeCount=3、textNodeCount=0），
这时应回退 OCR。不要硬编码假设，使用 `getForegroundInfo().recommended`。

---

## 13. 后台运行

App 已集成 `capacitor-background-keepalive`。启动前台服务：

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
```

Android 会显示低优先级常驻通知（可能在「静音通知」区域）。

- native runner 不依赖 WebView JS，适合后台长任务；
- WebView 的 JS 定时器在后台仍可能被系统节流（实测约为前台 1/3）；
- 长时间无人值守应把循环放进 native runner/前台服务，而不是只靠 JS `setInterval`。

---

## 14. 错误码与限制

常见 reject：

| 错误码/前缀 | 场景 |
|---|---|
| `EMERGENCY_STOPPED` | 已急停，需 `resetEmergencyStop()` |
| `INVALID_ARGUMENT` | 必填坐标/命令为空、按键不支持等 |
| `SCENARIO_EMPTY` | `runScenario` 的 steps 为空 |
| `SCENARIO_RUNNING` | 已有 native 场景在运行 |
| `NO_ACTIVITY` | Shizuku 授权时没有 Activity |
| `SHELL_FAILED` / `TAP_FAILED` / `SWIPE_FAILED` / `OCR_FAILED` 等 | 具体 API 执行失败 |

已知限制：

- 仅 Android 有真实实现；iOS 是 stub，Web 不可用；
- API 29 截屏依赖 root/Shizuku；`FLAG_SECURE` 黑屏；游戏/Canvas 控件树可能为空；
- WebView 的 DOM 无障碍节点不保证存在；
- OCR 需要截图；同一行多个控件可能被合并；
- `key` 的组合键在 Android 10 上不支持，需要底层 `sendevent`；
- App 本地 shell 权限最低，不能替代 root/Shizuku；
- 无障碍服务在重装 App 后可能被 MIUI 重置；重新执行 `scripts/enable-automation-accessibility.sh`；
- 急停实体键依赖无障碍服务运行；
- Google Play 对无障碍自动化审核严格，建议企业分发/侧载。

### 安全

- `shell` 和 native runner 能执行任意命令/点击，**不要接受不可信输入**；
- 不要在系统分区做破坏性操作；
- 急停会杀 shell 子进程，但 OCR 正在进行的那一次识别不能被强杀，识别结束后立即停止后续动作。

---

## 15. 目录

```text
plugins/capacitor-automation/
├── android/
│   ├── build.gradle
│   └── src/main/
├── ios/Sources/AutomationPlugin/
├── src/
│   ├── definitions.ts
│   ├── index.ts
│   └── web.ts
├── package.json
├── package-lock.json
├── tsconfig.json
├── Package.swift
├── README.md
└── INTRO.md
```

源码包默认不含 `node_modules/`、`dist/`、`android/build/`；移动后按第 1 节重新构建。
