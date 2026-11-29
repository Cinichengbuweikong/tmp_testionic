import { registerPlugin } from '@capacitor/core';

import type { LinuxPlugin } from './definitions';

/**
 * 门面：Android 走原生 QEMU 虚拟机；Web 走 web 实现（明确告知不支持并给出原因）；
 * iOS 由 Swift 侧返回 `UNSUPPORTED_PLATFORM`（见 README「iOS 路线」）。
 */
const Linux = registerPlugin<LinuxPlugin>('Linux', {
  web: () => import('./web').then((m) => new m.LinuxWeb()),
});

export * from './definitions';
export * from './keys';
export { Linux };


/**
 * 纯 JS 的 ANSI 控制字符剥离（与原生 nsiStrip 同一套规则）。
 * 用于自己处理 nsiStrip:false 的原始字节，或处理别的来源的文本。
 */
export function stripAnsi(input: string): string {
  if (!input) return input;
  let out = '';
  let i = 0;
  while (i < input.length) {
    const c = input[i];
    if (c === '\u001b') {
      const next = input[i + 1];
      if (next === '[') {
        i += 2;
        while (i < input.length) {
          const code = input.charCodeAt(i);
          i += 1;
          if (code >= 0x40 && code <= 0x7e) break;
        }
        continue;
      }
      if (next === ']') {
        i += 2;
        while (i < input.length) {
          const ch = input[i];
          if (ch === '\u0007') { i += 1; break; }
          if (ch === '\u001b' && input[i + 1] === '\\') { i += 2; break; }
          i += 1;
        }
        continue;
      }
      i += 2;
      continue;
    }
    if (c === '\r' || c === '\u0007') { i += 1; continue; }
    if (c === '\b') { out = out.slice(0, -1); i += 1; continue; }
    out += c;
    i += 1;
  }
  return out;
}
