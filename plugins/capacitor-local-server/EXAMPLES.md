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

## 10. 把模板改成你自己的

1. **删示例路由**：把 `NativeRoutes.java` / `NativeRoutes.swift` 里的示例删掉，只留你需要的；
2. **加业务层**：在原生路由里直接调你的 Repository / 数据库 / 文件系统；
3. **重复的鉴权**：如果你要更复杂的鉴权（JWT / 签名），在 `ApiServer.handleInternal` 里
   ACL 之后加一段你自己的校验（两端各一份）；
4. **不需要 JS 转发**：把 `/api/js/*` 路由删掉，JS 侧只用来启停 + 查路由；
5. **不需要静态服务**：只用 `startApiServer`，静态相关的类可以整体删掉（约 300 行）。

改完之后建议保留 `NativeRoutes` 里的注释风格 —— 下一个人（或 AI）接手时能快速找到扩展点。
