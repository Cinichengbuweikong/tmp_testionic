# capacitor-local-server 使用示例

> 所有示例都假设已经 `npm install` 并 `npx cap sync`。
> 原生侧代码按平台分别给：Android 用 Java，iOS 用 Swift。

## 1. 把"离线站点"跑起来（静态服务）

```ts
import { LocalServer } from 'capacitor-local-server';
import { NativeFiles } from 'capacitor-native-files';
import { textToBase64 } from 'capacitor-local-server';

// 1) 拿一个 App 私有目录（免权限），写几个文件
const dir = await NativeFiles.getAppDocumentsDir();
const root = `${dir.path}/site`;
await NativeFiles.writeFile({
  path: `${root}/index.html`,
  base64: textToBase64('<!doctype html><h1>Hello from the phone</h1>'),
});
await NativeFiles.writeFile({
  path: `${root}/sub/index.html`,
  base64: textToBase64('<h1>sub page</h1>'),
});

// 2) 起服务
const info = await LocalServer.startStaticServer({
  rootDir: root,
  port: 8080,
  directoryListing: true,
});

console.log(info.baseUrl); // http://127.0.0.1:8080
```

电脑上验证：

```bash
adb forward tcp:8080 tcp:8080
curl -i http://127.0.0.1:8080/
curl -i http://127.0.0.1:8080/sub        # 302 → /sub/
```

在**本机 WebView** 里直接访问（需要把 WebView 的 origin 加进 ACL，见示例 5）：

```ts
const res = await fetch('http://127.0.0.1:8080/');
console.log(await res.text());
```

## 2. 加一条原生路由

### Android — `NativeRoutes.java`

```java
static void register(RouteRegistry registry) {
    // GET /api/todos?limit=10
    registry.addNative("todos.list", "GET", "/api/todos", "列出待办", (req, res) -> {
        int limit = 10;
        try {
            limit = Integer.parseInt(req.query("limit") == null ? "10" : req.query("limit"));
        } catch (NumberFormatException ignored) {
            // 用默认值
        }
        // 你自己的数据层
        res.sendJson(Json.object(
            "ok", true,
            "limit", limit,
            "items", Json.raw("[]")
        ));
    });

    // POST /api/todos/:id/done
    registry.addNative("todos.done", "POST", "/api/todos/:id/done", "标记完成", (req, res) -> {
        String id = req.params().get("id");
        if (id == null) {
            res.sendError(400, "E_BAD_ID", "missing id");
            return;
        }
        res.sendJson(Json.object("ok", true, "id", id));
    });
}
```

### iOS — `NativeRoutes.swift`

```swift
static func register(_ registry: RouteRegistry) throws {
    _ = try registry.addNative(id: "todos.list", method: "GET", path: "/api/todos", detail: "列出待办") { req, res in
        let limit = Int(req.queryValue("limit") ?? "10") ?? 10
        res.sendJson(Json.object(["ok": true, "limit": limit, "items": []]))
    }

    _ = try registry.addNative(id: "todos.done", method: "POST", path: "/api/todos/:id/done", detail: "标记完成") { req, res in
        guard let id = req.params["id"] else {
            res.sendError(400, "E_BAD_ID", "missing id")
            return
        }
        res.sendJson(Json.object(["ok": true, "id": id]))
    }
}
```

> 两端的路由表要**手动保持一致**（这是模板的一部分；如果你只需要一个平台，删掉另一边即可）。

## 3. 原生判断后，把请求交给 JS

```java
// Android
registry.addNative("mixed", "ANY", "/api/mixed", "原生/JS 混合", (req, res) -> {
    if ("native".equals(req.query("mode"))) {
        res.sendJson(Json.object("handledBy", "native"));
        return;
    }
    res.forwardToJs();   // 阻塞等待 JS；超时自动 504
});
```

```swift
// iOS
_ = try registry.addNative(id: "mixed", method: "ANY", path: "/api/mixed", detail: "原生/JS 混合") { req, res in
    if req.queryValue("mode") == "native" {
        res.sendJson(Json.object(["handledBy": "native"]))
        return
    }
    res.forwardToJs()
}
```

JS 侧不用区分请求是谁转来的：

```ts
await LocalServer.addListener('requestReceived', async (req) => {
  await LocalServer.respondToRequest({
    requestId: req.requestId,
    contentType: 'application/json',
    bodyBase64: textToBase64(JSON.stringify({ handledBy: 'js', path: req.path })),
  });
});
```

## 4. JS 路由表：文本 / JSON / 二进制 / 204

```ts
import {
  LocalServer,
  createJsRouter,
  jsonResponse,
  textResponse,
  binaryResponse,
  emptyResponse,
  base64ToText,
  textToBase64,
} from 'capacitor-local-server';

const router = createJsRouter({
  // 文本
  'GET /api/js/hello': (req) => textResponse(`hello ${req.query.name || 'world'}`),

  // JSON（自动 application/json）
  'GET /api/js/info': (req) =>
    jsonResponse({ method: req.method, path: req.path, routeId: req.routeId, params: req.params }),

  // 二进制：把请求体原样回给客户端（base64 进 / base64 出）
  'POST /api/js/echo': (req) => {
    const bytes = Uint8Array.from(atob(req.bodyBase64 || ''), (c) => c.charCodeAt(0));
    return binaryResponse(bytes, 'application/octet-stream', {
      headers: { 'X-Echo-Bytes': String(bytes.length) },
    });
  },

  // 204
  'GET /api/js/ping': () => emptyResponse(204),

  // 故意不回应 → 客户端在 jsTimeoutMs 后收到 504 E_JS_TIMEOUT
  'GET /api/js/hang': () => undefined,
});

// 必须在请求到达之前注册监听
await LocalServer.addListener('requestReceived', async (req) => {
  const options = await router.respond(req);
  if (options) {
    await LocalServer.respondToRequest(options);
  }
  // 返回 undefined = "我稍后自己 respondToRequest"（例如等一个异步任务）
});

// 启动 API 服务 + 注册路由（路由的 method/path 要和 router 里的定义对应）
await LocalServer.startApiServer({
  port: 8081,
  routes: [
    { id: 'hello', method: 'GET', path: '/api/js/hello' },
    { id: 'info', method: 'GET', path: '/api/js/info' },
    { id: 'echo', method: 'POST', path: '/api/js/echo' },
    { id: 'ping', method: 'GET', path: '/api/js/ping' },
    { id: 'hang', method: 'GET', path: '/api/js/hang' },
  ],
});
```

**运行期增删路由**：

```ts
await LocalServer.addRoute({ id: 'temp', method: 'GET', path: '/api/js/temp' });
await LocalServer.setRouteEnabled({ routeId: 'temp', enabled: false }); // 404
await LocalServer.setRouteEnabled({ routeId: 'temp', enabled: true });
await LocalServer.removeRoute({ routeId: 'temp' });                     // { removed: true }
```

## 5. 访问控制（token + Origin）

```ts
const api = await LocalServer.startApiServer({
  port: 8081,
  accessControl: {
    // 只允许 WebView 自己 + 本地调试页；不传 = 允许任何来源
    allowedOrigins: ['https://localhost', 'http://localhost'],
    requireToken: true,
    tokens: ['my-secret-token'],
    tokenHeader: 'authorization',   // 默认；支持 Bearer x / Token x / 裸值
    tokenQueryParam: 'access_token',
    allowMissingOrigin: true,       // curl 没有 Origin，放行（只靠 token）
  },
});
```

```bash
# 带 header
curl -H "Authorization: Bearer my-secret-token" http://127.0.0.1:8081/api/health

# 带 query
curl "http://127.0.0.1:8081/api/health?access_token=my-secret-token"

# 被拒绝：没有 token → 401 E_UNAUTHORIZED
curl -i http://127.0.0.1:8081/api/health

# 被拒绝：来源不在白名单 → 403 E_ORIGIN_DENIED
curl -i -H "Origin: http://evil.example" -H "Authorization: Bearer my-secret-token" \
  http://127.0.0.1:8081/api/health

# 预检（免 token）
curl -i -X OPTIONS -H "Origin: http://localhost" \
  -H "Access-Control-Request-Method: GET" http://127.0.0.1:8081/api/health
```

页面里 `fetch` 自己的服务：

```ts
const res = await fetch('http://127.0.0.1:8081/api/health', {
  headers: { Authorization: 'Bearer my-secret-token' },
});
// 前提：allowedOrigins 里包含页面 origin（Android 是 https://localhost，
// iOS 是 capacitor://localhost），否则浏览器只会报 "Failed to fetch"
```

## 6. 视频 / 音频拖动进度条（Range）

```ts
const info = await LocalServer.startStaticServer({ rootDir: '/sdcard/Movies', port: 8082 });
```

```html
<video src="http://127.0.0.1:8082/demo.mp4" controls playsinline></video>
```

服务端支持单段 `Range`，返回 `206` + `Content-Range`；不支持的区间返回 `416`。
在**电脑浏览器**里播放时先 `adb forward tcp:8082 tcp:8082`。

## 7. 调试：请求日志与路由统计

```ts
const handle = await LocalServer.addListener('requestLog', (entry) => {
  console.log(
    `[${entry.server}] ${entry.method} ${entry.path} → ${entry.status}`,
    `${entry.durationMs}ms`,
    entry.forwardedToJs ? '(js)' : '',
  );
});

const { routes, summary } = await LocalServer.listRoutes();
console.table(routes.map((r) => ({
  id: r.id, method: r.method, path: r.path,     // path 是"路由路径"，不是请求路径
  source: r.source, enabled: r.enabled,
  requests: r.requests, failures: r.failures,
})));

// 用完记得移除
await handle.remove();
```

WebSocket 的统计 / 路由：

```ts
const wsInfo = await LocalServer.getWebSocketServerInfo();
console.log(wsInfo.connections, wsInfo.activeConnections, wsInfo.messagesReceived, wsInfo.messagesSent);

const { routes: wsRoutes, summary } = await LocalServer.listWsRoutes();
console.table(wsRoutes.map((r) => ({
  id: r.id, path: r.path, source: r.source, enabled: r.enabled,
  connections: r.connections, active: r.activeConnections, messages: r.messagesReceived, failures: r.failures,
})));
```

## 7.5 请求头 / 响应头

**原生路由**（Android，`NativeRoutes.java`）：

```java
registry.addNative("headers.demo", "GET", "/api/headers", "读请求头 + 写响应头", (req, res) -> {
    String tag = req.header("x-client-tag");          // 读（键小写、大小写不敏感）
    Map<String, String> all = req.headers();           // 全部请求头
    res.setHeader("X-Response-From", "native");        // 写一个
    res.setHeader("X-Echo-Tag", tag == null ? "" : tag);
    res.setHeaders(java.util.Collections.singletonMap("X-All-Count", String.valueOf(all.size())));
    res.sendJson(Json.object("tag", tag == null ? "" : tag));
});
```

**原生路由**（iOS，`NativeRoutes.swift`）：

```swift
_ = try registry.addNative(id: "headers.demo", method: "GET", path: "/api/headers", detail: "读请求头 + 写响应头") { req, res in
    let tag = req.header("x-client-tag") ?? ""
    res.setHeader("X-Response-From", "native")
    res.setHeader("X-Echo-Tag", tag)
    _ = res.sendJson(Json.object(["tag": tag, "headers": req.headers]))
}
```

**JS 处理**：

```ts
await LocalServer.addListener('requestReceived', async (req) => {
  // req.headers 是 Record<string,string>（键小写）
  await LocalServer.respondToRequest({
    requestId: req.requestId,
    headers: {
      'Content-Type': 'application/json; charset=utf-8',
      'X-Echo-Tag': req.headers['x-client-tag'] ?? '',
    },
    bodyBase64: textToBase64(JSON.stringify({ tag: req.headers['x-client-tag'] ?? '' })),
  });
});
```

```bash
curl -i -H "X-Client-Tag: abc" http://127.0.0.1:8081/api/headers
# X-Response-From: native
# X-Echo-Tag: abc
```

> 响应头规则：同名覆盖（大小写不敏感）；`Connection` / `Content-Length` / `Transfer-Encoding` /
> `Date` 由服务端管理（写了会被忽略）；JS 侧的键/值会校验（不能有 CR/LF）。

## 8. 目录列表 / SPA 回退 / 自定义响应头

```ts
// 目录列表（没有 index.html 时输出 HTML 列表）
await LocalServer.startStaticServer({ rootDir: root, port: 8080, directoryListing: true });

// 单页应用：找不到文件就回退到 index.html
await LocalServer.startStaticServer({ rootDir: root, port: 8080, spaFallback: true });

// 自定义缓存 & 跨域头
await LocalServer.startStaticServer({
  rootDir: root,
  port: 8080,
  cacheControl: 'public, max-age=60',
  headers: {
    'X-Powered-By': 'capacitor-local-server',
    'Cross-Origin-Resource-Policy': 'cross-origin',
  },
});
```

## 9. 从电脑访问 / 排错清单

```bash
# 1) 端口转发（Android）
adb forward tcp:8080 tcp:8080
adb forward tcp:8081 tcp:8081

# 2) 确认端口通
curl -i http://127.0.0.1:8080/hello.txt
curl -i -H "Authorization: Bearer my-secret-token" http://127.0.0.1:8081/api/health
```

| 现象 | 原因 / 处理 |
| --- | --- |
| 连接被拒绝 | 服务没启动 / App 被杀 / `adb forward` 没做 / 端口不一致 |
| `403 E_ORIGIN_DENIED` | 请求的 `Origin` 不在 `allowedOrigins` 里（curl 没有 Origin，通常不会命中） |
| `401 E_UNAUTHORIZED` | 没带 token / token 不匹配 / header 名不对 |
| `404 E_ROUTE_DISABLED` | 路由被 `setRouteEnabled(false)` 了 |
| `405` | 方法不对；看响应里的 `Allow` 头 |
| `504 E_JS_TIMEOUT` | JS 没在 `jsTimeoutMs` 内 `respondToRequest`（可能页面在后台 / 监听器没注册） |
| `503 E_NO_JS_LISTENER` | 还没 `addListener('requestReceived')` 就启动了服务 |
| 页面里 fetch 报 `Failed to fetch` | 大概率是 ACL 403 + 没有 CORS 头；把 WebView origin 加进白名单 |
| `E_INVALID_ROOT` | `rootDir` 不是绝对路径 / 不存在 / 不可读（iOS 必须在沙盒内） |
| WebSocket 握手 401 / 403 | 和 HTTP 同一套 ACL：token（浏览器 `WebSocket` 不能自定义 header，用 `?access_token=`）或 `Origin` 不在白名单 |
| WebSocket 握手 `404 E_NO_ROUTE` / `E_ROUTE_DISABLED` | 路径没注册 / `setWsRouteEnabled(false)` 了；原生 `ws.*` + JS 路由都可以在 `listWsRoutes()` 里看到 |
| WebSocket 握手 `503 E_NO_JS_LISTENER` | 还没 `addListener('wsConnection')` 就启动了服务，或监听已移除 |
| WebSocket 连不上 / `adb forward` 没用 | WebSocket 用自己的端口（示例 8082 / UI 的 18092），需要单独 forward；URL 是 `ws://` 不是 `http://` |
| WebSocket 被关 `1009` | 单条消息超过 `maxMessageBytes`（默认 32 MiB，`0` = 64 MiB 硬上限） |
| WebSocket 被关 `1002` | 客户端帧没 mask / 非法 close code / RSV 非 0 / 控制帧分片等协议错误（不是合法浏览器客户端） |
| WebSocket 被关 `1007` | 文本消息或 close reason 不是合法 UTF-8 |
| WebSocket `wsSend` 返回 `UNKNOWN_CONNECTION` / `CONNECTION_CLOSED` | connectionId 不对（服务重启后旧 id 失效）/ 连接已经关闭（看 `wsClose`） |
| WebSocket `wsSend` 返回 `MESSAGE_TOO_LARGE` | 文本按 UTF-8 字节数 / 二进制按原始字节数超过 `maxMessageBytes` |

## 10. 把模板改成你自己的

1. **删示例路由**：把 `NativeRoutes.java` / `NativeRoutes.swift`（HTTP）和
   `NativeWsRoutes.java` / `NativeWsRoutes.swift`（WebSocket）里的示例删掉，只留你需要的；
2. **加业务层**：在原生路由里直接调你的 Repository / 数据库 / 文件系统；
3. **重复的鉴权**：如果你要更复杂的鉴权（JWT / 签名），在 `ApiServer.handleInternal`
   （WebSocket 在 `WebSocketServer.processHandshake`）里 ACL 之后加一段你自己的校验（两端各一份）；
4. **不需要 JS 转发**：把 `/api/js/*`、`/ws/js/*` 路由删掉，JS 侧只用来启停 + 查路由；
5. **不需要静态服务**：只用 `startApiServer`，静态相关的类可以整体删掉（约 300 行）；
6. **不需要 WebSocket 服务**：不调用 `startWebSocketServer` 就不会启动（零开销）；
   也可以把 WebSocket 相关的类和方法整体删掉，HTTP 部分不受影响。

改完之后建议保留 `NativeRoutes` / `NativeWsRoutes` 里的注释风格 —— 下一个人（或 AI）接手时能快速找到扩展点。

## 11. WebSocket 服务：JS 路由 + 事件

> 和静态 / API 服务**互相独立**：WebSocket 有独立端口、独立路由表、独立 ACL，可分别启停。
> 完整字段 / 错误码见 [README 的 WebSocket 章节](README.md#websocket-服务)。

```ts
import { LocalServer } from 'capacitor-local-server';

// 1) 监听必须在连接到达之前注册（否则 JS 路由握手返回 503 E_NO_JS_LISTENER）
await LocalServer.addListener('wsConnection', (conn) => {
  console.log('connected', conn.connectionId, conn.routeId, conn.path, conn.query);
});

await LocalServer.addListener('wsMessage', async (msg) => {
  if (msg.routeId !== 'echo') return;
  // 文本回显文本；二进制把原始 base64 原样发回去
  await LocalServer.wsSend(
    msg.isBinary
      ? { connectionId: msg.connectionId, bodyBase64: msg.bodyBase64 }
      : { connectionId: msg.connectionId, text: msg.text },
  );
});

await LocalServer.addListener('wsClose', (info) => {
  console.log('closed', info.connectionId, info.code, info.reason);
});

// 2) 启动服务（含 JS 路由）
const ws = await LocalServer.startWebSocketServer({
  port: 8082,
  maxMessageBytes: 256 * 1024,       // 默认 32 MiB；0 = 只受 64 MiB 硬上限约束
  maxConnections: 16,                 // 默认 16，范围 1–64
  accessControl: {
    allowedOrigins: ['https://localhost', 'http://localhost'],
    requireToken: true,
    tokens: ['my-secret-token'],
  },
  routes: [
    { id: 'echo', path: '/ws/js/echo', description: '文本 / 二进制回显' },
    { id: 'chat', path: '/ws/js/chat/:room' },
  ],
});
console.log(ws.baseUrl); // ws://127.0.0.1:8082

// 3) 之后在任何地方都可以用 connectionId（来自 wsConnection / wsMessage 事件）主动收发
await LocalServer.wsSend({ connectionId, text: 'hello from server' });   // 文本帧
await LocalServer.wsSend({ connectionId, bodyBase64: 'AQIDBA==' });     // 二进制帧
await LocalServer.wsCloseConnection({ connectionId, code: 4000, reason: 'kicked' });
```

电脑上验证（`wscat` 或浏览器 console 都行）：

```bash
adb forward tcp:8082 tcp:8082
npx wscat -c 'ws://127.0.0.1:8082/ws/js/echo?access_token=my-secret-token'
# 输入一行文本 → 原样返回；也可以发二进制
```

**WebSocket 路由管理（运行期）**：

```ts
const { routes, summary } = await LocalServer.listWsRoutes(); // summary: { total, enabled, native, js }
await LocalServer.setWsRouteEnabled({ routeId: 'chat', enabled: false }); // 新连接握手 → 404 E_ROUTE_DISABLED
await LocalServer.setWsRouteEnabled({ routeId: 'chat', enabled: true });
await LocalServer.addWsRoute({ id: 'temp', path: '/ws/js/temp' }); // 需要服务已启动
await LocalServer.removeWsRoute({ routeId: 'temp' });                 // { removed: true }
await LocalServer.removeWsRoute({ routeId: 'ws.echo' });              // { removed: false, reason: 'NATIVE_ROUTE' }
await LocalServer.stopWebSocketServer(); // 连接收 close 1001 "server stopping"、JS 路由移除；HTTP 服务不受影响
```

事件载荷（字段详见 README）：

| 事件 | 关键字段 |
| --- | --- |
| `wsConnection` | `connectionId` `routeId` `routePath` `path` `url` `query` `headers` `params` `remoteAddress` `connectedAt` |
| `wsMessage` | `connectionId` `routeId` `isBinary` `text`（二进制为 `''`）`bodyBase64`（文本也有）`bodyBytes` `receivedAt` |
| `wsClose` | `connectionId` `routeId` `code` `reason` `closedAt` |

`wsSend` 返回 `{ ok, reason? }`：`text` 与 `bodyBase64` 二选一（空字符串合法）；
`reason` 可能是 `UNKNOWN_CONNECTION` / `CONNECTION_CLOSED` / `INVALID_MESSAGE` / `INVALID_BASE64` /
`MESSAGE_TOO_LARGE` / `SEND_FAILED`。`wsCloseConnection` 的 `code` 默认 1000，允许
`1000–1003`、`1007–1014`、`3000–4999`；`reason` 的 UTF-8 字节数 ≤ 123。

## 12. 原生 WebSocket 路由（Android / iOS）

原生 WS 路由写在 `NativeWsRoutes.java` / `NativeWsRoutes.swift`（和 HTTP 的 `NativeRoutes` 对称）。
处理函数签名 `(WsRequest, WsConnection)`，**每条连接一个线程**，可以放心阻塞在 `conn.receive()` 上。

### Android — `NativeWsRoutes.java`

```java
static void register(WsRouteRegistry registry) {
    registry.addNative("chat.room", "/ws/chat/:room", "原生聊天室", (req, conn) -> {
        String room = req.param("room");
        conn.sendText("welcome to " + room + ", " + req.remoteAddress());
        WsMessage message;
        while ((message = conn.receive()) != null) {   // 阻塞读；连接关闭返回 null
            if (message.isText()) {
                conn.sendText(room + "> " + message.text());
            } else {
                conn.sendBinary(message.body());        // 二进制原样回显
            }
        }
    });

    // 整条连接交给 JS：之后派发 wsConnection / wsMessage / wsClose，用 wsSend / wsCloseConnection 收发
    registry.addNative("mixed.ws", "/ws/mixed", "交回 JS", (req, conn) -> conn.forwardToJs());
}
```

### iOS — `NativeWsRoutes.swift`

```swift
static func register(_ registry: WsRouteRegistry) throws {
    _ = try registry.addNative(id: "chat.room", path: "/ws/chat/:room", detail: "原生聊天室") { req, conn in
        let room = req.param("room") ?? ""
        _ = conn.sendText("welcome to \(room), \(req.remoteAddress)")
        while let message = conn.receive() {              // 阻塞读；连接关闭返回 nil
            if message.isText {
                _ = conn.sendText("\(room)> \(message.text ?? "")")
            } else {
                _ = conn.sendBinary(message.body)
            }
        }
    }

    _ = try registry.addNative(id: "mixed.ws", path: "/ws/mixed", detail: "交回 JS") { _, conn in
        conn.forwardToJs()
    }
}
```

> - 原生路由**不能从 JS 删除**（`removeWsRoute` → `NATIVE_ROUTE`），只能 `setWsRouteEnabled` 开关；
> - 处理函数返回时连接还开着 → 服务端自动 `close(1000, "handler returned")`；处理函数抛异常 → `close(1011)`；
> - `conn.close(code, reason)`（Swift `conn.close(code:reason:)`）可主动关闭；`conn.sendText` / `sendBinary` 返回是否发送成功；
> - 握手信息：`req.path` / `req.query` / `req.query("k")`（Swift `req.queryParam("k")`）/ `req.header("k")` /
>   `req.headers` / `req.params`（`:param`）/ `req.remoteAddress` / `req.routeId` …；
> - 内置示例路由（两端一致）：`ws.echo`（`/ws/echo`）、`ws.hello`（`/ws/hello/:name`）、
>   `ws.info`（`/ws/info`）、`ws.js`（`/ws/js/*` 转交 JS）。

## 13. 真机 UI 示例区 & 典型组合

本仓库 App 的 `/local-server` 页面（`src/views/LocalServerPlayground.vue`，完整源码见 README 末尾）
是一个可以直接在手机上点的示例：

- 静态 / API / WebSocket **三张服务卡片**：端口、ACL（Origin 白名单 + token）、启动 / 停止；
  顶部 chip 显示 `static:端口 · api:端口 · ws:端口`；「全部停止」一次停三个；
- HTTP 路由表 + **WebSocket 路由表**：启用开关、删除 JS 路由、添加 JS 路由、统计列；
- **WebSocket 连接 / 消息面板**：`wsConnection` / `wsMessage` / `wsClose` 事件列表；
  点「用此连接」+ 输入文本 +「发送」→ `wsSend`；
- 点 UI 的「启动」会注册两条 JS 示例路由：`ui-ws-echo`（`/ws/js/echo`，文本 / 二进制回显）和
  `ui-ws-welcome`（连接即 `wsSend` 一条欢迎消息）；
- 「自检」按钮 = 跑 `runLocalServerProbe()`（53 项；`VITE_AUTOTEST=1` 的 autotest 构建启动时自动跑）。

```bash
# UI 启动 WebSocket（默认 18092）后，电脑上直接试（UI 里没勾 token 时）：
adb forward tcp:18092 tcp:18092
npx wscat -c ws://127.0.0.1:18092/ws/js/echo
# 勾了「要求 token」时用：ws://127.0.0.1:18092/ws/js/echo?access_token=demo-token
```

**典型组合**：静态服务从磁盘提供页面；页面（WebView / 局域网浏览器）用 `fetch` 调 API、用 `WebSocket` 建长连接。
三个服务端口不同、可以分别启停；HTTP 与 WebSocket 的启停互不影响。
