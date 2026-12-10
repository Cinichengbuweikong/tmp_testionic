import { registerPlugin } from '@capacitor/core';

import type { AutomationPlugin } from './definitions';

/** 注册 Automation 插件；iOS/Web 会返回 UNSUPPORTED_PLATFORM。 */
export const Automation = registerPlugin<AutomationPlugin>('Automation', {
  web: () => import('./web').then((m) => new m.AutomationWeb()),
});

export * from './definitions';
