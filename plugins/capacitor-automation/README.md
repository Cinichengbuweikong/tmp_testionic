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

插件源码包默认不含 `node_modules/`、`dist/`、`android/build/`（现已清理，便于移动保存）。
第一次使用或移动后先安装依赖并构建 TypeScript：

```bash
cd plugins/capacitor-automation
npm install
npm run build        # 生成 dist/
cd ../..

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
**实体键：同时按住音量上 + 音量下 1.5 秒。** 触发时会弹出 Toast「急停已触发：自动化已全部停止」并短促震动 100ms，同时设置全局急停标记。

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
  backend: 'auto', // auto | root | shizuku | app | local
  timeoutMs: 20000,
});
// {code, stdout, stderr, backend:'root'|'shizuku'|'app', timedOut}
```

`auto` 按 **root → Shizuku → app** 依次回退；前一个不可用才尝试下一个，不会因为
root 命令失败而静默降级。

| backend | 身份 / 前提 | 能做什么 | 主要限制 |
|---|---|---|---|
| `root` | UID 0（Magisk `su`） | 完整 root shell；`input`、`screencap`、`settings`、`appops`、访问 `/data` 等 | 仍受 SELinux/Magisk 策略限制；不要在系统分区做破坏性操作 |
| `shizuku` | Shizuku 服务已启动且 App 已授权；身份取决于 Shizuku 的启动方式（shell UID 或 root） | adb/shell 级命令；通常可 `input`、`screencap`、`pm`、`settings`（具体看 server 权限） | 不是每个设备都能 root 启动；不能保证访问其他 App 私有数据；server 没授权时不可用 |
| `app` / `local` | **不需要 root 或 Shizuku**；直接以本 App UID 启动 `/system/bin/sh` | sh 内建命令、`id`/`getprop`、App 自己有权访问的文件/外部存储、部分普通命令 | 不能 `su`；不能 `input`（INJECT_EVENTS）；不能 `screencap`；不能 `settings put`；不能读写其他 App 私有目录/系统目录；`pm`/`am` 的很多特权操作会被拒绝 |
| `auto` | 按 root → Shizuku → app 尝试 | 总是尽量给出一个可用后端 | 返回的 `backend` 告诉你实际用了哪个；`app` 的结果权限最低 |

`app` 模式示例：

```ts
const r = await Automation.shell({
  command: 'id; echo APP_SHELL_OK; getprop ro.product.model',
  backend: 'app',
});
// code=0，stdout 中的 uid 是 App 的 UID（例如 u0_a203），不是 0
```

能力探测会返回：

```ts
const caps = await Automation.getCapabilities();
// caps.shellBackends = ['root','shizuku','app']
// caps.appShell = true
```

注意：

- **`app` shell 不能替代 root/Shizuku**：它只能做 App 权限内的命令；
- 有些命令（例如 `input`）可能返回 `code=0` 但实际没有注入效果；以 `stderr` 和实际屏幕变化为准；
- `screenshot`/`ocr` 仍然需要 root 或已授权的 Shizuku（本机 API 29）；`app` shell 不能截屏；
- 急停会同时终止 root、Shizuku 和 app shell 子进程；
- native runner 的 `shell` step 也支持 `backend:'app'`。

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

### `ocrTap` API 设计

`ocrTap` 是 **native scenario runner 的 step 类型**，不是 `Automation.ocrTap()` 直接方法。
它在 native 线程里完成：截图 → OCR → 收集候选 → 排序 → 选择 → 点击，整段都不依赖
WebView JS。

```ts
interface OcrTapStep {
  type: 'ocrTap';

  /** 要匹配的文字（必填）。 */
  text: string;

  /** contains（默认，适合标题/长文本）/ exact（按钮/重复文字推荐）/ regex。 */
  match?: 'contains' | 'exact' | 'regex';

  /** OCR 候选粒度：line 默认，block 整块，element 同一行内拆元素。 */
  granularity?: 'line' | 'block' | 'element';

  /** 选择第几个候选：0 开始，负数从末尾选。 */
  index?: number;

  /** 默认 false；Latin 文本大小写不敏感。 */
  caseSensitive?: boolean;

  /** 只识别这个屏幕区域，减少 OCR 耗时。 */
  region?: { x: number; y: number; width: number; height: number };

  /** OCR 输入图最大宽度，默认 540。 */
  maxWidth?: number;

  /** 等待文字出现的最长时间，默认 3000ms。 */
  timeoutMs?: number;

  /** OCR 轮询间隔，默认 300ms。 */
  intervalMs?: number;

  /** 相对候选中心的点击偏移。 */
  offsetX?: number;
  offsetY?: number;

  /** true：找不到时跳过；默认 false，场景失败。 */
  optional?: boolean;

  /** false：只匹配并写日志，不点击，用来探测布局。 */
  tap?: boolean;
}
```

#### 使用例

```ts
// 列表里有多个「赞」，点第二个
{ type: 'ocrTap', text: '赞', match: 'exact', index: 1 }

// 点最后一个「关注」
{ type: 'ocrTap', text: '关注', match: 'exact', index: -1 }

// 只识别下半屏，等待最多 5s
{
  type: 'ocrTap',
  text: '立即播放',
  match: 'exact',
  region: { x: 0, y: 1200, width: 1080, height: 1200 },
  timeoutMs: 5000,
  intervalMs: 250,
}

// 文字在图标左边，点击文字右侧 80px 的按钮
{ type: 'ocrTap', text: '第 3 集', match: 'exact', offsetX: 80 }

// 先探测，不点击；看日志里找到几个候选
{ type: 'ocrTap', text: '赞', match: 'exact', tap: false, timeoutMs: 2000 }

// 允许不存在（例如可选广告关闭按钮）
{ type: 'ocrTap', text: '跳过广告', optional: true, timeoutMs: 1500 }
```

#### 阅读顺序与去重

每次 `ocrTap` 会收集**所有**匹配项，而不是遇到第一个就点：

1. 按 `granularity` 取出 `line` / `block` / `element` 的文本和 bounds；
2. 用 `text + bounds` 去重，避免父子节点重复命中；
3. 按 **y 从上到下**，同一行再按 **x 从左到右** 排序；
4. `index` 在这个有序候选数组里选：
   - `0` 第一个；
   - `1` 第二个；
   - `-1` 最后一个；
   - 越界默认让场景失败，`optional:true` 则跳过。

排序是稳定的，所以即使 OCR 内部返回顺序变化，只要页面布局不变，`index` 的含义也不变。
每个 `ocrTap` 都会在 `scenarioProgress.message` 写：

```text
ocrTap「赞」候选 3，选 #1 @742,1586（2 次 OCR）
```

日志里能看到候选数、最终选中的序号、点击坐标和 OCR 次数。`tap:false` 适合先确认
“同名候选有几个、分别在哪里”，再改成真实点击。

#### 限制

1. **OCR 可能把同一行多个控件合并成一个候选**。例如标题行识别成
   `刷新能力 无障碍设置`；`contains:'刷新能力'` 会匹配整行，点击点落在整行中心。
   这时：
   - 用 `match:'exact'` 避免误匹配；
   - 试 `granularity:'element'`；
   - 用 `region` 缩小到目标控件附近；
   - 仍不行就改用 OCR `blocks` 在 JS 里自己算坐标，或固定坐标。
2. **同一行内多个相同文字不一定能分开**。ML Kit 的 line/element 可能把它们合成一个
   element；`index` 只能区分 OCR 实际返回的候选，不能区分 OCR 没拆开的字符。
3. **`contains` 容易误匹配**长标题；按钮、重复文字建议 `exact`，标题可用 `contains`。
4. **候选必须当前可见**。`ocrTap` 不会自动滚动；需要先 `swipe`，或按页面位置重复
   `ocrTap` 轮询。`timeoutMs` 到期仍找不到就失败（除非 `optional`）。
5. **OCR 是截图识别**：`FLAG_SECURE` 黑屏、视频帧、Canvas、游戏画面可能没有文字或
   文字不稳定；这些场景只能按实际识别结果处理。
6. `ocrTap` 只存在于 runner step，**没有** `Automation.ocrTap()` 直接方法；如果要在
   JS 里单独用，直接用 `Automation.ocr()`，或后续再加同参数 API。
7. 每一步都会检查急停；OCR 中的那一次识别不能被强杀，但识别结束后会立即停止，
   不会继续点击。

#### 速度与建议

实测（Redmi K30S / Android 10）：

| 路径 | 耗时 |
|---|---|
| native runner 20 个 `log` step | native 约 **3ms**，含轮询 wall 约 **69ms** |
| 20 次 JS → native bridge 调用 | 约 **200ms**（~10ms/次） |
| `getForegroundInfo()` | 约 **12ms** |
| 无障碍树 `find` / `findTap` | 约 **6–20ms** |
| 全屏 OCR（`maxWidth:540`） | 约 **0.8–0.95s** |
| `region` 局部 OCR | 明显低于全屏，取决于区域大小 |

`ocrTap` 的主要成本是每次 OCR（约 0.8–0.95s）。`timeoutMs:3000` 最多可能 OCR 2–3 次，
所以：

1. 能走树就先走树：
   ```ts
   const info = await Automation.getForegroundInfo();
   if (info.recommended === 'tree') {
     await Automation.runScenario({
       steps: [{ type: 'findTap', text: '登录', exact: true }],
     });
   }
   ```
2. 必须 OCR 时：
   - 用 `region` 缩小到目标区域；
   - 用 `match:'exact'` 减少误匹配；
   - 用 `tap:false` 先确认候选数量和位置；
   - 用 `index` 明确选第几个，不要依赖“第一个就是对的”；
   - 用 `offsetX/offsetY` 点文字旁边的图标/按钮。
3. 同一个 `ocrTap` 已经包含轮询，不需要在 JS 里写 `for + sleep + ocr`。
4. 如果是原生控件/ExoPlayer/Compose，优先 `findTap`；WebView 先用
   `getForegroundInfo()` probe，`recommended:'tree'` 才用树，否则 OCR。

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

## 6.1 页面内的 ACFun 示例

自动化页的「ACFun 完整示例」按钮会通过 native runner 执行：

```text
启动 ACFun → 搜索「美食」→ 视频 tab → 滚动一屏
→ OCR 进入第三个视频 → 播放 5s → 发弹幕「赞」
→ 暂停 → Home → 最近任务 → 长距离向右滑动删除 ACFun
```

说明：

- 需要设备已安装 ACFun（`tv.acfundanmaku.video`）；
- 示例使用当前 K30S 的固定坐标，换分辨率/系统版本可能需要调整；
- 搜索、视频标题、发弹幕入口使用 `ocrTap`/`text`，不是纯坐标；
- 最近任务删除使用一条足够长的 `input swipe`（MIUI 短距离滑动不会移除任务），
  之后还用 `am force-stop` 做兜底；
- 运行中同样可以按音量上+下急停。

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
