# capacitor-xterm

在 **Capacitor App** 里使用 [xterm.js](https://xtermjs.org/)：把 xterm 终端 + FitAddon 封装成一套
简单 API，并补上终端场景真正需要、但 WebView 做不好的原生能力（剪贴板、常亮屏、触感反馈、
系统浏览器打开链接）。

它本身**不实现终端协议**——终端在 WebView 里由 xterm.js 渲染；插件做的是“接线 + 便利封装”：

```ts
import { Xterm } from 'capacitor-xterm';

const term = Xterm.createTerminal({ container: '#terminal', theme: 'dark' });
term.write('hello\r\n');
term.onData((data) => console.log('typed', data));
```

接线同样是通用 API（插件**不认识** Linux / Python）：

```ts
const conn = term.connect({
  output: (write) => subscribeSomething((data) => write(data)), // 输出 → 终端
  input: (data) => sendSomething(data),                         // 终端输入 → 数据源
});
await conn.ready;
// 用完：
await conn.detach();
```

---

## 1. 安装与依赖

```bash
npm install ./plugins/capacitor-xterm
npx cap sync android   # iOS 用：npx cap sync ios
```

Web 端不需要额外步骤；xterm.js 的 CSS 由插件入口 import，Vite/webpack 会自动处理。
如果使用不带 CSS 处理的打包器（少见），请自行 import `@xterm/xterm/css/xterm.css`。

### 1.1 依赖版本

| 依赖 | 类型 | 说明 |
|---|---|---|
| `@capacitor/core` | peerDependency | `>=8.0.0` |
| `@xterm/xterm` | peerDependency | 声明支持 `>=5.5.0 <6.0.0`；应用自己决定实际版本 |
| `@xterm/addon-fit` | peerDependency | 声明支持 `>=0.10.0 <0.11.0` |
| `@xterm/xterm` | devDependency | 本仓库固定 `5.5.0`（构建/CI 用） |
| `@xterm/addon-fit` | devDependency | 本仓库固定 `0.10.0` |

构建前会自动跑 `scripts/check-xterm.mjs`，检查安装版本、typings 里的公开 API、以及
`package.json` 与 `src/compat.ts` 的版本范围是否一致。

---

## 2. API 总览

### 2.1 导出清单

```ts
import {
  Xterm,                  // 门面：原生方法 + 终端工厂
  XtermTerminal,          // 终端类（createTerminal 的返回类型）
  createTerminal,         // XtermTerminal.create 的函数式别名（terminal.ts 直接导出）
  getTerminal,            // 按 id 查找终端
  disposeAllTerminals,    // 销毁所有终端
  crlfToLf, lfToCrlf,     // 换行转换工具
  XTERM_THEMES,           // 内置主题表
  resolveTheme,           // 主题名/对象 → ITheme
  checkXtermCompatibility,
  XTERM_SUPPORTED_RANGE,
  XTERM_ADDON_FIT_SUPPORTED_RANGE,
} from 'capacitor-xterm';
```

> `createTerminal` 仅从 `terminal.ts` 直接导出；`Xterm.createTerminal()` 是门面上的同名方法，
> 两者行为一致。

### 2.2 门面 `Xterm`

| 成员 | 类型 | 说明 |
|---|---|---|
| `Xterm.createTerminal(options)` | `(CreateTerminalOptions) => XtermTerminal` | 创建并挂载终端（同步） |
| `Xterm.getTerminal(id)` | `(string) => XtermTerminal \| undefined` | 按自动分配的 id 查找 |
| `Xterm.disposeAllTerminals()` | `() => void` | 销毁所有由本模块创建的终端 |
| `Xterm.Terminal` | `typeof XtermTerminal` | 类本身（`instanceof` / 自定义子类） |
| `Xterm.checkCompatibility()` | `() => XtermCompatibility` | 运行时检查 xterm/addon API |
| `Xterm.getCapabilities()` | `() => Promise<XtermCapabilities>` | 原生能力探测 |
| `Xterm.copyToClipboard(options)` | `(CopyToClipboardOptions) => Promise<CopyToClipboardResult>` | 写系统剪贴板 |
| `Xterm.readClipboard()` | `() => Promise<ReadClipboardResult>` | 读系统剪贴板 |
| `Xterm.keepScreenOn(options)` | `(KeepScreenOnOptions) => Promise<KeepScreenOnResult>` | 屏幕常亮 |
| `Xterm.hapticFeedback(options?)` | `(HapticFeedbackOptions?) => Promise<void>` | 触感反馈 |
| `Xterm.openExternal(options)` | `(OpenExternalOptions) => Promise<OpenExternalResult>` | 系统浏览器打开链接 |

---

## 3. 原生 API（`Xterm.*`）

这一组方法走 Capacitor 桥，Android/iOS 有原生实现，Web 有降级实现。它们**不依赖终端实例**，
只想要剪贴板/常亮等能力时也可以单独用。

### 3.1 `getCapabilities()`

探测“当前平台支持哪些能力”。

```ts
const caps = await Xterm.getCapabilities();
```

返回 `XtermCapabilities`：

| 字段 | 类型 | 说明 |
|---|---|---|
| `platform` | `'android' \| 'ios' \| 'web'` | 当前平台 |
| `nativeBridge` | `boolean` | 是否有原生实现（Web 为 `false`） |
| `clipboard` | `boolean` | 能否写系统剪贴板 |
| `readClipboard` | `boolean` | 能否读系统剪贴板（Web 取决于安全上下文/权限） |
| `keepScreenOn` | `boolean` | 能否保持屏幕常亮 |
| `haptics` | `boolean` | 能否触发触感反馈 |
| `openExternal` | `boolean` | 能否用系统浏览器打开链接 |

> 这些字段表示 **API 是否存在**，不代表权限已经授予。例如 Web 的 `clipboard:true` 仍可能
> 因为用户手势/权限导致 `copyToClipboard()` 返回 `copied:false`。

### 3.2 `copyToClipboard({ text })`

```ts
const { copied } = await Xterm.copyToClipboard({ text: 'hello' });
```

| 参数 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `text` | `string` | 是 | 要写入剪贴板的文本；允许空字符串 |

返回：

| 字段 | 类型 | 说明 |
|---|---|---|
| `copied` | `boolean` | 是否确认写入成功；Web 权限不足/无用户手势时为 `false` |

错误码：Android `INVALID_ARGUMENT`（缺少 `text`）、`NO_ACTIVITY`、`CLIPBOARD_UNAVAILABLE`；
iOS `INVALID_ARGUMENT`。Web 不抛错，返回 `copied:false`。

### 3.3 `readClipboard()`

```ts
const { text } = await Xterm.readClipboard();
```

无参数。返回：

| 字段 | 类型 | 说明 |
|---|---|---|
| `text` | `string` | 当前系统剪贴板文本；空剪贴板返回 `''` |

错误码：`CLIPBOARD_UNAVAILABLE`（Web 不支持）、`CLIPBOARD_READ_FAILED`（Web 权限/读取失败）、
Android `NO_ACTIVITY`。iOS 直接返回 `UIPasteboard.general.string ?? ""`。

### 3.4 `keepScreenOn({ enabled })`

```ts
await Xterm.keepScreenOn({ enabled: true });   // 终端跑长任务时别锁屏
await Xterm.keepScreenOn({ enabled: false });
```

| 参数 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `enabled` | `boolean` | 是 | `true` 请求常亮；`false` 释放 |

返回：

| 字段 | 类型 | 说明 |
|---|---|---|
| `enabled` | `boolean` | 实际是否生效；平台不支持/浏览器 Wake Lock 失败时为 `false` |

实现：Android `FLAG_KEEP_SCREEN_ON`、iOS `UIApplication.shared.isIdleTimerDisabled`、
Web Screen Wake Lock API。

### 3.5 `hapticFeedback({ style? })`

```ts
await Xterm.hapticFeedback({ style: 'light' });
```

| 参数 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `style` | `XtermHapticStyle` | 否 | 默认 `'light'` |

`XtermHapticStyle` 取值：

| 值 | Android | iOS |
|---|---|---|
| `light` | `CLOCK_TICK` | `UIImpactFeedbackGenerator(.light)` |
| `medium` | `KEYBOARD_TAP` | `.medium` |
| `heavy` | `LONG_PRESS` | `.heavy` |
| `selection` | `TEXT_HANDLE_MOVE`（低版本回落） | `UISelectionFeedbackGenerator` |
| `success` | `CONFIRM`（API 30+，低版本回落） | `UINotificationFeedbackGenerator(.success)` |
| `warning` | `REJECT`（API 30+，低版本回落） | `.warning` |
| `error` | `REJECT`（API 30+，低版本回落） | `.error` |

返回 `Promise<void>`；平台不支持（桌面 Web 无 `navigator.vibrate`）时静默完成。

### 3.6 `openExternal({ url })`

```ts
const { opened } = await Xterm.openExternal({ url: 'https://xtermjs.org/' });
```

| 参数 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `url` | `string` | 是 | 只允许 `http(s)` / `mailto` |

返回：

| 字段 | 类型 | 说明 |
|---|---|---|
| `opened` | `boolean` | 是否已交给系统打开；Web 弹窗被拦截时为 `false` |

错误码：`INVALID_URL`（非 http/https/mailto）、Android `OPEN_FAILED`（没有可用应用）。

### 3.7 `XtermPlugin` 接口

`Xterm` 门面实现的就是 `XtermPlugin` 接口；如果你只用原生能力、不想引入终端封装，可以直接
依赖这些签名（`src/definitions.ts`）：

```ts
interface XtermPlugin {
  getCapabilities(): Promise<XtermCapabilities>;
  copyToClipboard(options: { text: string }): Promise<{ copied: boolean }>;
  readClipboard(): Promise<{ text: string }>;
  keepScreenOn(options: { enabled: boolean }): Promise<{ enabled: boolean }>;
  hapticFeedback(options?: { style?: XtermHapticStyle }): Promise<void>;
  openExternal(options: { url: string }): Promise<{ opened: boolean }>;
}
```

---

## 4. 终端 `XtermTerminal`

### 4.1 `Xterm.createTerminal(options)` / `XtermTerminal.create(options)`

创建一个挂载到 DOM 的终端。**同步**返回；容器必须已经有宽高。

```ts
const term = Xterm.createTerminal({
  container: '#terminal',   // CSS 选择器或 HTMLElement
  theme: 'dark',
  fontSize: 13,
  scrollback: 5000,
  fit: true,
  autoFit: true,
  focus: false,
});
```

`CreateTerminalOptions` 的插件自有字段：

| 字段 | 类型 | 默认 | 说明 |
|---|---|---|---|
| `container` | `string \| HTMLElement` | 必填 | 容器选择器或元素；找不到选择器会抛错 |
| `theme` | `XtermThemeName \| ITheme` | `'dark'` | 内置主题名或完整 xterm 主题对象 |
| `fit` | `boolean` | `true` | 创建后立即 `fit()` 一次 |
| `autoFit` | `boolean` | `true` | 容器尺寸变化（ResizeObserver/window/visualViewport）时自动 fit |
| `focus` | `boolean` | `false` | 创建后聚焦终端（移动端会弹软键盘，慎用） |
| `onData` | `(data: string) => void` | — | 创建后立即订阅键盘输入（等价于手动 `onData`） |

其余字段直接透传 xterm 的 `ITerminalOptions`（`CreateTerminalOptions` 继承它，仅 `theme`
被替换为上面的联合类型）。常用的透传字段：

| 字段 | 类型 | 默认（本封装） | 说明 |
|---|---|---|---|
| `cols` / `rows` | `number` | 自动 | 初始列/行；一般交给 fit |
| `fontFamily` | `string` | JetBrains Mono 等宽栈 | 字体 |
| `fontSize` | `number` | `13` | 字号（px） |
| `fontWeight` / `fontWeightBold` | `string \| number` | xterm 默认 | 字重 |
| `lineHeight` | `number` | `1.2` | 行高倍数 |
| `letterSpacing` | `number` | xterm 默认 | 字距 |
| `scrollback` | `number` | `5000` | 回滚行数 |
| `cursorBlink` | `boolean` | `true` | 光标闪烁 |
| `cursorStyle` | `'block' \| 'underline' \| 'bar'` | xterm 默认 | 光标形状 |
| `convertEol` | `boolean` | `false` | `\n` 是否同时回到行首（Python 输出需要 `true`） |
| `allowProposedApi` | `boolean` | xterm 默认 | 是否允许 proposed API |
| `smoothScrollDuration` | `number` | xterm 默认 | 平滑滚动时长 |
| `rightClickSelectsWord` | `boolean` | xterm 默认 | 右键选词 |
| `macOptionClickForcesSelection` | `boolean` | xterm 默认 | Mac Option 强制选择 |
| `screenReaderMode` | `boolean` | xterm 默认 | 无障碍模式 |

完整字段见 `@xterm/xterm` 的 `ITerminalOptions` typings；任何新增选项也可以通过
`term.setOption()` 运行时设置，不需要等封装补 API。

**可能抛错**：`container` 找不到、xterm 核心 API 不兼容（`checkCompatibility()` 失败）。
FitAddon 加载失败只会禁用自动 fit，不影响终端本身。

### 4.2 终端属性

| 属性 | 类型 | 说明 |
|---|---|---|
| `id` | `string` | 自动分配的唯一 id（形如 `xterm-1`） |
| `term` | `Terminal` | 原始 `@xterm/xterm` 实例（可 `loadAddon()` / 访问高级 API） |
| `container` | `HTMLElement` | 挂载的容器元素 |
| `isDisposed` | `boolean` | 是否已销毁；销毁后大部分方法为 no-op |

### 4.3 终端方法

所有方法同步；销毁后按文档变为 no-op/空结果。

#### 尺寸与布局

| 方法 | 参数 | 返回 | 说明 |
|---|---|---|---|
| `fit()` | — | `TerminalSize` | 按容器大小自适应列/行；容器 0 尺寸时原样返回当前尺寸 |
| `resize(cols, rows)` | `cols: number, rows: number` | `void` | 手动设置列/行；最小 2×1，不触发 fit |
| `getSize()` | — | `TerminalSize` | 当前 `{ cols, rows }`；销毁后为 `{0,0}` |

`TerminalSize`：

| 字段 | 类型 | 说明 |
|---|---|---|
| `cols` | `number` | 列数 |
| `rows` | `number` | 行数 |

#### 写入与清屏

| 方法 | 参数 | 返回 | 说明 |
|---|---|---|---|
| `write(data)` | `data: string \| Uint8Array` | `void` | 同步入队；xterm 负责渲染 |
| `writeln(data?)` | `data?: string` | `void` | 写入并补 `\r\n` |
| `clear()` | — | `void` | 清空可视区域（保留 scrollback） |
| `reset()` | — | `void` | 重置终端状态（清屏 + 复位光标/模式） |

#### 焦点与滚动

| 方法 | 参数 | 返回 | 说明 |
|---|---|---|---|
| `focus()` | — | `void` | 聚焦隐藏 textarea（移动端弹出软键盘） |
| `blur()` | — | `void` | 失焦 |
| `scrollToBottom()` | — | `void` | 滚到底部 |
| `scrollToTop()` | — | `void` | 滚到顶部 |

#### 选择

| 方法 | 参数 | 返回 | 说明 |
|---|---|---|---|
| `getSelection()` | — | `string` | 当前选中文本；无选中/已销毁为空串 |
| `selectAll()` | — | `void` | 选中缓冲区全部内容 |
| `clearSelection()` | — | `void` | 清除选择 |
| `hasSelection()` | — | `boolean` | 是否有选中文本 |
| `selectLine(line)` | `line: number` | `void` | 选中单个缓冲区行（0-based，含 scrollback） |
| `selectLines(start, end?)` | `start: number, end?: number` | `void` | 按行范围选中；`end` 默认等于 `start`，越界会 clamp |

#### 缓冲区文本与复制

| 方法 | 参数 | 返回 | 说明 |
|---|---|---|---|
| `getBufferLineCount()` | — | `number` | 缓冲区总行数（含 scrollback + 屏幕行） |
| `getBufferText(options?)` | `BufferTextOptions` | `string` | 缓冲区纯文本（已去掉 ANSI） |
| `copySelection()` | — | `Promise<string>` | 复制选中内容，返回复制的文本；无选中为空串 |
| `copyBuffer(options?)` | `BufferTextOptions` | `Promise<CopyBufferResult>` | 复制指定范围文本 |
| `copyVisible(options?)` | `Omit<BufferTextOptions,'includeScrollback'>` | `Promise<CopyBufferResult>` | 复制当前可见区域 |
| `copyAll(options?)` | `Omit<BufferTextOptions,'includeScrollback'>` | `Promise<CopyBufferResult>` | 复制全部（含 scrollback） |
| `paste()` | — | `Promise<string>` | 读系统剪贴板并 `term.paste()`（会触发 `onData`） |

> `copySelection()` 只返回选中文本；它不暴露剪贴板写入结果（原生 `copied:false` 时仍返回文本）。
> 需要区分“空内容/剪贴板失败”时用 `copyBuffer()` / `copyVisible()` / `copyAll()` 的
> `{ copied, length }`。

`BufferTextOptions`：

| 字段 | 类型 | 默认 | 说明 |
|---|---|---|---|
| `includeScrollback` | `boolean` | `true` | 是否包含滚动历史；`false` = 只取当前可见区域 |
| `trimRight` | `boolean` | `true` | 每行去掉行尾空白 |
| `trimEnd` | `boolean` | `true` | 去掉结尾空行 |
| `maxLines` | `number` | — | 只取最后 N 行（在 `includeScrollback` 过滤之后） |

`CopyBufferResult`：

| 字段 | 类型 | 说明 |
|---|---|---|
| `copied` | `boolean` | 是否确认写入剪贴板；空内容或剪贴板失败为 `false` |
| `length` | `number` | 尝试复制的文本字符数（空内容为 `0`） |

说明：
- 文本来自 xterm 缓冲区，**不含 ANSI 控制字符**（颜色/清屏等已在渲染时解析）；
- 终端宽度导致的自动折行会按 `line.isWrapped` 拼回逻辑行，避免命令/路径中间多出 `\n`；
- `copyVisible()` 只复制视口顶部到底部，**不会**把滚回历史时屏幕下方的行带进来；
- 复制失败与空内容可以通过 `length > 0 && !copied` 区分。

#### 主题、字体与选项

| 方法 | 参数 | 返回 | 说明 |
|---|---|---|---|
| `setTheme(theme)` | `XtermThemeName \| ITheme` | `void` | 运行时切换主题 |
| `setFontSize(size)` | `number` | `void` | 设置字号并重新 fit |
| `setScrollback(lines)` | `number` | `void` | 设置 scrollback 行数 |
| `setOption(key, value)` | `K extends keyof ITerminalOptions` | `void` | 透传任意 xterm 选项；字体相关键会自动 fit |

#### 事件

所有事件方法返回 **取消订阅函数**（`() => void`）；已销毁时返回 no-op。

| 方法 | 回调参数 | 说明 |
|---|---|---|
| `onData(listener)` | `data: string` | 用户键盘/粘贴输入（不含终端输出） |
| `onResize(listener)` | `{ cols, rows }` | 列/行变化（fit 或 `resize()` 触发） |
| `onKey(listener)` | `event: KeyboardEvent` | 原始按键事件（可拦截/自定义） |
| `onTitleChange(listener)` | `title: string` | 终端标题变化（OSC 0/2） |
| `onSelectionChange(listener)` | 无参数 | 选中文本变化 |

#### 销毁

```ts
term.dispose();
```

`dispose()` 幂等：移除 ResizeObserver、`window.resize` / `visualViewport.resize` 监听、
析构 xterm 实例、从注册表移除。销毁后所有方法都按 no-op/空结果处理。

### 4.4 注册表辅助函数

| 函数 | 参数 | 返回 | 说明 |
|---|---|---|---|
| `getTerminal(id)` | `id: string` | `XtermTerminal \| undefined` | 按 id 查找 |
| `disposeAllTerminals()` | — | `void` | 销毁所有通过本模块创建的终端 |

（`Xterm.getTerminal` / `Xterm.disposeAllTerminals` 是同一组方法的门面入口。）

---

## 5. 通用接线 `connect()`

插件只提供**一个**对接 API，不包含任何具体插件（Linux/Python/WebSocket）的适配器：

```ts
const conn = term.connect(options);
await conn.ready;      // 输出订阅建立后 resolve
await conn.detach();   // 双向解绑（幂等）
```

### 5.1 `TerminalConnectOptions`

| 字段 | 类型 | 默认 | 说明 |
|---|---|---|---|
| `output` | `(write: (data: TerminalChunk) => void) => void \| Cleanup \| Promise<void \| Cleanup>` | — | 输出来源；调用 `write` 写入终端，返回取消订阅函数（可异步） |
| `input` | `(data: string) => void \| Promise<unknown>` | — | 终端输入去处；Promise reject 走 `onInputError` |
| `transformInput` | `(data: string) => string` | — | 发给 `input` 前转换（例如 `crlfToLf`） |
| `transformOutput` | `(data: TerminalChunk) => TerminalChunk` | — | 写入终端前转换（例如 `lfToCrlf`） |
| `convertEol` | `boolean` | 保持不变 | 设置 xterm `convertEol`（Python 输出需要 `true`） |
| `focus` | `boolean` | `false` | 接线完成后聚焦终端 |
| `onInputError` | `(error: unknown) => void` | `console.warn` | 输入写入抛错/reject 的回调 |

`TerminalChunk = string | Uint8Array`。

`Cleanup = () => void | Promise<void>`。

### 5.2 `TerminalConnection`

| 成员 | 类型 | 说明 |
|---|---|---|
| `ready` | `Promise<void>` | `output` 订阅建立（以及 `input` 安装完成）后 resolve；建立失败会 reject |
| `detach()` | `() => Promise<void>` | 双向解绑；幂等。会等待 `ready` 完成后清理 |

### 5.3 示例

#### capacitor-linux（原始 ANSI）

```ts
import { Linux } from 'capacitor-linux';
import { Xterm, crlfToLf } from 'capacitor-xterm';

const term = Xterm.createTerminal({ container: '#terminal', theme: 'dark' });

const conn = term.connect({
  output: async (write) => {
    const handle = await Linux.addListener('consoleOutput', (ev) => write(ev.data));
    return () => handle.remove();
  },
  input: (data) => Linux.write({ data: crlfToLf(data) }),
});
await conn.ready;
```

`capacitor-linux` 从 2026-12 起 `consoleOutput` 就是**原始控制序列**（不过滤，也没有
`consoleOutputRaw` / `ansiStrip` 开关）；颜色、清屏、`vi` / `top` 都能正常渲染。

#### capacitor-python（会话输出 + stdin）

```ts
import { Python } from 'capacitor-python';

const session = await Python.createSession({ name: 'demo' });

const conn = term.connect({
  output: (write) => {
    const sub = session.onOutput((ev) => {
      if (!ev.sessionId || ev.sessionId === session.sessionId) write(ev.data);
    });
    return () => sub.remove();
  },
  input: (data) => {
    // 可选：Python 不回显 stdin，本地回显让 input() 有反馈
    term.write(data.replace(/\r/g, '\r\n'));
    return session.writeStdin(crlfToLf(data));
  },
  convertEol: true,
});
await conn.ready;
```

#### 其它来源（只读）

```ts
// WebSocket
term.connect({
  output: (write) => {
    const onMessage = (ev) => write(ev.data);
    ws.addEventListener('message', onMessage);
    return () => ws.removeEventListener('message', onMessage);
  },
});

// EventSource / fetch 流 / 定时任务……只要能在 output 里拿到数据并调用 write 即可
```

页面销毁时先 `await conn.detach()` 再 `term.dispose()`。

---

## 6. 主题、文本工具与兼容性

### 6.1 主题

`XtermThemeName`：`'dark' | 'light' | 'solarized-dark' | 'linux'`。

| 名称 | 说明 |
|---|---|
| `dark` | 默认深色，和本仓库终端页配色一致 |
| `light` | 浅色 |
| `solarized-dark` | Solarized Dark |
| `linux` | 传统 Linux 控制台（纯黑底 + 高对比 ANSI） |

`XTERM_THEMES: Record<XtermThemeName, ITheme>` 暴露完整主题对象；`resolveTheme(theme?)` 把
主题名/对象解析成浅拷贝的 `ITheme`（默认 `dark`）。

`ITheme` 字段：`background`、`foreground`、`cursor`、`cursorAccent`、`selectionBackground`、
`selectionForeground`、`black`、`red`、`green`、`yellow`、`blue`、`magenta`、`cyan`、`white`
以及对应 `bright*` 字段。可只覆盖部分字段。

### 6.2 换行工具

| 函数 | 参数 | 返回 | 说明 |
|---|---|---|---|
| `crlfToLf(data)` | `string` | `string` | `\r\n` / 单独 `\r` → `\n` |
| `lfToCrlf(data)` | `string` | `string` | `\r\n` / 单独 `\n` → `\r\n` |

### 6.3 兼容性检查

| 导出 | 类型 | 说明 |
|---|---|---|
| `checkXtermCompatibility()` | `() => XtermCompatibility` | 运行时检查终端/FitAddon API |
| `XTERM_SUPPORTED_RANGE` | `string` | `>=5.5.0 <6.0.0` |
| `XTERM_ADDON_FIT_SUPPORTED_RANGE` | `string` | `>=0.10.0 <0.11.0` |

`XtermCompatibility`：

| 字段 | 类型 | 说明 |
|---|---|---|
| `ok` | `boolean` | 无缺失 = 可正常创建终端 |
| `terminal` | `boolean` | 核心构造器/方法齐全 |
| `fitAddon` | `boolean` | FitAddon 可用（不可用时终端仍能用，只是不能自动 fit） |
| `missing` | `string[]` | 缺失的 API 名 |
| `supported.xterm` | `string` | 封装声明的 xterm 范围 |
| `supported.addonFit` | `string` | 封装声明的 addon-fit 范围 |

---

## 7. 移动端与使用注意

- **软键盘**：点终端会 focus 隐藏 textarea 并弹出输入法；页面建议用 `100dvh`/`visualViewport`
  或 `interactive-widget=resizes-content` 让容器随可视区变化，`autoFit` 会在 resize 时重新 fit。
- **系统键盘没有方向键/功能键**：需要的话在页面里放一排按钮，调用 `Linux.sendKey({ key: 'up' })`
  之类；xterm 只负责把可打印字符通过 `onData` 交出来。
- **IME（中文输入）**：xterm 的隐藏 textarea 支持 composition；如果页面自己拦截键盘事件，
  注意别吞掉 `compositionstart/end`。
- **复制**：移动端长按/拖动选中不可靠，优先用 `copyVisible()` / `copyAll()`；桌面端可继续用
  鼠标选中 + `copySelection()`。
- **性能**：`write()` 同步入队；xterm 自己有流控。超大输出建议不要同时再做逐块字符串拼接。
- **滚动/触摸**：xterm 自带滚动；外层容器再 `overflow:auto` 可能双重滚动，给终端容器固定高度 +
  `overflow:hidden` 更稳。
- **销毁顺序**：先 `conn.detach()`，再 `term.dispose()`；`dispose()` 之后事件订阅也不会再回调。

---

## 8. 升级 xterm.js（重要）

xterm 的大版本会动 API（例如 5 → 6 改过尺寸/渲染实现）。封装只依赖公开 API，但**每次升级都要
显式验证**，不要只改版本号：

1. 在 `plugins/capacitor-xterm` 下安装新版本，并**同时**更新：
   - `package.json` 的 `devDependencies`（本地构建用的确切版本）
   - `package.json` 的 `peerDependencies`（对外声明范围）
   - `src/compat.ts` 的 `XTERM_SUPPORTED_RANGE` / `XTERM_ADDON_FIT_SUPPORTED_RANGE`
2. 运行：

   ```bash
   npm run check:xterm   # 版本范围 + typings 里的公开 API + peer/compat 一致性
   npm run build         # build 本身也会先跑 check
   ```

3. 按新 API 调整 `src/terminal.ts`（必要时 `src/themes.ts`）；终端相关代码集中在 `terminal.ts`。
4. 跑终端自检页（见第 9 节）：Web / Android 真机 / iOS CI。
5. 更新本 README 的版本说明和「验证状态」。

内置护栏：

- 构建期 `scripts/check-xterm.mjs`：版本不在范围、typings 缺 API、peer 与 compat 不一致都会失败；
- 运行期 `Xterm.checkCompatibility()` 和 `createTerminal()`：缺 `Terminal` 方法/事件/FitAddon 时
  抛可读错误，而不是 `undefined is not a function`；
- `@xterm/addon-fit` 加载失败只会禁用自动 fit，**不影响**终端本身。

---

## 9. 自检与验证状态

`src/views/XtermPlayground.vue`（`#/xterm`）内置自检，覆盖：

- 兼容性、创建/fit、注册表、ANSI + 中文、`onData`、`resize`；
- `connect`（output / input / detach，用假回调）；
- `connect` + `convertEol`（跨行行为）；
- 缓冲区文本、可见区域、按行选中；
- 原生能力（能力探测、剪贴板读写、copyBuffer、常亮、触感、非法 URL 拒绝）；
- dispose。

结果写到 `window.__XTERM_SELFTEST` 并 `console.log('XTERM_SELFTEST ...')`。

**验证状态（2026-12-06）**：

| 环境 | 结果 |
|---|---|
| Web（headless Chrome，Vite preview） | `ok:true`，19 项检查通过；剪贴板 write/read、copyBuffer 3 项因无用户手势 skip |
| Android 真机（Redmi K30S / Android 10 / arm64） | `ok:true`，22 项全通过（原生剪贴板读写、copyBuffer、常亮、触感均真实调用） |
| iOS（GitHub Actions 模拟器） | `PLUGIN_XTERM ok:true`，**15/15** 全通过（含 `copyBuffer`、`visibleViewport`；`readText:"xterm-ci"`） |
| Android x86_64 模拟器 | **未验证**（本机模拟器无硬件加速，QEMU 也跑不了客户机；不影响前端代码结论） |

另：`/terminal` 页面在真机上验证了 xterm 渲染**原始 ANSI**（`RAWRED` 显示为红）、`exec` 返回原始
`\u001b[31m...` 控制序列、busybox `vi` 可编辑保存；`/python` 页面用通用 `connect()` 接会话输出与
stdin，`hello / tick 0/1/2` 正常显示。

复现脚本：

```bash
# Web：headless Chrome + CDP
node scripts/chrome-eval.mjs --port 9223 --expr "window.__XTERM_SELFTEST"

# Android 真机（先 adb forward devtools）
node scripts/webview-eval.mjs --port 9301 --file scripts/linux-xterm-check.js
```

也可以只跑插件探针（不启动 Linux，Android/iOS/Web 都能跑）：

```bash
# 构建 autotest 版本
VITE_AUTOTEST=1 VITE_AUTOTEST_ONLY=xterm npm run build
# App 启动后自动跑，结果在 logcat / 控制台的 PLUGIN_XTERM 与 PLUGIN_AUTOTEST_RESULT
```

探针覆盖 15 项：兼容性、创建/fit、ANSI+中文、onData、缓冲区文本、可见区域视图、按行选中、
connect 输出/输入/解绑、nativeBridge、剪贴板写、copyBuffer、常亮、非法 URL 拒绝。Web 的
剪贴板/copyBuffer/常亮在无用户手势时会记为 skip，不计失败；Android/iOS 要求真实通过。

---

## 10. 目录结构

```
capacitor-xterm/
├─ package.json            # peerDependencies（xterm/addon-fit）+ capacitor 字段
├─ tsconfig.json
├─ Package.swift           # iOS SPM
├─ scripts/check-xterm.mjs # 构建期版本/API 护栏
├─ src/
│  ├─ definitions.ts       # 原生插件接口（6 个方法）
│  ├─ core.ts              # registerPlugin + 原生门面
│  ├─ web.ts               # 浏览器原生小工具降级
│  ├─ terminal.ts          # xterm 封装 + 通用 connect() + 注册表
│  ├─ themes.ts            # dark/light/solarized-dark/linux
│  ├─ compat.ts            # 版本范围 + 运行时 API 检查
│  └─ index.ts             # 对外出口：Xterm 门面 + 类型
├─ android/src/main/java/capacitorxterm/XtermPlugin.java
└─ ios/Sources/XtermPlugin/XtermPlugin.swift
```

---

## 11. 已知限制

- **不提供终端协议实现**：本地回显、光标、行编辑都由 xterm.js 或对接的 PTY（Linux/Python）负责；
- **Web 剪贴板受浏览器权限限制**，不能保证无手势时可用（如实返回 `copied:false`）；
- **iOS 真机未回归**：目前是 CI 模拟器编译 + 运行验证，真机仍需另行确认；
- **xterm 6 未验证**：`check-xterm` 会拒绝 6.x，升级步骤见第 8 节；
- 只内置 FitAddon；WebLinks/搜索/图片等 addon 由使用方 `term.term.loadAddon()` 自行加载
  （注意 addon 版本要与 xterm 主版本配套）。
