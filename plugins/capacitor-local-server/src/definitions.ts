import type { PluginListenerHandle } from '@capacitor/core';

/**
 * LocalServer 插件（capacitor-local-server）——**本机 HTTP 服务模板**。
 *
 * ======================= 它是做什么的 =======================
 *
 * 在设备上启动**两个完全独立**的 HTTP 服务（可分别启停、可同时运行）：
 *
 * | 服务 | 启动方法 | 作用 |
 * | --- | --- | --- |
 * | **静态文件服务** | `startStaticServer` | 把一个**设备上的绝对路径**目录通过 HTTP 暴露出去 |
 * | **API 服务** | `startApiServer` | 路由表 + 原生/JS 混合处理函数 |
 *
 * 两者都**只绑 `127.0.0.1`**（默认）——服务只对**本机**（本 App / 本 App 的 WebView）可见，
 * 不暴露到局域网。需要局域网访问时才显式传 `host: '0.0.0.0'`（见 README 的安全章节）。
 *
 * ======================= 这是一个"模板"插件 =======================
 *
 * 本插件不是"开箱即用的成品 API"，而是**让你在此之上写自己的逻辑**：
 *
 * - **原生路由**写在 `android/.../NativeRoutes.java` 与 `ios/.../NativeRoutes.swift`
 *   （两个文件都带示例与清晰的扩展点注释）；
 * - 原生路由可以直接响应，也可以调用 `res.forwardToJs()` 把请求交给 JS
 *   （对应需求里的 `res.send(sendToWebViewProcess(req))`）；
 * - JS 侧可以启停服务、开关路由、动态增删**只转发给 JS** 的路由、查路由列表。
 *
 * ======================= JS 处理请求（可选）=======================
 *
 * 路由可以标记为"交给 JS"：原生收到请求后派发 `requestReceived` 事件，JS 处理后用
 * `respondToRequest` 回一个 **base64 响应体**（因此文本 / 二进制都能表达）。
 *
 * ```ts
 * import { LocalServer, textToBase64 } from 'capacitor-local-server';
 *
 * await LocalServer.addListener('requestReceived', async (req) => {
 *   // req.bodyBase64 也是 base64（请求体可能是二进制）
 *   await LocalServer.respondToRequest({
 *     requestId: req.requestId,
 *     status: 200,
 *     contentType: 'application/json',
 *     bodyBase64: textToBase64(JSON.stringify({ path: req.path, ok: true })),
 *   });
 * });
 * ```
 *
 * **体积说明**：插件对 base64 响应体**不设上限**（多大都能回），但请求与响应都要经过
 * Capacitor 桥 + 内存里的 base64 编解码（体积约 +33%），**不建议**用它搬运大文件；
 * 大文件请用本插件的静态文件服务，或 `capacitor-data-channel` 的流式通道。
 *
 * ======================= 典型用法 =======================
 *
 * ```ts
 * // 1) 静态服务：把设备上的绝对路径暴露到 8080
 * const stat = await LocalServer.startStaticServer({
 *   rootDir: '/storage/emulated/0/Download/site',
 *   port: 8080,
 * });
 * // stat.baseUrl === 'http://127.0.0.1:8080'
 *
 * // 2) API 服务：8081，开启访问控制
 * const api = await LocalServer.startApiServer({
 *   port: 8081,
 *   routes: [{ id: 'echo', method: 'ANY', path: '/api/echo' }],
 *   accessControl: {
 *     allowedOrigins: ['capacitor://localhost'],
 *     requireToken: true,
 *     tokens: ['my-token'],
 *   },
 * });
 *
 * // 3) 开关路由 / 增删 JS 路由
 * await LocalServer.setRouteEnabled({ routeId: 'echo', enabled: false });
 * await LocalServer.addRoute({ id: 'ping', method: 'GET', path: '/api/ping' });
 * await LocalServer.removeRoute({ routeId: 'ping' });
 * const { routes } = await LocalServer.listRoutes();
 *
 * // 4) 停止
 * await LocalServer.stopApiServer();
 * await LocalServer.stopStaticServer();
 * ```
 */
export interface LocalServerPlugin {
  // ---------------------------------------------------------------- 静态文件服务

  /**
   * 启动静态文件服务（已启动时直接返回现有信息）。
   *
   * 需要一个**设备上的绝对路径**（本插件不提供目录选择器；选择目录请用
   * `capacitor-native-files`，然后把绝对路径传进来）。
   *
   * - 默认只监听 `127.0.0.1`；
   * - `port` 省略或 `0` = 由系统分配一个空闲端口；
   * - 支持 `GET` / `HEAD`、单段 `Range`（206）、目录 index、可选目录列表、SPA 回退。
   */
  startStaticServer(options: StartStaticServerOptions): Promise<StaticServerInfo>;

  /** 停止静态文件服务（会中断进行中的连接）。未启动时也返回 `running: false` 的信息。 */
  stopStaticServer(): Promise<StaticServerInfo>;

  /** 读取静态文件服务的当前状态（不会启动服务）。 */
  getStaticServerInfo(): Promise<StaticServerInfo>;

  // ---------------------------------------------------------------- API 服务

  /**
   * 启动 API 服务（已启动时直接返回现有信息）。
   *
   * 路由表由两部分组成：
   * - **原生路由**：写死在 `NativeRoutes.java` / `NativeRoutes.swift` 里（模板扩展点）；
   * - **JS 路由**：通过 `startApiServer({ routes })` 初始注册，或运行期 `addRoute` 动态添加。
   *
   * 路由的启用状态**跨启停保留**；JS 路由在 `stopApiServer()` 时被移除（它们依赖运行中的服务）。
   */
  startApiServer(options?: StartApiServerOptions): Promise<ApiServerInfo>;

  /** 停止 API 服务（会中断进行中的连接，并让还没回应的 JS 请求收到 `SERVER_STOPPED`）。 */
  stopApiServer(): Promise<ApiServerInfo>;

  /** 读取 API 服务的当前状态（不会启动服务）。 */
  getApiServerInfo(): Promise<ApiServerInfo>;

  // ---------------------------------------------------------------- 路由

  /**
   * 列出路由（原生 + JS，含启用状态与简单统计）。
   *
   * 服务未启动时也能调用——原生路由在插件加载时就已经注册好了。
   */
  listRoutes(): Promise<ListRoutesResult>;

  /**
   * 启用 / 禁用某条路由。
   *
   * 被禁用的路由对客户端表现为 `404`（响应体里的 `code` 是 `E_ROUTE_DISABLED`，方便开发排查）。
   *
   * **状态保留规则**：
   * - **原生路由**：启用状态**跨服务启停保留**（路由对象一直活在插件实例里）；
   * - **JS 路由**：`stopApiServer()` 时会被**整体删除**（不是禁用），因此它的启用状态**不会保留**；
   *   之后重新 `addRoute` / `startApiServer({ routes })` 时，`enabled` 由那次调用重新决定
   *   （默认 `true`）。
   */
  setRouteEnabled(options: SetRouteEnabledOptions): Promise<RouteInfo>;

  /**
   * **动态添加一条 JS 路由**（原生路由不能在 JS 侧添加）。
   *
   * 该路由收到的请求会派发 `requestReceived` 事件；JS 必须用 `respondToRequest` 回应，
   * 否则超时后返回 `504 E_JS_TIMEOUT`。
   *
   * 需要 API 服务已启动；`id` 可省略（自动生成 `js-N`），重复的 `method + path` 会被拒绝。
   */
  addRoute(options: AddRouteOptions): Promise<RouteInfo>;

  /** 删除一条 **JS 路由**。原生路由不能删除（只能禁用），返回 `{ removed: false }` 并说明原因。 */
  removeRoute(options: RemoveRouteOptions): Promise<RemoveRouteResult>;

  // ---------------------------------------------------------------- JS 处理请求

  /**
   * 回应一个通过 `requestReceived` 事件转交给 JS 的请求。
   *
   * - `bodyBase64`：响应体，**必须是 base64**（文本先 `textToBase64()`；二进制先
   *   `bytesToBase64()`）。插件不限长度，但请自行注意内存（见接口顶部说明）；
   * - `status` 默认 `200`，`headers` 可覆盖 `Content-Type` / `Cache-Control` 等；
   * - 同一个 `requestId` 只能回应一次：重复、超时、服务已停止都会返回 `ok: false`。
   */
  respondToRequest(options: RespondToRequestOptions): Promise<RespondToRequestResult>;

  // ---------------------------------------------------------------- WebSocket 服务

  /**
   * 启动 WebSocket 服务（RFC 6455，**独立端口**；已启动时直接返回现有信息）。
   *
   * **和静态 / API 服务互相独立、可分别启动和关闭**（互不影响，只要端口不冲突）。
   *
   * 和 API 服务同一套套路：
   * - **原生路由**写在 `NativeWsRoutes.java` / `NativeWsRoutes.swift`（模板扩展点）；
   * - **JS 路由**通过 `startWebSocketServer({ routes })` 或运行期 `addWsRoute` 动态添加；
   * - 相同点：端口、ACL（Origin 白名单 + token）、路由开关 / 增删 / 查看、跨启停保留原生路由状态；
   * - 不同点：WebSocket 没有 method 与"一问一答"，命中 JS 路由的连接会派发
   *   `wsConnection` → `wsMessage` → `wsClose` 事件，由 JS 用 `wsSend` 主动发消息。
   */
  startWebSocketServer(options?: StartWebSocketServerOptions): Promise<WebSocketServerInfo>;

  /** 停止 WebSocket 服务（会关闭所有连接：close code 1001），并移除 JS 路由。只影响 WebSocket 服务，不动静态 / API 服务。 */
  stopWebSocketServer(): Promise<WebSocketServerInfo>;

  /** 读取 WebSocket 服务的当前状态（不会启动服务）。 */
  getWebSocketServerInfo(): Promise<WebSocketServerInfo>;

  /** 列出 WebSocket 路由（原生 + JS，含启用状态与连接/消息统计）。 */
  listWsRoutes(): Promise<ListWsRoutesResult>;

  /** 启用 / 禁用一条 WebSocket 路由。被禁用的路由握手返回 `404 E_ROUTE_DISABLED`。 */
  setWsRouteEnabled(options: SetWsRouteEnabledOptions): Promise<WsRouteInfo>;

  /** 动态添加一条 **JS 路由**（需要 WebSocket 服务已启动）。 */
  addWsRoute(options: AddWsRouteOptions): Promise<WsRouteInfo>;

  /** 删除一条 **JS 路由**。原生路由不能删除（只能禁用）。 */
  removeWsRoute(options: RemoveWsRouteOptions): Promise<RemoveWsRouteResult>;

  /**
   * 给一个已建立的（转交给 JS 的）WebSocket 连接发一条消息。
   *
   * `text` 和 `bodyBase64` **二选一**：给 `text` 发文本帧；给 `bodyBase64` 发二进制帧。
   * 这是异步发送（只保证按调用顺序写入），返回 `{ ok, reason? }`。
   */
  wsSend(options: WsSendOptions): Promise<WsSendResult>;

  /** 服务端主动关闭一个（转交给 JS 的）WebSocket 连接（发送 close 帧，默认 code 1000）。 */
  wsCloseConnection(options: WsCloseConnectionOptions): Promise<WsCloseConnectionResult>;

  // ---------------------------------------------------------------- 事件

  /**
   * 收到一个需要 JS 处理的请求（原生路由调用 `forwardToJs()`，或 JS 路由命中）。
   *
   * ⚠️ 需要在请求到达**之前**注册监听：服务启动后再注册不会影响已到达的请求。
   */
  addListener(
    eventName: 'requestReceived',
    listenerFunc: (request: JsRequestPayload) => void,
  ): Promise<PluginListenerHandle>;

  /**
   * 每个请求处理完后的日志（静态服务 + API 服务都会派发），用于调试 / 展示。
   *
   * 高频请求下事件会很多——生产环境建议不注册，或只统计不打印。
   */
  addListener(
    eventName: 'requestLog',
    listenerFunc: (entry: RequestLogEntry) => void,
  ): Promise<PluginListenerHandle>;

  /** 服务启停时派发（`staticServer` / `apiServer` / `webSocketServer` 里放的是当前信息）。 */
  addListener(
    eventName: 'stateChanged',
    listenerFunc: (state: LocalServerState) => void,
  ): Promise<PluginListenerHandle>;

  /**
   * 一条命中 **JS 路由** 的 WebSocket 连接建立了（握手 101 之后）。
   *
   * 和 `requestReceived` 一样，需要在连接到达**之前**注册监听。
   */
  addListener(
    eventName: 'wsConnection',
    listenerFunc: (connection: WsConnectionPayload) => void,
  ): Promise<PluginListenerHandle>;

  /**
   * 收到一条 WebSocket 消息（只对转交给 JS 的连接派发）。
   *
   * `text` 是文本帧的文本；`bodyBase64` 是原始字节（文本帧也有，等于其 UTF-8 字节）。
   */
  addListener(
    eventName: 'wsMessage',
    listenerFunc: (message: WsMessagePayload) => void,
  ): Promise<PluginListenerHandle>;

  /** 转交给 JS 的连接关闭了（对端关闭 / 服务端关闭 / 服务停止）。 */
  addListener(
    eventName: 'wsClose',
    listenerFunc: (info: WsClosePayload) => void,
  ): Promise<PluginListenerHandle>;

  /** 移除本插件的所有监听。 */
  removeAllListeners(): Promise<void>;
}

// ==================================================================== 静态文件服务

/** 启动静态文件服务的参数。 */
export interface StartStaticServerOptions {
  /** **必填**：设备上的**绝对路径**目录（文件服务以它为根）。 */
  rootDir: string;

  /** 端口；`0` 或省略 = 系统分配。 */
  port?: number;

  /**
   * 监听地址，默认 `127.0.0.1`（仅本机可访问）。
   *
   * `'0.0.0.0'` 会暴露到局域网（Android 无需额外权限；iOS 需要 Info.plist 里的
   * `NSLocalNetworkUsageDescription`，并会弹本地网络权限）。**默认不要改**。
   */
  host?: string;

  /** index 文件名列表，按顺序查找；默认 `['index.html']`。只接受纯文件名（含 `/`、`\`、`.`、`..` 的项会被忽略）。 */
  indexFiles?: string[];

  /** 目录没有 index 时是否输出 HTML 目录列表；默认 `false`（返回 404）。 */
  directoryListing?: boolean;

  /** 找不到文件时回退到 `<rootDir>/index.html`（单页应用）；默认 `false`。 */
  spaFallback?: boolean;

  /** 是否支持单段 `Range` 请求（视频拖动进度条）；默认 `true`。 */
  enableRange?: boolean;

  /** 是否输出 `.` 开头的隐藏文件 / 目录；默认 `false`。 */
  showHidden?: boolean;

  /** 响应头里的 `Cache-Control`；默认 `'no-store'`（不能含 CR/LF，否则 `reject` `E_INVALID_HEADER`）。 */
  cacheControl?: string;

  /** 额外的固定响应头（会覆盖同名的默认头）。 */
  headers?: Record<string, string>;

  /** 并发连接上限（1–64，默认 16）。两个服务都会**并发**处理多个连接。 */
  maxConnections?: number;

  /** 访问控制；不传 = 允许任何来源。说明见 {@link AccessControlOptions}。 */
  accessControl?: AccessControlOptions;
}

/** 静态文件服务状态。 */
export interface StaticServerInfo {
  running: boolean;
  /** 实际端口（未运行为 0）。 */
  port: number;
  /** 例如 `http://127.0.0.1:8080`（未运行为空串）。 */
  baseUrl: string;
  /** 监听地址。 */
  host: string;
  /** 服务根目录的绝对路径。 */
  rootPath: string;
  indexFiles: string[];
  directoryListing: boolean;
  spaFallback: boolean;
  enableRange: boolean;
  showHidden: boolean;
  cacheControl: string;
  maxConnections: number;
  /** 解析后的访问控制（token 不会回传，只回传数量）。 */
  accessControl: ResolvedAccessControl;
  /** 已处理请求数。 */
  requests: number;
  /** 已发送的响应体字节数（HEAD / 204 / 304 等不发 body 的响应不计）。 */
  bytesServed: number;
  /** 启动时间（epoch ms，未运行为 0）。 */
  startedAt: number;
}

// ==================================================================== API 服务

/** 启动 API 服务的参数。 */
export interface StartApiServerOptions {
  /** 端口；`0` 或省略 = 系统分配。 */
  port?: number;

  /** 监听地址，默认 `127.0.0.1`；`'0.0.0.0'` 会暴露到局域网（安全说明同静态服务）。 */
  host?: string;

  /** 启动时一并注册的 **JS 路由**（原生路由不需要在这里列）。 */
  routes?: AddRouteOptions[];

  /** 启动时要**禁用**的路由 id 列表（原生路由常用；JS 路由也可以直接设 `enabled: false`）。 */
  disabledRoutes?: string[];

  /** 访问控制；不传 = 允许任何来源。 */
  accessControl?: AccessControlOptions;

  /** 单个请求体上限（字节），默认 32 MiB。`0` = 只受 1 GiB 硬上限约束（不推荐）。 */
  maxBodyBytes?: number;

  /** 并发连接上限（1–64，默认 16）。两个服务都会**并发**处理多个连接。 */
  maxConnections?: number;

  /**
   * 转交给 JS 后等待回应的超时（毫秒），默认 `30000`。
   *
   * 超时后客户端收到 `504`（`code: 'E_JS_TIMEOUT'`），之后再用该 `requestId`
   * 调用 `respondToRequest` 会返回 `ok: false`。
   */
  jsTimeoutMs?: number;

  /** 额外的固定响应头（会覆盖同名的默认头，例如 `Cache-Control`）。 */
  headers?: Record<string, string>;
}

/** API 服务状态。 */
export interface ApiServerInfo {
  running: boolean;
  port: number;
  /** 例如 `http://127.0.0.1:8081`（未运行为空串）。 */
  baseUrl: string;
  host: string;
  /** 路由总数 / 已启用 / 原生 / JS。 */
  routeCount: number;
  enabledRouteCount: number;
  nativeRouteCount: number;
  jsRouteCount: number;
  /** 已处理请求数。 */
  requests: number;
  /** 正在等 JS 回应的请求数。 */
  pendingJsRequests: number;
  maxBodyBytes: number;
  maxConnections: number;
  jsTimeoutMs: number;
  accessControl: ResolvedAccessControl;
  startedAt: number;
}

/**
 * 简单的访问控制（两个服务通用）。
 *
 * **ACL 是什么**：Access Control List（访问控制列表），这里就是"谁可以访问这个本地服务"的
 * 两条简单规则 —— **来源（Origin）白名单** 和 **token**。它不是 OAuth / 用户体系，
 * 目的是挡住"同一台设备上的其它 App、或局域网里的浏览器随手访问"，够用就好。
 *
 * 判定顺序（`OPTIONS` 预检除外，它只看来源）：
 * 1. **来源**：配了 `allowedOrigins` 就只放行这些 Origin；请求没有 `Origin` 头时看
 *    `allowMissingOrigin`（默认放行，方便 curl / 原生客户端）；
 * 2. **token**：`requireToken: true` 时必须携带 `tokens` 里的某一个——
 *    从 `tokenHeader`（默认 `authorization`，支持 `Bearer xxx` / `Token xxx` / 裸值）
 *    或 `tokenQueryParam`（默认 `access_token`）读取。
 */
export interface AccessControlOptions {
  /**
   * 允许的 Origin 精确列表，例如 `['capacitor://localhost', 'http://localhost:5173']`。
   *
   * - 不传 / 空数组 = 允许任何 Origin（并回显 CORS 头）；
   * - 传了 = 只允许列表里的 Origin，其它返回 `403 E_ORIGIN_DENIED`。
   */
  allowedOrigins?: string[];

  /** 是否要求 token（默认 `false`）。 */
  requireToken?: boolean;

  /** 允许的 token 列表（`requireToken: true` 时至少给一个）。 */
  tokens?: string[];

  /** 从哪个请求头读 token（默认 `authorization`，支持 `Bearer x` / `Token x` / 裸值）。 */
  tokenHeader?: string;

  /** 从哪个查询参数读 token（默认 `access_token`；空串 = 不读查询参数）。 */
  tokenQueryParam?: string;

  /** 没有 `Origin` 头的请求是否放行（默认 `true`；设为 `false` 则只接受浏览器同源/白名单请求）。 */
  allowMissingOrigin?: boolean;
}

/** 解析后的访问控制信息（token 本身不会回传给 JS）。 */
export interface ResolvedAccessControl {
  allowedOrigins: string[];
  requireToken: boolean;
  tokenCount: number;
  tokenHeader: string;
  tokenQueryParam: string;
  allowMissingOrigin: boolean;
}

// ==================================================================== 路由

/** 路由信息。 */
export interface RouteInfo {
  id: string;
  /** `GET` / `POST` / ... / `ANY`。 */
  method: string;
  /**
   * 路由路径（就是注册时写的 `path`，例如 `/api/users/:id`、`/api/js/*`）。
   *
   * 可能包含 `:param`（匹配单段）或结尾 `*`（匹配剩余全部），不是"请求的实际路径"。
   */
  path: string;
  /** 路由来源：原生代码（`NativeRoutes`）或 JS（`addRoute` / `startApiServer({ routes })`）。 */
  source: 'native' | 'js';
  /** 是否启用。 */
  enabled: boolean;
  description: string;
  /** 注册时间（epoch ms；原生路由为插件加载时间）。 */
  createdAt: number;
  /** 命中次数 / 失败次数（5xx 响应或转交 JS 超时）/ 最近一次请求时间（epoch ms，0 = 还没有）。 */
  requests: number;
  failures: number;
  lastRequestAt: number;
}

/** `listRoutes()` 的返回值。 */
export interface ListRoutesResult {
  routes: RouteInfo[];
  /** 统计（方便直接展示）。 */
  summary: {
    total: number;
    enabled: number;
    native: number;
    js: number;
  };
}

/** 动态添加 JS 路由的参数。 */
export interface AddRouteOptions {
  /** 路由 id，省略自动生成 `js-N`；必须唯一。 */
  id?: string;

  /** HTTP 方法，默认 `GET`；可传 `ANY`（匹配任意方法，含未列出的方法）。 */
  method?: string;

  /** 路径模式，必须以 `/` 开头；不能含 `?` / `#`；支持 `:param`（匹配单段）与结尾 `*`（匹配剩余全部）。 */
  path: string;

  /** 是否启用，默认 `true`。 */
  enabled?: boolean;

  /** 备注，会出现在 `listRoutes()` 里。 */
  description?: string;
}

/** 启用 / 禁用路由的参数。 */
export interface SetRouteEnabledOptions {
  routeId: string;
  enabled: boolean;
}

/** 删除路由的参数。 */
export interface RemoveRouteOptions {
  routeId: string;
}

/** 删除路由的结果。 */
export interface RemoveRouteResult {
  removed: boolean;
  /** `removed: false` 时的原因（`NOT_FOUND` / `NATIVE_ROUTE` / `SERVER_NOT_RUNNING`）。 */
  reason?: 'NOT_FOUND' | 'NATIVE_ROUTE' | 'SERVER_NOT_RUNNING';
}

// ==================================================================== 转发给 JS

/**
 * 派发给 JS 的请求（`requestReceived` 事件）。
 *
 * 请求体是 **base64**（请求体可能是任意二进制）。文本用 `base64ToText()` 还原。
 */
export interface JsRequestPayload {
  /** 回应时要带上的 id。 */
  requestId: string;

  /** 命中的路由 id。 */
  routeId: string;

  /** 命中的路由路径（= `RouteInfo.path`，例如 `/api/users/:id`；不是实际请求路径）。 */
  routePath: string;

  /** 请求方法（大写）。 */
  method: string;

  /** 解码后的路径（例如 `/api/users/42`）。 */
  path: string;

  /** 原始请求目标（含查询串，例如 `/api/users/42?x=1`）。 */
  url: string;

  /** 查询参数（已 URL 解码；重复键取第一个）。 */
  query: Record<string, string>;

  /**
   * 请求头（**键一律小写**；同名头只保留最后一个）。
   *
   * 例：`User-Agent: curl/8` → `{ 'user-agent': 'curl/8' }`。
   * 回应时想写响应头，用 `respondToRequest({ headers })`（见 {@link RespondToRequestOptions}）。
   */
  headers: Record<string, string>;

  /** 路径参数（`:param` 命中的部分，例如 `{ id: '42' }`）。 */
  params: Record<string, string>;

  /** 请求体（**只包含请求体**，base64 编码；没有请求体时是空串）。字节数见 `bodyBytes`。 */
  bodyBase64: string;

  /** 请求体字节数（= base64 解码后的长度；没有请求体时为 0）。 */
  bodyBytes: number;

  /** `Content-Type`（没有则为空串）。 */
  contentType: string;

  /** 对端地址（例如 `127.0.0.1`）。 */
  remoteAddress: string;

  /** 收到请求的时间（epoch ms）。 */
  receivedAt: number;

  /** 距离超时还有多久（毫秒），方便 JS 决定要不要快速回一个 503。 */
  timeoutMs: number;
}

/** 回应 JS 请求的参数。 */
export interface RespondToRequestOptions {
  /** 要回应的请求 id（来自 `requestReceived` 载荷的 `requestId`）；必填。 */
  requestId: string;

  /** HTTP 状态码，默认 `200`。 */
  status?: number;

  /**
   * 额外响应头（键大小写不敏感，同名覆盖默认头 / 前面设置的头）。
   *
   * - 键/值会被校验：**值里不能有 CR/LF**，键只能用 `A-Za-z0-9-_`，否则整次回应失败
   *   （`reason: 'INVALID_HEADER'`，不会写出任何响应，客户端最终会拿到 504）；
   * - 值建议用字符串；数字/布尔也会被转成字符串（`5` → `"5"`、`true` → `"true"`）；
   * - `Connection` / `Content-Length` / `Transfer-Encoding` / `Date` 由服务端管理，写了会被忽略；
   * - 同名头（大小写不敏感）只会发送一个，不会出现重复头；同时写两个不同大小写的同名头时，
   *   具体哪个生效不保证（iOS 的 JS 对象键序不稳定）—— 建议只用一种写法；
   * - CORS 头默认由插件按 ACL 追加；自己写同名头会覆盖它（自己负责正确性）。
   */
  headers?: Record<string, string>;

  /** 响应体（**base64**，省略 = 空响应体）。文本请用 `textToBase64()` / `jsonResponse()`。 */
  bodyBase64?: string;

  /** 便捷字段：等价于 `headers['Content-Type']`（`headers` 里也给了则以 `headers` 为准）。 */
  contentType?: string;
}

/** 回应结果。 */
export interface RespondToRequestResult {
  ok: boolean;
  /** `ok: false` 的原因。 */
  reason?:
    | 'UNKNOWN_REQUEST'
    | 'TIMED_OUT'
    | 'ALREADY_RESPONDED'
    | 'INVALID_BASE64'
    | 'INVALID_STATUS'
    | 'INVALID_HEADER';
}

// ==================================================================== 事件

/** `requestLog` 事件。 */
export interface RequestLogEntry {
  /**
   * 哪个服务处理了这次请求：`static` = 静态文件服务，`api` = API 服务。
   *
   * **两个服务都会派发 `requestLog`**（不只是 API 服务）。
   */
  server: 'static' | 'api';
  method: string;
  path: string;
  status: number;
  /** 响应体字节数（静态服务为实际发送量）。 */
  bytes: number;
  durationMs: number;
  /** API 服务命中的路由 id；静态服务为空串。 */
  routeId: string;
  /** 是否走了 JS 转发。 */
  forwardedToJs: boolean;
  /** 对端地址。 */
  remoteAddress: string;
  timestamp: number;
}

/** `stateChanged` 事件。 */
export interface LocalServerState {
  staticServer: StaticServerInfo | null;
  apiServer: ApiServerInfo | null;
  webSocketServer: WebSocketServerInfo | null;
}

// ==================================================================== WebSocket 服务

/** 启动 WebSocket 服务的参数。 */
export interface StartWebSocketServerOptions {
  /** 端口；`0` 或省略 = 系统分配。 */
  port?: number;

  /** 监听地址，默认 `127.0.0.1`；`'0.0.0.0'` 会暴露到局域网（安全说明同静态服务）。 */
  host?: string;

  /** 启动时一并注册的 **JS 路由**（原生路由不需要在这里列）。 */
  routes?: AddWsRouteOptions[];

  /** 启动时要**禁用**的路由 id 列表（原生路由常用；JS 路由也可以直接设 `enabled: false`）。 */
  disabledRoutes?: string[];

  /** 访问控制；不传 = 允许任何来源。和 API 服务用同一套 ACL（Origin 白名单 + token）。 */
  accessControl?: AccessControlOptions;

  /**
   * 单条消息上限（字节，文本按 UTF-8 字节数算），默认 32 MiB。
   * `0` = 只受 **64 MiB 硬上限**约束（不推荐）。超限时服务端以 close code `1009` 关闭连接。
   */
  maxMessageBytes?: number;

  /** 并发连接上限（1–64，默认 16）。每个连接占一个工作线程（转发 JS 时也占一个）。 */
  maxConnections?: number;
}

/** WebSocket 服务状态。 */
export interface WebSocketServerInfo {
  running: boolean;
  port: number;
  /** 例如 `ws://127.0.0.1:8081`（未运行为空串）。 */
  baseUrl: string;
  host: string;
  /** 路由总数 / 已启用 / 原生 / JS。 */
  routeCount: number;
  enabledRouteCount: number;
  nativeRouteCount: number;
  jsRouteCount: number;
  /** 累计成功建立（101 握手成功）的连接数。 */
  connections: number;
  /** 当前还开着的连接数。 */
  activeConnections: number;
  messagesReceived: number;
  messagesSent: number;
  maxMessageBytes: number;
  maxConnections: number;
  accessControl: ResolvedAccessControl;
  startedAt: number;
}

/** WebSocket 路由信息。 */
export interface WsRouteInfo {
  id: string;
  /** 路由路径（注册时写的 `path`，可含 `:param` 或结尾 `*`）。WebSocket 路由没有 method。 */
  path: string;
  /** `native`（NativeWsRoutes）或 `js`（addWsRoute / startWebSocketServer({ routes })）。 */
  source: 'native' | 'js';
  enabled: boolean;
  description: string;
  createdAt: number;
  /** 累计建立过的连接数 / 当前活跃连接数 / 收到的消息数 / 失败数（处理函数异常等）。 */
  connections: number;
  activeConnections: number;
  messagesReceived: number;
  failures: number;
  /** 最近一次建立连接的时间（epoch ms；0 = 还没有）。 */
  lastConnectionAt: number;
}

/** `listWsRoutes()` 的返回值。 */
export interface ListWsRoutesResult {
  routes: WsRouteInfo[];
  summary: {
    total: number;
    enabled: number;
    native: number;
    js: number;
  };
}

/** 动态添加 JS WebSocket 路由的参数。 */
export interface AddWsRouteOptions {
  /** 路由 id，省略自动生成 `ws-N`；必须唯一。 */
  id?: string;
  /** 路径模式，必须以 `/` 开头；支持 `:param` 与结尾 `*`（规则同 HTTP 路由）。 */
  path: string;
  enabled?: boolean;
  description?: string;
}

export interface SetWsRouteEnabledOptions {
  routeId: string;
  enabled: boolean;
}

export interface RemoveWsRouteOptions {
  routeId: string;
}

/** 删除 WebSocket 路由的结果。 */
export interface RemoveWsRouteResult {
  removed: boolean;
  reason?: 'NOT_FOUND' | 'NATIVE_ROUTE' | 'SERVER_NOT_RUNNING';
}

/** `wsConnection` 事件载荷。 */
export interface WsConnectionPayload {
  connectionId: string;
  routeId: string;
  routePath: string;
  /** 请求的实际路径（已解码）。 */
  path: string;
  /** 握手请求的原始 target（含查询串）。 */
  url: string;
  query: Record<string, string>;
  headers: Record<string, string>;
  params: Record<string, string>;
  remoteAddress: string;
  connectedAt: number;
}

/** `wsMessage` 事件载荷。 */
export interface WsMessagePayload {
  connectionId: string;
  routeId: string;
  isBinary: boolean;
  /** 文本帧的文本（UTF-8）；二进制帧为空串。 */
  text: string;
  /** 消息原始字节的 base64（文本帧也有：其 UTF-8 字节）。 */
  bodyBase64: string;
  bodyBytes: number;
  receivedAt: number;
}

/** `wsClose` 事件载荷。 */
export interface WsClosePayload {
  connectionId: string;
  routeId: string;
  /** close code：1000 正常 / 1001 服务停止 / 1002 协议错误 / 1009 消息太大 / 1006 异常断开 … */
  code: number;
  reason: string;
  closedAt: number;
}

/** `wsSend()` 参数：`text` 与 `bodyBase64` 必须二选一。 */
export interface WsSendOptions {
  connectionId: string;
  /** 文本帧内容（给这个字段就发文本帧；空串是合法的空文本消息）。 */
  text?: string;
  /** 二进制帧内容（base64）。 */
  bodyBase64?: string;
}

export interface WsSendResult {
  ok: boolean;
  /** `ok: false` 的原因。 */
  reason?:
    | 'UNKNOWN_CONNECTION'
    | 'CONNECTION_CLOSED'
    | 'INVALID_MESSAGE'
    | 'INVALID_BASE64'
    | 'MESSAGE_TOO_LARGE'
    | 'SEND_FAILED';
}

/** `wsCloseConnection()` 参数。 */
export interface WsCloseConnectionOptions {
  connectionId: string;
  /** close code，默认 `1000`；只能是 1000/1001/1002/1003/1007/1008/1009/1010/1011 或 3000–4999。 */
  code?: number;
  /** close reason（UTF-8 最多 123 字节）。 */
  reason?: string;
}

export interface WsCloseConnectionResult {
  ok: boolean;
  reason?: 'UNKNOWN_CONNECTION' | 'CONNECTION_CLOSED' | 'INVALID_CODE' | 'INVALID_REASON' | 'SEND_FAILED';
}
