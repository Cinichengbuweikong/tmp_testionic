# capacitor-xtermjs · 插件概览

**一句话**：在 Capacitor App 里使用 xterm.js —— 终端在 WebView 里渲染，插件提供创建/写入/
fit/主题/事件/剪贴板等薄封装，并用**通用的 `connect()`** 把任意数据源接进终端（不包含
Linux/Python 专用 API）。

## 平台矩阵

| | Android | iOS | Web |
| --- | --- | --- | --- |
| 终端渲染 | ✅ WebView + xterm.js | ✅ WebView + xterm.js | ✅ 浏览器 |
| FitAddon 自动适配 | ✅ | ✅ | ✅ |
| 系统剪贴板 | ✅ | ✅ | ⚠️ 受权限/用户手势限制 |
| 屏幕常亮 | ✅ | ✅ | ⚠️ Wake Lock（可能不可用） |
| 触感反馈 | ✅ | ✅ | ⚠️ `navigator.vibrate` |
| 系统浏览器打开链接 | ✅ | ✅ | ✅ |

## 核心 API

```ts
Xterm.createTerminal({ container, theme, fontSize, fit, autoFit })
term.write(data) / writeln(data) / clear() / reset() / fit() / resize(cols, rows)
term.onData(cb) / onResize(cb) / onKey(cb) / onTitleChange(cb) / onSelectionChange(cb)
term.copySelection() / copyVisible() / copyAll() / getBufferText()
term.selectLine(n) / selectLines(a, b) / hasSelection()
term.paste() / setTheme() / setFontSize() / setOption()
term.connect({ output, input, transformInput, convertEol, ... }) // 通用接线
term.dispose()
```

通用接线的例子（插件本身不认识 Linux / Python）：

```ts
// capacitor-linux
const conn = term.connect({
  output: async (write) => {
    const h = await Linux.addListener('consoleOutput', (ev) => write(ev.data));
    return () => h.remove();
  },
  input: (data) => Linux.write({ data: crlfToLf(data) }),
});

// capacitor-python
term.connect({
  output: (write) => {
    const sub = session.onOutput((ev) => write(ev.data));
    return () => sub.remove();
  },
  input: (data) => session.writeStdin(crlfToLf(data)),
  convertEol: true,
});
```

原生小工具：

```ts
Xterm.getCapabilities()
Xterm.copyToClipboard({ text })
Xterm.readClipboard()
Xterm.keepScreenOn({ enabled })
Xterm.hapticFeedback({ style })
Xterm.openExternal({ url })
```

## 设计要点

1. **终端不走 Capacitor 桥**：`write()` 同步入队，几十万行输出也不会因为跨桥序列化变慢；
2. **原生只补 WebView 做不好的事**：剪贴板/常亮/触感/外部链接；
3. **通用 `connect()`**：只有 output/input 两个回调，Linux、Python、WebSocket 都只是调用方；
4. **版本防护**：xterm/addon-fit 是 peer 依赖；构建期检查版本与公开 API，运行期再检查实例 API；
5. **升级集中在一处**：所有 xterm 用法在 `src/terminal.ts`，升级步骤见 README 第 5 节。

## 必须知道的坑

1. **移动端不好选中文本**：用 `copyVisible()` / `copyAll()` 一键复制（文本来自 xterm 缓冲区，
   自动去掉 ANSI、拼回自动折行）；桌面端仍可鼠标选中 + `copySelection()`；
2. **软键盘会盖住终端**：页面用 `100dvh`/visualViewport 或 `interactive-widget=resizes-content`；
2. **系统键盘没有方向键/功能键**：需要页面提供按键条（本仓库的 Linux 页调 `Linux.sendKey`）；
3. **Web 剪贴板需要用户手势**，自动自检会跳过；
4. **xterm 6 尚未验证**：`check-xterm` 会拒绝 6.x，升级时按 README 走一遍；
5. **iOS 真机未回归**：目前只有 CI 编译 + 静态检查。

## 实测

- Web（headless Chrome）：自检 `ok:true`；
- Android 真机（Redmi K30S / Android 10 / arm64）：自检全通过，原生剪贴板/常亮/触感真实调用；
- `/terminal` 页面：原始 ANSI 着色正常，`exec` 原始输出可显示，busybox `vi` 可编辑保存；
- `/python` 页面：终端视图用 `connect()` 接 `session.onOutput` / `writeStdin`；
- iOS：`npm run verify:ios` 通过，Swift 编译由 GitHub CI 负责。

---

> **验证状态（2026-12-06）**：Android 真机 + Web 通过；iOS 静态检查通过，运行验证待 CI。
