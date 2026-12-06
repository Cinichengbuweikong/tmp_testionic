/**
 * capacitor-linux 的 JS 入口。
 *
 * 原生（Android QEMU / iOS iSH）只负责搬运客户机输出，**不过滤任何控制字符**：
 *
 * - `consoleOutput` 事件的 `data` 是原始终端文本（含 `ESC[31m`、`ESC[2J`、`\r` 等），
 *   可以直接交给 xterm.js；
 * - `exec()` 的 `stdout` / `stderr` 同样保留原始序列。
 *
 * 需要纯文本时，用独立子路径里的工具函数（不会把过滤器打进主入口）：
 *
 * ```ts
 * import { Linux } from 'capacitor-linux';
 * import { ansiStrip, AnsiStreamFilter } from 'capacitor-linux/utils';
 *
 * // 一次性：适合 exec() 的完整输出
 * const out = await Linux.exec({ command: 'printf "\033[31mred\033[0m\n"' });
 * console.log(ansiStrip(out.stdout)); // 'red'
 *
 * // 流式：适合 consoleOutput（跨 chunk 的序列不会漏半截）
 * const filter = new AnsiStreamFilter();
 * await Linux.addListener('consoleOutput', (ev) => {
 *   appendPlainText(filter.feed(ev.data));
 * });
 * ```
 *
 * Web 平台由 `web.ts` 明确报告不支持。
 */
import { registerPlugin } from '@capacitor/core';

import type { LinuxPlugin } from './definitions';

/** 插件对象（事件、方法都直接走 Capacitor 桥；原生返回原始字节）。 */
export const Linux = registerPlugin<LinuxPlugin>('Linux', {
  web: () => import('./web').then((m) => new m.LinuxWeb()),
});

export * from './definitions';
export * from './keys';
