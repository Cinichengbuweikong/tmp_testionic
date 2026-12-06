import { WebPlugin } from '@capacitor/core';

import type {
  XtermCapabilities,
  XtermHapticStyle,
  XtermPlugin,
} from './definitions';

/**
 * Web 实现：用浏览器 API 尽量模拟原生能力。
 *
 * - 剪贴板：`navigator.clipboard`（需要安全上下文 + 权限），失败时退回
 *   `document.execCommand('copy')`（老 WebView 仍然管用）；
 * - 常亮屏：Screen Wake Lock API（需要页面可见；不支持时如实返回 false）；
 * - 触感：`navigator.vibrate`（桌面浏览器基本没有）；
 * - 打开链接：`window.open`。
 *
 * 注意：**终端渲染不依赖这个类**，它只负责原生小工具。
 */
export class XtermWeb extends WebPlugin implements XtermPlugin {
  private wakeLock: { release: () => Promise<void> } | null = null;

  async getCapabilities(): Promise<XtermCapabilities> {
    const nav = typeof navigator === 'undefined' ? undefined : navigator;
    return {
      platform: 'web',
      nativeBridge: false,
      clipboard: !!nav && typeof nav.clipboard?.writeText === 'function',
      readClipboard: !!nav && typeof nav.clipboard?.readText === 'function',
      keepScreenOn: !!nav && 'wakeLock' in nav,
      haptics: !!nav && typeof (nav as Navigator & { vibrate?: unknown }).vibrate === 'function',
      openExternal: typeof window !== 'undefined',
    };
  }

  async copyToClipboard(options: { text: string }): Promise<{ copied: boolean }> {
    const text = options?.text ?? '';
    try {
      if (navigator.clipboard?.writeText) {
        await navigator.clipboard.writeText(text);
        return { copied: true };
      }
    } catch {
      // 权限/焦点问题：继续尝试老办法
    }
    return { copied: this.legacyCopy(text) };
  }

  async readClipboard(): Promise<{ text: string }> {
    if (!navigator.clipboard?.readText) {
      throw this.error('CLIPBOARD_UNAVAILABLE', '当前 WebView 不支持读取剪贴板');
    }
    try {
      return { text: await navigator.clipboard.readText() };
    } catch (err) {
      throw this.error('CLIPBOARD_READ_FAILED', `读取剪贴板失败：${String(err)}`);
    }
  }

  async keepScreenOn(options: { enabled: boolean }): Promise<{ enabled: boolean }> {
    if (!options?.enabled) {
      await this.releaseWakeLock();
      return { enabled: false };
    }
    const wakeLock = (navigator as Navigator & {
      wakeLock?: { request: (type: 'screen') => Promise<{ release: () => Promise<void> }> };
    }).wakeLock;
    if (!wakeLock?.request) {
      return { enabled: false };
    }
    try {
      await this.releaseWakeLock();
      this.wakeLock = await wakeLock.request('screen');
      return { enabled: true };
    } catch {
      return { enabled: false };
    }
  }

  async hapticFeedback(options?: { style?: XtermHapticStyle }): Promise<void> {
    const vibrate = (navigator as Navigator & { vibrate?: (pattern: number | number[]) => boolean })
      .vibrate;
    if (!vibrate) {
      return;
    }
    const style = options?.style ?? 'light';
    vibrate.call(navigator, [style === 'heavy' ? 18 : style === 'medium' ? 10 : 6]);
  }

  async openExternal(options: { url: string }): Promise<{ opened: boolean }> {
    const url = options?.url ?? '';
    if (!this.isSafeUrl(url)) {
      throw this.error('INVALID_URL', `不是可打开的 http(s)/mailto 链接：${url}`);
    }
    const opened = window.open(url, '_blank', 'noopener,noreferrer');
    return { opened: !!opened };
  }

  private legacyCopy(text: string): boolean {
    let area: HTMLTextAreaElement | null = null;
    try {
      area = document.createElement('textarea');
      area.value = text;
      area.setAttribute('readonly', 'true');
      area.style.position = 'fixed';
      area.style.top = '-1000px';
      area.style.opacity = '0';
      document.body.appendChild(area);
      area.select();
      return document.execCommand('copy');
    } catch {
      return false;
    } finally {
      // 无论成功/失败/异常都别把临时 textarea 留在 DOM 里
      area?.remove();
    }
  }

  private async releaseWakeLock(): Promise<void> {
    const lock = this.wakeLock;
    this.wakeLock = null;
    if (!lock) return;
    try {
      await lock.release();
    } catch {
      /* ignore */
    }
  }

  private isSafeUrl(url: string): boolean {
    return /^(https?:|mailto:)/i.test(url);
  }

  private error(code: string, message: string): Error {
    const err = new Error(message) as Error & { code?: string };
    err.code = code;
    return err;
  }
}
