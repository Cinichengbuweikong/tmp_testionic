import type { PluginListenerHandle } from '@capacitor/core';

/** 自动化运行平台（目前只实现 Android）。 */
export type AutomationPlatform = 'android' | 'ios' | 'web';

/** 特殊按键注入后端。 */
export type KeyInjectionBackend = 'none' | 'accessibility' | 'root' | 'shizuku';

/** 插件能力探测结果。 */
export interface AutomationCapabilities {
  platform: AutomationPlatform;
  /** 是否有 AccessibilityService 实现。 */
  accessibility: boolean;
  /** 无障碍服务当前是否已开启。 */
  accessibilityEnabled: boolean;
  /** 是否支持 dispatchGesture 点击/滑动。 */
  gestures: boolean;
  /** 是否有悬浮窗权限。 */
  overlay: boolean;
  /** 当前是否可截屏（本机 API 29 + root / API 30+ 无障碍）。 */
  screenshot: boolean;
  /** 是否可用 ML Kit OCR。 */
  ocr: boolean;
  /** root shell 是否可用。 */
  root: boolean;
  /** Shizuku 服务是否可用。 */
  shizuku: boolean;
  /** 当前 App 是否已获得 Shizuku 授权。 */
  shizukuAuthorized: boolean;
  /** 是否支持 App 本地 shell（无 root/Shizuku，权限受限）。 */
  appShell: boolean;
  /** 当前实际可用的 shell 后端。 */
  shellBackends: Array<'root' | 'shizuku' | 'app'>;
  /** 特殊按键首选后端。 */
  keyInjection: KeyInjectionBackend;
  /** 是否支持实体键急停（无障碍按键过滤）。 */
  emergencyStop: boolean;
  sdkInt?: number;
}

/** 屏幕矩形，单位为屏幕像素。 */
export interface AutomationBounds {
  x: number;
  y: number;
  width: number;
  height: number;
}

/** 无障碍节点（已裁剪为 JSON 友好的结构）。 */
export interface AutomationNode {
  id?: string;
  text?: string;
  description?: string;
  className?: string;
  packageName?: string;
  bounds: AutomationBounds;
  clickable: boolean;
  scrollable: boolean;
  editable: boolean;
  enabled: boolean;
  visible: boolean;
  children?: AutomationNode[];
}

/** 屏幕信息。 */
export interface AutomationScreen {
  width: number;
  height: number;
  density: number;
  rotation: number;
}

/** `dumpTree()` 的返回。 */
export interface AutomationTree {
  packageName?: string;
  screen: AutomationScreen;
  nodes: AutomationNode[];
}

/** 节点查找条件。 */
export interface FindOptions {
  text?: string;
  id?: string;
  description?: string;
  className?: string;
  /** true = 完全相等；false/缺省 = 包含。 */
  exact?: boolean;
  /** 多个匹配时取第几个，默认 0。 */
  index?: number;
}

/** 点击参数（屏幕像素）。 */
export interface TapOptions {
  x: number;
  y: number;
}

/** 滑动参数（屏幕像素）。 */
export interface SwipeOptions {
  fromX: number;
  fromY: number;
  toX: number;
  toY: number;
  /** 默认 300ms。 */
  durationMs?: number;
}

/** 长按参数。 */
export interface LongPressOptions {
  x: number;
  y: number;
  /** 默认 600ms。 */
  durationMs?: number;
}

/** 文本输入参数。 */
export interface TextOptions {
  text: string;
}

/** 文本输入结果。 */
export interface TextResult {
  ok: boolean;
  backend?: 'accessibility' | 'root' | 'shizuku';
}

/** 特殊按键参数。 */
export interface KeyOptions {
  /** 例如 back/home/recents/enter/tab/escape/ctrl+c/f1。 */
  name: string;
}

/** 截屏结果。 */
export interface AutomationScreenshot {
  format: 'png';
  width: number;
  height: number;
  /** PNG 的 base64（不含 data: 前缀）。 */
  base64: string;
  /** 临时文件路径（如果由原生写入）。 */
  path?: string;
}

/** OCR 选项。不传图片时自动截屏。 */
export interface OcrOptions {
  base64?: string;
  path?: string;
  /** 只识别屏幕上的这个区域（屏幕像素），可显著减少 OCR 时间。 */
  region?: AutomationBounds;
  /** 缩放后的最大宽度，默认 540；越小越快、越小字越容易丢。 */
  maxWidth?: number;
  /** 目前 ML Kit 中文模型同时支持中英文；保留字段。 */
  languages?: string[];
}

/** OCR 各阶段耗时（ms），用于调优。 */
export interface OcrTimings {
  screenshotMs: number;
  ocrMs: number;
  totalMs: number;
  scale: number;
}

/** 一段 OCR 文字及其屏幕坐标。 */
export interface OcrBlock {
  text: string;
  bounds: AutomationBounds;
  confidence?: number;
}

/** OCR 结果。 */
export interface OcrResult {
  text: string;
  blocks: OcrBlock[];
  timings?: OcrTimings;
}

/** 执行 shell 命令的参数。 */
export interface ShellOptions {
  command: string;
  /** 默认 15000ms，范围 1000..120000。 */
  timeoutMs?: number;
  /** auto：优先 root，其次 Shizuku，最后回退到 App 本地 shell；也可强制指定。 */
  backend?: 'auto' | 'root' | 'shizuku' | 'app' | 'local';
}

/** shell 命令结果。 */
export interface ShellResult {
  code: number;
  stdout: string;
  stderr: string;
  backend: 'root' | 'shizuku' | 'app';
  timedOut: boolean;
}

/** 急停事件。 */
export interface EmergencyStopEvent {
  stopped: boolean;
  reason?: string;
}

/** 原生场景步骤；在插件 native 线程执行，不依赖 WebView JS。 */
export type ScenarioStep =
  | { type: 'wait'; ms: number }
  | { type: 'shell'; command: string; timeoutMs?: number; backend?: 'auto' | 'root' | 'shizuku' | 'app' | 'local'; optional?: boolean }
  | { type: 'tap'; x: number; y: number }
  | { type: 'findTap'; text?: string; id?: string; description?: string; className?: string; index?: number; exact?: boolean }
  | {
      type: 'ocrTap';
      /** 要查找的文字。 */
      text: string;
      /** 匹配模式，默认 contains。 */
      match?: 'contains' | 'exact' | 'regex';
      /** 候选粒度：line 默认（列表行），block 整块，element 元素（同一行多个相同字）。 */
      granularity?: 'line' | 'block' | 'element';
      /** 匹配候选的序号，0 开始；负数从末尾选。 */
      index?: number;
      caseSensitive?: boolean;
      /** 只 OCR 这个屏幕区域，减少耗时。 */
      region?: AutomationBounds;
      maxWidth?: number;
      /** 等待文字出现的最长时间，默认 3000ms。 */
      timeoutMs?: number;
      /** OCR 轮询间隔，默认 300ms。 */
      intervalMs?: number;
      /** 点击相对候选中心的偏移，适合点文字右侧的按钮。 */
      offsetX?: number;
      offsetY?: number;
      /** 找不到时是否跳过而不是失败。 */
      optional?: boolean;
      /** false 时只做匹配/日志，不点击。 */
      tap?: boolean;
    }
  | { type: 'swipe'; fromX: number; fromY: number; toX: number; toY: number; durationMs?: number }
  | { type: 'key'; name: string }
  | { type: 'text'; text: string }
  | { type: 'screenshot' }
  | { type: 'log'; text: string };

export interface ScenarioStatus {
  running: boolean;
  name?: string;
  status?: 'idle' | 'running' | 'completed' | 'stopped' | 'failed';
  index?: number;
  total?: number;
  type?: string;
  stopReason?: string;
  elapsedMs?: number;
  message?: string;
}

/** 轻量窗口探测，用于选择走无障碍树还是 OCR。 */
export interface ForegroundInfo {
  packageName: string;
  webView: boolean;
  nodeCount: number;
  textNodeCount: number;
  clickableNodeCount: number;
  treeAvailable: boolean;
  recommended: 'tree' | 'ocr';
}

export interface AutomationPlugin {
  getCapabilities(): Promise<AutomationCapabilities>;
  isAccessibilityEnabled(): Promise<{ enabled: boolean }>;
  openAccessibilitySettings(): Promise<void>;
  openOverlaySettings(): Promise<void>;
  requestShizukuPermission(): Promise<{ granted: boolean }>;
  isRootAvailable(): Promise<{ available: boolean }>;
  getScreenInfo(): Promise<AutomationScreen>;
  getForegroundInfo(): Promise<ForegroundInfo>;

  dumpTree(options?: { maxDepth?: number; maxNodes?: number; visibleOnly?: boolean }): Promise<AutomationTree>;
  find(options: FindOptions): Promise<{ nodes: AutomationNode[] }>;

  tap(options: TapOptions): Promise<void>;
  tapOn(options: FindOptions): Promise<{ tapped: boolean; node?: AutomationNode }>;
  swipe(options: SwipeOptions): Promise<void>;
  longPress(options: LongPressOptions): Promise<void>;
  text(options: TextOptions): Promise<TextResult>;
  key(options: KeyOptions): Promise<{ backend: KeyInjectionBackend }>;

  screenshot(options?: { format?: 'png' }): Promise<AutomationScreenshot>;
  ocr(options?: OcrOptions): Promise<OcrResult>;
  /** 通过 root/Shizuku 执行 shell 命令（受急停控制）。 */
  shell(options: ShellOptions): Promise<ShellResult>;

  isEmergencyStopped(): Promise<{ stopped: boolean }>;
  /** 在原生线程执行步骤列表；WebView 进入后台后仍继续执行。 */
  runScenario(options: { name?: string; steps: ScenarioStep[] }): Promise<{ started: boolean; name: string; steps: number }>;
  /** 请求停止当前原生场景。 */
  stopScenario(): Promise<{ stopping: boolean }>;
  getScenarioStatus(): Promise<ScenarioStatus>;
  resetEmergencyStop(): Promise<{ stopped: boolean }>;
  /** 手动触发急停（和电源键组合效果一致）。 */
  emergencyStop(): Promise<void>;

  addListener(
    eventName: 'emergencyStop',
    listener: (event: EmergencyStopEvent) => void,
  ): Promise<PluginListenerHandle>;
  addListener(
    eventName: 'scenarioStarted' | 'scenarioProgress' | 'scenarioFinished',
    listener: (event: ScenarioStatus) => void,
  ): Promise<PluginListenerHandle>;
}
