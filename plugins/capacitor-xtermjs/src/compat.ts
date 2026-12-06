/**
 * xterm.js 兼容性护栏（为"以后升级 xterm 版本"准备）。
 *
 * 为什么要这一层：
 * - xterm.js 的大版本升级会动 API（5 → 6 已经换过内部渲染/尺寸相关实现）；
 * - 我们的封装只依赖它**公开且稳定**的 API，但"稳定"需要每次升级时被验证一次，
 *   而不是等用户点开终端才发现白屏；
 * - 静态检查（`scripts/check-xterm.mjs`）负责构建时拦人，这里的运行时检查负责
 *   在 WebView 里加载到不兼容的 dist 时给出可读的错误，而不是 `undefined is not a function`。
 *
 * **升级步骤见 README「升级 xterm.js」**：改 `package.json` → 跑 `npm run check:xterm`
 * → 改这里/`package.json` 的版本范围 → 跑终端自检页 → 更新文档。
 */
import { Terminal } from '@xterm/xterm';
import { FitAddon } from '@xterm/addon-fit';

/** 封装实际调用的 xterm 公开 API（`Terminal` 原型方法，未实例化也能检查）。 */
const REQUIRED_TERMINAL_METHODS = [
  'open',
  'write',
  'writeln',
  'clear',
  'reset',
  'focus',
  'blur',
  'resize',
  'dispose',
  'loadAddon',
  'paste',
  'selectAll',
  'clearSelection',
  'getSelection',
  'scrollToBottom',
  'scrollToTop',
] as const;

/**
 * 事件 API：xterm 5/6 里它们是**实例属性**（`onData: IEvent<string>`），
 * 不在原型上，所以只能在构造出实例后检查。
 */
const REQUIRED_TERMINAL_EVENTS = [
  'onData',
  'onResize',
  'onKey',
  'onTitleChange',
  'onSelectionChange',
] as const;

/** 这个封装验证过/支持的版本范围（升级时与 `package.json`、`scripts/check-xterm.mjs` 同步改）。 */
export const XTERM_SUPPORTED_RANGE = '>=5.5.0 <6.0.0';
/** FitAddon 与 xterm 5.x 配套的范围。 */
export const XTERM_ADDON_FIT_SUPPORTED_RANGE = '>=0.10.0 <0.11.0';

/** 运行时兼容性检查结果。 */
export interface XtermCompatibility {
  /** 没有任何缺失 = 可以正常创建终端。 */
  ok: boolean;
  /** `@xterm/xterm` 的核心构造器/方法是否齐全。 */
  terminal: boolean;
  /** `@xterm/addon-fit` 是否可用（不可用时终端仍能用，只是不能自动 fit）。 */
  fitAddon: boolean;
  /** 缺失的 API（便于直接贴到 issue/日志里）。 */
  missing: string[];
  /** 当前封装支持的版本范围（版本号本身 xterm 不导出，只能给范围）。 */
  supported: {
    xterm: string;
    addonFit: string;
  };
}

/**
 * 检查当前打包进来的 xterm/addon 是否具备封装需要的 API。
 *
 * 在 `createTerminal()` 里会自动调用；也可以手动调用来做启动自检。
 */
export function checkXtermCompatibility(): XtermCompatibility {
  const missing: string[] = [];
  let terminal = false;
  let fitAddon = false;

  try {
    const proto = (Terminal as unknown as { prototype?: Record<string, unknown> }).prototype;
    terminal = typeof Terminal === 'function' && !!proto;
    if (!terminal) {
      missing.push('Terminal');
    } else if (proto) {
      for (const name of REQUIRED_TERMINAL_METHODS) {
        if (typeof proto[name] !== 'function') {
          missing.push(`Terminal.${name}`);
        }
      }
    }
  } catch {
    missing.push('Terminal（导入失败）');
  }

  try {
    const proto = (FitAddon as unknown as { prototype?: Record<string, unknown> }).prototype;
    fitAddon = typeof FitAddon === 'function' && typeof proto?.fit === 'function';
    if (!fitAddon) {
      missing.push('FitAddon.fit');
    }
  } catch {
    missing.push('FitAddon（导入失败）');
  }

  return {
    ok: missing.length === 0,
    terminal,
    fitAddon,
    missing,
    supported: {
      xterm: XTERM_SUPPORTED_RANGE,
      addonFit: XTERM_ADDON_FIT_SUPPORTED_RANGE,
    },
  };
}

/**
 * 实例级检查（事件/选项）：在 `new Terminal()` 之后调用。
 *
 * @returns 缺失的成员；空数组表示实例 API 齐全。
 */
export function checkTerminalInstance(term: Terminal): string[] {
  const missing: string[] = [];
  const record = term as unknown as Record<string, unknown>;
  for (const name of REQUIRED_TERMINAL_EVENTS) {
    if (typeof record[name] !== 'function') {
      missing.push(`Terminal.${name}`);
    }
  }
  const options = record.options;
  if (!options || typeof options !== 'object') {
    missing.push('Terminal.options');
  }
  if (typeof record.dispose !== 'function') {
    missing.push('Terminal.dispose');
  }
  return missing;
}
