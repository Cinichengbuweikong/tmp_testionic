import { Terminal } from '@xterm/xterm';
import type { IDisposable, ITerminalOptions, ITheme } from '@xterm/xterm';
import { FitAddon } from '@xterm/addon-fit';
import '@xterm/xterm/css/xterm.css';

import { checkTerminalInstance, checkXtermCompatibility, XTERM_SUPPORTED_RANGE } from './compat';
import { XtermNative } from './core';
import { resolveTheme } from './themes';
import type { XtermThemeName } from './themes';

/** 等宽字体栈：优先用系统里好看的，最后回退到浏览器默认 monospace。 */
const DEFAULT_FONT_FAMILY =
  "'JetBrains Mono', 'Cascadia Code', 'SFMono-Regular', Menlo, Consolas, 'Liberation Mono', monospace";

/** `createTerminal()` 的参数：xterm 原生选项 + 容器/主题/自动 fit 等。 */
export interface CreateTerminalOptions extends Omit<ITerminalOptions, 'theme'> {
  /** 容器：CSS 选择器或元素本身。 */
  container: string | HTMLElement;
  /** 主题名或完整的 xterm `ITheme`。默认 `'dark'`。 */
  theme?: XtermThemeName | ITheme;
  /** 创建后立即 fit 一次（默认 true）。 */
  fit?: boolean;
  /** 容器尺寸变化时自动 fit（默认 true）。 */
  autoFit?: boolean;
  /** 创建后聚焦（默认 false；移动端会自动弹出软键盘，需要谨慎）。 */
  focus?: boolean;
  /** 创建后立即订阅 `onData`（等价于手动调用）。 */
  onData?: (data: string) => void;
}

/** 终端尺寸。 */
export interface TerminalSize {
  cols: number;
  rows: number;
}

/** `getBufferText()` / `copyBuffer()` 的选项。 */
export interface BufferTextOptions {
  /**
   * 是否包含 scrollback（滚动历史），默认 true。
   * false = 只取当前可见区域（复制前可以先 `scrollToBottom()` / 滚动到目标位置）。
   */
  includeScrollback?: boolean;
  /** 每行去掉行尾空白，默认 true。 */
  trimRight?: boolean;
  /** 去掉结尾的空行，默认 true。 */
  trimEnd?: boolean;
  /** 只取最后 N 行（在 includeScrollback 过滤之后），用于"复制最近 N 行"。 */
  maxLines?: number;
}

/** `copyBuffer()` / `copyVisible()` / `copyAll()` 的返回。 */
export interface CopyBufferResult {
  /** 是否确认写入剪贴板；空内容或剪贴板失败为 false。 */
  copied: boolean;
  /** 尝试复制的文本字符数（空内容为 0）。 */
  length: number;
}

/** 终端里的数据块：文本或 UTF-8 字节（xterm 两者都接受）。 */
export type TerminalChunk = string | Uint8Array;

/**
 * `connect()` 的选项：**通用**的双向/单向接线，不包含任何具体插件的知识。
 *
 * 任何能提供"订阅输出 + 接收输入"的东西都可以接：capacitor-linux 的
 * `consoleOutput`、capacitor-python 的 `session.onOutput`、WebSocket、
 * EventSource、`ReadableStream`……
 */
export interface TerminalConnectOptions {
  /**
   * 终端输入的去处（用户在终端里打字/粘贴时调用）。
   * 返回 Promise 时，reject 会走 `onInputError`。
   */
  input?: (data: string) => void | Promise<unknown>;
  /**
   * 输出来源：插件提供一个 `write`，把数据写进终端；返回一个取消订阅函数
   * （可以是 Promise）。
   */
  output?: (
    write: (data: TerminalChunk) => void,
  ) =>
    | void
    | (() => void | Promise<void>)
    | Promise<void | (() => void | Promise<void>)>;
  /** 发往 `input` 之前转换（例如 CRLF → LF）。 */
  transformInput?: (data: string) => string;
  /** 写入终端之前转换（例如 LF → CRLF）。 */
  transformOutput?: (data: TerminalChunk) => TerminalChunk;
  /** 设置 `convertEol`；不传则保持不变。 */
  convertEol?: boolean;
  /** 接线完成后聚焦终端，默认 false。 */
  focus?: boolean;
  /** `input` 抛错 / reject 时的回调；默认 `console.warn`。 */
  onInputError?: (error: unknown) => void;
}

/** `connect()` 的返回：`ready` 在输出订阅建立后 resolve；`detach()` 双向解绑。 */
export interface TerminalConnection {
  readonly ready: Promise<void>;
  detach(): Promise<void>;
}

let nextTerminalId = 1;
const terminals = new Map<string, XtermTerminal>();

function resolveContainer(container: string | HTMLElement): HTMLElement {
  if (typeof container === 'string') {
    const el = document.querySelector(container);
    if (!el) {
      throw new Error(`[capacitor-xterm] 找不到容器 "${container}"`);
    }
    return el as HTMLElement;
  }
  if (!container) {
    throw new Error('[capacitor-xterm] 缺少 container');
  }
  return container;
}

/**
 * 一个挂载好的 xterm 终端。
 *
 * ```ts
 * import { Xterm } from 'capacitor-xterm';
 *
 * const term = Xterm.createTerminal({ container: '#terminal', theme: 'dark' });
 * term.write('hello\r\n');
 * term.onData((data) => console.log('typed', data));
 * // 用完：
 * term.dispose();
 * ```
 *
 * 所有方法都是**同步**的（除了剪贴板/挂载数据源），因为终端直接在 WebView 里渲染，
 * 不需要经过 Capacitor 桥。
 */
export class XtermTerminal {
  /** 自动分配的唯一 id（`getTerminal()` / 调试用）。 */
  readonly id: string;
  /** 底层 xterm 实例（需要 addon/高级 API 时用）。 */
  readonly term: Terminal;
  /** 挂载的容器元素。 */
  readonly container: HTMLElement;

  private readonly fitAddon: FitAddon | null;
  private readonly autoFit: boolean;
  private resizeObserver: ResizeObserver | null = null;
  private fitTimer: ReturnType<typeof setTimeout> | null = null;
  private windowResizeHandler: (() => void) | null = null;
  private disposed = false;

  private constructor(
    id: string,
    term: Terminal,
    container: HTMLElement,
    fitAddon: FitAddon | null,
    autoFit: boolean,
  ) {
    this.id = id;
    this.term = term;
    this.container = container;
    this.fitAddon = fitAddon;
    this.autoFit = autoFit;
  }

  /** 创建并挂载一个终端。容器必须已经有尺寸（CSS 里给它 `height`/`flex:1`）。 */
  static create(options: CreateTerminalOptions): XtermTerminal {
    const compat = checkXtermCompatibility();
    if (!compat.terminal) {
      throw new Error(
        `[capacitor-xterm] 当前 xterm.js 与封装不兼容（支持范围 ${XTERM_SUPPORTED_RANGE}），`
          + `缺少：${compat.missing.join(', ')}。请查看 README「升级 xterm.js」。`,
      );
    }

    const container = resolveContainer(options.container);
    const {
      container: _container,
      theme,
      fit = true,
      autoFit = true,
      focus = false,
      onData,
      ...terminalOptions
    } = options;

    const term = new Terminal({
      convertEol: false,
      cursorBlink: true,
      scrollback: 5000,
      fontFamily: DEFAULT_FONT_FAMILY,
      fontSize: 13,
      lineHeight: 1.2,
      ...terminalOptions,
      theme: resolveTheme(theme),
    });

    const missingInstance = checkTerminalInstance(term);
    if (missingInstance.length) {
      try {
        term.dispose();
      } catch {
        /* ignore */
      }
      throw new Error(
        `[capacitor-xterm] 当前 xterm.js 与封装不兼容（支持范围 ${XTERM_SUPPORTED_RANGE}），`
          + `实例缺少：${missingInstance.join(', ')}。请查看 README「升级 xterm.js」。`,
      );
    }

    term.open(container);
    // FitAddon 只是便利功能：加载失败不阻止终端工作（`fit()` 会退化为 no-op）。
    let fitAddon: FitAddon | null = null;
    if (compat.fitAddon) {
      try {
        fitAddon = new FitAddon();
        term.loadAddon(fitAddon);
      } catch (err) {
        console.warn('[capacitor-xterm] FitAddon 加载失败，自动 fit 已禁用:', err);
        fitAddon = null;
      }
    }

    const terminal = new XtermTerminal(
      `xterm-${nextTerminalId++}`,
      term,
      container,
      fitAddon,
      autoFit,
    );
    terminals.set(terminal.id, terminal);

    if (onData) {
      term.onData((data) => onData(data));
    }

    // 容器刚插入 DOM 时可能还没有尺寸：等一帧再 fit。
    if (fit) {
      if (typeof requestAnimationFrame === 'function') {
        requestAnimationFrame(() => terminal.fit());
      } else {
        terminal.fit();
      }
    }
    if (autoFit) {
      terminal.observeResize();
    }
    if (focus) {
      term.focus();
    }
    return terminal;
  }

  /** 按容器大小自适应列/行。容器不可见（0 尺寸）时原样返回。 */
  fit(): TerminalSize {
    if (this.disposed) {
      return this.getSize();
    }
    const width = this.container.clientWidth;
    const height = this.container.clientHeight;
    if (width <= 0 || height <= 0) {
      return this.getSize();
    }
    if (!this.fitAddon) {
      return this.getSize();
    }
    try {
      this.fitAddon.fit();
    } catch (err) {
      console.warn('[capacitor-xterm] fit failed:', err);
    }
    return this.getSize();
  }

  /** 手动设置列/行（会覆盖 fit 的结果）。 */
  resize(cols: number, rows: number): void {
    if (this.disposed) return;
    this.term.resize(Math.max(2, Math.floor(cols)), Math.max(1, Math.floor(rows)));
  }

  getSize(): TerminalSize {
    if (this.disposed) return { cols: 0, rows: 0 };
    return { cols: this.term.cols, rows: this.term.rows };
  }

  /** 写入数据（字符串或 UTF-8 字节）。同步入队，xterm 自己渲染。 */
  write(data: string | Uint8Array): void {
    if (this.disposed) return;
    this.term.write(data);
  }

  /** 写入一行（自动补 `\r\n`）。 */
  writeln(data?: string): void {
    if (this.disposed) return;
    this.term.writeln(data ?? '');
  }

  clear(): void {
    if (this.disposed) return;
    this.term.clear();
  }

  reset(): void {
    if (this.disposed) return;
    this.term.reset();
  }

  focus(): void {
    if (this.disposed) return;
    this.term.focus();
  }

  blur(): void {
    if (this.disposed) return;
    this.term.blur();
  }

  selectAll(): void {
    if (this.disposed) return;
    this.term.selectAll();
  }

  clearSelection(): void {
    if (this.disposed) return;
    this.term.clearSelection();
  }

  getSelection(): string {
    if (this.disposed) return '';
    return this.term.getSelection();
  }

  scrollToBottom(): void {
    if (this.disposed) return;
    this.term.scrollToBottom();
  }

  scrollToTop(): void {
    if (this.disposed) return;
    this.term.scrollToTop();
  }

  setTheme(theme: XtermThemeName | ITheme): void {
    if (this.disposed) return;
    this.term.options.theme = resolveTheme(theme);
  }

  setFontSize(size: number): void {
    if (this.disposed) return;
    this.term.options.fontSize = size;
    this.fit();
  }

  /**
   * 直接改任意 xterm 选项（升级 xterm 后新增的选项不必等封装加方法）。
   *
   * ```ts
   * term.setOption('smoothScrollDuration', 120);
   * term.setOption('theme', XTERM_THEMES.light);
   * ```
   */
  setOption<K extends keyof ITerminalOptions>(key: K, value: ITerminalOptions[K]): void {
    if (this.disposed) return;
    (this.term.options as Record<string, unknown>)[key as string] = value;
    if (key === 'fontSize' || key === 'fontFamily' || key === 'lineHeight' || key === 'letterSpacing') {
      this.fit();
    }
  }

  setScrollback(lines: number): void {
    if (this.disposed) return;
    this.term.options.scrollback = Math.max(0, Math.floor(lines));
  }

  /** 缓冲区总行数（含 scrollback 与屏幕行）。 */
  getBufferLineCount(): number {
    return this.disposed ? 0 : this.term.buffer.active.length;
  }

  /**
   * 读取终端缓冲区里的纯文本（xterm 已经解析过 ANSI，所以不会有控制字符）。
   *
   * 这是"复制输出"最可靠的方式：不依赖鼠标/触摸选中，移动端也能一键复制。
   * 连续换行的逻辑行会自动拼回一行（`line.isWrapped`），不会把一条命令从中间断开。
   *
   * ```ts
   * term.getBufferText();                                  // 全部（含 scrollback）
   * term.getBufferText({ includeScrollback: false });      // 当前可见区域
   * term.getBufferText({ maxLines: 50 });                  // 最后 50 行
   * ```
   */
  getBufferText(options: BufferTextOptions = {}): string {
    if (this.disposed) {
      return '';
    }
    const buffer = this.term.buffer.active;
    const total = buffer.length;
    if (!total) {
      return '';
    }
    const visibleRows = this.term.rows;
    const onlyVisible = options.includeScrollback === false;
    let start = onlyVisible ? buffer.viewportY : 0;
    // 只复制可见区域时，结束行是**视口底部**，不是缓冲区最后一行
    // （滚回历史时缓冲区末尾是屏幕下方的行，不能多复制）。
    let end = onlyVisible
      ? Math.min(total - 1, buffer.viewportY + visibleRows - 1)
      : total - 1;
    if (typeof options.maxLines === 'number' && options.maxLines > 0) {
      start = Math.max(start, end - Math.floor(options.maxLines) + 1);
    }
    if (start < 0) start = 0;
    if (end < start) {
      return '';
    }

    const lines: string[] = [];
    for (let i = start; i <= end; i += 1) {
      const line = buffer.getLine(i);
      if (!line) continue;
      const text = line.translateToString(options.trimRight !== false);
      if (line.isWrapped && lines.length) {
        // 逻辑行被终端宽度折成多行：拼回去，避免复制出的命令/路径中间多出 \n。
        lines[lines.length - 1] += text;
      } else {
        lines.push(text);
      }
    }
    if (options.trimEnd !== false) {
      while (lines.length && !lines[lines.length - 1].trim()) {
        lines.pop();
      }
    }
    return lines.join('\n');
  }

  /** 当前是否有选中的文本。 */
  hasSelection(): boolean {
    return !this.disposed && this.term.hasSelection();
  }

  /**
   * 按行选中（0-based 缓冲区行号，含 scrollback）。
   *
   * 移动端可以做一个"点行号复制"的 UI，或者先 `selectLines()` 再 `copySelection()`。
   */
  selectLines(start: number, end: number = start): void {
    if (this.disposed) return;
    const max = this.term.buffer.active.length - 1;
    const from = Math.max(0, Math.min(max, Math.floor(start)));
    const to = Math.max(from, Math.min(max, Math.floor(end)));
    this.term.selectLines(from, to);
  }

  /** 选中单行（`selectLines(line)` 的简写）。 */
  selectLine(line: number): void {
    this.selectLines(line, line);
  }

  /** 用户输入（键盘/粘贴）。返回的 dispose 用来取消订阅。 */
  onData(listener: (data: string) => void): () => void {
    if (this.disposed) return () => {};
    const disposable = this.term.onData(listener);
    return () => disposable.dispose();
  }

  /** 终端尺寸变化（fit 或 `resize()` 触发）。 */
  onResize(listener: (size: TerminalSize) => void): () => void {
    if (this.disposed) return () => {};
    const disposable = this.term.onResize(({ cols, rows }) => listener({ cols, rows }));
    return () => disposable.dispose();
  }

  /** 按键事件（可以拦截/自定义，例如把 F1 转成 Linux 的 `sendKey`）。 */
  onKey(listener: (event: KeyboardEvent) => void): () => void {
    if (this.disposed) return () => {};
    const disposable = this.term.onKey(({ domEvent }) => listener(domEvent));
    return () => disposable.dispose();
  }

  /** 标题变化（`ESC ] 0;title BEL`）。 */
  onTitleChange(listener: (title: string) => void): () => void {
    if (this.disposed) return () => {};
    const disposable = this.term.onTitleChange(listener);
    return () => disposable.dispose();
  }

  /** 选中文本变化。 */
  onSelectionChange(listener: () => void): () => void {
    if (this.disposed) return () => {};
    const disposable = this.term.onSelectionChange(listener);
    return () => disposable.dispose();
  }

  /**
   * 把当前选中内容复制到系统剪贴板（Android/iOS 用原生剪贴板，Web 用浏览器 API）。
   *
   * @returns 实际复制的文本（没有选中时为空串）。
   */
  async copySelection(): Promise<string> {
    if (this.disposed) return '';
    const text = this.term.getSelection();
    if (!text) {
      return '';
    }
    await XtermNative.copyToClipboard({ text });
    return text;
  }

  /**
   * 复制终端缓冲区（默认全部，含 scrollback）。
   *
   * 不依赖选中操作，移动端也能一键复制；文本来自 xterm 缓冲区，**不含 ANSI 控制字符**。
   *
   * ```ts
   * await term.copyBuffer();                                 // 全部
   * await term.copyBuffer({ includeScrollback: false });     // 当前可见
   * await term.copyBuffer({ maxLines: 100 });                // 最后 100 行
   * ```
   */
  async copyBuffer(options: BufferTextOptions = {}): Promise<CopyBufferResult> {
    const text = this.getBufferText(options);
    if (!text) {
      return { copied: false, length: 0 };
    }
    const result = await XtermNative.copyToClipboard({ text });
    return { copied: !!result.copied, length: text.length };
  }

  /** 复制当前可见区域（`copyBuffer({ includeScrollback: false })` 的简写）。 */
  copyVisible(options: Omit<BufferTextOptions, 'includeScrollback'> = {}): Promise<CopyBufferResult> {
    return this.copyBuffer({ ...options, includeScrollback: false });
  }

  /** 复制全部缓冲区（含 scrollback；`copyBuffer()` 的简写）。 */
  copyAll(options: Omit<BufferTextOptions, 'includeScrollback'> = {}): Promise<CopyBufferResult> {
    return this.copyBuffer({ ...options, includeScrollback: true });
  }

  /**
   * 从系统剪贴板读文本并粘贴进终端（会触发 `onData`，和用户按 Ctrl-V 一致）。
   *
   * @returns 实际粘贴的文本。
   */
  async paste(): Promise<string> {
    if (this.disposed) return '';
    const { text } = await XtermNative.readClipboard();
    if (text) {
      this.term.paste(text);
    }
    return text;
  }

  /**
   * 通用接线：把一个"输出来源"接到终端上，并把终端输入送到"输入去处"。
   *
   * 这是插件里**唯一**的对接 API —— 它不知道 Linux/Python/WebSocket 的存在，
   * 只认两个回调，所以任何数据源都能用：
   *
   * ```ts
   * // capacitor-linux
   * const conn = term.connect({
   *   output: async (write) => {
   *     const h = await Linux.addListener('consoleOutput', (ev) => write(ev.data));
   *     return () => h.remove();
   *   },
   *   input: (data) => Linux.write({ data: crlfToLf(data) }),
   * });
   * await conn.ready;
   *
   * // capacitor-python 会话
   * const conn2 = term.connect({
   *   output: (write) => {
   *     const sub = session.onOutput((ev) => write(ev.data));
   *     return () => sub.remove();
   *   },
   *   input: (data) => session.writeStdin(crlfToLf(data)),
   *   convertEol: true,
   * });
   *
   * // 只读（例如 WebSocket 日志、ReadableStream）
   * term.connect({ output: (write) => { ws.onmessage = (e) => write(e.data); } });
   * ```
   *
   * @returns `{ ready, detach }`；`ready` 在输出订阅建立后 resolve。
   */
  connect(options: TerminalConnectOptions = {}): TerminalConnection {
    if (options.convertEol !== undefined) {
      this.term.options.convertEol = options.convertEol;
    }

    let disposed = false;
    let finished = false;
    let unsubscribe: (() => void | Promise<void>) | null = null;
    let inputDisposable: IDisposable | null = null;

    const ready = (async () => {
      if (options.output) {
        const result = await options.output((data) => {
          if (disposed || this.disposed) {
            return;
          }
          this.write(options.transformOutput ? options.transformOutput(data) : data);
        });
        if (typeof result === 'function') {
          unsubscribe = result;
        }
      }
      if (disposed || this.disposed) {
        return;
      }
      if (options.input) {
        const sink = options.input;
        inputDisposable = this.term.onData((data) => {
          const payload = options.transformInput ? options.transformInput(data) : data;
          try {
            const result = sink(payload);
            if (result && typeof (result as Promise<unknown>).catch === 'function') {
              (result as Promise<unknown>).catch((err) => {
                this.reportInputError(err, options.onInputError);
              });
            }
          } catch (err) {
            this.reportInputError(err, options.onInputError);
          }
        });
      }
      if (options.focus) {
        this.focus();
      }
    })();

    const detach = async () => {
      if (finished) {
        return;
      }
      finished = true;
      disposed = true;
      try {
        await ready;
      } catch {
        /* ready 失败时仍然清理已经建立的部分 */
      }
      inputDisposable?.dispose();
      inputDisposable = null;
      const remove = unsubscribe;
      unsubscribe = null;
      if (remove) {
        try {
          await remove();
        } catch {
          /* ignore */
        }
      }
    };

    return { ready, detach };
  }

  /** 销毁终端、移除 DOM（之后所有方法都会变成 no-op）。 */
  dispose(): void {
    if (this.disposed) {
      return;
    }
    this.disposed = true;
    if (this.fitTimer !== null) {
      clearTimeout(this.fitTimer);
      this.fitTimer = null;
    }
    if (this.resizeObserver) {
      this.resizeObserver.disconnect();
      this.resizeObserver = null;
    }
    if (this.windowResizeHandler) {
      window.removeEventListener('resize', this.windowResizeHandler);
      window.visualViewport?.removeEventListener('resize', this.windowResizeHandler);
      this.windowResizeHandler = null;
    }
    try {
      this.term.dispose();
    } catch {
      /* ignore */
    }
    terminals.delete(this.id);
  }

  /** 已销毁后不应再收到事件。 */
  get isDisposed(): boolean {
    return this.disposed;
  }

  private observeResize(): void {
    if (typeof ResizeObserver === 'function') {
      this.resizeObserver = new ResizeObserver(() => this.scheduleFit());
      this.resizeObserver.observe(this.container);
    }
    if (typeof window !== 'undefined') {
      this.windowResizeHandler = () => this.scheduleFit();
      window.addEventListener('resize', this.windowResizeHandler);
      // 移动端软键盘弹出/收起时 visualViewport 变化，但容器尺寸可能滞后。
      window.visualViewport?.addEventListener('resize', this.windowResizeHandler);
    }
  }

  private reportInputError(error: unknown, handler?: (error: unknown) => void): void {
    if (handler) {
      try {
        handler(error);
      } catch (err) {
        console.error('[capacitor-xterm] onInputError threw:', err);
      }
      return;
    }
    console.warn('[capacitor-xterm] input write failed:', error);
  }

  private scheduleFit(): void {
    if (this.disposed || !this.autoFit) {
      return;
    }
    if (this.fitTimer !== null) {
      clearTimeout(this.fitTimer);
    }
    this.fitTimer = setTimeout(() => {
      this.fitTimer = null;
      this.fit();
    }, 60);
  }
}

/** 把 CRLF / 单独的 CR 统一成 LF（终端输入常用）。 */
export function crlfToLf(data: string): string {
  return data.replace(/\r\n/g, '\n').replace(/\r/g, '\n');
}

/** 把 CRLF / 单独的 LF 统一成 CRLF（需要 CRLF 的输出源可用）。 */
export function lfToCrlf(data: string): string {
  return data.replace(/\r\n/g, '\n').replace(/\n/g, '\r\n');
}

/**
 * 创建一个终端（`Xterm.createTerminal()` 的底层实现）。
 *
 * @see XtermTerminal.create
 */
export function createTerminal(options: CreateTerminalOptions): XtermTerminal {
  return XtermTerminal.create(options);
}

/** 按 id 找终端。 */
export function getTerminal(id: string): XtermTerminal | undefined {
  return terminals.get(id);
}

/** 销毁所有通过本模块创建的终端（页面卸载/热重载时用）。 */
export function disposeAllTerminals(): void {
  for (const terminal of Array.from(terminals.values())) {
    terminal.dispose();
  }
  terminals.clear();
}
