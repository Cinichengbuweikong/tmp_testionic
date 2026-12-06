# capacitor-xtermjs

在 **Capacitor App** 里使用 [xterm.js](https://xtermjs.org/)：把 xterm 终端 + FitAddon 封装成一套
简单 API，并补上终端场景真正需要、但 WebView 做不好的原生能力（剪贴板、常亮屏、触感反馈、
系统浏览器打开链接）。

它本身**不实现终端协议**——终端在 WebView 里由 xterm.js 渲染；插件做的是"接线 + 便利封装"：

```ts
import { Xterm } from 'capacitor-xtermjs';

const term = Xterm.createTerminal({ container: '#terminal', theme: 'dark' });
term.write('hello\r\n');
term.onData((data) => console.log('typed', data));
```

和任何数据源的接线都用同一个通用 API（插件**不认识** Linux / Python）：

```ts
const conn = term.connect({
  output: (write) => subscribeSomething((data) => write(data)), // 输出 → 终端
  input: (data) => sendSomething(data),                          // 终端输入 → 数据源
});
await conn.ready;
// 用完：
await conn.detach();
```

具体接 Linux / Python 的写法见 [3. 通用接线](#3-通用接线-connect)（只是两个例子）。

## 1. 安装

```bash
npm install ./plugins/capacitor-xtermjs
npx cap sync android   # iOS 用：npx cap sync ios
```

Web 端不需要额外步骤；xterm.js 的 CSS 由插件入口 import，Vite/webpack 会自动处理。
如果使用不带 CSS 处理的打包器（少见），请自行 import `@xterm/xterm/css/xterm.css`。

### 依赖与版本

- `@capacitor/core >= 8`
- `@xterm/xterm`、`@xterm/addon-fit` 是 **peerDependencies**（应用自己决定版本，避免重复打包）；
  本仓库的开发依赖固定在 `@xterm/xterm 5.5.0` / `@xterm/addon-fit 0.10.0`；
- 构建前会自动跑 `scripts/check-xterm.mjs`，检查安装版本和 API 是否在封装的支持范围内。

## 2. 两套 API

### 2.1 终端（纯前端，同步）

```ts
const term = Xterm.createTerminal({
  container: '#terminal',   // 选择器或 HTMLElement；必须有宽高
  theme: 'dark',            // 'dark' | 'light' | 'solarized-dark' | 'linux' | 自定义 ITheme
  fontSize: 13,
  scrollback: 5000,
  fit: true,                // 创建后 fit 一次
  autoFit: true,            // 容器尺寸变化时自动 fit
  focus: false,
});

term.write('hello\r\n');
term.writeln('same as write + CRLF');
term.clear();
term.reset();
term.fit();
term.resize(80, 24);
term.getSize();             // { cols, rows }
term.focus();
term.blur();
term.getSelection();
term.selectAll();
term.clearSelection();
term.selectLine(5);          // 按缓冲区行号选中（含 scrollback）
term.selectLines(10, 20);
term.hasSelection();
term.getBufferText();        // 缓冲区纯文本（默认含 scrollback）
term.getBufferText({ includeScrollback: false, maxLines: 50 });
term.copySelection();        // 复制选中
term.copyVisible();          // 复制当前可见区域（不依赖选中）
term.copyAll();              // 复制全部（含 scrollback）
term.scrollToBottom();
term.setTheme('linux');
term.setFontSize(15);
term.setScrollback(2000);
term.setOption('smoothScrollDuration', 120); // 任意 xterm 选项的透传口
term.dispose();

// 事件（都返回取消订阅函数）
const offData = term.onData((data) => {});
const offResize = term.onResize(({ cols, rows }) => {});
const offKey = term.onKey((event) => {});
const offTitle = term.onTitleChange((title) => {});
const offSel = term.onSelectionChange(() => {});
offData(); offResize(); offKey(); offTitle(); offSel();
```

需要更底层的能力时直接用 `term.term`（原始 `Terminal` 实例，可以 `loadAddon()`），
或者 `Xterm.Terminal`（类本身）。

### 2.2 复制与选择（移动端友好）

xterm 的选中依赖鼠标拖动；在手机 WebView 上长按/拖动很容易触发系统文本选择，实际很难选中
终端内容。所以插件提供**不依赖选中**的复制 API：

```ts
// 复制当前屏幕可见区域（先滚动到目标位置）
const r1 = await term.copyVisible();   // { copied, length }

// 复制全部（含 scrollback，默认 5000 行）
const r2 = await term.copyAll();

// 只要文本，不写剪贴板
const text = term.getBufferText({ includeScrollback: true, maxLines: 200 });
```

- 文本来自 xterm 缓冲区，**已经不含 ANSI 控制字符**（颜色/清屏序列在渲染时被解析掉）；
- 终端宽度导致的自动折行会按逻辑行拼回，不会在命令/路径中间插入 `\n`；
- 需要按行选中时用 `term.selectLine(n)` / `term.selectLines(a, b)`，
  `term.hasSelection()` 可驱动按钮的 disabled 状态；
- 桌面端原有的鼠标选中 + `copySelection()` 仍然可用。

### 2.3 原生小工具（走 Capacitor 桥）

| 方法 | 参数 | 返回 | 说明 |
| --- | --- | --- | --- |
| `getCapabilities()` | — | `XtermCapabilities` | 平台支持哪些原生能力 |
| `copyToClipboard()` | `{ text }` | `{ copied }` | 写系统剪贴板 |
| `readClipboard()` | — | `{ text }` | 读系统剪贴板（终端粘贴） |
| `keepScreenOn()` | `{ enabled }` | `{ enabled }` | 长任务时保持屏幕常亮 |
| `hapticFeedback()` | `{ style? }` | `void` | `light` / `medium` / `heavy` / `selection` / `success` / `warning` / `error` |
| `openExternal()` | `{ url }` | `{ opened }` | 只允许 `http(s)` / `mailto` |

终端类上还有两个基于它们的便利方法：

```ts
await term.copySelection(); // 复制当前选中内容，返回文本
await term.paste();         // 读系统剪贴板并粘进终端（会触发 onData）
```

平台差异：

| 能力 | Android | iOS | Web |
| --- | --- | --- | --- |
| 剪贴板 | `ClipboardManager` | `UIPasteboard` | `navigator.clipboard`，失败退回 `execCommand` |
| 常亮屏 | `FLAG_KEEP_SCREEN_ON` | `isIdleTimerDisabled` | Screen Wake Lock（可能返回 false） |
| 触感 | `HapticFeedbackConstants` | `UIImpactFeedbackGenerator` 等 | `navigator.vibrate` |
| 打开链接 | `Intent.ACTION_VIEW` | `UIApplication.open` | `window.open` |

> Web 的剪贴板要求用户手势/权限；自动自检里会跳过，真实点击按钮时正常。

## 3. 通用接线 `connect()`

插件只提供**一个**对接 API，不包含任何具体插件的适配器：

```ts
const conn = term.connect(options);
await conn.ready;      // 输出订阅建立后 resolve
await conn.detach();   // 双向解绑（幂等）
```

| 选项 | 说明 |
| --- | --- |
| `output(write)` | 输出来源：调用 `write(data)` 写入终端；返回取消订阅函数（可为 Promise） |
| `input(data)` | 终端输入的去处；返回 Promise 时 reject 会走 `onInputError` |
| `transformInput` | 发给 `input` 之前转换（例如 `crlfToLf`） |
| `transformOutput` | 写入终端之前转换（例如 `lfToCrlf`） |
| `convertEol` | 设置 xterm 的 `convertEol`（Python 的 `\n` 需要） |
| `focus` | 接线完成后聚焦终端 |
| `onInputError` | 输入写入失败的回调（默认 `console.warn`） |

### 3.1 capacitor-linux（原始 ANSI）

```ts
import { Linux } from 'capacitor-linux';
import { Xterm, crlfToLf } from 'capacitor-xtermjs';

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

### 3.2 capacitor-python（会话输出 + stdin）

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

### 3.3 其它来源（只读）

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

页面销毁时先 `conn.detach()` 再 `term.dispose()`；`connect` 的 `detach` 是幂等的。

## 4. 移动端注意

- **软键盘**：点终端会 focus 隐藏 textarea 并弹出输入法；页面建议用 `100dvh`/`visualViewport`
  或 `interactive-widget=resizes-content` 让容器随可视区变化，`autoFit` 会在 resize 时重新 fit。
  （本仓库的 `/terminal`、`/python` 页面已按这个思路处理。）
- **系统键盘没有方向键/功能键**：需要的话在页面里放一排按钮，调用
  `Linux.sendKey({ key: 'up' })` 之类；xterm 只负责把可打印字符通过 `onData` 交出来。
- **IME（中文输入）**：xterm 的隐藏 textarea 支持 composition；如果页面自己拦截键盘事件，
  注意别吞掉 `compositionstart/end`。
- **性能**：`write()` 同步入队；xterm 自己有流控。超大输出建议不要同时再做逐块字符串拼接。
- **滚动/触摸**：xterm 自带滚动；如果外层容器也 `overflow:auto`，可能双重滚动，给终端容器
  固定高度 + `overflow:hidden` 更稳。

## 5. 升级 xterm.js（重要）

xterm 的大版本会动 API（例如 5 → 6 改过尺寸/渲染实现）。封装只依赖公开 API，但**每次升级都要
显式验证**，不要只改版本号：

1. 在 `plugins/capacitor-xtermjs` 下安装新版本，并**同时**更新：
   - `package.json` 的 `devDependencies`（本地构建用的确切版本）
   - `package.json` 的 `peerDependencies`（对外声明范围）
   - `src/compat.ts` 的 `XTERM_SUPPORTED_RANGE` / `XTERM_ADDON_FIT_SUPPORTED_RANGE`
2. 运行：

   ```bash
   npm run check:xterm   # 版本范围 + typings 里的公开 API + peer/compat 一致性
   npm run build         # build 本身也会先跑 check
   ```

3. 按新 API 调整 `src/terminal.ts`（必要时 `src/themes.ts`）；终端相关代码集中在
   `terminal.ts`，其余是原生小工具。
4. 跑终端自检页（见下）：
   - Web：`npm run dev` / `preview`，打开 `#/xterm?autotest=1`；
   - Android 真机：同样页面，CDP 读 `window.__XTERM_SELFTEST`；
   - iOS：CI / macOS 上重复。
5. 更新本 README 的版本说明和「验证状态」。

内置护栏：

- 构建期 `scripts/check-xterm.mjs`：版本不在范围、typings 缺 API、peer 与 compat 不一致都会失败；
- 运行期 `Xterm.checkCompatibility()` 和 `createTerminal()`：缺 `Terminal` 方法/事件/FitAddon 时
  抛可读错误，而不是 `undefined is not a function`；
- `@xterm/addon-fit` 加载失败只会禁用自动 fit，**不影响**终端本身。

## 6. 自检 / 验证状态

`src/views/XtermPlayground.vue`（`#/xterm`）内置一组自检，覆盖：

- 兼容性、创建/fit、注册表、ANSI + 中文、`onData`、`resize`；
- `connect`（output / input / detach，用假回调）；
- `connect` + `convertEol`（跨行行为）；
- 原生能力（能力探测、剪贴板、常亮、触感、非法 URL 拒绝）；
- dispose。

结果写到 `window.__XTERM_SELFTEST` 并 `console.log('XTERM_SELFTEST ...')`。

**验证状态（2026-12-06）**：

| 环境 | 结果 |
| --- | --- |
| Web（headless Chrome，Vite preview） | `ok:true`，19 项检查通过；剪贴板 write/read、copyBuffer 3 项因无用户手势 skip |
| Android 真机（Redmi K30S / Android 10 / arm64） | `ok:true`，22 项全通过（原生剪贴板读写、copyBuffer、常亮、触感均真实调用） |
| Android x86_64 模拟器 | **未验证**（本机模拟器无硬件加速，QEMU 也跑不了客户机；不影响前端代码结论） |
| iOS | 静态检查 `npm run verify:ios` 通过；Swift 编译/运行需 GitHub CI（`ios.yml`） |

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

探针覆盖 14 项：兼容性、创建/fit、ANSI+中文、onData、缓冲区文本、按行选中、connect 输出/输入/解绑、
nativeBridge、剪贴板写、copyBuffer、常亮、非法 URL 拒绝。Web 的剪贴板/copyBuffer/常亮在无用户手势时
会记为 skip，不计失败；Android/iOS 要求真实通过。

## 7. 目录结构

```
capacitor-xtermjs/
├─ package.json           # peerDependencies（xterm/addon-fit）+ capacitor 字段
├─ tsconfig.json
├─ Package.swift          # iOS SPM
├─ scripts/check-xterm.mjs # 构建期版本/API 护栏
├─ src/
│  ├─ definitions.ts      # 原生插件接口（6 个方法）
│  ├─ core.ts             # registerPlugin + 原生门面（tooling 约定的位置）
│  ├─ web.ts              # 浏览器原生小工具降级
│  ├─ terminal.ts         # xterm 封装 + 通用 connect() + 注册表
│  ├─ themes.ts           # dark/light/solarized-dark/linux
│  ├─ compat.ts           # 版本范围 + 运行时 API 检查
│  └─ index.ts            # 对外出口：Xterm 门面 + 类型
├─ android/src/main/java/capacitorxtermjs/XtermPlugin.java
└─ ios/Sources/XtermPlugin/XtermPlugin.swift
```

## 8. 已知限制

- **不提供终端协议实现**：本地回显、光标、行编辑都由 xterm.js 或对接的 PTY（Linux/Python）负责；
- **Web 剪贴板受浏览器权限限制**，不能保证无手势时可用（如实返回 `copied:false`）；
- **iOS 真机未回归**：与其它插件一样，iOS 目前只有 CI 编译 + 静态检查；
- **xterm 6 未验证**：`check-xterm` 会拒绝 6.x，升级步骤见第 5 节；
- 只内置 FitAddon；WebLinks/搜索/图片等 addon 由使用方 `term.term.loadAddon()` 自行加载
  （注意 addon 版本要与 xterm 主版本配套）。
