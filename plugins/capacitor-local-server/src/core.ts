import { registerPlugin } from '@capacitor/core';

import type { LocalServerPlugin } from './definitions';

/**
 * LocalServer 单例。
 *
 * Web 端（浏览器里）没有"监听端口"的能力，所有方法都会抛 `UNAVAILABLE`；
 * 纯 JS 工具（`textToBase64` / `createJsRouter` …）在 Web 端仍可正常使用。
 */
const LocalServer = registerPlugin<LocalServerPlugin>('LocalServer', {
  web: () => import('./web').then((m) => new m.LocalServerWeb()),
});

export { LocalServer };
