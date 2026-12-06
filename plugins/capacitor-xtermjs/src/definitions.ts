/**
 * capacitor-xtermjs — 在 Capacitor App 里使用 xterm.js。
 *
 * 分工（很重要）：
 * - **终端本身在 WebView 里跑**：`XtermTerminal` 直接封装 xterm.js，不经过 Capacitor
 *   桥，所以 `write()` 是同步的，几万行输出也不会因为跨桥序列化变慢；
 * - **原生只补 WebView 做不好的事**：剪贴板（WebView 的 `navigator.clipboard` 在
 *   http/file 下经常不可用）、常亮屏（终端长时间跑任务时别锁屏）、触感反馈、
 *   用系统浏览器打开链接。
 *
 * 这两部分都可以单独用：只想要终端就 `createTerminal()`；只用原生能力就看 `Xterm`。
 */

/** 触感反馈强度（Android/iOS 尽量映射到系统对应的 haptic）。 */
export type XtermHapticStyle =
  | 'light'
  | 'medium'
  | 'heavy'
  | 'selection'
  | 'success'
  | 'warning'
  | 'error';

/** 原生侧能力探测结果。 */
export interface XtermCapabilities {
  /** 当前平台。 */
  platform: 'android' | 'ios' | 'web';
  /** 是否有原生实现（web 为 false）。 */
  nativeBridge: boolean;
  /** 能否写系统剪贴板。 */
  clipboard: boolean;
  /** 能否读系统剪贴板（iOS/Android 总是可以；Web 取决于权限/安全上下文）。 */
  readClipboard: boolean;
  /** 能否保持屏幕常亮。 */
  keepScreenOn: boolean;
  /** 能否触发触感反馈。 */
  haptics: boolean;
  /** 能否用系统浏览器打开外部链接。 */
  openExternal: boolean;
}

/** 原生侧暴露的方法（`Xterm` 门面会转发这些）。 */
export interface XtermPlugin {
  /** 探测当前平台支持哪些原生能力。 */
  getCapabilities(): Promise<XtermCapabilities>;

  /** 把文本写进系统剪贴板。 */
  copyToClipboard(options: { text: string }): Promise<{ copied: boolean }>;

  /** 读系统剪贴板（终端里粘贴用）。 */
  readClipboard(): Promise<{ text: string }>;

  /**
   * 保持屏幕常亮（终端长时间跑任务时用）。
   *
   * @returns `enabled:false` 表示平台不支持或请求失败（不影响终端本身）。
   */
  keepScreenOn(options: { enabled: boolean }): Promise<{ enabled: boolean }>;

  /** 触发一次触感反馈（软键盘按键/终端回车）。 */
  hapticFeedback(options?: { style?: XtermHapticStyle }): Promise<void>;

  /** 用系统浏览器打开链接（终端里的 URL）。 */
  openExternal(options: { url: string }): Promise<{ opened: boolean }>;
}
