# capacitor-local-server

在设备上启动**三个互相独立的本机服务**，并把插件做成一个**可以继续扩展的模板**：

| 服务 | 启动方法 | 能力 |
| --- | --- | --- |
| **静态文件服务** | `startStaticServer` | 把设备上的**绝对路径目录**通过 HTTP 暴露（index / 目录列表 / SPA 回退 / Range） |
| **API 服务** | `startApiServer` | **原生路由** + 把请求**转交给 WebView 里的 JS** 处理（base64 请求/响应体） |
| **WebSocket 服务** | `startWebSocketServer` | RFC 6455 子集：**原生 WebSocket 路由** + 把连接**转交给 JS**（`wsConnection` / `wsMessage` / `wsClose`，`wsSend` / `wsCloseConnection`） |

三个服务可以**分别启停、同时运行**（端口由调用方保证不同），默认只监听 `127.0.0.1`；
HTTP 服务并发处理多个请求，WebSocket 支持多条并发连接 + 分片 / ping-pong / close。
**HTTP（静态 / API）与 WebSocket 的启停互不影响。**

> 📖 先看"这个插件能干什么、适不适合我"：[插件介绍（INTRO.md）](INTRO.md)
> 🧩 可复制粘贴的完整代码：[使用示例（EXAMPLES.md）](EXAMPLES.md)
> 🎛 真机上的 UI 示例区：[LocalServerPlayground.vue](../../src/views/LocalServerPlayground.vue)（见 [真机 UI 示例](#真机-ui-示例localserverplayground)）

**对外 API**：20 个插件方法 + 6 个事件（见 [API 参考](#api-参考)）。

## 这是一个"模板"插件

本插件**不是**开箱即用的成品 API，而是给你/你的 AI 一个**已经跑通的骨架**：

- **服务内核**（HTTP 解析、WebSocket 帧协议、连接管理、CORS、ACL、日志、错误码）已经写好；
- **静态服务**完整可用，传目录就能跑；
- **HTTP 路由**由你在原生侧继续添加 —— 入口文件：
  - Android：`android/src/main/java/capacitorlocalserver/NativeRoutes.java`
  - iOS：`ios/Sources/LocalServerPlugin/NativeRoutes.swift`
  - 两个文件里都有示例路由（原生直接响应 / 原生判断后转交 JS / 读请求头 + 写响应头）；
- **WebSocket 路由**同样由你在原生侧继续添加 —— 入口文件：
  - Android：`android/src/main/java/capacitorlocalserver/NativeWsRoutes.java`
  - iOS：`ios/Sources/LocalServerPlugin/NativeWsRoutes.swift`
  - 示例路由：`ws.echo`（`/ws/echo` 回显）、`ws.hello`（`/ws/hello/:name`）、`ws.info`（`/ws/info`）、`ws.js`（`/ws/js/*` 转交 JS）；
- JS 侧可以启停三个服务、开关路由、动态增删**只转发给 JS** 的路由、查看路由表与统计、收发 WebSocket 消息。

## 快速开始

```bash
# 插件目录如果是干净 clone / 已清理构建产物，先构建出 dist：
#   cd plugins/capacitor-local-server && npm install && npm run build

# 作为本地插件使用（本仓库的做法）
npm install ./plugins/capacitor-local-server
npx cap sync
```

```ts
import {
  LocalServer,
  createJsRouter,
  jsonResponse,
  textToBase64,
  base64ToText,
} from 'capacitor-local-server';

// ---------------------------------------------------------------- 静态服务
const stat = await LocalServer.startStaticServer({
  rootDir: '/storage/emulated/0/Android/data/com.myapp.testionic/files/Documents/site',
  port: 8080,
});
console.log(stat.baseUrl); // http://127.0.0.1:8080

// ---------------------------------------------------------------- API 服务
const router = createJsRouter({
  'GET /api/js/hello': (req) => jsonResponse({ ok: true, path: req.path }),
  'GET /api/js/headers': (req) =>
    jsonResponse(
      { tag: req.headers['x-client-tag'] ?? '' },        // 读请求头（键小写）
      { headers: { 'X-Js-Source': 'router' } },          // 写响应头
    ),
  'POST /api/js/echo': (req) => jsonResponse({ echo: base64ToText(req.bodyBase64) }),
});

await LocalServer.addListener('requestReceived', async (req) => {
  const options = await router.respond(req);
  if (options) await LocalServer.respondToRequest(options);
});

// 必须先 `addListener` 再启服务
const api = await LocalServer.startApiServer({
  port: 8081,
  routes: [
    { id: 'hello', method: 'GET', path: '/api/js/hello' },
    { id: 'headers', method: 'GET', path: '/api/js/headers' },
    { id: 'echo', method: 'POST', path: '/api/js/echo' },
  ],
  accessControl: {
    allowedOrigins: ['https://localhost', 'capacitor://localhost'],
    requireToken: true,
    tokens: ['my-token'],
  },
});

// ---------------------------------------------------------------- 路由管理
const { routes, summary } = await LocalServer.listRoutes();
await LocalServer.setRouteEnabled({ routeId: 'native.user', enabled: false });
await LocalServer.addRoute({ id: 'ping', method: 'GET', path: '/api/js/ping' });
await LocalServer.removeRoute({ routeId: 'ping' });

// ---------------------------------------------------------------- WebSocket 服务
await LocalServer.addListener('wsConnection', (conn) => console.log('ws connected', conn.connectionId));
await LocalServer.addListener('wsMessage', async (msg) => {
  if (msg.routeId !== 'ws.ui') return;
  await LocalServer.wsSend(
    msg.isBinary
      ? { connectionId: msg.connectionId, bodyBase64: msg.bodyBase64 }  // 二进制原样回显
      : { connectionId: msg.connectionId, text: `echo: ${msg.text}` },   // 文本回显
  );
});
const ws = await LocalServer.startWebSocketServer({
  port: 8082,
  routes: [{ id: 'ws.ui', path: '/ws/js/echo' }],
});
console.log(ws.baseUrl); // ws://127.0.0.1:8082

// ---------------------------------------------------------------- 停止
await LocalServer.stopWebSocketServer();
await LocalServer.stopApiServer();
await LocalServer.stopStaticServer();
```

**目录从哪来？** 本插件不提供目录选择器 —— 用
[`capacitor-native-files`](../capacitor-native-files/) 选目录 / 拿 App 私有目录，把
**绝对路径**传进来（本仓库的 [LocalServerPlayground](../../src/views/LocalServerPlayground.vue)
就是这么做的）。

## 支持的 HTTP 方法与并发

### 请求方法

| 场景 | 支持的方法 | 说明 |
| --- | --- | --- |
| API 路由的 `method` | `GET` `POST` `PUT` `PATCH` `DELETE` `HEAD` `OPTIONS` `ANY` | `ANY` 匹配任意方法；其它自定义方法名会被**解析**但**匹配不到**路由 |
| 静态文件服务 | `GET` `HEAD` | 其它方法 → `405` + `Allow: GET, HEAD` |
| CORS 预检 | `OPTIONS` | **在处理路由之前**统一返回 `204`（或来源不允许时 `403`），所以 `OPTIONS` 路由永远不会被命中 |
| 其它方法（如 `PROPFIND`） | — | 请求会被正常解析；API 服务里没有匹配路由 → `404 E_NO_ROUTE` |

**`HEAD` 的语义**（问题 8 的答案）：

`HEAD` 是 HTTP 里"和 `GET` 一样、但不要响应体"的方法。插件的处理方式是：

1. **`HEAD` 请求也会匹配 `GET` 路由**：所以 `GET /api/x` 这条路由能响应 `HEAD /api/x`，
   不需要单独注册 HEAD 路由（反过来，`HEAD` 路由只匹配 HEAD 请求）；
2. **处理函数照常执行**（它会算出状态码和 `Content-Length` 等响应头），
3. **但服务端不发送响应体**（`Content-Length` 仍然是真实长度，客户端可以用来判断资源大小）。

所以 curl `-I` / 浏览器探测资源时，拿到的是"头 + 没有 body"。如果你的原生处理函数很重，
可以在函数里判断 `req.method`（Java）/ `req.method`（Swift）是 `HEAD` 时跳过耗时逻辑。

> 反过来说：只有**显式注册**的 `method: 'HEAD'` 路由才"只回答 HEAD"；`GET` 请求**不会**命中
> HEAD 路由（会得到 `405`，`Allow: HEAD`）。普通业务接口只注册 `GET` 就够了。

### 并发

- **静态 / API 服务都支持并发处理多个请求**（不是一次只能处理一个）：
  - Android：每个连接一个工作线程（`ThreadPoolExecutor`）+ 连接数信号量；
  - iOS：连接解析在串行队列，**处理函数派发到全局并发队列**（否则阻塞等 JS 会卡死其它请求）；
- **WebSocket**：每条连接一个工作线程（Android）/ 一个全局队列 block（iOS），原生处理函数阻塞在 `receive()` 上；
  同样有连接上限 `maxConnections`（默认 16，范围 1–64），超出时新连接直接关闭；
  单条消息上限 `maxMessageBytes`（默认 32 MiB，`0` = 64 MiB 硬上限）；
- HTTP 并发上限 `maxConnections`（默认 **16**，范围 1–64），超出时新连接被直接关闭；
- **每个连接只处理一个请求**，响应完就关闭（`Connection: close`）。浏览器/curl 会开多个
  连接来并发请求，所以不影响正常使用；
- **转交 JS 的请求会占用一个工作线程**等待回应（`pendingJsRequests` 会显示当前等待数），
  所以 JS 路由的并发度同样受 `maxConnections` 限制；`jsTimeoutMs` 到了就释放并回 `504`；
- **JS 回应比原生线程进入等待更早也不会丢**：`respondToRequest()` 先到时，响应会保留到
  等待方取走，不会被误判成"未知请求"（内部竞态已处理；8 并发连续 5 轮实测无 `503`）；
- 静态文件按 **64 KiB 分块流式发送**，不会把整个文件读进内存；
- 已实测：8 个并发 `/api/js/hello` 全部 200（Android 真机 / 模拟器 / iOS 模拟器）。

## 安装与接入

```bash
npm install ./plugins/capacitor-local-server
npx cap sync
```

- Android：插件模块由 `cap sync` 自动加入 `android/capacitor.settings.gradle`；
- iOS：`cap sync ios` 会把 `CapacitorLocalServer` 加入 `ios/App/CapApp-SPM/Package.swift`；
- Web：服务相关方法全部抛 `UNAVAILABLE`（浏览器不能监听端口），纯 JS 工具仍然可用。

**插件自身构建**（把插件目录单独拿走 / 干净 clone 时）：

```bash
cd capacitor-local-server
npm install        # 只装 typescript；@capacitor/core 是 peerDependency
npm run build      # tsc → dist/esm（package.json 的 main/types 指向这里）
npm run selftest   # 可选：纯 JS 工具单测（24 项，不需要设备）
```

> `dist/`、`node_modules/`、`android/build/` 都是可重建产物（.gitignore 已忽略）；
> 换机器后先 `npm install && npm run build`，宿主 App 才能解析到插件入口。

## API 参考

### 方法总览

| 方法 | 用途 |
| --- | --- |
| `startStaticServer(options)` | 启动静态文件服务 |
| `stopStaticServer()` | 停止静态文件服务 |
| `getStaticServerInfo()` | 读静态服务状态 |
| `startApiServer(options?)` | 启动 API 服务 |
| `stopApiServer()` | 停止 API 服务 |
| `getApiServerInfo()` | 读 API 服务状态 |
| `listRoutes()` | 列出路由 + 统计 |
| `setRouteEnabled(options)` | 启用/禁用一条路由 |
| `addRoute(options)` | 动态添加一条 **JS 路由** |
| `removeRoute(options)` | 删除一条 **JS 路由** |
| `respondToRequest(options)` | 回应一个转交给 JS 的请求 |
| `startWebSocketServer(options?)` | 启动 WebSocket 服务（独立端口） |
| `stopWebSocketServer()` | 停止 WebSocket 服务（关闭连接，移除 JS 路由） |
| `getWebSocketServerInfo()` | 读 WebSocket 服务状态 |
| `listWsRoutes()` | 列出 WebSocket 路由 + 统计 |
| `setWsRouteEnabled(options)` | 启用/禁用一条 WebSocket 路由 |
| `addWsRoute(options)` | 动态添加一条 **JS WebSocket 路由** |
| `removeWsRoute(options)` | 删除一条 **JS WebSocket 路由** |
| `wsSend(options)` | 给转交给 JS 的连接发一条消息 |
| `wsCloseConnection(options)` | 服务端关闭一条转交给 JS 的连接 |

### 静态文件服务

#### `startStaticServer(options): Promise<StaticServerInfo>`

| 参数 | 类型 | 默认 | 说明 |
| --- | --- | --- | --- |
| `rootDir` | `string` | **必填** | 设备上的**绝对路径**目录（支持 `file://` 前缀）；不存在 / 不是目录 / 不可读都会 `reject`（`E_INVALID_ROOT`） |
| `port` | `number` | `0` | `0` = 系统分配一个空闲端口 |
| `host` | `string` | `'127.0.0.1'` | 只允许 `127.0.0.1` / `::1` / `localhost` / `0.0.0.0`（别的值 → `E_INVALID_HOST`） |
| `indexFiles` | `string[]` | `['index.html']` | 目录下按顺序找 index 文件（只接受**纯文件名**：含 `/`、`\`、`.`、`..` 的项会被忽略） |
| `directoryListing` | `boolean` | `false` | 没有 index 时输出 HTML 目录列表 |
| `spaFallback` | `boolean` | `false` | 文件不存在时回退到 `<rootDir>/index.html`（单页应用） |
| `enableRange` | `boolean` | `true` | 支持单段 `Range`（视频拖动进度条 → `206`） |
| `showHidden` | `boolean` | `false` | 是否输出 `.` 开头的文件/目录（直接访问与目录列表都生效） |
| `cacheControl` | `string` | `'no-store'` | 响应头 `Cache-Control` 的值（不能含 CR/LF，否则 `reject` `E_INVALID_HEADER`） |
| `headers` | `Record<string,string>` | `{}` | 额外的固定响应头（用 `setHeaderIfAbsent` 应用：不会覆盖已设置的同名头） |
| `maxConnections` | `number` | `16` | 并发连接上限（1–64） |
| `accessControl` | `AccessControlOptions` | 允许所有 | 见 [访问控制](#访问控制acl) |

**幂等**：服务已在运行时调用会**直接返回现有信息**（不会用新参数重启）。要换参数请先 `stop`。

**`StaticServerInfo` 返回字段**：

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| `running` | `boolean` | 是否正在运行 |
| `port` | `number` | 实际端口（未运行为 `0`） |
| `baseUrl` | `string` | 例如 `http://127.0.0.1:8080`（未运行为空串；`host: '0.0.0.0'` 时仍给 loopback，方便本机访问） |
| `host` | `string` | 启动时传的监听地址 |
| `rootPath` | `string` | 规范化后的服务根目录绝对路径 |
| `indexFiles` | `string[]` | 生效的 index 文件列表 |
| `directoryListing` | `boolean` | 是否开启目录列表 |
| `spaFallback` | `boolean` | 是否开启 SPA 回退 |
| `enableRange` | `boolean` | 是否支持 Range |
| `showHidden` | `boolean` | 是否输出隐藏文件（直接访问与目录列表） |
| `cacheControl` | `string` | 生效的 `Cache-Control` |
| `maxConnections` | `number` | 并发连接上限 |
| `accessControl` | `ResolvedAccessControl` | 解析后的 ACL（**token 原文不会回传**，只回传数量） |
| `requests` | `number` | 已处理请求数（包括失败的） |
| `bytesServed` | `number` | 已发送的响应体字节数（只统计 <400 的响应；HEAD / 204 / 304 不发 body，不计入） |
| `startedAt` | `number` | 启动时间（epoch ms；未运行为 `0`） |

#### `stopStaticServer(): Promise<StaticServerInfo>`

停止（中断进行中的连接）。返回停止后的信息：`running: false`、`port: 0`，
但 `rootPath` / 参数仍然保留，方便展示"上次用的配置"。未启动时调用也安全。

#### `getStaticServerInfo(): Promise<StaticServerInfo>`

只读当前状态，不会启动服务。

### API 服务

#### `startApiServer(options?): Promise<ApiServerInfo>`

| 参数 | 类型 | 默认 | 说明 |
| --- | --- | --- | --- |
| `port` | `number` | `0` | `0` = 系统分配 |
| `host` | `string` | `'127.0.0.1'` | 同静态服务 |
| `routes` | `AddRouteOptions[]` | `[]` | 启动时注册的 **JS 路由**（原生路由不需要列） |
| `disabledRoutes` | `string[]` | `[]` | 启动时要**禁用**的路由 id（原生路由常用）；未知 id 会 `reject`（`E_NOT_FOUND`） |
| `accessControl` | `AccessControlOptions` | 允许所有 | 见 [访问控制](#访问控制acl) |
| `maxBodyBytes` | `number` | `33554432`（32 MiB） | 请求体上限；`0` = 只受 **1 GiB 硬上限**约束（不推荐） |
| `maxConnections` | `number` | `16` | 并发连接上限（1–64） |
| `jsTimeoutMs` | `number` | `30000` | 转交 JS 后等待回应的超时（最小 1000） |
| `headers` | `Record<string,string>` | `{}` | 额外固定响应头（`setHeaderIfAbsent`） |

**幂等**：已在运行 → 直接返回现有信息（不会重新注册 `routes`）。

**`ApiServerInfo` 返回字段**：

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| `running` | `boolean` | 是否正在运行 |
| `port` | `number` | 实际端口（未运行为 `0`） |
| `baseUrl` | `string` | 例如 `http://127.0.0.1:8081` |
| `host` | `string` | 监听地址 |
| `routeCount` | `number` | 路由总数（原生 + JS） |
| `enabledRouteCount` | `number` | 已启用的路由数 |
| `nativeRouteCount` | `number` | 原生路由数 |
| `jsRouteCount` | `number` | JS 路由数 |
| `requests` | `number` | 已处理请求数 |
| `pendingJsRequests` | `number` | 正在等 JS 回应的请求数 |
| `maxBodyBytes` | `number` | 生效的请求体上限 |
| `maxConnections` | `number` | 并发连接上限 |
| `jsTimeoutMs` | `number` | 转交 JS 的超时 |
| `accessControl` | `ResolvedAccessControl` | 解析后的 ACL |
| `startedAt` | `number` | 启动时间（epoch ms；未运行为 `0`） |

#### `stopApiServer(): Promise<ApiServerInfo>`

停止时：

- 中断进行中的连接；
- 让还在等 JS 的请求立即收到 `503 E_SERVER_STOPPED`；
- **移除所有 JS 路由**（原生路由与它们的启用状态保留）。

#### `getApiServerInfo(): Promise<ApiServerInfo>`

只读当前状态。服务未启动也能调用（路由统计来自路由表）。

### 路由

#### `listRoutes(): Promise<ListRoutesResult>`

服务**没启动也能调用**（原生路由在插件加载时已经注册）。

```ts
{
  routes: RouteInfo[];
  summary: { total: number; enabled: number; native: number; js: number };
}
```

**`RouteInfo` 字段**：

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| `id` | `string` | 路由 id（唯一；原生路由在 `NativeRoutes` 里写死，JS 路由默认 `js-N`） |
| `method` | `string` | 注册的方法：`GET` / `POST` / ... / `ANY` |
| `path` | `string` | **路由路径**（就是注册时写的 `path`，例如 `/api/users/:id`、`/api/js/*`）。可能含 `:param`（匹配单段）或结尾 `*`（匹配剩余全部），**不是**本次请求的实际路径 |
| `source` | `'native' \| 'js'` | 路由从哪来 |
| `enabled` | `boolean` | 是否启用 |
| `description` | `string` | 注册时给的说明（默认空串） |
| `createdAt` | `number` | 注册时间（epoch ms；原生路由是插件加载时间） |
| `requests` | `number` | 命中次数 |
| `failures` | `number` | 失败次数（响应 5xx 或转交 JS 超时） |
| `lastRequestAt` | `number` | 最近一次命中的时间（epoch ms；`0` = 还没命中过） |

#### `setRouteEnabled({ routeId, enabled }): Promise<RouteInfo>`

启用 / 禁用一条路由。被禁用的路由对客户端表现为 `404`（`code: 'E_ROUTE_DISABLED'`）。

**启用状态的保留规则**（问题 2 的答案）：

| 路由类型 | `stopApiServer()` 之后 |
| --- | --- |
| **原生路由** | 路由对象一直活在插件实例里，**启用/禁用状态跨启停保留** |
| **JS 路由** | 会被**整体删除**（不是禁用），所以**启用状态不保留**；以后重新 `addRoute` / `startApiServer({ routes })` 时，由那次调用重新决定（默认 `enabled: true`） |

> 另外：Activity/bridge 重建（例如旋转屏幕）会让插件实例重建，此时**所有**路由状态
> （包括原生路由的启用状态）都会回到默认。

| 参数 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `routeId` | `string` | ✅ | 路由 id；不存在 → `reject`（`E_NOT_FOUND`） |
| `enabled` | `boolean` | ✅ | `true` 启用 / `false` 禁用（不传按 `true`） |

#### `addRoute(options): Promise<RouteInfo>`

只能添加 **JS 路由**，需要 API 服务已启动（否则 `reject` `E_SERVER_NOT_RUNNING`）。

| 参数 | 类型 | 默认 | 说明 |
| --- | --- | --- | --- |
| `id` | `string` | 自动 `js-N` | 唯一；重复 → `DUPLICATE_ROUTE_ID` |
| `method` | `string` | `'GET'` | `GET/POST/PUT/PATCH/DELETE/HEAD/OPTIONS/ANY`；其它值 → `INVALID_ROUTE_METHOD` |
| `path` | `string` | **必填** | 必须以 `/` 开头；不能含 `?` / `#`（它们属于 query/fragment）；支持 `:param` 与结尾 `*`；非法 → `INVALID_ROUTE_PATH` |
| `enabled` | `boolean` | `true` | 初始是否启用 |
| `description` | `string` | `''` | 会出现在 `listRoutes()` 里 |

`method + path` 与已有路由完全重复 → `DUPLICATE_ROUTE`。

#### `removeRoute({ routeId }): Promise<RemoveRouteResult>`

| 参数 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `routeId` | `string` | ✅ | 要删除的路由 id |

| 结果字段 | 类型 | 含义 |
| --- | --- | --- |
| `removed` | `boolean` | 是否真的删除了 |
| `reason` | `'NOT_FOUND' \| 'NATIVE_ROUTE' \| 'SERVER_NOT_RUNNING'` | 没删除时的原因 |

- JS 路由 → `{ removed: true }`；
- 原生路由 → `{ removed: false, reason: 'NATIVE_ROUTE' }`（只能禁用，不能删）；
- 不存在 → `{ removed: false, reason: 'NOT_FOUND' }`；
- 服务未运行 → `{ removed: false, reason: 'SERVER_NOT_RUNNING' }`。

### 把请求交给 JS

#### 事件 `requestReceived`

```ts
const handle = await LocalServer.addListener('requestReceived', (req) => {
  // req 的字段见下表
});
```

**`JsRequestPayload` 字段**（16 个）：

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| `requestId` | `string` | 本次请求的 id；`respondToRequest` 时必须带上 |
| `routeId` | `string` | 命中的路由 id |
| `routePath` | `string` | 命中的**路由路径**（= `RouteInfo.path`，例如 `/api/users/:id`），不是实际请求路径 |
| `method` | `string` | 请求方法（大写） |
| `path` | `string` | 解码后的实际请求路径（例如 `/api/users/42`） |
| `url` | `string` | 原始请求目标（含查询串，例如 `/api/users/42?x=1`） |
| `query` | `Record<string,string>` | 查询参数（已 URL 解码；重复键取第一个） |
| `headers` | `Record<string,string>` | **请求头（键全部小写**，同名头只保留最后一个）。例：`{'user-agent': 'curl/8'}` |
| `params` | `Record<string,string>` | 路径参数（`:param` 命中的部分，例如 `{id: '42'}`） |
| `bodyBase64` | `string` | **请求体本身**（base64 编码；没有请求体时是空串）。**不含字节数** |
| `bodyBytes` | `number` | 请求体字节数（单独字段，= base64 解码后的长度） |
| `contentType` | `string` | 请求的 `Content-Type`（没有则为空串） |
| `remoteAddress` | `string` | 对端地址（例如 `127.0.0.1`） |
| `receivedAt` | `number` | 收到请求的时间（epoch ms） |
| `timeoutMs` | `number` | 距离超时还有多久（毫秒） |

#### `respondToRequest(options): Promise<RespondToRequestResult>`

参数结构（`definitions.ts` 里的 `RespondToRequestOptions`）：

```ts
/** `respondToRequest()` 的参数 */
interface RespondToRequestOptions {
  /** 要回应的请求 id（来自 `requestReceived` 载荷的 `requestId`）；必填。 */
  requestId: string;

  /**
   * HTTP 状态码（100–599），默认 `200`。
   * 越界不会写出任何响应，结果里返回 `reason: 'INVALID_STATUS'`。
   */
  status?: number;

  /**
   * 响应头（键大小写不敏感、同名覆盖默认头 / 前面设置的头）。
   * - 键只能用 `A-Za-z0-9-_`，值里不能有 CR/LF，否则整次回应失败（`INVALID_HEADER`）；
   * - 值建议用字符串；数字/布尔会被转成字符串（`5` → `"5"`、`true` → `"true"`）；
   * - 同名头（大小写不敏感）只会发送一个，不会出现重复头；同时写两个不同大小写的同名头时，
   *   具体哪个生效不保证（iOS 的 JS 对象键序不稳定）—— 建议只用一种写法；
   * - `Connection` / `Content-Length` / `Transfer-Encoding` / `Date` 由服务端管理，写了会被忽略；
   * - CORS 头默认由插件按 ACL 追加，自己写同名头会覆盖它。
   */
  headers?: Record<string, string>;

  /** 响应体（**base64** 字符串；省略 = 空响应体）。文本用 `textToBase64()`。 */
  bodyBase64?: string;

  /** 便捷字段：`headers` 里没有 `Content-Type` 时等价于 `headers['Content-Type']`。 */
  contentType?: string;
}
```

| 参数 | 类型 | 默认 | 说明 |
| --- | --- | --- | --- |
| `requestId` | `string` | **必填** | 事件里给的 id；缺失 → `reject`（`E_INVALID_REQUEST_ID`） |
| `status` | `number` | `200` | HTTP 状态码（100–599；越界 → `reason: 'INVALID_STATUS'`） |
| `headers` | `Record<string,string>` | `{}` | **响应头**：键大小写不敏感、同名只保留最后一个；键/值会校验（见下） |
| `bodyBase64` | `string` | `''` | 响应体，**base64**；文本用 `textToBase64()`，JSON 用 `jsonResponse()` |
| `contentType` | `string` | — | 便捷字段：等价于 `headers['Content-Type']`（`headers` 里已有则以 headers 为准） |

**响应头校验**：键只能 `A-Za-z0-9-_`；值不能含 `\r` / `\n` / NUL；违规 → 整次回应失败
（`reason: 'INVALID_HEADER'`，不会写出任何响应，客户端最终拿到 `504 E_JS_TIMEOUT`）。
值建议用字符串；数字/布尔会被转成字符串（`5` → `"5"`、`true` → `"true"`）。
同名头（大小写不敏感，例如同时给了 `Content-Type` 和 `content-type`）只会发送一个
（具体哪个生效不保证 —— iOS 的 JS 对象键序不稳定，建议只用一种写法）。
`Connection` / `Content-Length` / `Transfer-Encoding` / `Date` 由服务端管理，写了会被忽略。

> 如果你用 `createJsRouter`，它的 `router.respond(req)` 会**直接产出这个参数结构**
> （`RespondToRequestOptions | undefined`），不需要手拼；它内部用 `toRespondOptions()` 把
> handler 返回的 `JsRouteResponse` 转成这里的字段（见 [JS 工具函数](#js-工具函数)）。

**`RespondToRequestResult` 字段**：

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| `ok` | `boolean` | 是否成功把回应交给了原生 |
| `reason` | `string?` | 失败原因（见下表） |

| `reason` | 含义 |
| --- | --- |
| `UNKNOWN_REQUEST` | `requestId` 不认识（拼错 / 服务停止或重启过 / 早已处理完） |
| `TIMED_OUT` | 该请求已经因为 `jsTimeoutMs` 超时被回了 `504`（现在回应太晚） |
| `ALREADY_RESPONDED` | 同一个 `requestId` 已经回应过一次 |
| `INVALID_BASE64` | `bodyBase64` 不是合法 base64（两端都严格校验） |
| `INVALID_STATUS` | `status` 不在 100–599 |
| `INVALID_HEADER` | `headers` / `contentType` 非法 |

> **体积**：插件对 base64 响应体**不设上限**（256 KiB 二进制回环、1 MiB 静态文件都已实测），
> 但请求/响应都要经过桥 + 内存里的 base64 编解码（约 +33%）。
> **不要用它搬运大文件** —— 大文件用静态文件服务或 `capacitor-data-channel` 的流式通道。

## WebSocket 服务

和静态 / API 服务**三条线完全独立**：WebSocket 有自己的端口、自己的路由表、自己的 ACL 与连接限流，
可以和它们同时运行（端口由调用方保证不同）。**可以分别启动、分别关闭，互不影响**：停掉 API / 静态服务
不会断开 WebSocket 连接，`stopWebSocketServer()` 也只关闭 WebSocket 服务与它的 JS 路由。它也是"模板"：

- **原生路由**写在 `NativeWsRoutes.java` / `NativeWsRoutes.swift`（和 `NativeRoutes` 对称）；
- **JS 路由**通过 `startWebSocketServer({ routes })` 或 `addWsRoute` 动态添加；命中 JS 路由的连接
  会派发 `wsConnection` → `wsMessage` → `wsClose` 事件，JS 用 `wsSend` 发消息、`wsCloseConnection` 关闭；
- 与 API 服务一致的地方：`port` / `host` / `accessControl`（同一套 Origin 白名单 + token）/
  `maxConnections` / 路由开关 / 增删 / 查看 / 统计 / 原生路由启用状态跨启停保留；
- 不同的地方：WebSocket 没有 method 也没有"一问一答的请求体"，所以没有 `jsTimeoutMs` 与 `maxBodyBytes`，
  单条消息的上限叫 `maxMessageBytes`（超限以 close code `1009` 关闭连接）。

```ts
await LocalServer.addListener('wsConnection', async (c) => {
  console.log('connected', c.connectionId, c.path, c.query);
});
const got = await LocalServer.startWebSocketServer({
  port: 8082,
  accessControl: { requireToken: true, tokens: ['secret'] },
  routes: [{ id: 'chat', path: '/ws/chat/:room' }],
});
// 客户端：new WebSocket(`ws://127.0.0.1:8082/ws/chat/lobby?access_token=secret`)
await LocalServer.addListener('wsMessage', async (m) => {
  if (m.isBinary) await LocalServer.wsSend({ connectionId: m.connectionId, bodyBase64: m.bodyBase64 });
  else await LocalServer.wsSend({ connectionId: m.connectionId, text: `echo: ${m.text}` });
});
```

### `startWebSocketServer(options?): Promise<WebSocketServerInfo>`

| 参数 | 类型 | 默认 | 说明 |
| --- | --- | --- | --- |
| `port` | `number` | `0`（系统分配） | 监听端口 |
| `host` | `string` | `'127.0.0.1'` | 同 API 服务（`0.0.0.0` 暴露局域网，注意安全） |
| `routes` | `AddWsRouteOptions[]` | — | 启动时注册的 **JS 路由**（原生路由在 `NativeWsRoutes` 里） |
| `disabledRoutes` | `string[]` | — | 启动时禁用的路由 id（未知 id 会 reject `E_NOT_FOUND`） |
| `accessControl` | `AccessControlOptions` | 允许所有来源 | 与 API 服务**完全同一套 ACL**：Origin 白名单 + token（`Authorization: Bearer …` 或 `?access_token=…`） |
| `maxMessageBytes` | `number` | `32 MiB` | 单条消息上限（文本按 UTF-8 字节数算）；`0` = 只受 **64 MiB 硬上限**约束 |
| `maxConnections` | `number` | `16` | 并发连接上限（1–64）；每个连接占一个工作线程（原生处理函数阻塞在 `receive()` 上） |

`WebSocketServerInfo` 字段：

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| `running` / `port` / `host` / `baseUrl` | 同 API | `baseUrl` 形如 `ws://127.0.0.1:8082`（未运行为 `''`） |
| `routeCount` / `enabledRouteCount` / `nativeRouteCount` / `jsRouteCount` | `number` | 路由统计（`wsRoutes`） |
| `connections` | `number` | 累计成功升级（101）的连接数 |
| `activeConnections` | `number` | 当前还开着的连接数 |
| `messagesReceived` / `messagesSent` | `number` | 收到 / 发出的数据消息数（不含 ping/pong/close） |
| `maxMessageBytes` / `maxConnections` | `number` | 生效的配置值 |
| `accessControl` | `ResolvedAccessControl` | 解析后的 ACL（不回传 token 原文） |
| `startedAt` | `number` | 启动时间（epoch ms，未运行为 0） |

### WebSocket 路由

`listWsRoutes(): Promise<ListWsRoutesResult>` → `{ routes: WsRouteInfo[], summary: { total, enabled, native, js } }`。

`WsRouteInfo` 字段：`id`、`path`（注册时的路径模式，可含 `:param` / 结尾 `*`）、`source`（`'native' | 'js'`）、
`enabled`、`description`、`createdAt`、`connections`（累计连接）、`activeConnections`、`messagesReceived`、
`failures`（处理函数异常 / 转发异常导致 1011 的次数）、`lastConnectionAt`（0 = 还没有）。

- `setWsRouteEnabled({ routeId, enabled })`：被禁用的路由握手返回 `404 E_ROUTE_DISABLED`；
  空 id → reject `E_INVALID_ROUTE_ID`，不存在 → reject `E_NOT_FOUND`；
- `addWsRoute({ id?, path, enabled?, description? })`：需要 WebSocket 服务已启动（否则 reject
  `E_SERVER_NOT_RUNNING`）；省略 `id` 自动生成 `ws-N`；路径规则与 HTTP 路由一致（`/` 开头、`:param`、结尾 `*`）；
  重复 id → `DUPLICATE_ROUTE_ID`；重复 path → `DUPLICATE_ROUTE`；非法 path → `INVALID_ROUTE_PATH`；
- `removeWsRoute({ routeId })` → `{ removed: boolean, reason?: 'NOT_FOUND' | 'NATIVE_ROUTE' | 'SERVER_NOT_RUNNING' }`
  （原生路由不能删，只能禁用；停服务时所有 JS 路由会被移除，原生路由及其启用状态保留）。

### 把 WebSocket 连接交给 JS

```
握手成功（101） → wsConnection ──▶ 客户端每条消息 → wsMessage ──▶ … → 关闭时 wsClose
                       ▲                                              │
                       └──────────── wsSend / wsCloseConnection ◀─────┘
```

事件载荷：

**`wsConnection`（`WsConnectionPayload`）**：`connectionId`、`routeId`、`routePath`、`path`（解码后的实际路径）、
`url`（原始 target，含查询串）、`query`、`headers`（键小写）、`params`、`remoteAddress`、`connectedAt`。

**`wsMessage`（`WsMessagePayload`）**：`connectionId`、`routeId`、`isBinary`、`text`
（文本帧的 UTF-8 文本；二进制帧为 `''`）、`bodyBase64`（原始字节的 base64，文本帧也有）、`bodyBytes`、`receivedAt`。

**`wsClose`（`WsClosePayload`）**：`connectionId`、`routeId`、`code`（close code，例如 1000 / 1001 / 1002 / 1009 / 1006）、
`reason`、`closedAt`。

> ⚠️ 和 `requestReceived` 一样，**要在连接到达之前注册 `wsConnection` 监听**。没有监听者时，
  命中 JS 路由的握手直接返回 `503 E_NO_JS_LISTENER`（不会先 101 再断开）。

**`wsSend(options): Promise<WsSendResult>`**：`{ connectionId, text? , bodyBase64? }`。
`text` 与 `bodyBase64` **二选一**（文本帧 / 二进制帧；空字符串是合法的空文本消息）。返回 `{ ok, reason? }`，
`reason` 可能是：`UNKNOWN_CONNECTION`、`CONNECTION_CLOSED`、`INVALID_MESSAGE`（两个都给 / 都没给）、
`INVALID_BASE64`、`MESSAGE_TOO_LARGE`（超过 `maxMessageBytes`）、`SEND_FAILED`。发送是异步排队的（按调用顺序）。

**`wsCloseConnection(options): Promise<WsCloseConnectionResult>`**：`{ connectionId, code?, reason? }`，
`code` 默认 `1000`，只能是 `1000–1003`、`1007–1014` 或 `3000–4999`（否则 `INVALID_CODE`）；
`reason` 的 UTF-8 字节数 ≤ 123（否则 `INVALID_REASON`）。返回 `{ ok, reason? }`，其它 reason 同 `wsSend`。

### 协议行为（RFC 6455 子集）

- **握手**：`GET` + `Upgrade: websocket` + `Connection: Upgrade` + `Sec-WebSocket-Key`（16 字节 base64）+
  `Sec-WebSocket-Version: 13`；通过后回 `101 Switching Protocols` 与正确的 `Sec-WebSocket-Accept`；
- **不支持**子协议（`Sec-WebSocket-Protocol` 不会被回显 —— 浏览器 `new WebSocket(url, protocols)` 传了
  protocols 时会握手失败，请不要传）与扩展（`permessage-deflate` 等不协商，RSV 位必须为 0）；
- 客户端帧 **必须带 mask**（否则 1002）；服务端发出的帧不带 mask；
- 支持文本（0x1）/ 二进制（0x2）/ 分片（continuation 0x0）/ ping（0x9，自动回 pong，同 payload）/ pong（0xA）/ close（0x8）；
- 控制帧必须 FIN=1 且 payload ≤ 125；文本消息（含拼接后的）必须是合法 UTF-8（否则 1007）；
- 单条消息超过 `maxMessageBytes`（或 64 MiB 硬上限）→ 1009；未知 opcode / 协议错误 → 1002；
- 收到 close → 回显同一个 close 帧后关闭；服务端主动关（`stopWebSocketServer` → **1001** "server stopping"、
  JS `wsCloseConnection`、原生 `conn.close(code, reason)`）；对端异常断开 → `wsClose.code = 1006`；
- 原生的 `conn.receive()` 阻塞读下一条完整消息（连接关闭 / 协议错误返回 `null`，不会抛 IO 异常）；
  处理函数返回时连接还开着 → 服务端自动 `close(1000)`；
- 握手阶段的失败是 **HTTP 响应**（带 JSON 错误体 `{error, code}`）：
  `400 E_BAD_REQUEST`（请求行/头格式非法、Sec-WebSocket-Key 非法）、`400 E_NOT_WEBSOCKET`（不是升级请求）、
  `400 E_BAD_PATH`（路径百分号编码非法）、`403 E_ORIGIN_DENIED`、`401 E_UNAUTHORIZED`（带 `WWW-Authenticate`）、
  `404 E_NO_ROUTE`、`404 E_ROUTE_DISABLED`、`405 E_METHOD_NOT_ALLOWED`（带 `Allow: GET`）、
  `408 E_REQUEST_TIMEOUT`（握手 20 秒没完成）、`426 E_VERSION_UNSUPPORTED`（带 `Sec-WebSocket-Version: 13`）、
  `431 E_HEADERS_TOO_LARGE`（握手请求头超过 32 KiB / 单行 8 KiB / 64 行）、`503 E_NO_JS_LISTENER`、
  `503 E_SERVER_STOPPED`（停服务瞬间还在握手的请求）、`500` 系列内部错误；
- `wsSend` / `wsCloseConnection` 缺少 `connectionId` → reject（`E_INVALID_CONNECTION_ID`）。

### 原生处理函数（模板）

```java
// android/.../NativeWsRoutes.java
registry.addNative("ws.echo", "/ws/echo", "文本 / 二进制回显", (req, conn) -> {
    WsMessage message;
    while ((message = conn.receive()) != null) {
        if (message.isText()) conn.sendText(message.text());
        else conn.sendBinary(message.body());
    }
});
```

```swift
// ios/.../NativeWsRoutes.swift
_ = try registry.addNative(id: "ws.echo", path: "/ws/echo", detail: "文本 / 二进制回显") { _, conn in
    while let message = conn.receive() {
        if message.isText { _ = conn.sendText(message.text ?? "") }
        else { _ = conn.sendBinary(message.body) }
    }
}
```

插件自带示例路由（两端一致）：`ws.echo`（`/ws/echo` 回显）、`ws.hello`（`/ws/hello/:name` 连接即问候）、
`ws.info`（`/ws/info` 连接后发一条握手信息 JSON）、`ws.js`（`/ws/js/*` 转交 JS）。
`WsRequest` 可取：`method()`/`path()`/`url()`/`query()`/`query("k")`/`headers()`/`header("k")`/`params()`/`param("k")`/`routeId()`/`routePath()`/`remoteAddress()`/`connectedAt()`（Swift 里多为属性：`req.method`/`req.path`/`req.target`/`req.query`/`req.queryParam("k")`/`req.headers`/`req.params`/`req.param("k")`/`req.routeId`/`req.remoteAddress`/`req.connectedAt`）；
`WsMessage`：`isText()`/`isBinary()`/`text()`（二进制为 `null`）/`body()`/`bytes()`/`receivedAt()`；
`WsConnection`：`id()`/`isOpen()`/`receive()`/`sendText(String)`/`sendBinary(byte[])`/`close(code, reason)`/`forwardToJs()`（Swift 对应 `id`/`isOpen`/`receive()`/`sendText(_:)`/`sendBinary(_:)`/`close(code:reason:)`/`forwardToJs()`）。

## 事件

| 事件 | 载荷类型 | 何时派发 |
| --- | --- | --- |
| `requestReceived` | `JsRequestPayload` | 有一个请求需要 JS 处理（原生路由 `forwardToJs()`，或命中 JS 路由） |
| `requestLog` | `RequestLogEntry` | **每个请求处理完后**；**API 服务和静态文件服务都会派发** |
| `stateChanged` | `LocalServerState` | 服务启停、路由启用状态变化时 |
| `wsConnection` | `WsConnectionPayload` | 命中 JS WebSocket 路由的连接已建立（101 之后） |
| `wsMessage` | `WsMessagePayload` | 转交给 JS 的 WebSocket 连接收到一条完整消息 |
| `wsClose` | `WsClosePayload` | 转交给 JS 的 WebSocket 连接关闭（对端 / 服务端 / 停服务） |

> `requestLog` **只有 HTTP 服务会派发**：**API 服务**（`server: 'api'`）和
> **静态文件服务**（`server: 'static'`），用 `server` 字段区分。WebSocket 不发 `requestLog`，
> 它的连接 / 消息 / 关闭用下面的 `wsConnection` / `wsMessage` / `wsClose` 事件。
> 高频请求会产生大量事件 —— 生产环境建议不注册，或只在调试时注册。

**`RequestLogEntry` 字段**：

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| `server` | `'static' \| 'api'` | 哪个服务处理的 |
| `method` | `string` | 请求方法 |
| `path` | `string` | 解码后的请求路径 |
| `status` | `number` | 响应状态码（解析失败时也会尽量给出，例如 400 / 431） |
| `bytes` | `number` | 实际写出的字节数（**含响应头**） |
| `durationMs` | `number` | 从收到请求到写完响应的时间 |
| `routeId` | `string` | API 服务命中的路由 id；静态服务为空串 |
| `forwardedToJs` | `boolean` | 这次请求是否走了 JS 转发 |
| `remoteAddress` | `string` | 对端地址 |
| `timestamp` | `number` | 事件时间（epoch ms） |

**`LocalServerState` 字段**：

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| `staticServer` | `StaticServerInfo \| null` | 静态服务运行时是信息对象，未运行是 `null` |
| `apiServer` | `ApiServerInfo \| null` | API 服务运行时是信息对象，未运行是 `null` |
| `webSocketServer` | `WebSocketServerInfo \| null` | WebSocket 服务运行时是信息对象，未运行是 `null` |

## 请求头与响应头

**两端都支持**：原生处理函数和 JS 处理函数都能**读请求头**、**写响应头**。

### 读请求头

| 端 | 方式 |
| --- | --- |
| Android 原生 | `req.headers()`（`Map<String,String>`，键小写）、`req.header("x-tag")`（大小写不敏感） |
| iOS 原生 | `req.headers`（`[String:String]`，键小写）、`req.header("x-tag")`（大小写不敏感） |
| JS | `requestReceived` 载荷的 `headers` 字段（`Record<string,string>`，键小写） |

> 同名请求头只保留**最后一个**；键统一转小写（HTTP 头本来就不区分大小写）。

### 写响应头

| 端 | 方式 |
| --- | --- |
| Android 原生 | `res.setHeader(name, value)`、`res.setHeaders(map)`、`res.setHeaderIfAbsent(name, value)`、`res.setContentType(v)` |
| iOS 原生 | `res.setHeader(_:_:)`、`res.setHeaders(_:)`、`res.setHeaderIfAbsent(_:_:)`、`res.setContentType(_:)` |
| JS | `respondToRequest({ headers: { ... } })`，或用便捷字段 `contentType` |

```ts
// JS：把请求头里的 tag 回写到响应头
await LocalServer.respondToRequest({
  requestId: req.requestId,
  status: 200,
  headers: {
    'Content-Type': 'application/json; charset=utf-8',
    'X-Echo-Tag': req.headers['x-client-tag'] ?? '',
  },
  bodyBase64: textToBase64(JSON.stringify({ ok: true })),
});
```

```bash
# 客户端就能读到响应头
curl -i -H "X-Client-Tag: abc" http://127.0.0.1:8081/api/js/headers
# < HTTP/1.1 200 OK
# < X-Js-Source: router
# < X-Echo-Tag: abc
```

### 响应头规则

- `setHeader` **同名覆盖**（大小写不敏感）；`setHeaderIfAbsent` 只在没有同名头时写；
- `sendText` / `sendJson` / `sendHtml` 会自动补 `Content-Type`（**没有设置过才补**，
  所以你可以先 `setContentType` 覆盖）；
- **服务端保留头**（写了会被忽略）：`Connection`、`Content-Length`、`Transfer-Encoding`、`Date`；
- CORS 头（`Access-Control-Allow-*`）默认由插件按 ACL 追加；自己写同名头会覆盖它；
- 原生侧直接写头时请自行保证值里没有 `\r` / `\n`（否则响应报文会被破坏）；
  JS 侧由插件校验（见 `respondToRequest`）。

## 访问控制（ACL）

**ACL 是什么**：Access Control List（访问控制列表）。在本插件里就是两条简单规则 ——
**来源（Origin）白名单** 和 **token**，用来决定"这个请求能不能访问本地服务"。
它不是 OAuth / 用户体系，目的是挡住"同一台设备上的其它 App、或局域网里的浏览器随手访问"，
**够用就好**，不要拿它当公网级鉴权。

三个服务共用同一套 ACL 类型（**各自在启动服务时传一次**）：静态 / API 的 `accessControl` 与
WebSocket 的 `accessControl` 是同一套 Origin 白名单 + token 规则；WebSocket 握手时同样检查
`Origin` 和 `Authorization` / `?access_token=`。

```ts
interface AccessControlOptions {
  allowedOrigins?: string[];    // 精确匹配；空/不传 = 允许所有来源（并回显 CORS 头）
  requireToken?: boolean;       // 默认 false
  tokens?: string[];            // requireToken 时至少一个（否则 reject E_INVALID_ACCESS_CONTROL）
  tokenHeader?: string;         // 默认 'authorization'（支持 Bearer x / Token x / 裸值）
  tokenQueryParam?: string;     // 默认 'access_token'；空串 = 不读查询参数
  allowMissingOrigin?: boolean; // 默认 true（curl / 原生客户端没有 Origin 头）
}
```

| 字段 | 类型 | 默认 | 含义 |
| --- | --- | --- | --- |
| `allowedOrigins` | `string[]` | `[]` | 允许的 `Origin` **精确列表**（小写比较、忽略结尾 `/`）；空 = 允许任何来源 |
| `requireToken` | `boolean` | `false` | 是否要求 token |
| `tokens` | `string[]` | `[]` | 允许的 token 列表（常量时间比较） |
| `tokenHeader` | `string` | `'authorization'` | 从哪个请求头读 token；值里 `Bearer ` / `Token ` 前缀会被去掉 |
| `tokenQueryParam` | `string` | `'access_token'` | 从哪个查询参数读 token；空串 = 不读 |
| `allowMissingOrigin` | `boolean` | `true` | 没有 `Origin` 头的请求（curl / 原生客户端）是否放行 |

**解析后的 `ResolvedAccessControl`**（出现在各种 `info` 里，token 原文不回传）：

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| `allowedOrigins` | `string[]` | 规范化后的白名单 |
| `requireToken` | `boolean` | 是否要求 token |
| `tokenCount` | `number` | 配置了几个 token（只给数量） |
| `tokenHeader` | `string` | 生效的 token 请求头名 |
| `tokenQueryParam` | `string` | 生效的 token 查询参数名 |
| `allowMissingOrigin` | `boolean` | 是否放行无 Origin 的请求 |

**判定顺序**：

1. `OPTIONS` 预检：只检查来源（浏览器预检不带 `Authorization`），来源不允许 → `403 E_ORIGIN_DENIED`，
   否则 `204`；
2. 有 `Origin` 头：不在白名单 → `403 E_ORIGIN_DENIED`；
   没有 `Origin` 头：`allowMissingOrigin` 为 `false` 时同样拒绝；
3. `requireToken`：从 `tokenHeader` 或 `tokenQueryParam` 取值，不在 `tokens` 里 →
   `401 E_UNAUTHORIZED`（带 `WWW-Authenticate: Bearer`）；
4. 全部通过才进入路由匹配。

> **预检会自动回显自定义头**：浏览器预检里的 `Access-Control-Request-Headers` 会和默认列表
> （`Authorization, Content-Type, Range, X-Requested-With`）合并后写进
> `Access-Control-Allow-Headers` —— 否则带 `X-Client-Tag` 这类自定义头的真实请求会被浏览器拦掉。

> **让 WebView 自己能访问**：如果页面里要 `fetch` 这个服务，白名单里要包含 WebView 的
> origin（Android 默认 `https://localhost`，iOS 默认 `capacitor://localhost`），
> 否则浏览器只会报 `Failed to fetch`（真实原因是 403）。

## 原生侧扩展（模板）

### Android：`NativeRoutes.java`

```java
static void register(RouteRegistry registry) {
    // 1) 原生直接响应 + 写响应头
    registry.addNative("my.hello", "GET", "/api/my/hello", "示例", (req, res) -> {
        String name = req.query("name");
        String tag = req.header("x-client-tag");              // 读请求头
        res.setHeader("X-Server", "native");                   // 写响应头
        res.setHeader("X-Echo-Tag", tag == null ? "" : tag);
        res.sendJson(Json.object("hello", name == null ? "world" : name));
    });

    // 2) 原生判断后交给 JS（对应需求里的 res.send(sendToWebViewProcess(req))）
    registry.addNative("my.mixed", "ANY", "/api/my/mixed", "混合处理", (req, res) -> {
        if ("native".equals(req.query("mode"))) {
            res.sendText("handled by native");
            return;
        }
        res.forwardToJs();   // 阻塞等待 JS 的 respondToRequest（超时自动 504）
    });

    // 3) 请求体 / 路径参数 / 批量响应头
    registry.addNative("my.user", "POST", "/api/users/:id", "示例", (req, res) -> {
        String id = req.params().get("id");
        byte[] body = req.body();
        String text = req.bodyText();
        java.util.Map<String, String> headers = new java.util.LinkedHashMap<>();
        headers.put("X-Id", id == null ? "" : id);
        res.setHeaders(headers);
        res.sendJson(Json.object("id", id, "bytes", body.length, "text", text));
    });
}
```

### iOS：`NativeRoutes.swift`

```swift
static func register(_ registry: RouteRegistry) throws {
    _ = try registry.addNative(id: "my.hello", method: "GET", path: "/api/my/hello", detail: "示例") { req, res in
        let name = req.queryValue("name") ?? "world"
        let tag = req.header("x-client-tag") ?? ""      // 读请求头
        res.setHeader("X-Server", "native")              // 写响应头
        res.setHeader("X-Echo-Tag", tag)
        _ = res.sendJson(Json.object(["hello": name]))
    }
}
```

### `ApiRequest` 完整参考（处理函数的入参）

| 能力 | Android（`ApiRequest`） | iOS（`ApiRequest`） | 类型 | 说明 |
| --- | --- | --- | --- | --- |
| 底层请求 | `http()` | `http` | `HttpRequest` | 需要更细控制时用 |
| 路由 | `route()` | `route` | `Route` | 命中的路由对象 |
| 方法 | `method()` | `method` | `String` | 大写，例如 `GET` |
| 实际路径 | `path()` | `path` | `String` | 解码后、以 `/` 开头 |
| 原始 URL | `url()` | `url` | `String` | 含查询串 |
| 对端地址 | `remoteAddress()` | `remoteAddress` | `String` | |
| 收到时间 | `receivedAt()` | `receivedAt` | `Int64` | epoch ms |
| 查询参数（全部） | `query()` | `query` | Map / Dictionary | 已 URL 解码 |
| 请求头（全部） | `headers()` | `headers` | Map / Dictionary | **键小写** |
| 路径参数（全部） | `params()` | `params` | Map / Dictionary | `:param` 命中部分 |
| 单个查询参数 | `query(name)` | `queryValue(_:)` | `String?` | 不存在返回 null/nil |
| 单个请求头 | `header(name)` | `header(_:)` | `String?` | 大小写不敏感 |
| Content-Type | `contentType()` | `contentType` | `String` | 没有则为空串 |
| 请求体（字节） | `body()` | `body` | `byte[]` / `Data` | 空请求体长度 0 |
| 请求体（文本） | `bodyText()` | `bodyText` | `String` | UTF-8 解码 |
| 请求体（base64） | `bodyBase64()` | `bodyBase64` | `String` | 空请求体为空串 |
| 请求体大小 | `bodyBytes()` | `bodyBytes` | `int` / `Int` | = body 长度 |

### `ApiResponse` 完整参考（处理函数的出参）

| 能力 | Android（`ApiResponse`） | iOS（`ApiResponse`） | 说明 |
| --- | --- | --- | --- |
| 底层响应 | `raw()` | `raw` | 更细控制时用 |
| 本次请求 | `request()` | `request` | `ApiRequest` |
| 是否已响应 | `isSent()` | `isSent` | `send*` / `forwardToJs` 后为 true |
| 当前状态码 | `status()` | `status` | 默认 200 |
| 设置状态码 | `setStatus(int)` | `setStatus(_:)` | 100–599，越界忽略 |
| 写一个头 | `setHeader(name, value)` | `setHeader(_:_:)` | 同名覆盖（大小写不敏感） |
| 批量写头 | `setHeaders(map)` | `setHeaders(_:)` | 逐项覆盖 |
| 不存在才写 | `setHeaderIfAbsent(name, value)` | `setHeaderIfAbsent(_:_:)` | 保留默认值 |
| 设置 Content-Type | `setContentType(v)` | `setContentType(_:)` | 已设置则不变 |
| 响应字节体 | `send(byte[])` | `send(Data)` | 二进制安全 |
| 响应文本 | `sendText(String)` | `sendText(_:)` | 补 `text/plain; charset=utf-8` |
| 响应 HTML | `sendHtml(String)` | `sendHtml(_:)` | 补 `text/html; charset=utf-8` |
| 响应 JSON | `sendJson(String)` | `sendJson(_:)` | `json` 必须合法；补 `application/json; charset=utf-8` |
| 空响应 | `sendEmpty(int)` | `sendEmpty(_:)` | 例如 `sendEmpty(204)` |
| 统一错误 | `sendError(status, code, message)` | `sendError(_:_:_:)` | `{"error","code"}` |
| 转交 JS | `forwardToJs()` | `forwardToJs()` | 阻塞等待；调用后不用再 `send*` |

**注意**：

- 处理函数跑在**独立工作线程**（Android：HTTP 工作线程；iOS：全局并发队列），可以放心做阻塞 IO；
- 处理函数必须写出响应（`send*` 或 `forwardToJs()`），否则服务自动回 `500 E_ROUTE_NO_RESPONSE`；
- `forwardToJs()` **之前**设置的响应头会保留；JS 回应里的同名头会覆盖它，状态码/响应体以 JS 为准；
- 原生路由**不能从 JS 删除**，只能开关 —— 要"删掉"就删 `NativeRoutes` 里的注册；
- 原生路由写错（重复 id / 非法 path）**不会让插件加载失败或崩 App**：Android 会 `Log.e`、
  iOS 会 `CAPLog.print` 后继续加载（那条路由不存在，查日志能看到原因）。

## JS 工具函数

除了 `LocalServer`，插件还导出一组纯 JS 工具（不依赖原生，Web 端也能用）。

### base64

| 函数 | 签名 | 说明 |
| --- | --- | --- |
| `textToBase64` | `(text: string) => string` | UTF-8 文本 → base64（发给 `respondToRequest` 前用） |
| `base64ToText` | `(base64: string) => string` | base64 → UTF-8 文本（非法字节用 U+FFFD） |
| `bytesToBase64` | `(bytes: Uint8Array) => string` | 字节 → base64 |
| `base64ToBytes` | `(base64: string) => Uint8Array` | base64 → 字节（非法输入抛 `INVALID_BASE64`） |
| `jsonToBase64` | `(value: unknown) => string` | `JSON.stringify` + UTF-8 → base64 |

### 路由匹配（与原生同一套规则）

| 函数 | 说明 |
| --- | --- |
| `compileRoutePath(pattern)` | 编译 `/api/users/:id` 这类模式，返回 `{ pattern, segments, score }` |
| `matchRoutePath(compiled, path)` | 匹配；命中返回 `params`（可能空对象），不命中返回 `null` |

规则：`/` 分段；`:name` 匹配**一段**；结尾 `*` 匹配**剩余全部**（可 0 段）；其它字面量精确匹配（区分大小写）。

### `createJsRouter(definitions, options?)`

```ts
const router = createJsRouter(
  {
    'GET /api/js/hello': (req) => jsonResponse({ ok: true }),   // 方法 + 路径
    '/api/js/any': (req) => textResponse('any method'),          // 不写方法 = ANY
    'GET /api/js/users/:id': (req) => jsonResponse({ id: req.params.id }),
  },
  { fallback: (req) => textResponse('fallback') },               // 可选：都没命中时
);

router.size;             // 路由数
router.routes;           // 定义键列表
router.match(method, path);      // → { route, method, path, params, handler } | null
await router.respond(payload);   // → RespondToRequestOptions | undefined（undefined = 不自动回应）
```

- 匹配规则与原生一致（`HEAD` 请求也匹配 `GET` 路由；`HEAD` 路由只匹配 HEAD；字面量优先于参数、
  参数优先于通配）；
- `respond()` 会把 `payload` 合并上 JS 路由自己解析出的 `params` 再交给 handler；
- handler 返回 `undefined` / `null` = "我不自动回应"（你可以稍后自己调 `respondToRequest`）。

### 响应构造器

| 函数 | 说明 |
| --- | --- |
| `jsonResponse(body, init?)` | JSON 响应；`body` 会被 `JSON.stringify`；`init: { status?, headers? }` |
| `textResponse(text, init?)` | 文本响应（`text/plain; charset=utf-8`）；`init: { status?, headers? }` |
| `binaryResponse(bytes, contentType, init?)` | 二进制响应（必须给 `contentType`）；`bytes: Uint8Array \| ArrayBuffer` |
| `emptyResponse(status?)` | 空响应（默认 204） |
| `toRespondOptions(requestId, response)` | 把 `JsRouteResponse` 转成 `respondToRequest` 的参数 |

**`JsRouteResponse` 字段**（响应构造器的返回值，也是自定义 handler 可以直接返回的对象）：

| 字段 | 类型 | 默认 | 含义 |
| --- | --- | --- | --- |
| `status` | `number` | `200` | HTTP 状态码 |
| `headers` | `Record<string,string>` | `{}` | 响应头（同名覆盖） |
| `contentType` | `string` | — | 便捷字段：`headers` 里没有 `Content-Type` 时用它 |
| `body` | `string \| Uint8Array \| ArrayBuffer \| null` | — | `string` 按 UTF-8 编码，其它原样发送 |

**谁会产生 `JsRouteResponse`（哪个 API 返回它）**：

- **没有任何 `LocalServer.*` 插件方法返回 `JsRouteResponse`**；`createJsRouter(...)` 也**不返回**它；
- 产生它的只有两类：
  1. **响应构造器** `jsonResponse` / `textResponse` / `binaryResponse` / `emptyResponse`
     —— 它们**构造并返回** `JsRouteResponse`；
  2. **你自己写的 JS 路由 handler** —— `JsRouteHandler` 的返回类型就是
     `JsRouteResponse | void | null`（返回 `undefined` / `null` 表示"我稍后自己回应"）；
- 与它相邻的几个 API 返回的是：

| API | 返回类型 |
| --- | --- |
| `jsonResponse` / `textResponse` / `binaryResponse` / `emptyResponse` | `JsRouteResponse` |
| `yourHandler(req)`（传给 `createJsRouter` 的函数） | `JsRouteResponse \| void \| null`（可 `Promise`） |
| `toRespondOptions(requestId, response)` | `RespondToRequestOptions`（转换用） |
| `createJsRouter(definitions, options?)` | `JsRouter` |
| `router.respond(payload)` | `Promise<RespondToRequestOptions \| undefined>`（`undefined` = 不自动回应） |
| `router.match(method, path)` | `JsRouterMatch \| null` |
| `LocalServer.respondToRequest(options)` | `Promise<RespondToRequestResult>`（`{ ok, reason? }`） |

`JsRouteResponse.body` 支持 `string`（UTF-8）/ `Uint8Array` / `ArrayBuffer` / `null`。

## HTTP 行为

### 路由匹配

- 路径按 `/` 分段；`:name` 匹配**一段**，结尾 `*` 匹配**剩余全部**（可 0 段），其它字面量精确匹配
  （区分大小写）；
- 多条都匹配时按**特异性**取最优：`字面量段×2 + 参数段`，同分取注册更早的；
- `HEAD` 按 `GET` 匹配（详见 [请求方法](#请求方法)）；
- 路径匹配但方法不匹配 → `405` + `Allow` 头（例：`Allow: GET, HEAD`）；
- 路径不匹配 → `404 E_NO_ROUTE`；路由被禁用 → `404 E_ROUTE_DISABLED`；
- 路由 `path` 里不能有 `?` / `#`（它们属于 query/fragment，注册时直接 `INVALID_ROUTE_PATH`）。

插件自带的示例路由（`NativeRoutes`）：

| 方法 | 路径 | 用途 |
| --- | --- | --- |
| `GET` | `/api/health` | 健康检查（原生，写 `X-Server-Platform` / `X-Route-Id` 响应头） |
| `ANY` | `/api/echo` | 回显方法/路径/查询/**请求头**/请求体（原生，调试用） |
| `POST` | `/api/native/upper` | 请求体转大写（原生） |
| `GET` | `/api/users/:id` | 路径参数示例（原生） |
| `GET` | `/api/native/headers` | 读请求头 + 写响应头（原生） |
| `ANY` | `/api/js/*` | 转交给 JS（原生路由 → `forwardToJs`） |

### 静态文件服务

- 目录请求会自动补 `/`（`302`）；
- 只支持 `GET` / `HEAD`（其它 → `405` + `Allow: GET, HEAD`）；
- `Range` 只支持**单段**；非法区间 → `416` + `Content-Range: bytes */<size>`；
- 隐藏文件（`.` 开头）默认不输出；`showHidden: true` 时直接访问和目录列表都可见；
- 路径会解码 + 规范化 + 解析软链，**逃出根目录的一律 404**（`..` 直接 `400 E_BAD_PATH`）；
  index 文件（`indexFiles`）与 SPA 回退也会做同样的软链包含检查（根目录里指向外部的软链不会被服务），
  `indexFiles` 只接受纯文件名（含 `/`、`\`、`.`、`..` 的项被忽略）；
- 响应头：`Content-Type`、`Content-Length`、`Cache-Control`、`Accept-Ranges`、`Last-Modified`；
- 不可读的文件按 `404` 处理（不会回 500，也不会发一半响应）；
- 每个连接只处理一个请求（`Connection: close`），但**多个连接并发**处理。

### 请求体

- 只支持 `Content-Length`；`Transfer-Encoding: chunked` → `411 E_LENGTH_REQUIRED`；
- `Content-Length` 不是合法非负整数 → `400 E_BAD_REQUEST`（不会当成 0 继续）；
- 支持 `Expect: 100-continue`：客户端（curl 传大 body 时）先只发头，服务端回 `100 Continue` 后再读 body；
- 超过 `maxBodyBytes` → `413 E_PAYLOAD_TOO_LARGE`（读 body 之前就拒绝）；
- **按 `Content-Length` 截断**：客户端多发 / 粘包的字节会被忽略，处理函数拿到的 `body`
  长度永远等于声明的 `Content-Length`（不会把后续请求的字节混进来）；
- 请求体以 base64 交给 JS（二进制安全），同时给出 `bodyBytes`。

### 响应体与状态码

- `204` / `304` / `1xx` **不发送响应体**（即使处理函数设置了 body），`Content-Length: 0`；
- `HEAD` 不发送 body，但 `Content-Length` 是"GET 时 body 的真实长度"；
- `Connection: close` 由服务端统一写；`Content-Length` 由服务端按实际 body 计算，
  处理函数写的同名头会被忽略。

### JS 转发

```
原生工作线程 ── notifyListeners("requestReceived") ──▶ JS
      ▲                                                │
      └──────── respondToRequest({ bodyBase64, headers }) ◀──┘
```

- 没有 `requestReceived` 监听者 → `503 E_NO_JS_LISTENER`（不用等 30s）；
- 超过 `jsTimeoutMs` 没回应 → `504 E_JS_TIMEOUT`；
- 停服务时还没回应的 → `503 E_SERVER_STOPPED`；
- 同一个 `requestId` 只能回应一次（第二次 → `reason: 'ALREADY_RESPONDED'`）；
- **JS 同步/提前回应也是安全的**：即使 `respondToRequest()` 比原生工作线程进入等待更早，
  响应也会被正确写出（不会偶发 `503`）；
- `respondToRequest()` 的参数校验（非法 base64 / 状态码 / 头）失败时不会写出响应，
  客户端最终拿到 `504`。

## 错误码

### 1）插件方法 `reject` 的 `code`

`startStaticServer` / `startApiServer` / `addRoute` / `setRouteEnabled` / `removeRoute` /
`respondToRequest` 失败时，`catch` 到的 `error.code` 是下面之一：

| code | 触发场景 |
| --- | --- |
| `E_INVALID_ROOT` | `rootDir` 缺失 / 不是绝对路径 / 不存在 / 不是目录 / 不可读 |
| `E_INVALID_HOST` | `host` 不是 `127.0.0.1` / `::1` / `localhost` / `0.0.0.0` |
| `E_INVALID_PORT` | 端口不在 0–65535 |
| `E_PORT_IN_USE` | 端口被占用（bind 失败） |
| `E_INVALID_ACCESS_CONTROL` | 例如 `requireToken: true` 但 `tokens` 为空 |
| `E_INVALID_HEADER` | 启动参数里的 `headers` 键/值非法；或 `cacheControl` 含 CR/LF |
| `E_SERVER_NOT_RUNNING` | 调 `addRoute` 时 API 服务没启动 |
| `E_NOT_FOUND` | `setRouteEnabled` 的 `routeId` 不存在；`startApiServer` 的 `disabledRoutes` 里有未知 id |
| `E_INVALID_ROUTE_ID` | 缺少 `routeId` |
| `E_INVALID_REQUEST_ID` | 缺少 `requestId` |
| `INVALID_ROUTE` | `routes` 数组元素不是对象 |
| `INVALID_ROUTE_PATH` | 路由 `path` 非法（不以 `/` 开头、含 `?`/`#`、`*` 不在最后、参数名不合法、太长） |
| `INVALID_ROUTE_METHOD` | 路由 `method` 不在允许列表 |
| `DUPLICATE_ROUTE_ID` | 路由 `id` 重复 |
| `DUPLICATE_ROUTE` | `method + path` 与已有路由完全重复 |
| `E_START_FAILED` | 其它启动失败（含 iOS 的监听器启动失败） |

### 2）HTTP 响应体里的 `code`

所有错误响应都是 `{ "error": "人类可读说明", "code": "E_..." }`。

| code | HTTP 状态 | 含义 / 客户端怎么处理 |
| --- | --- | --- |
| `E_BAD_REQUEST` | 400 | 请求行/请求头/方法格式非法、`Content-Length` 非法，或请求头在 EOF 前没读完 |
| `E_BAD_PATH` | 400 | 路径的百分号编码非法，或含 `..`（路径穿越） |
| `E_BAD_BODY` | 400 | 请求体没达到 `Content-Length` 就 EOF（客户端提前断开/少发） |
| `E_HEADERS_TOO_LARGE` | 431 | 请求头行数 / 单行长度 / 总量超限 |
| `E_LENGTH_REQUIRED` | 411 | 用了 `Transfer-Encoding: chunked`（不支持），请改用 `Content-Length` |
| `E_PAYLOAD_TOO_LARGE` | 413 | 请求体超过 `maxBodyBytes`（或 1 GiB 硬上限） |
| `E_REQUEST_TIMEOUT` | 408 | 读请求超过 20 秒（连接空闲/慢速攻击） |
| `E_RANGE_NOT_SATISFIABLE` | 416 | Range 非法；响应带 `Content-Range: bytes */<size>`，可据此重发 |
| `E_NOT_FOUND` | 404 | 静态文件不存在 / 目录没有 index（静态服务） |
| `E_METHOD_NOT_ALLOWED` | 405 | 路径匹配但方法不允许；看 `Allow` 头 |
| `E_NO_ROUTE` | 404 | API 服务没有匹配的路由（路径完全没命中） |
| `E_ROUTE_DISABLED` | 404 | 路由存在但被 `setRouteEnabled(false)` 禁用 |
| `E_ORIGIN_DENIED` | 403 | 请求的 `Origin` 不在白名单（预检也一样） |
| `E_UNAUTHORIZED` | 401 | 缺少或错误的 token；看 `WWW-Authenticate: Bearer` |
| `E_NO_JS_LISTENER` | 503 | 没有 `requestReceived` 监听者（先 `addListener` 再启服务） |
| `E_JS_TIMEOUT` | 504 | JS 在 `jsTimeoutMs` 内没有 `respondToRequest` |
| `E_JS_FORWARD_FAILED` | 503 | 转发被中止（非停服原因） |
| `E_SERVER_STOPPED` | 503 | 服务停止时请求还没处理完 |
| `E_ROUTE_NO_RESPONSE` | 500 | 原生处理函数没写响应（忘了 `send*` / `forwardToJs`） |
| `E_FORWARD_UNAVAILABLE` | 503 | 该响应对象没有转交 JS 的能力（正常不会出现） |

**平台专属**（只在 Android 出现，因为 Swift 的处理函数不会抛异常）：

| code | HTTP 状态 | 含义 |
| --- | --- | --- |
| `E_HANDLER_FAILED` | 500 | 原生处理函数抛了异常（详细堆栈在 logcat） |
| `E_SERVER_ERROR` | 500 | API/静态服务内部未捕获异常 |
| `E_JS_DELIVERY_FAILED` | 503 | 向 WebView 派发事件失败 |

## 安全与边界

- **默认只绑 `127.0.0.1`**：只有本机（本 App / 同设备的其它进程）能访问；
- `host: '0.0.0.0'` 会**暴露到局域网**：Android 不需要额外权限；iOS 需要 Info.plist 里的
  `NSLocalNetworkUsageDescription`，首次连接会弹本地网络权限。**生产环境默认不要开**；
- ACL 只是"够用就好"的隔离，不是公网级鉴权（见 [ACL](#访问控制acl)）；
- iOS 的 `rootDir` 必须在 App 沙盒内（Documents / Library / tmp）—— 系统本身就不允许读外面；
- 静态服务会解析软链并检查是否仍在根目录内，指向外面的软链不会被服务；
- 请求头 / 请求体 / 并发连接都有上限；WebSocket 还有单条消息上限（`maxMessageBytes` 默认 32 MiB、硬上限 64 MiB）、
  连接上限（`maxConnections` 默认 16、范围 1–64）与 20 秒握手超时；
- **后台**：WebView 被挂起时 JS 处理器不会执行（转交 JS 的请求会超时）；原生路由不依赖 WebView，
  但 iOS 上整个进程被挂起后端口也不可用。WebSocket 同理：WebView 挂起时转交 JS 的连接收不到
  `wsMessage` / `wsClose` 事件（原生路由不依赖 WebView；事件恢复后会不会补发取决于 WebView 的 JS 引擎）。

## 验证状态与测试

| 环境 | App 内探针 | 宿主 HTTP E2E | 宿主 WS E2E |
| --- | --- | --- | --- |
| **Android 真机**（Redmi K30S / Android 10 / arm64，`32e93a6d`） | 53/53 | 50/50 | 25/25 |
| **Android 模拟器**（Pixel_6 / x86_64 / API 36） | 53/53 | 50/50 | 25/25 |
| **iOS 模拟器**（GitHub Actions `ios.yml`：编译 + autotest + 宿主 E2E） | 53/53 | 50/50 | 25/25 |
| **Web 浏览器** | 服务方法抛 `UNAVAILABLE`（纯 JS 工具可用） | — | — |

E2E 覆盖：静态 index / HEAD / Range（含 suffix、非数字 end 的 416）/ 404 / 路径穿越（原文 + `%2e%2e`）/
隐藏文件 / 中文路径 / 1 MiB 文件 SHA-256 / 405 / CORS 放行与拒绝；API 的 token（header + query）/
Origin 白名单 / 预检（含自定义请求头回显）/ 405+Allow / 禁用路由 / 404 / JS 转发 JSON /
动态路由 / UTF-8 / 204（含 body 抑制）/ **HEAD-only 路由** / **请求体按 Content-Length 截断** /
**请求头超限 431** / **同名（大小写不同）响应头去重** / **Expect: 100-continue** /
请求头与响应头（原生 + JS 双向）/ 256 KiB 二进制回环 / JS 超时 504 / 411 / 413 / 8 并发。

**WebSocket E2E**（`scripts/e2e-ws.mjs`，裸 socket 客户端，25 项）：握手拒绝（非升级请求 / 错误 Origin /
无 token / 错误版本 426 / POST 405 / 未知路由 404 / 禁用路由 404）；101 与 `Sec-WebSocket-Accept`；
文本与二进制回显、70 KB 大消息（64 位长度）、分片重组、ping→pong、close 握手、`:param` 路由、握手信息路由；
JS 转发（文本 / 二进制回显、连接即欢迎、服务端 close 4000、停服务时 1001 并拒绝新连接）；
协议错误（未 mask 1002、超长 1009、非法 UTF-8 1007、非法 close code 1002）；4 并发连接。

**真机 UI 走查**（2026-12-19 晚，普通构建，非 autotest）：在 `/local-server` 页面用 UI 启动 WebSocket（18092）→
Node 客户端验证 UI 的 `ui-ws-echo` 文本 / 二进制回显、`ui-ws-welcome` 欢迎语、原生 `/ws/echo`；
UI 的路由「启用/禁用 / 添加 / 删除」、token ACL（无 token → 拒绝、正确 token → 通过）、
「用此连接」+ 发送框 `wsSend`、停止（客户端收到 1001 `server stopping`）逐项通过；
「自检」按钮 53/53，之后页面监听恢复；「全部停止」→ 再用 UI 启动静态 / API / WebSocket → 宿主 curl / WS 客户端均正常。
另外用 Node 内置 WebSocket 做的探索测试：空文本 / 空二进制 / 100 KB 二进制回显、无 code 的 close（1005）、
带 reason 的 close、未知路由拒绝，全部通过（未做进探针计数）。
注：普通页面的「自检」按钮会执行 `removeAllListeners()` 隔离页面 / 探针两套监听（详见下节）；
要跑宿主 E2E 请用 **autotest 构建**（`VITE_AUTOTEST=1 VITE_AUTOTEST_ONLY=localserver`），探针会把服务留在 18090–18092。

```bash
# 只测 JS 工具（不需要设备）
cd plugins/capacitor-local-server && npm run selftest

# 真机 autotest（App 启动后自动跑探针；三个服务留在 18090 / 18091 / 18092）
VITE_AUTOTEST=1 VITE_AUTOTEST_ONLY=localserver npx vite build
npx cap sync android && (cd android && ./gradlew assembleDebug)

# 宿主侧 HTTP E2E（App 里的探针会先把服务留在 18090/18091）
adb -s <serial> forward tcp:18090 tcp:18090
adb -s <serial> forward tcp:18091 tcp:18091
node plugins/capacitor-local-server/scripts/e2e-http.mjs

# 宿主侧 WebSocket E2E（探针把 WebSocket 服务留在 18092）
adb -s <serial> forward tcp:18092 tcp:18092
node plugins/capacitor-local-server/scripts/e2e-ws.mjs
```

## 已知限制 / 暂不修复

- **HTTP/1.1 keep-alive 未实现**（每个连接一个请求，`Connection: close`）；
- **只支持单段 Range**，不支持 multipart ranges / `If-Range`；
- **没有 gzip / 压缩**（本地回环带宽足够）；
- **HTTP/2 不支持**；WebSocket 支持 RFC 6455 子集，但**不支持子协议（Sec-WebSocket-Protocol）与扩展**
  （permessage-deflate 等）、没有服务端主动 ping 心跳（客户端 ping 会自动 pong；保活可在应用层自己发消息）；
- **请求体必须带 `Content-Length`**（chunked 不支持）；
- **base64 走桥**：大响应体内存翻倍，插件不设上限但**不建议**超过几 MB；
- **iOS 真机未回归**（CI 只跑模拟器）；
- 路由表在**插件实例**里：Activity 重建（旋转等）后 JS 路由会丢、原生路由启用状态回到默认；
- `OPTIONS` 被 CORS 预检占用，不能用作业务路由。

## 与其它插件的分工

| 需求 | 用哪个 |
| --- | --- |
| 选目录 / 读写文件 / 权限 | [`capacitor-native-files`](../capacitor-native-files/) |
| 把目录通过 HTTP 暴露 / 写 API / WebSocket 实时通信 | **本插件** |
| 大文件高速上传下载（流式、不经桥） | [`capacitor-data-channel`](../capacitor-data-channel/) |
| 在设备上跑 Linux / Python | [`capacitor-linux`](../capacitor-linux/) / [`capacitor-python`](../capacitor-python/) |

## 真机 UI 示例（LocalServerPlayground）

仓库 App 里的「本地服务实验台」页面（路由 `/local-server`，源码
[`src/views/LocalServerPlayground.vue`](../../src/views/LocalServerPlayground.vue)，本节末尾有完整源码）
是给真机用的 UI 示例区，完全用插件公开 API 实现：

- **静态文件服务 / API 服务 / WebSocket 服务**三张卡片：端口、ACL（Origin 白名单、token）、启动 / 停止；
  顶部状态条显示 `static:端口 · api:端口 · ws:端口`；「全部停止」会依次停掉三个服务（也可以单独停任一个）；
- **路由表**（HTTP）与 **WebSocket 路由表**：启用开关、删除 JS 路由、动态添加 JS 路由；
  WebSocket 路由表还显示连接数 / 活跃连接 / 消息数 / 失败数；
- **WebSocket 连接 / 消息面板**：列出 `wsConnection` / `wsMessage` / `wsClose` 事件；
  点事件上的「用此连接」把 connectionId 填进发送框，输入文本点「发送」→ `wsSend`；
- **WebSocket 示例监听**（页面 mounted 时注册 `wsConnection` / `wsMessage` / `wsClose`）：
  点「启动」会带两条 JS 路由：
  - `ui-ws-echo` → `/ws/js/echo`：文本原样回显、二进制用 `bodyBase64` 原样回显；
  - `ui-ws-welcome` → `/ws/js/welcome`：连接建立时主动 `wsSend` 一条 `welcome, <对端地址>`；
  电脑上 `adb forward tcp:18092 tcp:18092` 后
  `npx wscat -c 'ws://127.0.0.1:18092/ws/js/echo?access_token=demo-token'`
  （UI 里勾了「要求 token」时）就能玩；原生示例路由 `/ws/echo`、`/ws/hello/:name`、`/ws/info` 也在，不经过 JS；
- **「自检」按钮**：跑一遍 `runLocalServerProbe()`（同 autotest 的 53 项探针），报告显示在页面顶部（逐项 ✓/✗）；
  - **普通页面**：跑之前会 `removeAllListeners()` 暂时清掉页面自己的监听，跑完再重新注册
    （否则页面 router 和探针 router 会同时回同一条 `/api/js/hello`，宿主 E2E 的并发一致性检查会看到两种响应体）；
    探针启动的服务与配置会保留，想回 UI 自己的端口 / ACL / 路由：先「全部停止」再重新「启动」；
  - **autotest 页面**（`VITE_AUTOTEST=1`）：只跑探针、**不动**监听 —— 探针留下静态 18090 / API 18091 / WS 18092 给宿主 E2E；
- 静态服务的「启动」会先用 `capacitor-native-files` 往 App 文档目录写 4 个示例文件（index.html / hello.txt / sub/index.html / data.json）；
- UI 里的 WebSocket 消息上限默认填 **256 KB**（示例值，保持手机内存友好）；插件 API 自己的默认 `maxMessageBytes` 是 32 MiB。

> UI 是示例不是生产前端：只做了本地回环演示必需的控件；错误码、二进制 `wsSend` 等完整能力看上面的 API 章节。
> 页面完整源码见下节（`<style>` 省略）；在本仓库 App 里打开「Local Server」入口即可真机试用。

## 使用例

```vue
<template>
  <div class="ls">
    <header class="bar">
      <h1>本地服务实验台</h1>
      <router-link class="navlink" to="/">← 首页</router-link>
      <router-link class="navlink" to="/plugin-test">插件测试</router-link>
      <span class="chip" :class="staticInfo.running || apiInfo.running || wsInfo.running ? 'ok' : ''">
        {{ staticInfo.running ? 'static:' + staticInfo.port : 'static:off' }}
        ·
        {{ apiInfo.running ? 'api:' + apiInfo.port : 'api:off' }}
        ·
        {{ wsInfo.running ? 'ws:' + wsInfo.port : 'ws:off' }}
      </span>
      <span class="meta">{{ platform }}</span>
      <span class="spacer" />
      <button class="btn" :disabled="selftestRunning" @click="runSelfTest">
        {{ selftestRunning ? '自检中…' : '自检' }}
      </button>
      <button class="btn" @click="stopAll">全部停止</button>
    </header>

    <main class="body">
      <div v-if="toast" class="toast" :class="toastKind">{{ toast }}</div>

      <section v-if="report" class="card report" :class="report.ok ? 'pass' : 'fail'">
        <div class="card-head">
          <strong>{{ report.ok ? 'SELF-TEST PASS' : 'SELF-TEST FAIL' }}</strong>
          <span class="meta">{{ report.elapsedMs }} ms · {{ report.platform }}</span>
          <span class="spacer" />
          <button class="btn" @click="report = null">关闭</button>
        </div>
        <ul class="checks">
          <li v-for="(value, name) in report.checks" :key="name" :class="value ? 'pass' : 'fail'">
            <span class="mark">{{ value ? '✓' : '✗' }}</span>
            <span class="name">{{ name }}</span>
          </li>
        </ul>
        <p v-if="report.failed && report.failed.length" class="mono fail-text">
          failed: {{ report.failed.join(', ') }}
        </p>
      </section>

      <div class="grid">
        <!-- ------------------------------------------------ 静态文件服务 -->
        <section class="card">
          <div class="card-head">
            <strong>静态文件服务</strong>
            <span class="chip" :class="staticInfo.running ? 'ok' : ''">{{ staticInfo.running ? 'running' : 'stopped' }}</span>
            <span class="spacer" />
            <button class="btn" @click="fillAppDir">用 App 目录</button>
          </div>
          <label class="field">
            <span>rootDir（设备绝对路径）</span>
            <input v-model="staticForm.rootDir" class="input mono" placeholder="/data/user/0/<pkg>/files/..." />
          </label>
          <div class="row">
            <label class="field small">
              <span>端口</span>
              <input v-model.number="staticForm.port" class="input" type="number" min="0" max="65535" />
            </label>
            <label class="check"><input v-model="staticForm.directoryListing" type="checkbox" /> 目录列表</label>
            <label class="check"><input v-model="staticForm.spaFallback" type="checkbox" /> SPA 回退</label>
            <label class="check"><input v-model="staticForm.showHidden" type="checkbox" /> 隐藏文件</label>
          </div>
          <label class="field">
            <span>只允许这些 Origin 访问（逗号分隔；留空 = 允许所有）</span>
            <input v-model="staticForm.origins" class="input mono" placeholder="http://localhost, capacitor://localhost" />
          </label>
          <div class="actions">
            <button class="btn primary" :disabled="staticBusy" @click="startStatic">启动</button>
            <button class="btn" :disabled="staticBusy" @click="stopStatic">停止</button>
          </div>
          <dl class="info">
            <div><dt>baseUrl</dt><dd class="mono">{{ staticInfo.baseUrl || '—' }} <a v-if="staticInfo.baseUrl" href="#" @click.prevent="copy(staticInfo.baseUrl)">复制</a></dd></div>
            <div><dt>rootPath</dt><dd class="mono ellipsis">{{ staticInfo.rootPath || '—' }}</dd></div>
            <div><dt>请求 / 字节</dt><dd>{{ staticInfo.requests }} / {{ staticInfo.bytesServed }}</dd></div>
            <div><dt>Range / 缓存</dt><dd>{{ staticInfo.enableRange ? 'on' : 'off' }} · {{ staticInfo.cacheControl }}</dd></div>
          </dl>
          <p class="hint">
            用电脑访问：<code>adb forward tcp:{{ staticInfo.port || 18090 }} tcp:{{ staticInfo.port || 18090 }}</code>
            然后浏览器打开 <code>http://127.0.0.1:{{ staticInfo.port || 18090 }}/</code>
          </p>
        </section>

        <!-- ------------------------------------------------ API 服务 -->
        <section class="card">
          <div class="card-head">
            <strong>API 服务</strong>
            <span class="chip" :class="apiInfo.running ? 'ok' : ''">{{ apiInfo.running ? 'running' : 'stopped' }}</span>
            <span class="spacer" />
            <span class="meta">路由 {{ apiInfo.routeCount }}</span>
          </div>
          <div class="row">
            <label class="field small">
              <span>端口</span>
              <input v-model.number="apiForm.port" class="input" type="number" min="0" max="65535" />
            </label>
            <label class="field small">
              <span>JS 超时 (ms)</span>
              <input v-model.number="apiForm.jsTimeoutMs" class="input" type="number" min="1000" />
            </label>
            <label class="field small">
              <span>请求体上限 (MB)</span>
              <input v-model.number="apiForm.maxBodyMb" class="input" type="number" min="1" />
            </label>
          </div>
          <div class="row">
            <label class="check"><input v-model="apiForm.requireToken" type="checkbox" /> 要求 token</label>
            <label class="field grow">
              <span>token（逗号分隔）</span>
              <input v-model="apiForm.tokens" class="input mono" :disabled="!apiForm.requireToken" />
            </label>
          </div>
          <label class="field">
            <span>只允许这些 Origin（逗号分隔；留空 = 允许所有）</span>
            <input v-model="apiForm.origins" class="input mono" placeholder="http://localhost" />
          </label>
          <div class="actions">
            <button class="btn primary" :disabled="apiBusy" @click="startApi">启动</button>
            <button class="btn" :disabled="apiBusy" @click="stopApi">停止</button>
          </div>
          <dl class="info">
            <div><dt>baseUrl</dt><dd class="mono">{{ apiInfo.baseUrl || '—' }} <a v-if="apiInfo.baseUrl" href="#" @click.prevent="copy(apiInfo.baseUrl)">复制</a></dd></div>
            <div><dt>路由 启用/总</dt><dd>{{ apiInfo.enabledRouteCount }} / {{ apiInfo.routeCount }}（原生 {{ apiInfo.nativeRouteCount }} · JS {{ apiInfo.jsRouteCount }}）</dd></div>
            <div><dt>请求 / 等 JS</dt><dd>{{ apiInfo.requests }} / {{ apiInfo.pendingJsRequests }}</dd></div>
            <div><dt>ACL</dt><dd>{{ apiInfo.accessControl && apiInfo.accessControl.requireToken ? 'token' : 'open' }} · {{ (apiInfo.accessControl && apiInfo.accessControl.allowedOrigins || []).join(',') || 'any origin' }}</dd></div>
          </dl>
          <p class="hint">
            示例：<code>curl -H "Authorization: Bearer {{ apiForm.tokens || 'TOKEN' }}" http://127.0.0.1:{{ apiInfo.port || 18091 }}/api/health</code>
          </p>
        </section>
      </div>

      <!-- ------------------------------------------------ WebSocket 服务 -->
      <section class="card">
        <div class="card-head">
          <strong>WebSocket 服务</strong>
          <span class="chip" :class="wsInfo.running ? 'ok' : ''">{{ wsInfo.running ? 'running' : 'stopped' }}</span>
          <span class="spacer" />
          <span class="meta">连接 {{ wsInfo.activeConnections }}/{{ wsInfo.connections }} · 消息 {{ wsInfo.messagesReceived }}/{{ wsInfo.messagesSent }}</span>
        </div>
        <div class="row">
          <label class="field small">
            <span>端口</span>
            <input v-model.number="wsForm.port" class="input" type="number" min="0" max="65535" />
          </label>
          <label class="field small">
            <span>消息上限 (KB)</span>
            <input v-model.number="wsForm.maxMessageKb" class="input" type="number" min="1" />
          </label>
        </div>
        <div class="row">
          <label class="check"><input v-model="wsForm.requireToken" type="checkbox" /> 要求 token</label>
          <label class="field grow">
            <span>token（逗号分隔）</span>
            <input v-model="wsForm.tokens" class="input mono" :disabled="!wsForm.requireToken" />
          </label>
        </div>
        <label class="field">
          <span>只允许这些 Origin（逗号分隔；留空 = 允许所有）</span>
          <input v-model="wsForm.origins" class="input mono" placeholder="http://localhost" />
        </label>
        <div class="actions">
          <button class="btn primary" :disabled="wsBusy" @click="startWs">启动</button>
          <button class="btn" :disabled="wsBusy" @click="stopWs">停止</button>
        </div>
        <dl class="info">
          <div><dt>baseUrl</dt><dd class="mono">{{ wsInfo.baseUrl || '—' }} <a v-if="wsInfo.baseUrl" href="#" @click.prevent="copy(wsInfo.baseUrl)">复制</a></dd></div>
          <div><dt>路由 启用/总</dt><dd>{{ wsInfo.enabledRouteCount }} / {{ wsInfo.routeCount }}（原生 {{ wsInfo.nativeRouteCount }} · JS {{ wsInfo.jsRouteCount }}）</dd></div>
          <div><dt>ACL</dt><dd>{{ wsInfo.accessControl && wsInfo.accessControl.requireToken ? 'token' : 'open' }} · {{ (wsInfo.accessControl && wsInfo.accessControl.allowedOrigins || []).join(',') || 'any origin' }}</dd></div>
        </dl>
        <p class="hint">
          启动后默认注册两条 JS 路由：<code>/ws/js/echo</code>（文本 / 二进制回显）与 <code>/ws/js/welcome</code>（连接即发送欢迎）。
          电脑试用：<code>adb forward tcp:{{ wsInfo.port || 18092 }} tcp:{{ wsInfo.port || 18092 }}</code>，
          然后 <code>npx wscat -c ws://127.0.0.1:{{ wsInfo.port || 18092 }}/ws/js/echo?access_token={{ wsForm.tokens || 'demo-token' }}</code>。
        </p>
      </section>

      <!-- ------------------------------------------------ 路由表 -->
      <section class="card">
        <div class="card-head">
          <strong>路由（{{ routes.length }}）</strong>
          <span class="spacer" />
          <button class="btn" @click="refreshRoutes">刷新</button>
        </div>
        <div class="table-wrap">
          <table class="table">
            <thead>
              <tr>
                <th>id</th><th>方法</th><th>路径</th><th>来源</th><th>启用</th><th>请求</th><th>失败</th><th />
              </tr>
            </thead>
            <tbody>
              <tr v-for="route in routes" :key="route.id">
                <td class="mono">{{ route.id }}</td>
                <td>{{ route.method }}</td>
                <td class="mono">{{ route.path }}</td>
                <td><span class="tag" :class="route.source">{{ route.source }}</span></td>
                <td>
                  <input type="checkbox" :checked="route.enabled" @change="toggleRoute(route, $event.target.checked)" />
                </td>
                <td>{{ route.requests }}</td>
                <td>{{ route.failures }}</td>
                <td>
                  <button v-if="route.source === 'js'" class="link danger" @click="deleteRoute(route)">删除</button>
                  <span v-else class="meta">—</span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <div class="row add">
          <select v-model="addForm.method" class="input small">
            <option v-for="method in methods" :key="method" :value="method">{{ method }}</option>
          </select>
          <input v-model="addForm.path" class="input mono grow" placeholder="/api/js/my-route（支持 :param 与结尾 *）" />
          <input v-model="addForm.id" class="input mono" placeholder="id（可留空）" />
          <button class="btn" :disabled="!apiInfo.running" @click="addRoute">添加 JS 路由</button>
        </div>
        <p class="hint">
          原生路由（source=native）写在 <code>NativeRoutes.java</code> / <code>NativeRoutes.swift</code>，
          JS 侧只能开关、不能删除；JS 路由在停服后会被移除。
        </p>
      </section>

      <!-- ------------------------------------------------ WebSocket 路由表 -->
      <section class="card">
        <div class="card-head">
          <strong>WebSocket 路由（{{ wsRoutes.length }}）</strong>
          <span class="spacer" />
          <button class="btn" @click="refreshWsRoutes">刷新</button>
        </div>
        <div class="table-wrap">
          <table class="table">
            <thead>
              <tr>
                <th>id</th><th>路径</th><th>来源</th><th>启用</th><th>连接</th><th>活跃</th><th>消息</th><th>失败</th><th />
              </tr>
            </thead>
            <tbody>
              <tr v-for="route in wsRoutes" :key="route.id">
                <td class="mono">{{ route.id }}</td>
                <td class="mono">{{ route.path }}</td>
                <td><span class="tag" :class="route.source">{{ route.source }}</span></td>
                <td>
                  <input type="checkbox" :checked="route.enabled" @change="toggleWsRoute(route, $event.target.checked)" />
                </td>
                <td>{{ route.connections }}</td>
                <td>{{ route.activeConnections }}</td>
                <td>{{ route.messagesReceived }}</td>
                <td>{{ route.failures }}</td>
                <td>
                  <button v-if="route.source === 'js'" class="link danger" @click="deleteWsRoute(route)">删除</button>
                  <span v-else class="meta">—</span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <div class="row add">
          <input v-model="wsAddForm.path" class="input mono grow" placeholder="/ws/js/my-route（支持 :param 与结尾 *）" />
          <input v-model="wsAddForm.id" class="input mono" placeholder="id（可留空）" />
          <button class="btn" :disabled="!wsInfo.running" @click="addWsRoute">添加 JS 路由</button>
        </div>
        <p class="hint">
          原生 WebSocket 路由写在 <code>NativeWsRoutes.java</code> / <code>NativeWsRoutes.swift</code>（<code>ws.echo</code>、<code>ws.hello/:name</code>、<code>ws.info</code>、<code>ws.js/*</code>）。
          JS 路由在停服后会被移除；原生路由只能开关、不能删除。
        </p>
      </section>

      <div class="grid">
        <!-- ------------------------------------------------ 请求日志 -->
        <section class="card">
          <div class="card-head">
            <strong>请求日志（{{ logs.length }}）</strong>
            <span class="spacer" />
            <button class="btn" @click="logs = []">清空</button>
          </div>
          <ul class="logs">
            <li v-for="(entry, index) in logs.slice().reverse()" :key="index">
              <span class="tag" :class="entry.status < 400 ? 'ok' : 'fail'">{{ entry.status }}</span>
              <span class="mono">{{ entry.method }} {{ entry.path }}</span>
              <span class="meta">{{ entry.server }}</span>
              <span v-if="entry.routeId" class="meta">{{ entry.routeId }}</span>
              <span v-if="entry.forwardedToJs" class="tag js">js</span>
              <span class="spacer" />
              <span class="meta">{{ entry.durationMs }}ms · {{ entry.bytes }}B</span>
            </li>
            <li v-if="!logs.length" class="meta empty">还没有请求（用 curl 或点上面的「自检」）</li>
          </ul>
        </section>

        <!-- ------------------------------------------------ JS 转发示例 -->
        <section class="card">
          <div class="card-head">
            <strong>JS 处理请求</strong>
            <span class="chip" :class="handlerReady ? 'ok' : ''">{{ handlerReady ? 'listening' : 'off' }}</span>
          </div>
          <p class="hint">
            页面注册了 <code>requestReceived</code> 监听，并用 <code>createJsRouter</code> 处理：
            <code>GET /api/js/hello</code>、<code>POST /api/js/echo</code>（二进制回环）、
            <code>GET /api/js/text</code>、<code>GET /api/js/empty</code>。
          </p>
          <ul class="logs">
            <li v-for="(req, index) in forwarded.slice().reverse()" :key="index">
              <span class="tag js">js</span>
              <span class="mono">{{ req.method }} {{ req.path }}</span>
              <span class="meta">{{ req.bodyBytes }}B</span>
              <span class="spacer" />
              <span class="meta">{{ req.routeId }}</span>
            </li>
            <li v-if="!forwarded.length" class="meta empty">还没有转交给 JS 的请求</li>
          </ul>
          <p class="hint">
            超过 <code>jsTimeoutMs</code> 没回应 → 客户端收到 <code>504 E_JS_TIMEOUT</code>；
            没有监听者时 → <code>503 E_NO_JS_LISTENER</code>。
          </p>
        </section>
      </div>

      <!-- ------------------------------------------------ WebSocket 连接 / 消息 -->
      <section class="card">
        <div class="card-head">
          <strong>WebSocket 连接 / 消息（{{ wsEvents.length }}）</strong>
          <span class="chip" :class="wsHandlerReady ? 'ok' : ''">{{ wsHandlerReady ? 'listening' : 'off' }}</span>
          <span class="spacer" />
          <button class="btn" @click="wsEvents = []">清空</button>
        </div>
        <ul class="logs">
          <li v-for="(item, index) in wsEvents.slice().reverse()" :key="index">
            <span class="tag" :class="item.kind === 'open' ? 'js' : (item.kind === 'close' ? 'fail' : 'ok')">{{ item.kind }}</span>
            <span class="mono">{{ item.connectionId }}</span>
            <span class="meta">{{ item.routeId }}</span>
            <span class="mono">{{ item.text }}</span>
            <span class="spacer" />
            <button class="link" @click="useConnection(item.connectionId)">用此连接</button>
          </li>
          <li v-if="!wsEvents.length" class="meta empty">还没有 WebSocket 事件（用 wscat 连一条 /ws/js/echo 试试）</li>
        </ul>
        <div class="row add">
          <input v-model="wsSay.connectionId" class="input mono grow" placeholder="connectionId（点上面「用此连接」自动填入）" />
          <input v-model="wsSay.text" class="input mono grow" placeholder="要发送的文本" />
          <button class="btn" :disabled="!wsSay.connectionId" @click="sendWsText">发送</button>
        </div>
        <p class="hint">
          本页注册了 <code>wsConnection</code> / <code>wsMessage</code> / <code>wsClose</code> 监听：<code>ui-ws-echo</code> 路由把收到的消息原样发回，
          <code>ui-ws-welcome</code> 在连接建立时主动发一条欢迎消息。原生示例路由（<code>/ws/echo</code> 等）不经过 JS。
        </p>
      </section>

      <section class="card">
        <div class="card-head"><strong>怎么用</strong></div>
        <ol class="steps">
          <li>给别人用之前，先在 <code>NativeRoutes.java</code> / <code>NativeRoutes.swift</code> 里加原生路由。</li>
          <li>静态服务只接受<strong>设备上的绝对路径</strong>；选目录请用 <code>capacitor-native-files</code>，把路径传进来。</li>
          <li>服务只绑 <code>127.0.0.1</code>；要从电脑访问就 <code>adb forward tcp:端口 tcp:端口</code>。
            需要局域网访问时传 <code>host: '0.0.0.0'</code>（安全后果自负）。</li>
          <li>转交 JS 的响应体是 <strong>base64</strong>；文本用 <code>textToBase64()</code>，
            路由表可以用 <code>createJsRouter()</code>。大文件不要走桥，用静态服务或 capacitor-data-channel。</li>
        </ol>
      </section>
    </main>
  </div>
</template>

<script>
import { Capacitor } from '@capacitor/core';
import {
  LocalServer,
  binaryResponse,
  createJsRouter,
  emptyResponse,
  jsonResponse,
  textResponse,
  textToBase64,
} from 'capacitor-local-server';
import { NativeFiles } from 'capacitor-native-files';
import { runLocalServerProbe } from '../lib/local-server-selftest';

const METHODS = ['ANY', 'GET', 'POST', 'PUT', 'PATCH', 'DELETE', 'HEAD', 'OPTIONS'];

function splitList(value) {
  return String(value || '')
    .split(',')
    .map((item) => item.trim())
    .filter(Boolean);
}

function emptyStaticInfo() {
  return {
    running: false,
    port: 0,
    baseUrl: '',
    rootPath: '',
    requests: 0,
    bytesServed: 0,
    enableRange: true,
    cacheControl: 'no-store',
    accessControl: { allowedOrigins: [], requireToken: false },
  };
}

function emptyApiInfo() {
  return {
    running: false,
    port: 0,
    baseUrl: '',
    routeCount: 0,
    enabledRouteCount: 0,
    nativeRouteCount: 0,
    jsRouteCount: 0,
    requests: 0,
    pendingJsRequests: 0,
    accessControl: { allowedOrigins: [], requireToken: false, tokenCount: 0 },
  };
}

function emptyWsInfo() {
  return {
    running: false,
    port: 0,
    baseUrl: '',
    routeCount: 0,
    enabledRouteCount: 0,
    nativeRouteCount: 0,
    jsRouteCount: 0,
    connections: 0,
    activeConnections: 0,
    messagesReceived: 0,
    messagesSent: 0,
    maxMessageBytes: 0,
    maxConnections: 0,
    accessControl: { allowedOrigins: [], requireToken: false, tokenCount: 0 },
  };
}

export default {
  name: 'LocalServerPlayground',
  data() {
    return {
      platform: Capacitor.getPlatform(),
      staticInfo: emptyStaticInfo(),
      apiInfo: emptyApiInfo(),
      wsInfo: emptyWsInfo(),
      routes: [],
      wsRoutes: [],
      logs: [],
      forwarded: [],
      wsEvents: [],
      handled: 0,
      handlerReady: false,
      wsHandlerReady: false,
      methods: METHODS,
      staticBusy: false,
      apiBusy: false,
      wsBusy: false,
      selftestRunning: false,
      report: null,
      toast: '',
      toastKind: '',
      staticForm: {
        rootDir: '',
        port: 18090,
        directoryListing: true,
        spaFallback: false,
        showHidden: false,
        origins: 'http://localhost',
      },
      apiForm: {
        port: 18091,
        jsTimeoutMs: 30000,
        maxBodyMb: 32,
        requireToken: false,
        tokens: 'demo-token',
        origins: 'http://localhost',
      },
      addForm: { method: 'GET', path: '', id: '' },
      wsForm: {
        port: 18092,
        maxMessageKb: 256,
        requireToken: false,
        tokens: 'demo-token',
        origins: 'http://localhost',
      },
      wsAddForm: { path: '', id: '' },
      wsSay: { connectionId: '', text: 'hello websocket from UI' },
      handles: [],
      router: null,
      toastTimer: null,
    };
  },
  computed: {
    autotest() {
      return this.$route && this.$route.query && this.$route.query.autotest === '1';
    },
  },
  async mounted() {
    window.__localServerPlayground = {
      LocalServer,
      refresh: () => this.refreshAll(),
      runSelfTest: () => this.runSelfTest(),
    };
    await this.refreshAll();
    await this.fillAppDir(false);
    if (this.autotest) {
      // 自动化：直接跑探针（探针自己注册监听并与 E2E 脚本配合）
      await this.runSelfTest();
      return;
    }
    await this.registerListeners();
  },
  beforeDestroy() {
    this.handles.forEach((handle) => {
      try {
        handle.remove();
      } catch (error) {
        // 忽略
      }
    });
    this.handles = [];
  },
  methods: {
    notify(message, kind = '') {
      this.toast = message;
      this.toastKind = kind;
      clearTimeout(this.toastTimer);
      this.toastTimer = setTimeout(() => {
        this.toast = '';
      }, 4000);
    },
    async loadInfo() {
      try {
        this.staticInfo = await LocalServer.getStaticServerInfo();
        this.apiInfo = await LocalServer.getApiServerInfo();
        this.wsInfo = await LocalServer.getWebSocketServerInfo();
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      }
    },
    async refreshAll() {
      await this.loadInfo();
      await this.refreshRoutes();
      await this.refreshWsRoutes();
    },
    async refreshRoutes() {
      try {
        const result = await LocalServer.listRoutes();
        this.routes = result.routes;
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      }
    },
    async refreshWsRoutes() {
      try {
        const result = await LocalServer.listWsRoutes();
        this.wsRoutes = result.routes;
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      }
    },
    async fillAppDir(notify = true) {
      try {
        const dir = await NativeFiles.getAppDocumentsDir();
        if (!dir || !dir.path) {
          throw new Error('无法获取 App 文档目录');
        }
        this.staticForm.rootDir = `${dir.path}/local-server-demo`;
        if (notify) this.notify(`已填入 ${this.staticForm.rootDir}`, 'ok');
      } catch (error) {
        if (notify) this.notify(String((error && error.message) || error), 'fail');
      }
    },
    async writeDemoFiles() {
      const root = this.staticForm.rootDir.trim();
      if (!root) throw new Error('rootDir 不能为空');
      const files = [
        ['index.html', '<!doctype html><meta charset="utf-8"><h1>Hello from capacitor-local-server</h1><p><a href="hello.txt">hello.txt</a></p>'],
        ['hello.txt', `hello at ${new Date().toISOString()}`],
        ['sub/index.html', '<h1>sub/index.html</h1>'],
        ['data.json', JSON.stringify({ ok: true, from: 'static file' }, null, 2)],
      ];
      for (const [name, text] of files) {
        await NativeFiles.writeFile({ path: `${root}/${name}`, base64: textToBase64(text), mode: 'overwrite' });
      }
      return files.length;
    },
    async startStatic() {
      this.staticBusy = true;
      try {
        const written = await this.writeDemoFiles();
        const info = await LocalServer.startStaticServer({
          rootDir: this.staticForm.rootDir.trim(),
          port: Number(this.staticForm.port) || 0,
          directoryListing: this.staticForm.directoryListing,
          spaFallback: this.staticForm.spaFallback,
          showHidden: this.staticForm.showHidden,
          accessControl: {
            allowedOrigins: splitList(this.staticForm.origins),
          },
        });
        this.staticInfo = info;
        this.notify(`静态服务已启动（写入 ${written} 个示例文件）：${info.baseUrl}`, 'ok');
        await this.refreshAll();
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      } finally {
        this.staticBusy = false;
      }
    },
    async stopStatic() {
      this.staticBusy = true;
      try {
        this.staticInfo = await LocalServer.stopStaticServer();
        this.notify('静态服务已停止', 'ok');
        await this.refreshAll();
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      } finally {
        this.staticBusy = false;
      }
    },
    async startApi() {
      this.apiBusy = true;
      try {
        const info = await LocalServer.startApiServer({
          port: Number(this.apiForm.port) || 0,
          jsTimeoutMs: Number(this.apiForm.jsTimeoutMs) || 30000,
          maxBodyBytes: Math.max(1, Number(this.apiForm.maxBodyMb) || 32) * 1024 * 1024,
          accessControl: {
            allowedOrigins: splitList(this.apiForm.origins),
            requireToken: this.apiForm.requireToken,
            tokens: splitList(this.apiForm.tokens),
          },
        });
        this.apiInfo = info;
        this.notify(`API 服务已启动：${info.baseUrl}`, 'ok');
        await this.refreshAll();
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      } finally {
        this.apiBusy = false;
      }
    },
    async stopApi() {
      this.apiBusy = true;
      try {
        this.apiInfo = await LocalServer.stopApiServer();
        this.notify('API 服务已停止', 'ok');
        await this.refreshAll();
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      } finally {
        this.apiBusy = false;
      }
    },
    async startWs() {
      this.wsBusy = true;
      try {
        const info = await LocalServer.startWebSocketServer({
          port: Number(this.wsForm.port) || 0,
          maxMessageBytes: Math.max(1, Number(this.wsForm.maxMessageKb) || 256) * 1024,
          accessControl: {
            allowedOrigins: splitList(this.wsForm.origins),
            requireToken: this.wsForm.requireToken,
            tokens: splitList(this.wsForm.tokens),
          },
          routes: [
            { id: 'ui-ws-echo', path: '/ws/js/echo', description: 'UI 示例：文本 / 二进制回显' },
            { id: 'ui-ws-welcome', path: '/ws/js/welcome', description: 'UI 示例：连接即欢迎' },
          ],
        });
        this.wsInfo = info;
        this.notify(`WebSocket 服务已启动：${info.baseUrl}`, 'ok');
        await this.refreshAll();
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      } finally {
        this.wsBusy = false;
      }
    },
    async stopWs() {
      this.wsBusy = true;
      try {
        this.wsInfo = await LocalServer.stopWebSocketServer();
        this.notify('WebSocket 服务已停止', 'ok');
        await this.refreshAll();
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      } finally {
        this.wsBusy = false;
      }
    },
    async toggleWsRoute(route, enabled) {
      try {
        await LocalServer.setWsRouteEnabled({ routeId: route.id, enabled });
        await this.refreshWsRoutes();
        await this.loadInfo();
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      }
    },
    async deleteWsRoute(route) {
      try {
        const result = await LocalServer.removeWsRoute({ routeId: route.id });
        this.notify(result.removed ? `已删除 ${route.id}` : `未删除：${result.reason}`, result.removed ? 'ok' : 'fail');
        await this.refreshWsRoutes();
        await this.loadInfo();
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      }
    },
    async addWsRoute() {
      const path = this.wsAddForm.path.trim();
      if (!path) {
        this.notify('WebSocket 路由路径不能为空', 'fail');
        return;
      }
      try {
        const route = await LocalServer.addWsRoute({
          id: this.wsAddForm.id.trim() || undefined,
          path,
        });
        this.wsAddForm.path = '';
        this.wsAddForm.id = '';
        this.notify(`已添加 ${route.id} → ${route.path}`, 'ok');
        await this.refreshWsRoutes();
        await this.loadInfo();
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      }
    },
    async stopAll() {
      try {
        await LocalServer.stopWebSocketServer();
        await LocalServer.stopApiServer();
        await LocalServer.stopStaticServer();
        await this.refreshAll();
        this.notify('全部服务都已停止', 'ok');
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      }
    },
    async toggleRoute(route, enabled) {
      try {
        await LocalServer.setRouteEnabled({ routeId: route.id, enabled });
        await this.refreshRoutes();
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      }
    },
    async deleteRoute(route) {
      try {
        const result = await LocalServer.removeRoute({ routeId: route.id });
        this.notify(result.removed ? `已删除 ${route.id}` : `未删除：${result.reason}`, result.removed ? 'ok' : 'fail');
        await this.refreshRoutes();
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      }
    },
    async addRoute() {
      const path = this.addForm.path.trim();
      if (!path) {
        this.notify('路径不能为空', 'fail');
        return;
      }
      try {
        const route = await LocalServer.addRoute({
          id: this.addForm.id.trim() || undefined,
          method: this.addForm.method,
          path,
        });
        this.addForm.path = '';
        this.addForm.id = '';
        this.notify(`已添加 ${route.id} → ${route.path}`, 'ok');
        await this.refreshRoutes();
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      }
    },
    async registerListeners() {
      await this.registerJsHandler();
      await this.registerWsHandler();
      this.handles.push(
        await LocalServer.addListener('requestLog', (entry) => {
          this.logs.push(entry);
          if (this.logs.length > 200) this.logs.splice(0, this.logs.length - 200);
          this.loadInfo();
        }),
      );
      this.handles.push(
        await LocalServer.addListener('stateChanged', (state) => {
          if (state.staticServer) this.staticInfo = state.staticServer;
          if (state.apiServer) this.apiInfo = state.apiServer;
          this.wsInfo = state.webSocketServer || emptyWsInfo();
        }),
      );
    },
    async registerJsHandler() {
      this.router = createJsRouter({
        'GET /api/js/hello': (req) =>
          jsonResponse({
            from: 'js',
            platform: this.platform,
            method: req.method,
            path: req.path,
            query: req.query,
            routeId: req.routeId,
            time: new Date().toISOString(),
          }),
        'POST /api/js/echo': (req) => {
          const bytes = Uint8Array.from(atob(req.bodyBase64 || ''), (c) => c.charCodeAt(0));
          return binaryResponse(bytes, 'application/octet-stream', {
            headers: { 'X-Echo-Bytes': String(bytes.length) },
          });
        },
        'GET /api/js/text': () => textResponse('你好，本地服务 🚀'),
        'GET /api/js/empty': () => emptyResponse(204),
        'GET /api/js/bytes': () => binaryResponse(new Uint8Array(64).map((_, index) => index), 'application/octet-stream'),
      });
      this.handles.push(
        await LocalServer.addListener('requestReceived', async (request) => {
          this.handled += 1;
          this.forwarded.push({
            method: request.method,
            path: request.path,
            routeId: request.routeId,
            bodyBytes: request.bodyBytes,
          });
          if (this.forwarded.length > 100) this.forwarded.splice(0, this.forwarded.length - 100);
          try {
            const options = await this.router.respond(request);
            if (options) {
              await LocalServer.respondToRequest(options);
            }
          } catch (error) {
            this.notify(`JS 处理失败：${String((error && error.message) || error)}`, 'fail');
          }
        }),
      );
      this.handlerReady = true;
    },
    async registerWsHandler() {
      this.handles.push(
        await LocalServer.addListener('wsConnection', async (conn) => {
          this.pushWsEvent({ kind: 'open', connectionId: conn.connectionId, routeId: conn.routeId, text: conn.path });
          try {
            if (conn.routeId === 'ui-ws-welcome') {
              await LocalServer.wsSend({ connectionId: conn.connectionId, text: `welcome, ${conn.remoteAddress || 'client'}` });
            }
          } catch (error) {
            this.notify(`WS 欢迎消息发送失败：${String((error && error.message) || error)}`, 'fail');
          }
        }),
      );
      this.handles.push(
        await LocalServer.addListener('wsMessage', async (msg) => {
          const preview = msg.isBinary ? `[binary ${msg.bodyBytes} B]` : msg.text;
          this.pushWsEvent({ kind: 'message', connectionId: msg.connectionId, routeId: msg.routeId, text: preview });
          try {
            if (msg.routeId === 'ui-ws-echo') {
              if (msg.isBinary) {
                await LocalServer.wsSend({ connectionId: msg.connectionId, bodyBase64: msg.bodyBase64 });
              } else {
                await LocalServer.wsSend({ connectionId: msg.connectionId, text: msg.text });
              }
            }
          } catch (error) {
            this.notify(`WS 回显失败：${String((error && error.message) || error)}`, 'fail');
          }
        }),
      );
      this.handles.push(
        await LocalServer.addListener('wsClose', (info) => {
          this.pushWsEvent({
            kind: 'close',
            connectionId: info.connectionId,
            routeId: info.routeId,
            text: `code ${info.code}${info.reason ? ' · ' + info.reason : ''}`,
          });
        }),
      );
      this.wsHandlerReady = true;
    },
    pushWsEvent(entry) {
      this.wsEvents.push({ ...entry, at: Date.now() });
      if (this.wsEvents.length > 100) this.wsEvents.splice(0, this.wsEvents.length - 100);
      this.loadWsInfo();
    },
    async loadWsInfo() {
      try {
        this.wsInfo = await LocalServer.getWebSocketServerInfo();
      } catch (error) {
        // 忽略（事件期间拿状态失败不弹 toast）
      }
    },
    useConnection(connectionId) {
      this.wsSay.connectionId = connectionId;
    },
    async sendWsText() {
      const connectionId = String(this.wsSay.connectionId || '').trim();
      if (!connectionId) {
        this.notify('先填 connectionId（点上面的「用此连接」）', 'fail');
        return;
      }
      try {
        const result = await LocalServer.wsSend({ connectionId, text: this.wsSay.text });
        if (result.ok) {
          this.notify('已发送', 'ok');
          this.wsSay.text = '';
        } else {
          this.notify(`发送失败：${result.reason || 'UNKNOWN'}`, 'fail');
        }
        await this.loadWsInfo();
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      }
    },
    async runSelfTest() {
      this.selftestRunning = true;
      try {
        if (!this.autotest) {
          // 探针会注册自己的 listener（同一路径的 JS 响应）。先把页面的 listener 清掉，
          // 免得两个 router 同时响应同一条请求（宿主 E2E 的并发检查会看到不同的响应体）。
          await LocalServer.removeAllListeners();
          this.handles = [];
          this.handlerReady = false;
          this.wsHandlerReady = false;
        }
        const probe = await runLocalServerProbe();
        this.report = probe;
        window.__LOCAL_SERVER_SELFTEST = probe;
        this.notify(probe.ok ? '自检通过' : '自检失败，详见报告', probe.ok ? 'ok' : 'fail');
        if (!this.autotest) {
          // 普通页面：自检完把探针留下的 listener 清掉、接回页面自己的监听（探针启动的服务保持运行）。
          // 自动测试模式不能清 —— 宿主 E2E 还要靠探针的 listener 继续响应。
          await LocalServer.removeAllListeners();
          this.handles = [];
          await this.registerListeners();
        }
        await this.refreshAll();
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      } finally {
        this.selftestRunning = false;
      }
    },
    async copy(text) {
      if (!text) return;
      try {
        if (navigator.clipboard && navigator.clipboard.writeText) {
          await navigator.clipboard.writeText(text);
        } else {
          const area = document.createElement('textarea');
          area.value = text;
          document.body.appendChild(area);
          area.select();
          document.execCommand('copy');
          area.remove();
        }
        this.notify('已复制', 'ok');
      } catch (error) {
        this.notify('复制失败：' + String((error && error.message) || error), 'fail');
      }
    },
  },
};
</script>
```
