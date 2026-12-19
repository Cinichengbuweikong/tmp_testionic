# capacitor-local-server 插件介绍

> 在设备上起一个**真正的本地 HTTP 服务**：一半是静态文件服务（把某个目录变成网站），
> 一半是 API 服务（路由写在原生侧，也可以把请求转交给 WebView 里的 JS）。
> 它是一个**插件模板** —— 骨架和平台能力已就绪，业务接口留给你继续写。

## 一句话

**让 App 变成一台能对外提供 HTTP 服务的小服务器**：同一个 Wi-Fi 下的浏览器、
同一台设备上的其它 App、或者你自己的调试脚本，都能访问 App 里的文件和数据。

## 它解决什么问题

| 场景 | 以前 | 用本插件 |
| --- | --- | --- |
| 把 App 内的网页 / 下载好的离线站点给别人看 | 只能塞进 WebView，别人看不到 | 静态服务把一个目录变成 `http://<device>:8080` |
| 给外部工具 / 局域网设备提供数据 | 只能让它们调 App 的界面 | 原生路由定义接口，外部直接 `curl` |
| 接口逻辑想写在 JS 里（复用前端代码） | 做不到 | 请求转交 WebView：`requestReceived` → `respondToRequest` |
| 临时调试 / 联调 | 需要一台服务器 | 手机就是服务器，配合 `adb forward` 即可 |

## 为什么是"模板"

做"通用 API 网关"是没意义的 —— 每个 App 的接口都不一样。所以本插件把**难点**
（HTTP 解析、连接管理、Range、CORS、访问控制、跨端行为一致、错误码）都做好，
把**业务**留给原生侧的一个文件：

- Android：`NativeRoutes.java`
- iOS：`NativeRoutes.swift`

你在里面写几条 `registry.addNative(...)`，就是这个 App 自己的 API 服务。
不需要改服务内核，也不需要碰 JS 侧的转发协议。

## 两个服务，各管一段

| | **静态文件服务**（`startStaticServer`） | **API 服务**（`startApiServer`） |
| --- | --- | --- |
| 输入 | 一个**绝对路径目录** + 端口 | 路由表 + 访问控制 + 端口 |
| 适合 | 离线站点、下载好的资源、视频/图片 | App 数据接口、外部工具调用 |
| 包括 | index / 目录列表 / SPA 回退 / Range / 缓存头 | 原生路由 / JS 路由 / ACL / 405/404 / 请求日志 |
| 独立启停 | ✅ | ✅ |

两个可以同时运行（端口不同即可）。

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
- **并发**：两个服务都**并发**处理多个请求（默认最多 16 个连接，可配 1–64；已实测 8 并发），
  静态文件按 64 KiB 分块流式发送；
- **路由管理**：`listRoutes` / `setRouteEnabled` / `addRoute` / `removeRoute`，
  带请求数 / 失败数 / 最近请求时间；
- **访问控制**：Origin 白名单 + token（header 或 query），CORS 预检自动处理；
- **可观测**：`requestLog` 事件（方法 / 路径 / 状态 / 字节 / 耗时 / 是否转发 JS）；
- **WebSocket 服务**（`startWebSocketServer`，独立端口）：RFC 6455 子集 —— 文本 / 二进制 / 分片 / ping-pong / close；
  同一套 ACL（Origin + token）与路由管理（原生 `NativeWsRoutes` + JS 路由 + 开关 / 增删 / 列表 / 统计）；
  命中 JS 路由的连接派发 `wsConnection` → `wsMessage` → `wsClose`，JS 用 `wsSend` / `wsCloseConnection` 收发；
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
```

在电脑上：

```bash
adb forward tcp:8080 tcp:8080
curl http://127.0.0.1:8080/              # 静态站点
curl http://127.0.0.1:8080/api/health    # 原生路由（API 服务端口）
```

## 什么时候不该用它

- 要**公网**可访问 → 用真正的服务器 / 内网穿透；
- 要搬**几百 MB 的大文件** → 用 [`capacitor-data-channel`](../capacitor-data-channel/)
  （流式、不过桥）；
- 只是想让 WebView 读本地文件 → `Capacitor.convertFileSrc()` 就够；
- 需要 WebSocket / HTTP/2 → 在 `HttpServerCore` 上扩展，或选别的方案。

## 安全默认值

- 只绑 `127.0.0.1`（不出局域网）；
- 路径穿越 / 软链逃逸一律拒绝；
- 请求头 / 请求体 / 并发数都有上限；
- 需要对外时再显式 `host: '0.0.0.0'` 并配 `accessControl`。

详见 [README](README.md) 的"安全与边界"。
