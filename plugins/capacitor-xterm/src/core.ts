/**
 * 原生门面的统一入口。
 *
 * `XtermPlugin` 的方法都走 Capacitor 桥（Android/iOS 有原生实现，Web 走 `web.ts`）。
 * 终端本身（`terminal.ts`）不经过这里，避免高频 `write()` 走桥。
 */
import { registerPlugin } from '@capacitor/core';

import type { XtermPlugin } from './definitions';

/** 原生插件的 proxy（不直接导出给用户，避免绕过下面的门面）。 */
const native = registerPlugin<XtermPlugin>('Xterm', {
  web: () => import('./web').then((m) => new m.XtermWeb()),
});

/** `Xterm` 门面会转发这些方法；显式转发让类型/文档都稳定。 */
export const XtermNative: XtermPlugin = {
  getCapabilities: () => native.getCapabilities(),
  copyToClipboard: (options) => native.copyToClipboard(options),
  readClipboard: () => native.readClipboard(),
  keepScreenOn: (options) => native.keepScreenOn(options),
  hapticFeedback: (options) => native.hapticFeedback(options),
  openExternal: (options) => native.openExternal(options),
};
