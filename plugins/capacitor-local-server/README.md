# capacitor-local-server

在设备上启动**两个独立的 HTTP 服务**，并把它做成一个**可以继续扩展的插件模板**：

| 服务 | 启动方法 | 能力 |
| --- | --- | --- |
| **静态文件服务** | `startStaticServer` | 把设备上的**绝对路径目录**通过 HTTP 暴露（index / Range / 目录列表 / SPA 回退） |
| **API 服务** | `startApiServer` | 原生路由 + 把请求**转交给 WebView 里的 JS** 处理（base64 响应体） |

两个服务可以**分别启停、同时运行**（端口由调用方保证不同），默认只监听 `127.0.0.1`。

> 📖 先看"这个插件能干什么、适不适合我"：[插件介绍（INTRO.md）](INTRO.md)
> 🧩 想要可复制粘贴的完整代码：[使用示例（EXAMPLES.md）](EXAMPLES.md)

## 这是一个"模板"插件

本插件**不是**一个开箱即用的成品 API，而是给你/你的 AI 一个**已经跑通的骨架**：

- **服务内核**（HTTP 解析、连接管理、CORS、ACL、日志、错误码）已经写好；
- **静态服务**已经完整可用，直接传目录就能跑；
- **API 路由**由你在原生侧继续添加 —— 入口文件：
  - Android：`android/src/main/java/capacitorlocalserver/NativeRoutes.java`
  - iOS：`ios/Sources/LocalServerPlugin/NativeRoutes.swift`
  - 两个文件里都有示例路由和逐步注释（原生直接响应 / 原生判断后转交 JS）；
- JS 侧可以启停服务、开关路由、动态增删**只转发给 JS** 的路由、查看路由表与统计。

也就是说：**插件本体提供"平台能力"，你的业务接口写在模板留出的位置**。

## 快速开始

```bash
# 作为本地插件使用（本仓库的做法）
npm install ./plugins/capacitor-local-server
npx cap sync
```

```ts
import { LocalServer, createJsRouter, jsonResponse, textToBase64, base64ToText } from 'capacitor-local-server';

// ---------------------------------------------------------------- 静态服务
const stat = await LocalServer.startStaticServer({
  rootDir: '/storage/emulated/0/Android/data/com.myapp.testionic/files/Documents/site',
  port: 8080,
});
console.log(stat.baseUrl); // http://127.0.0.1:8080
// 电脑上访问：adb forward tcp:8080 tcp:8080 && 浏览器打开 http://127.0.0.1:8080/

// ---------------------------------------------------------------- API 服务
// 1) 先注册 JS 处理函数（必须在请求到达之前）
const router = createJsRouter({
  'GET /api/js/hello': (req) => jsonResponse({ ok: true, path: req.path }),
  'POST /api/js/echo': (req) =>
    jsonResponse({ echo: base64ToText(req.bodyBase64) }),
});
const handle = await LocalServer.addListener('requestReceived', async (req) => {
  const options = await router.respond(req);
  if (options) await LocalServer.respondToRequest(options);
});

// 2) 启动服务（原生路由 + 一条 JS 路由）
const api = await LocalServer.startApiServer({
  port: 8081,
  routes: [{ id: 'hello', method: 'GET', path: '/api/js/hello' }],
  accessControl: { allowedOrigins: ['https://localhost'], requireToken: true, tokens: ['my-token'] },
});

// 3) 路由管理
const { routes, summary } = await LocalServer.listRoutes();
await LocalServer.setRouteEnabled({ routeId: 'native.user', enabled: false });
await LocalServer.addRoute({ id: 'ping', method: 'GET', path: '/api/js/ping' });
await LocalServer.removeRoute({ routeId: 'ping' });

// 4) 停止
await LocalServer.stopApiServer();
await LocalServer.stopStaticServer();
```

**目录从哪来？** 本插件不提供目录选择器 —— 用
[`capacitor-native-files`](../capacitor-native-files/) 选目录 / 拿 App 私有目录，把
**绝对路径**传进来即可（本仓库的 [LocalServerPlayground](../../src/views/LocalServerPlayground.vue)
就是这么做的）。

## API

### 静态文件服务

#### `startStaticServer(options): Promise<StaticServerInfo>`

| 参数 | 类型 | 默认 | 说明 |
| --- | --- | --- | --- |
| `rootDir` | `string` | **必填** | 设备上的**绝对路径**目录（支持 `file://` 前缀）；不存在 / 不是目录 / 不可读都会 `reject` |
| `port` | `number` | `0` | `0` = 系统分配 |
| `host` | `string` | `'127.0.0.1'` | 只允许 `127.0.0.1` / `::1` / `localhost` / `0.0.0.0` |
| `indexFiles` | `string[]` | `['index.html']` | 目录下按顺序找 index |
| `directoryListing` | `boolean` | `false` | 没有 index 时输出 HTML 目录列表 |
| `spaFallback` | `boolean` | `false` | 文件不存在时回退到 `<rootDir>/index.html` |
| `enableRange` | `boolean` | `true` | 支持单段 `Range`（视频拖动进度条） |
| `showHidden` | `boolean` | `false` | 是否输出 `.` 开头的文件/目录 |
| `cacheControl` | `string` | `'no-store'` | 响应头 `Cache-Control` |
| `headers` | `Record<string,string>` | `{}` | 额外固定响应头（同名不覆盖已设置的） |
| `maxConnections` | `number` | `16` | 并发连接上限（1–64） |
| `accessControl` | `AccessControlOptions` | 允许所有 | 见 [访问控制](#访问控制) |

**幂等**：服务已在运行时调用会**直接返回现有信息**（不会用新参数重启）。要换参数请先 `stop`。

#### `stopStaticServer(): Promise<StaticServerInfo>` / `getStaticServerInfo(): Promise<StaticServerInfo>`

停止后仍然可以从 `info` 里看到上次的 `rootPath` / 参数（`running: false`、`port: 0`）。

#### `StaticServerInfo`

```ts
{
  running: boolean;
  port: number;
  baseUrl: string;            // http://127.0.0.1:8080（未运行为空串）
  host: string;
  rootPath: string;           // 规范化后的绝对路径
  indexFiles: string[];
  directoryListing: boolean;
  spaFallback: boolean;
  enableRange: boolean;
  showHidden: boolean;
  cacheControl: string;
  maxConnections: number;
  accessControl: ResolvedAccessControl;
  requests: number;           // 已处理请求数
  bytesServed: number;        // 已发送响应体字节数
  startedAt: number;          // epoch ms
}
```

### API 服务

#### `startApiServer(options?): Promise<ApiServerInfo>`

| 参数 | 类型 | 默认 | 说明 |
| --- | --- | --- | --- |
| `port` | `number` | `0` | `0` = 系统分配 |
| `host` | `string` | `'127.0.0.1'` | 同静态服务 |
| `routes` | `AddRouteOptions[]` | `[]` | 启动时注册的 **JS 路由**（原生路由不需要列） |
| `disabledRoutes` | `string[]` | `[]` | 启动时要禁用的路由 id（原生路由常用）；未知 id 会 `reject` |
| `accessControl` | `AccessControlOptions` | 允许所有 | 见 [访问控制](#访问控制) |
| `maxBodyBytes` | `number` | `33554432`（32 MiB） | 请求体上限；`0` = 只受 1 GiB 硬上限约束（不推荐） |
| `maxConnections` | `number` | `16` | 并发连接上限（1–64） |
| `jsTimeoutMs` | `number` | `30000` | 转交 JS 后等待回应的超时（最小 1000） |
| `headers` | `Record<string,string>` | `{}` | 额外固定响应头 |

**幂等**：已在运行 → 直接返回现有信息。

#### `stopApiServer(): Promise<ApiServerInfo>`

停止时：中断进行中的连接、让还在等 JS 的请求立即收到 `503 E_SERVER_STOPPED`，
并**移除所有 JS 路由**（原生路由与它们的启用状态保留）。

#### `ApiServerInfo`

```ts
{
  running: boolean;
  port: number;
  baseUrl: string;
  host: string;
  routeCount: number;
  enabledRouteCount: number;
  nativeRouteCount: number;
  jsRouteCount: number;
  requests: number;
  pendingJsRequests: number;   // 正在等 JS 回应的请求数
  maxBodyBytes: number;
  maxConnections: number;
  jsTimeoutMs: number;
  accessControl: ResolvedAccessControl;
  startedAt: number;
}
```

### 路由

#### `listRoutes(): Promise<{ routes: RouteInfo[]; summary: {...} }>`

服务**没启动也能调用**（原生路由在插件加载时已经注册）。

```ts
interface RouteInfo {
  id: string;
  method: string;        // GET / POST / ... / ANY
  path: string;          // 路径模式，可能含 :param 或结尾 *
  source: 'native' | 'js';
  enabled: boolean;
  description: string;
  createdAt: number;
  requests: number;
  failures: number;      // 5xx / 转发超时次数
  lastRequestAt: number;
}
```

#### `setRouteEnabled({ routeId, enabled }): Promise<RouteInfo>`

启用状态**跨服务启停保留**。被禁用的路由对客户端表现为 `404`（`code: 'E_ROUTE_DISABLED'`）。

#### `addRoute(options): Promise<RouteInfo>`

只能添加 **JS 路由**，需要 API 服务已启动。

| 参数 | 类型 | 默认 | 说明 |
| --- | --- | --- | --- |
| `id` | `string` | 自动 `js-N` | 唯一；重复会 `reject`（`DUPLICATE_ROUTE_ID`） |
| `method` | `string` | `'GET'` | `GET/POST/PUT/PATCH/DELETE/HEAD/OPTIONS/ANY` |
| `path` | `string` | **必填** | 必须以 `/` 开头；支持 `:param` 与结尾 `*` |
| `enabled` | `boolean` | `true` | |
| `description` | `string` | `''` | |

`method + path` 完全重复也会被拒绝（`DUPLICATE_ROUTE`）。

#### `removeRoute({ routeId }): Promise<{ removed: boolean; reason?: ... }>`

- JS 路由 → `{ removed: true }`；
- 原生路由 → `{ removed: false, reason: 'NATIVE_ROUTE' }`（只能禁用）；
- 不存在 → `{ removed: false, reason: 'NOT_FOUND' }`；
- 服务未运行 → `{ removed: false, reason: 'SERVER_NOT_RUNNING' }`。

### 把请求交给 JS

#### 事件 `requestReceived`

```ts
const payload = await new Promise((resolve) => {
  LocalServer.addListener('requestReceived', resolve);
});
```

| 字段 | 说明 |
| --- | --- |
| `requestId` | 回应时必须带上 |
| `routeId` / `routePath` | 命中的路由 id 与路径模式 |
| `method` / `path` / `url` | 方法、解码后的路径、原始 target（含查询串） |
| `query` / `headers` / `params` | 查询参数 / 请求头（键小写）/ 路径参数 |
| `bodyBase64` / `bodyBytes` | 请求体（**base64**）与字节数 |
| `contentType` | `Content-Type`（没有则为空串） |
| `remoteAddress` / `receivedAt` / `timeoutMs` | 对端地址 / 收到时间 / 剩余超时 |

#### `respondToRequest(options): Promise<{ ok: boolean; reason?: string }>`

| 参数 | 类型 | 说明 |
| --- | --- | --- |
| `requestId` | `string` | **必填** |
| `status` | `number` | 默认 `200`（100–599） |
| `headers` | `Record<string,string>` | 额外响应头（键/值会校验，防头注入） |
| `bodyBase64` | `string` | 响应体，**base64**；`textToBase64()` / `jsonResponse()` 帮你转 |
| `contentType` | `string` | 便捷字段；`headers` 里给了 `Content-Type` 则以 headers 为准 |

`reason`：`UNKNOWN_REQUEST`（id 不认识，通常是超时之后才回应）、`TIMED_OUT`、
`SERVER_STOPPED`、`INVALID_BASE64`、`INVALID_STATUS`、`INVALID_HEADER`、`ALREADY_RESPONDED`。

> **体积**：插件对 base64 响应体**不设上限**（1 MiB 的二进制回环已实测通过），
> 但请求/响应都要经过桥 + 内存里的 base64 编解码（约 +33%）。
> **不要用它搬运大文件** —— 大文件用静态文件服务或 `capacitor-data-channel` 的流式通道。

### 事件

| 事件 | 载荷 | 说明 |
| --- | --- | --- |
| `requestReceived` | `JsRequestPayload` | 需要 JS 处理的请求（见上） |
| `requestLog` | `RequestLogEntry` | 每个请求处理完后的日志（两个服务都有） |
| `stateChanged` | `{ staticServer: StaticServerInfo \| null, apiServer: ApiServerInfo \| null }` | 启停 / 路由状态变化 |

`requestLog` 的高频请求会产生大量事件 —— 生产环境建议不注册。

```ts
interface RequestLogEntry {
  server: 'static' | 'api';
  method: string;
  path: string;
  status: number;
  bytes: number;          // 实际写出的字节（含响应头）
  durationMs: number;
  routeId: string;        // 静态服务为空串
  forwardedToJs: boolean;
  remoteAddress: string;
  timestamp: number;
}
```

### 访问控制

两个服务共用同一套简单 ACL（**在启动服务时传一次**）：

```ts
interface AccessControlOptions {
  allowedOrigins?: string[];    // 精确匹配；空/不传 = 允许所有来源（并回显 CORS 头）
  requireToken?: boolean;       // 默认 false
  tokens?: string[];            // requireToken 时至少一个
  tokenHeader?: string;         // 默认 'authorization'（支持 Bearer x / Token x / 裸值）
  tokenQueryParam?: string;     // 默认 'access_token'；空串 = 不读查询参数
  allowMissingOrigin?: boolean; // 默认 true（curl / 原生客户端没有 Origin）
}
```

判定顺序：

1. `OPTIONS` 预检只看来源（浏览器预检不带 `Authorization`），来源不允许 → `403`；
2. 有 `Origin` 头：不在白名单 → `403 E_ORIGIN_DENIED`；没有 `Origin` 头：`allowMissingOrigin`
   为 `false` 时同样拒绝；
3. `requireToken`：从 `tokenHeader` 或 `tokenQueryParam` 取值，不在 `tokens` 里 →
   `401 E_UNAUTHORIZED`（带 `WWW-Authenticate: Bearer`）；
4. 全部通过才进入路由匹配。

> **让 WebView 自己能访问**：如果页面里要 `fetch` 这个服务，白名单里要包含 WebView 的
> origin（Android 默认 `https://localhost`，iOS 默认 `capacitor://localhost`），
> 否则浏览器只会报 `Failed to fetch`（真实原因是 403）。

## 原生侧（模板扩展点）

### Android：`NativeRoutes.java`

```java
static void register(RouteRegistry registry) {
    // 方式 1：原生直接响应
    registry.addNative("my.hello", "GET", "/api/my/hello", "示例", (req, res) -> {
        String name = req.query("name");
        res.sendJson(Json.object("hello", name == null ? "world" : name));
    });

    // 方式 2：原生判断后交给 JS（对应需求里的 res.send(sendToWebViewProcess(req))）
    registry.addNative("my.mixed", "ANY", "/api/my/mixed", "混合处理", (req, res) -> {
        if ("native".equals(req.query("mode"))) {
            res.sendText("handled by native");
            return;
        }
        res.forwardToJs();   // 阻塞等待 JS 的 respondToRequest（超时自动 504）
    });

    // 方式 3：读取请求体 / 路径参数
    registry.addNative("my.user", "POST", "/api/users/:id", "示例", (req, res) -> {
        String id = req.params().get("id");
        byte[] body = req.body();
        String text = req.bodyText();
        res.sendJson(Json.object("id", id, "bytes", body.length, "text", text));
    });
}
```

`ApiRequest` / `ApiResponse` 的完整方法见
[`NativeRoutes.java`](android/src/main/java/capacitorlocalserver/NativeRoutes.java) 顶部注释。

### iOS：`NativeRoutes.swift`

```swift
static func register(_ registry: RouteRegistry) throws {
    _ = try registry.addNative(id: "my.hello", method: "GET", path: "/api/my/hello", detail: "示例") { req, res in
        res.sendJson(Json.object(["hello": req.queryValue("name") ?? "world"]))
    }

    _ = try registry.addNative(id: "my.mixed", method: "ANY", path: "/api/my/mixed", detail: "混合处理") { req, res in
        if req.queryValue("mode") == "native" {
            res.sendText("handled by native")
            return
        }
        res.forwardToJs()
    }
}
```

**注意**：

- 处理函数在**独立工作线程**（Android：HTTP 工作线程；iOS：全局并发队列），可以放心做阻塞 IO；
- 处理函数必须写出响应（`send*` 或 `forwardToJs()`），否则服务自动回 `500 E_ROUTE_NO_RESPONSE`；
- 原生路由**不能从 JS 删除**，只能开关 —— 要"删掉"就删 `NativeRoutes` 里的注册。

## HTTP 行为

### 路由匹配

- 路径段按 `/` 切分；`:name` 匹配**一段**，结尾 `*` 匹配**剩余全部**（可 0 段），其它字面量精确匹配
  （区分大小写）；
- 多条都匹配时按**特异性**取最优：`字面量段×2 + 参数段`，同分取注册更早的；
- `HEAD` 按 `GET` 匹配，响应不带 body；
- 路径匹配但方法不匹配 → `405` + `Allow` 头
  （例：`Allow: GET, HEAD`）；
- 路径不匹配 → `404 E_NO_ROUTE`；路由被禁用 → `404 E_ROUTE_DISABLED`。

示例路由（`NativeRoutes` 里带的）：

| 方法 | 路径 | 用途 |
| --- | --- | --- |
| `GET` | `/api/health` | 健康检查（原生） |
| `ANY` | `/api/echo` | 回显方法/路径/查询/头/请求体（原生，调试用） |
| `POST` | `/api/native/upper` | 请求体转大写（原生） |
| `GET` | `/api/users/:id` | 路径参数示例（原生） |
| `ANY` | `/api/js/*` | 转交给 JS（原生路由 → `forwardToJs`） |

### 静态服务

- 目录请求会自动补 `/`（`302`）；
- 只支持 `GET` / `HEAD`（其它 → `405` + `Allow: GET, HEAD`）；
- `Range` 只支持单段；非法区间 → `416` + `Content-Range: bytes */<size>`；
- 隐藏文件（`.` 开头）默认不输出；
- 路径会解码 + 规范化 + 解析软链，**逃出根目录的一律 404**（`..` 直接 400）；
- 响应头：`Content-Type`、`Content-Length`、`Cache-Control`、`Accept-Ranges`、`Last-Modified`；
- 每个连接只处理一个请求（`Connection: close`）—— 实现简单、行为可预测。

### 请求体

- 只支持 `Content-Length`；`Transfer-Encoding: chunked` → `411 E_LENGTH_REQUIRED`；
- 超过 `maxBodyBytes` → `413 E_PAYLOAD_TOO_LARGE`（读 body 之前就拒绝）；
- 请求体以 base64 交给 JS（二进制安全）。

### JS 转发

```
原生工作线程 ── notifyListeners("requestReceived") ──▶ JS
      ▲                                                │
      └──────── respondToRequest({ bodyBase64 }) ◀─────┘
```

- 没有 `requestReceived` 监听者 → `503 E_NO_JS_LISTENER`（不用等 30s）；
- 超过 `jsTimeoutMs` 没回应 → `504 E_JS_TIMEOUT`；
- 停服务时还没回应的 → `503 E_SERVER_STOPPED`；
- 同一个 `requestId` 只能回应一次。

## 错误码

### 插件方法（`reject` 的 `code`）

| code | 场景 |
| --- | --- |
| `E_INVALID_ROOT` | `rootDir` 缺失 / 不是绝对路径 / 不存在 / 不是目录 / 不可读 |
| `E_INVALID_HOST` | `host` 不是 `127.0.0.1` / `::1` / `localhost` / `0.0.0.0` |
| `E_INVALID_PORT` | 端口不在 0–65535 |
| `E_PORT_IN_USE` | 端口被占用 |
| `E_INVALID_ACCESS_CONTROL` | 例如 `requireToken: true` 但没给 token |
| `E_INVALID_HEADER` | `headers` / `contentType` 里有非法字符 |
| `E_SERVER_NOT_RUNNING` | 服务没启动就调用需要运行中的 API（如 `addRoute`） |
| `E_NOT_FOUND` | 路由 id 不存在（`setRouteEnabled`） |
| `E_INVALID_ROUTE_ID` | 缺少 `routeId` / `requestId` |
| `INVALID_ROUTE_PATH` / `INVALID_ROUTE_METHOD` / `INVALID_ROUTE` | 路由定义非法 |
| `DUPLICATE_ROUTE` / `DUPLICATE_ROUTE_ID` | 路由重复 |
| `E_START_FAILED` | 其它启动失败 |

### HTTP 响应体（`{ "error": "...", "code": "..." }`）

`E_NOT_FOUND`、`E_METHOD_NOT_ALLOWED`、`E_NO_ROUTE`、`E_ROUTE_DISABLED`、
`E_ORIGIN_DENIED`、`E_UNAUTHORIZED`、`E_JS_TIMEOUT`、`E_NO_JS_LISTENER`、
`E_SERVER_STOPPED`、`E_SERVER_STOPPING`、`E_JS_FORWARD_FAILED`、`E_PAYLOAD_TOO_LARGE`、
`E_LENGTH_REQUIRED`、`E_BAD_PATH`、`E_BAD_REQUEST`、`E_RANGE_NOT_SATISFIABLE`、
`E_REQUEST_TIMEOUT`、`E_ROUTE_NO_RESPONSE`、`E_ROUTE_FAILED`、`E_HANDLER_FAILED`。

## 安全与边界

- **默认只绑 `127.0.0.1`**：只有本机（本 App / 同设备的其它进程）能访问；
- `host: '0.0.0.0'` 会**暴露到局域网**：Android 不需要额外权限；iOS 需要 Info.plist 里的
  `NSLocalNetworkUsageDescription`，首次连接会弹本地网络权限。**生产环境默认不要开**；
- ACL 只是"够用就好"的隔离（防同设备其它 App / 局域网浏览器随手访问），不是公网级鉴权；
- iOS 的 `rootDir` 必须在 App 沙盒内（Documents / Library / tmp）—— 系统本身就不允许读外面；
- 静态服务会解析软链并检查是否仍在根目录内，指向外面的软链不会被服务；
- 请求头 / 请求体 / 并发连接都有上限；
- **后台**：WebView 被挂起时 JS 处理器不会执行（转交 JS 的请求会超时）；原生路由不依赖 WebView，
  但 iOS 上整个进程被挂起后端口也不可用。

## 验证状态

| 环境 | 结果 |
| --- | --- |
| **Android 真机**（Redmi K30S / Android 10 / arm64，`32e93a6d`） | 探针 **32/32**；宿主侧 HTTP E2E **41/41** |
| **Android 模拟器**（Pixel_6 / x86_64 / API 36） | 探针 **32/32**；宿主侧 HTTP E2E **41/41** |
| **iOS 模拟器**（GitHub Actions `ios.yml`） | 探针 + 宿主侧 HTTP E2E 见 CI 结果（`LOCALSERVER` / `LOCAL_SERVER_E2E` 注解） |
| **Web 浏览器** | 服务相关方法全部抛 `UNAVAILABLE`（纯 JS 工具仍可用） |

E2E 覆盖：静态 index/HEAD/Range（含 suffix、416）/404/路径穿越（原文 + `%2e%2e`）/隐藏文件/
中文路径/1 MiB 文件校验/405/CORS 放行与拒绝；API 的 token（header + query）/Origin 白名单/
预检/405+Allow/禁用路由/404/JS 转发 JSON/动态路由/UTF-8/204/256 KiB 二进制回环/
JS 超时 504/411/413/8 并发。

跑测试（App 里的探针会先把两个服务留在 18090/18091）：

```bash
# Android 真机 / 模拟器
adb -s <serial> forward tcp:18090 tcp:18090
adb -s <serial> forward tcp:18091 tcp:18091
node plugins/capacitor-local-server/scripts/e2e-http.mjs

# 只测插件自身逻辑（不需要设备）
cd plugins/capacitor-local-server && npm run selftest
```

## 已知限制 / 暂不修复

- **HTTP/1.1 keep-alive 未实现**（每个连接一个请求，`Connection: close`）；
- **只支持单段 Range**，不支持 multipart ranges / `If-Range`；
- **没有 gzip / 压缩**（本地回环带宽足够）；
- **不支持 WebSocket / HTTP/2**（需要的话在 `HttpServerCore` 上扩展）；
- **请求体必须带 `Content-Length`**（chunked 不支持）；
- **base64 走桥**：大响应体内存翻倍，插件不设上限但**不建议**超过几 MB；
- **iOS 真机未回归**（CI 只跑模拟器）；
- 路由表在**插件实例**里：Activity 重建（旋转等）后 JS 路由会丢、原生路由启用状态回到默认。

## 与其它插件的分工

| 需求 | 用哪个 |
| --- | --- |
| 选目录 / 读写文件 / 权限 | [`capacitor-native-files`](../capacitor-native-files/) |
| 把目录通过 HTTP 暴露 / 写 API | **本插件** |
| 大文件高速上传下载（流式、不经桥） | [`capacitor-data-channel`](../capacitor-data-channel/) |
| 在设备上跑 Linux / Python | [`capacitor-linux`](../capacitor-linux/) / [`capacitor-python`](../capacitor-python/) |
