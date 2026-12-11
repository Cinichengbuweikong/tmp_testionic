import { WebPlugin } from '@capacitor/core';

import type {
  AutomationCapabilities,
  AutomationNode,
  AutomationPlugin,
  AutomationScreen,
  AutomationScreenshot,
  AutomationTree,
  EmergencyStopEvent,
  FindOptions,
  ForegroundInfo,
  KeyInjectionBackend,
  KeyOptions,
  LongPressOptions,
  OcrOptions,
  OcrResult,
  ShellOptions,
  ShellResult,
  ScenarioStatus,
  ScenarioStep,
  SwipeOptions,
  TapOptions,
  TextOptions,
  TextResult,
} from './definitions';

/** Web 只提供“不可用”的明确错误，不模拟自动化。 */
export class AutomationWeb extends WebPlugin implements AutomationPlugin {
  private unsupported(): never {
    throw this.unavailable('自动化目前只支持 Android（无障碍/root/Shizuku）。');
  }

  async getCapabilities(): Promise<AutomationCapabilities> {
    return {
      platform: 'web',
      accessibility: false,
      accessibilityEnabled: false,
      gestures: false,
      overlay: false,
      screenshot: false,
      ocr: false,
      root: false,
      shizuku: false,
      shizukuAuthorized: false,
      appShell: false,
      shellBackends: [],
      keyInjection: 'none',
      emergencyStop: false,
    };
  }

  async isAccessibilityEnabled(): Promise<{ enabled: boolean }> {
    return { enabled: false };
  }
  async openAccessibilitySettings(): Promise<void> {
    this.unsupported();
  }
  async openOverlaySettings(): Promise<void> {
    this.unsupported();
  }
  async requestShizukuPermission(): Promise<{ granted: boolean }> {
    return { granted: false };
  }
  async isRootAvailable(): Promise<{ available: boolean }> {
    return { available: false };
  }
  async getScreenInfo(): Promise<AutomationScreen> {
    return { width: 0, height: 0, density: 1, rotation: 0 };
  }
  async getForegroundInfo(): Promise<ForegroundInfo> {
    return {
      packageName: '',
      webView: false,
      nodeCount: 0,
      textNodeCount: 0,
      clickableNodeCount: 0,
      treeAvailable: false,
      recommended: 'ocr',
    };
  }
  async dumpTree(_options?: object): Promise<AutomationTree> {
    this.unsupported();
  }
  async find(_options: FindOptions): Promise<{ nodes: AutomationNode[] }> {
    this.unsupported();
  }
  async tap(_options: TapOptions): Promise<void> {
    this.unsupported();
  }
  async tapOn(_options: FindOptions): Promise<{ tapped: boolean }> {
    this.unsupported();
  }
  async swipe(_options: SwipeOptions): Promise<void> {
    this.unsupported();
  }
  async longPress(_options: LongPressOptions): Promise<void> {
    this.unsupported();
  }
  async text(_options: TextOptions): Promise<TextResult> {
    this.unsupported();
  }
  async key(_options: KeyOptions): Promise<{ backend: KeyInjectionBackend }> {
    this.unsupported();
  }
  async screenshot(_options?: object): Promise<AutomationScreenshot> {
    this.unsupported();
  }
  async ocr(_options?: OcrOptions): Promise<OcrResult> {
    this.unsupported();
  }
  async shell(_options: ShellOptions): Promise<ShellResult> {
    this.unsupported();
  }
  async isEmergencyStopped(): Promise<{ stopped: boolean }> {
    return { stopped: false };
  }
  async runScenario(_options: { name?: string; steps: ScenarioStep[] }): Promise<{ started: boolean; name: string; steps: number }> {
    this.unsupported();
  }
  async stopScenario(): Promise<{ stopping: boolean }> {
    return { stopping: false };
  }
  async getScenarioStatus(): Promise<ScenarioStatus> {
    return { running: false, status: 'idle' };
  }
  async resetEmergencyStop(): Promise<{ stopped: boolean }> {
    return { stopped: false };
  }
  async emergencyStop(): Promise<void> {
    this.unsupported();
  }
  async addListener(
    _eventName: 'emergencyStop' | 'scenarioStarted' | 'scenarioProgress' | 'scenarioFinished',
    _listener: ((event: EmergencyStopEvent) => void) | ((event: ScenarioStatus) => void),
  ): Promise<never> {
    this.unsupported();
  }
}
