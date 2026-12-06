/**
 * capacitor-xterm 的对外入口。
 *
 * 两套东西，按需用：
 *
 * ```ts
 * import { Xterm } from 'capacitor-xterm';
 *
 * // 1) 终端（纯前端，同步 API）
 * const term = Xterm.createTerminal({ container: '#terminal', theme: 'dark' });
 * term.write('hello\r\n');
 *
 * // 2) 原生小工具（走 Capacitor 桥）
 * await Xterm.copyToClipboard({ text: term.getSelection() });
 * await Xterm.keepScreenOn({ enabled: true });
 * ```
 *
 * 与其它数据源的接线（通用，不认识任何具体插件）：
 * ```ts
 * const conn = term.connect({
 *   output: (write) => subscribeSomewhere((data) => write(data)),
 *   input: (data) => sendSomewhere(data),
 * });
 * ```
 */
import type { XtermPlugin } from './definitions';
import type { XtermCompatibility } from './compat';
import { checkXtermCompatibility } from './compat';
import { XtermNative } from './core';
import type { CreateTerminalOptions } from './terminal';
import {
  disposeAllTerminals,
  getTerminal,
  XtermTerminal,
} from './terminal';

/** 门面：原生方法 + 终端工厂。 */
export interface XtermFramework extends XtermPlugin {
  /** 创建并挂载一个 xterm 终端（同步；容器必须有尺寸）。 */
  createTerminal(options: CreateTerminalOptions): XtermTerminal;
  /** 按 id 找已创建的终端。 */
  getTerminal(id: string): XtermTerminal | undefined;
  /** 销毁所有终端（页面卸载/热重载时用）。 */
  disposeAllTerminals(): void;
  /** 终端类本身（需要 `instanceof` 或自定义子类时用）。 */
  Terminal: typeof XtermTerminal;
  /** 检查打包进来的 xterm/addon 是否与封装兼容（升级 xterm 后做自检）。 */
  checkCompatibility(): XtermCompatibility;
}

export const Xterm: XtermFramework = {
  getCapabilities: () => XtermNative.getCapabilities(),
  copyToClipboard: (options) => XtermNative.copyToClipboard(options),
  readClipboard: () => XtermNative.readClipboard(),
  keepScreenOn: (options) => XtermNative.keepScreenOn(options),
  hapticFeedback: (options) => XtermNative.hapticFeedback(options),
  openExternal: (options) => XtermNative.openExternal(options),

  createTerminal: (options) => XtermTerminal.create(options),
  getTerminal,
  disposeAllTerminals,
  Terminal: XtermTerminal,
  checkCompatibility: checkXtermCompatibility,
};

export type {
  CreateTerminalOptions,
  TerminalSize,
  TerminalChunk,
  TerminalConnectOptions,
  TerminalConnection,
  BufferTextOptions,
  CopyBufferResult,
} from './terminal';
export {
  createTerminal,
  XtermTerminal,
  disposeAllTerminals,
  getTerminal,
  crlfToLf,
  lfToCrlf,
} from './terminal';
export { XTERM_THEMES, resolveTheme } from './themes';
export type { XtermThemeName } from './themes';
export {
  checkXtermCompatibility,
  XTERM_SUPPORTED_RANGE,
  XTERM_ADDON_FIT_SUPPORTED_RANGE,
} from './compat';
export type { XtermCompatibility } from './compat';
export * from './definitions';
