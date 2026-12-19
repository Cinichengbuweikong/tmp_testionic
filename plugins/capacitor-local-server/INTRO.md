# capacitor-local-server 插件介绍

> 在设备上起**三个各自独立的本机服务**：静态文件服务（把某个目录变成网站）、
> API 服务（路由写在原生侧，也可以把请求转交给 WebView 里的 JS）、
> WebSocket 服务（RFC 6455 子集，原生路由 + 把连接转交给 JS）。
> 它是一个**插件模板** —— 骨架和平台能力已就绪，业务接口留给你继续写。

## 一句话

**让 App 变成一台能对外提供 HTTP / WebSocket 服务的小服务器**：同一个 Wi-Fi 下的浏览器、
同一台设备上的其它 App、或者你自己的调试脚本，都能访问 App 里的文件和数据。

## 它解决什么问题

| 场景 | 以前 | 用本插件 |
| --- | --- | --- |
| 把 App 内的网页 / 下载好的离线站点给别人看 | 只能塞进 WebView，别人看不到 | 静态服务把一个目录变成 `http://<device>:8080` |
| 给外部工具 / 局域网设备提供数据 | 只能让它们调 App 的界面 | 原生路由定义接口，外部直接 `curl` |
| 接口逻辑想写在 JS 里（复用前端代码） | 做不到 | 请求转交 WebView：`requestReceived` → `respondToRequest` |
| 实时通信、聊天、进度推送（长连接） | 只能轮询 | WebSocket 服务：原生路由或转交 JS，`wsSend` 随时推送 |
| 临时调试 / 联调 | 需要一台服务器 | 手机就是服务器，配合 `adb forward` 即可 |

## 为什么是"模板"

做"通用 API 网关"是没意义的 —— 每个 App 的接口都不一样。所以本插件把**难点**
（HTTP 解析、连接管理、Range、CORS、访问控制、跨端行为一致、错误码）都做好，
把**业务**留给原生侧的两个模板文件：

- Android：`NativeRoutes.java`（HTTP）/ `NativeWsRoutes.java`（WebSocket）
- iOS：`NativeRoutes.swift`（HTTP）/ `NativeWsRoutes.swift`（WebSocket）

你在里面写几条 `registry.addNative(...)`（HTTP）或 `registry.addNative(id, path, detail, handler)`（WebSocket），
就是这个 App 自己的 API 服务。不需要改服务内核，也不需要碰 JS 侧的转发协议。

## 三个服务，各管一段

| | **静态文件服务**（`startStaticServer`） | **API 服务**（`startApiServer`） | **WebSocket 服务**（`startWebSocketServer`） |
| --- | --- | --- | --- |
| 输入 | 一个**绝对路径目录** + 端口 | 路由表 + 访问控制 + 端口 | 路由表 + 访问控制 + 端口 + 消息 / 连接上限 |
| 适合 | 离线站点、下载好的资源、视频/图片 | App 数据接口、外部工具调用 | 实时通信、聊天、进度推送（长连接） |
| 包括 | index / 目录列表 / SPA 回退 / Range / 缓存头 | 原生路由 / JS 路由 / ACL / 405/404 / 请求日志 | 原生路由 / JS 路由 / ACL / 文本·二进制·分片 / ping-pong / close / 统计 |
| 独立启停 | ✅ | ✅ | ✅ |

三个可以同时运行（端口不同即可）；**HTTP（静态 / API）与 WebSocket 的启停互不影响** ——
`stopApiServer()` 不会断开 WebSocket 连接，`stopWebSocketServer()` 也不会动静态 / API 服务。

## 能力清单

- **静态服务**：`GET`/`HEAD`、index 文件、目录列表、SPA 回退、单段 Range（206）、
  `Last-Modified`、可配 `Cache-Control`、隐藏文件开关、中文路径、软链越界保护；
- **API 服务**：原生路由直接响应；原生路由 `forwardToJs()` 转交 JS；
  纯 JS 路由（`addRoute` / `start({ routes })`）；`:param` 与结尾 `*` 通配；
  特异性排序；`405 + Allow`；禁用即 404；兼容 `Expect: 100-continue`（curl 大上传）；
- **JS 处理**：`requestReceived` 事件（base64 请求体）+ `respondToRequest`（base64 响应体），
  文本 / 二进制都支持；
- **请求头 / 响应头**：原生处理函数和 JS 处理函数都能**读请求头**、**写响应头**
  （键小写、同名覆盖且只保留最后一个，服务端保留头自动管理）；
- **并发**：静态 / API 服务都**并发**处理多个请求（默认最多 16 个连接，可配 1–64；已实测 8 并发），
  静态文件按 64 KiB 分块流式发送；WebSocket 每条连接占一个工作线程（同样受 `maxConnections` 限制，
  默认 16、范围 1–64；单条消息默认上限 32 MiB，硬上限 64 MiB）；
- **路由管理**：`listRoutes` / `setRouteEnabled` / `addRoute` / `removeRoute`（HTTP），
  `listWsRoutes` / `setWsRouteEnabled` / `addWsRoute` / `removeWsRoute`（WebSocket），
  带连接数 / 消息数 / 失败数 / 最近连接时间；
- **访问控制**：Origin 白名单 + token（header 或 query），CORS 预检自动处理（三个服务同一套 ACL）；
- **可观测**：`requestLog` 事件（方法 / 路径 / 状态 / 字节 / 耗时 / 是否转发 JS）；
  `wsConnection` / `wsMessage` / `wsClose` 事件（连接、消息、关闭，含 close code）；`stateChanged` 覆盖三个服务；
- **WebSocket 服务**（`startWebSocketServer`，独立端口）：RFC 6455 子集 —— 文本 / 二进制 / 分片 / ping-pong / close；
  同一套 ACL（Origin + token）与路由管理（原生 `NativeWsRoutes` + JS 路由 + 开关 / 增删 / 列表 / 统计）；
  命中 JS 路由的连接派发 `wsConnection` → `wsMessage` → `wsClose`，JS 用 `wsSend` / `wsCloseConnection` 收发；
  **不支持**子协议、扩展（permessage-deflate）与 HTTP/2；
- **真机 UI 示例区**：App 的 `/local-server` 页面（`src/views/LocalServerPlayground.vue`）带三个服务的
  启停、ACL、路由管理、WebSocket 连接 / 消息面板和「自检」按钮，可以完全在手机上试用；
- **两端一致**：Android（`ServerSocket`）与 iOS（`Network.framework`）的错误码、
  匹配规则、超时语义完全对齐。

## 30 秒上手

```ts
import { LocalServer, createJsRouter, jsonResponse, textToBase64 } from 'capacitor-local-server';

// 静态：把 App 文档目录下的 site 暴露出去
const stat = await LocalServer.startStaticServer({
  rootDir: '/data/user/0/com.myapp.testionic/files/site',
  port: 8080,
});

// API：一条 JS 路由
await LocalServer.addListener('requestReceived', async (req) => {
  await LocalServer.respondToRequest({
    requestId: req.requestId,
    contentType: 'application/json',
    bodyBase64: textToBase64(JSON.stringify({ path: req.path })),
  });
});

// WebSocket：一条 JS 路由 + 回显
await LocalServer.addListener('wsMessage', async (msg) => {
  if (msg.routeId === 'ui-echo') {
    await LocalServer.wsSend(
      msg.isBinary
        ? { connectionId: msg.connectionId, bodyBase64: msg.bodyBase64 }
        : { connectionId: msg.connectionId, text: msg.text },
    );
  }
});
await LocalServer.startWebSocketServer({
  port: 8082,
  routes: [{ id: 'ui-echo', path: '/ws/js/echo' }],
});
```

在电脑上：

```bash
adb forward tcp:8080 tcp:8080
adb forward tcp:8082 tcp:8082
curl http://127.0.0.1:8080/              # 静态站点
curl http://127.0.0.1:8080/api/health    # 原生路由（API 服务端口）
npx wscat -c ws://127.0.0.1:8082/ws/js/echo   # WebSocket 服务（发文本 → 回显）
```

## 什么时候不该用它

- 要**公网**可访问 → 用真正的服务器 / 内网穿透；
- 要搬**几百 MB 的大文件** → 用 [`capacitor-data-channel`](../capacitor-data-channel/)
  （流式、不过桥）；
- 只是想让 WebView 读本地文件 → `Capacitor.convertFileSrc()` 就够；
- 需要 **HTTP/2**，或 WebSocket 的**子协议 / 压缩扩展**（permessage-deflate）、服务端主动 ping 心跳 →
  本插件只支持 RFC 6455 子集，请选别的方案。

## 安全默认值

- 只绑 `127.0.0.1`（不出局域网）；
- 路径穿越 / 软链逃逸一律拒绝；
- 请求头 / 请求体 / 并发数都有上限；WebSocket 单条消息默认 32 MiB（硬上限 64 MiB）、连接数默认 16；
- 需要对外时再显式 `host: '0.0.0.0'` 并配 `accessControl`。

真机上可以直接打开 App 的 `/local-server` 实验台（`src/views/LocalServerPlayground.vue`）：
三个服务都有启停 / ACL / 路由管理界面，WebSocket 还有连接 / 消息面板、发送框和「自检」按钮。
详见 [README](README.md) 的"安全与边界"与"真机 UI 示例"。
