# HANDOFF（最新交接，2026-12-13 21:00 CST）

## 2026-12-19 22:50：capacitor-local-server 清理（准备复制到别处保存）

用户要把插件复制到别处保存 → 已清理 `plugins/capacitor-local-server/` 里的**依赖与中间产物**：

- 删除 `node_modules/`（约 23.0 MB）
- 删除 `dist/`（约 0.1 MB，tsc 产物）
- 删除 `android/build/`（约 1.7 MB，Gradle 中间产物）

保留的源码 / 必需文件：`src/`、`ios/`、`android/src/` + `build.gradle` / `gradle.properties` / `settings.gradle`、
`scripts/`（e2e-http.mjs、e2e-ws.mjs）、`README.md`、`INTRO.md`、`EXAMPLES.md`、`package.json`、
`package-lock.json`、`Package.swift`、`tsconfig.json`、`.gitignore`。
清理后 `git status --ignored -- plugins/capacitor-local-server` 已无 ignored 项（清理前 ignored 只有这三个目录）。

⚠️ **清理后要再 build 本仓库 App**：先恢复插件依赖与 dist，再 sync：

```bash
cd plugins/capacitor-local-server && npm install && npm run build
cd ../.. && npx cap sync android
```

否则 `vite build` / `cap sync` 解析不到 `capacitor-local-server`（`dist/` 已删）。
清理前最后一次验证：Android 真机探针 53/53、HTTP E2E 50/50、WS E2E 25/25；
iOS CI run `50498241389`（commit `8db4016`）success（`LS_E2E|all checks passed` + `LS_WS_E2E|all checks passed`）。
本次只删 ignored 产物、不改代码；只提交本 HANDOFF 记录并推送。

---

## 2026-12-19 晚：真机 UI 示例区 + 测试视角回归 + README / INTRO 刷新

- **`src/views/LocalServerPlayground.vue`**（真机 `/local-server` 页面）新增 WebSocket 区：
  - 服务卡片：端口（默认 18092）/ 消息上限（默认 256 KB 示例值）/ token / Origin、启动 / 停止、
    ACL 与统计、`wsInfo`；顶部 chip 增加 `ws:端口`；「全部停止」依次停 ws / api / static；
  - WebSocket 路由表：启用开关、删除 JS 路由、添加 JS 路由、连接 / 活跃 / 消息 / 失败列；
  - 连接 / 消息面板：`wsConnection` / `wsMessage` / `wsClose` 事件列表、「用此连接」+ 文本输入框 +「发送」(`wsSend`)；
  - 页面监听会处理两个 UI 路由：`ui-ws-echo`（`/ws/js/echo`，文本 / 二进制回显）、`ui-ws-welcome`（连接即 `wsSend` 欢迎）；
  - 监听注册重构为 `registerListeners()`（`registerJsHandler` + `registerWsHandler` + requestLog + stateChanged），mounted 调用。
- **测试视角回归中发现的页面 bug（已修）**：普通页面点「自检」时，页面自己的 requestReceived router 与探针的 router
  同时响应 `/api/js/hello` → 宿主 `e2e-http` 的 `api/concurrent-8` 失败（49/50：8 个响应体不同）。
  **修复**：`runSelfTest()` 在普通页面先 `LocalServer.removeAllListeners()` 清掉页面监听 → 跑探针 →
  再 `removeAllListeners()` → `registerListeners()` 接回页面监听（探针启动的服务保留；自检后想用回 UI 端口 / ACL 要先停止再启动）；
  **autotest 模式（`this.autotest`）不动监听**，探针监听仍留给宿主 E2E（CI 逻辑不变）。
- **真机验证（普通 APK，`build/app-normal-ui.apk`）**：
  - UI 启动 WebSocket → Node 内置 WebSocket 客户端：`ui-ws-echo` 文本 / 二进制回显、`ui-ws-welcome`、原生 `/ws/echo` 4/4 通过；
  - UI 路由 启用/禁用、`addWsRoute` / `deleteWsRoute`（`ui-temp`）通过；「用此连接」+ 发送框 `wsSend` 客户端收到；
  - UI 设 `requireToken` → 无 token / 错 token 被拒、正确 token 通过；禁用 `ui-ws-echo` 后带 token 也被拒，启用后恢复；
  - UI 停止：客户端收到 close 1001 "server stopping"、新连接被拒；随后 UI 启动 static / api / ws（`stopAll` 后重新启动）宿主 curl/WS 正常；
  - UI「自检」按钮：53/53，之后 `handlerReady=true` / `wsHandlerReady=true` / 6 个 handle 恢复；
  - 探索测试（Node 内置 WebSocket）：空文本、空二进制、100 KB 二进制回显、无 code close → 1005、带 reason close、未知路由拒绝，6/6 通过；
  - 重新装 **autotest** APK 再跑：探针 **53/53**、HTTP E2E **50/50**、WS E2E **25/25**（Android 真机 `32e93a6d`）。iOS CI 未改原生 Swift，无需重跑。
- **文档**：README 顶部改为「三个服务」+ 20 方法 + 6 事件；模板段加 NativeWsRoutes；Quick start 加 WS；
  并发 / ACL / requestLog 措辞更新；新增「真机 UI 示例（LocalServerPlayground）」章节；验证状态补 UI 走查与探索测试；
  末尾「使用例」用新的 LocalServerPlayground.vue 重新生成（template+script，省略 style；24185 → 38366 字符）。
  INTRO.md 全文同步（三个服务表、能力清单、30 秒上手加 WS、限制 / 安全默认 / UI 提及）。
  （2026-12-19 23:10 补：EXAMPLES.md 也同步了 WebSocket —— 新增第 11–13 节：JS 路由 / 事件、原生 WS 路由 Android/iOS、
  真机 UI 示例与典型组合；第 7 节加 WS 统计片段；第 9 节排错表加 WS 行；第 10 节改模板提到 NativeWsRoutes。）
- **未提交的临时文件**（都在 gitignored 的 `build/`）：`ui-ws-test.mjs` / `ui-ws-edge.mjs` / `ui-ws-auth.mjs` /
  `ui-hold.mjs` / `regen-readme-example.cjs` / `app-normal-ui.apk` / `ci-ios-job.log` / `ci-artifact.zip`。

---

## 2026-12-19：capacitor-local-server 新增 WebSocket Server（Android + iOS + TS）

**新增 API（9 个方法，TS/Java/Swift 20/20/20 对齐）**：
`startWebSocketServer` / `stopWebSocketServer` / `getWebSocketServerInfo` /
`listWsRoutes` / `setWsRouteEnabled` / `addWsRoute` / `removeWsRoute` / `wsSend` / `wsCloseConnection`；
事件 `wsConnection` / `wsMessage` / `wsClose`；`stateChanged` 增加 `webSocketServer` 字段。

**设计**：独立端口/路由/ACL/限流，**和 HTTP（静态/API）分别启停、互不影响**；与 API 同一套
`AccessControl`（Origin 白名单 + token）和路径匹配（`:param` / `*` 通配 / 特异性）；
原生路由在 `NativeWsRoutes.java` / `NativeWsRoutes.swift`（ws.echo / ws.hello / ws.info / ws.js）；
JS 路由动态增删，命中后连生命周期转成 `wsConnection` → `wsMessage` → `wsClose`，JS 用 `wsSend`（text 或 bodyBase64 二选一）/ `wsCloseConnection`。
协议：RFC 6455 子集（客户端 mask 强制、分片重组、ping→pong、close 回显、UTF-8 校验、1002/1007/1009/1011 close code、
`maxMessageBytes` 默认 32 MiB / 硬上限 64 MiB；不支持子协议与扩展）。握手失败是 HTTP JSON 错误
（E_NOT_WEBSOCKET / E_VERSION_UNSUPPORTED(426) / E_ORIGIN_DENIED / E_UNAUTHORIZED / E_NO_ROUTE / E_ROUTE_DISABLED /
E_NO_JS_LISTENER(503) / 等）。WebSocket 路由 id 自动生成 `ws-N`。

**测试（新增 `scripts/e2e-ws.mjs` 裸 socket 客户端 25 项；探针 33 → 53 项）**
- Android 真机 `32e93a6d`：探针 **53/53**、HTTP E2E **50/50**、WS E2E **25/25**；
- Android 模拟器 Pixel_6：探针 **53/53**、HTTP E2E **50/50**、WS E2E **25/25**；
- iOS CI：**run 50494400726（commit `455e936`）success**，`LS_E2E|all checks passed` + `LS_WS_E2E|all checks passed`；
  期间修了 3 个 iOS 问题：
  1) `WebSocketServer.swift` 少 `import Capacitor`（CAPLog 找不到，编译失败）→ `be2da3e`；
  2) iOS CI 加了 WS E2E 步骤后只剩 `ws/close-handshake` 失败（24/25）：发送 close 帧的
     completion 用 `[weak self]`，处理器线程 unregister 后 WsConnection 被提前释放，
     `connection.cancel()` 永远没执行（连接泄漏）→ 改成强引用 self，并在 `finish()` 里统一
     `server.unregister(self)`（也修了**握手被拒的连接从不释放连接表与信号量**的泄漏）→ `455e936`；
  3) iOS close 帧后 FIN 的到达时序：`e2e-ws` 的 close-handshake 改成最多轮询 2 秒等 socket 关闭 → `ed8294c`；
  - 相关 commit：`48d58e6`（功能）、`be2da3e`、`67bc418`（iOS workflow 增加 WS E2E 步骤与日志上载）、
    `ed8294c`、`455e936`（最终绿）；
- 真机测试中发现并修的 Android 问题：
  1) Linux 风格：另一线程 `socket.close()` 叫不醒阻塞在 `in.read()` 的 worker → `WsConnection.closeSocketQuietly()` 先 `shutdownInput()`；
  2) `stopWebSocketServer` 在主线程写 close 帧 → `NetworkOnMainThreadException` 被吞、连接关不掉 →
     `WebSocketServer.stop()` 用一个临时后台线程发 1001 close 帧（join 800ms）+ `forceCloseQuietly()` 兜底；
     `WsConnection.close()` 也 catch RuntimeException 后仍关 socket；
- 探针新增 `wsSurvivesApiStop` / `wsSurvivesApiRestart` / `wsStopKeepsHttp` / `wsJsRoutesRemovedOnStop` /
  `wsRestartKeepsHttp` —— 验证 HTTP 与 WebSocket **分别启停互不影响**。

**未做**：Playground UI 未加 WebSocket 面板（只有 API + 探针 + E2E 覆盖）；README/INTRO 已补 WebSocket 章节。

---

> **2026-12-13 23:35 追加：正常版 App（含三套运行时）已构建并装到真机 `32e93a6d`。**
> - APK：`android/app/build/outputs/apk/debug/app-debug.apk`，**102.8 MB**，versionName 1.0，
>   lastUpdateTime 2026-12-13 23:35:11；Web 资源是**非 autotest** 正常构建。
> - `capacitor-linux`：仓库里 Android 运行时本来不存在，已用 `plugins/capacitor-linux/scripts/fetch-linux-runtime.py`
>   生成 `runtime/android/`（**91.8 MB**，gitignored）：kernel 10.6MB / rootfs.cpio 6.1MB /
>   rootfs.tar 5.2MB / QEMU 29.5MB + 69 个依赖 so（jniLibs 共 65.7MB）。真机验证
>   `Linux.start()` → `exec('cat /etc/alpine-release; uname -a')` 返回 `3.25.0` / `Linux capinux 7.3.8-0-virt aarch64`。
> - `capacitor-python`：Chaquopy CPython **3.11.17** 已打进 APK（`assets/chaquopy/*` 48 项）；
>   真机 `Python.initialize()` → `native/android`，`exec('6*7')` → `"42"`，并成功写文件后用 NativeFiles 读回。
> - `capacitor-local-server`：真机启动静态 18090 / API 18091，宿主 curl 验证 `hello.txt`、
>   `/api/health`、`/api/echo` 全部正常；`#/local-server` 页面正常渲染（显示服务运行中）。
> - 网络备注：packages.termux.dev 当时只有 ~10KB/s，给 fetch 脚本加了 `TERMUX_APT_BASE` 环境变量
>   （仅覆盖 URL 前缀，默认值不变），用 BFSU 镜像完成下载；该脚本改动未提交。
> - 收尾：测试用的 18090/18091 已停、`adb forward` 已清；App 留在首页运行。

> **先读这一节。** 下面的 2026-12-02 ~ 12-05 章节是历史过程记录；其中"ANSI 过滤在原生"
> 以及"JS 默认过滤 / consoleOutputRaw / attachLinux"等说法均已被 2026-12-06 的改动推翻。
> 当前事实：**原生只发原始字节；纯文本由调用方用 `capacitor-linux/utils` 的 `ansiStrip`
> 自行过滤；xterm 插件用通用 `connect()` 接线**。若与各插件 README 冲突，以本节 + README 为准。

---

## 2026-12-13（晚 4）：全量复审第二轮 → 修 8 个问题（含一个真实竞态）

> 用户要求"全量、仔细、测试视角"再查一遍，三端重新验证。本轮重点是跨端一致性、并发竞态、
> 协议边角；发现的问题都有真机/模拟器验证，iOS 侧由 CI 验证。

### 1. 本轮发现并修复

| # | 问题 | 修复 |
| --- | --- | --- |
| 1 | **JS 转发竞态**（真实偶发 503）：JS 回得很快时，`broker.complete()` 在 HTTP 线程执行 `await()` 之前就把 pending 删掉，`await()` 找不到 → 误判 `UNKNOWN_REQUEST` → 503。8 并发时实际偶发过一次 | `complete()` 只标记 done、**不删除**；由 `await()` 取走后删除；取走后记 `ALREADY_RESPONDED` 供重复回应判断；交付失败/中断路径显式 `discard()` 防泄漏（Java + Swift） |
| 2 | **Android 响应头大小写重复**：`setHeader` 用大小写敏感的 map，同时写 `Content-Type` 和 `content-type` 会发出两个头 | `setHeader` 大小写不敏感替换（与 iOS 一致）；JS `jsonResponse/textResponse/binaryResponse` 也做同样合并 |
| 3 | **iOS 目录列表忽略 `showHidden`**：`contentsOfDirectory(.skipsHiddenFiles)` 永远跳过隐藏文件 | 改为列出全部、按 `showHidden` 条件过滤（与 Java 一致） |
| 4 | **iOS 不可读文件会"空响应"**：200 头已发出后 `FileHandle` 打不开 → 客户端拿到空回复 | 发送前检查可读性，不可读 → `404`（两端都加） |
| 5 | **iOS 不支持 `Expect: 100-continue`**：curl 大 body 会白等 ~1s | iOS 解析完头先回 `100 Continue` 再读 body（Java 原本支持）；新增裸 socket E2E |
| 6 | **iOS `Range: bytes=0-abc` 退化成整文件**（`Int64(...) ?? size-1`） | 非数字 end → `416`（与 Java 一致）；E2E 增加断言 |
| 7 | **iOS `Int64(Double)` 可能 crash**：JS 传 `maxBodyBytes: 1e300/Infinity/NaN` 时 `Int64()` 越界会 fatal | `safeBodyBytes()`：负数→0，非有限/越界→默认值 |
| 8 | **`Content-Length` 非法时两端行为不一致**：Android 当 0 继续，iOS 400 | Android 也严格 `400 E_BAD_REQUEST`；请求行多空格容错 |
| 9 | **`bytesServed` 把 HEAD/204/304 的声明长度算进去** | 只统计真正发送 body 的响应 |
| 10 | **iOS 连接超时/work item 与 `finish()` 跨线程读写**；`newConnectionHandler` 在 self 释放时未取消连接 | `timeoutWork` 全部用 `finishLock` 保护；self 为空时 `connection.cancel()` |
| 11 | **iOS 头值只接受 String**（数字/布尔会被判 `INVALID_HEADER`），Android 会转字符串 | iOS 用 `headerValueString()`（NSNumber/CFBoolean → 字符串）对齐 |

### 2. 测试变化

- E2E：48 → **50**（`api/duplicate-case-headers`、`api/expect-100-continue`，以及 Range 非数字 end 的 416 断言）；
- 探针：33 项（不变）；
- JS 单测：22 → **24**（`router/head-route`、`response/content-type-merge`）。

### 3. 验证（本轮）

| 环境 | 探针 | 宿主 E2E |
| --- | --- | --- |
| **Android 真机**（`32e93a6d`） | 33/33 | **50/50 × 5 轮**（修竞态后连续 5 次全绿） |
| **Android 模拟器**（Pixel_6 / x86_64 / API 36） | 33/33 | **50/50 × 2 轮** |
| **iOS CI**（run **49123430470**，commit `b0c55a2` → success，`LS_E2E\|all checks passed`） | 33/33 | **50/50** |

手动验证：真机上 `showHidden: true + directoryListing: true` 时 `.hidden.txt` 可访问（200）。

### 4. 备注

- 本轮还把 README 的用户追加内容（`## 使用例`）一起提交了（`269b97c`），
  HANDOFF 仍保持本地未提交；
- 收尾：README 补记本轮修复的行为承诺（`07c0682` 已推送：JS 提前回应不会 503、
  `showHidden` 覆盖目录列表、`respondToRequest` 校验失败留给客户端 504）；
- 插件再次清理（可移动保存）：删 `dist/`（0.1MB）、`node_modules/`（23MB）、
  `android/build/`（1.2MB），剩 **52 文件 / 0.48MB**；
- 复查后仍**不改**的：Android `hasListeners` 的 Capacitor 内部 HashMap 竞态（改造成本 >
  收益，文档继续要求"先 addListener 再启服务"）；1xx 作为最终响应（用户显式给 1xx 才发生）。

---

## 2026-12-13（晚 3）：测试视角复审 → 修 9 个问题 + 5 项新 E2E

> 用户要求"转到测试视角重新检查、修复、并三端重新验证"。下面是本轮发现并修复的实际行为问题
> （不是纯文档），全部有真机/模拟器验证；iOS 侧等 CI 结果。

### 1. 复审发现并修复

| # | 问题 | 修复 |
| --- | --- | --- |
| 1 | **CORS 预检不回显自定义请求头**：`Access-Control-Allow-Headers` 是固定列表，浏览器带 `X-Client-Tag` 之类头时预检失败（fetch 报 CORS 错） | 把 `Access-Control-Request-Headers` 与默认列表**合并回显**（Java/Swift 各一份 `Cors.mergeHeaders`） |
| 2 | **HEAD-only 路由永远匹配不到**：`matchesMethod` 把 HEAD 归一成 GET，`method:'HEAD'` 路由无法命中 | GET 路由兼任 HEAD；HEAD 路由只答 HEAD；JS `createJsRouter` 同步 |
| 3 | **iOS 请求体没按 Content-Length 截断**：客户端多发/粘包时多余字节混进 body（Android 是精确读） | iOS 在 `dispatchRequest` 里按 `bodyExpected` 截断 |
| 4 | **iOS 请求头缺少总大小/单行限制**（只在"没找到结束符"时限 32KB） | 解析前检查 32KB 总大小 + 8KB 单行（与 Android 对齐） |
| 5 | **indexFiles / SPA 回退可被软链逃逸**：根目录里指向外部的 `index.html` 软链会被服务 | index/SPA 回退也做 canonical 包含检查；`indexFiles` 只接受纯文件名 |
| 6 | **`cacheControl` 可注入 CR/LF**（响应头注入） | 启动时校验，违规 `E_INVALID_HEADER` |
| 7 | **204/304 仍会发送 body**（JS 返回 204+body 时） | 统一不发 body，`Content-Length: 0` |
| 8 | **NativeRoutes 写错会让插件 `load()` 抛异常**（Android 可能崩 App） | 捕获并 `Log.e`（与 iOS 的 do/catch 一致） |
| 9 | **路由 path 带 `?`/`#`** 永远匹配不到 | 注册时直接 `INVALID_ROUTE_PATH` |

### 2. 新增 E2E（43 → 48）与探针（32 → 33）

- `api/head-only-route`：HEAD 200 且无 body（`Content-Length` 仍真实）、GET → 405 + `Allow: HEAD`；
- `api/204-with-body-suppressed`：204 + body 被丢弃、`Content-Length: 0`、自定义头保留；
- `api/body-truncated-to-content-length`：客户端多发 5 字节，处理函数只拿到声明长度；
- `api/headers-too-large-431`：40KB 请求头 → 431；
- `api/preflight-custom-headers`：预检回显 `x-client-tag` 且保留默认头；
- 探针增加 `queryPathRejected`（`?` 路径被拒）。

### 3. 测试（本轮重新跑）

| 环境 | 探针 | 宿主 E2E |
| --- | --- | --- |
| **Android 真机**（`32e93a6d`） | 33/33 | **48/48** |
| **Android 模拟器**（Pixel_6 / x86_64 / API 36） | 33/33 | **48/48** |
| **iOS CI**（run **49117761618**，commit `1cd578f` → success，`LS_E2E\|all checks passed`） | 33/33 | **48/48** |

> 小插曲：`Cors.swift` 第一次（和第二次）写入没有落盘，导致 `07d8ba3` 只有调用方改了签名；
> 推送前核对 `git show --stat` 时发现，补成 `1cd578f`（含 `String(Substring)` 修正）后才让 CI 跑。

### 4. 评估后不改（记录原因，避免下次重复讨论）

- **Android `hasListeners` 读的是 Capacitor 内部的 `HashMap`**（非并发容器），理论上与
  `addListener` 有竞态，极端情况下可能偶发 `E_NO_JS_LISTENER`。要彻底修得覆盖 Capacitor 的
  `addListener`（`@PluginMethod` 注册在基类方法上），风险和收益不成比例；文档继续要求
  "先 `addListener` 再启服务"。
- 响应头 `Server` 在 JS 自己写时会重复一次 —— 无害，不改。
- 长连接 / gzip / 多段 Range / WebSocket 属于功能扩展，不做（README 已列限制）。

### 5. 收尾（本轮最后，未提交）

- README 按最新实现补齐/纠错：HEAD 语义（含 HEAD-only 路由）、CORS 预检回显自定义头、
  请求体按 Content-Length 截断、204/304 不发 body、`indexFiles`/`cacheControl` 约束、
  静态 index/SPA 的软链包含检查、`NativeRoutes` 注册失败只记日志、插件自身构建命令；
- **用户自己编辑的 README 内容原样保留**：`// 先 addListener 再启服务` 注释和末尾
  `## 使用例`（完整 `LocalServerPlayground.vue` 源码，634 行）都未改动；
- 插件已清理，可整体移走：删掉 `dist/`（0.1MB）、`node_modules/`（23MB）、
  `android/build/`（1.2MB），剩 **52 文件 / 0.46MB**；换机器后
  `npm install && npm run build` 即可；
- 本次所有改动（README + HANDOFF）**未提交**（按用户要求）。

---

## 2026-12-13（晚 2）：capacitor-local-server 文档补齐 + 请求头/响应头

> 用户 review README 后提了 9 个文档问题 + 1 个功能要求，已全部处理。
> 代码（`d63a0fe`，CI run **49111191230 success**）在 main；本文件仍只写本地（未提交）。

### 1. 9 个文档问题的结论（都已写进 README 对应章节）

| # | 问题 | 结论 |
| --- | --- | --- |
| 1 | `RouteInfo.path` 指路由吗 | 是**路由路径**（注册时写的 `path`，可含 `:param` / 结尾 `*`），不是实际请求路径；README + `definitions.ts` 已改 |
| 2 | JS 路由停服后启用状态保留吗 | **不保留**：`stopApiServer()` 会**整体删除** JS 路由；只有**原生路由**的启用状态跨启停保留（写在 `setRouteEnabled` 一节） |
| 3 | `bodyBase64` 是"请求体"还是"请求体+字节数" | 只是**请求体**（base64，空串 = 无 body）；字节数是独立字段 `bodyBytes` |
| 4 | `requestLog` 的"两个服务都有" | 指 **API 服务（`server:'api'`）和静态文件服务（`server:'static'`）都会派发** |
| 5 | ACL 是什么 | Access Control List：**来源白名单 + token** 两条简单规则，不是 OAuth |
| 6 | 支持并发吗 | **支持**：两个服务都并发处理多连接（默认 16，可配 1–64）；每连接一个请求；JS 转发会占用一个工作线程等待 |
| 7 | ApiRequest / ApiResponse 完整字段 | Java / Swift 源码注释已逐个补全；README 有两张完整跨端对照表 |
| 8 | `HEAD` 按 `GET` 匹配、响应不带 body | 路由匹配把 HEAD 当 GET（GET 路由能答 HEAD），**处理函数照常执行**，但服务端不发送响应体（`Content-Length` 仍真实） |
| 9 | 错误码含义 | README 现在 3 张表：插件 `reject` code / HTTP 响应 code（含 HTTP 状态 + 含义）/ `respondToRequest` 的 `reason` |

### 2. 功能：读请求头 / 写响应头

两端本来就能读写头，本轮**补全 API、示例、测试、文档**：

- 原生：`req.headers()` / `req.header(name)`；`res.setHeader` / **新增 `res.setHeaders(map)`** /
  `res.setHeaderIfAbsent` / `res.setContentType`；
- JS：`requestReceived` 载荷的 `headers`（键小写）；`respondToRequest({ headers })`；
- 示例：`/api/health` 写 `X-Server-Platform` / `X-Route-Id`；**新增 `/api/native/headers`**
  （读请求头 + 写响应头）；JS 侧新增 `/api/js/headers`（回显 tag 到响应头）；
- E2E 从 41 项增加到 **43 项**（新增原生 / JS 的"读请求头 + 写响应头"双向检查）；
- `forwardToJs()` **之前**设置的头会保留，JS 回应里的同名头覆盖它。

### 3. 顺带修掉的跨端漂移 + 健壮性

- `E_INVALID_ACCESS_CONTROL`（Java 之前是 `INVALID_ACCESS_CONTROL`）；
- `E_NOT_FOUND`（`disabledRoutes` 未知 id；Java 之前是 `NOT_FOUND`）；
- `INVALID_ROUTE`（Swift 之前是 `E_INVALID_ROUTE`）；
- Android 读超时补 **408 `E_REQUEST_TIMEOUT`**；iOS 请求头/体不完整补
  **400 `E_BAD_REQUEST` / `E_BAD_BODY`**（之前 iOS 直接关连接）；
- 删除未使用的 `E_SERVER_STOPPING` / `E_ROUTE_FAILED`；
- 响应头保留名单（`Connection` / `Content-Length` / `Transfer-Encoding` / `Date`）写进文档。

### 4. 测试（本轮三端重跑，全绿）

| 环境 | 探针 | 宿主 E2E |
| --- | --- | --- |
| **Android 真机**（`32e93a6d`） | 32/32 | **43/43** |
| **Android 模拟器**（Pixel_6 / x86_64 / API 36） | 32/32 | **43/43** |
| **iOS CI**（run **49111191230**，commit `d63a0fe`） | 32/32 | **43/43**（`LS_E2E\|all checks passed`） |

复现命令同上一节；`npm run selftest`（JS 工具单测）仍是 22/22。

### 5. 备注

- README 已重写为"完整 API 参考"：11 方法 + 3 事件 + 所有参数/返回字段、HTTP 方法支持、
  并发模型、HEAD 语义、ACL、请求/响应头、3 张错误码表、已知限制；
- `definitions.ts` 同步更新（`RouteInfo.path`、`setRouteEnabled` 状态保留、`bodyBase64`、
  `requestLog.server`、ACL 说明、`RespondToRequestResult.reason` 增加 `ALREADY_RESPONDED`）；
- 文档最后一轮 polish（README 的 removeRoute 参数表 / JsRouteResponse 字段表）单独提交，
  会再触发一次 docs-only CI（应同样通过）；
- 用户第二轮 review 又补了两处（commit `ebdd45b`）：`respondToRequest` 的
  `RespondToRequestOptions` 完整结构体（逐字段注释），以及"**没有任何 `LocalServer.*` API 或
  `createJsRouter()` 返回 `JsRouteResponse`**"的说明 + 7 个相关 API 的返回类型对照表。

---

## 2026-12-13（晚）：新插件 capacitor-local-server（本地 HTTP 服务模板）

> 本节是**最新**交接。代码已 push 到 `origin/main`（`34aa7b0`），本文件只写本地（未提交）。
> 其它插件本轮没有改动。

### 1. 一句话

新增 `plugins/capacitor-local-server/`（npm `capacitor-local-server`，jsName `LocalServer`，
11 个方法）：在设备上起**两个独立 HTTP 服务** ——
**静态文件服务**（把一个绝对路径目录通过 HTTP 暴露）和 **API 服务**
（路由在原生侧 `NativeRoutes` 扩展，可把请求转交给 WebView JS，响应体 base64）。
定位是**插件模板**：服务内核 / 协议 / ACL / 错误码 / 测试都已完成，业务路由留给使用者。

### 2. 文件与职责

| 位置 | 作用 |
| --- | --- |
| `src/definitions.ts` | 完整 API 契约（11 方法 + 3 事件 + 所有类型/TSDoc） |
| `src/helpers.ts` | base64、路径匹配（与原生同一套规则）、`createJsRouter`、响应构造 |
| `android/.../HttpServerCore.java` | `ServerSocket` + 线程池 + 请求解析 / 响应写出 |
| `android/.../StaticFileServer.java` / `ApiServer.java` | 两个服务（路由/ACL/CORS/日志） |
| `android/.../RouteRegistry.java` / `Route.java` / `AccessControl.java` / `JsRequestBroker.java` | 路由表 / 路由 / ACL / 原生↔JS 等待 |
| `android/.../NativeRoutes.java` | **模板扩展点**（5 条示例路由，含 `forwardToJs`） |
| `ios/Sources/LocalServerPlugin/*.swift` | 与 Java 一一对应的 Swift 实现（`NWListener`/`NWConnection`） |
| `ios/.../NativeRoutes.swift` | **模板扩展点**（与 Java 侧路由保持一致） |
| `scripts/e2e-http.mjs` | 宿主侧 HTTP E2E（41 项；真机/模拟器/CI 共用） |
| `scripts/selftest-helpers.mjs` | JS 工具单测（22 项，Node 直接跑 `.ts`） |
| `src/lib/local-server-selftest.js` | App 内探针（32 项，结束时**故意不停止**服务，留给宿主 E2E） |
| `src/views/LocalServerPlayground.vue` | 测试页 `/#/local-server` |
| `.github/workflows/ios.yml` | 新增 "Local server HTTP E2E" 步骤（宿主 curl/node 直连模拟器里的 App） |

### 3. 关键设计

- 两个服务各持有一个 `HttpServerCore` 实例，完全独立（端口由调用方保证不同）；
- 路由匹配：`:param` 匹配单段、结尾 `*` 通配、特异性 = `字面量×2 + 参数段`，同分取先注册；
  路径匹配但方法不匹配 → `405 + Allow`；禁用 → `404 E_ROUTE_DISABLED`；
- 转交 JS：工作线程 `notifyListeners("requestReceived")` → JS `respondToRequest`
  → `CountDownLatch` / `DispatchSemaphore` 唤醒 → 写回响应；
  无监听 → `503 E_NO_JS_LISTENER`，超时 → `504 E_JS_TIMEOUT`，停服 → `503 E_SERVER_STOPPED`；
- 响应体 base64，**不设上限**（256 KiB 二进制回环实测；1 MiB 静态文件校验），
  文档明确提醒不要用它搬大文件；
- ACL：Origin 白名单 + token（header / query），顺序 origin → token → 路由，预检免 token；
- 默认只绑 `127.0.0.1`；`host:'0.0.0.0'` 才对外（iOS 需要 `NSLocalNetworkUsageDescription`）；
- 两端的错误码 / 匹配规则 / 超时语义完全对齐（`npm run audit:plugins` 无告警）。

### 4. 测试结果（三端全绿）

| 环境 | App 内探针 | 宿主 HTTP E2E |
| --- | --- | --- |
| **Android 真机**（Redmi K30S / Android 10 / arm64，`32e93a6d`） | **32/32** | **41/41** |
| **Android 模拟器**（Pixel_6 / x86_64 / API 36） | **32/32** | **41/41** |
| **iOS 模拟器**（GitHub Actions `ios.yml` run **`49090725866`** → **success**） | **32/32**（`PLUGIN_LOCALSERVER`） | **41/41**（`LOCAL_SERVER_E2E`） |

E2E 覆盖：静态 index / HEAD / Range（含 suffix、416）/ 404 / 路径穿越（原文 + `%2e%2e`）/
隐藏文件 / 中文路径 / 1 MiB 文件 SHA-256 / 405 / CORS 放行与拒绝；API 的 token（header + query）/
Origin 白名单 / 预检 / 405+Allow / 禁用路由 / 404 / JS 转发 JSON / 动态路由 / UTF-8 / 204 /
**256 KiB 二进制回环** / JS 超时 504 / 411 / 413 / 8 并发。

复现命令：

```powershell
# 1) 构建插件 + web（autotest 模式）+ 装到设备
npm run build:plugins
$env:VITE_AUTOTEST='1'; $env:VITE_AUTOTEST_ONLY='localserver'; npx vite build
npx cap sync android
cd android; $env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'
.\gradlew.bat assembleDebug --console=plain
adb -s 32e93a6d install -r app/build/outputs/apk/debug/app-debug.apk

# 2) 等 App 里探针跑完（PLUGIN_LOCALSERVER / window.__pluginTestResult.ok===true）后：
adb -s 32e93a6d forward tcp:18090 tcp:18090
adb -s 32e93a6d forward tcp:18091 tcp:18091
node plugins/capacitor-local-server/scripts/e2e-http.mjs

# 3) 纯 JS 工具自测（不需要设备）
cd plugins/capacitor-local-server; npm run selftest
```

CI 里 `ios.yml` 的流程：`VITE_AUTOTEST_ONLY=linux` → App 启动后先跑 local-server 探针
（把服务留在 18090/18091）→ 再跑 Linux 探针 → 步骤 17 从宿主跑 `e2e-http.mjs`
（iOS 模拟器与宿主共享 loopback，所以能直连）。

### 5. 本轮踩过的坑（下次别再踩）

1. **WebView 自己的 origin 必须进 ACL**：页面里 `fetch('http://127.0.0.1:...')` 如果
   `allowedOrigins` 不含 `https://localhost`（Android）/ `capacitor://localhost`（iOS），
   浏览器只会报 `Failed to fetch`（真实原因是 403）。探针白名单已包含这四个。
2. **`startStaticServer` / `startApiServer` 是幂等的**：服务已运行就直接返回现有信息，
   所以"非法参数必须被拒绝"的检查必须在启动**之前**做（探针第一版就踩了这个）。
3. **Android 的 `Base64.decode` 很宽松**（`"!!!"` → 空内容），iOS 的 `Data(base64Encoded:)` 严格
   → 同一个非法请求两端结果不同。现在 Android 走 `Base64Util.decodeStrict`，两端都回
   `INVALID_BASE64`。
4. **iOS 的 internal 协议 witness 不能声明 `public`**：`ApiServer.JsBridge` / `Observer`、
   `StaticFileServer.Observer` 都是 internal，第一次 CI 编译就挂在
   `public func onRequestLog(_ entry: ServerLog)`（`method cannot be declared public ...`）。
5. **模拟器/真机都很慢**：宿主 E2E 之前必须轮询 `/hello.txt` 直到 200（CI 步骤已实现），
   否则会 `socket hang up`。
6. **Swift 单表达式闭包返回 `ApiResponse`** 时不要赌类型推断 —— `NativeRoutes` 里统一写
   `_ = res.sendJson(...)`。
7. `indexFiles` 命中目录时不能当文件服务（已加 `!isDirectory` 判断）。

### 6. 已知边界 / 下一步

- **iOS 真机未回归**（CI 只跑模拟器）；`host:'0.0.0.0'` 在 iOS 上还需要
  `NSLocalNetworkUsageDescription` 才会弹本地网络权限；
- HTTP/1.1 **keep-alive 未实现**（每连接一个请求，`Connection: close`）；
- 只支持**单段 Range**；无 gzip；无 WebSocket / HTTP/2（要的话扩展 `HttpServerCore`，两端各一份）；
- 请求体必须带 `Content-Length`（chunked → 411）；`maxBodyBytes=0` 也有 1 GiB 硬上限；
- **Activity / bridge 重建**会丢 JS 路由、原生路由启用状态回默认（插件实例随 bridge 重建）；
- 后台时 WebView 挂起 → 转交 JS 的请求会超时；iOS 进程挂起后端口不可用。

### 7. 页面与调试入口

- 测试页：`#/local-server`（启停 / 路由表开关 / 动态增删 / 请求日志 / JS 转发列表 / 自检）；
- `window.__localServer = { LocalServer, runLocalServerProbe, stopLocalServerProbe }`
  （`PluginTestView` 里注册，CDP 可直接驱动）；
- `window.__localServerPlayground`（测试页里注册）。

---

## 2026-12-13：capacitor-linux 收尾 / 清理 / 当前交接


> 本节是本次会话的最新状态；下面的 2026-12-10、12-05、12-02 等都是历史记录。
> **本次 HANDOFF 更新没有提交 GitHub**（用户要求只写本地交接）；代码已经直接 push 到
> `origin/main`，当前本地/远端都是 `23305a7`，除本文件外工作区干净。

### 1. 当前仓库和插件状态

- 当前 `main` = `origin/main` = `23305a7 docs(linux): cite latest committed-engine CI run`。
- 本轮之前的代码提交（已在 GitHub）：`92d0c80`（Linux 修复/测试）、`c16b0db`（iOS stress
  语义）、`9e38d3d`（CI 用入库引擎 + README）、`e686280`（保存最新 CapISH artifact）、
  `f4e3316`/`23305a7`（README 收尾）。本轮是**直接 `git push`**，没有再走 API 推送。
- `plugins/capacitor-python` 清理后约 **0.34 MB / 35 文件**。
- `plugins/capacitor-linux` 清理后约 **8.28 MB / 51 文件**。
- 两边 `git status` 干净；`HANDOFF.md` 是唯一本地修改（未提交）。
- 根项目 `node_modules`、Android App 的 `android/app/build` 等**没有**清理；只清了这两个
  插件内部的生成物/依赖，方便整个插件目录移走。

### 2. 清理明细（方便恢复）

已删除（均为可重建生成物/依赖）：

```text
plugins/capacitor-python/dist/
plugins/capacitor-python/node_modules/
plugins/capacitor-python/android/build/
plugins/capacitor-linux/dist/
plugins/capacitor-linux/node_modules/
plugins/capacitor-linux/android/build/
plugins/capacitor-linux/runtime/        # Android kernel/rootfs/QEMU，~173 MB
```

注意：

- `plugins/capacitor-python/runtime/worker.mjs` 是 **Git 跟踪的源码**，清理时误删后已恢复，
  当前保留。不要把它当成生成物删掉。
- Python 的 `android/build/` 里原本包含 Chaquopy/Python env、pip/site-packages；删除后
  Android Python 首次构建会重新生成。
- Linux 的 `runtime/` 删除后 Android 端会报 `ENGINE_MISSING`，需要重新 fetch：
  `cd plugins/capacitor-linux && python3 scripts/fetch-linux-runtime.py`。
- Python 各平台运行时（Android Pyodide / iOS Python-Apple-support）也不在插件内，需要按
  `plugins/capacitor-python/README.md` 的 fetch 脚本重新下载。
- 删除总量约 **904 MB**。

### 3. iOS ISH 产物：必须保留，已入库

**用户明确要求：只留这一份 ISH，不要删除，且 Linux 插件 clone 后 iOS 直接可用。**

已保留并通过 sha256 校验：

```text
plugins/capacitor-linux/ios/CapISH.xcframework/                 # device arm64 + simulator arm64
  ios-arm64/libcapish.a                 30DE97BF7D5DFF73DB0A042880DE4278A0C2A98DEB8AD632B778051E3436D55B
  ios-arm64-simulator/libcapish.a       564C1F9E9C023BB1067FAAFAC87AA10BC0C51ADA6DA456B595D0050355E500BA
plugins/capacitor-linux/ios/ish-headers/ISHShellExecutor.h
plugins/capacitor-linux/ios/Sources/CapISHBridge/include/ISHShellExecutor.h
plugins/capacitor-linux/ios/Sources/LinuxPlugin/Resources/rootfs.tar
  rootfs sha256                         BEDC3A28DEDC8A868527B522D4C200529189603522B6008CD1C889BEC97572D0
plugins/capacitor-linux/ios/CAPISH-LICENSE*.md
plugins/capacitor-linux/ios/PREBUILT.md
```

- 最新 artifact 来源：`ios-ish` run `49080463767`（对应插件 commit `9e38d3d`，Xcode 16.4）。
- `Package.swift` 检测 `ios/CapISH.xcframework` 存在即链接为 `CapISH` binaryTarget。
- `.github/workflows/ios.yml` 已改为 **只校验入库 xcframework**，不再下载/等待 `ios-ish`
  artifact；正常 CI run `49081468184` 已在“只用入库引擎”的情况下全绿。
- 只有升级 iSH、改 `scripts/vm/*.c`、改 `scripts/patches/*` 或换 Xcode/SDK 才需要重建
  引擎；重建后要更新 `ios/PREBUILT.md` 的 sha，并提交 xcframework。
- 两版最新引擎的源码功能相同：逐个 object 比较只有 `kernel_uname.c.o` 不同，差异是
  编译期 `__TIME__`（`06:17:06` vs `07:11:55`）；因此重建的 hash 会变，但功能一致。
  要完全可复现需要固定 `__DATE__/__TIME__` 或 `SOURCE_DATE_EPOCH`。

### 4. 本轮 Linux 插件修复/验证（已完成，不要再重复踩坑）

已验证：

- Android 真机（`32e93a6d`，arm64/Android 10）全量 `VITE_AUTOTEST_ONLY=linux`：
  `PLUGIN_CHECKS` 13 项全 true，`PLUGIN_AUTOTEST_RESULT.ok:true`；包含
  exec/bulkWrite/vmState/interrupt/mirror/persistence/modes/network/share/xterm/Python。
- Android 真机 `VITE_AUTOTEST_ONLY=stress`：A 20/20 exec、B 退出码 0/1/42、C
  stdout/stderr 分离、D 108,894 B/20,001 行、E 5/5 中断、F 并发、G 超时、H 恢复，
  全 true。
- Android x86_64 模拟器（Pixel_6）：`getCapabilities.supported:false`，
  `start()` → `UNSUPPORTED_DEVICE`，不崩溃；这是**设计边界**。
- Android 端口转发数据面：`adb forward` + 宿主 `curl` 拿到 `PORT_FWD_OK`；客户机服务
  必须监听 IPv4 `0.0.0.0`（busybox `nc` 默认只监听 `::` 会失败）。
- iOS CI normal run `49081468184`：`CHECKS` 14 项全 true，宿主 curl 端口转发通过；
  最终文档 commit 的 CI `49082917445` 也 success。
- iOS stress run `49076991592`：A 20/20（709ms）、B 0/1/42、C pty 合并模式
  `merged:true,sep:true`、D 128,894 B/20,001 行、E 5/5、F 单 exec BUSY 拒绝后恢复、
  G `code:-3,timedOut:true`、H `RECOVER-6`，`PLUGIN_AUTOTEST_RESULT.ok:true`。
  **注意**：这条 stress 用的是上一版同源 engine（`6B16…/CB39…`）；最新入库二进制
  `30DE…/564C…` 之后由 normal CI `49081468184` 验证，但没有用最新二进制重跑 stress。
  如需严格复测：GitHub Actions → iOS → Run workflow → `probe=stress`。

主要修复（细节见 README/提交历史）：

- Android：`runId` generation 隔离旧 pump/waiter；STARTING 前移到解包前、准备失败回 ERROR；
  干净 `poweroff -f` 不再误报 CRASHED；`WRITE_DROPPED` 不再谎报后台继续；QEMU stdout
  排空、fd/socket 清理；磁盘只扩不截；镜像源 lines 模式；端口转发回滚；ABI/引擎能力；
  INTERNET 权限；单线程 ioWorker；exec 输出上限。
- Android exec-agent：每请求独立 `setsid`/进程组、`trap` + 父进程兜底清 req；启动清陈旧
  `.alive`、等待 30s；修复 `exit/exec` 重执行、孙进程残留、首次 exec 偶发 unavailable。
- iOS：`status.portForwards` JSON-safe；rootfs 内容 SHA256 标记（修复 App 升级清 rootfs）；
  boot 中 reset/stop/restart 保护；exec onFinish 竞态补发；8MiB 字节上限；UTF-8 carry；
  pty `-EAGAIN` 重试；sendKey 部分写拒绝；rootfs extractor 空文件/权限/失败处理；
  PortForwarder loopback reuse。
- stress/CI：探针平台感知；iOS pty 合并；iOS 单 exec BUSY 语义；stress 模式不启动
  `--ln-demo`，避免 native demo 抢 collector；D iOS 120s；`probe=stress` dispatch。

### 5. 继续工作时的第一步

1. 先读 `plugins/capacitor-linux/README.md` 和 `ios/PREBUILT.md`（已按当前状态更新）。
2. 如果只是用 iOS：保留 `ios/CapISH.xcframework`，直接 `npx cap sync ios`，**不要重新编译 iSH**。
3. 如果要跑 JS/TS：先 `npm install` 并重新构建插件 `dist/`（两个插件的 `dist` 已被清理）。
4. 如果要在 Android 跑 Linux：先重新生成 `runtime/`；否则会 `ENGINE_MISSING`。
5. 如果要在 Android 跑 Python：按 Python README 重新 fetch 平台运行时。
6. 改 iOS 引擎 C 代码后：`ios-ish` workflow 构建 → 下载 artifact → 更新 `ios/PREBUILT.md` 的
   sha/日期并提交；普通 CI 现在只认入库产物，不会再自动下载。

### 6. 已知边界

- iOS 只在模拟器 CI 回归过，**iOS 真机尚未回归**。
- Android x86_64 模拟器不支持是设计行为；arm64 才可用。
- iOS pty 合并 stdout/stderr，`exec().stderr` 通常为空；iOS 单 exec，第二个并发 exec
  返回 `BUSY`（与 Android 排队不同）。
- 端口转发只支持 TCP，宿主只绑 127.0.0.1；客户机服务应监听 IPv4 `0.0.0.0`。
- 自定义 iOS rootfs tar 仍应按可信输入处理（未做完整 symlink-parent sandbox）；内置 rootfs 安全。
- `HANDOFF.md` 本次未提交；后续会话可直接追加/替换本节。

## 2026-12-10：Android 自动化插件 capacitor-automation

新增 `plugins/capacitor-automation`，**只实现 Android**（iOS 为 21 方法 stub，统一
`UNSUPPORTED_PLATFORM`），真机 Redmi K30S / Android 10 / API 29 已验证：

- **控件树**：`dumpTree` / `find`（text/id/description/className、bounds、clickable）；
- **动作**：`tap` / `tapOn` / `swipe` / `longPress` / `text` / `key`
  （back/home/recents 走无障碍 global action，其余走 root/Shizuku `input keyevent`）；
- **截屏 + OCR**：API 29 用 root/Shizuku `screencap`，ML Kit 中文模型离线 OCR（blocks/bounds）；
- **特权 shell**：`shell({command,backend:'auto'|'root'|'shizuku',timeoutMs})`
  返回 `{code,stdout,stderr,backend,timedOut}`；root 和 Shizuku 都实测返回 uid=0；
- **全局急停**：无障碍 `canRequestFilterKeyEvents` 捕获 **音量上+音量下同时按住 1.5 秒**；
  触发后所有 API 返回 `EMERGENCY_STOPPED`，root/Shizuku 子进程被销毁；`resetEmergencyStop()`
  恢复。已用 `sendevent` 真机验证 `isEmergencyStopped() === true`；
- **测试页**：`/#/automation`（`AutomationPlayground.vue`）覆盖权限、树、点击、手势、按键、
  截屏/OCR、shell、急停；
- 依赖：`dev.rikka.shizuku:api:12.2.0` / `provider:12.2.0`（12 的 `Shizuku.newProcess` 是 public，
  13 改私有；本机 Shizuku server 13 + api 12 实测可用），ML Kit `text-recognition-chinese:16.0.1`。

权限/开发机初始化：

```bash
# 无障碍（更新 App 后 MIUI 可能重置，重跑）
adb shell settings put secure enabled_accessibility_services \
  com.myapp.testionic/capacitorautomation.AutomationAccessibilityService
adb shell settings put secure accessibility_enabled 1
# 悬浮窗
adb shell appops set com.myapp.testionic SYSTEM_ALERT_WINDOW allow
# Shizuku：App 内调用 requestShizukuPermission()，或点系统弹窗「始终允许」
# root：Magisk 授权 App；插件自动探测 /sbin/su 等路径
```

**已实测**：`dumpTree` 找到 WebView 按钮；`tapOn({text:'刷新能力'})` 返回 tapped:true；
`screenshot` 1080×2400；OCR 547 字符/15 blocks；`key home` 回到 Launcher；
`emergencyStop` API 后 `tap` 返回 EMERGENCY_STOPPED；实体音量组合急停成功；
`text` 在 WebView 输入框（ACTION_SET_TEXT 不支持）回退 root `input text`，先清空再写入，
`find({text:'TEXT_OK'})` 能读回新值；root/Shizuku shell 均返回 uid=0。

**2026-12-10 复测补充**：从桌面抽屉上滑、OCR 点击 AcFun 图标进入，搜索「美食」、视频 tab、
滚动后进入第三个视频、播放 5s、发弹幕「赞」、暂停、Home、最近任务左右滑删除 AcFun，均完成。
OCR 改为复用 recognizer、`screencap` raw RGBA、可裁剪 `region`/`maxWidth`；实测
`maxWidth:540` 全屏约 0.55–0.83s（截图 0.25–0.48s + OCR 0.29–0.55s）。
`capacitor-background-keepalive` 可正常启动前台服务并显示常驻通知；实测后台仍可调用
插件 OCR/点击，但 WebView JS 定时器会被节流（约 1/3），长任务仍建议原生队列。

**原生场景 runner**：新增 `runScenario/stopScenario/getScenarioStatus` 与
`scenarioStarted/scenarioProgress/scenarioFinished` 事件；支持 wait/shell/tap/findTap/swipe/key/
text/screenshot/log 步骤，在插件 native 线程执行。实测 ACFun 场景运行中按音量上+下
1.5s，`getScenarioStatus()` 立即变为 `status:'stopped', stopReason:'emergency'`；
两次复测分别停在第 9/10 步，急停后 reset 可恢复。自动化页新增「原生场景」示例按钮。
急停时通过 Toast 显示「急停已触发：自动化已全部停止」。
新增 `getForegroundInfo()`：实测 Bridge/树探测 ~12ms；树 `find` ~6–20ms，OCR ~0.8–0.95s；
当前测试页 WebView 只暴露 3 个节点、无文本，返回 `recommended:'ocr'`。原生 runner
20 个 log 步骤约 3ms native、69ms wall；20 次 JS bridge 调用约 200ms。
新增 native `ocrTap` step：按阅读顺序收集所有匹配，支持 `match(exact/contains/regex)`、
`granularity(line/block/element)`、`index`（负数从末尾）、`region`、`timeoutMs`/
`intervalMs`、`offsetX/Y`、`optional`、`tap:false`；实测同页两个「OCR」候选可分别选 #0/#1，
日志会输出候选数和最终坐标。

**示例场景无限点击修复**：原示例 `tap(540,1200)` 正好点到「点击屏幕中心」按钮，按钮又调用
`Automation.tap(屏幕中心)`，形成递归自点。现在示例点左上空白 `(24,600)`，按钮改为
「点击空白处」并点上移空白区域；实测场景只点一次并 completed。

**无 root/Shizuku app shell**：新增 `LocalShell`（`/system/bin/sh` + App UID），
`shell({backend:'app'|'local'})`；`auto` 回退 root→Shizuku→app。实测 app 模式
`uid=10368(u0_a368)`，root 模式仍 `uid=0`；`input` 等受限命令可能返回 0 但无实际注入。
`getCapabilities()` 新增 `appShell:true` 和 `shellBackends:['root','shizuku','app']`；
native runner `shell` step 也支持 `backend:'app'`。

**ACFun 页面示例**：Automation 页新增「ACFun 完整示例」，native runner 共 47 步，实测
37.8s 完成；包含安装检查、启动、搜索「美食」、视频 tab、滚动、OCR 进入第三个视频、播放 5s、
发弹幕「赞」、暂停、Home、最近任务删除。MIUI 最近任务用短距离左滑无法移除，改为
`input swipe 100 1100 1000 1100 400` 长距离右滑后成功，并加 `am force-stop` 兜底。

**测试修复**：`stopScenario()` 现在也会杀 app/LocalShell 子进程；被手动 stop interrupt 的
shell 场景归类为 `stopped` 而不是 `failed`；旧场景线程结束时只清自己的 active 引用，
避免清掉刚启动的新场景；`findTap` 支持 `optional`；OCR region 越界会夹紧；OCR 行/element
为空时回退 block/line；页面在 visibilitychange 时同时刷新急停状态，修复外部 reset 后
页面仍显示「已急停」的问题。实测 app shell 长 sleep 手动停止约 0.9s 返回 stopped，
急停约 0.55s 返回 stopped/emergency。
页面在后台时 `scenarioFinished` 事件可能丢，`visibilitychange` 后主动
`getScenarioStatus()` 刷新显示。

**UI/急停补充**：急停触发时除 Toast 外增加 100ms 短促震动（`VIBRATE` 权限）；
Automation 页 `.auto-page` 增加 `height:100vh; overflow-y:auto`，修复页面无法滚动；
实测实际 swipe 后 scrollTop 从 0 变为 193，底部急停卡片可见。能力卡新增
「清除急停标志」按钮，实测急停 true → 点击 → false。

**注意/限制**：API 29 截屏依赖 root/Shizuku；`FLAG_SECURE` 黑屏；游戏/Canvas 树可能为空；
Google Play 对无障碍自动化审核严格（建议企业/侧载）；Android 13+ 侧载需允许“受限设置”。


## 2026-12-06：原生只发原始输出 + 新插件 capacitor-xterm

### 一句话

`capacitor-linux` 原生侧不再删控制字符、JS 侧也不再默认过滤：`consoleOutput` 和 `exec()`
都返回**原始**控制序列。需要纯文本时显式调用 `ansiStrip`（独立子路径工具函数）。
新增 `capacitor-xterm` 插件：xterm.js 薄封装 + 通用 `connect({ output, input })` 接线 +
原生剪贴板/常亮/触感/外部链接。

### 1. capacitor-linux：删除所有过滤开关

**改动**

| 位置 | 改动 |
|---|---|
| `android/.../LinuxPlugin.java` | `onOutput()` 原样上报；`exec()` 不再过滤；删 `ansiStrip` 字段、`ansiFilter` |
| `android/.../AnsiStreamFilter.java` | **删除** |
| `ios/.../LinuxPlugin.swift` | `emitConsole()` 原样上报；`exec()` 不过滤；删 `ansiStrip`/`ansiFilter` |
| `ios/.../AnsiStreamFilter.swift` | **删除** |
| `src/utils.ts`（新，子路径 `capacitor-linux/utils`） | `ansiStrip(input)` 一次性过滤 + `AnsiStreamFilter`（流式跨 chunk）+ 规则 |
| `src/index.ts` | 只做 `registerPlugin`；**没有门面/事件分发/过滤状态** |
| `src/definitions.ts` | 删除 `consoleOutputRaw` 事件、`start({ ansiStrip })`、`exec({ ansiStrip })`；`consoleOutput` 明确为原始 |

**语义（不向后兼容，也不需要）**

- `consoleOutput.data`：原始控制序列（`ESC[31m`、`ESC[2J`、`\r`…），直接 `term.write()`；
- `exec().stdout/stderr`：同样原始；
- 要纯文本：

  ```ts
  import { ansiStrip, AnsiStreamFilter } from 'capacitor-linux/utils';

  const r = await Linux.exec({ command: 'printf "\033[31mred\033[0m\n"' });
  ansiStrip(r.stdout); // 'red\n'

  const filter = new AnsiStreamFilter();
  Linux.addListener('consoleOutput', (ev) => appendPlain(filter.feed(ev.data)));
  ```

- 没有 `consoleOutputRaw` / `setAnsiStrip` / `isAnsiStripEnabled`；是否过滤完全由调用方代码决定。

**为什么**：过滤不可逆，xterm 需要原始序列；而"是否显示纯文本"是 UI 决策，插件不该提供
native 开关，更不该替调用方默默过滤。

### 2. 新插件：capacitor-xterm（通用 API）

位置 `plugins/capacitor-xterm/`，npm 名 `capacitor-xterm`，jsName `Xterm`。

**分工**：xterm.js 在 WebView 里渲染（`write()` 同步、不过桥）；原生只补 WebView 做不好的
4 件事（剪贴板读/写、常亮屏、触感、系统浏览器打开链接）。

**TS API（没有 Linux/Python 专用方法）**

```ts
import { Xterm, crlfToLf } from 'capacitor-xterm';

const term = Xterm.createTerminal({ container: '#term', theme: 'dark' });
term.write('hello\r\n'); term.fit(); term.onData(cb); term.dispose();

// 通用接线：任何数据源都只是 output/input 两个回调
const conn = term.connect({
  output: async (write) => {
    const h = await Linux.addListener('consoleOutput', (ev) => write(ev.data));
    return () => h.remove();
  },
  input: (data) => Linux.write({ data: crlfToLf(data) }),
});
await conn.ready;   // 输出订阅建立
await conn.detach(); // 解绑

// 移动端复制：不依赖触摸选中；文本来自 xterm 缓冲区（已去掉 ANSI、拼回自动折行）
term.copyVisible();   // 当前可见区域
term.copyAll();       // 全部（含 scrollback）
term.getBufferText({ includeScrollback: true, maxLines: 200 });
term.selectLine(5); term.selectLines(10, 20); term.hasSelection();

Xterm.getCapabilities(); Xterm.copyToClipboard({text}); Xterm.readClipboard();
Xterm.keepScreenOn({enabled}); Xterm.hapticFeedback({style}); Xterm.openExternal({url});
```

也提供 `Xterm.checkCompatibility()`、`Xterm.Terminal`、`term.setOption()`（任意 xterm 选项）、
`crlfToLf` / `lfToCrlf`，以及 `term.term` 原始实例。Python/WebSocket 的接法都是页面里的几行
`connect()`，见 README 第 3 节。

**xterm 版本升级护栏（用户明确要求）**

- `@xterm/xterm` / `@xterm/addon-fit` 是 **peerDependencies**（`>=5.5.0 <6.0.0` / `>=0.10.0 <0.11.0`），
  应用自己决定版本；插件 devDependencies 固定 5.5.0 / 0.10.0（本地构建）；
- `scripts/check-xterm.mjs`（`npm run build` 自动跑）：校验安装版本、typings 里的公开 API、
  peer 与 `src/compat.ts` 范围一致；不一致直接失败并打印升级清单；
- 运行期 `checkXtermCompatibility()` / `checkTerminalInstance()`：缺 API 时抛可读错误；
  FitAddon 失败只禁用自动 fit，不影响终端；
- 所有 xterm 用法集中在 `src/terminal.ts`，升级步骤写在插件 README 第 5 节。

**Android/iOS 原生方法（6 个，三端方法数一致）**：`getCapabilities / copyToClipboard /
readClipboard / keepScreenOn / hapticFeedback / openExternal`。Android 包名
`capacitorxterm`，iOS target `XtermPlugin` / package `CapacitorXterm`。

**2026-12-06 命名调整（无向后兼容负担）**：插件从 `capacitor-xtermjs` 改名为
`capacitor-xterm`：
- 目录/npm 包：`plugins/capacitor-xterm` / `capacitor-xterm`；
- Android：Java 包 `capacitorxterm`、Gradle 模块 `:capacitor-xterm`；
- iOS：SPM package/product `CapacitorXterm`；target/类仍是 `XtermPlugin`；
- jsName 仍是 `Xterm`，API 不变；应用 import、README、HANDOFF、`cap sync` 生成文件均已更新。

### 3. 示例页

- 新增 `src/views/XtermPlayground.vue`（`#/xterm`）：主题/ANSI/中文/256 色/复制粘贴/常亮/
  自检报告；`?autotest=1` 时自动跑全套检查并写 `window.__XTERM_SELFTEST`。
- `PluginTestView` 增加 xterm 单插件探针：`VITE_AUTOTEST_ONLY=xterm`（不启动 Linux，三端都能跑），
  也挂进 linux 探针的 checks（CI 的 iOS linux-only 任务会一起覆盖 xterm 原生方法）。
- `#/terminal`：**只保留原始输出 + xterm**（不调用 ansiStrip）；`term.connect()` 输出 → 终端、
  输入 → `Linux.write`；启动成功后 `keepScreenOn(true)`；带 `window.__linuxPlayground` 调试钩子。
- `#/python`：输出面板 **文本 / 终端** 切换；终端视图用 `term.connect()` 接
  `session.onOutput` / `writeStdin`（`convertEol` + input 回调里本地回显）。
- `PluginTestView` 的 Linux 实验台是**纯文本**视图：`consoleOutput` 用有状态的
  `AnsiStreamFilter`（跨 chunk）过滤，`exec()` 的 stdout/stderr 用 `ansiStrip()` 过滤；
  终端页仍然拿原始输出。两处共用同一个 `capacitor-linux/utils`。
- `App.vue` / 路由 / 首页导航加入 `xterm`。

### 4. 验证结果（2026-12-06，重新设计后）

| 项 | 结果 |
|---|---|
| Web（headless Chrome + Vite preview + CDP） | xterm 自检 `ok:true`（22 项，含 bufferText/selectLines；剪贴板/copyBuffer 因无手势 skip）；`VITE_AUTOTEST_ONLY=xterm` 探针 `ok:true` |
| Android 真机（32e93a6d / Redmi K30S / Android 10 / arm64） | xterm 自检 `ok:true`（22 项，原生剪贴板读写/copyBuffer 真机生效）；`VITE_AUTOTEST_ONLY=xterm` 探针 **15/15**，`PLUGIN_AUTOTEST_RESULT ok:true` |
| Android 真机复制按钮 | 终端页「复制可见」965 字符、「复制全部」1458 字符，均 `hasEsc:false` 且包含 `COPY-OK`（文本来自 xterm 缓冲区） |
| Android 真机 Linux × xterm | raw 流 ESC 计数增长、终端里 RAWRED/plain 正常；`exec` 返回原始 `\u001b[31mEXECRAW\u001b[0m`；busybox `vi` 编辑并保存 `HELLO-VI-OK` |
| Android 真机 final 探针（ansiStrip） | `4.ansi_exec`: rawHasEsc=true / strippedHasEsc=false / hasRED=true；`4.ansi_console`: rawHasEsc=true / strippedHasEsc=false / UNDERLINE=true |
| Android 真机 Python 页 | 运行默认示例后切终端视图，`hello, Capacitor Python` + `tick 0/1/2` 正常显示（通用 connect 接 session） |
| Android 真机 PluginTestView Linux 输出 | `<pre>` 中 `hasEsc:false`（无控制字符）、`UITEST ok` 正常；命令行回显里的 `\033[31m` 是字面文本，不是 ESC |
| Android 模拟器 | 本机 Pixel_6（x86_64）无硬件加速、30 分钟未进 adb；且 QEMU 客户机本来就跑不了 arm64。按用户要求以**真机**为准；xterm 前端代码与平台无关，已在 Web + 真机覆盖 |
| iOS | `npm run verify:ios` 通过；`npx cap sync ios` 已把 `CapacitorXterm` 写进 `CapApp-SPM/Package.swift`；Swift 编译/运行需 **GitHub CI** |
| `npm run audit:plugins` | 21 个插件，结构检查通过（本地 `build:plugins` 需先跑，否则新插件缺 dist） |

**测试视角复查修复（2026-12-06，改名 `capacitor-xterm` 之后）**：

1. `XtermTerminal.dispose()` 只移除了 `window.resize`，漏了 `visualViewport.resize`
   （每次进/出终端页都会累积 listener）→ 两个都移除；
2. `dispose()` 的文档说"之后所有方法 no-op"，但 `getSize/getSelection/onData/onResize/onKey/
   onTitleChange/onSelectionChange/copySelection/paste` 没守约 → 全部加 `disposed` 守卫；
3. `copyVisible()` 滚回历史时结束行取 `buffer.length - 1`，会把视口下方的行也复制进去
   → 改为 `viewportY + term.rows - 1`；xterm probe 增加 `visibleViewport`（15/15）；
4. 复制失败时页面误报"可见区域没有内容" → 区分 `length === 0` 与 `copied === false`；
5. Web `legacyCopy` 异常路径可能残留临时 `<textarea>` → `finally` 移除；
6. 改名后重新验证：Android 真机 xterm 自检 `ok:true`、探针 15/15、Linux E2E（raw + vi）通过、
   Web 自检通过、`npm run build` 全 21 插件通过、`npm run verify:ios` / `audit:plugins` 通过。

**归档前文档整理 + 清理（2026-12-06）**：

- `capacitor-xterm/README.md` 重写为完整 API reference：门面/终端类/每个方法的参数与返回字段、
  `CreateTerminalOptions`/`BufferTextOptions`/`TerminalConnectOptions`/`Connection`/
  `XtermCapabilities`/`XtermCompatibility`/`ITheme`/错误码/升级步骤/验证状态全部列明；
- 新增并导出 `CopyToClipboardOptions/Result`、`ReadClipboardResult`、`KeepScreenOnOptions/Result`、
  `HapticFeedbackOptions`、`OpenExternalOptions/Result`、`CopyBufferResult`、`createTerminal`；
- `capacitor-linux/README.md`：
  - 补上 iOS 实际支持但 typings 漏掉的 `start({ rootfsArchivePath })`（`definitions.ts` 已加字段）；
  - 修正 iOS 事件说明（**有 `vmState`**，只有 `vmExited/engineLog` 没有）及 `reset` 交叉引用 3.8；
  - 本地插件数 20→21，Android runtime 下载/落盘体积，用法示例补 `data()`/`linFilter`/`linKeyGroups`；
  - `INTRO.md` 同步事件/验证状态，并给 `consoleOutput` 示例补 `await`；
  - iOS `LinuxPlugin.swift` 里两处“iOS 没有 vmState”的旧注释一并修正。
- 归档清理：删除两个插件的 `node_modules/`、`dist/`、`android/build/`，以及
  `capacitor-linux/runtime/`（约 145MB，Android 运行时，需重新 fetch）；**保留**
  `ios/CapISH.xcframework`（2.2MB）、`ios/ish-headers`、`ios/Sources/CapISHBridge/include/
  ISHShellExecutor.h`、`ios/Sources/LinuxPlugin/Resources/rootfs.tar`（6MB），因此 iOS 仍可
  `npx cap sync ios` 直接使用、无需编译 iSH。
- 清理后插件体积：`capacitor-xterm` 约 0.1MB，`capacitor-linux` 约 8.7MB。根 App 若要继续构建，
  先 `npm install` / `npm run build:plugins` 恢复插件 `node_modules` + `dist`；
  Android 继续用前先 `cd plugins/capacitor-linux && python3 scripts/fetch-linux-runtime.py`。

**页面可用性改造（2026-12-06 下午，正常构建 APK 已装真机）**：

- **Linux 终端页**：完全使用 xterm 自带输入，删掉自绘命令输入框/历史（history 交给 shell）；
  顶部压缩为两行（状态/电源/rootfs + exec/清屏/粘贴/复制菜单/字号/键盘）；
  exec 面板默认折叠；底部改为两行可横向滚动的快捷键条：
  `Ctrl-C/D/L/Z`、`Tab`、`Shift+Tab`、`Esc`、`Enter`、`Backspace`、`Delete`、
  `←↑↓→`、`Home/End/PgUp/PgDn`、`粘贴`、`键盘`；
  订阅 `vmState`，页面在 VM 已运行时打开会提示按 Enter 重绘提示符。
- **Python 实验台**：修复 `initSession()` 里 `busy=true` 导致 `newSession()` 直接 return、
  首次挂载永远没有会话的 bug（`newSession(force)`）；手机竖屏改为上下布局，
  切到终端自动收起编辑器（可「显示编辑」展开）；终端视图完全用 xterm 输入，
  去掉终端里的 stdin 输入框（文本视图仍保留 stdin 行输入）；新增粘贴/复制/字号/
  toast、文本视图「复制文本」；`sessionError` 写入 rawLog，重放不丢异常。
- **CI**：`ios.yml` 成功路径的 boot/Swift 诊断从 `::error::` 改为 `::notice::`，
  不再让绿 run 显示一堆假 failure；同时发现模拟器会把过长的 `PLUGIN_AUTOTEST_RESULT`
  console 行截断到 4KB（JSON 不完整，`json.loads` 失败，所以之前的 `LINUX`/`XTERM`
  annotation 一直没出来）。现在改抓独立的 `PLUGIN_CHECKS` / `PLUGIN_XTERM` 小结果行：
  下次 CI 会直接出现 `CHECKS|{...}` 与 `XTERM|{...}`（xterm 为 15/15），不再输出截断的
  `RESULT`/无法解析的 JSON。
- 验证：正常构建（非 autotest）APK 已安装到 `32e93a6d`；Python 默认示例 218ms、
  `input()` 经 xterm 输入返回正确；Linux 启动约 19s、ANSI/键盘快捷键条显示正常。
  手机上输入法/键盘弹出时 xterm 能正常 resize。
- **Python 终端 stdin 行缓冲修复（2026-12-06 15:20）**：`capacitor-python` 的
  `writeStdin()` 是**按行**的（Android/iOS 原生每次自动补 `\n`），而页面之前把 xterm 的
  `onData`（每按一个键一次）直接传给 `writeStdin()`，导致 `input()` 输入一个字符就返回。
  现在页面用 `stdinLine` 本地回显/编辑，**Enter 才提交一行**；支持 Backspace、多行粘贴，
  方向键等 escape 序列不进 stdin。真机验证：只输入 `A` 不按 Enter 时 `input()` 仍阻塞，
  按 Enter 后才输出 `你好，A`。这是**页面代码问题，不是插件功能问题**；插件保持按行 API。

> 注意：为了构建这版 APK，插件的 `node_modules/`、`dist/` 和 `capacitor-linux/runtime/`
> 曾临时恢复；提交前会再次清理，APK 另存到 `build/testionic-debug.apk`。

复现命令：

```powershell
# 插件 + 应用
cd plugins/capacitor-xterm; npm install; npm run build
cd ../capacitor-linux; npm install; npm run build
npx cap sync android && npx vite build && npx cap copy android
$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'
cd android; .\gradlew.bat assembleDebug --console=plain

# 真机自检
adb -s 32e93a6d install -r android/app/build/outputs/apk/debug/app-debug.apk
$appPid=(adb -s 32e93a6d shell pidof com.myapp.testionic).Trim()
adb -s 32e93a6d forward tcp:9301 localabstract:webview_devtools_remote_$appPid
node scripts/webview-eval.mjs --port 9301 --timeout 120000 --expr "(async()=>{...location.hash='#/xterm?autotest=1'...})()"
node scripts/webview-eval.mjs --port 9301 --timeout 300000 --file scripts/linux-xterm-check.js
```

Web：

```powershell
npx vite preview --port 4173
chrome --headless=new --remote-debugging-port=9223 --user-data-dir=.chrome-profile "http://localhost:4173/#/xterm?autotest=1"
node scripts/chrome-eval.mjs --port 9223 --expr "window.__XTERM_SELFTEST"
```

### 5. 踩过的坑（本轮新增）

1. **vi 的 ESC 不能和后面的 `:` 一起发**：会被当成 Alt+: 组合键；测试/自动化里要
   `sendKey('escape')` 后等 400–600ms 再发 `:wq`。
2. **写终端命令必须以真正的 `\n` 结尾**：`printf '...\\n'` 里的 `\n` 是 printf 的转义，
   shell 还需要一个真换行才会执行（自动化里很容易漏）。
3. **xterm 的 ANSI 颜色类是 `.xterm-fg-N`**：颜色来自主题（本项目 dark 的 red = `#f08a8a`），
   不是 xterm.css 的默认色；验证颜色要看 computed style / 截图，不要只看 HTML class。
4. **软键盘**：真机 WebView 会 resize 布局，`autoFit` 能把终端缩到可见区；但启动后**不要自动
   focus**，否则一开 VM 就弹键盘（已在 boot 里去掉，改为用户点击聚焦）。
5. **xterm 事件 API 是实例属性**：`onData: IEvent` 不在 prototype 上，运行时检查必须在
   `new Terminal()` 之后做；typings 里是 `onData:` 不是 `onData(`（检查脚本已按此改）。
6. **`@xterm/xterm/css/xterm.css` 必须在入口 import**：否则基本 ANSI 色（class 方式）不生效，
   但 256/真彩色（inline style）看起来正常，容易误判。
7. **Windows 沙箱曾拒绝写 `plugins/**`**：用 `diagnose-windows-sandbox-acl` 技能修复后正常；
   若再遇到 EPERM，先跑那个脚本，不要反复重试。
8. **移动端 xterm 的触摸选中很难用**：不要依赖长按/拖动选中；用 `copyVisible()` / `copyAll()`
   从缓冲区复制（已去掉 ANSI、自动拼回折行），桌面端再保留 `copySelection()`。

### 6. 下一步

1. **iOS CI**：commit + push，看 `.github/workflows/ios.yml` 是否为
   `CapacitorXterm` 编译通过；如失败优先看 `Package.swift` / `@objc(XtermPlugin)` / 6 个
   `CAPPluginMethod`。当前 run `47607482130`：编译步骤已 success，模拟器运行时步骤进行中。
2. **iOS 运行时**：模拟器上打开 `#/xterm?autotest=1` 读 `window.__XTERM_SELFTEST`，
   重点验 `UIPasteboard` / `isIdleTimerDisabled` / `UIApplication.open`；linux-only 探针末尾
   会自动跑 xterm probe（含 `copyBuffer`）。
3. **xterm 6**：按插件 README 第 5 节升级；`check-xterm` 会先拦下来。
4. **模拟器**：本机 x86_64 AVD 无加速，暂不作为验收环境；需要时用 arm64 主机/云端。
5. **Python 页面移动端布局**：45% 宽的输出面板在手机竖屏偏窄（xterm 只有约 27 列），
   后续可考虑窄屏时上下堆叠。

---

# HANDOFF（上一版，2026-12-02 20:30 CST）

> 以下为 2026-12-02 的交接内容，保留作历史；其中"ANSI 过滤在原生"已过时（见上节）。

> **先读这一节。** 下面的旧章节是 2026-11-28 ~ 12-02 的过程记录，很多中间结论
> （例如“引擎不入库”“必须 fakefs”“iOS 不可用”）已经被后续工作推翻；若与本节或
> 各插件 README 冲突，**以本节 + README 为准**。旧章节保留是为了记录“为什么”。

## 2026-12-04 深夜：exec 延迟归因（结论：保持现状）

用户反馈"为什么 exec 要 2s，而我手动敲 `ls -al` 很快"。实测确认这是**两条不同路径**：

| 路径 | 命令 | 延迟 |
|---|---|---|
| `write()` → `consoleOutput`（= 手动输入那条路） | `echo` | **15–36 ms** |
| 同上 | `ls -al \| head -3` | **225 ms** |
| `exec()` | `echo` | **1640–2495 ms** |

宿主侧可忽略（写请求 3–9ms、读结果 2–5ms），2s 全在客户机：

- 根因：**QEMU TCG 软件模拟 ARM，fork/exec ≈ 300ms**；
- exec 流水线：代理轮询（`sleep` 每轮 fork ≈300ms）+ 子 shell fork（≈300ms）
  + 回写 3 个 9p 文件（≈150ms/个）+ 等待循环的 `sleep`（≈300ms/轮）；
- 终端路径：常驻 shell 直接执行，**零轮询、零额外 fork、零文件往返**。

客户机内基准（每组 5 次）：本地文件创建 120ms/次、9p 文件创建 146ms/次、
子 shell 298ms/次、`sleep 0.02` 340ms/次、`/bin/true` 474ms/次。

**为什么 exec 不直接用终端快路径**：早期就是那么做的，导致 Ctrl-C 打乱 tty
前台进程组、交互 shell 被带走、之后 exec 永久超时。文件通道是"为正确性付的性能代价"。

**决定（用户确认）**：保持现状，不为性能回到写 tty 的方案。README 的
`3.4`/`3.5` 已写明两条路径的延迟、原因、适用场景（交互/流式用 `write()`，
一次性取结果用 `exec()`）。

**尝试过但撤回的优化**：把轮询换成内建 `read -t` 从 tty 读 —— busybox 上不支持超时，
会永久阻塞把代理卡死（心跳停止、`EXEC_AGENT_UNAVAILABLE`）。已完整回退到稳定版。

## 2026-12-04 收尾：插件功能与稳定性状态

### 真机（32e93a6d，arm64-v8a）—— 全绿

| 项 | 结果 |
|---|---|
| 未开机状态/能力字段 | `stopped`、`abis:["arm64-v8a"]`、`reasons:[]`（都是数组） |
| 启动 | 9–16s `running` |
| UTF-8（exec + 终端回显） | `中文测试 A文 B 🚀`，无 `�` |
| ANSI 跨 chunk（exec + 终端） | 无 ESC / `[31m` / `[41m` |
| 按键（F1–F12/pause/break/方向/编辑键…） | 字节数全部正确 |
| `apk add file` | `OK: 18.3 MiB in 18 packages` |
| 端口转发（控制面 + 数据面） | `active:true`；PC 侧 `adb forward` + `curl` → `PORT_FWD_OK` |
| Ctrl-C 打断 | `code:130`，2–5s |
| **Ctrl-C 之后立刻 exec** | `code:0`（原 bug 已修复） |

### 压力测试（VITE_AUTOTEST_ONLY=stress）—— 全绿

`20 次连续 exec（20/20）`、`退出码 0/1/42`、`stdout/stderr 分离`、`108KB 大输出`、
`连续 5 次"打断→立刻 exec"（5/5）`、`并发两次 exec`、`超时 3.8s 返回`、`超时后 exec 立即恢复`。

单次 exec 约 **2.5s**（TCG 起进程 + 9p 往返），比旧终端通道慢，但没有卡死风险。

### 模拟器（Pixel_6，x86_64，API 36）—— 按设计降级

arm64 客户机在 x86_64 模拟器上无法运行，插件的行为是：

```
1.caps      {"supported":false,"abis":["arm64-v8a"],
             "reasons":["this device has no arm64-v8a ABI; the bundled QEMU emulator is arm64 only"]}
2.start_ERROR UNSUPPORTED_DEVICE: arm64-v8a is required
```

不崩溃、不挂起、错误可读。**要在模拟器上跑真实客户机，需要 arm64 的 AVD**（Apple Silicon 主机
或 arm64 系统镜像），x86_64 主机上做不到。

### 本轮修复清单

1. exec 改 9p 文件通道（根因：Ctrl-C 打乱 tty 前台进程组 → 交互 shell 被带走）；
2. 代理 setsid + 进程组 kill；`code` 原子写；`kill-<id>` 由代理自删；
3. 超时也 kill（否则代理被堵住，下一次 exec 排队到超时）；
4. 代理心跳 `.alive` → `EXEC_AGENT_UNAVAILABLE` 快速失败；
5. exec 的 try/finally 清理（异常后不残留 `execInterrupted`）；
6. 启动时清理上一轮 exec 投递文件；
7. 退出码修复（`source` 后 `$?` 被 `rm` 覆盖）；
8. `restart()` 补 ABI 守卫；README 的 exec 语义/审计表刷新。

### 剩下的（都不阻塞使用）

见 README「仍存在」表：`start()` 不可取消、`stop()` 的 poweroff 仍写在 console、
`reset()` 不等 QEMU 死亡、`getInfo` 磁盘 I/O 在 bridge 线程等。

## 2026-12-04 晚：exec 改成文件通道 —— Ctrl-C 后 exec 超时的 bug 已修复

### 结论

**3/3 轮真机验收全绿**，包括之前修不掉的那一项：

```
1.status_before_start {"state":"stopped","running":false}
1.caps        {"abis":["arm64-v8a"],"reasons":[],...}      # 都是正常数组
2.start       {"ms":9349,"state":"running"}
3.utf8_exec   {"code":0,"stdout":"中文测试 A文 B 🚀\n"}     # 干净，无命令回显
3.utf8_console{"found":true}
4.ansi_exec   {"stdout":"RED done\n","hasEsc":false}
4.ansi_console{"hasEsc":false,"hasBracket41":false}
5.keys        f1:3 f5:5 pause:1 insert:4 ... 全部正确
6.apk_add     {"code":0,"out":"... OK: 18.3 MiB in 18 packages"}
7.port_forward{"server":"SERVER_UP","rule":{"active":true}}
8.ctrl_c_exec {"code":130,"interrupted":true,"durationMs":2751}
8.after_interrupt {"code":0,"stdout":"ALIVE-8\n"}          # ← 原来的 bug
```

### 架构改动：exec 不再走 tty

**根因**：exec 和用户终端共用 ttyAMA0。Ctrl-C 会打乱 tty 的前台进程组，
把交互 shell 一起带走（表现为"回显但不执行"），于是下一次 exec 永远等不到 BEGIN。
试过看门狗独立会话、exec 专用第三条串口（会让 boot 卡住）、`setsid`+进程组 kill，都不稳。

**现在的做法**（`init.sh` 的 exec-agent + `LinuxVm.exec()`）：

```
宿主:  shareDir/.capinux-exec/req-<id>   （base64 命令，原子写入）
客户机: /run/exec-agent.sh（setsid 常驻，轮询 50ms）
          setsid sh script > out-<id> 2> err-<id> &
          轮询 kill-<id>（宿主中断请求）→ kill -9 -$child（整组）
          写 code-<id>.tmp 后 mv 成 code-<id>（原子，宿主不会读到空文件）
宿主:  轮询 code-<id>，读 out/err/code，清理临时文件
```

要点：

- **完全不碰 tty** → Ctrl-C 与 exec 彻底解耦；
- 命令用 `setsid` 起、pgroup == `$!`，中断时 **整组 kill**（否则 `sleep` 之类的子进程会活着，
  把串行的代理继续堵住 → 紧接着的 exec 排队到超时）；
- 中断后宿主会**等代理收尾**（最多 3s）再返回；`kill-<id>` 由代理自己删，
  宿主提前删掉会导致代理看不到、命令继续跑；
- `code` 文件必须原子写（`.tmp` + `mv`），否则宿主可能读到空文件、退出码变成 -1；
- 副作用：exec 的输出不再出现在 `consoleOutput`（它本来也不该出现在用户终端里），
  用户终端的 `write()/sendKey()` 行为不变。

### 已知代价

- exec 延迟多 ~100–200ms（50ms 轮询 + 9p 往返）；
- 串行执行（代理一次只跑一条），与之前的 `execLock` 语义一致。

## 2026-12-03 深夜：Ctrl-C 之后 exec 超时（Android）—— 未解决，附完整分析与规避

### 现象

```
8.ctrl_c_exec       {"code":130,"interrupted":true,"durationMs":1765}   ✅ 打断正确
8.after_interrupt   {"code":-1,"timedOut":true}                          ❌ 下一句 exec 超时
```

其余功能（未开机状态字段、启动、UTF-8、ANSI 跨 chunk、按键、apk add、端口转发）全部通过，
见下方"综合验收"一节。

### 已确认的事实（少走弯路）

1. **不是 shell 死了就没人管**：客户机 `/init` 里有 `setsid -c sh -l` + 看门狗，
   而且**看门狗已经放进独立会话**（`setsid sh /run/shell-loop.sh`），
   Ctrl-C 打不到它 —— 这个改动本身是对的，但没能解决问题。
2. **Ctrl-C 之后控制台的特征是"回显但不可执行"**：
   `write('echo ALIVE-$((2+2))')` 在 console 里能看到这行文字，但没有 `ALIVE-4` 输出。
   说明 tty 还在回显（内核行为），而**读它的 shell 已经不在/被停住**。
3. **换行可以解锁**：中断后先 `write('\n')`、等 500ms，再 exec 就能成功（多次复现）。
   但把它放进 `exec()` 的 pre-flight（`\n` + 600ms）**并不总是有效** —— 时序竞态。
4. **另起一条串口给 exec 会导致 boot 卡住**（实测 `-serial` ×3 时 `start()` 等不到 READY），
   所以"exec 专用 tty"这条路在这台机器上不可行，已回退。
5. **`setsid` + `kill -9 -<pgroup>`** 的想法方向对，但在 busybox ash 的交互 shell 里
   `$!`/pgroup 的取值不可靠，实测会把 shell 一起带走。

### 当前推荐规避（用户可感知）

- 中断后如果下一次 `exec()` 超时，调用 `restart()` 即可恢复（它会重新拉起 shell）；
- 或者用 `kill(pid, 9)` 终止 `exec` 里的命令，而不是 Ctrl-C（那条路径不经过 tty，实测可靠）。

### 下次要继续的话，建议的方向

1. 在 `init.sh` 里把交互 shell 的**读循环**改成完全由脚本控制：例如
   `while :; do sh -c 'stty -echo; read line; eval "$line"' ...`，把"读命令"和"执行命令"
   分开，这样 Ctrl-C 只影响 `eval` 那一层；
2. 或者走**文件通道**：宿主把命令写成 `<shareDir>/.capinux-exec/req.<id>`，
   客户机守护进程轮询执行、把 `out/err/code` 写回 —— 完全绕开 tty 与信号，
   最稳，但要改协议（约半天）。

### 附带发现（小问题）

`exec()` 的 stdout 偶尔会带上**命令行回显**的前半截（例如
`f '\037E<id>:%d\037' "$c" >/dev/ttyAMA1` 之后才是真正的输出）。原因是控制台 shell
的行编辑/回显与 BEGIN 标记竞争；不影响正常使用，但可以在解析时把 BEGIN 之前的内容
严格丢弃（目前是按 BEGIN 切，个别 chunk 边界会漏）。

## 0. 一句话状态

仓库已收尾：20 个插件完成 iOS 侧复查/修复/文档校准；`capacitor-linux` 的
**预编译 iSH xcframework + Alpine rootfs 已入库**，clone 后不需要再编译 iSH；
端口转发（iOS 宿主代理 / Android QEMU hostfwd）已实现并在 iOS 模拟器实测；
GitHub Actions 最新 run 已 **success**。代码与文档均已推送到 `origin/main`。

由于这台 Mac 是租的（约 2026-12-02 23:00 到期），**本机不再作为长期环境**；
接手者应优先用远程仓库 + GitHub Actions，Android 需要另找真机/SDK。

## 1. 仓库与远程

| 项 | 值 |
|---|---|
| 本地路径 | `/Users/mac412/Desktop/dshScope/repo` |
| remote | `https://github.com/Cinichengbuweikong/tmp_testionic.git` |
| 当前 HEAD | `101c3bb`（`fix(linux): 修复 Package.swift 块注释里的嵌套 /* ...`） |
| 远程 HEAD | 与本地一致 |
| 工作区 | 干净 |
| CI | run `46870806806` / commit `101c3bb`：**success** |

> 这台机器上的 GitHub 网络经常超时。push 失败时用
> `git -c http.version=HTTP/1.1 push` 重试，并用 `ls-remote origin main` 确认
> 远端确实包含本地 HEAD，不要只看 push 命令是否返回。

## 2. 本轮到底做了什么

### 2.1 插件 iOS 复查与修复

此前已修、并在本轮复查中保留/验证的内容：

- `capacitor-back-button`：iOS 左边缘侧滑**只派发 `backButton` 事件**，不自动
  `goBack()`；路由由 JS 监听器决定。触发阈值/去重/原生+JS 兜底见 README。
- `capacitor-secure-storage`：普通条目用 `SecItemUpdate` 原子更新；ACL 条目仍是
  先删后加（已文档化）；`get()` 在后台队列；未签名模拟器 Keychain 会
  `MISSING_ENTITLEMENT` → autotest skip，正常签名 App 不受影响。
- `capacitor-native-files`：无 security-scoped bookmark 时抛
  `SECURITY_SCOPE_MISSING`；picker/modal 防重入；bookmark 读写加锁。
- `capacitor-native-rotation`：无 `windowScene` 时 reject
  `ROTATION_UNAVAILABLE`；几何更新失败回滚。
- `capacitor-permissions`：蓝牙授权轮询到用户作答或 15s 超时；`check()` 后台；
  定位请求去重。文档已从旧的“固定等 1.5s”修正。
- `capacitor-data-channel`：HTTP 空闲超时、WS 分片 64MB 上限；OTP/端口状态仍有
  跨队列读写，已记录为暂不修复。
- `capacitor-live-update`：zip 单条目 64MB/总量 200MB 上限；
  `verifyBundle` 要求 `index.html`；iOS reload 后 listener 需重注册等已记录。
- `capacitor-foreground-state`：`backgroundDuration` 在
  `background → inactive → active` 路径正确计算。
- `capacitor-system-info`：电量状态读取顺序、横屏 px 交换。
- `capacitor-fullscreen`：toggle 主线程竞态修复。
- `capacitor-keyboard-avoiding`：`disable()` 重置 baseline。
- `capacitor-python`：GIL（`PyEval_SaveThread` / `PyGILState_Ensure`）、exec 后
  80ms 排空输出、`typing_extensions` 运行时；并行会话实测通过。
- `capacitor-native-statusbar` / `webview-to-edge`：主线程、iOS inset 语义、
  overlay 行为已记录（NativeStatusBar 不透明层会遮住 edge-to-edge 的视觉效果）。
- `capacitor-background-keepalive`：`stop()`/`isRunning()`/音频中断回调切主线程。

### 2.2 capacitor-linux：iOS 引擎已入库

这是本轮最重要的可移交成果：

| 文件 | 大小 | 说明 |
|---|---:|---|
| `plugins/capacitor-linux/ios/CapISH.xcframework/` | ~2.2MB | iSH-ARM64 静态引擎，device + simulator arm64 |
| `plugins/capacitor-linux/ios/ish-headers/ISHShellExecutor.h` | ~3.6KB | iSH 头文件 |
| `plugins/capacitor-linux/ios/Sources/CapISHBridge/include/ISHShellExecutor.h` | ~3.6KB | 桥的 `__has_include` 副本 |
| `plugins/capacitor-linux/ios/Sources/LinuxPlugin/Resources/rootfs.tar` | ~3.8MB | Alpine 3.23.8 aarch64 minirootfs |

来源/校验和/重建方式：`plugins/capacitor-linux/ios/PREBUILT.md`
（iSH fork `OpenMinis/ish-arm64`，commit `c5c264d`，Xcode 26.6，GPLv3；
许可证已随 `ios/CAPISH-LICENSE*.md` 提交）。

**验证过**：把 `ios/ish-vendor/` 和 `ios/ish-build/` 临时移走后，
`npx cap sync ios` + `xcodebuild` 仍然成功；`git clone` 后这些文件也在。
常规流程不再需要 `fetch-ish-ios-runtime.sh`。

> 升级 iSH、修改 `scripts/vm/*.c`、修改补丁、换 rootfs 时才需要 macOS 重建。
> 没有 Mac 时不要尝试重建引擎；用仓库里的预编译产物即可。
> 没有 x86_64 切片：宿主必须 `ARCHS=arm64 EXCLUDED_ARCHS=x86_64`。

### 2.3 端口转发（capacitor-linux）

API：

```ts
setPortForward({ hostPort, guestPort, enabled? })
setPortForwardEnabled({ hostPort, enabled })
removePortForward({ hostPort })
listPortForwards()
```

语义：

- 宿主 `127.0.0.1:<hostPort>` → 客户机 `127.0.0.1:<guestPort>`；
- **只支持 TCP、只绑 loopback**，不暴露局域网，不支持 UDP；
- 规则可在 `start()` 前设置；`stop()` 停监听但保留规则，`start()` 恢复；
  `reset()` 清空；
- 最多 64 条；`hostPort != guestPort`；
- 返回 `enabled`（期望）与 `active`（实际是否监听）；
- iOS：`Network.framework` 宿主代理，等待 listener `.ready`；同 host/guest
  重复 set 会复用 listener（避免 `NWListener.cancel()` 异步释放端口的
  `EADDRINUSE` 竞态）；旧 forwarder 的延迟错误不会误停新 forwarder；
- Android：QEMU `-monitor unix:...` + HMP `hostfwd_add/remove`，已启用规则也写入
  `-netdev`；**本机无 Android SDK/真机，Android 未编译/未验证**。

推荐顺序（README 3.7 也写了）：

```ts
await Linux.start();
await Linux.exec({ command: 'nc -l -p 18080' }); // 或真实服务
await Linux.setPortForward({ hostPort: 28080, guestPort: 18080 });
// Mac Safari/curl: http://127.0.0.1:28080/
```

**不要在 iOS 模拟器里用 Safari 测这个地址**：切到 Safari 会让 App 进入后台，
iOS 可能挂起 `NWListener`。请用 Mac Safari/curl，且测试期间保持 App 前台。

页面「Linux 实验台 → 端口转发」已有 `设置/开启/关闭/列表/删除` 和
「一键 HTTP 测试」。测试服务的响应必须是合法 HTTP（`Content-Length` 正确、
建议 `Connection: close`）；旧版声明 10 字节但 body 11 字节导致 Safari 一直转圈，
已修复。

### 2.4 文档

- 20 个插件都有 `README.md` + `INTRO.md`；
- 本轮给 14 个此前没有独立限制章节的插件补了
  `## 已知限制 / 暂不修复（iOS）`，其余插件已有对应章节；
- 修正过时说法：permissions 蓝牙 15s、secure-storage 仅 ACL 先删后加、
  system-info 非 CI、cpp-bridge 非 GitHub Actions、Linux 引擎已预编译；
- `plugins/README.md`、Linux README/INTRO/ISH-IOS 均已同步；
- 暂不修复项优先看各插件 README 的「已知限制」和 Linux README `## 8`。

## 3. 本机环境 / 复现命令

```bash
cd /Users/mac412/Desktop/dshScope/repo
export PATH="/Users/mac412/Desktop/dshScope/tools/node/bin:$PATH"

npm install
npm run build              # prebuild 会 build:plugins
npx cap sync ios           # 必须 sync，不能只 copy
```

模拟器：

- UDID：`01D6828C-F962-45D9-90E8-A96017F1B9FC`
- bundle：`com.myapp.testionic`
- App 已安装为**普通构建**（不是 autotest 资产），模拟器仍在运行。

构建 App：

```bash
xcodebuild -project ios/App/App.xcodeproj -scheme App   -configuration Debug   -destination 'id=01D6828C-F962-45D9-90E8-A96017F1B9FC'   ARCHS=arm64 ONLY_ACTIVE_ARCH=NO EXCLUDED_ARCHS=x86_64   -derivedDataPath build/ios CODE_SIGNING_ALLOWED=NO build
```

安装（未签名模拟器）：

```bash
APP=build/ios/Build/Products/Debug-iphonesimulator/App.app
codesign --force --sign - "$APP"
xcrun simctl install booted "$APP"
xcrun simctl launch booted com.myapp.testionic
```

静态检查：

```bash
npm run verify:ios
npm run audit:plugins
swift package dump-package --package-path plugins/capacitor-linux
```

全量 iOS autotest：

```bash
VITE_AUTOTEST=1 npm run build
APP=$(xcrun simctl get_app_container booted com.myapp.testionic app)
rm -rf "$APP/public" && cp -R dist "$APP/public"
xcrun simctl terminate booted com.myapp.testionic
xcrun simctl launch --console-pty booted com.myapp.testionic
# 等待 PLUGIN_AUTOTEST_SUMMARY；应为 ok:true
```

最近结果：`ok:true`，`secure-storage` 因未签名模拟器 Keychain skip。
（日志样例：`build/ios/sim-finalaudit.log`；端口转发实测：
`build/ios/sim-pf4.log`、`sim-pf5.log`。）

## 4. CI

工作流：

- `.github/workflows/ios.yml`：GitHub macOS runner，构建 + 模拟器 autotest；
- `.github/workflows/ios-ish.yml`：手动/改引擎脚本时重建 iSH（20–40 分钟），
  上传 `CapISH-xcframework` artifact。

**上次失败根因（已修）**：

```
plugins/capacitor-linux/Package.swift:83:2:
error: unterminated '/*' comment
```

`Package.swift` 的块注释里写了 `scripts/vm/*.c`，其中的 `/*` 会开启 Swift
嵌套块注释；唯一的 `*/` 只关闭内层，外层到 EOF 未闭合。改成
“`scripts/vm/` 下的 C 文件”后修复。

**为什么本地没报**：本地 Xcode 用了已解析的 SwiftPM 缓存/DerivedData，
没有重新从头解析 manifest；CI 是全新 checkout + resolve。以后改
`Package.swift` 一定要跑：

```bash
swift package dump-package --package-path plugins/capacitor-linux
xcodebuild -project ios/App/App.xcodeproj -scheme App   -derivedDataPath build/ios -resolvePackageDependencies
```

CI 最新 run `46870806806`（HEAD `101c3bb`）**success**。
`ios.yml` 目前仍会下载/覆盖 rootfs 和可选 CapISH artifact；这是历史流程，
不是失败原因。若后续想缩短 CI，可以改成直接使用仓库内预编译产物，但这属于
优化，不是当前阻塞。

## 5. 已知限制 / 不要重复踩的坑

- **Android 全部未编译/未真机验证**：本机没有 Android SDK；Java 代码只做静态修复。
  Linux Android 需要 `fetch-linux-runtime.py` 生成的 ~85MB runtime，不入库。
- **iOS 只在模拟器验证**，真机未回归；iSH 是进程内引擎，内核级崩溃会带走 App。
- **secure-storage** 在未签名模拟器上 Keychain `MISSING_ENTITLEMENT`，autotest
  skip；不是业务失败。
- **端口转发** 只 TCP/loopback；后台会挂起；Android 未验证；
  iOS 同 host/guest 重复 set 已修，若改端口仍可能短暂受端口释放影响。
- **back-button** 不是 Safari 式交互转场；只发事件，不自动导航。
- **NativeStatusBar 不透明层**会盖住 WebViewToEdge 的视觉；这是叠加效果。
- **iOS `reset({deleteRootfs:true})`** 只能在当前进程未 boot 时用；已 boot 必须杀
  App 重开，否则 `RESTART_APP_REQUIRED`。
- **iSH GPLv3**：预编译引擎已入库，分发/商用前确认 GPL 义务；许可证在
  `plugins/capacitor-linux/ios/CAPISH-LICENSE*.md`。
- **`npx cap copy ios` 不够**：必须 `npx cap sync ios`，否则 `packageClassList`
  不更新，所有插件会报 `not implemented on ios`。
- **不要在块注释里写 `/*`**（本次 CI 坑）。

## 6. 接手建议（按优先级）

1. 先 `git clone`，确认 `plugins/capacitor-linux/ios/CapISH.xcframework` 和
   `rootfs.tar` 存在（见 `ios/PREBUILT.md`），**不要**先跑 iSH 构建脚本。
2. `npm install && npm run build && npx cap sync ios`；
   需要真机/Android 时再补对应环境。
3. 跑 `npm run verify:ios`、`npm run audit:plugins`；有 Mac 时跑一次
   `xcodebuild` + 全量 autotest。
4. 需要改 iSH 才看 `plugins/capacitor-linux/ISH-IOS.md`；需要升级
   Alpine/QEMU 看 README 第 11 节；需要改端口转发看 README 3.7。
5. 不要重复本轮的大规模审计；先看各插件 README 的「已知限制」。
6. 改完任何 `Package.swift` 都跑 manifest 解析检查（见第 4 节）。

## 7. 本文件旧章节说明

`HANDOFF.md` 下方是 2026-11-28 起的长篇过程记录，包含：

- iSH 从 fakefs 到 realfs、init 不 exec、PTY shell、ANSI、Ctrl-D 等根因；
- Android QEMU 的早期调试；
- 旧的项目概览/设备/命令/CI 记录。

其中“引擎不入库 / 必须在 Mac 上重建 / iOS 不可用 / fakefs 必须”等说法
**已经被 2026-12-02 的预编译产物和 realfs 方案推翻**。把旧章节当“历史原因”
阅读，当前事实以本节、各 README、`ios/PREBUILT.md` 为准。

---

## ✅ 突破（2026-12-02 00:00，Mac + iOS 26.5 模拟器）：iOS 的 exec / write / sendKey 全通了

一句话：**iOS 侧不再卡在 exec 结果回传**。模拟器 autotest `ok:true`，实测：

```json
"exec": {
  "code": 0,
  "stdout": "aarch64\r\n3.23.8\r\nIOS-7\r\n",
  "stderr": "",
  "timedOut": false,
  "durationMs": 3
}
```

`bootMs` ≈ 90ms（rootfs 已解包时）；`write({data:'echo WRITE-$((5+5))\n'})` 在 `consoleOutput`
里收到 `WRITE-10`；`sendKey({key:'ctrl+l'})` 返回 `{written:1}`。

### 三个根因（都已经修掉，别再踩）

1. **init（pid 1）一退出，iSH 的 `halt_system()` 会把整个 App `_exit(0)`**
   以前 `capish_boot_sync()` 里 `do_execve("/bin/sh -l")` + `create_piped_stdio()` + `task_start`。
   `create_piped_stdio()` 用的是 **App 自己的 stdin/stdout**（simctl 的控制台）；控制台一断开，
   init shell 读到 EOF 就退出，iSH 的 `do_exit` 走 `halt_system()` → `_exit(0)`。
   SpringBoard 里的证据是 `Process exited ... <RBSProcessExitContext| voluntary>`（不是崩溃）。
   **修法**：init 只保留“父任务”身份，不 exec、不 `task_start`；stdio 接 `/dev/null`
   （`create_stdio` 会回退到 `dev_open` 的 mem 设备，不需要 mknod）。

2. **host pipe 是全缓冲，exec 的标记永远不 flush**
   busybox ash 的 stdout 指向普通 pipe 时是全缓冲（4KB），`printf '\037B..'` 这种不带换行的输出
   会一直留在客户机的 stdio 缓冲里。**修法**：`capish-shell-ios.c` 从「pipe×3 + 两个读线程」
   改成 **`pty_open_fake()` + 自定义 `tty_driver`**（和 iSH 自己 App 的 Terminal 同一条路）：
   stdout 是 tty → 行缓冲；`isatty(0)` 为真，ICANON/ISIG/ECHO 由行规程处理
   （行编辑、Ctrl-C 给前台进程组发 SIGINT 都免费得到）；输入走 `tty_input()`。
   另外 exec 的标记行尾必须带 `\n`，否则行缓冲也不会 flush。

3. **ExecCollector 的两处 Swift 坑**
   - 旧的“流式 append + 保留尾部 12 字符”会把 begin 标记留在 buffer 里，下次再扫描时重复输出，
     还会在 chunk 边界把单词截断（实测 `3\x1fB1\x1f.23.8`）。**改成收到完整结束标记后一次性解析**。
   - Swift 里 `"\r\n"` 是**一个** Character（字素簇），`removeFirst(2)` 会把命令输出的第一个
     字符也删掉（实测 `aarch64` → `arch64`）。**改成 `removeFirst()`**。

### 追加修复（2026-12-02 00:20）：点“关闭”闪退 + 手动测试

- **现象**：`dev-ios-local.sh` 装出来的包（`VITE_AUTOTEST=1`）启动时**自动跑探针并 `start()`**，
  用户回到 UI 点“启动”只会得到 `ALREADY_RUNNING`；点“关闭”则 **App 闪退**。
- **闪退根因**：`stop()` → `capish_shell_kill()` → `sys_kill()` → `kill_task()` 会解引用
  线程局部变量 `current->uid` 做权限检查；Capacitor 的插件方法跑在 GCD 的 bridge 队列线程上，
  那里 `current == NULL` → 空指针 SIGSEGV。
- **修法**：
  1. `capish_shell_kill()` 临时把 `current` 指向 boot 时保存的 init（pid 1、uid 0 = superuser），
     调用完立即还原；
  2. `stop()/restart()` 不再 `capish_reset_state()`：iSH 的 boot（mount_root /
     become_first_process）是**进程级一次性初始化**，复位后重新 boot 未验证。
     保留 boot 状态，`start()` 时 `capish_boot_sync()` 看到 `state=2` 直接跳过，
     `capish_shell_start()` 重新拉起 shell；
  3. `dev-ios-local.sh` 默认构建**正常包**（不自动跑探针），要 CI 式验证加 `--autotest`。
- **实测**：`stop → {"state":"stopped","running":false}`；`start` 重启 shell
  （`shellPid:5`、`tty=/dev/pts/1`）；`exec('echo RESTART-$((2+3))')` → `RESTART-5`；
  App 全程不退出。

### 追加修复（2026-12-02 00:45）：看得到提示符 + 剥掉 ANSI 控制字符

- **App 里看不到 `root@... #` 提示符**：之前 `capish_shell_start()` 里把 `PS1` 设成了空串
  （为了 exec 标记少点噪声）。现在改成 `PS1=root@alpine:\w# `、`PS2=> `，启动成功就能看到
  `root@alpine:/#`，也顺便成为“VM 就绪”的可见标志。
- **输出里的 `[1m` / 控制字符**：iOS 之前**没有实现** `ansiStrip`（Android 有）。
  现在 Swift 侧补了 `capishStripAnsi()`：剥 CSI（`ESC[`…）、OSC（`ESC]`…）、`\r`、退格、BEL
  以及其它控制字符（包括 exec 协议用的 `0x1f` 标记），只保留 `\n`/`\t`；
  `consoleOutput` 事件与 `exec().stdout/stderr` 都过这个函数。
  默认开启，`start({ ansiStrip:false })` 可拿原始字节（与 Android 语义一致）。
- 实测：console 里 `has ESC: false / has CR: false`，提示符 `root@alpine:/# ` 正常出现；
  exec stdout 变成干净的 `aarch64\n3.23.8\nIOS-7\n`。

### 追加修复（2026-12-02 09:20）：stdin 回显 + 换行/Tab 显示

- **现象**：App 的 stdin 里输入 `ls`，命令执行了但输入本身不在输出里；反过来 exec 的包装命令行
  却被回显出来了。
- **根因**：Alpine 的 busybox ash 是**带行编辑器的交互式 shell**（FEATURE_EDITING）。它启动后
  把 tty 切成 raw 模式（实测 lflags `0x8230`：没有 ICANON/ECHO/ISIG），并**自己逐字回显输入**——
  tty 的 ECHO 位和 `tty_input()` 的 echo 都不起作用。所以之前关 ECHO 只是白关，包装命令行照旧回显。
- **修法**：
  1. exec 写包装命令行之前 `ShellSink.expectEcho(wrapped)`；ShellSink 在 consoleOutput 里把这段
     回显吞掉（按“只比较可见字符、忽略行编辑器插入的 `\r\n`”匹配，支持跨 chunk）。
     用户自己 `write()`/`sendKey()` 的输入**不登记**，所以正常回显。
  2. pty 的 `winsize.col` 设成 **4096**：行编辑器在 80 列处会插换行，导致回显对不上；
     给大列宽后回显保持一行（WebView 里 `<pre>` 自动换行，无副作用）。
  3. 换行/Tab：PTY 输出保留 `\n`/`\t`；`capishStripAnsi` 只剥 `\r`/其它控制字符，不动它们；
     UI 的 `<pre class="py-output">` 补了 `tab-size: 8`。
- **实测**：
  - console 里 `root@alpine:/# echo ECHO-TEST` + `ECHO-TEST` 都有（stdin 回显 OK）；
  - exec 的 `printf '\037B…'` 不再出现；
  - `exec("printf 'A\tB\nC\n'")` → `stdout = "A\tB\nC\n"`。

### 追加验证（2026-12-02 09:40）：apk 在线装 Python + 其它程序的 stdin 都通

- **iSH 客户机网络是通的**（socket 走宿主）：raw IP、DNS、HTTPS 都能用。
  唯一缺的是 `/etc/resolv.conf` —— Alpine minirootfs 里它是**空文件**，所以 `apk` 一开始报
  `DNS: transient error`。现在 `LinuxPlugin.ensureGuestResolvConf()` 在 rootfs 解包后自动补
  默认 DNS（223.5.5.5 / 119.29.29.29 / 1.1.1.1）；用户自己改过（非空）就不覆盖。
- **全新安装 + 模拟器实测**：
  - `apk add --no-cache python3` → `APKADD=0`（走 dl-cdn HTTPS，在线安装）
  - `python3 -c "print(6*7)"` → `42`；`sys.stdin.isatty()` → `True`
  - 交互式 `python3` REPL：`>>> print(6*7)` → `42`，`exit()` 正常退出
  - `read x` + `write('hello-stdin\n')` → `GOT-hello-stdin`（shell 内建也能读 stdin）
  - `cat` + `write('line-ABC\n')` → 回显 + 输出（**注意**：`cat` 的 Ctrl-D 当时不结束，后已修，见 10:05 一节）
  - `apk add file` → `file-5.46`，`file --version` 正常
- **tty 状态实测**（跑子进程时 `stty -a`）：`isig icanon iexten echo ...`
  —— ash 的行编辑器在子进程运行时会恢复 canonical 模式，所以 Ctrl-C / Ctrl-D / 行规程都有效。
  （`cat` 的 Ctrl-D 曾因 sendfile 吞 EOF，已用 vendored 补丁修掉，见 10:05 一节。）
- 未做：apk 安装出来的 **绝对符号链接**在 realfs 下目前能正确解析（python3 可用），
  但如果遇到某个包的链接指到宿主路径，需要后续在 rootfs 解包/安装后做一次 `make_link_relative`。

### 追加修复（2026-12-02 10:05）：Ctrl-D / EOF（vendored sendfile 补丁）

- **现象**：`cat` 里按 Ctrl-D 不退出，后续输入全被 cat 吃掉；但 shell 内建 `read` 的 Ctrl-D 正常。
- **根因**：busybox `cat` 优先走 `sendfile(dst=1, src=0, 16MB)`。iSH 的 `sys_sendfile64` 允许
  in_fd 是 tty，内部循环先读到 `line-ABC`（9 字节）再阻塞；Ctrl-D 让**这次** sendfile 以
  “已复制 9 字节”返回，cat 以为还能继续读，下一次 sendfile 又阻塞 —— EOF 就这样被吞掉了。
  Linux 上 `sendfile()` 对 tty 返回 `EINVAL`，busybox 会退回 `read()` 循环，EOF 正常。
- **修法**：给 vendored iSH 打补丁（`scripts/patches/ish-sendfile-tty-einval.patch`）：
  - `fs/tty.c` 加 `bool fd_is_tty(struct fd *)`（比较 `fd->ops == &tty_dev.fd`）；
  - `kernel/fs.c` 的 `sys_sendfile64()` 在 in_fd 是 tty 时返回 `_EINVAL`；
  - `fetch-ish-ios-runtime.sh` 在 clone/复用源码后自动 `git apply`（已应用则跳过）。
- **实测**：`cat` → `line-ABC` → `Ctrl-D` → 回到 `root@alpine:/#`，接着 `echo AFTER-CAT1`
  正常执行；`read` 的 EOF、python3 REPL 都不受影响。

### 追加（2026-12-02 10:40）：sendKey 补齐 Ctrl+Y / F1–F12 / Pause·Break / 编辑键

- **iOS 之前缺键**：`LinuxPlugin.keyBytes()` 只有 enter/tab/backspace/esc/space/方向/home/end +
  `ctrl+a…z`；Android 的 `LinuxVm.keyBytes()` 本来就有 F1–F12、翻页、insert/delete 等。
- **iOS 现在补齐到与 Android 逐字节一致**：
  - `shift+tab`/`backtab` = `ESC[Z`；`pageup`/`pgup` = `ESC[5~`；`pagedown`/`pgdn` = `ESC[6~`；
  - `insert`/`ins` = `ESC[2~`；`delete`/`del` = `ESC[3~`；
  - `f1`–`f4` = `ESC O P/Q/R/S`；`f5`–`f12` = `ESC[15~ / 17~ / 18~ / 19~ / 20~ / 21~ / 23~ / 24~`；
  - 另外补了 `ctrl+@` / `ctrl+space` = NUL（Android 早就有）。
  - Ctrl+Y 两端都是 `0x19`（readline 的 yank 字节）。
- **Pause / Break**：终端没有统一序列，插件约定 `pause = 0x13`（Ctrl-S/XOFF）、
  `break = 0x03`（Ctrl-C/SIGINT，和 Windows 控制台的 Break 语义一致）；Android/iOS 都加了。
- 演示页常用键条加了 `ctrl+y`；`LINUX_KEY_NAMES` 增加 `pause` / `break`。
- **iOS 实测（模拟器）**：`stty raw; dd | od` 抓到
  `19 1b 5b 31 35 7e 1b 5b 32 7e 1b 5b 33 7e 1b 1b 5b 48 1b 5b 46 1b 5b 35 7e 1b 5b 36 7e`
  （Ctrl+Y / F5 / Insert / Delete / Esc / Home / End / PgUp / PgDn）；pause 单独抓到 `13`；
  break 成功打断 `sleep 20` 并回到提示符。**Android 侧未编译**（本机没有 Android 环境），
  代码与 iOS 对齐，待真机验证。

### 追加（2026-12-02 10:50）：演示页按键分组 + README 记录测试状态

- 「Linux 实验台」的键盘条从原来 10 个常用键改成 4 组：
  **常用**（ctrl+c/d/y/z/l、enter、tab、shift+tab、backspace、escape、space）、
  **方向/编辑**（方向、home/end、pageup/pagedown、insert/delete）、
  **功能键**（f1–f12）、**特殊**（pause/break）。
- README 的 `sendKey` 一节补了：分组键盘条说明、iOS 逐字节实测结果、
  Android「代码已对齐但本机无环境、未编译/未真机验证」的状态。

### 追加（2026-12-02 10:45）：iOS 共享目录 `/mnt/host`（realfs 挂载）

- realfs 下客户机 `/` 就是 `<Documents>/linuxvm/ish-root`；共享目录单独建
  `<Documents>/linuxvm/share`，在 `capish_boot_sync()` 里用
  `do_mount(&realfs, share, "/mnt/host", ...)` 挂进客户机（和 Android 的 9p 等价）。
- `start()`：创建 share 目录 + `<ish-root>/mnt/host` 挂载点，`setenv("CAPISH_SHARE", ...)`；
  `getShareDir()` 返回 `hostPath=<...>/linuxvm/share`、`guestPath=/mnt/host`、
  `available = 引擎存在 && boot 完成`。
- 实测（模拟器）：宿主放 `from-host.txt` → 客户机 `cat /mnt/host/from-host.txt` 得到
  `HOST-TO-GUEST-OK`；客户机 `echo FROM-GUEST > /mnt/host/from-guest.txt` → 宿主读回；
  `/proc/mounts` 里是 `…/linuxvm/share /mnt/host real rw 0 0`。
- share 目录在 `ish-root` **外面**，重装 App / 重新解包 rootfs 不会丢文件。

### 追加（2026-12-02 11:10）：Android capabilities 数组序列化 + 状态误报；iOS 核查

- **Android `getCapabilities()` 的数组被序列化成 `[Ljava.lang.String;@...`**：
  `capabilities()` 里把 `new String[]{"arm64-v8a"}` / `new String[]{reason}` 直接 `put` 进
  `JSObject`，`JSONObject.toString()` 对 Java 数组只会调用 `toString()`。
  改用 `com.getcapacitor.JSArray`（`minimum.abis`、`reasons`）。
- **Android “没开机却 state=crashed”**：`start()` 在 boot 超时/失败时先 `setState(ERROR)` +
  `killProcess()`，随后 `waitForExit()` 把 `ERROR` 覆盖成 `CRASHED`。现在 `waitForExit()` 记住
  `prevState`，`prevState==ERROR` 时保持 `ERROR`；只有 RUNNING 期间异常退出才是 `CRASHED`。
  （另：`sharedVm` 是静态的，Activity 重建/页面刷新会复用上次的 CRASHED 状态，这是“没开机看到
  crashed”的另一来源；重新 `start()` 会进入 STARTING/RUNNING。）
- **iOS 核查**：`getCapabilities()` 的 `reasons` 是 Swift `[String]`、`minimum` 是字典，
  Capacitor 正常序列化为 JSON（实测 `"reasons":[]`、`"minimum":{"iosVersion":"15.0"}`）；
  iOS 状态机没有 `crashed`（只有 stopped/starting/running/error），初次 `getStatus()` 返回
  `stopped`。因此这两个问题只在 Android 上存在。
- 本机无 Android 环境，Android 改动未编译；待真机回归。

### 测试视角审计（2026-12-02 11:30）：已修 / 未修

用两个只读子审计（Android Java、JS/脚本）+ 本机 iOS 实测，把插件过了一遍。**已修并验证**：

iOS（模拟器实测，见 `build/ios/sim-stability*.log`）：
- `exec()` 并发：第二个立刻 `BUSY`；写 shell 失败会释放收集器（不再永久 BUSY）。
- 超时：先发 Ctrl-C，`timedOut:true/code:-3`，之后还能继续 exec；`sendKey('ctrl+c')`/`break`
  立即返回 `code:130, interrupted:true`（不再等满 timeout）。
- `write({encoding:'base64'})` 可用；tty 部分写会循环写完（大段粘贴不丢字符）。
- `stop()/reset()` 会中止进行中的 exec；`reset({deleteRootfs:true})` 在已 boot 时明确拒绝
  （`RESTART_APP_REQUIRED`，避免走未验证的二次 boot）；reset 会先杀 shell。
- `start()`：shell 启动失败不再假成功；bootState=1/3 有明确错误；settle 只结算一次；
  `getStatus().running` 按 shellPid 判断；stop 返回完整 LinuxStatus。
- `getShareDir()` 增加 `mounted`；`getInfo()` 的 runtimeExtracted/bundled 不再恒等于 available；
  `swift.log` 超过 1.5MB 自动轮转。

Android（**静态修复，本机无 SDK 未编译**）：
- `String.join`（API 26）→ 手写 join，修 API 24/25 的 NoSuchMethodError。
- `ProcessBuilder.start()` 异常回滚 state=ERROR；`waitForExit` 释放 readyLatch；
  await 后发现 stop/进程已死不再覆盖成 RUNNING；start 只在 state==STARTING 时置 RUNNING。
- 并发 exec **仍然排队**（与 iOS 的 BUSY 不同，见下）。
- `write(base64)` 解码异常改为 reject（不再把异常抛给 Capacitor 崩进程）。
- `restart()` 补 memoryMb/cpus/diskSizeMb 校验。
- `disk.img` 只允许增长，缩小直接报错（避免 truncate 坏 ext4）。
- `ExecCapture` 上限 4MB（超了截断 code=-2，避免 OOM/正则 O(n²)）；exec 临时脚本执行完删除。
- shareDir 创建失败直接报错；补 `android/proguard-rules.pro`。

JS / 脚本 / 演示页：
- `definitions.ts` 补齐 iOS/Android 的真实字段：`ish-arm64`、`minimum.iosVersion`、
  `persistence:'data-disk'`、`rootfsMode:'ram'`、`getShareDir().mounted`、`shellPid/rootfsMode/forwardPorts` 等。
- 根 `package.json` 加 `prebuild`（自动 `build:plugins`），干净 clone 直接 `npm run build` 不炸。
- `dev-ios-local.sh`：自动挑可用 iPhone 模拟器 UDID、`bootstatus -b` 等待、检查 rootfs/Python runtime/
  数据容器，干净环境给出明确报错。
- `fetch-linux-runtime.py`：tar member 拒绝 `../`/绝对路径，修正 `lstrip("./")` 吃前导点的问题；
  cpio-lint 失败时打印 stderr。
- 演示页：监听器防重入（in-flight Promise）、`linExec` 自动挂监听器、`linShowStatus` 同步 linState、
  启动失败重置状态、所有输出统一 60KB 截断、按键组补全所有 Ctrl 键。

**没修（已知，记录在案）**：

Android：
- `start()` 的“解包/准备阶段”不在状态机里，期间 stop 可能 no-op（#2）。
- 每一代 start 的 socket/pump/latch/ExecCapture 仍是共享字段（代际隔离没重构，#7）；
  旧的 `closeQuietly()` 理论上可能误伤新一代。
- exec 的“2.5s 没 BEGIN 就重发”在控制台被长任务占用时可能执行多次（#4，需要幂等锁/空闲探测）。
- `stop()` 的 `poweroff` 可能被前台 exec 程序读走（#5，需要独立控制通道）。
- 大输出/UTF-8 跨 chunk 解码（#8/#9）只加了 4MB 上限，没做增量解码。
- `consoleSocket` 连不上时仍等满 bootTimeout（#13）。
- interrupt 的 capture 安装竞态、getStatus/getInfo 的磁盘 I/O 等（#19/#20）。
iOS：
- exec 并发是直接 `BUSY`（不排队）；stderr 仍与 stdout 合并；不发 vmState/vmExited/engineLog。
- ANSI strip 仍是“按 chunk”，跨 chunk 的 ESC 序列可能漏出半截。
- consoleOutput 每 chunk 都 `DispatchQueue.main.async`，极高输出下有主线程压力。
- 设备节点 0/15、reset 后二次 boot 不支持、真机未回归。
脚本：
- `fetch-linux-runtime.py` 仍先删后建（失败会丢旧 runtime），未做原子替换。
- `fetch-ish-ios-runtime.sh` 复用已有 vendor 时不校验 `ISH_COMMIT`，也不清理半成品头文件。
- Android 侧本轮所有改动都未编译/未真机验证。

### 追加（2026-12-02 12:05）：ANSI 跨 chunk

- iOS 新增 `ios/Sources/LinuxPlugin/AnsiStreamFilter.swift`：有状态暂存未完成的
  CSI / OSC / 0x1f / 单字符 ESC，`emitConsole()`（流式）和 `capishStripAnsi()`（整段）共用；
  start/stop/restart/reset 时 reset。单测 14/14（CSI/OSC/0x1f 拆块、退格含 emoji、lone ESC、
  strip:false flush、CRLF/tab）。
- Android 确认有同样问题：`LinuxPlugin.onOutput()` 每个 chunk 调无状态 `stripAnsi(data)`；
  本轮未修，已记录在 README 第 13 节（13.1 现象、13.3 #9）。
- README 新增第 13 节：Android 稳定性审计（13.1 ANSI、13.2 本轮已修、13.3 仍存在、13.4 验证状态）。

### 追加（2026-12-02 11:50）：第二轮 iOS 状态机 / 部分写

- **shell 被客户机 `kill -9`**：C 的 `capish_shell_pid()` 每次取 pid 都查 `pid_get_task()`，
  死 pid 直接清成 -1；tty cleanup 也清 `alive/pid`。Swift `start()` 允许
  `state=running && pid<=0` 重新拉 shell，`getStatus()` 回落 stopped。
- **已 boot 后换 rootfs 路径/删目录**：`start()` 检测到 `needExtract && bootState==2`
  直接 `RESTART_APP_REQUIRED`，不再删 `ish-root`（避免破坏正在用的 mount/fd）。
- **部分写入**：`write()` / `exec()` 的包装行若没写完整，返回 `WRITE_PARTIAL`
  而不是静默丢尾部（C 层已循环写 0.5s，通常不会触发）。
- 实测：`kill -9 $$` → `getStatus` = stopped/pid -1 → `start()` 新 shell pid=3 →
  `ALIVE-2`；`start({rootfsArchivePath:'/tmp/...missing'})` 被拒；再 start → `FINAL-4`。

### 改动清单（2026-12-02）

| 文件 | 改了什么 |
|---|---|
| `plugins/capacitor-linux/scripts/vm/capish-boot-ios.c` | init 不 exec、不 task_start；stdio → `/dev/null`；boot 日志改成 `no init exec` |
| `plugins/capacitor-linux/scripts/vm/capish-shell-ios.c` | 重写：pipe+reader 线程 → PTY（`pty_open_fake` + 自定义 tty driver），`-i` 交互 shell，关 ECHO，`write/sendKey` 走 `tty_input` |
| `plugins/capacitor-linux/ios/Sources/LinuxPlugin/LinuxPlugin.swift` | exec 标记带换行；`ExecCollector` 一次性解析 + `removeFirst()`；注释更新 |
| `plugins/capacitor-linux/scripts/dev-ios-local.sh` | 不再硬依赖 Homebrew（PATH 里有 `ld.lld` 即可）；sim 日志落到 `build/ios/sim-console.log`（不再写 `/tmp`） |
| `plugins/capacitor-linux/README.md` | iOS 状态从“暂不支持”改成“模拟器实测可用”，第 7 节重写（状态/根因/下一步） |
| `.gitignore` | 忽略 `/build/` 与 SPM 的 `xcshareddata/swiftpm/` |

### 这台 Mac 的开发环境（2026-12-01 搭建；都在 `/Users/mac412/Desktop/dshScope`）

- **没有 Homebrew**。工具全在 `dshScope/tools/`：
  - Node **22.23.5** 官方 tarball（`tools/node/bin/{node,npm,npx}`）；
  - Zig **0.17.1**：`tools/bin/ld.lld` 是一个 shim（`exec tools/zig/zig ld.lld "$@"`），
    `fetch-ish-ios-runtime.sh` 的 `command -v ld.lld` 能找到它（Homebrew lld 的替代）；
  - Python venv：`plugins/capacitor-linux/ios/ish-build/venv`（meson 1.11.2 + ninja）；
- Alpine rootfs：`plugins/capacitor-linux/ios/Sources/LinuxPlugin/Resources/rootfs.tar`
  （alpine-minirootfs-3.23.8-aarch64.tar.gz，3.8MB，magic `1f8b`）；
- capacitor-python 的 iOS 运行时：**Node 的 `fetch` 从 GitHub Release 下载会卡死**，
  用 `curl` 下载 `Python-3.11-iOS-support.b13.tar.gz`（sha256 校验）后按
  `fetch-python-ios-runtime.mjs` 的步骤手动展开（xcframework + 裁剪 stdlib + 合并 headers）。

### 复现（本机已验证）

```bash
export PATH=/Users/mac412/Desktop/dshScope/tools/node/bin:/Users/mac412/Desktop/dshScope/tools/bin:$PATH
cd /Users/mac412/Desktop/dshScope/repo
SIM_NAME="iPhone 17" bash plugins/capacitor-linux/scripts/dev-ios-local.sh --skip-engine
# 首次没有引擎时去掉 --skip-engine；引擎构建约 3–5 分钟
```

启动后看：

```bash
DATA=$(xcrun simctl get_app_container booted com.myapp.testionic data)
cat "$DATA/Documents/linuxvm/boot.log"    # C 侧
cat "$DATA/Documents/linuxvm/swift.log"   # Swift 侧
grep -a "PLUGIN_STEP\|PLUGIN_AUTOTEST_RESULT" build/ios/sim-console.log
```

### 本次实测的关键日志

```
# boot.log
mount_root -> 0
become_first_process -> 0
tty driver registered
device nodes created: 0/15
mount /proc -> 0
mount /dev/pts -> 0
init stdio -> /dev/null: 0
boot DONE (init task ready, state=2, no init exec)
capish-shell: create_stdio(/dev/pts/0) -> 0
capish-shell: do_execve(/bin/sh -i) -> 0
capish-shell: shell started, guest pid=2, tty=/dev/pts/0
guest task exited: pid=3 code=0     # uname
guest task exited: pid=4 code=0     # cat
```

```
# swift.log
capish-swift: capish_start_sync returned 0, state=2
capish-swift: shell pid=2
capish-swift: STATE startRc=0 state=2 shellPid=2 bootLogLines=16
capish-swift: schedule resolve (main + 3s fallback)
```

```
# sim-console.log（JS）
PLUGIN_STEP begin → start-done → listener-begin → listener-done
→ exec-done → write-done → all-done
PLUGIN_AUTOTEST_RESULT {"ok":true, ...}
```

### 下一步（按性价比）

1. **真机回归**：模拟器 OK 不代表真机 OK（签名、沙盒、watchdog、mknod 行为都可能不同）。
2. **fakefs + 设备节点**：`device nodes created: 0/15` 仍是 realfs 的硬限制
   （iOS 沙盒不允许 mknod）。`/dev/null`、`/dev/tty` 等路径不存在，基本命令不受影响，
   但很多程序会踩到。OpenMinis 的做法是 fakefs（`tools/fakefsify` 生成 `meta.db`）。
3. **进程内重新 boot 仍不支持**：`stop()` 只杀 shell/进程，`start()` 只重启 shell；
   真正的 VM 重建（重新 mount_root / become_first_process）需要杀掉 App 重开。
4. **bind mount 共享目录**：`getShareDir()` 目前只返回宿主 Documents。
5. **CI**：本地已全通，GitHub 的 `ios.yml`/`ios-ish.yml` 可以保留为可选（runner 仍不稳）。

---

## 🔄 在新机器上恢复上下文（2026-12-01 晚）

DSH 把会话**只存在本地**（不上云）。当前会话文件：

```
~/.dsh/sessions/--D-projs-testionic--/session-153a57b7-2de5-4c14-9e36-8af4749fcad4/session.v4.jsonl.zstd
```

（Windows 上 `~` = `C:\Users\cinic`；总共 54 个文件 / 43.8 MB）

### 路线 A：拷贝会话文件（可能直接可用，但不保证）

```powershell
# Windows：打包
Compress-Archive -Path "$env:USERPROFILE\.dsh\sessions","$env:USERPROFILE\.dsh\storages" -DestinationPath "$env:USERPROFILE\Desktop\dsh-sessions.zip"
```

```bash
# macOS：解到同一相对位置
mkdir -p ~/.dsh
unzip ~/Downloads/dsh-sessions.zip -d ~/.dsh/
```

⚠️ **注意一个坑**：会话是按**工作区绝对路径**分桶的（这里桶名是 `--D-projs-testionic--`）。
Mac 上仓库路径会变成 `/Users/xxx/tmp_testionic`，桶名不同，UI 里**可能不会自动列出**这条旧会话。
如果 DSH 有"按会话 id 打开/恢复"的入口，用 id `153a57b7-2de5-4c14-9e36-8af4749fcad4` 试；
没有的话，走路线 B。

登录凭证在 `~/.dsh/.credentials.yaml`（敏感，按需拷；新机器直接重新登录也行）。

### 路线 B：把上下文写成文档（**推荐，100% 可靠**）

本项目这一路的关键信息、决策、坑、下一步，都已写进 **本文件**（`HANDOFF.md`）。
新机器上 AI 读完就能无缝接手，不需要会话历史。

具体做法：把仓库 clone 到新机器，打开 DSH 后**第一句话直接粘贴**：

```
我们在继续做 plugins/capacitor-linux 这个 Capacitor 插件（Android 用 QEMU 跑 Alpine 已可用；
iOS 用 OpenMinis/ish-arm64 引擎，boot 和常驻 shell 都已打通，卡在 exec() 结果回传）。
请先完整读一遍 HANDOFF.md（尤其是最前面「在 Mac mini 上继续」和「进展(2026-11-30)」两节），
然后运行 bash plugins/capacitor-linux/scripts/dev-ios-local.sh 复现一次，
把 swift.log / boot.log 的关键行贴出来，再决定下一步修哪里。
```

### 建议：两条都做

- 路线 A 的成本只有一个 zip（~44MB），顺手备份；
- 路线 B 是真正保证连续性的手段 —— 本文件本身就是为此而写的。

## 🌅 在 Mac mini 上继续（2026-12-01 晚，本地构建替代 GitHub CI）

### 为什么换到本地

GitHub 的 macOS runner **容量极不稳定**：同一份代码有时 `Queued` 20+ 分钟，
有时直接 `The job was not acquired by Runner of type hosted`。
而 iOS 这一环每次都要重编引擎（3–5 分钟）+ 建 App（1–2 分钟）+ 跑模拟器（2–4 分钟），
在 CI 上排队等待的时间远超实际构建时间。**租一台 Apple Silicon Mac mini 自己跑，是最省时的方案**。

### 硬件 / 系统要求（重要）

- **必须是 Apple Silicon（M1/M2/M3/M4）**——我们只构建 `arm64` 切片，
  上游 `asbestos/guest-arm64/gadgets-x86_64/` 不存在，**Intel Mac 编不出模拟器用的 x86_64 切片**；
- macOS 13 以上；Xcode 16.x（Command Line Tools 也要）；
- 磁盘 ≥ 20GB（引擎构建中间产物 ~2GB）；
- 内存 8GB 够用，16GB 更稳（模拟器 + 解释器）。

### 一次性准备

```bash
xcode-select --install                 # 若没装 CLT
brew install node python@3.12 lld      # lld 是 iSH vdso/arm64 交叉链接必须的

git clone https://github.com/Cinichengbuweikong/tmp_testionic.git
cd tmp_testionic
npm ci
```

GitHub token（拉私有库/看 CI 用）见 `.secrets/README.md` —— **token 只放本地 `.secrets/`，永不入库**。

### 一键脚本（推荐）

```bash
bash plugins/capacitor-linux/scripts/dev-ios-local.sh
# 复用已编好的引擎、跳过 3–5 分钟的引擎构建：
bash plugins/capacitor-linux/scripts/dev-ios-local.sh --skip-engine
```

它会做：环境检查（含 Intel Mac 拦截）→ 引擎 → web → `cap sync ios` → `xcodebuild` →
装进模拟器 → 启动并实时跟踪 `swift.log`。

### 复刻 CI 的五步（本地命令，脚本内部就是这些）

```bash
# 1) 构建 iSH-ARM64 引擎 -> ios/CapISH.xcframework（首次约 3–5 分钟）
bash plugins/capacitor-linux/scripts/fetch-ish-ios-runtime.sh

# 2) rootfs（iOS 用 Alpine minirootfs，脚本会自动下；也可手动）
bash plugins/capacitor-linux/scripts/fetch-linux-runtime.py   # Android 用（QEMU/内核/rootfs）
# iOS 的 rootfs.tar：CI 是 curl 下来的，见 .github/workflows/ios.yml 的 "Fetch Alpine rootfs for iOS"

# 3) web 资产（带 autotest 开关）
VITE_AUTOTEST=1 VITE_AUTOTEST_ONLY=linux npm run build

# 4) 同步原生工程
npx cap sync ios

# 5) 构建 + 装到模拟器
xcodebuild -project ios/App/App.xcodeproj -scheme App -configuration Debug \
  -destination 'platform=iOS Simulator,name=iPhone 16' \
  ARCHS=arm64 ONLY_ACTIVE_ARCH=NO EXCLUDED_ARCHS=x86_64 \
  -derivedDataPath build/ios CODE_SIGNING_ALLOWED=NO build
```

跑起来并抓日志：

```bash
xcrun simctl boot "iPhone 16" 2>/dev/null || true
open -a Simulator
APP=$(ls -d build/ios/Build/Products/Debug-iphonesimulator/App.app)
xcrun simctl install booted "$APP"
xcrun simctl launch --console-pty booted com.myapp.testionic &
# 关键：App 自己的日志落在容器里，比 stderr 可靠
DATA=$(xcrun simctl get_app_container booted com.myapp.testionic data)
tail -f "$DATA/Documents/linuxvm/boot.log"    # C 侧（boot 全程 + 崩溃栈 + guest 输出前 200 字节）
tail -f "$DATA/Documents/linuxvm/swift.log"   # Swift 侧（start/exec/STATE 汇总）
```

### 现在 iOS 到底卡在哪（最新结论，2026-12-01）

> ✅ **已解决（2026-12-02）**：根因是 init 退出触发 `halt_system()`、host pipe 全缓冲、
> `ExecCollector` 解析；现在的做法见本文件最前面「突破（2026-12-02）」一节。
> 下面保留原始记录，方便理解当时的症状。

**已经全绿的部分**：

```
mount_root 0 / become_first_process 0 / tty driver / 设备节点 / chdir / mount proc,devpts
do_execve(/bin/sh -l) 0 / create_piped_stdio 0 / boot DONE state=2
capish-shell: shell started, guest pid=2        ← 常驻交互 shell 起来了
CRASHSTACK|(无)                                  ← 零崩溃
```

**唯一没通的一环**：`exec()` 的结果回不到 JS。
证据：`STEPS|PLUGIN_STEP begin|`（JS 停在 `await Linux.start()` 之后没再前进），
而同一轮 `BOOT_LOG` 显示 boot 已完成、shell 已启动 —— 说明是**结果回传**问题，不是 boot 问题。
注意它在 `9eb3c38` 那轮**是通的**（`begin → start-done → listener-begin → listener-done`），
所以这属于**主线程被 guest 拖住导致的时序问题**，不是逻辑错误。

已做的两处加固（**尚未在 CI 上验证**，因为 runner 抢不到）：

- `5268043`：`start()` 的 resolve 加 **3 秒后台兜底**（`ResolveOnce` 闸门，主线程没发出就从后台发）；
- `8e84ea7`：`exec()` 的超时定时器从 `.main` 挪到**专用后台队列**（主线程被饿住时 `.main` 定时器永不触发）。

**到 Mac mini 上第一件要做的**：本地跑一次（上面五步），看
`swift.log` 里是否出现 `schedule resolve (main + 3s fallback)` 和
`!!! 主线程 3s 内没发出 start() 结果 -> 从后台兜底 resolve`。若出现后者，
说明主线程确实被 guest 占死，接下来要查 iSH 的解释器线程为什么会占满主线程。

**如果 `start-done` 出现了但 `exec` 超时**（`STEPS` 里有 `exec-done`、`LINUXIOS` 里 `timedOut:true`）：
说明管道方向没问题、只是客户机没回标记，下一步验：

```js
// 在模拟器里用 CDP 或改探针：先 write 一条简单命令
await Linux.write({ data: 'echo HI\n' });
// 看 consoleOutput 事件里有没有 "HI"
```

### 已知坑（都踩过，别再踩）

| 坑 | 现象 | 处理 |
|---|---|---|
| Apple fortify | 客户机一跑 `uname` 就 SIGTRAP，栈在 `sys_uname` → `__memccpy_chk` | 引擎与 App 侧 C 文件都要 `-U_FORTIFY_SOURCE -D_FORTIFY_SOURCE=0` |
| 缺 `ld.lld` | `vdso/arm64` 目标报 `invalid linker name in argument '-fuse-ld=lld'` | `brew install lld`（**独立 formula**），并把 `ld.lld` shim 进 PATH；**没有 brew 时**用 Zig：`tools/bin/ld.lld` → `exec tools/zig/zig ld.lld "$@"`（本机 2026-12-01 实测可用） |
| ninja 全量构建 | `tools/fakefsify`、`benchmark/*` 在 iOS 上链接失败 | 只构建 `.a` 目标（脚本已实现） |
| init 用 `sh -l` | 早期直接把 App 带走（SIGABRT）；后来即使 boot 成功，init 退出也会 `halt_system()` → `_exit(0)` | **2026-12-02 起 init 完全不 exec**（只留父任务），交互 shell 用 PTY 单独起 |
| realfs 设备节点 | `device nodes created: 0/15`（iOS 沙盒禁止 mknod） | 基本命令不受影响（PTY 不需要 /dev/ptmx）；依赖 `/dev/null`、`/dev/tty` 的程序仍会踩到，彻底修必须走 **fakefs**（`tools/fakefsify` 生成 `meta.db`） |
| Intel Mac | x86_64 模拟器切片编不出 | 必须 Apple Silicon |
| `simctl launch --console-pty` | 只抓 stderr，Swift `print()` 看不到 | 日志一律写文件（`boot.log` / `swift.log`） |
| bash 3.2 | `$var` 后紧跟中文会被当成变量名 | 脚本里用 `${var}` |
| GitHub runner | `The job was not acquired by Runner of type hosted` | 这就是要换本地的原因 |

### 需要打包带走的（其实很少）

**必须**：

1. **仓库本身**（`git clone` 即可，所有代码与文档都已推送；`main` = `8e84ea7`）；
2. `.secrets/github-token.txt`（自己写，git 已忽略）；
3. 你自己的 `.env` / 签名文件之类（本插件不需要）。

**不需要带**（脚本会自动下载/生成，别浪费时间拷贝）：

- `plugins/capacitor-linux/ios/ish-vendor/`（OpenMinis 源码，脚本 `git clone`）；
- `plugins/capacitor-linux/ios/ish-build/`（构建中间产物，2GB）；
- `plugins/capacitor-linux/ios/CapISH.xcframework`（脚本生成，约 2MB；想省 3 分钟也可以手动拷过去）；
- Alpine minirootfs / kernel / QEMU（`fetch-linux-runtime.py` 与 CI 脚本自动下）；
- Pyodide 运行时（`fetch-python-runtime.mjs` 自动下）；
- `node_modules`（`npm ci` 重建）。

**可选带走（省时间）**：`plugins/capacitor-linux/ios/CapISH.xcframework`、
以及 `plugins/capacitor-linux/ios/Sources/LinuxPlugin/Resources/rootfs.tar`（约 4MB）。

### Android 侧（已完成，随时可回归验证）

```bash
# 构建 APK（需要 JDK 21 + Android SDK）
cd android && ./gradlew assembleDebug
# 真机验证：设备 32e93a6d（Redmi K30S / Android 10 / arm64）
./gradlew installDebug && adb shell am start -n com.myapp.testionic/.MainActivity
```

功能状态见本文档更下面「Android 已完成」那张表（Alpine + QEMU、流式 IO、sendKey、
持久化 `disk.img`、`forwardPorts`、`reset()`、`ansiStrip` 全部可用）。

## 进展（2026-11-30 21:30）：换引擎成功 + 崩溃已消除，卡在 JS 侧收尾

### 今天解决的三件大事

1. **引擎换成 `OpenMinis/ish-arm64` 并成功构建**
   - 克隆源已切到 OpenMinis（仓库根即 guest 树）；
   - `-fuse-ld=lld`：装 Homebrew 的 **`lld` 独立 formula** 并做 shim（`ld.lld`），vdso/arm64 目标才能用
     `clang -target aarch64-linux-gnu` 编客户机 ELF；
   - ninja 只构建静态库目标（跳过 `tools/`、`benchmark/` 的可执行文件）；
   - 产物：`sim/device` 各 **93 members**，archs=arm64、class=1、kernel=3。

2. **崩溃定位并修复**：拿到真正的调用栈
   ```
   __chk_fail_overflow -> __memccpy_chk -> sys_uname -> handle_interrupt -> task_run_current
   ```
   即**客户机已经在执行用户态代码**（`uname`），只是 Apple 的 `_FORTIFY_SOURCE` 让 iSH 的
   `do_uname()` 触发 fortify 的溢出检查 → SIGTRAP。**关掉 fortify**
   （`-U_FORTIFY_SOURCE -D_FORTIFY_SOURCE=0`，引擎与 app 侧都要）后崩溃消失。

3. **崩溃可见性大升级**
   - 接管 `die_handler`（iSH 的 `die()` 会先调它再 abort）：`!!! iSH die(): ...` 写进 boot.log；
   - 自实现 `capish_create_device_nodes()`（这份 fork 没有上游那个函数）；
   - 崩溃栈单独注解 `CRASHSTACK`（去掉地址/长路径）；
   - `os_log` 抓取（iSH 的 assert 走 os_log，stderr 看不到）。

### 现在的状态

- boot 全绿：`mount_root 0 / become_first_process 0 / device nodes / mounts / do_execve(/bin/sh -l) 0 /
  create_piped_stdio 0 / boot DONE state=2`，`STATE startRc=0 state=2 shellPid=2 bootLogLines=16`；
- 常驻 shell 启动成功（`capish-shell: shell started, guest pid=2`）；
- **无崩溃**（`CRASHSTACK|(无)`）；
- ❌ 但 autotest 仍拿不到结果：JS 侧 `PLUGIN_STEP` 打点尚未在注解里出现（STEPS 注解没打出来，
  需要确认它被插在了失败分支的正确位置）。

### 下一步（很小的一步就能看到答案）

1. 修 CI：确认 `STEPS|` 注解在**失败分支**里真的执行（当前 12 条注解里没有它），
   顺便确认 `BOOTLOG/BOOT_LOG` 的 `tail -c 900` 是否取到尾部而不是首行；
2. 看 `PLUGIN_STEP` 序列，定位 JS 卡在 `start` / `addListener` / `exec` / `write` 哪一步；
3. 若卡在 `exec`：`ExecCollector` 的标记协议要确认客户机确实把
   `printf '\037B<id>\037'` 的输出送到了 stdout 管道（可用 `write()` 先发一个简单命令验证）；
4. `device nodes created: 0/15` 仍然是 realfs 的固有限制 —— 一旦上面通了，再评估是否需要
   真正切 fakefs（OpenMinis 的做法），但**当前客户机已能执行用户态程序**，可以先跑通功能。

## 定论（2026-11-29 22:50）：realfs 不可行 —— 必须 fakefs，且换用 OpenMinis/ish-arm64

### 决定性证据（CI run 6801645）

按上游 `main.c` 的顺序补齐了设备节点创建后：

```
tty driver registered
device nodes created: 0/15        ← 15 个设备节点一个都没建成
do_execve(/bin/sh -l) -> 0
create_piped_stdio -> 0
boot DONE (init shell started, state=2)
capish-shell: shell started, guest pid=2
```

`generic_mknodat()` 在 realfs 上全部失败（iOS 沙盒不允许 mknod）。
**没有 `/dev/null`、`/dev/tty`、`/dev/ptmx`，任何 Linux 用户态程序都无法可靠运行** ——
这正是"任务静默死掉、零输出、EPIPE"的根因。realfs 这条路到此为止。

### 正确的实现方式（已在生产环境验证）

`OpenMinis/ish-arm64`（223★，2026-11 仍活跃，README 明确写着"在 OpenMinis App 里
作为 Agent Shell Sandbox 生产使用，1 万+ 用户跑 Linux 工具，含 Python/Node/Go/Rust"）
的 `app/AppDelegate.m` 里是这么启动的：

```objc
mount_root(&fakefs, [root URLByAppendingPathComponent:@"data"].fileSystemRepresentation);
become_first_process();
tty_drivers[TTY_CONSOLE_MAJOR] = &ios_console_driver;   // 他们自己的控制台驱动
do_execve(command[0].UTF8String, command.count, argv, envp);
task_start(current);                                     // 和我们的调用方式一致
```

也就是说：**fakefs + 自家 console driver**，并且它**保留了 `app/ISHShellExecutor.h/.m`**，
接口与我们现在用的完全一致。

### 落地步骤（下一步就做这三件）

1. **换引擎源**（已完成）：`scripts/fetch-ish-ios-runtime.sh` 的克隆地址已改为
   `OpenMinis/ish-arm64`（master，仓库根即 guest 树，不再有 `ish-arm64/` 子目录）。
   保留现有 meson 构建与 `libtool` 合并逻辑。
2. **生成 fakefs**：该仓库自带
   - `tools/fakefsify.c`（把真实目录转成 fakefs：生成 `meta.db` + 数据树）
   - `benchmark/create_fakefs.py`（现成的脚本）
   在 macOS CI 上编一个 **host-native** 的 `fakefsify`，对 Alpine minirootfs 跑一次，
   产出 `meta.db` 等到 `ios/Sources/LinuxPlugin/Resources/`（替换现在的 `rootfs.tar`）。
3. **运行时切 fakefs**：`capish_boot_sync()` 里 `mount_root(&realfs, …)` 改成
   `mount_root(&fakefs, "<Documents>/linuxvm/ish-root/data")`；
   交互 shell 用 pty（`/dev/ptmx` + `TTY_PSEUDO_SLAVE_MAJOR`，上游 `TerminalViewController`
   的 `createPseudoTerminal` 写法），或沿用他们的 `ios_console_driver`。

### 保留的资产

- `capish-shell-ios.c`（管道 + 读线程 + write/sendKey/exec 标记协议）→ 换成 fakefs 后
  **仍然可用**，也可以改成 pty 以支持行编辑与 `isatty()`；
- `capish-rootfs-ios.c`（tar.gz 解包 + 绝对符号链接改相对）→ fakefs 时不需要了，
  但保留给"从 tar 重建 fakefs"的场景；
- `capish-boot-ios.c` 里的**崩溃处理器**很值得保留（信号 + 回溯进 boot.log）。

## 结论（2026-11-29 22:00）：iOS 嵌入 iSH 这条路——**暂停，判定为"研究项目"而非插件任务**

### 最后一步诊断的结果：**失败，且没有任何线索**

按计划做了"抓 iSH 自己 die() 消息"的诊断（commit `2b83304`）：

- `ISHMSG` = **没找到 iSH 的报错行**（`assert|die|fatal|unimplemented|abort` 全无匹配）；
- 读线程把 guest 输出前 200 字节写进 `boot.log` —— **一个字节都没有**；
- `exit_hook`（记录 pid+退出码）**从未被调用**；
- 两个 reader 立刻 EOF，`write()` 拿 `EPIPE`。

也就是说：`do_execve("/bin/sh") -> 0` 之后，任务**静默消失**——没有报错、没有输出、没有退出码。
这不是"某个 syscall 没实现"或"缺设备节点"那种能定位的问题，而是**任务在 iSH 调度器里没被真正跑起来**。

### 为什么判定要暂停

1. 再往下查需要**给 iSH 内部加日志**（改它源码里的 `task_thread`/`task_run_current`/`cpu_run`，重新构建、
   反复 15 分钟一轮 CI），本质是"把 iSH 当项目来读"，不是插件层面的调试。
2. iSH 上游是个 **App**（`iSH.xcodeproj` + `libish.a`），它的 `ISHShellExecutor` 只被它自己的 App
   在特定初始化流程下使用；我们嵌入后已经自己补齐了 boot/mount/shell/pipe/线程，
   剩下的调度初始化是未知区。
3. 已经投入的时间很多（近 20 轮 CI 迭代），继续的边际收益很低。

### 建议的产品决策（可选，未实施）

- iOS 端保持 `getCapabilities().supported = false`，`reasons` 给出诚实原因
  （"iOS 侧的 iSH 客户机可以 boot，但无法执行 guest 程序；暂不支持"），
  这样 App 不会向用户承诺一个不可用的能力；
- **Android 端完全可用**（QEMU + Alpine，boot 25–61s，`apk add` 持久化、`forwardPorts`、
  `ansiStrip`、`reset()` 都已完成并验证）；
- 所有 iOS 代码都已提交（`capish-*.c`、Swift 插件、CI），随时可以接着做，不用从头再来。

### 值得调研的替代方案（供人工搜）

1. **UTM SE**：App Store 上真实存在的"iOS 上跑 QEMU TCG（无 JIT）"的应用，
   说明 QEMU aarch64 TCG 在 iOS 沙盒里是可行的（代价是自己要交叉编译 QEMU，工程量大）；
2. **`OpenMinis/ish-arm64`**：它的 `app/AppDelegate.m` 就是"生产环境如何嵌入"的答案
   （fakefs + `ios_console_driver` + `task_start`）；
3. iSH 上游的 **`ish` CLI 目标**（非 App）：如果能在 iOS 上编译出 CLI 并抓到它完整的启动序列
   （`main()` 里所有初始化调用），照抄即可。

## 交接点（2026-11-29 21:20）—— iOS：boot 稳定，卡在"执行客户机程序"

### 已经稳定/完成的

1. **boot 不再崩**：`capish_boot_sync()` = `mount_root(realfs)` → `become_first_process()`
   → 挂 `/proc`、`/dev/pts` → `state=2`。**不 exec init shell**（`sh -l` 会把 App 带崩）。
   CI 里反复验证：`bootMs` 240–1700ms，App 全程存活。
2. **常驻 shell 已实现**：`scripts/vm/capish-shell-ios.c`
   `become_new_init_child()` → `pipe()×3`（**必须 dup 后再交给客户机**，原始 fd 号会被宿主 close 掉）
   → `do_execve("/bin/sh")` → `task_start()` → 两个 reader 线程 → `consoleOutput` 事件。
   桥 + Swift 侧：`write()` / `sendKey()`（ctrl+a..z、方向键等）/ `exec()`（标记协议）全部接线完成。
3. 其它 API：`reset()`（删磁盘/rootfs）、`forwardPorts`（Android QEMU hostfwd）、
   `ansiStrip`（默认开，剥 CSI/OSC/\r）+ 导出的纯 JS `stripAnsi()`。
4. CI：`VITE_AUTOTEST_ONLY=linux` 只跑 Linux 探针；Swift 日志同时写 `Documents/linuxvm/swift.log`，
   CI 用 `simctl get_app_container` 直接 cat 出来（不再受 stderr 捕获/注解上限影响）。

### 当前唯一的阻塞点（决定性证据）

```
capish-shell: do_execve(/bin/sh) -> 0
capish-shell: shell started, guest pid=2
capish-shell: reader fd=93 EOF (shell exited?)      ← 任务没跑就结束了
capish-shell: reader fd=95 EOF (shell exited?)
capish-shell: write(fd=92) failed: n=-1 errno=32    ← EPIPE
```

把 init 换成 `/bin/sleep`（极简常驻、本该 11 天不退出）时，崩溃处理器抓到：

```
!!! CRASH signal=6 (SIGABRT)
0 capish_crash_handler → 3 abort → 4 err…          ← iSH 自己的 err()/die()
```

结论：**iSH 在当前配置下执行不了 Alpine 的 musl 动态二进制**（`do_execve` 返回 0，
但任务一跑就 die）。`exit_hook` 从未被调用，说明任务根本没进入用户态。
绝对符号链接改成相对（`capish-rootfs-ios.c` 里 `make_link_relative()`）也没能解决——
但那是必要的正确性修复，保留。

### 下一步建议（按性价比）

1. **认真做 fakefs**（iSH 的"原生"方式）：iSH App 就是用 fakefs 跑的，rootfs 的目录树 + `meta.db`。
   我们现在只差一个**合法的 `meta.db`**（之前手工 `sqlite3_open_v2` 建空文件导致 abort）。
   可行路径：用 iSH 的 host 二进制（macOS 上编一个 CLI）对 minirootfs 做一次 import，
   生成 `meta.db`，再把整个目录打进 App（SPM 资源）。iSH 源码里 `tools/` 与
   `fs/fake-migrate.c` 是干这个的。
2. **验证是不是"动态链接器"问题**：换成 **静态 busybox**（`busybox-static`）当 init/shell，
   如果静态能跑，说明卡在 musl 动态加载器（`/lib/ld-musl-aarch64.so.1`）在 realfs 下的 mmap/open。
3. 只作参考：`ISHShellExecutor` 走同一条 `do_execve` 路径，同样会 die —— 所以这不是我们
   shell 代码独有的问题。

### 与此无关但已完成的需求

- QEMU 精简：**已放弃**（方案与文档已删）。
- iOS 端口转发：**明确不支持**（iSH 网络栈与宿主隔离）。

## 交接点（2026-11-28 20:00）：capacitor-linux —— iOS 引擎已能编译/链接，**还差"boot 客户机内核"**

### 一句话现状

- **Android**：完整可用（`8911e25` + `94f7216`）。离线 Alpine、流式 stdio、`sendKey`、
  9p 共享、**整盘持久化**（`rootfsMode:'disk'`，`apk add` 的包重启还在）、崩溃隔离，
  真机 autotest `ok:true`。
- **iOS**：引擎 **iSH-ARM64** 已经能在 CI 里用 meson 编出 `CapISH.xcframework`
  （device/simulator 各 arm64、87 成员、~1MB），并且**成功链接进 App**
  （`ios.yml` 的 `Build app for simulator` 实测绿）。但**客户机还不会启动**，
  所以 `exec()` 只能超时返回。默认 CI **不接引擎**（见下面 `ENABLE_CAPISH_ENGINE`），保持绿。

### 最近提交（都在 main）

```
e887da9 fix(linux-ios): exec 放后台队列 + 默认不接引擎（否则 App 会因客户机未 boot 而冻住）
d4e646e docs(linux): README 补绝对路径、锁文件位置、整机持久化现状，新增 FAQ（chroot/启动耗时/体积）
6bdeb54 fix(linux-ios): 看门狗提前到 capish_exec 之前武装
2af3405 docs(linux-ios): README 第 7 节改成「CI 已证明」与「还缺 boot 客户机内核」
dd0c0b8 fix(linux-ios): exec 加超时看门狗
90608ee fix(linux-ios): 补 ProcessExitedNotification 定义 + 链 sqlite3/z/bz2/lzma
006a36d fix(ios-ish): 去掉 x86_64 切片（上游 gadget 只有 aarch64 宿主）
9723185 fix(ios-ish): 补 x86_64 模拟器切片（后来证明不可行，已回退）
```

### iOS 构建/链接已经踩平的坑（别再踩）

1. **构建方式必须用 meson**（不是 xcodebuild）：iSH 的 emulator 主体（kernel/fs/emu/asbestos）
   是 `ish-arm64/meson.build` 编的（`default_library=static` → `libish.a`/`libish_emu.a`/`libfakefs.a`）；
   xcodeproj 里的 `libish` 等 target 是 **0 源文件的壳**，真正编译在 Build Phase 里调
   `app/xcode-meson.sh` + `app/xcode-ninja.sh`。脚本现在的做法：cross file（`-target
   arm64-apple-ios15.0[-simulator]`、`-isysroot`）+ `meson setup -Dguest_arch=arm64 --buildtype=release`
   + `ninja`，然后把 build 目录里所有 `.a` + 单独编的 `app/ISHShellExecutor.m` 用 `libtool -static` 合并。
2. **x86_64 模拟器切片编不出来**：`meson.build:120` 要 `asbestos/guest-arm64/gadgets-x86_64/entry.S`，
   上游没有这个目录（gadget 后端只有 aarch64 宿主汇编）。所以模拟器只能 arm64：
   `ios.yml` 构建时加了 `ARCHS=arm64 EXCLUDED_ARCHS=x86_64`；Intel Mac 的 x86_64 模拟器不支持。
3. **链接缺两个符号**：
   - `_sqlite3_*`（`fs/fake-db.c` 用 sqlite 存 inode 表）→ `linkerSettings: [.linkedLibrary("sqlite3"), "z", "bz2", "lzma"]`；
   - `_ProcessExitedNotification`（iSH App 层的全局变量，我们不编 App 层）→
     `ios/Sources/CapISHBridge/CapISHGlobals.m` 里定义 `NSString *const ProcessExitedNotification = @"ProcessExitedNotification";`。
4. **不需要 `-ObjC`**：桥里**直接引用** `[ISHShellExecutor class]`（不是 `NSClassFromString`），
   链接器就不会把静态库里的 ObjC 类当死代码丢掉。
5. **macOS bash 3.2 的雷**：`$var` 后紧跟中文全角字符（如 `）`）会被当成变量名的一部分 →
   `unbound variable`。脚本里所有这种地方都必须写 `${var}`（有 8 处踩过）。
6. **macOS runner 的 pip 是 PEP668**：`pip install --user` 会被拒 → 脚本改成建 venv 再装 meson/ninja。
7. **CI 里看不到 job 日志**（公开 API 需要 token）→ 所有失败路径都把关键行
   `echo "::error::..."`，我靠 `check-runs/<jobId>/annotations` 读错误。这个套路很好用，继续用。

### ⚠️ 下一步（iOS 真正跑起来的唯一缺口）：boot 客户机内核

`ISHShellExecutor` **只负责"在已 boot 的内核里 exec"**：
`become_new_init_child()` → `do_execve()` → `task_start()`，全都假设 `current`（init 任务）已存在。
**没有 boot 时 `become_new_init_child()` 会永久阻塞**（不是返回错误）—— 实测把 WebView 线程冻住、
autotest 连结果都打不出来（这就是我把 `capish_exec` 挪到后台队列 + 默认不接引擎的原因）。

iSH 的 boot 序列（已从 `ish-arm64/xX_main_Xx.h` + `main.c` 挖出来，照抄即可）：

```c
// argv0="ish"，-f <rootdir> 走 fakefs；xX_main_Xx 内部做的等价步骤：
char root_realpath[MAX_PATH+1] = "/";
realpath("<Documents>/linuxvm/ish-root", root_realpath);
strcat(root_realpath, "/data");              // 注意 fakefs 的 / 映射到 <root>/data
mount_root(&fakefs, root_realpath);
become_first_process();
current->thread = pthread_self();
generic_mknodat(AT_PWD, "/dev/null",   S_IFCHR|0666, dev_make(MEM_MAJOR, DEV_NULL_MINOR));
// 同样建 zero/full/random/urandom/tty/console/ptmx
do_execve("/bin/sh", argc, argv, envp);      // 常驻 shell（我们后续 exec 的"父"）
tty_drivers[TTY_CONSOLE_MAJOR] = &real_tty_driver;
create_piped_stdio();                        // 或 create_stdio(console, TTY_CONSOLE_MAJOR, 1)
exit_hook = 自己的回调;                        // ★ 不要用 CLI 的 exit_handler（它调 exit()/ _exit()）
// main.c 在这之后还做：
do_mount(&procfs, "proc", "/proc", "", 0);
do_mount(&devptsfs, "devpts", "/dev/pts", "", 0);
task_run_current();                          // ★ 进入客户机循环，永不返回
```

需要的头（`xX_main_Xx.h` 的 include 列表就是答案）：`kernel/init.h`、`kernel/fs.h`、
`fs/devices.h`、`fs/dev.h`、`fs/path.h`、`fs/real.h`、`kernel/native_offload.h`，
另外 `mount_root/become_first_process/create_piped_stdio/tty_drivers/real_tty_driver/exit_hook/
task_run_current/procfs/devptsfs/do_mount` 的声明分散在 `kernel/*.h`、`fs/*.h` 里。

**实现建议（最省事的落法）**：
1. 在插件里放 `scripts/vm/capish-boot-ios.c`，导出 `int capish_boot(const char *rootdir)`；
   **不要**编进 SPM target（它要 iSH 的头），而是让 `fetch-ish-ios-runtime.sh` 用
   `-I$ISH_SRC -I$ISH_SRC/app ...` 把它编成 `.o` 塞进 `libcapish.a`（和 ISHShellExecutor.m 一样）；
   桥里只声明 `int capish_boot(const char *);` 和 `int capish_boot_ready(void);`。
2. rootfs 解包：iOS 上没有 `tar`，用 zlib（`gzopen/gzread`）+ 手写 512 字节 tar header 解析，
   把 `rootfs.tar`（构建期已产出的那份 Alpine aarch64，见 Android 的 `runtime/android/assets/linux/rootfs.tar`）
   解到 `<Documents>/linuxvm/ish-root/data/`。**注意 fakefs 需要 sqlite 的 fake-db 一致**，
   如果解包后 iSH 起不来，改用 iSH 自己的 fakefs API 建 inode（`fs/fake-db.c` 的 `path_create` 等）。
3. 用 `dispatch_async` 在专门的后台线程跑 `capish_boot()`（它会 block 在 `task_run_current()`），
   boot 完成后 `capish_boot_ready()` 返回 1，`capish_available()` 才返回 1。
4. `start()` 语义改成"boot 客户机"；`exec()` 继续走 `ISHShellExecutor`（它此时能工作了）。
5. 之后再补：`write()/sendKey()`（要接 real tty：`create_stdio` + `real_tty_driver` 的输入路径）、
   bind mount 版 `getShareDir()`。
6. 打开引擎的开关：在 GitHub 仓库 **Settings → Variables** 里加 `ENABLE_CAPISH_ENGINE=true`
   （`ios.yml` 用 `if: vars.ENABLE_CAPISH_ENGINE == 'true'` 控制是否下载并链接工件）。

### 验证基线（真机 Android，2026-11-28）

| 项 | 值 |
|---|---|
| 启动（ram / disk 首次 / disk 之后） | ~25s / ~61s / ~36–48s |
| `exec` | `uname -m`=`aarch64`、`apk --version` 正常、`python3 -c "print(2**10)"`=1024 |
| 交互 stdin | `read name` + `write()` → `HELLO-from-webview` |
| 特殊键 | `sendKey({key:'ctrl+l'})` + `echo KEY-$((4+4))` → `KEY-8`（Ctrl-C 会打断前台程序，但之后控制台**偶尔**会卡住；`exec` 会 fail-fast 报 `CONSOLE_UNRESPONSIVE`，`restart()` 恢复） |
| 共享目录 | 宿主 `…/files/linuxvm/share` ↔ 客户机 `/mnt/host`，双向 `SHARE-5` |
| 持久化 | 重启后 `apk add file` 的 `file-5.46`、`/usr/bin/capinux-test` 都还在，`df -h /` → `/dev/vda 1.9G` |
| 崩溃隔离 | `echo c > /proc/sysrq-trigger` → `vmExited{requested:false}` + `crashed`，App 存活 |
| 体积 | runtime ≈85.5MB（QEMU 68.8 + 内核 10.4 + rootfs 6.3 + tar 6.3），`disk.img` 表观 2GB / 实占 ~30MB |

---

# 项目上下文存档（HANDOFF）


> ## 🧭 交接点（2026-11-28 15:45）：新插件 `capacitor-linux`（离线 Alpine Linux 虚拟机）
>
> **一句话**：`plugins/capacitor-linux/` 在 App 里跑**真的 Alpine Linux 虚拟机**
> （QEMU TCG + 官方 kernel/rootfs，全离线、无 root、Android 7.0+/arm64），
> 客户机是独立进程 → **Linux 崩了 App 不死**。20 个插件，`audit:plugins` / `verify:ios` 通过。
>
> ### 交付内容（都已在真机 Redmi K30S / Android 10 验证）
>
> - 引导：`start()` → `capinux: ready` **17~26 秒**（2 vCPU / 1GB）；Alpine **3.23.8**、
>   内核 **6.18.65-0-virt**、QEMU **11.1.3**（Termux bionic 构建，从 `nativeLibraryDir` exec）
> - 流式 stdio：`consoleOutput {data, stream:'stdout'|'stderr'}`；**stdout/stderr 分成两条流**
>   （第二条串口 `/dev/ttyAMA1` + unix-socket chardev）
> - 交互：`write()` 敲键盘；`exec()` 返回 `{code, stdout, stderr, timedOut, interrupted}`；
>   `sendKey({key})` 支持 Ctrl-C/D/Z、方向键、F1~F12（Ctrl-C 真的发 SIGINT）
> - `apk` 可用：`apk update` → 27445 包；`apk add python3` → 33 包/50.2MiB；`python3 -c` 正常
> - **共享目录** `getShareDir()`：宿主 `<files>/linuxvm/share` ↔ 客户机 `/mnt/host`
>   （9p over virtio，双向实时；真机双向读写验证）
> - **持久化数据盘** `start({persistent:true, diskSizeMb})`：raw 镜像 → `/dev/vda`，
>   客户机首次启动自己 `mkfs.ext4`（e2fsprogs 离线 bake），`/root /home /opt /usr/local` 绑上去
>   → **stop + start 后 `/root/keep.txt` 还在**
> - **崩溃隔离**：`echo c > /proc/sysrq-trigger` → kernel panic → QEMU 退出 →
>   `vmExited{requested:false}` + 状态 `crashed`，**App 存活**，再 `start()` 立刻恢复
> - **整盘 rootfs 落盘（`rootfsMode:'disk'`）**：raw 镜像 `/dev/vda` + 只读 tar 载荷 `/dev/vdb`；
>   initramfs 里的 `/init` 是 bootstrap（加载 virtio_blk+ext4 → 有盘就挂、没盘就 `mkfs.ext4` +
>   解包 → `switch_root`），之后 `/init` 来自磁盘。**实测：首次 61s（含 mkfs+解包 15.7MB）、
>   之后 36~48s；重启后 `apk add file` 装的 `file-5.46` 和手写 `/usr/bin/capinux-test` 都还在**。
>   默认 `rootfsMode:'ram'` 走内存 rootfs（~25s）。`persistent:true` 保留为别名。
> - **启动时间的坑（重要）**：`insmod` 在 TCG 下非常贵（netfs 517KB + 9p 栈 ≈ 40~50s）。
>   所以**磁盘栈同步加载**（mount 之前必须）、**net/9p 栈 + 网络放到后台**（`modules-disk.list`
>   与 `modules-bg.list`），banner/shell 立刻可用，`/mnt/host` 几十秒后出现（autotest 用轮询等它）。
> - 测试页新增「Linux 实验台」（启停/重启/状态/运行时信息/共享目录/持久化开关/命令执行/
>   stdin 输入/特殊键键盘条/流式终端），autotest 增加 linux 段（启动/exec/交互 stdin/Ctrl-C/共享目录/崩溃）
>
> ### 体积（≈85MB，APK 压缩后约 +60MB）
>
> QEMU 29.5 + 依赖库 37.8 + 内核 10.4 + rootfs 6.3（minirootfs + 13 个 .ko + e2fsprogs）
>
> ### 关键实现（改之前先看 README）
>
> - `runtime.lock.json` 固定所有第三方版本 + sha256；`scripts/fetch-linux-runtime.py` 是唯一构建入口
>   （下载 → 校验 → 取 kernel/模块 → 建 initramfs → 解析 QEMU 的 ELF 闭包 → 写 runtime/）
> - **内核和模块必须来自同一个 `linux-virt` apk**（vermagic），否则客户机没网卡/挂不上 9p/持久盘
> - **jniLibs 只打包 `lib*.so`**：`libz.so.1` 这类名字会被 AGP 静默丢掉 →
>   `jni_name()` 同长度改名成 `libz_1.so` + `elf_rename_deps()` 就地改写 `DT_NEEDED`/`SONAME`
> - **AAPT 会把 assets 里的 `*.gz` 改名** → 产物叫 `rootfs.cpio`（内容仍 gzip），Java 从 manifest 读资产名
> - **cpio 顺序**：内核解包器不跟符号链接，必须先目录后符号链接再文件（`cpio-lint.py` 每次构建都跑）
> - **宿主 App 必须 `packaging { jniLibs { useLegacyPackaging = true } }`**（否则 nativeLibraryDir 里没有 QEMU）
> - 客户机交互 shell **关了 job control**（`set +m` + `/init` 看门狗），否则 Ctrl-C 后 tty 前台进程组
>   留在死作业上、shell SIGTTIN 挂起、控制台像死了（代价：没有 Ctrl-Z/fg/bg）
> - 线程模型：`start/exec` 走串行 worker，`write/sendKey/stop` 走独立 I/O worker
>   （否则 exec 阻塞时 stdin 写不进去）
>
> ### 已知边界 / 下一步
>
> 1. **iOS：第 1 步已落地，等 macOS 编译**。引擎选 **OpenMinis/ish-arm64**（
>    `ish-arm64/`，Asbestos 线程码解释器 + AArch64 客户机，和 Android 同一份 Alpine aarch64）。
>    已写：`ios/Sources/CapISHBridge/`（C 桥，`__has_include` 两路编译 → 没引擎也能编译）、
>    `LinuxPlugin.swift`（capabilities/start/stop/restart/exec/getShareDir，exec 走
>    `ISHShellExecutor` 逐行回调）、`scripts/fetch-ish-ios-runtime.sh`（clone→clang→libtool→
>    `xcodebuild -create-xcframework`，**只能 macOS**）、`.github/workflows/ios-ish.yml`
>    （workflow_dispatch，产出 `CapISH.xcframework` artifact）。
>    **下一步**：`gh workflow run ios-ish.yml` → 修编译错误 → 把 xcframework 链进 App +
>    `HEADER_SEARCH_PATHS` 加 `ios/ish-headers` → `getCapabilities().supported` 自动变 true。
>    还没做：交互式 stdin（iSH 只有命令级执行，需要 real tty/openpty）、bind mount 共享目录；
>    隔离弱于 Android（客户机在 App 进程内）。GPLv3。
> 2. **整盘落盘已做**（`rootfsMode:'disk'`）；还没做的：`stop()` 目前是 `sync; poweroff -f`（不做 umount），
>    ext4 journal 偶发 replay 会慢 ~10s；`switch_root` 后 `/proc` 等挂载沿用 bootstrap 的（能用，但不够干净）
> 3. **API 24/25 未真机验证**（代码已避开 API 26+ 的 `Process#isAlive/waitFor(long)/destroyForcibly`）
> 4. 体积可裁：自编 `--disable-*` 的 QEMU 能到 ~15MB；端口转发（hostfwd）、多控制台、恢复 job control
>    都是可加的
> 5. **Ctrl-C 的已知行为**：`sendKey('ctrl+c')` 发的是真 0x03，SIGINT 会打断前台程序；但客户机
>    busybox ash 在被信号打断后**偶尔**会把控制台卡住（后续 exec 拿不到输入 → 插件现在会 fail-fast
>    返回 `CONSOLE_UNRESPONSIVE`）。恢复办法 `restart()`。autotest 里改用非破坏性的 Ctrl-L 验证。
>
> ### 环境（本轮顺带踩到的）
>
> - 本轮开始时工作区目录权限坏了（`SetNamedSecurityInfoW failed ... grantWrite`），
>   用 DSH 的 `diagnose-windows-sandbox-acl` 脚本修好（备份+回滚命令在 `D:\projs\testionic-acl-recovery`）
> - 验证：`npm run audit:plugins`（20 插件 0 问题）、`npm run verify:ios` 通过、真机 autotest
>   （见 `PLUGIN_AUTOTEST_RESULT`）、真机定向探针（9p/持久化/Ctrl-C 都有记录）
> - ⚠️ `plugins/capacitor-linux/runtime/` 是**不入库**的构建产物（≈85MB），新克隆仓库要先
>   `python3 plugins/capacitor-linux/scripts/fetch-linux-runtime.py`（约 140MB 下载）再 `npm run build:plugins`
>
>
> ## 🧭 交接点（2026-11-28 13:20）：capacitor-python 0.3.0 已完成并清理
>
> **新对话第一句**：读 `HANDOFF.md`（就是这份文件），然后按下面「当前状态」继续。
>
> ### 当前状态（可直接开工）
>
> - `HEAD = 4433afb`，CI 绿（iOS run 46108794081 success），工作区干净。
> - 插件 `plugins/capacitor-python/` 已**清理成纯源码**（226KB / 29 文件；无 node_modules、dist、
>   android/build、生成的 iOS runtime），可直接复制到别的项目。
> - ⚠️ 因为 dist 被删了，**本仓库下次构建 App 前先跑 `npm run build:plugins`**（会重新 npm ci + tsc）。
> - 版本 0.3.0；共 19 个插件，`npm run audit:plugins` / `npm run verify:ios` 均通过。
>
> ### 插件架构（一句话）
>
> `src/index.ts` 是门面：**Android → Chaquopy（原生 CPython 3.11）**、
> **iOS → Python-Apple-support（原生 CPython 3.11）**、**Web → Pyodide**。
> `Python.createSession()` 返回会话句柄，自带 `onStdout/onStderr/onState/writeStdin/exec/run/terminate/restart`。
> 旧的 `Python.exec(sessionId, ...)` / `addListener` 仍兼容。
>
> 关键文件：
> - 门面/类型：`src/index.ts`、`src/definitions.ts`；Web 引擎：`src/engine/runtime.ts`；编辑器：`src/editor/index.ts`
> - Android：`android/.../{PythonBridge,PythonEngine,PythonSession,PythonPlugin}.java`
>   + `android/src/main/python/capython/runtime.py`
> - iOS：`ios/Sources/PythonPlugin/{PythonEngineIOS,PythonPlugin}.swift`、
>   `ios/Sources/PythonShim/PythonShim.c`、`ios/Sources/PythonPlugin/python/capython/runtime.py`
> - 脚本：`scripts/fetch-python-ios-runtime.mjs`（下载/裁剪/合并 headers/装 requirements）、
>   `fetch-python-runtime.mjs`（Pyodide）、`build-editor.mjs`
>
> ### 怎么构建与验证
>
> ```bash
> cd plugins/capacitor-python && npm install && npm run build   # 生成 dist
> cd ../.. && npm run audit:plugins && npm run verify:ios
> npm run build:plugins                                          # 本仓库构建 App 前必须
> # Android 真机：scripts/deploy-android.ps1 -Device 32e93a6d -SkipWeb
> # 测试页 autotest：node scripts/webview-eval.mjs --port 9311 --file <probe 文件>
> # iOS：git push 后看 GitHub Actions（macOS 模拟器 autotest）
> ```
>
> 设备：真机 `32e93a6d`（Redmi K30S / Android 10 / WebView 87）；模拟器 `emulator-5554`（API 36，需先启动）。
>
> ### 验证结论（截至本次会话）
>
> - **Android 真机**：原生 CPython 3.11.17；`exec('1+2')=3`、实时 stdout/stderr、多会话隔离、
>   **阻塞 stdin**、构建期 `requests 2.34.2`、运行时 `six 1.17.0`、编辑器实验台；完整 autotest `ok:true`。
> - **iOS 模拟器（CI）**：原生 CPython 3.11.18；autotest 强制 native，`import six` 通过。
> - **并发**：同会话串行（627ms、输出不串台）、跨会话并行（507ms）；死循环中 terminate 16ms 返回。
>
> ### 已知限制 / 未做（下一步优先级）
>
> 1. **Android 进程级隔离**（`:python` 服务 + AIDL）：段错误仍会带走 App —— 工作量最大的一项。
> 2. **iOS C 扩展（numpy 等）**：需要宿主 App 的 Run Script（`install_python`）+ 自备 iOS arm64 wheel；
>    README 已写完整步骤，但**没有实测**（要 macOS + Briefcase 才能产出 wheel）。
> 3. **Web 真阻塞 stdin**：需要本地 HTTP 服务 + Worker 同步 XHR。
> 4. **硬中断**：原生只能"丢弃会话"，线程停不下来（它一直占着 GIL，其它会话会被饿死）。
> 5. 生产建议：Android 用 ABI split（当前 APK 三个 ABI，+19MB）。
>
> ### 环境/操作注意（避免踩坑）
>
> - **不要用 PowerShell 的 `Get-Content -Raw` + `Set-Content` 改 UTF-8 源码/文档**（会把中文和模板字符串写坏）；
>   用 `write`/`edit` 工具，或写临时 `.mjs` 用 Node 改。
> - GitHub Actions 轮询用未认证 API 会限流（60 次/小时）→ 检查间隔 ≥5 分钟；失败时看
>   `check-runs/<jobId>/annotations`（公开可读），比日志好拿。
> - `git push` 偶尔连不上 github.com → 用 `git -c http.version=HTTP/1.1 push` + 重试循环；
>   推送后**务必** `git ls-remote origin main` 确认远端真的更新（有一次循环静默失败过）。
> - CI 的 autotest 轮询窗口是 300s；iOS workflow 有 "Fetch Python iOS runtime" 步骤。
> - 根 `.gitignore` 忽略 `/public/python-runtime/`；插件内 `.gitignore` 忽略 iOS 生成的
>   xcframework/stdlib/headers。


> ## 🆕 2026-11-28 第二轮审查 + 清理打包
>
> 1. **terminate 一个正在死循环的会话会挂死**：`PythonEngine.terminateSession` 会
>    `callAttr(reset_session)`，而这个调用排在用户死循环后面（同一解释器、GIL）→ 永远回不来，
>    Capacitor 插件线程也被堵住。修：会话 `state == RUNNING` 时**只做记账**，不调 Python；
>    globals 留在 `_sessions` 里直到进程结束（已知取舍）。实测：死循环中 terminate 16ms 返回。
> 2. 删掉从未使用的 `PythonSession.queue` / `Execution` 死代码。
> 3. 门面 `terminateSession` 补发 `sessionState=terminated`（句柄 state 不再停在 idle）。
> 4. README 修正错误说法：以前写死循环超时后其它会话仍能用，实际那个线程一直占着 GIL，
>    其它会话会被饿死，只能重启 App；`timeoutMs` 只是不让调用方等待，不是硬 kill。
> 5. README 补：原生 `input()` 最多等 30s，超时按 EOF（EOFError）。
> 6. 清理规则：删除 node_modules/dist/android build/.gradle/ios 生成的 xcframework+stdlib+headers+json；
>    保留源码/package-lock/requirements/runtime.py/worker.mjs/scripts/README。

> ## 🆕 2026-11-27（深夜 3）测试视角代码审查：10 个问题 + 修复
>
> 用户要求"从测试角度查 bug/隐患并修"。这一轮实际发现并修掉的：
>
> | # | 问题 | 后果 | 修复 |
> | --- | --- | --- | --- |
> | 1 | **同一会话并发 `exec`**：门面用 `current`（按 sessionId）聚合输出 | 两个并发 exec 的 stdout 会**串台**（后一个的输出去前一个的结果里） | 门面加 `execChains`：**同一会话串行**，不同会话并行；实测同一会话两个 exec 总耗时 627ms（串行）、各自 stdout 干净 |
> | 2 | 原生 `run()` 的 `executionId` 是**门面自己编的**，事件里是原生编的 | 调用方拿 `{executionId}` 和 `sessionDone` 事件**对不上** | 门面把 executionId 传给原生（TS 定义 + Java + Swift 都用传入值）；实测 `matched: true` |
> | 3 | Android `listSessions()/getInfo` 每次 `callAttr("python_version")` | 解释器在跑用户代码（持 GIL）时，**Capacitor 插件线程会被堵住** → 所有插件调用卡死 | 启动时缓存 `cachedVersion`，之后只读字段 |
> | 4 | Android `terminateSession/terminateAll` 在插件线程上 `callAttr("reset_session")` | 同上，可能等 GIL | 移到 `PythonEngine.EXECUTOR` 上执行后再 resolve |
> | 5 | Android wheel 下载/解压**无体积上限** | 恶意/异常服务器可写满磁盘；zip bomb | 下载 64MB、解压总量 256MB 上限 |
> | 6 | iOS `pushStdin` 队列**无上限** | 脚本不消费输入时内存无限增长 | 上限 1000 行（丢最旧的） |
> | 7 | 门面 `attachNativeEvents()` 注册失败后 `nativeAttached` 仍为 true | 之后**永远收不到事件** | 注册失败时重置标志，下次调用可重试 |
> | 8 | `terminateAll()` 不清 `handles`/`execChains` | 句柄引用泄漏、旧 chain 残留 | 一并清空 |
> | 9 | `installPackages(sessionId, [])` 空数组直接打到原生 | 错误信息含糊 | 门面抛 `PACKAGES_EMPTY` |
> | 10 | `handle.restart()` 通过 `as unknown as {handles}` 强转私有字段 | 易碎 | 门面加 `adoptHandle()` |
>
> 另外补了文档：**`installPackages` vs `installWheels` 的区别表**（语义/平台/何时用）。
>
> 验证：Android 真机 autotest `ok:true`；探针结果 `serialized.elapsedMs=627`（不串台）、
> `runCorrelation.matched=true`、跨会话并发 507ms、`terminateAll` 后 0 个会话。

> ## 🆕 2026-11-27（深夜 2）autotest 与实验台的隔离 + 权限残留
>
> 用户在真机上玩实验台后发现"残留输入输出"，并且 autotest 变成 `ok:false`。
> 排查结论与修复：
>
> 1. **`ok:false` 的真正原因**：之前调试时 `pm clear com.myapp.testionic` 把
>    `MANAGE_EXTERNAL_STORAGE`（native-files 的"所有文件访问"）也清掉了 →
>    native-files 往 `/storage/emulated/0/Documents` 写文件报 `EACCES` → 该用例判失败。
>    → 改成：`EACCES / Permission denied / MANAGE_EXTERNAL_STORAGE` 时记
>    `results.fileUrl = 'skipped: 需要 MANAGE_EXTERNAL_STORAGE'`，不判失败。
> 2. **编辑器被互相覆盖**：autotest 原来复用 `#python-editor`，会把用户实验台里的代码
>    替换成 `print("hi")` 并在结束时 destroy 掉。
>    → 新增隐藏元素 `#python-editor-autotest`，autotest 与"编辑器自检"按钮都只操作它。
>    另外原来 `getEditorValue/destroyEditor` 的替换**替换到了错误的位置**（第一次出现的
>    `pythonEditorTest` 里），导致 autotest 读到的是实验台内容 → `python 校验失败`；
>    已修正为两边都用隐藏编辑器。
> 3. **残留会话**：实验台离开页面时没终止 Python 会话。
>    → `beforeDestroy` 里 `void this.pySession.terminate()` + `dispose()`。
> 4. **autotest 干净起点**：开头清理 `Python.terminateAll()` / `BackgroundKeepalive.stop()` /
>    `SecureStorage.clear()`（都 try/catch，不影响断言）。
> 5. 实验台加"清空输出"按钮（`pyClear`）。
>
> 验证（Android 真机）：autotest `ok:true`（`fileUrl: skipped`、python 段 `editor.after = "x = 1"`），
> 之后实验台仍能完整跑 `input()` → 输入 Bob → `0 hello, Bob…` → `[结果] 3` → 停止。
> 教训：**测试页要假设"上一次运行/手工操作会留下状态"**，要么清理，要么让断言对状态容错。

> ## 🆕 2026-11-27（深夜）`capacitor-python`：会话句柄 API + 真机实验台 + README 重写
>
> 用户验收时提了 6 点：① 解释文档里"崩溃"的语义；② 实时 stdio 是否做到；③ 多会话并发；
> ④ pip 包（尤其 iOS 构建期嵌入 C 扩展）；⑤ 编辑器；⑥ 版本升级。并要求：
> 把回答补进 README、详细写 API 字段、**重设 addListener 为会话句柄**、补三平台 pip 示例、
> 写维护/升级章节、**真机上做一个能编辑+运行+流式 stdin/stdout 的编辑器**。
>
> ### 代码改动
>
> - **`Python.createSession()` 返回 `PythonSessionHandle`**（`src/index.ts` 的
>   `PythonSessionHandleImpl` + `definitions.ts` 的接口）：
>   `onStdout/onStderr/onOutput/onState`、`writeStdin`、`exec/run`、`installPackages/installWheels`、
>   `terminate/restart/dispose`；同时保留 `sessionId/name/state/stdinMode/pythonVersion` 字段，
>   旧的 `Python.exec(sessionId, ...)` 用法仍然可用。
> - 测试页新增 **Python 实验台**：CodeMirror 编辑器 + 运行/停止/重启 + stdin 输入框 + 流式输出 `<pre>`；
>   `Mod-Enter` 运行；`beforeDestroy` 清理监听与编辑器。
> - 真机实测（Android 10）：运行示例脚本 → 实时出现 `你叫什么？ ` → 输入 `Bob` → `0 hello, Bob…`
>   → `[结果] 3` → 停止后状态变"已停止"。
>
> ### README 重写（按要求）
>
> 新增/重写了：**能力边界（六个问题逐条回答）**、**API 详解（每个方法的入参字段 + 返回字段表）**、
> **PythonSessionHandle 全字段**、**stdin 两种模式**、**多会话/并发/状态（附 sleep 1010ms 实测）**、
> **pip 三个平台 ×（普通包/C 扩展包）完整示例**、**维护与升级 Python 版本（文件地图/步骤/回滚/坑）**、
> **iOS C 扩展（numpy）接入指南**（Briefcase/cibuildwheel 拿 iOS wheel + Run Script + 签名说明）。
>
> 关键结论（写进 README 了）：
> - "崩溃"要分两种：**Python 未捕获异常 → 隔离**；**段错误/原生崩溃 → App 退出**（同进程，没法隔离）；
> - iOS C 扩展**签名不是门槛**（普通开发者账号即可，`install_python` 用 `$EXPANDED_CODE_SIGN_IDENTITY`），
>   **拿 iOS arm64 wheel 才是门槛**（PyPI 一般没有，要 Briefcase/cibuildwheel 交叉编译）；
> - **iOS 构建期嵌入纯 Python 包已支持**（`ios/requirements.txt` + pip --target + 拒绝 .so），
>   CI autotest 断言 `six 1.17.0`；
> - Android 构建期 `pip { install 'requests' }` 已验证（清数据后仍可 import），运行时装纯 Python wheel 也验证了。
>
> ### 踩坑
>
> - 会话句柄的 `terminate()` 最初没翻本地状态 → 调用方读到的 `state` 停在 `idle`；现在先置
>   `terminated` 并通知监听者，再销毁。
> - PowerShell 写 README 时 `\n` 变成字面量；改用 Node 脚本修。

> ## 🆕 2026-11-27（晚）`capacitor-python` iOS 也走原生 CPython（Python-Apple-support）
>
> 用户要求"iOS 也用原生，统一环境"。**Chaquopy 没有 iOS 版本**（Gradle/JVM 专用），
> 所以 iOS 换成 BeeWare `Python-Apple-support`（静态 libPython 3.11.18 + stdlib），
> 两端仍然统一在 **CPython 3.11 + 同一份 `capython/runtime.py` + 同一套插件 API**。
>
> ### 实现（不需要宿主改 Xcode 工程）
>
> - `scripts/fetch-python-ios-runtime.mjs`：下载 `Python-3.11-iOS-support.b13.tar.gz`
>   （30.7MB，sha256 `e1f55eef…`）→ 解出 `Python.xcframework` → 裁剪 stdlib（46MB→14MB）→
>   **合并所有 slice 的 Headers**（`pyconfig-<arch>.h` 分散在不同 slice，不合并编不过）→
>   头文件放到 `PythonShim/python-headers`（不能放 `include/`，SPM 不允许 umbrella header 与子目录混放）。
> - `Package.swift`：`binaryTarget(path: "ios/Python.xcframework")` + stdlib `.copy("python")` 资源
>   + C target `PythonShim`（binaryTarget 不给 Swift 生成 module map）+ linkerSettings(z/bz2/lzma)。
> - `PythonShim.c`：`Py_Initialize` + `PyRun_String` + **C 注册的 `capython_bridge` 模块**
>   （`emit`/`readline`）。不用 ctypes：它也是 C 扩展，纯 stdlib 阶段没有。
>   `Py_BEGIN_ALLOW_THREADS` 包住回调（否则 stdin 阻塞会饿死其它会话的 GIL）。
> - `PythonEngineIOS.swift`：一个解释器 + 每会话独立 globals；输出经 delegate → `sessionOutput`；
>   stdin 用 NSCondition 阻塞 30s。
> - CI 加了 "Fetch Python iOS runtime" 步骤（失败时把原因抛成 annotation 才看得到日志）。
>
> ### 验证
>
> - CI（macOS，iOS 模拟器）autotest 在 iOS 上**强制 engine=native** 跑通：
>   `initialize`（3.11.18）、`createSession`、`exec` 返回 `3`、stdout 事件、编辑器全过；CI 绿。
> - Android 真机回归：仍然 `ok:true`（native 3.11.17、阻塞 stdin）。
> - 因此默认引擎已切成 **Android/iOS 都原生**，`initialize({ engine: 'pyodide' })` 可显式退回 WASM。
>
> ### iOS 当前边界
>
> - 没有 `lib-dynload`（zlib/ssl/sqlite3/_ctypes 等 C 扩展）→ `installPackages`/`installWheels`
>   抛 `IOS_EXTENSIONS_UNAVAILABLE`；要补齐需要宿主 App 加 Run Script
>   （`install_python` 把 .so 转 framework 并签名 + `ENABLE_USER_SCRIPT_SANDBOXING=NO`）。
> - 体积：stdlib ~14MB + 静态 libPython ~6MB。
>
> ### 踩坑清单（iOS）
>
> 1. SPM：`include/` 里同时有 umbrella header 和子目录 → "invalid header layout"；
> 2. `pyconfig.h` 需要 `pyconfig-<arch>.h`，它们在**不同 slice** 的 Headers 里，要合并；
> 3. CAPPlugin 没有 `handleOnDestroy()`（那是 Android），Swift 里 `override` 会编译失败；
> 4. ctypes 在 iOS 纯 stdlib 方案里不可用 → 改成 C 注册模块；
> 5. 回调必须释放 GIL，否则 stdin 阻塞时其它会话卡死；
> 6. `notifyListeners` 从 Python 线程调用要回主线程（`DispatchQueue.main.async`）。

> ## 🆕 2026-11-27 `capacitor-python` 重构：Android 改成**原生 CPython**（Chaquopy）
>
> 用户明确否掉了"WebView 里跑 WASM"的初版：① 他的手机 WebView 是 Chrome/87，跑不了；
> ② WASM 局限在浏览器沙盒，不是他要的"真机 Python"。要求换成原生，最低支持 Android 7 / iOS 15。
>
> ### 结论（已实现并真机验证）
>
> **Android = Chaquopy 17.2 + CPython 3.11（原生，不依赖 WebView）；iOS/Web = Pyodide（WASM）。**
>
> - Chaquopy **支持装在插件的 `com.android.library` 模块里**（官方文档明确），宿主 app 零配置；
>   唯一约束：一个 App 只能有一个模块应用它（重复会 "More than one file found with OS independent path"）。
> - **Python 3.11 而不是 3.13**：Chaquopy 从 3.12 起只支持 64 位 ABI，而 Android 7 时代有大量
>   armeabi-v7a 设备；3.11 同时覆盖 arm64/arm32/x86_64。
> - AAR 23MB，APK 58MB（三个 ABI，Python 部分约 +19MB）→ 正式发布要用 ABI split / App Bundle。
> - **Chaquopy 没有 iOS 版本**（官方 FAQ 明确）。iOS 原生等价物是 BeeWare `Python-Apple-support`
>   （CPython 3.11 静态库 + stdlib + 67 个 `.so`），但必须由**宿主 App** 在 Xcode 里加 Run Script
>   把 `.so` 转成 framework 并 codesign（SPM 插件做不到），且体积 +55MB → 分步实现，目前 iOS 走 Pyodide。
>
> ### 代码结构
>
> - `src/index.ts` = **门面**：`Capacitor.getPlatform() === 'android'` → 原生插件；否则 → `PyodideRuntime`。
>   事件在门面里统一成 `sessionOutput/sessionState/sessionDone/sessionError`。
> - `android/src/main/python/capython/runtime.py`：`sys.stdout/stderr` 线程级代理（按 `threading.local`
>   的 session_id 分流）、`sys.stdin` 阻塞 `readline`（`PythonBridge.readLine` 轮询队列）、
>   `exec` + 最后一个表达式 `eval`（返回 JSON）、`add_site_dir`、`interrupt`（ctypes）。
> - Java：`PythonBridge`（emit/readLine/队列）、`PythonEngine`（Chaquopy 启动、会话、wheel 安装）、
>   `PythonSession`、`PythonPlugin`（11 个 @PluginMethod + 事件）。
> - 门面 `exec` 用原生 resolve 收尾（Java 的 `exec` 直接 resolve，不像 `run` 那样发 sessionDone 事件）。
>
> ### 真机实测（Android 10 / WebView 87，正是 Pyodide 跑不动的环境）
>
> - `initialize` → `pythonVersion 3.11.17`、`engine native`；
> - `createSession` → `stdinMode: blocking`；
> - `exec('print(...); 1+2')` → `result: "3"`，stdout 实时事件 `hello native\n3.11.17\n`；
> - `raise ValueError` → 正常 reject，会话仍可继续；两个会话 `x=42` 互不可见（NameError）；
> - **阻塞 stdin**：`input("Name? ")` 实时输出提示符 → 800ms 后 `writeStdin('Alice')` → `hello, Alice`；
> - 完整 autotest `ok:true`（python 段 engine=native / 3.11.17 / result=3 / 编辑器全过）。
>
> ### 踩坑
>
> 1. Chaquopy 的 `PyObject.toJava(Map.class)` **不支持 dict → Map**（TypeError）→ Python 侧返回 JSON 字符串。
> 2. `new org.json.JSONObject(json)` 抛受检 `JSONException`，必须 try/catch。
> 3. Chaquopy 在 library 模块里**必须**声明 `ndk.abiFilters`。
> 4. `PluginCall.reject(String, Throwable)` 不存在 → catch 用 `Exception`。
> 5. 门面最初在原生 `exec` 上等一个不会来的事件 → 120s 超时；改成用 promise 结果收尾。
> 6. 仍要避免 PowerShell 的 `Get-Content/Set-Content` 改 UTF-8 源码（会写坏）。
>
> ### 下一步（iOS 原生）
>
> 方案已写进插件 README「iOS 原生引擎」：下载 `Python-3.11-iOS-support.b13.tar.gz`
> （30.7MB，sha256 `e1f55eef…`）→ `binaryTarget(path:)` + stdlib 资源 → **宿主 pbxproj 加 Run Script**
> （`install_python` + `ENABLE_USER_SCRIPT_SANDBOXING=NO`）→ Swift `PyConfig`/`PyRun_StringFlags` +
> ctypes 回调实现实时 stdout/stdin。Swift 侧的 11 个插件方法已经就位（当前返回
> `NATIVE_ENGINE_NOT_AVAILABLE`），第二步只需替换实现。

> ## 🆕 2026-11-26 新插件：`capacitor-python`（第 19 个插件）
>
> 需求：App 内集成 Python 解释器 —— 崩溃不影响主程序、实时 stdin/stdout/stderr、多份代码并发、
> pip 包、框架无关的代码编辑器、可升级 Python 版本，平台 Android + iOS。
>
> ### 结论：Pyodide（CPython 3.14 → WebAssembly）+ 每会话一个 Web Worker
>
> 调研/取舍全文见 **`docs/python-plugin-research.md`**。核心理由：**需求 1 在 iOS 上只有 Worker 能做到**
> （Apple 禁止 fork/exec/子进程，原生嵌入 CPython 一旦段错误就是整个 App 崩，CPython 官方文档明确写了
> "An iOS app cannot use any form of subprocessing…"）。Android 原生（Chaquopy 17.2，MIT）可行但要做
> `:python` 进程 + AIDL，约 3~5 周；iOS 原生（Python-Apple-support xcframework）也要 3~5 周且无隔离。
>
> ### 实现
>
> - 插件目录：`plugins/capacitor-python/`（TS 引擎 + Android/iOS 原生壳 + `runtime/worker.mjs` + 编辑器）
> - 运行时：`scripts/fetch-python-runtime.mjs` 下载 Pyodide 到 `public/python-runtime/<version>/`
>   （**13MB，不入库**，`.gitignore` 已加；iOS workflow 里新增了 fetch 步骤）
> - 会话：`Python.createSession()` → 独立 Worker；`exec/run/writeStdin/installPackages/installWheels/
>   restartSession/terminateSession`；事件 `sessionOutput/sessionState/sessionDone/sessionError`
> - stdout/stderr：Pyodide **Writer** 接口（`write(buffer)`）逐字节回传（用 batched 会吞掉
>   `print(end="")` 和 `input()` 的提示符）
> - 编辑器：CodeMirror 6（`capacitor-python/editor`，esbuild 打成 440KB / ~140KB gzip），
>   `initEditor/destroyEditor/getEditorValue/setEditorValue/insertEditorText/focusEditor/
>   setEditorReadOnly/setEditorTheme/onEditorChange/undo/redo`，Python 高亮 + 自动缩进 + 内置函数补全
> - pip：micropip；**核心 wasm 走本地**，包走 Pyodide CDN（`loadPyodide({ packageBaseUrl })`）；
>   `installPackages(pkgs, { indexUrls })` / `createSession({ pipIndexUrls })` 可指向自建 simple index（需 CORS）
>
> ### 踩过的坑（都已修）
>
> 1. **worker 的 `emit('fatal', {...describePythonError(err)})` 把事件 `type` 覆盖成 `'Error'`** →
>    主线程永远收不到 fatal/error，`createSession` 与 Python 异常都会**永久挂起**。改成 `errorType` 字段。
> 2. `createSession` 在 worker 加载失败时不 reject → 加 `createReject` + 150s 加载超时 + 把
>    `Unexpected token` 映射成 `UNSUPPORTED_WEBVIEW`。
> 3. Android 10 真机 WebView 是 **Chrome/87**，Pyodide 314 要求 ≥90 → 真机按预期报
>    `UNSUPPORTED_WEBVIEW`（autotest 里用 `checkPythonSupport()` 跳过而不是判失败）。
> 4. `pip install` 一开始报 `No module named 'micropip'`：micropip 不在 core 里，要 `loadPackage('micropip')`；
>    且**包的 CDN 基址**要用 `packageBaseUrl` 指过去，否则会去本地 404。
> 5. audit/verify 脚本原来取 `definitions.ts` 的**第一个** interface → 对多接口插件数错方法数；
>    已改成优先匹配 `*Plugin`。
> 6. PowerShell 的 `Get-Content -Raw` + `Set-Content` 会把 UTF-8 文件写成乱码（模板字符串反引号被替换），
>    以后改这些文件一律用 write/edit 工具。
>
> ### 验证
>
> - **Android 16 模拟器**：autotest `ok:true`，python 段 `pyodide 314.0.8 / CPython 3.14.2`、
>   `exec('1+2')=3`、stdout `python-autotest\n3.14.2\n`、编辑器 init/get/set/destroy 全通过；
>   另外单独验证了：多会话隔离（NameError）、死循环 `exec(..., 3000)` 只杀该会话、`pip install six` 成功、
>   `raise ValueError` 正常 reject 且会话可继续用。
> - **Android 10 真机（WebView 87）**：`UNSUPPORTED_WEBVIEW` + 明确升级提示，不崩溃不挂起。
> - **iOS**：等 GitHub Actions 模拟器结果（Pyodide 在 WKWebView 的 module worker 里跑）。
>
> ### 已知限制（README 有完整列表）
>
> stdin 默认 `queued`（Capacitor 拿不到 SharedArrayBuffer，没有真阻塞的 `input()`）；
> 不能装任意 C 扩展；`ssl` 是桩；WebView 版本要求；内存 50MB/会话；后台会被挂起。

> **用途**：这份文件保存了截至 2026-11-24 本对话中掌握的所有关键信息——本机环境、项目结构、
> 已完成的 18 个自定义 Capacitor 插件、插件开发手册、验证体系、踩过的坑，以及 2026-11-21~22
> 关于 Capacitor 官方/内置能力的调研结论。
> **用法**：开新对话后，第一句让我「读一下根目录的 HANDOFF.md」，即可快速重建上下文继续工作。

> ## 🆕 2026-11-25 21:20 CI 假失败复盘（runner 容量，不是代码）
>
> 昨晚（11-24 23:46）`5f04656` 的 iOS run **45429422859** 失败，原因**与代码无关**：
> `build-ios` job 的 **`steps count = 0`**，注解是
> `The job was not acquired by Runner of type hosted even after multiple attempts`，
> 15 分钟后 `conclusion=cancelled` —— macOS runner 池子没抢到。
> （当晚 `8a29e6f` 的 run 45426100152 还是绿的，说明代码没问题。）
>
> **处理方式**（无 GitHub token 时）：`rerun` API 需要认证（实测 401），所以用
> `git commit --allow-empty -m "ci: 重新触发..."` + push 重新排队。
> 也可以让人在网页点 "Re-run all jobs"。
>
> 重跑结果：run **45620445957 全绿**（Build local plugins / Build app / 模拟器 autotest 全 success），
> 同时验证了**清理后的插件目录在 CI 的 `npm ci` 路径下能正常构建**（这正是清理轮担心的点）。
>
> 经验：遇到 "job was not acquired" 这类失败，**先看 steps 是不是 0**，
> 是 0 就是调度问题，不要动代码；换时间点重跑即可。
> 另外 CI 里 `Build local plugins` 会对每个插件跑 `npm ci && npm run build`，
> 所以**插件目录不要提交 `node_modules`/`dist`**，但 `package-lock.json` 必须保留。

> ## 🆕 2026-11-25 00:30 Android 16 模拟器验证轮（新系统兼容性 + 概览文档）
>
> 在 **Pixel_6 / Android 16（API 36）** 模拟器上完整跑了一遍四个插件，并新增 4 份 `INTRO.md`。
>
> ### 新系统上发现并修掉的 bug（1 个）
>
> - **`isBiometryAvailable()` / `getInfo().biometry.enrolled` 在 API 36 上误报 `enrolled:true`**：
>   模拟器没有录入指纹时 `canAuthenticate()` 返回 `NONE_ENROLLED(11)`，旧判断
>   `status != NO_HARDWARE && status != HW_UNAVAILABLE` 得到 true → 出现
>   **"available:false 但 enrolled:true"** 的矛盾状态（UI 会误以为用户只是暂时不可用）。
>   iOS 侧同样问题：`authError == biometryNotAvailable`（无硬件/模拟器没开 Face ID）也被算作已录入。
>   修：Android 只在 `OK / HW_UNAVAILABLE / SECURITY_UPDATE_REQUIRED` 时为 true；
>   iOS 把 `biometryNotEnrolled` **和** `biometryNotAvailable` 都判 false。两端 `getInfo` 同步修。
>   实测（API 36）：`{ available:false, type:'none', enrolled:false, reason:'NONE_ENROLLED' }` ✅
>
> ### API 36 上的实际行为（都已实测）
>
> - **autotest `ok:true`**；`npm run verify:android` 双设备（真机 + 模拟器）**PASS**。
> - **permissions**：`storage` → `unsupported`（33+ 设计如此）；`photos`/`notifications`/`location` → `prompt`；
>   `getSupported().supported` 为 11（storage 被排除）。
>   用 `pm grant` 只给 `ACCESS_COARSE_LOCATION` 后：`location → limited`、`locationCoarse → granted` ✅
> - **keepalive**：Android 16 上 `specialUse` 前台服务正常；**授予 `POST_NOTIFICATIONS` 后
>   `notificationVisible:true`**（未授予时 false，符合文档）；起停正常。
> - **live-update**：端到端跑通 —— 安装 51 文件 / 1.19MB → reload 到 `9.9.9`（`pending:true`）→
>   `notifyAppReady` → **冷启动仍是 9.9.9** → `rollback()` 回 `1.0`。
> - **secure-storage**：AES-256-GCM 正常；`requireBiometric` 在未录入设备上被 `BIOMETRY_NOT_ENROLLED` 拒绝。
>
> ### 额外验证：START_STICKY 恢复（`adb root` + `kill -9`）
>
> 模拟器可 `adb root`，于是直接 `kill -9` 掉 App 进程来验证上一轮的修复：
> `dumpsys activity services` 里 `KeepaliveService` **被系统重建**（`startRequested=true`、
> `isForeground=true`、`types=0x40000000`），通知标题 `sticky-test` 从持久化配置**恢复成功**
> （修复前这里会 `stopSelf()`，服务/通知都不会回来）。**这是本轮最有价值的一次回归验证。**
>
> ### 模拟器使用的坑（写给自己）
>
> - 软件渲染（`-gpu swiftshader_indirect`）下 **`com.android.systemui` 频繁 ANR**；
>   `uiautomator dump` / 点击系统权限弹窗**不可靠** → 权限相关验证优先用
>   `adb shell pm grant/revoke`，UI 弹窗验证放真机做。
> - ANR 卡住时：`adb shell input keyevent 4` + `adb shell am force-stop com.android.systemui`
>   （它会自己重启），必要时 force-stop App 重新拉起。
> - autotest 构建启动后会自己跑一遍并用 `stop()` 结束 keepalive，**别和 autotest 抢时序**
>   （本轮就出现过"刚 start 就被 autotest 的 stop 关掉"的假失败）。
>
> ### 文档
>
> - 四份 README 各加了「与其他插件一起使用（注意事项）」表（上一轮）；
>   本轮再补两条**只能文档化**的限制：`secure-storage` 的 iOS「先删后加」可能丢旧值、
>   `keepalive` 的「重建时机由系统决定 / iOS 进程被终止时事件不会补发」。
> - 新增 **4 份 `INTRO.md`**（各插件概览：定位、平台差异、核心 API、典型场景、坑、实测），
>   可直接拿去当插件介绍用。
> - 版本：secure-storage **0.2.1**（enrolled 修复）。

> ## 🆕 2026-11-24 23:20 测试视角自查轮（13 个 bug 修复 + 跨插件注意事项）
>
> 用户要求"以测试视角重读四个插件、找 bug 并修，同时考虑与其它插件共用的问题"。
> 下面按插件列出**本轮实际改掉的 bug**（都已编译/真机验证，见末尾）：
>
> ### background-keepalive
> 1. **Android 粘性服务重启即自杀**：`START_STICKY` 重建时 `intent == null`，旧代码把它等同于
>    `ACTION_STOP` → `stopSelf()`，所谓"常驻"名存实亡。修：把启动配置（文案/渠道/fgsType/
>    keepScreenOn）持久化到 `capacitor_keepalive_service` prefs；`intent == null` 时恢复并重新
>    `startForeground`；只有用户 `stop()`（ACTION_STOP）或 `dataSync` 超时才清配置。
> 2. **`updateNotification()` 会悄悄重置服务配置**：旧实现用 update intent 重建整个 Config，
>    没带 `keepScreenOn` → 先 `start({keepScreenOn:true})` 再更新文案，**唤醒锁被释放**、
>    fgsType 也可能回落。修：ACTION_UPDATE 走 `mergeUpdate()`，只覆盖非空文案字段。
> 3. **iOS `start({mode:'backgroundTask'})` 状态可能假报成功**：旧顺序是先
>    `beginBackgroundTask()` 再 `activeMode = .backgroundTask`，而 `beginBackgroundTask` 失败会把
>    activeMode 置 `.none` → 被后一行覆盖。修：先设模式再申请，失败时保持 `.none`。
>
> ### live-update
> 4. **Android 原生升级自愈失效**：`runStartupSelfHeal` 先 `clearState()` 再判断
>    `getCurrentBundleId() != null` → 永远 false，**WebView 继续用已被删除的 OTA 目录**。
>    修：先取 `hadOta` 再清理。
> 5. **`clearState()` 漏清版本号**：`st_current_version` / `st_previous_version` 残留 →
>    `getState().previousVersion` 显示已不存在的版本。修：一起清。
> 6. **重装同一个包后 rollback 无效**：`previous == current`（同 bundleId），"回滚到自己"。
>    修：`sameBundle` 时不写 previous（两端同步）。
> 7. **iOS 会删掉别人的 OTA 包（跨插件/跨工具）**：`clearBundles()` / `pruneBundles()` 无差别
>    删除 `Library/NoCloud/ionic_built_snapshots` 下所有目录 —— 那是 Ionic 公共约定目录，
>    **Ionic Appflow Live Updates / Capgo 也把包放这里**。修：新增
>    `isOwnBundleId()`（`<version>-<sha8>` 命名规则），清理与 `getState()` 只处理自己的包。
> 8. **阻塞 Capacitor 串行插件线程（影响所有插件）**：网络请求（最长 30s）、下载、解压都跑在
>    `CapacitorPlugins` 单线程上 → 期间 Toast/状态栏/键盘等**所有插件调用全被堵住**。
>    修：Android 用专用单线程 `WORKER`（顺带串行化安装），iOS 把 `checkForUpdate` /
>    `verifyBundle` 挪到全局队列（`downloadAndInstall` 原本就在）。
> 9. **下载体积无上限**：只有"解压后 ≤ 200MB"，但恶意/出错的服务端可以无限流式写盘。
>    修：两端都加 **512MB** 下载硬上限。
>
> ### permissions
> 10. **Android `storage` 在 API 30–32 永远拿不到 granted**：别名同时包含
>     `WRITE_EXTERNAL_STORAGE`，而它在 Manifest 里是 `maxSdkVersion=29` → 30+ 上该权限必然 denied，
>     别名"全部授予才算 granted"的语义被带崩。修：30–32 用只读别名 `storageRead`；33+ 直接
>     `unsupported`（`effectiveAlias` 返回 null）。
> 11. **Android 部分授权被误报**：12+ 只给"大致位置"时旧实现报 `prompt`（**会反复弹窗**）；
>     13+ 只给图片或只给视频时 `photos` 也报非 granted。修：新增模板扩展点 `REFINERS`
>     （`StateRefiner`），`location` / `photos` 在"部分授予"时返回 **`limited`**。
>
> ### secure-storage
> 12. **Android 线程泄漏**：`BiometricGate.prompt` 每次弹窗 `Executors.newSingleThreadExecutor()`
>     且从不 shutdown → 多次认证线程数持续增长。修：全类共用一个守护线程 `EXECUTOR`。
> 13. **Android 坏记录会抛到桥外**：`get()` 里 base64 解码 / 空 IV 在 `try` 之外，
>     `IllegalArgumentException` 可能直接崩。修：捕获 → `CORRUPTED_DATA`；空 iv/ct 也拒绝。
>
> ### 跨插件注意事项（写进了四份 README 的「与其他插件一起使用」）
> - **secure-storage × back-button**：认证弹窗期间返回键可能同时触发 `backButton` → 建议等待
>   Promise 时忽略 backButton；`androidx.biometric` 版本要全项目统一。
> - **permissions × keepalive**：Android 13+ 先申请 `notifications` 再 `start()`，否则通知不显示；
>   **permissions × native-files**：`storage` 只读，写公共目录用 native-files 的 all-files 权限。
> - **keepalive × foreground-state**：FGS 保的是进程，不是"App 在前台"；划掉后 JS 已死。
>   **keepalive × data-channel**：Android 需电池优化豁免，iOS 后台 socket 会被挂起。
>   通知 id 固定 **4301**（与其它通知可能互相覆盖）。
> - **live-update × 一切**：reload 会重建 JS 上下文 —— `data-channel` 的原生 server 还在但
>   端口/OTP 变量丢了（建议装前 `revokeAllOtps`）；各插件 `addListener` 全部失效需重注册；
>   `native-statusbar`/`webview-to-edge`/`fullscreen` 的原生状态保留；`set-force-dark` 会自动重注入；
>   **不要与 Ionic Appflow / Capgo 同时启用**（抢同一个 `serverBasePath`）。
>
> ### 版本 & 验证
> - 版本：permissions **0.3.0**、background-keepalive **0.3.0**、live-update **0.2.0**、
>   secure-storage **0.2.0**。
> - `build:plugins` / `audit:plugins` 通过；Android `assembleDebug` 编译通过。
> - 真机 autotest **ok:true**；`verify:android` **PASS**。
> - **真机定向验证**：`pm grant` 只给 COARSE、revoke FINE 后
>   `check(['location','locationCoarse','storage','photos'])` →
>   `location: limited`、`locationCoarse: granted`、`storage: granted`（API 29 走 READ+WRITE 别名）。
> - 设备已恢复为普通构建（`#/`，`version 1.0`，无 OTA）。

> ## 🆕 2026-11-24 22:40 文档答疑轮（live-update 语义 / 版本比较 / 通知渠道）
>
> 用户提了 4 个文档问题，**在回答过程中发现 2 个真 bug，一并修了**：
>
> 1. **live-update 的语义化版本比较有 bug**（README 原来写「`1.0.0 > 1.0.0-beta`」，但实现是反的）。
>    原实现按 `.`/`-`/`+` 切段后，对「一侧段数少」的情况直接走字符串比较 → `1.2.0` vs `1.2.0-beta`
>    时 `""` < `"beta"`，于是**预发布版被当成更新版本**（正式版用户会被"升级"到 beta）。
>    新规则（Android `LiveUpdatePlugin.compareVersions` / iOS 同名方法，两端逻辑一致）：
>    - 数字段按数值比、字母段按字典序、同位置数字段 > 字母段；
>    - **缺段按 `0` 补** → `1.2 == 1.2.0`、`1.0.0 < 1.0.0.1`；
>    - 缺段 vs **字母段** → 缺段是正式版，更新 → `1.0.0 > 1.0.0-beta`（修复点）；
>    - 已知取舍（README 已写）：`1.0.0-1` 被当成补丁段（比 `1.0.0` 新）、区分大小写、别加 `v` 前缀。
>    **验证**：用 JBR 21 `javac` 把同一份算法抽出来跑 18 组用例，全部通过（含上面所有边界）。
> 2. **`configure({ allowDowngrade })` 之前只存不用**（`checkForUpdate` 从来没读它，
>    README 却承诺"允许降级"）。现在 `checkForUpdate` 读 `call.allowDowngrade`（可临时覆盖配置），
>    `true` 且远端更旧时视为可安装。**真机实测**（本地 dev server 故意发 `0.9.0`，当前 `1.0`）：
>    默认 → `available:false, reason:DOWNGRADE_BLOCKED`；`allowDowngrade:true` → `available:true`；
>    `force:true` → `available:true`。
>
> 文档补充（4 处，都在用户要求的位置）：
> - live-update：**查询参数表**（`appId`/`platform`/`channel`/`version` 的来源、示例、后端用法、
>   为什么不能放 token、灰度别靠客户端随机数）；
> - live-update：**`size` 单位 = bytes**，并顺带给 `bytes`（安装结果 / updates[] / downloadProgress）
>   都标了单位；强调 `size` 不参与校验（校验看 `sha256`）；
> - live-update：**「版本比较规则与示例」** 13 行对照表 + 3 条已知取舍；
>   同时把 `available` 判定（更新/相等但字符串不同/降级/空版本）写清楚；
> - keepalive：**「`channelId` 是什么」**（Android 通知渠道：用户可见的分组开关、同 id 复用、
>   换 id 会新建、重要性创建后 App 改不了、`channelName` 只用于展示、建议加 app 前缀）。
>
> ⚠️ 用户本轮手动往 4 个 README 里都加了「使用例(前端)」Vue 片段（约 275 行）。
> **改 README 前先 `git diff` 看用户改动，只做插入/局部替换，不要整篇重写。**
>
> 本轮验证：`build:plugins` / `audit:plugins` / `verify:ios` 通过；真机 autotest **ok:true**；
> 降级行为真机验证（见上）；设备已恢复为普通构建（`#/`，无 OTA）。

> ## 🆕 2026-11-24 21:15 插件打磨轮（权限模板化 / keepalive iOS 默认值 / 文档补全）
>
> **HEAD**：`138f5e7`（feat）→ 本轮结束时会再补一个 HANDOFF 提交。
> ⚠️ **用户手动改过三个 README，不要覆盖**：
> 1. `capacitor-live-update/README.md`：Android 一节里完整的 `network_security_config.xml` 代码块；
> 2. `capacitor-permissions/README.md`：映射表前一行「注: unsupported 即本平台不支持应用申请此权限」；
> 3. `capacitor-secure-storage/README.md`：`## 使用例` 整段 Vue 片段（约 100 行）。
> 改动 README 时请用「读取 → 增补」而不是整篇重写（本轮已保留）。
>
> ### 1. 权限插件 → 插件模板
>
> - **Android**：`PermissionsPlugin.java` 里的 4 个 switch（effectiveAlias / autoState /
>   permissionStringFor / getSupported）合并成一张 `DEFINITIONS` 表（`PermissionDef` +
>   `AliasResolver`）。加权限 = 表里加一行 + `@Permission` 注解（编译期，绕不开）+ Manifest。
> - **iOS**：`PermissionsPlugin.swift` 改成 `static let descriptors: [PermissionDescriptor]`，
>   `check/request` 都传 plugin 实例（避免闭包强引用 self）。加权限 = 一条 descriptor +
>   一对 `xxxState()/requestXxx()` 小方法。
> - **TS**：`PermissionId` 末尾加 `| (string & {})`，允许传自定义 id（未实现时返回 `unsupported`）。
> - **新增 `plugins/capacitor-permissions/TEMPLATE.md`**：逐文件职责、加/删/改名/细分状态的步骤、
>   验证方式、9 条坑与检查清单。README 顶部加了「这是插件模板」的提示与链接。
> - 行为保持不变：`check` 只读、`request` 串行（iOS）、`getSupported` 顺序 = 注册表顺序。
>
> ### 2. keepalive：iOS 默认改 backgroundTask + 新事件
>
> - iOS `mode: 'auto'` 现在**直接走 `backgroundTask`**（不再嗅探 `UIBackgroundModes: audio`），
>   `getCapabilities()` 里 `backgroundTask.recommended = true`、`audio.recommended = false`。
>   `audio`/`location` 必须**显式**指定。
> - **新增 `keepaliveExpired` 事件**（iOS `backgroundTask` 专用）：payload
>   `{ expiredAt, deliveredAt, deliveredAfterResume, mode, backgroundTimeRemaining, reason, note }`。
> - 实现：`expirationHandler` 里**尽力**立刻 `notifyListeners`，同时把 payload 缓存到
>   `pendingExpirationEvent`；`UIApplication.didBecomeActiveNotification` 时 `flushPendingExpiration()`
>   补发一次（`deliveredAfterResume:true`、`deliveredAt` 为真正送达时间）。另外在
>   `didEnterBackgroundNotification` 时重新 `beginBackgroundTask`（它的计时从进后台开始）。
> - **回答用户的疑问**：`expirationHandler` 里**可以**调 `notifyListeners`，但此刻 App 正在被冻结，
>   JS 通常**不会立即执行**；如果进程随后被系统直接终止，这段 JS 永远不执行。
>   所以做成「立即投递 + 缓存 + 回前台补发」，README「iOS 细节」里有专门一节解释。
>
> ### 3. 文档补全（四份 README）
>
> - **live-update README**（本轮重写，已保留用户改动）新增：
>   - `## API 详解`：10 个方法 + `syncUpdate()` 辅助函数的参数/返回字段表与错误码表；
>   - `## 安全设计：做了哪些措施、为什么、防什么`：18 条措施表（措施/为什么/防什么）、
>     「为什么签文件字节而不是 manifest」「为什么有签名还要 SHA-256」「密钥管理与轮换」
>     「这套设计不解决什么」「商店政策」；
>   - `## 应用端如何成功接收一次热更新（端到端时序）`：阶段 0~4、每阶段"你要保证什么"、
>     失败模式对照表、推荐自测顺序；
>   - `## 实测记录` 保留并更新；
>   - **附录 A/B**：`scripts/dev-ota-server.py` 与 `scripts/make-live-update-fixture.py`
>     的完整源码（带详细注释）。两个脚本本身的注释也补全了。
>     README 里的代码块与仓库文件**逐字一致**（用脚本比对过）。
> - **permissions README**：4 个 API 的完整字段表、`getSupported()` 的 `PermissionInfo` 字段、
>   状态含义 + 下一步建议、使用模式、平台差异、实测（新增真机授权弹窗实测）。
> - **secure-storage README**：8 个 API 的完整字段表（含 `title/reason/cancelText` 的平台差异）、
>   `## 数据存在哪里（排查用）`（SharedPreferences 名、Keystore 别名、Keychain service、
>   UserDefaults 索引、Web localStorage 前缀）、容量建议。
> - **keepalive README**：9 个 API/事件的完整字段表、`KeepaliveStatus` 全字段、
>   `KeepaliveExpiredEvent` 语义、`getCapabilities()` 结构、iOS 默认值变更说明。
>
> ### 本轮验证
>
> - `npm run build:plugins` / `audit:plugins`（18 插件 0 问题）/ `verify:ios` 全部通过；
> - 真机 `32e93a6d`（Android 10 / MIUI 12）：autotest **ok:true**
>   （permissions 注册表重构后 7 项状态正常、`getSupported()` 12 项/10 supported、
>   `request(notifications)` 在 API 29 直接 granted、keepalive 起停 + `keepaliveExpired` 监听器可注册/移除、
>   live-update 离线验签 4 文件）；
> - `npm run verify:android` → **PASS**；
> - iOS CI：push `138f5e7` 触发 run `45402057815`（**失败**：keepalive Swift 的
>   `NotificationCenter` 观察者闭包写成 `{ [weak self] in }`，Swift 报
>   "contextual type for closure argument list expects 1 argument, which cannot be implicitly ignored"
>   → 改成 `{ [weak self] _ in }`）；修复 push `aaafc7e` 后 run `45403046356` **全绿**
>   （Build / 模拟器 autotest 全 success，说明权限注册表重构与 keepalive 的 `override load()` 都能编译运行）。
>
> ### 注意 / 遗留
>
> - 本轮没有模拟器（`emulator-5554` 未启动），Android 只在真机验证；
> - `keepaliveExpired` 的**真实到期**只能在 iOS 真机/长时间后台触发，CI 只验证监听器注册与默认模式；
> - permissions 的 `request()` 弹窗路径依赖系统 UI，autotest 只 check；真机手动验证过（拒绝 → `prompt-with-rationale`）。

> ## 🆕 2026-11-22 15:10 新增 4 个插件（安全存储 / 后台保活 / 热更新 / 权限）
>
> **仓库**：HEAD `018c442`（已 push），`plugins/` 共 **18 个**插件。本轮新增四个：
>
> | 插件 | Android | iOS | Web |
> | --- | --- | --- | --- |
> | `capacitor-secure-storage` | ✅ 真机+模拟器 | ✅ CI | ✅（WebCrypto，非系统级） |
> | `capacitor-background-keepalive` | ✅ 真机+模拟器 | ✅ CI | ❌（返回 running:false 并说明） |
> | `capacitor-live-update` | ✅ 真机（含端到端 OTA） | ✅ CI | ❌（只能 check） |
> | `capacitor-permissions` | ✅ 真机+模拟器 | ✅ CI | ✅（Permissions API） |
>
> ### 各插件一句话总结
>
> - **secure-storage**：iOS Keychain（`kSecClassGenericPassword` + 可选
>   `SecAccessControl(.biometryCurrentSet)`）/ Android AndroidKeyStore AES-256-GCM（密文进
>   SharedPreferences）/ Web WebCrypto AES-GCM（不可导出 CryptoKey 存 IndexedDB）。
>   `requireBiometric: true` 的条目：iOS 读取时系统自动弹 Face ID，Android 用
>   `androidx.biometric` + `CryptoObject`（写入与读取都弹）。错误码区分
>   `BIOMETRY_NOT_ENROLLED` / `BIOMETRY_KEY_INVALIDATED`（换指纹后旧密文永久失效）/
>   `VAULT_INVALIDATED`（备份恢复导致密钥不匹配）/ `USER_CANCELED`。
> - **background-keepalive**：Android 前台服务 + 常驻通知（`specialUse` 默认，可选
>   `mediaPlayback`/`dataSync`；处理 Android 14+ 类型声明、15+ `onTimeout` 6 小时限制、
>   `FOREGROUND_SERVICE_IMMEDIATE`、电池优化豁免、`keepScreenOn`）。
>   iOS **没有**等价能力，提供 `audio`（静音循环，App Store 2.5.4 拒审风险）/ `location`
>   （需要 UIBackgroundModes + Always 权限）/ `backgroundTask`（`beginBackgroundTask` 续期，
>   约 30s）三种尽力模式，`auto` 会在没有 audio 背景模式时退化为 `backgroundTask`。
> - **live-update**：`latest.json` → 下载 zip → **SHA-256 + ECDSA P-256（CryptoKit /
>   `SHA256withECDSA`）验签** → 解压到 staging → rename（原子）→ 写 Capacitor 自己的
>   `serverBasePath`（Android `CapWebViewSettings` prefs / iOS
>   `KeyValueStore["serverBasePath"]`）→ reload。**先 resolve 再 reload**（否则 promise 收不到）。
>   启动自愈：`pending` 未 `notifyAppReady()` 时每次冷启动 +1，到 2 次自动回滚；原生
>   versionCode/CFBundleVersion 变化时丢弃 OTA。iOS 自带 `ZipArchive.swift`（解析中央目录 +
>   `Compression` 框架 raw deflate + CRC32 校验 + 防 zip-slip，**零第三方依赖**）。
> - **permissions**：16 个统一 id（camera/microphone/location/locationCoarse/notifications/
>   photos/storage/contacts/calendar/reminders/bluetooth/motion/activityRecognition/
>   bodySensors/tracking/speech）。Android 用 Capacitor `@Permission` 别名 +
>   `requestPermissionForAliases`；iOS 逐框架映射 + 串行请求（iOS 一次只能弹一个）。
>   `check()` 绝不弹窗，autotest 只 check 不 request（避免 CI 被弹窗卡住）。
>
> ### 本轮踩到/修掉的新坑（重要）
>
> 1. **插件 Manifest 里的 `<service android:name=".XxxService">` 会被解析成宿主包名**
>    （`com.myapp.testionic.XxxService`）→ 运行时 `Unable to start service ... not found`，
>    必须写**全限定类名** `com.testionic.backgroundkeepalive.KeepaliveService`。
> 2. **平台 `android.hardware.biometrics.BiometricPrompt` 的构造器是包级私有、且没有
>    `PromptInfo`** → 用 `androidx.biometric:biometric:1.1.0`（自带依赖，需网络下载）。
> 3. **`JSObject.put(key, null)` 会删除这个 key**（org.json 语义），要 JS 拿到 `null`
>    必须 `put(key, JSONObject.NULL)`。
> 4. **iOS `CNAuthorizationStatus.limited` 是 iOS 18 才有的枚举** → 低版本 SDK 编译报
>    "only available in iOS 18"，用 `rawValue` 比较（EventKit 同理）。
> 5. **iOS 持久化 `serverBasePath` 只取路径最后一段**，去
>    `Library/NoCloud/ionic_built_snapshots/<最后一段>` 找资源 → bundle 必须装在这个目录下。
> 6. **`addListener` 的返回类型**别写成 `Promise<Handle> & Handle`，Web 实现会类型不匹配；
>    统一 `Promise<PluginListenerHandle>`。
> 7. **`capacitor-my-plugin` 的 Android 返回值与 autotest 断言不一致**（"HelloCIfrom
>    AndroidPlugin~" vs "Hello CI from AndroidPlugin!"）——之前只有 iOS 跑过 autotest 所以没暴露，
>    本轮修掉。
> 8. **`scripts/audit-plugins.mjs` 的 TS 方法计数**原来要求签名写在同一行，跨行签名（参数或
>    返回值为对象）会漏数 → 改为按行首 `name(` 解析（与 verify-ios.mjs 一致）。
> 9. 模拟器 API 36 上 `uiautomator` / systemui 偶发 ANR（软件渲染），权限弹窗自动化建议在真机做。
>
> ### 验证矩阵（本轮实测）
>
> - **真机 Redmi K30S（Android 10 / MIUI 12 / API 29）**：
>   - `npm run android:deploy -- -Device 32e93a6d`（VITE_AUTOTEST=1）→ autotest `ok:true`
>     （secure-storage 写入读回、permissions 7 项状态、keepalive 前台服务起停、
>     live-update 离线验签 4 文件全过）；
>   - `npm run verify:android` → **PASS**；
>   - 热更新端到端（`scripts/dev-ota-server.py` + `adb reverse tcp:8899`）：
>     安装 51 文件/1.19MB → reload 后 `currentVersion 9.9.9`、`pending:true` →
>     `notifyAppReady` 清 pending → **冷启动直接进 9.9.9**（无闪屏）→ `rollback()` 回 1.0 →
>     再装一次不确认，**第 2 次冷启动自动回滚**并带 `note`；
>   - 权限真实弹窗：`check(camera)=prompt` → `request(camera)` 弹 MIUI 授权框 → 点"拒绝" →
>     返回 `prompt-with-rationale`。
> - **模拟器 Pixel_6（Android 16 / API 36）**：autotest `ok:true` + `verify:android` **PASS**
>   （notifications/photos 状态为 `prompt`，符合 13+ 才有该权限）。
> - **iOS**：`npm run verify:ios` 静态检查通过；**CI 全绿**
>   （run `44997416394`，commit `fa6a8f5`：Build local plugins / Build app for simulator /
>   模拟器 autotest 全部 success，即 4 个插件的 Swift 全部编译通过，且 iOS autotest
>   `ok:true` —— 包含 `verifyBundle` 的 deflate zip 解析 + CryptoKit 验签）。
>   - 第一次 push（`018c442` / run `44996891496`）在 Swift 编译阶段失败：
>     `LiveUpdatePlugin.swift` 里把 `private func currentVersion()` 当值用（`let current = currentVersion`），
>     报 "function produces expected type 'String'"；改成计算属性 `private var currentVersion` 后通过。
>     **CI 日志不需要 token**：`https://api.github.com/repos/<owner>/<repo>/check-runs/<jobId>/annotations`
>     可以直接拿到 `::error::` 注解（比抓 HTML 更省事，本轮就是这么定位的）。
>
> ### 本轮新增的开发工具
>
> - `scripts/make-live-update-fixture.py`：生成/复用 `.perf/fixture-key.pem`（P-256），
>   产出 `src/plugin-test-fixtures.js`（真实 deflate zip + sha256 + 签名，供三端
>   `verifyBundle` 自检）；`sign <zip>` 子命令可给任意 zip 签名。
> - `scripts/dev-ota-server.py`：本地热更新后端（`/latest.json` + `/bundle.zip`，自动
>   zip + 签名并打印公钥），配合 `adb reverse` 做端到端联调。
> - 测试页新增 4 张卡片 + 自动测试断言；`src/plugin-test-fixtures.js` 是它们的数据源。
>
> ### 尚未完成 / 下次可做
>
> - iOS **真机**未验证（无 Mac）：secure-storage 的 Face ID 门控、keepalive 的
>   `audio`/`location` 模式、live-update 的真实 OTA 都只在模拟器/静态检查层面验证过。
> - secure-storage 的生物识别**弹窗路径**没有进 autotest（真机会阻塞自动化），
>   只在真机上验证了"未录入时必须 reject"与 `isBiometryAvailable()`。真机上已录指纹
>   （`available:true`），手动点测试页的"写入（需生物识别）"可验证完整链路。
> - `background-keepalive` 的 `mediaPlayback`/`dataSync` 类型只做了声明与代码路径，
>   没有分别实测（默认 `specialUse` 已实测）。
> - Android 端热更新只实测了 `http://127.0.0.1`（adb reverse）；公网 HTTPS 未实测。

> ## 🧠 2026-11-22 13:59 收尾状态（本轮只补知识，没有改代码）
>
> **本轮没有修改任何插件代码，也没有重新 build/deploy。** 下面是把 2026-11-21~22 的问答
> 沉淀成"下次开新对话可直接用"的结论。结论基于本机 **Capacitor 8.6.0**；也对比了 npm 最新
> **8.6.2** 的对应二进制/HTTP 代码，关键结论未变。各插件版本在对应条目中注明。
>
> **仓库现状**：HEAD `3a2b005`（`docs: 插件指南补充 CLI 识别插件的两个隐蔽规则`）；
> 本轮开始前工作区干净，**本轮只修改了 `HANDOFF.md`（尚未提交）**；`plugins/` 下共
> **14 个插件**；`@capacitor/core|android|ios|cli` 均为 `8.6.0`。
>
> **新对话怎么接**：第一句让助手读 `HANDOFF.md`，然后直接说要做哪个插件/哪一步。
> 插件脚手架用 `plugins/capacitor-my-plugin`，规范看 `docs/capacitor-plugin-guide.md`，
> 不要再从零解释 Capacitor 基础。
>
> **用户背景/偏好**：Vue2/Web 前端，无原生开发经验；喜欢先看源码/代码级证据再下结论；
> 不需要额外文档时不要主动加；README 里用户手改过的段落要保留。
>
> ### 1. Browser / InAppBrowser / iframe
>
> - **`@capacitor/browser@8.0.5`**（Ionic 官方）：系统 in-app browser。
>   - iOS：`SFSafariViewController`；Android：Chrome Custom Tabs（`androidx.browser`，
>     无 Custom Tabs 时回退 Chrome / `ACTION_VIEW`）；Web：`window.open`。
>   - API：`open({url, toolbarColor, presentationStyle, width, height})`、`close()`、
>     `browserFinished`、`browserPageLoaded`；**没有** JS 注入 / 自定义 Header / DOM 访问。
>   - 共享系统浏览器 Cookie（Safari / Chrome），适合 OAuth/SSO/外部链接。
> - **`@capacitor/inappbrowser@4.1.0`**（OutSystems，repo `ionic-team/capacitor-os-inappbrowser`，
>   peer `>=8`）：三种模式：
>   - `openInWebView`：新建独立 WebView，可定制工具栏/URL/导航按钮/UA/自定义 Header；
>     Android API 28+ 默认独立进程 `:OSInAppBrowser` + 隔离存储（`isIsolated:false` 可关，
>     不建议关）；iOS 默认隔离；真正文件字节不过桥；
>   - `openInSystemBrowser`：SFSafariViewController / Custom Tabs；
>   - `openInExternalBrowser`：`ACTION_VIEW` / `UIApplication.open`，离开 App。
>   - 事件：`browserClosed`、`browserPageLoaded`、`browserPageNavigationCompleted`；
>     Android minSdk 26；无 Web 实现。
> - **为什么不用 iframe**：`X-Frame-Options` / CSP `frame-ancestors` 会直接拒绝；第三方 Cookie /
>   storage 分区导致登录态丢失；OAuth 规范（RFC 8252）与 Google 都拒绝嵌入式 WebView；
>   iframe 没有地址栏/下载/弹窗/权限/密码自动填充，且仍与主 WebView 同进程/同存储。
> - **选型**：普通链接/OAuth → `browser` 或 `inappbrowser.openInSystemBrowser`；
>   要可定制内嵌页面 → `inappbrowser.openInWebView`；离开 App → `inappbrowser.openInExternalBrowser`
>   或 `app-launcher.openUrl`；只有自己控制且明确允许 frame 的内容才用 iframe。
>
> ### 2. CapacitorCookies（文档 `/docs/apis/cookies`；不是 npm 包）
>
> - 是 `@capacitor/core` 内置插件，直接从 core 导入 `CapacitorCookies`。
> - 在 `native-bridge.js` 里 **patch `document.cookie` 的 getter/setter**，但**仅当**配置开启：
>   ```json
>   { "plugins": { "CapacitorCookies": { "enabled": true } } }
>   ```
>   默认 `false`，所以不配置时行为与浏览器原生一致。
> - **目的**：打通两套 Cookie 世界：
>   - WebView 的 Cookie（`document.cookie` / `WKWebsiteDataStore` / `android.webkit.CookieManager`）；
>   - 原生 HTTP 的 Cookie（iOS `HTTPCookieStorage.shared` + `URLSession`；Android
>     `java.net.CookieHandler` / `HttpURLConnection` / CapacitorHttp）。
> - **iOS**：`document.cookie` 的读写通过 `prompt(JSON)` 同步桥到原生
>   `CapacitorCookieManager`：写 `HTTPCookieStorage` + `syncCookiesToWebView()` 到
>   `WKHTTPCookieStore`；`CapacitorWKCookieObserver` 再把 WebView 的 cookie 反向同步回
>   `HTTPCookieStorage`。get 会过滤 `isHTTPOnly`。
> - **Android**：setter 走 `@JavascriptInterface CapacitorCookiesAndroidInterface.setCookie` →
>   `CapacitorCookieManager`（继承 `java.net.CookieManager`，内部用
>   `android.webkit.CookieManager`）；`CookieHandler.setDefault(...)` 让 Java HTTP 共享；
>   getter 保留原始 WebView `document.cookie`（避免暴露 HttpOnly）。
> - **效果**：JS 写的登录 Cookie 能被原生 HTTP 带上；原生 `Set-Cookie` 也能被 JS 看到；
>   `CapacitorCookies.*` API 与 `document.cookie` 一致。
> - **坑**：iOS 用同步 `prompt` 桥，频繁读写会阻塞；只 patch 主文档（iframe 不管）；
>   HttpOnly 仍对 JS 不可见；解析是简化版；不会和系统 Safari/Chrome 共享。
>
> ### 3. CapacitorHttp（core 内置；文档 `/docs/apis/http`）
>
> - 默认关闭；开启后 **替换 `window.fetch` 和 `window.XMLHttpRequest`**（不是网络层抓包）：
>   ```json
>   { "plugins": { "CapacitorHttp": { "enabled": true } } }
>   ```
> - **只接管**通过这两个 API 发出的 http(s) 请求；`<img>`、`<script>`、`<link>`、CSS、iframe、
>   WebSocket、EventSource、Service Worker 内的 fetch、`sendBeacon`、`<form>` 提交都不管。
> - 路径分流：
>   - **GET/HEAD/OPTIONS/TRACE**：URL 改写成
>     `https://localhost/_capacitor_http_interceptor_?u=<真实URL>`，WebView 发出后由原生
>     `shouldInterceptRequest` / `URLSchemeTask` 拦截，再用平台 HTTP 请求；
>     Android 用 `WebResourceResponse(..., InputStream)` **流式**；iOS 用
>     `URLSession.dataTask` 收完整 `Data` 再回传（**全量缓冲**）。
>   - **POST/PUT/PATCH/DELETE**：直接 `nativePromise('CapacitorHttp','request', ...)`，
>     请求/响应都过桥、全量缓冲，再在 JS 构造 `Response`。
> - **大体积/二进制的实际限制**（8.6.0 与 8.6.2 均存在）：
>   - `convertBody` 对 `Uint8Array`/`ReadableStream` 用 `new TextDecoder().decode(...)`，
>     二进制会被 UTF-8 破坏；`Blob`/`ArrayBuffer` 没有专门分支，可能变成 `[object Blob]`/
>     `[object ArrayBuffer]`；**只有 `File` 走 base64**，相对可靠；
>   - 原生默认 `responseType = text`：非 JSON 二进制响应会按 UTF-8 解码，`response.arrayBuffer()`
>     拿到的不是原始字节；`responseType: 'arraybuffer'/'blob'` 返回的是 **base64 字符串**，
>     需自己解码；
>   - 大响应全量缓冲（iOS GET 也是整包进内存）；`AbortController`/进度事件不可靠；
>     `statusText`/`type`/`redirected` 等语义与浏览器不同；
>   - 需要 `CapacitorCookies.enabled` 才能让原生请求共享 WebView 登录态。
> - **实用价值**：适合 JSON/text 的**跨域 API**（服务器没配 CORS）、需要共享 Cookie、
>   设置 `User-Agent` 等受限 Header 的场景；**不是大文件/流式/二进制通道**。
>   同源或已正确配置 CORS 时直接用原生 `fetch` 更好。
>
> ### 4. `@capacitor/file-transfer@2.0.6`（原生文件上传/下载）
>
> - 真正原生执行：Android 用 `ionfiletransfer-android`，iOS 用 `ion-ios-filetransfer`
>   （原生 HTTP + 文件流读写，iOS 是 `URLSession` 下载/上传 task + delegate 进度）。
>   **文件字节不过 JS Bridge**，只传 URL/路径/Header/进度/结果。
> - API：
>   ```ts
>   const { uri } = await Filesystem.getUri({ directory: Directory.Data, path: 'a.pdf' });
>   await FileTransfer.downloadFile({ url, path: uri, headers, progress: true });
>   FileTransfer.addListener('progress', p => { /* p.bytes, p.contentLength, p.lengthComputable */ });
>
>   const r = await FileTransfer.uploadFile({
>     url, path: uri, chunkedMode: true, mimeType: 'image/png', fileKey: 'file',
>     headers, progress: true,
>   });
>   // r: bytesSent, responseCode(string), response, headers
>   ```
> - 支持：超时 `readTimeout`/`connectTimeout`（默认 60s）、`disableRedirects`、
>   `shouldEncodeUrlParams`；上传默认 `multipart/form-data`（要原始流需显式设 `Content-Type`）。
> - 坑：不负责创建目录；**没有暴露断点续传 API**；**不是后台下载器**（无 Android
>   DownloadManager / iOS background URLSession 保证）；iOS 要扩展名；Android 公共目录仍受
>   Scoped Storage 限制；
>   Web 端是 `fetch + Blob`（内存实现，不是原生）。
> - 选型：**API 请求用 CapacitorHttp，文件传输用 FileTransfer**。
>
> ### 5. `@capacitor/file-viewer@2.0.4`
>
> - 仅 Android/iOS，无 Web。
> - **Android**：本地文件走 `FileProvider`（authority `<packageName>.opener.provider`）+
>   `Intent.ACTION_VIEW`（`FLAG_GRANT_READ_URI_PERMISSION`）；MIME 由扩展名推断。
>   - 多个 App 且无默认 → 系统弹"打开方式"；有默认 → 直接打开；**插件不强制 `createChooser`**；
>   - `openDocumentFromUrl` 在 Android 只是 `ACTION_VIEW` 这个 URL（通常打开浏览器），**不会下载预览**。
> - **iOS**：`UIDocumentInteractionController.presentPreview(...)` → **App 内 Quick Look 预览**，
>   不是"Open in..."选择器；用户可点分享按钮再用其他 App 打开。
> - **Quick Look** 是系统 `QuickLook.framework`；官方常见支持：iWork、Office、RTF、PDF、图片、
>   符合 `public.text` 的文本、CSV、USDZ；Live Photos/音视频也支持（插件媒体预览另用
>   `AVPlayerViewController`）。支持列表可能随 iOS 版本变化，第三方可用 Quick Look Extension 扩展。
>   - `.txt`：✅ 文本预览（UTF-8 最稳）；
>   - `.html`：UTI `public.html` conforms to `public.text`，会进文本类预览，但**渲染成网页不可靠**；
>     要渲染网页用 `WKWebView`/`SFSafariViewController`；
>   - `.zip`：UTI `public.zip-archive` conforms to `public.data`/`public.archive`，**不在 Quick Look
>     常见支持列表**，通常无法预览；需第三方解压 App 或自己解压。
> - **`openDocumentFromLocalPath` vs `openDocumentFromResources`**：
>   - Local：设备文件系统**绝对路径**（可带 `file://`），文件必须存在；
>   - Resources：App 资源相对路径；Android 从 **`assets/`** 读并复制到 `externalCacheDir` 再打开；
>     iOS 用 `Bundle.main.path(forResource:ofType:inDirectory:)`；Capacitor 内置 web 资源通常写
>     `public/docs/help.pdf`；iOS 要求有扩展名。
> - **`openDocumentFromUrl` 不支持 data URL**：Android/iOS 校验正则都只接受 `http[s]://`。
>   WebView 生成的 `data:` URL 要先落成带扩展名的临时文件（`Filesystem.writeFile`，
>   base64 用对应 encoding），再 `openDocumentFromLocalPath`。
>
> ### 6. WebView assets 在 Android / iOS 的哪里
>
> - **不会解压到可写存储**。
> - **Android**：`cap sync` 把 `dist/` 复制到 `android/app/src/main/assets/public/`，Gradle 打包进
>   APK；运行时用 `AssetManager` 从 APK 读（`getAssets().open("public/index.html")`、
>   `getAssets().list("public")`），不是普通文件路径，只读。查看 APK：
>   `adb pull .../base.apk` → `unzip -l base.apk | grep assets/public`。
> - **iOS**：`cap sync` 复制到 `ios/App/App/public/`，打包进 `.app` bundle；用
>   `Bundle.main.path(forResource:ofType:inDirectory:"public")` / `Bundle.main.url(...)` 读，只读。
> - JS 侧直接相对路径 `fetch('/index.html')` 即可（WebView 拦截器/AssetHandler 提供）。
> - `FileViewer.openDocumentFromResources({ path: 'public/...' })` 的根就是 assets/bundle 根。
> - 要修改/导出：先用原生 API 复制到 cache/files/documents；assets 本身不可写。
>
> ### 7. 热更新（web 资源 OTA）
>
> - **assets 只读不代表不能热更新**：Capacitor 内置 `WebView` 插件可把 WebView 的 base path
>   指向可写目录：
>   ```ts
>   import { WebView } from '@capacitor/core';
>
>   await WebView.setServerBasePath({ path: '/data/.../files/updates/1.2.3' });
>   await WebView.persistServerBasePath(); // 下次启动仍生效
>   const { path } = await WebView.getServerBasePath();
>   await WebView.setServerAssetPath({ path: 'public' }); // 指回内置 assets/bundle
>   ```
>   - 路径是**文件系统绝对路径**，不是 `file://` URI；目录里要有 `index.html`；
>   - Android `Bridge.setServerBasePath` 会 `localServer.hostFiles(path)` 并 reload；
>   - iOS 会更新 `WebViewAssetHandler` 的 asset path 并 reload；
>   - origin 不变（`https://localhost` / `capacitor://localhost`），localStorage/IndexedDB 不丢。
> - **持久化路径**：Android 写 `CapWebViewSettings` SharedPreferences；iOS 写
>   `KeyValueStore["serverBasePath"]`，重启后按
>   `Library/NoCloud/ionic_built_snapshots/<最后一段路径>` 解析（Ionic Live Updates 约定）。
> - **能更新**：HTML/JS/CSS/图片；**不能更新**：Java/Kotlin/Swift 原生代码、插件、权限、
>   大部分 native 配置。新 JS 必须兼容已安装的旧原生二进制。
> - 商店政策：Apple 允许解释型代码更新但不得改变 App 主要目的/绕过审核；Google Play 不允许
>   下载 DEX/native 代码。不要用它绕审核。
> - 生产建议：Capgo（`@capgo/capacitor-updater`）、Ionic Appflow Live Updates，或自己做
>   "HTTPS 下载 zip → 校验哈希/签名 → 解压到可写目录 → setServerBasePath → persist → reload"，
>   并保留旧版本回滚。
>
> ### 8. `@capacitor/geolocation@8.2.5` 的 `Position` 单位
>
> | 字段 | 单位 |
> |---|---|
> | `timestamp` | **毫秒（Unix epoch，UTC）**（Android `Location.getTime()`；iOS `Date*1000`） |
> | `coords.latitude` / `longitude` | **十进制度（WGS-84）** |
> | `coords.accuracy` | **米**（水平精度） |
> | `coords.altitudeAccuracy` | **米**（垂直精度；Android 8.0+ / iOS 全版本，否则 null） |
> | `coords.altitude` | **米**（Android WGS-84 椭球面以上；iOS 海平面以上） |
> | `coords.speed` | **米/秒**（iOS 可能 -1、Android 可能 0 表示未知，判断 `>= 0`） |
> | `coords.heading` | **度**（0–360，优先 trueHeading → magneticHeading → course） |
> | `coords.magneticHeading` / `trueHeading` / `headingAccuracy` | **度**（仅 `watchPosition`） |
> | `coords.course` | **度**（相对真北的行进方向；仅 `watchPosition`） |
>
> ### 9. `@capacitor/app-launcher@8.0.1` 的 `openUrl`
>
> - **不限制协议**：任何系统有处理者的 URL 都能打开，包括 `http/https`、`mailto:`、`sms:`、
>   `tel:`、`geo:`、`market://`、`whatsapp://`、`tg://`、自定义 scheme 等。
> - Android：`Intent.ACTION_VIEW` + `Uri.parse(url)` → `startActivity`；失败时还会把 `url`
>   当包名 `getLaunchIntentForPackage(url)` 尝试启动。iOS：`UIApplication.shared.open(url)`。
> - `mailto` / `sms` / `tel` **可以**，前提是设备有对应 App：
>   - `mailto:a@x.com?subject=...&body=...`（参数要 URL 编码）；
>   - `sms:+86138...?body=...`（iOS 新版本对预填 body 有限制）；
>   - `tel:+86138...`（RFC 3966，不要空格；iPad/模拟器可能没有电话 App）。
> - 返回 `{ completed: boolean }` **只表示系统成功接收 Intent/URL**，不代表用户真的发信/通话。
> - 没有处理者时通常 resolve `completed:false`（不是 reject）；`url` 缺失才 reject。
> - 如果先调 `canOpenUrl`：Android 11+ 需 `<queries>` 声明 scheme（否则误报 false）；
>   iOS 自定义 scheme 需 `LSApplicationQueriesSchemes`。`openUrl` 本身不需要这些白名单。
>
> ### 10. 原生代码里的"编译期宏"
>
> - **Capacitor 不提供统一宏系统**；原生代码由 Gradle / Xcode 编译，用各自构建系统。
> - **Android（Java/Kotlin 没有预处理器宏）**：
>   - `buildConfigField`（AGP 8 要先 `buildFeatures { buildConfig true }`）：
>     ```gradle
>     buildTypes {
>       debug   { buildConfigField "String", "API_BASE_URL", "\"https://dev...\"" }
>       release { buildConfigField "String", "API_BASE_URL", "\"https://api...\"" }
>     }
>     ```
>     生成 `BuildConfig.API_BASE_URL`（`static final` 常量，使用处可内联）。
>   - 要保证"源码里也没有 if"：用变体源码集
>     `android/src/debug/java/.../AppEnvironment.java` 与 `src/release/...`，各放一份
>     `public static final String API_BASE_URL = "...";`（Kotlin 用 `const val`）；每个变体只编译一个。
>   - `BuildConfig.DEBUG` 在新 AGP 不一定是编译期常量；不要依赖它做严格死代码消除。
> - **iOS（Swift/ObjC 有真正条件编译）**：
>   - `#if DEBUG ... #else ... #endif`；`DEBUG` 由 Xcode Debug 的
>     `Active Compilation Conditions` / `GCC_PREPROCESSOR_DEFINITIONS` 提供；
>   - 自定义 `STAGING`/`PRODUCTION` 加到对应 configuration 的 Active Compilation Conditions；
>     Xcode 默认不定义 `RELEASE`，用 `#if !DEBUG` 或手动加；
>   - Swift 的 `#if` 只能判断编译标志/平台，不能比较字符串；任意值（CI 环境）用 Run Script
>     生成 `AppEnvironment.swift`，或 `Package.swift` 的
>     `swiftSettings: [.define("DEBUG", .when(configuration: .debug))]`；
>   - ObjC 可直接 `#if DEBUG` + `#define API_BASE_URL @"..."`。
> - 编译期常量会进 APK/IPA，**不要放 secret**。
>
> ### 11. 本轮涉及的官方文档
>
> - Browser：<https://capacitorjs.com/docs/apis/browser>
> - InAppBrowser：<https://capacitorjs.com/docs/apis/inappbrowser>
> - Cookies：<https://capacitorjs.com/docs/apis/cookies>
> - HTTP：<https://capacitorjs.com/docs/apis/http>
> - FileTransfer：<https://capacitorjs.com/docs/apis/file-transfer>
> - FileViewer：<https://capacitorjs.com/docs/apis/file-viewer>
> - Geolocation：<https://capacitorjs.com/docs/apis/geolocation>
> - AppLauncher：<https://capacitorjs.com/docs/apis/app-launcher>
>
> ### 12. 下一步 / 待办
>
> - **当前没有未完成的代码任务**；用户准备开始做新插件，但尚未指定具体插件。
> - 新插件建议流程：
>   1. 复制 `plugins/capacitor-my-plugin` 为 `plugins/capacitor-xxx`，改 package name、
>      `@CapacitorPlugin(name=...)`、Android 包名/类名、iOS `jsName`/SPM product/target；
>   2. 写 `src/definitions.ts` + `index.ts` + Web fallback；Android/iOS 实现；
>   3. `npm run build:plugins` → `npm run audit:plugins`；
>   4. 在 `src/views/PluginTestView.vue` 加卡片/autotest；`npx cap sync`；
>   5. Android 真机/模拟器 + iOS CI（`npm run verify:ios`）；
>   6. 补 README（API 字段详解）+ INTRO，更新 `plugins/README.md` 与 HANDOFF。
> - 常用命令：`npm run build:plugins`、`npm run audit:plugins`、`npm run android:sync`、
>   `npm run android:deploy`、`npm run verify:android`、`npm run verify:ios`。
> - 环境/JDK/设备/CI 细节仍见下方 2026-11-14、2026-11-10、2026-11-08 的历史块；
>   本机 JDK 21 路径 `C:\Program Files\Android\Android Studio\jbr`。
> - 本轮只改了 `HANDOFF.md`，没有新增/修改插件。

> ## ⏸ 2026-11-14 22:00 收尾状态（删除 boot-autostart + 真机验证返回键）
>
> - **已删除 `capacitor-boot-autostart`**（用户决定：与期望差距大、需求不常见）；根依赖、Android
>   settings/build.gradle、iOS SPM、测试页卡片/autotest、plugins/README 全部移除，现共 **13 个插件**。
> - **真机（Redmi K30S / Android 10）验证 `capacitor-back-button`**：
>   ① `enable()` + 路由模式：`#/about` 按返回 → `#/`（事件 1 次、payload `canGoBack:true`、App 存活）；
>   ② 首页 `minimizeApp()` 模式：按返回 → 回到桌面、进程存活；
>   ③ `disable()` 后按返回 → Activity 退出回桌面。
> - 真机首次 autotest 在 data-channel 处偶发失败（1MB 上传/WS 回显疑似超 8s 超时），**重跑 `ok:true`**；
>   后续可考虑放宽 autotest 的 fetch/WS 超时，避免旧机型偶发。
> - iOS 侧滑手势的真实手感仍需 iOS 真机确认（CI 已编译通过）。
>
> ## ⏸ 2026-11-13 00:00 收尾状态（新增两个插件）
>
> **新增插件：`capacitor-back-button`（保留）；`capacitor-boot-autostart` 已按用户要求删除（2026-11-14，与期望差距大、需求不常见）。**
>
> ### capacitor-back-button（返回键拦截 / PopScope 等价）
> - API：`enable/disable/isEnabled`、`canGoBack/goBack`、`exitApp`、`minimizeApp`、
>   `addListener('backButton')`；默认**不拦截**。
> - Android：`OnBackPressedCallback` 注册在 Activity 的 dispatcher 上；enable 后返回键只派发事件。
> - iOS：无硬件返回键，`enable/disable` 仅记录状态；`canGoBack/goBack` 用 WKWebView 历史；
>   `exitApp` reject（Apple 不允许主动退出）。
> - Web：`history.back()` 模拟。
> - **实测（Android 16 模拟器）**：enable 后连按返回键 2 次 → 事件计数 2、URL 不变、Activity 不退出；
>   disable 后按返回键 → Activity 退出回桌面 ✅。
> - 用法：`await BackButton.enable()` + 监听里 `router.back()` 或 `minimizeApp()`。
>
> ### ~~capacitor-boot-autostart（开机自启，Android only）~~ —— **已删除**（结论保留供以后参考）
> - **结论**：Android 可以做到"开机保活"（`BOOT_COMPLETED` → `specialUse` 前台服务），
>   **不能**做到"开机自动弹界面"（Android 10+ 禁止后台启动 Activity）；**iOS 完全不可能**
>   （无开机广播/无公开 API），插件在 iOS 返回 `supported:false`。
> - API：`getStatus/enable/disable`、`requestNotificationPermission`、
>   `requestIgnoreBatteryOptimizations`、`openAppSettings/openAutostartSettings`。
> - Manifest 会自动合并：`RECEIVE_BOOT_COMPLETED`、`FOREGROUND_SERVICE(_SPECIAL_USE)`、
>   `POST_NOTIFICATIONS`、`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` + `BootReceiver` + `BootService`。
> - **实测（Android 16 模拟器，adb reboot）**：开机日志
>   `BOOT_COMPLETED` → `Start proc ... for broadcast {BootReceiver}` →
>   `Background started FGS: Allowed ... code:BOOT_COMPLETED`；重启后进程存活、
>   `types=0x40000000`、通知 id 1001 ✅。系统广播排队约 **50 秒**后才送达（正常）。
> - 限制：强行停止后收不到 BOOT_COMPLETED（stopped state）；MIUI 等需手动允许自启动；
>   Android 13+ 需要通知权限；Play 对 `specialUse`/电池优化白名单有政策要求。
>
> ### 其它
> - 测试页新增两张卡片：`BackButton`、`BootAutostart`；autotest 覆盖两者（Android 上
>   boot 断言 `serviceRunning true→false`；iOS 断言 `supported:false`）。
> - `npx cap sync ios` 已执行，iOS SPM 已包含两个新包；`npm run verify:ios` 通过。
> - **iOS CI 已通过**：`8f98c03`（back-button 0.2.0 含侧滑返回）run `43548899833` 全绿
>   （Build local plugins / Resolve Swift packages / Build app for simulator / 模拟器 autotest 全部 success）。
>   iOS 侧滑手势的"手感"仍需真机确认（autotest 无法模拟边缘滑动）。
> - **测试只用了模拟器（`emulator-5554`），没有重启真机**；真机 `32e93a6d` 仍在连接但未改动。
> - 新增插件同样需要在别的项目里按 `npm install file:` + `npx cap sync` 使用；
>   `back-button` 无宿主配置；`boot-autostart` 的权限/组件由 Manifest 自动合并。
> ## ⏸ 2026-11-10 17:40 收尾状态（历史记录）
>
> **今天做的事：Live Reload（真机热更新）方案落地 + data-channel 0.1.2 的 `debug` 支持。**
>
> **Live Reload 用法（不写配置，纯命令行）**：
> - Android（推荐 adb reverse，不用同 Wi-Fi、不用改 network_security_config）：
>   ```bash
>   npm run dev -- --host 127.0.0.1 --port 5173          # Vite 3 在 Windows 默认只绑 ::1，必须显式 IPv4
>   adb reverse tcp:5173 tcp:5173                         # 切 USB 模式/拔插后会丢
>   npx cap run android -l --host localhost --port 5173 --forwardPorts 5173:5173
>   ```
> - iOS：`npx cap run ios -l --external --host <LAN IP> --port 5173`（需 Mac；Info.plist 已有
>   `NSAllowsLocalNetworking`；iOS 14+ 要允许"本地网络"）。
> - `cap run -l` 只把 `server.url` 写进平台目录临时配置（`android/app/src/main/assets/capacitor.config.json`），
>   正常退出还原；**被 kill 会残留**，恢复用 `npx cap copy android`。
> - **实测通过**（真机 K30S）：`location.origin = http://localhost:5173`；改 `<h2>` 文本 HMR 即时生效/还原；
>   `cap run` 会跑 gradle，需要 **JDK 21**（JAVA_HOME 指向 AS 的 JBR）。
>
> **data-channel 0.1.2（`debug` 参数）**：
> - `startHttp({ debug: true })` / `startWebSocket({ debug: true })`：从当前 WebView URL 推导 origin
>   （如 `http://localhost:5173`）并加入 Origin 白名单；生产不要传。
> - 实现：Android `DataChannelServer`/`DataChannelWsServer` 增加 `extraAllowedOrigins`；
>   iOS 新增 `DataChannelOrigins.swift`（线程安全）+ 两个 server 改用它；TS 类型已加 `debug`。
> - **实测**：HTTP `debug:true` → `/health` 200；`debug:false` → `Failed to fetch`（丢弃）；
>   WS `debug:true` + `otp.` 子协议 → onopen；`debug:false` → onerror。
> - 注意：WS 必须带 **OTP 子协议**（`new WebSocket(url, ['otp.' + otp])`），只加 `?otp=` 不算（`extractOtp`
>   也支持 query，但项目里统一用子协议）。
>
> **已知坑**：
> - Live Reload 下 `Capacitor.convertFileSrc()` 不可用（`_capacitor_file_` 请求会打到 Vite → 404）。
> - 切换 USB 模式会丢 `adb reverse`，HMR WebSocket 也会断；重新 reverse 后刷新页面即可。
> - 其它插件（statusbar/fullscreen/rotation/keyboard/system-info/basics/foreground-state/force-dark/
>   webview-to-edge/native-files/cpp-bridge）不依赖 origin，**Live Reload 下无需改动**。
>
> **下一步**：验证 data-channel 0.1.2 的 iOS CI（push 后自动跑）；以后需要热更新时按上面的命令做即可。
> ## ⏸ 2026-11-08 23:15 收尾状态（历史记录）
>
> **仓库已重建（重要）**：旧的 `cinic <cinic@users.noreply.github.com>` 作者身份会让 GitHub 把
> 真实用户 `cinic` 算成协作者，因此已删除旧库/旧历史重来：
> - 新仓库：`Cinichengbuweikong/tmp_testionic`，**单提交** `756610f`「初始提交：12 个插件 + 验证 App」；
> - 作者：`Cinichengbuweikong <Cinichengbuweikong@users.noreply.github.com>`（仓库级 git config 已设好）；
> - 贡献者列表现在只有本人；新库第一次 iOS CI **success**；
> - 旧 `.git`（98 个提交）备份在 `D:\projs\testionic-old-git-backup.zip`（确认不要可删）；
> - 本地设备/模拟器均已部署过、`main` 跟踪 `origin/main`。
>
> **插件已清理为纯源码**：`plugins/` 从 288MB 降到 **0.9MB / 197 文件**（删了 node_modules、dist、
> android/build、.cxx、.gradle）。以后在这个仓库构建前先跑 `npm run build:plugins`（或直接
> `npm run android:deploy`，它第一步就是它）。12/12 已用"干净副本"验证过能 `npm install && npm run build`。
>
> **新增** `npm run audit:plugins`（`scripts/audit-plugins.mjs`）：检查 jsName 三端一致性、方法数、
> 包字段、陈旧引用。当前输出「未发现结构性问题」（`addListener`/`removeAllListeners` 已排除，
> 它们不需要原生 `@PluginMethod`）。
>
> **环境坑（已确认）**：本机默认 `JAVA_HOME` 是 **JDK 17**，而项目 `compileOptions = VERSION_21`
> （app 与所有插件模块）→ 终端里 `gradlew installDebug` 会因 `invalid source release: 21` 失败；
> Android Studio 用自带 **JBR 21**（`C:\Program Files\Android\Android Studio\jbr`）所以能跑。
> `scripts/deploy-android.ps1` 已显式设置该 JAVA_HOME。查看 Gradle 实际用哪个 JDK：
> `cd android; .\gradlew.bat --version` 的 `Launcher JVM / Daemon JVM` 两行。
>
> **明天第一件事：Live Reload（热更新）实验**（用户想做，方案已调研完，未实施）：
> - 方式 A：`npx cap run android -l --host localhost --port 5173`（CLI 只改平台 assets 里的 config、退出还原）；
>   配合 `adb reverse tcp:5173 tcp:5173` 最稳（不用同 Wi-Fi、不用改 network_security_config）；
>   方式 B：根 `capacitor.config.json` 加 `server.url` + `cleartext: true`（**上线前必须删**）。
> - **4 个坑**：① Vite 默认只监听 127.0.0.1，要 `--host` 或 `adb reverse`；
>   ② **data-channel 的 Origin 白名单**（`capacitor://localhost`/`https://localhost`/`http://localhost`/
>   `ionic://localhost`）不认识 `http://localhost:5173`（带端口）→ 会**静默断开**，dev 时要加；
>   ③ `Capacitor.convertFileSrc()` 在 live reload 下失效（`_capacitor_file_` 由原生本地服务提供，
>   请求会打到 Vite → 404）；④ iOS 需要 Mac（无 Mac 只能 CI，CI 连不到你的 dev server）。
> - 可选交付：`scripts/dev-live.ps1`（自动 adb reverse + 起 vite + cap run + 退出还原配置）。
>
> **可选清理**：`.perf/`（7.1MB 基准脚本/截图，已 gitignore）；`D:\projs\testionic-old-git-backup.zip`。
>
> **待办/暂缓**（更早列的）：native-files 权限 API 已并入（已完成）；`capacitor-cpp-bridge` 已完成；
> 更早的「要不要给 Android 加 CI job」用户决定**不加**（本地真机+模拟器足够）。

> ## ⏸ 2026-11-07 23:30 收尾状态（历史记录）
>
> **已推送且本地与 origin 同步**（`HEAD == origin/main == b05d3dc`）：
> - data-channel 6 轮加固（职责收敛 → OTP + 双 server → 逐条 OTP + 协议 → 批量 OTP →
>   性能基准 + 安全讨论 → 可续传上传 + 结构化错误），真机/模拟器/iOS CI 全绿；
> - `capacitor-app-state` → **`capacitor-foreground-state`** 改名（包名/目录/jsName/类名全同步），三端验证通过；
> - native-statusbar 两个 bug：旋转回竖屏色块只有一半高（0.3.0）、与 webview-to-edge 同用色块挡住内容（0.4.0）；
> - **native-files 0.2.0**：URI → **真实绝对路径**（可拼路径遍历）、`checkAllFilesAccess` /
>   `requestAllFilesAccess`、`getAppDirectories`、`getInfo`、`createFolder(完整路径)`、
>   `deleteFolder(recursive)`、`listFolder(recursive)`、`renameFolder` 返回新路径；
>   Android 编译通过 + 真机/模拟器公共目录全链路实测通过 + autotest/smoke PASS。
>
> **明天第一件事：验证 `b05d3dc` 的 iOS CI（还没跑完就被停了）**
> - Swift 编译已通过（`374ab92` 的 step 10 success）——关键修复是：**iOS 上
>   `.withSecurityScope` 不可用（macOS 专用）**，改用 `bookmarkData(options: [])`；
> - 上次失败在 step 11 autotest：自检目录用了 Android 专有的 `appExternalFilesDir`，
>   已改为 `appExternalFilesDir → appFilesDir → documents → applicationSupport` 回退（`b05d3dc`）；
> - 若 CI 还红：workflow 现在会把首条 `error:` 抛成 **annotation**，直接抓 job 页面 HTML 的
>   `Build app for simulator` 片段就能看到（公开页面可读，无需登录）。
>
> **网络注意**：github.com 直连不稳（`api.github.com` 正常）。push 用
> `git -c http.version=HTTP/1.1 push origin main` 并**重试几轮**；CI 池子可能抢不到，失败就重跑。
>
> **未提交/未纳入**：`src/assets/base.css`（更早的改动）、`.perf/`（基准脚本 + 截图，临时验证用）。
> **iOS 端尚未人工验证**：文件/文件夹选择器、security-scoped bookmark 持久化（无 Mac，只能靠 CI + 用户真机试）。

---

## 1. 项目概览

- 项目：`D:\projs\testionic`（学习用 demo，可以随便造）
- 技术栈：**Capacitor 8.6.0** + **Vue 2.7** + vue-router 3（hash 模式）+ **Vite 3** + `@vitejs/plugin-legacy`（targets IE11）
- 平台：Android（真机 + 模拟器）+ iOS（只有 CI，无 Mac）+ Web
- `capacitor.config.json`：appId `com.myapp.testionic`，webDir `dist`（**没有** plugins 配置，保持默认）
- Git 仓库：https://github.com/Cinichengbuweikong/tmp_testionic.git（公开），分支 `main`
- 目标：用户是 Web 前端（Vue2），不会原生开发；由 AI 代写原生插件。**插件日后要拿走复用**，所以每个插件都是独立 npm 包（`file:` 引用）

## 2. 本机开发环境（2026-11-02 实测）

| 项 | 值 |
| --- | --- |
| 系统 | Windows 10（19045） |
| 磁盘 | C: 约 57GB 可用；D: 约 34GB 可用 |
| Node / npm | v24.17.0 / 11.13.0（无 pnpm/yarn）；registry = 官方 npmjs |
| **JAVA_HOME** | ⚠️ Temurin **JDK 17**（不满足 Capacitor 8） |
| **JDK 21** | Android Studio 自带 JBR 21.0.10：`C:\Program Files\Android\Android Studio\jbr` |
| Android Studio | Otter 代（Capacitor 8 要求 AS ≥ 2025.2.1） |
| Android SDK | `C:\Users\cinic\AppData\Local\Android\Sdk`（`ANDROID_HOME` 已设置） |
| SDK Platform | android-36、android-36.1；build-tools 35.0.0 / 36.0.0 / 36.1.0 / 37.0.0 |
| Gradle | wrapper 8.14.3（腾讯云镜像下载）；AGP 8.13.0；compileSdk 36 / minSdk 24 / targetSdk 36 |
| adb | 37.0.0；Git 2.45.2 |
| iOS | **没有 Mac**。编译验证全部走 GitHub Actions 的 `macos-26` runner（Xcode 26） |

### ⚠️ 最大的坑：JDK 版本

`android/app/capacitor.build.gradle` 由 Capacitor 生成，写死 Java 21：

```gradle
sourceCompatibility JavaVersion.VERSION_21
targetCompatibility JavaVersion.VERSION_21
```

系统 `JAVA_HOME` 是 JDK 17，直接跑 gradlew 会失败。两种办法：

1. 用脚本：`npm run android:deploy`（内部自动把 JAVA_HOME 指向 JBR 21）；
2. 手动：`$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'` 后再跑 gradlew；
3. 或用 Android Studio 打开 `android/`（AS 默认用自己的 JBR 21）。

## 3. 设备与测试环境

| 设备 | 信息 | 备注 |
| --- | --- | --- |
| 真机 | Redmi K30S Ultra（M2007J3SC），Android 10 / API 29 / **MIUI 12**，arm64-v8a，serial `32e93a6d` | WebView **87.0.4280.101**；系统默认深色模式 |
| 模拟器 | AVD `Pixel_6`（android-36 default x86_64），serial `emulator-5554` | WebView **133.0.6943.137**；软件渲染 |

- 写这份文档时**真机未连接**（`adb devices` 为空）；恢复工作前先让用户插上手机并确认「开发者选项 → USB 安装」已放行（否则 `adb install` 报 `INSTALL_FAILED_USER_RESTRICTED`）。
- 模拟器无窗口启动（当前没在跑）：
  ```powershell
  emulator -avd Pixel_6 -no-window -no-audio -no-boot-anim -gpu swiftshader_indirect
  ```
  首启会弹 “System UI isn't responding”，点 Wait；启动约 1 分钟。
- 手机 App 包名 `com.myapp.testionic`；曾被卸载后重装为 debug 包。release 签名文件在 `android/key/key`（密码未知，**已 gitignore**）。

## 4. 目录结构速览

```
D:\projs\testionic
├─ plugins/                      # 7 个自研插件（每个都是独立 npm 包）
│  ├─ capacitor-fullscreen/         # 沉浸式全屏：隐藏状态栏+导航栏（带状态事件）
│  ├─ capacitor-keyboard-avoiding/  # 键盘避让：keyboardChanged 事件 + 可选自动避让
│  ├─ capacitor-data-channel/      # 二进制数据通道：本地 HTTP Server（127.0.0.1+token）大文件高速传输
│  ├─ capacitor-native-basics/      # 参考实现：echo / showToast / getDeviceInfo
│  ├─ capacitor-native-statusbar/   # 状态栏背景色 + 图标亮暗
│  ├─ capacitor-native-rotation/   # 屏幕方向：监听 + 主动锁定横屏/竖屏
│  ├─ capacitor-set-force-dark/     # WebView forceDark 修复 + 主题注入
│  ├─ capacitor-system-info/        # 屏幕/系统/安全区等 13 个独立只读 API
│  ├─ capacitor-webview-to-edge/    # WebView 铺满整屏 + 安全区 insets
│  └─ README.md                     # 插件集合说明 + CLI 识别规则
├─ src/
│  ├─ main.js                     # VITE_AUTOTEST=1 时自动跳 /plugin-test?autotest=1
│  ├─ router/index.js             # hash 路由：/ /about /plugin-test
│  ├─ views/PluginTestView.vue    # 「插件自检」页：9 个插件的按钮 + autotest 逻辑
│  └─ assets/base.css             # 深色配色（⚠️ 有未提交改动，见第 10 节）
├─ scripts/
│  ├─ deploy-android.ps1          # 一键构建+安装+启动（JBR21，可 -Device 指定设备）
│  ├─ verify-android.ps1          # 真机+模拟器 CDP 冒烟测试（PASS/FAIL 汇总）
│  ├─ build-plugins.mjs           # 逐个构建 plugins/ 下的插件（本地与 CI 共用）
│  ├─ webview-eval.mjs            # 通过 WebView DevTools 协议在页面里执行 JS
│  ├─ smoke-test.js               # 冒烟脚本：DOM 点按钮、读 <pre> 结果并断言
│  └─ verify-ios.mjs              # iOS 静态检查（本机可跑，不能替代 Xcode）
├─ android/                       # Capacitor Android 工程（国内 Maven 镜像已配）
├─ ios/                           # Capacitor iOS 工程（SPM：CapApp-SPM）
├─ .github/workflows/ios.yml      # iOS CI：编译 + 模拟器运行 + autotest 断言
├─ docs/
│  ├─ development-environment.md  # 环境档案（更详细）
│  └─ ios-without-mac.md          # 无 Mac 做 iOS 的方案 + 云 Mac 报价
└─ capacitor.config.json          # 只有 appId/appName/webDir，无插件配置
```

## 5. 插件清单与 API 速查

### 5.1 capacitor-native-basics（参考实现）

- Android 包 `com.testionic.nativebasics`；iOS 包 `CapacitorNativeBasics`
- API：`echo({value})`、`showToast({text, duration?})`、`getDeviceInfo()`
- `DeviceInfo`：`manufacturer / model / osVersion / platform('android'|'ios'|'web') / sdkInt?(仅Android) / isEmulator`
- 作用：验证插件骨架、作为新插件复制的模板

### 5.2 capacitor-native-statusbar（状态栏样式）

- Android 包 `com.testionic.nativestatusbar`；iOS 包 `CapacitorNativeStatusbar`
- API：
  - `setBackgroundColor({ color })`：支持 `#RGB / #RRGGBB / #AARRGGBB(ARGB顺序) / transparent`
  - `setStyle({ style: 'light' | 'dark' | 'default' })`
  - `getInfo()` → `{ color, style, height, usingOverlay }`
- **核心实现**（Android）：`window.setStatusBarColor()` 在 Android 15+ 与 MIUI 上无效，
  所以在 DecorView 顶部**自绘等高色块**：`topMargin = -decorView.paddingTop` + `setClipToPadding(false)` + `bringToFront()`；
  有色块时**不要再调** `setStatusBarColor`（MIUI 会因此重算图标颜色）。
- **图标亮暗**：`WindowInsetsControllerCompat` + 旧 `SYSTEM_UI_FLAG_LIGHT_STATUS_BAR` 双通道 + 350ms 补一次；
  **MIUI 12 会按背景色自动对比度**（蓝底→白图标、白底→深图标），显式 light/dark 会被覆盖（已实测，
  官方插件同样无效，0/5320 像素差异对比）；模拟器（非 MIUI）上正常生效。
- iOS：自绘 UIView（高度 = safeArea top），`CAPBridgeViewController.setStatusBarStyle()`。
- 未调用 `setStyle` 前不主动改样式（`styleApplied` 门控）。
- **2026-11-07 修复：与 webview-to-edge 一起用时色块挡住内容（Android 0.4.0）**
  - 现象：先设状态栏颜色、再 `WebViewToEdge.setEnabled(true)`（DecorView padding 清零、内容铺到
    状态栏下面）后，状态栏色块仍盖住那 128px，页面内容被挡（用户描述为"状态栏没隐藏、还盖住内容"）。
  - 修复：新增 `isStatusBarCoveredByContent()`（`insetTop > 0 && paddingTop == 0` → 内容自己画；
    `insetTop == 0` → 全屏/无状态栏）。命中时**默认不画色块**（`removeOverlay`），
    但**保留 OnGlobalLayoutListener**，这样关掉 webview-to-edge 后能自动把色块重建回来。
    新增 `setBackgroundColor({ overlayInEdgeToEdge: true })` 显式要求"盖在内容上"（用半透明色）。
    `getInfo()` 增加 `edgeToEdge` / `overlayInEdgeToEdge`。
  - 坑：第一版把监听器一起在 `removeOverlay()` 里摘掉 → 关掉 to-edge 后色块不会恢复（实测 C 场景失败），
    修正为"监听器生命周期跟随颜色，而不是跟随色块"。
  - 验证（像素量取）：模拟器 128px → **无红色（内容显示）** → 128px → 可重复；真机 K30S 90 → 无红色 → 90；
    autotest（设备/模拟器）ok:true、smoke PASS、iOS CI 绿（iOS 侧逻辑不变）。
  - iOS 说明：Capacitor 在 iOS 默认就是内容铺满（contentInsetAdjustmentBehavior=.never），
    色块=给状态栏上色属预期，无需此逻辑（README 已注明）。
- **2026-11-07 修复：旋转后色块只有一半高（Android 0.3.0）**
  - 现象（模拟器 Pixel 6 / Android 16，竖屏状态栏 128px、横屏 63px）：竖屏正常 → 横屏正常 →
    **转回竖屏时色块 rows 65..127（63px）**，只盖住下半截。
  - 根因：`handleOnConfigurationChanged` 触发时 DecorView 还没重新布局，
    `ViewCompat.getRootWindowInsets()` 返回**旧方向** Insets（63px），而 `topMargin=-paddingTop`
    用的是**新**方向（128px）→ 色块落在 128-63=65..128。
  - 修复：几何计算挪到 `ViewTreeObserver.OnGlobalLayoutListener`（布局后 padding/Insets 已更新），
    加"值未变不 setLayoutParams"去重防死循环；配置回调仍保留用于重新套用颜色/样式。
  - 验证（修复后）：模拟器 128/63/**128**/128（两轮）+ 横屏改色再转回（绿 63→128）✓；
    真机 K30S 90/90/90（该机型横竖屏同高，无回归）✓。
  - **iOS 无需修**：色块是 Auto Layout（`bottomAnchor == safeAreaLayoutGuide.topAnchor`），
    旋转由安全区自动驱动，没有缓存高度的问题。
  - 复现/验证的 adb 命令与量像素脚本见插件 README「旋转 / 横竖屏切换」一节。

### 5.3 capacitor-set-force-dark（WebView forceDark 修复）

- Android 包 `com.testionic.setforcedark`；iOS 包 `CapacitorSetForceDark`；jsName `SetForceDark`
- **注意：它不控制系统的深色模式**，只管 WebView 里的页面显示。
- API：
  - `setTheme({ theme: 'system' | 'light' | 'dark' })` → `{ requestedTheme, isDark, isForced }`
  - `getTheme()`（副作用：会再注入一次页面）
  - `setForceDark({ enabled })`（默认 false = 关闭算法反色）
  - `getInfo()` → `{ ...主题, forceDarkEnabled, themeInjected, webViewUserAgent }`
  - `addListener('themeChanged', cb)`：`setTheme` 时、系统深浅色切换且 mode=system 时触发（Android 已去重：仅 isDark 变化才发）
- **行为**：注入脚本始终把 `<html data-theme="light|dark">` 与 `color-scheme` 写上（**亮色也是 data-theme="light"，不是没有属性**）；
  首次注入时把 `@media (prefers-color-scheme: dark)` 的规则 CSSOM 重写成 `html[data-theme="dark"]`（兼容不改 CSS 的老项目）。
- **根因**：MIUI 的 WebView 不报告 prefers-color-scheme（App Configuration 是 night，但 matchMedia dark = false），
  页面按亮色渲染后被 MIUI forceDark 反色 → 颜色全错。解法=关 forceDark + 注入主题。
- iOS：`overrideUserInterfaceStyle`（真会翻转 prefers-color-scheme）；没有 forceDark，`setForceDark` 为空操作。

### 5.4 capacitor-webview-to-edge（WebView 铺满整屏）

- Android 包 `com.testionic.webviewtoedge`；iOS 包 `CapacitorWebviewToEdge`；jsName `WebViewToEdge`
- **不是隐藏系统栏的“全屏模式”**，只是内容延伸到状态栏/导航栏下面；默认关闭，纯 API 控制（无需改 config）。
- API：`enable() / disable() / setEnabled({enabled}) / isEnabled() / getInsets() / addListener('insetsChanged', cb)`
- `getInsets()` → `{ top, right, bottom, left }`（CSS px）；同时自动注入 CSS 变量 `--safe-area-inset-*`。
- Android：接管 DecorView 的 `OnApplyWindowInsetsListener`（后装覆盖 Capacitor `SystemBars` 的）；
  enable → padding 全 0（键盘弹出时保留 IME 底部）；disable → 恢复系统栏 padding；
  系统栏 insets 清零后回传（所以 **Android 上 `env(safe-area-inset-*)` 恒为 0**，统一用插件变量）。
- iOS：Capacitor 默认已贴边（`contentInsetAdjustmentBehavior = .never`）；enable=.never、disable=.automatic；安全区来自 `safeAreaInsets`。
- 实测：真机 WebView bounds `[0,90]` → enable `[0,0]` → disable `[0,90]`；模拟器 `[0,128]` → `[0,0][1080,2400]`，insets top 49 / bottom 48。

### 5.5 capacitor-system-info（系统与硬件信息）

- Android 包 `com.testionic.systeminfo`；iOS 包 `CapacitorSystemInfo`；jsName `SystemInfo`
- **设计原则（用户明确要求）**：**13 个独立只读 API，问什么收集什么、互不影响**，不搞一个大 `getInfo()`。
- API：`getScreenInfo / getViewport / getSafeAreaInsets / getStatusBarInfo / getNavigationBarInfo /
  getCutoutInfo / getSystemInfo / getWebViewInfo / getMemoryInfo / getStorageInfo / getBatteryInfo /
  getNetworkInfo / getAppInfo`，全部无参数、返回 Promise。
- 单位约定：`px`=物理像素；`css`=CSS px（Android dp / iOS pt）；`css × density = px`。
  `getViewport().css` 就是 CSS 里 `100%` 的大小。
- **关键实现（Android）**：
  - API 30+ 从 `WindowManager.getMaximumWindowMetrics()` 拿系统栏真实值（显示层数据，
    绕开 webview-to-edge 常驻的 insets 监听器）；
  - API 29 **底部导航栏用 `getWindowVisibleDisplayFrame()` 反推**——MIUI 手势模式下
    insets 假报三键 130px（stable/transient 都是），但窗口实际铺满（dumpsys `mStable=[0,90][1080,2400]`、
    to-edge 收到 `{top:33,bottom:0}` 三方印证）；反推后正确报 0；
  - 导航模式优先读 `settings navigation_mode`（MIUI 读不到）→ 实测占用推断；
  - 状态栏高度含挖孔：K30S 挖孔 `[0,141]×[0,90]` → 状态栏 90px/32.73css。
- 实测数据（2026-11-03）：
  | 字段 | 真机 K30S（MIUI12/API29/WebView87） | 模拟器 Pixel_6（API36/WebView133） |
  | --- | --- | --- |
  | screen | 1080×2400 px / 392.73×872.73 css；density 2.75 (440dpi) | 1080×2400 px / 411.43×914.29 css；density 2.625 (420dpi) |
  | viewport（默认） | 1080×2310 px / 840 css（只让出状态栏） | 1080×2146 px / 817.52 css（让出状态栏+三键） |
  | statusBar | 90px / 32.73css | 128px / 48.76css |
  | navigationBar | 0（手势模式） | 126px / 48css，three_button |
  | safeArea | top 32.73 / bottom 0（css；px 90/0） | top 48.76 / bottom 48（css；px 128/126） |
  | refreshRate | 90（用户档位，读 MIUI `user_refresh_rate`；max 144） | 60（max 60） |
- iOS：`window.safeAreaInsets`（状态栏高度=safeArea.top） / `NWPathMonitor`（1.5s 超时兜底）/
  `os_proc_available_memory()` / `utsname` 硬件型号；导航栏=Home Indicator；电池模拟器=-1；
  WebView 版本取 UA `Version/x.y`。
- 两个 Capacitor 8 API 坑：`Plugin.getConfig()` 只含**插件自己的配置块**（`plugins.Xxx` 节点），
  读不到全局 appName → 从 application label 读；`Plugin.getAppId()` 是基类自带方法。
- Android 权限：仅 `ACCESS_NETWORK_STATE`（普通权限，无弹窗）。

### 5.6 capacitor-native-rotation（屏幕方向：监听 + 主动控制）

- Android 包 `com.testionic.rotation`；iOS 包 `CapacitorNativeRotation`；jsName `Rotation`；
  npm 包名 `capacitor-native-rotation`（**0.2.0 从 capacitor-rotation-listener 改名**）。
- API：
  - 监听：`getRotation()` → `RotationState { orientation, rotationDegrees, isPortrait, isLandscape }`；
    `addListener('rotationChanged', cb)`（返回 handle，`handle.remove()` 解除）；`removeAllListeners()`（桥内置）。
  - 控制：`lock({ orientation: 'landscape'|'portrait'|'auto' })`、`unlock()`、`getLock()`
    → `OrientationLockState { orientation, locked }`。**视频「全屏播放」= lock(landscape) + Fullscreen.enable()**。
- **Android**：事件源 `Plugin.handleOnConfigurationChanged`（要求 MainActivity 的 `android:configChanges`
  含 orientation|screenSize，Capacitor 模板默认已含）；方向锁定用 `Activity.setRequestedOrientation`
  （landscape→SENSOR_LANDSCAPE 支持左右两方向 / portrait→SENSOR_PORTRAIT / auto→UNSPECIFIED），
  锁定引起的旋转同样走配置变化 → 自动派发 rotationChanged。
- **iOS**：`UIDevice.orientationDidChangeNotification`（load beginGenerating、deinit 注销）；
  orientation 用 WebView 宽高比、角度由 UIDevice 映射；锁定改
  `CAPBridgeViewController.supportedOrientations`（public 可写）+ iOS16 的
  `setNeedsUpdateOfSupportedInterfaceOrientations()` + `requestGeometryUpdate()`，
  iOS15 用 `UIDevice` KVC + `attemptRotationToDeviceOrientation()`；
  解锁时把 supportedOrientations 还原成进入前记录值。不用 iOS 26 已 obsoleted 的 `interfaceOrientation`。
- **Web**：`screen.orientation` change 派发事件；锁定用 `screen.orientation.lock()/unlock()`
  （浏览器要求页面全屏且支持该 API，否则 reject）。
- 实测（2026-11-04 真机 MIUI 12）：`lock(landscape)` → 返回 locked:true、屏幕真实横屏
  （截图 2400×1080、getRotation→landscape/90）；`unlock()` → 回竖屏 portrait/0。
  旋转事件实测（模拟器 + 真机）：`landscape/90` ↔ `portrait/0`，解除监听后不再触发。
- 坑：`JSObject.getInt(String,int)` 不存在（org.json 只有单参），要用 `optInt(name, default)`。

### 5.6b capacitor-native-statusbar（0.2.0 修复：暗色模式白色失效）

- **现象**：MIUI 12 暗色模式下 `setBackgroundColor('#FFFFFF')` 后 `getInfo()` 返回 #FFFFFFFF、
  `usingOverlay:true`，但状态栏实际像素是 **rgb(27,27,27) 近黑**；橙色 #FF5722 也被压成 #D83200。
- **根因**：Android Q+ 的 **force dark**（暗色模式对 App 内 View 智能反色），MIUI 12 对第三方 App 生效；
  色块是普通 View，被系统反色。与 WebView 的 forceDark 是两回事（作用在原生 View 树）。
- **修复**：给自绘色块单独关闭 force dark（`overlayView.setForceDarkAllowed(false)`，API 29+），
  不动全局主题/窗口。**不要**用 `android:forceDarkAllowed="false"` 关整个 App。
- **实测**：修复后 白色→rgb(228,232,227)（近白，取样含图标）、橙色→**rgb(255,87,34) 精确 #FF5722** ✅

### 5.7 capacitor-fullscreen（沉浸式全屏）

- Android 包 `com.testionic.fullscreen`；iOS 包 `CapacitorFullscreen`；jsName `Fullscreen`
- API：`enable / disable / setFullscreen({enabled}) / toggle / isFullscreen()`（返回
  `FullscreenState { fullscreen, statusBarHidden, navigationBarHidden }`）；
  `addListener('fullscreenChanged')`、`handle.remove()` 解除（桥内置）。
- **与 webview-to-edge 的区别**：to-edge 系统栏仍可见（内容延伸下去）；本插件系统栏**完全隐藏**。
- **Android**：`WindowInsetsControllerCompat.hide(systemBars())` +
  `BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE`（immersive sticky：边缘滑动可临时唤出系统栏）。
  系统栏隐藏 → insets=0 → WebView padding 自动归零铺满，插件**不需要手动改布局**；
  退出后 padding 自动还原。与 webview-to-edge 的 insets 监听兼容。
- **iOS**：状态栏走 Capacitor 公开 API `bridge.statusBarVisible`；Home Indicator 无法直接隐藏，
  只能 `prefersHomeIndicatorAutoHidden` —— 借内置 `SystemBars` 插件的 `hide:`/`show:`（@objc
  运行时调用 + responds 检查，拿不到插件时自动降级为只隐藏状态栏）。
- **Web**：浏览器 Fullscreen API（需用户手势），`fullscreenchange` 事件同构派发。
- 实测（2026-11-03）：真机 `enable()` 后截图——状态栏与导航栏完全消失、内容从屏幕顶边渲染；
  `disable()` 后完整恢复；冒烟测试双端全 PASS（进入/退出/读取/监听/取消）。
- 坑：`androidx.core:core` 在 `capacitor-android` 里是 `implementation` 依赖**不传递**，
  插件必须显式声明 `implementation "androidx.core:core:$androidxCoreVersion"`。

### 5.8 capacitor-keyboard-avoiding（键盘避让）

- Android 包 `com.testionic.keyboardavoiding`；iOS 包 `CapacitorKeyboardAvoiding`；
  jsName `KeyboardAvoiding`；npm 包名 `capacitor-keyboard-avoiding`。
- API：`enable / disable / setEnabled({enabled}) / isEnabled() / getState()` →
  `KeyboardState { visible, height(css), heightPx, viewportHeight(css), viewportHeightPx,
  autoAvoid, animationDuration }`；`addListener('keyboardChanged')`、`handle.remove()` 解除。
- **核心设计**：
  - 纯监听（默认）：只派发事件，不改布局；
  - 自动避让（enable）：Android **补差**（不盲加）、iOS **contentInset**（WKWebView 默认不避让）。
- **Android 实测关键结论**：真机 MIUI 12 键盘弹出后 WebView 2310px→1382px、innerHeight 840→503css
  （键盘 928px/337css）——**系统已自动避让**，所以 autoAvoid 必须"补差"：
  用 `getRootWindowInsets().getInsets(Type.ime())` 读高度（**不注册** listener，避免与
  webview-to-edge/SystemBars 抢），用 WebView `bottomMargin` 补齐 deficit（反推原始底部计算，幂等不抖动）。
  键盘状态靠 `ViewTreeObserver.OnGlobalLayoutListener` 触发检测。
- **iOS**：`keyboardWillChangeFrameNotification` / `keyboardWillHideNotification`，
  键盘高度 = WebView 底部与 keyboardFrameEnd 顶边的重叠；autoAvoid 用
  `scrollView.contentInset.bottom`（关闭时还原基线 inset）；iOS point = CSS px。
- **Web**：`visualViewport` 差值计算键盘高度（<80px 视为浏览器 UI 折叠），同构派发事件。
- 实测（2026-11-04 真机）：键盘弹出事件 `{visible:true, height:337.45css/928px, viewportHeight:502.55css}`；
  键盘已弹出时 enable → innerHeight 保持 503（**无双重缩小**）✅；关闭键盘事件
  `{visible:false, height:0, viewportHeight:840}`、事件总数 2；disable 恢复 autoAvoid:false。
- 坑：Android 模拟器默认"硬件键盘"模式下软键盘不弹（需 `settings put secure
  show_ime_with_hard_keyboard 1`，且 AOSP 模拟器仍可能不稳定）→ 键盘相关验证以**真机**为准。
- **重要（用户实测疑问）**：真机上 enable/disable 看起来"都避让了"是**正常现象**——
  ① Capacitor 模板 `windowSoftInputMode=adjustResize` 让**系统自己缩窗口**；
  ② `webview-to-edge` 又会把 IME 高度设成 DecorView 底部 padding。
  本插件的 disable 只是"不再额外加"，撤销不了这两层；要彻底关掉得改宿主
  `adjustNothing` 并同步调整其它插件（不属于本插件职责）。README 已写明，
  并给出验证插件是否工作的方法（看 autoAvoid 字段 / 事件的 height+viewportHeight）。

### 5.9 capacitor-data-channel（原生↔WebView 二进制数据通道）

- 背景：Capacitor 桥是 JSON 序列化，复杂类型必须 base64（官方注释自证：
  "FormData, Blob, ArrayBuffer ... only directly supported on web"）→ 大文件传输代价极高。
- 方案：原生侧启动**只监听 127.0.0.1 的 HTTP Server**（随机端口 + 32 字节 Bearer token），
  WebView 用 `fetch` / `<video>` / `<img>` 直接收发原始二进制，**完全绕开桥**。
- 两端各自手写 HTTP 实现（零第三方依赖）：Android `DataChannelServer.java`（ServerSocket+线程池）、
  iOS `DataChannelServer.swift`（NWListener + 状态机）；**协议完全一致**：
  `/health`、`PUT|POST /upload`（流式、`append=1` 续传）、`GET /download`（支持 Range→206）、
  `OPTIONS` 预检（**2026-11-07 起只保留这三个路由**，见下）。
- **2026-11-07 职责收敛**（用户要求："各自只负责各自的部分"）：
  - **删除了 `checkAllFilesAccess` / `requestAllFilesAccess`**（权限 API 归 `capacitor-native-files`）；
  - **删除了 `/info`、`/list`、`DELETE /file` 路由**（文件管理归 native-files）；
  - 测试页删掉「检查/申请存储权限」「列出文件」按钮；autotest 断言这三个路由**已 404**；
  - `startHttp()` 失败时的错误信息改为提示"用 capacitor-native-files 授权"。
- **2026-11-07 OTP 鉴权改造 + 双 server 分离**（用户主导设计，核心安全升级）：
  - **两个独立 server**：`startHttp/stopHttp`（HTTP）与 `startWebSocket/stopWebSocket`（WS），
    各自随机端口、各自 OTP 表、各自连接限流；状态分开读：`getHttpInfo()` / `getWsInfo()`
    （停止时也返回结构体，`running: false`）；
  - **OTP 替代长期 token**：OTP 通过 **Capacitor 桥**下发（`createHttpOtp` / `createWsOtp`），
    桥是进程内 `postMessage`，**抓包看不到生成过程**；抓包只能看到已作废的 OTP；
  - **OTP 规则**：一次性（默认）/ reusable（**仅 scope=read**，媒体用）；**写不允许 reusable**；
    **无 TTL**（= server 生命周期）；HTTP OTP 的 `path` **必填且精确匹配**；WS OTP 只一次性；
    OTP 固定 **43 字符**（32 字节随机 base64url）；上限 256；HTTP 校验失败统一 404；
  - **必须 revoke**（README 有加粗警告）：reusable OTP 用完不 revoke → server 运行期间永久有效；
    提供 `revokeOtp` / `revokeAllOtps({server})`；测试页/autotest 覆盖 revoke 前后行为；
  - **传递方式**：HTTP `Authorization: OTP <otp>`（普通）或 `?otp=`（媒体 URL）；
  - **WS 逐条 OTP（用户要求"每条消息一个新 OTP"）**：WebSocket 消息**没有头**，所以自定义协议
    `[OTP(43 字符 ASCII)][0x00][payload 原始二进制]`；按**第一个 0x00** 分割（OTP 是 base64url
    永不含 0x00，payload 可含 0x00）；错误消息为 `[0x00][错误文本 UTF-8]`；
    - **Client→Server**：每条消息前 `createWsOtp()`；Server 校验失败 → 丢弃 + 回错误消息；
    - **Server→Client**：Server 每条消息生成一次性 nonce 放进消息前缀；JS 必须调
      **`validateAndConsumeOTP`** 验证并消费（否则表会堆积，满 256 时回 `too many pending nonces`）；
    - 为什么反向验证：若 Server 通过桥"提前通知" OTP，桥事件与 WS 消息是两条通道、顺序无保证（竞态）；
    - **helper（TS 导出）**：`encodeWsMessage(payload)` / `decodeWsMessage(data)`，内部自动
      `createWsOtp` / `validateAndConsumeOTP`；`core.ts` 单独放 `registerPlugin` 避免循环依赖；
  - **两级连接限流**：未认证 4（防扫描/DoS）/ 已认证 16（`maxConnections` 可调），HTTP/WS 分开计数；
  - **威胁模型**（README 有表）：防普通网页/非 root App/重放；**不防 root 设备与 WebView 被注入**；
  - **实测（真机 + autotest 全绿）**：重放写/读 OTP → 404；OTP 绑 A 请求 B → 404；read OTP 写 → 404；
    写+reusable → reject；穿越 path → reject；媒体 reusable 两次 200 → revoke 后 404；
    WS 握手重放 → 连接被拒；**WS 消息无 OTP → 错误消息**；**WS 消息重放 → 第二次错误消息**；
    **validateAndConsumeOTP 首次 true / 再次 false**；payload 中的 0x00 正确保留；
    6 个沉默连接 → pending 停在 4；stop 后 getHttpInfo/getWsInfo 各自 running:false；
  - 坑：Java `handleRequest` 的 catch 分支漏 `return`（编译报"缺少返回语句"）；
    `JSObject.put(key, null)` 会跳过 → 用 `org.json.JSONObject.NULL`；Swift 字典赋 nil 会**移除键** →
    用 `NSNull()`；DELETE 请求的 CORS 预检 `Allow-Methods` 不含 DELETE（路由已删，测试改用 GET）；
    `verify-ios.mjs` 原来只从 `index.ts` 找 `registerPlugin`，拆出 `core.ts` 后要两个文件都看。
- **2026-11-07 Capacitor 原生调用调度实测 + 批量 OTP**（用户要求先查清调度模型）：
  - **Android**：`Bridge` 里 `HandlerThread("CapacitorPlugins")` → `taskHandler.post()` 逐条执行
    → **所有插件调用串行在单线程**；响应 `webView.post(() -> evaluateJavascript)` → **主线程**；
  - **iOS**：`CapacitorBridge.dispatchQueue = DispatchQueue(label: "bridge")`（串行队列）→ 插件调用串行；
    响应 `DispatchQueue.main.async { evaluateJavaScript }` → **主线程**；
  - 因此：**JS 并发调原生 = 原生排队串行执行**，但往返延迟可流水（实测 100 次顺序 198ms=1.98ms/次，
    100 次并发 57ms=**0.57ms/次**，加速 3.44×）；
  - 实测性能（真机 Redmi K30S / Android 10，`/proc` 精确 CPU）：HTTP 上传 93MB/s、下载 322~333MB/s
    （峰值 PSS +46MB）；WS 1KB 4.76ms/条、300KB 15.89ms/条、1.5MB 37.4ms/条、流水线 49.3MB/s；
    峰值 PSS 均回落到基线（无泄漏）；400 次 OTP 调用期间 rAF 79→57fps（有可感知掉帧）；
  - **批量 OTP（0.4.0）**：`createWsOtps({count})` / `createHttpOtps({count,...})` /
    `validateAndConsumeOtps({otps})`；TS helper：`createWsOtpPool(n)`、`encodeWsMessageWithOtp`（同步）、
    `decodeWsMessagesBatch`（先验证后交付）。上限 256（活跃 + 请求数）。
    实测：300KB 顺序往返 **15.89 → 10.33ms/条（-35%）**，吞吐 63 → 97 条/s；autotest 覆盖
    "8 个不重复 / 批量拼包全部 ok / 批量 nonce 再验证全 false / HTTP 批量 3 个可用"；
  - 坑：`webview-eval.mjs` 在 CDP `ws.close()` 后 node 偶发不退出（会让采样/CI 卡死）→ 结尾加
    `process.exit(0)`；`.perf/` 基准脚本里"流水线 + 批量校验"版本有死锁（未修复，改用顺序池版本取证）。
- **2026-11-07 data-channel 上传协议加固（断点续传 + 结构化错误）**：
  - 旧 `append=1` 的问题：块传一半断开会把**半块字节留在目标文件**里，后续 resume 静默拼错；
    且中断时 `copyExactly` 抛异常直接进 catch（**不返回错误体、不打日志**）；
  - 新协议：分块写 `X.part`，`PUT ...&offset=<n>&total=<T>`（**append 前校验 .part 长度 == n**），
    `GET ...&status=1` 查进度，`POST ...&finalize=1&total=<T>[&sha256=]` 校验后原子 rename；
    `append=1` **废弃** → 400 `E_APPEND_DEPRECATED`；`/upload` 的所有方法都要求 write OTP；
  - 错误统一 `{error, code, size?}`：`E_INVALID_PATH/E_BAD_REQUEST/E_LENGTH_REQUIRED/
    E_PAYLOAD_TOO_LARGE/E_OFFSET_MISMATCH/E_NO_PART/E_SIZE_MISMATCH/E_HASH_MISMATCH/
    E_FINALIZE/E_IO/E_APPEND_DEPRECATED`；409 系列带服务端实际 `size`；
  - **中断处理**：对端断开（EOF/reset）只记日志不发响应（连接已不可用），`.part` 保留可续传；
    服务端写盘失败返回 500 `E_IO`；`handleRequest` 的 catch 现在会 `Log.e`；
  - **iOS 修掉静默失败**：`completeUpload` 的 `try?` 改为 `do/catch`（rename 失败返回 500 且不落地）；
    `writer.write(Data)`（非 throwing，失败抛 ObjC 异常）改为 `try writer.write(contentsOf:)`；
  - 实测（真机 autotest 全绿）：offset 错位 → 409 + size=204800；status.partSize 一致；
    finalize 总长不符 → 409 且目标 404；sha256 正确 200 / 错误 409 `E_HASH_MISMATCH`；
    `append=1` → 400；XHR 中断 → 目标不存在；手工 20MB 续传（8+8 → status 16MB → 续 4MB → finalize）
    324ms 下载 20MB ✓；smoke PASS；
  - 文档：README 新增「断点续传上传（offset + finalize）」+ 错误码链接；新增 **EXAMPLES.md**
    （上传/续传/下载/媒体/WS/错误处理/性能调优/陷阱）；INTRO 同步。
  - **坑（重要）**：
    - **autotest 用例必须幂等**：续传用例一开始写死 `selftest/resumable.bin`，上一轮 finalize 留下的
      最终文件让"finalize 前目标不存在"断言变成 200 → 改为每次 `Math.random()` 后缀的唯一路径；
    - **中断用例必须有兜底**：XHR abort 在部分平台可能不回调 `onabort/onerror/onload` → 整个 autotest
      会挂住、CI 报 "marker not found"；加 3s 兜底 resolve；
    - **CI 不能用固定 sleep 等 autotest**：iOS workflow 原来 `sleep 45`，用例变多后超时 → 改为轮询
      `PLUGIN_AUTOTEST_RESULT`（最长 180s，找到即继续）；
    - 排查技巧：CI 日志需要鉴权时，job summary（`Publish autotest result to job summary`）里的
      `::error::` 注解会出现在 **job 页面 HTML** 里，可以直接抓 HTML 判断是 "marker not found"
      还是 "reported a failure"。
- **2026-11-07 data-channel 文档定稿**：README 新增「Capacitor 调用调度模型」「安全讨论与最终结论」
  （token→OTP 动机、OTP 与 token 的等价/差异、保留逐条 OTP 的取舍、不做传输加密的 5 条推理、
  承诺/不承诺清单、提高门槛的优先项）「性能建议」；新增 [INTRO.md](plugins/capacitor-data-channel/INTRO.md)
  作为插件介绍（定位/对比表/30 秒上手/适合不适合/平台验证矩阵）。
- **2026-11-07 平台限制实测修正（重要，之前文档是错的）**：
  - 真机 Android 10（API 29）+ targetSdk 36 + `requestLegacyExternalStorage="true"`：
    `privateFlags` 含 `PRIVATE_FLAG_REQUEST_LEGACY_EXTERNAL_STORAGE` → **legacy 生效**；
  - 关键：`adb shell pm grant WRITE_EXTERNAL_STORAGE` **不会触发 mount namespace remount**
    （App 仍挂 `/mnt/runtime/default/emulated`，gid=1015, mask=6 → 读写都 `EACCES`）；
  - **走系统权限弹窗授权后**：`/storage/emulated` 挂载变 `gid=9997, mask=7`（write 视图）→
    **读 `/sdcard/Download`、写 `/sdcard/Download/...` 全部成功**（已实测）；
  - 所以：**Android 10 及以下可以读写公共目录**（需真实授权），之前"targetSdk>=30 时 scoped storage
    强制"的结论是**错误**的；Android 11+ 才需要 MANAGE_EXTERNAL_STORAGE；
  - App 专属外部目录（默认）**任何版本都免权限**。
- 宿主配置（必需，否则 WebView 拒绝访问明文回环）：
  - Android：`res/xml/network_security_config.xml` 只对 127.0.0.1/localhost 放行 cleartext +
    manifest `android:networkSecurityConfig`（另需 `requestLegacyExternalStorage="true"` 才能用公共目录）；
  - iOS：Info.plist `NSAppTransportSecurity → NSAllowsLocalNetworking = true`。
- 安全设计：只绑回环（iOS 用 `requiredInterfaceType = .loopback` + 连接来源校验）、随机端口、
  Origin 白名单（非法 Origin **静默断连**）、OTP 校验失败统一 **404**、两级连接限流、
  路径 canonical/软链校验、请求大小/头/超时限制、上传 `.part` 原子写、日志不记 OTP。
- **内存实测（真机，App 进程 RSS 峰值增量）**——README 已收录为示例：
  | 方式 | 105~110MB 文件 | 速度 | RSS 增量 |
  |---|---|---|---|
  | 分块 8MB×13 复用缓冲 + append（**首选**） | 920ms | 109 MB/s | +42.8MB |
  | File 直传（仅限磁盘文件场景） | 806ms | 131 MB/s | **+4.2MB** |
  | 一次性 `Uint8Array(100MB)` | 912ms | 110 MB/s | +275.3MB |
  | 整体生成后包装 `new File([buf])` | 698ms | 143 MB/s | 上传阶段 +0.6MB（生成峰值仍在） |
  → 真实场景主要是两个方向：**读**（用户选文件 → `Blob.slice` 分块加载进 WebView，
  别用 `arrayBuffer()` 一次性读）和**写**（WebView 生成数据 → **分块 + 复用 buffer** 写回磁盘，
  内存恒定 + `append` 断点续传）；File 直传只适用于"选文件后原样转发"这个少见场景；
  server 自身空闲开销仅 +0.5MB RSS / 0.13% CPU。
- 安全思路结论（用户提议"故意返回迷惑数据"）：**不做伪装**（拦不住真攻击者，还破坏 Range/CORS/
  调试），改为"默认拒绝 + 最小暴露面"（404 隐藏 + 静默断连），已实现并实测。
- 坑：JavaDoc 注释里手滑写 `*/` 导致注释提前结束、`android.util.Log` 没有 `debug()`
  （只有 `Log.d`）、NWConnection/NWListener 的队列必须是 **serial**（不能用 concurrent）。
- **2026-11-05 增强**（rootDir + WebSocket）：
  - `rootDir` 三种写法：不传 = App 专属外部目录 `/sdcard/Android/data/<pkg>/files/dataChannel`
    （无需权限）/ 相对路径 = App 私有目录 / 绝对路径 = 任意位置（受平台限制）；
  - **WebSocket server**：同端口 `/ws`（RFC6455 子集：帧解析/mask/分片重组/ping-pong/close，默认 echo），
    `ChannelInfo` 增加 `wsUrl`/`wsClients`/`webSocketEnabled`；`start({ wsEcho:false })` 关闭 echo。
  - **WS 实测**：1MB 往返 45ms、10MB 往返 181ms（55 MB/s）、64KB 帧每帧 1.7ms（588fps）、空闲 CPU 0%。
  - 坑：Swift 里 internal 方法参数用 private 类型（`HTTPConnection`）→ 必须 `fileprivate`；
    Swift 单 target 不能混合 Swift 与 C/C++（见 C/C++ 调研文档）。
  - **iOS 连接挂起根因（已修）**：`accept()` 里创建的 `HTTPConnection` 是局部变量，`start()` 后
    立即被释放 → `[weak self]` 回调全落空，连接 ready 但永不处理请求。修复：server 用
    `httpHandlers` 数组强引用，`finish()` 调 `server.unregisterHandler(self)`。

### 5.10 capacitor-foreground-state（前后台状态，原名 capacitor-app-state）

- `getState()` → `{ isActive, state, changedAt, lastBackgroundAt, backgroundDuration }`；
  `stateChanged` 事件；`handle.remove()` 取消单个、`removeAllListeners()` 取消全部。
- **2026-11-07 改名**：`capacitor-app-state` → **`capacitor-foreground-state`**（目录/包名/iOS SPM 名
  `CapacitorForegroundState`/Android 包 `com.testionic.foregroundstate`/jsName `ForegroundState` 全部同步）。
- Android 用 `handleOnResume`/`handleOnPause`（只有 active/background）；
  iOS 用 4 条 UIApplication 通知（active/inactive/background，inactive 是过渡态）。
- 真机实测：HOME 切后台 → 事件 `background`；回前台 → 事件 `active` 且 `backgroundDuration=3232ms` ✓。
- 用途：配合 data-channel 在切后台时暂停/提示（iOS 后台 socket 会被挂起）。

### 5.11 capacitor-native-files（本地文件系统）

- **2026-11-07 大改（0.2.0）：URI → 真实绝对路径**（用户要求：Markdown 阅读器需要按目录结构拼路径遍历）。
  - 所有 API 参数由 `uri` 改为 **`path`（绝对路径）**；返回值也带 `path`。
  - Android：`java.io.File` 直接操作；选择器返回的 `content://` 由插件解析成路径
    （`primary:`/`home:`/卷 UUID:/MediaStore `_data`；云盘等无 1:1 路径的 provider → 跳过并返回 `unmapped`）。
  - iOS：`FileManager` + **security-scoped bookmark**；选择时把 URL 转 bookmark 按绝对路径存
    UserDefaults（**重启后仍有效**），操作时找**最长的已授权祖先路径** start/stop access，
    所以"拼出来的子路径"也能读写。
  - 新增 `checkAllFilesAccess` / `requestAllFilesAccess`（Android 11+ 打开
    `ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION`，≤10 走运行时权限；iOS 返回 `applicable:false`）、
    `getAppDirectories`（appFilesDir/appExternalFilesDir/apkPath/externalStorage/downloads/documents/
    pictures/dcim/movies/music/alarms/... ，iOS 为 home/documents/library/applicationSupport/caches/
    temporary/bundle/icloudDocuments，公共目录为 null）。
  - `createFolder` 改为接收**完整路径**（递归创建）；`deleteFolder` 默认只能删空目录、`recursive:true` 递归；
    `listFolder` 支持 `recursive`/`maxEntries`；`renameFolder` 返回**新路径**；新增 `getInfo`（path）。
  - 权限与错误：错误信息带 `NOT_FOUND`/`IS_A_DIRECTORY`/`NOT_A_DIRECTORY`/`TARGET_EXISTS`/
    `FILE_ALREADY_EXISTS`/`PATH_MUST_BE_ABSOLUTE`/`PERMISSION_DENIED`（附申请权限提示）等前缀。
  - 实测：**模拟器 Android 16 + 真机 Android 10** 都在 `/storage/emulated/0/Documents` 下
    createFolder/write/read/list/getInfo/rename/递归删除 全通过；autotest（App 私有目录全链路）ok:true；
    smoke PASS；iOS CI 绿（编译 + 模拟器 autotest）。
- **2026-11-08（0.3.0）：移除 `copyToAppStorage`**——data-channel 的 `rootDir` 已支持绝对路径，
  直接 `startHttp({ rootDir: 目标目录 })` 即可，复制这一步完全多余（用户提出）。
  方法数 14 → 13（iOS `pluginMethods` 同步删）；错误码 `COPY_FAILED`/`CANNOT_CREATE_DATA_CHANNEL_DIR`
  随之消失。文档改为推荐 `rootDir` 用法（native-files README、data-channel README/EXAMPLES）。
- **2026-11-08（0.4.0）：`getAppDirectories()` 拆成 14 个单条路径 API**（用户提出）：
  - 原因：一次返回所有路径时，只要一个路径就得多查全部；某个路径失败还会影响整体。
  - 现在每个方法只查一条：`getAppFilesDir` / `getAppCacheDir` / `getAppTempDir` /
    `getAppExternalFilesDir` / `getAppExternalCacheDir` / `getAppDocumentsDir` / `getSharedStorageDir` /
    `getDownloadsDir` / `getSharedDocumentsDir` / `getPicturesDir` / `getDcimDir` / `getMoviesDir` /
    `getMusicDir` / `getAppInstallPath`，统一返回 `{ path: string|null, reason? }`
    （`null` 时带 `NOT_APPLICABLE_ON_IOS` / `EXTERNAL_STORAGE_NOT_MOUNTED`）。
  - 去掉了一些冷门 key（alarms/notifications/podcasts/ringtones/nativeLibDir/appDataDir/appExternalRoot），
    iOS 侧删掉 `home/library/bundle/icloudDocuments`（可用 `getAppFilesDir` 等替代）。
  - 实测：真机 14 个 API 全部正确，单条耗时 2.3–28ms；模拟器 3.8–35ms；autotest ok:true
    （`baseSource: getAppExternalFilesDir`，顺带验证"失败回退到下一个 API"）。
  - README 新增：14 条路径的含义表（Android/iOS 对照）、「为什么选不了根目录/Download（Android 11+ SAF 限制）」、
    「申请权限没弹窗是正常的」三节。
- 其它 API：`pickFiles`（**多选**）/ `pickFolders`（**单选**，Android SAF 系统限制，iOS 为一致也单选）/
  `readFile`（base64，offset/length，单次 16MB 上限）/ `writeFile`（create|append|overwrite）。
- 文件夹多选结论：**Android 系统不支持**（`ACTION_OPEN_DOCUMENT_TREE` 只能单选），iOS 虽支持但统一单选。
- ~~2026-11-08 待写进 README 的两条实测结论（TODO）~~ → **已在 0.4.0 README 落地**：
  「为什么选择器选不了存储根目录 / Download？（Android 11+ 系统限制）」与
  「申请权限时"没弹窗"是正常的」两节（含 `adb shell appops set <pkg> MANAGE_EXTERNAL_STORAGE default` 复现命令）。
- **2026-11-08（0.5.0）：把冷门目录 API 补回来**（拆成单 API 后用不到不调即可，成本为零）：
  新增 `getAlarmsDir` / `getNotificationsDir` / `getPodcastsDir` / `getRingtonesDir` /
  `getAppDataDir` / `getAppExternalRootDir` / `getNativeLibDir` / `getLibraryDir` / `getIcloudDocumentsDir`
  （Android 专有的在 iOS 返回 `NOT_APPLICABLE_ON_IOS`，反之 `NOT_APPLICABLE_ON_ANDROID`；
  iCloud 未开启时 `ICLOUD_NOT_AVAILABLE`）。目录 API 14 → **23 个**，插件方法总数 **35**。
  实测：真机 2.3–14.8ms / 模拟器 4–52ms，全部路径正确；autotest ok:true；smoke PASS。
- **2026-11-08：验证 Capacitor 内置"文件 URL"（`Capacitor.convertFileSrc`）——结论：能用，但 Range 有 bug**
  - 生成 URL：Android `https://localhost/_capacitor_file_/<abs path>`；iOS `capacitor://localhost/_capacitor_file_/<abs path>`
    （与页面同源 → 不需要 CORS；实现见 `Bridge.CAPACITOR_FILE_START` / `CapacitorBridge.fileStartIdentifier`）。
  - 实测（真机 Android 10 + 模拟器 Android 16，Capacitor 8.6.0）：`fetch` 整文件 ✅、`<img>` ✅、`<script>` ✅；
    **Range 有 bug**：请求 `bytes=6-17` 时响应头 `Content-Range: bytes 6-17/30` 正确，
    但正文把 start 之后的内容全发回来（忽略 end），且 `Accept-Ranges` 不暴露
    （源码 `WebViewLocalServer` 的 range 分支只 skip(start) 不限长度，注释也标了 deprecated）。
  - 结论：图片/文本/脚本预览用 `convertFileSrc` 足够；**视频拖动/PDF 分页必须用 data-channel 的 HTTP**
    （有正确 206）或自己实现 scheme handler（iOS 只能在宿主注册 `WKURLSchemeHandler`）。
  - 测试页新增卡片「文件 URL（Capacitor 内置 convertFileSrc）」：fetch / Range / img / script / 一键自检 / 清理；
    autotest 断言 fetch+img+script（Range 只记录不判定），smoke 已加「一键自检」。
  - **README 第 7 节已写全**（用户要求）：三条路线对比（`convertFileSrc` / 自定义 scheme / 本地 HTTP）、
    `convertFileSrc` 的完整示例（图片/音频/文本/流式读/Markdown 阅读器场景）、
    Android 自定义 scheme 完整 handler（含 Range/CORS/白名单/LimitedStream）与 iOS `WKURLSchemeHandler`
    （必须自定义 `CAPBridgeViewController` 重写 `webViewConfiguration(for:)`）、7 条 Capacitor 8.6.0 实测坑
    （Range bug / 无 Accept-Ranges / `#`与`%` 需 encodeURIComponent / 无路径白名单 / iOS 不能注册 http(s) /
    fetch 自定义 scheme 受限 / 明文回环）、决策树。
  - 另：为对比而写的 app-local 自定义 scheme 实验代码放在 `.perf/SchemeTestPlugin.java.bak`（未入库，未注册）。
- **2026-11-08（native-files 0.5.1 / data-channel 0.1.1）：修两个真 bug + 性能实测**
  - **Bug 1（严重）**：`PluginCall.getLong()` 只接受 `Long` 类型的 JSON 值，而 JS 传小整数时 org.json
    解析成 `Integer` → **静默返回默认值**。后果：native-files 的 `readFile({offset,length})`
    **一直没生效**（永远返回整个文件）；data-channel 的 `maxBodyBytes` 参数同样被忽略。
    修复：两个插件各加 `readLong(call, key, default)`（从 `Number`/`String` 转换）。
  - **Bug 2（性能）**：`readFile` 分块读用 `FileInputStream.skip(offset)`，是 O(offset)；
    4MB/512KB 块实测只有 6.4MB/s。改用 `RandomAccessFile.seek()`（O(1)）→ 7.6MB/s。
  - **base64 桥性能实测**（真机 K30S / Android 10）：1MB 写 116ms/读 101ms（9.0/10.4 MB/s）；
    4MB 401/363ms（10.5/11.5）；8MB 784/728ms（**10.7/11.5 MB/s**）；64KB 19/21ms；1KB 9/6ms。
    JS 侧 `btoa` 8MB 471ms、`atob` 138ms → 端到端约 6.7MB/s。上限 16MB/次。
    对比 data-channel HTTP：上传 93MB/s、下载 322MB/s。
  - **官方 @capacitor/filesystem 8.1.5**（临时装包读源码 + 同条件基准，测完已卸载）：
    - 实现：`Directory` 枚举 + 相对 path（**无绝对路径**）；`readFile` 返回 base64；
      `writeFile({data})`；8.1.5 新增 `readFileInChunks({chunkSize},callback)` 原生推流；
      Android 写外部存储后 `MediaScannerConnection.scanFile`。
    - 性能：1MB 168/114ms（6.2/9.2）、4MB 398/419ms（10.5/10.0）、8MB 797/800ms（10.5/10.5）；
      **分块读 4MB 达 13.4MB/s**（比我们手动分块快）。整文件读写与我们基本持平。
  - README 新增「## 性能实测（base64 桥 vs 本地 HTTP）」：结论（≤16MB 走桥够用）+ 实测表 +
    与 data-channel / filesystem 对比 + 复现命令。
  - 顺手确认：**Capacitor 的 `_capacitor_file_` 可以读中文/空格路径**；文件名含 `#` 或 `%` 时
    必须按路径段 `encodeURIComponent`（`toFileUrl()` 已实测 200）。
- 与 data-channel 配合：`pickFiles` / `pickFolders` 拿到绝对路径 → `startHttp({ rootDir: <目录> })`
  → 用**相对 rootDir** 的 `path` 上传/下载（0.3.0 起不再需要复制文件）。

### 5.12 capacitor-cpp-bridge（C/C++ 桥模板）

- **定位**：不是功能插件，是**模板**——把 `WebView → native → 共享 C/C++ 核心` 打通；
  后续开发者往 `shared/core/` 加自己的 C/C++ 代码，再在两端的薄桥各加一个转发方法。
- **结构**：
  - `shared/core/include/cppcore.h`：`extern "C"` 纯 C 接口（Swift 可直接 import，JNI 可直接调）；
  - `shared/core/cpp_core.cpp`：**C++ 编译单元**（可用 STL）；`shared/core/c_core.c`：**纯 C 编译单元**；
  - `android/src/main/cpp/bridge.cpp`：JNI 薄桥（只转发 + 把错误转成 Java 异常）；
  - `ios/Sources/CppBridgePlugin/CppBridgePlugin.swift`：`import CppCore` 后直接调 C 函数；
  - `src/definitions.ts`：JS 类型（含 ⚠️ danger 标注）。
- **构建**：
  - Android：`externalNativeBuild` + CMake，`ndkVersion = 27.1.12297006`（本机已装），
    ABI = arm64-v8a / armeabi-v7a / x86_64，`-DANDROID_STL=c++_static`；CMake 用
    `${CMAKE_CURRENT_LIST_DIR}/../../../../shared/core` 引用**模块外**源码（实测可行）；
  - iOS：SPM 拆两个 target（SwiftPM 不能混语言），`CppCore` 的 path 直接指向 `shared/core`，
    包级 `cxxLanguageStandard: .cxx17`（**不要用 `unsafeFlags`**，调研文档那处已更正）；
  - `cap sync` 会自动把插件写进 `android/capacitor.settings.gradle` 与 `ios/App/CapApp-SPM/Package.swift`。
- **示例 API**：`getCoreInfo`（buildInfo: platform/compiler/arch/cxx）、`add`（C++）、`cAdd`（纯 C）、
  `cStrlen`（C，UTF-8 字节数）、**句柄 API**（⚠️ danger）：`allocBuffer/fillBuffer/sumBuffer/freeBuffer`
  + `getBufferStats`（用于发现忘记 free）。
- **句柄语义**：handle = native 指针数值；必须 free；进程重启失效；重复 free 返回 `freed:false`；
  native 侧用 `Map<handle,size>` 记录，用于统计与双重释放保护（不做 GC）。
- **踩过的坑**：
  - `PluginCall.getLong()` 只认 `Long`（JS 小整数是 `Integer`）→ Java 侧统一用 `readLong()` 读句柄/大小；
    iOS 侧用 `call.options[key] as? NSNumber` 读（`getData()` 在 Capacitor 8 上不存在，`JSObject` 是 `[String: JSValue]`）。
  - 插件目录没有 `package-lock.json` 时 `npm ci` 会失败 → 先在插件目录 `npm install` 生成锁文件。
- **实测**：真机（aarch64）`loaded:true`、buildInfo `clang 18.0.2 / C++17`、add/cAdd 都 42、
  4MB fill 6.7ms / sum 4.8ms；模拟器（x86_64）fill 10.7ms / sum 9.3ms；autotest `ok:true`、smoke PASS。
- **CI 验证**：iOS CI 全绿（`macos-26` 上 SPM 编译 `CppCore`（C++ + 纯 C）+ Swift 桥 → 模拟器 autotest）。
  途中遇到 **`Cordova.xcframework.zip` 从 GitHub Release 下载偶发 504**（`badResponseStatusCode(504)`），
  与代码无关；workflow 已加「Resolve Swift packages (retry on CDN flake)」步骤（最多 4 次、间隔 25s），
  并把 `error:` 后续 6 行抛成 annotation（否则 annotation 只显示第一行、看不到真正原因）。
- **`c++_static` vs `c++_shared`**：本模板只有一个 .so → 用 static（APK 少一个 .so、无运行时依赖）；
  一个 App 里有多个 C++ 库时改 shared，避免 C++ 运行时重复。

## 6. Capacitor 8 插件开发手册（要点）

### 6.1 包结构（每个插件）

```
plugins/<name>/
├─ package.json        # 必须有 "capacitor": {"android":{"src":"android"},"ios":{"src":"ios"}}
├─ tsconfig.json       # outDir dist/esm，files: ["src/index.ts"]
├─ Package.swift       # iOS SPM 包（名字必须=CLI 推导名，见 6.3）
├─ src/{definitions.ts, index.ts, web.ts}
├─ android/{build.gradle, settings.gradle, gradle.properties}
│  └─ src/main/java/com/testionic/<pkg>/XxxPlugin.java
└─ ios/Sources/XxxPlugin/XxxPlugin.swift
```

### 6.2 JS 侧

```ts
// index.ts
const Xxx = registerPlugin<XxxPlugin>('Xxx', {
  web: () => import('./web').then((m) => new m.XxxWeb()),
});
```
`addListener` / `removeListener` 是 Capacitor 桥内置的，**不需要写进原生 pluginMethods**（本项目的 `verify-ios.mjs` 已把它们加白名单）。

### 6.3 Capacitor CLI 的识别规则（踩过的坑）

- `package.json` 必须有 `capacitor` 字段，否则 CLI 不把它当插件。
- Java 类里 **`package xxx.yyy;` 和 `@CapacitorPlugin(...)` 必须顶格写**（不能有缩进），
  CLI 用正则 `^@(?:CapacitorPlugin|NativePlugin)[\s\S]+?class (\w+)` + `^package ([\w.]+);?$` 找类名/包名。
- Gradle 模块名 = 包名去掉 `@`、`/` 换 `-`（如 `@scope/foo` → `scope-foo`）。
- **iOS SPM 包名 = CLI 从 npm 包名推导**（只有首字母和分隔符后大写）：
  `capacitor-native-statusbar` → `CapacitorNativeStatusbar`；`capacitor-set-force-dark` → `CapacitorSetForceDark`。
  Package.swift 的 `name` 必须一致，否则 `CapApp-SPM` 引用不到（CI 会红）。
- 插件的 `dist/` 不入库（.gitignore）。**先构建插件再构建应用**：本地/CI 都用 `npm run build:plugins`。
- 插件里 `android/build.gradle` 用 `project.hasProperty(...) ? rootProject.ext.xxx : 兜底值` 取 SDK/依赖版本，Java 21。

### 6.4 Android 实现要点

- 类骨架：
  ```java
  @CapacitorPlugin(name = "Xxx")
  public class XxxPlugin extends Plugin {
      @PluginMethod
      public void someMethod(PluginCall call) { ... call.resolve(ret); /* 或 call.reject(...) */ }
  }
  ```
- **线程**：插件方法跑在名为 `CapacitorPlugins` 的后台线程。所有 View / WebView 操作必须切主线程：
  `getActivity().runOnUiThread(...)` / `getBridge().executeOnMainThread(...)` / `webView.post(...)`。
  特别地，`WebView.getSettings()` 在非主线程调用会直接崩 App（set-force-dark 踩过）。
- 事件：`notifyListeners("eventName", data)`；生命周期钩子：`handleOnStart / handleOnConfigurationChanged / load()`。
- 页面加载钩子：`getBridge().addWebViewListener(new WebViewListener(){ onPageLoaded / onPageCommitVisible })`；
  在页面里执行 JS：`getBridge().getWebView().evaluateJavascript(js, null)`（主线程）。
- 布局/insets 事实：窗口从 y=0 开始，DecorView 用 padding 把内容顶到状态栏下（真机 90px / 模拟器 128px）；
  自绘覆盖状态栏的色块需要 `topMargin=-paddingTop` + `setClipToPadding(false)`。

### 6.5 iOS 实现要点

```swift
@objc(XxxPlugin)
public class XxxPlugin: CAPPlugin, CAPBridgedPlugin {
    public let identifier = "XxxPlugin"
    public let jsName = "Xxx"
    public let pluginMethods: [CAPPluginMethod] = [
        CAPPluginMethod(name: "someMethod", returnType: CAPPluginReturnPromise)
    ]
    @objc func someMethod(_ call: CAPPluginCall) { call.resolve([...]) }
}
```
- `pluginMethods` 里方法名必须与 `@objc func` 一致；`@objc(XxxPlugin)` 必须有。
- 线程同样要 `DispatchQueue.main.async`。
- 常用：`bridge?.viewController`（可 cast 成 `CAPBridgeViewController`，有 `setStatusBarStyle(_:)`）、`bridge?.webView`；
  `overrideUserInterfaceStyle` 可强制亮/暗；监听主题变化可用隐藏 UIView 子类重写 `traitCollectionDidChange` 或 `layoutSubviews`。
- JS console → 原生日志由 `CAPLog.print`（`print()`）转发；CI 用 `simctl launch --console-pty` 抓 stdout。

## 7. 构建 / 部署 / 验证命令

```powershell
# 一键：build:plugins → vite build → cap sync → gradlew assembleDebug → install → launch
npm run android:deploy                         # 自动选设备（优先模拟器）
npm run android:deploy -- -Device 32e93a6d     # 指定设备（npm 透传参数）

# 双端冒烟测试（真机 + 模拟器，CDP 驱动，输出 PASS/FAIL）
npm run verify:android

# iOS 静态检查（本机可跑）
npm run verify:ios

# 单独构建所有插件 / web
npm run build:plugins
npm run build
```

- 改 Java 后不需要 cap sync，直接重新 gradle（`npm run android:deploy` 会全做）。
- 改插件 TS 后：`npm run build:plugins` → 再 `npm run build`。
- 增删插件 / 改 package.json 的 `capacitor` 字段后：`npx cap sync`（android 与 ios）。

### 自动化测试体系（已搭好，别重复造）

- **Android 冒烟**：`verify-android.ps1` 每台设备 `adb forward tcp:93xx localabstract:webview_devtools_remote_<pid>`，
  `webview-eval.mjs --port <p> --file scripts/smoke-test.js`；smoke-test 在页面里 DOM 点按钮、读 `<pre>` 文本断言。
  注意：只有 debug 包支持 CDP；`webview-eval.mjs` 有 30s 超时（**不能 unref**，否则进程提前退出）。
- **iOS CI**（`.github/workflows/ios.yml`，公开仓库免费跑）：
  `npm ci` → `build:plugins` → `VITE_AUTOTEST=1 npm run build` → `cap sync ios` → `verify:ios` →
  `xcodebuild -project ios/App/App.xcodeproj -scheme App ... CODE_SIGNING_ALLOWED=NO` →
  起模拟器、`simctl launch --console-pty`、抓日志、断言 `PLUGIN_AUTOTEST_RESULT` 与 `"ok":true`、截图上传 artifact。
- **autotest**（`VITE_AUTOTEST=1` 构建后 App 自动跳 `#/plugin-test?autotest=1`）跑 4 个插件的自检并
  `console.log('PLUGIN_AUTOTEST_RESULT ' + JSON.stringify(results))`（Capacitor 会转发到原生日志）。
- GitHub 查询状态：未认证 API 有频率限制（偶尔 403）；日志需要登录。可用 workflow badge 快速看红绿：
  `https://github.com/Cinichengbuweikong/tmp_testionic/actions/workflows/ios.yml/badge.svg?branch=main`

## 8. 踩坑与关键实测结论（速查）

| # | 问题 | 结论/解法 |
| --- | --- | --- |
| 1 | JDK 17 vs Capacitor 8 要求 21 | gradlew 必须用 JBR 21（deploy 脚本已处理） |
| 2 | MIUI 拦截 `adb install` | `INSTALL_FAILED_USER_RESTRICTED` → 开发者选项开「USB 安装」 |
| 3 | 插件 `dist/` 不入库 | CI/本地必须先 `npm run build:plugins`，否则 Vite 解析不到入口 |
| 4 | Swift 包名推导 | `Package.swift` name 必须等于 CLI 推导名（见 6.3），静态检查可提前发现 |
| 5 | 插件方法不在主线程 | View/WebView 操作必须切主线程，否则 `CalledFromWrongThreadException` 崩 App |
| 6 | `setStatusBarColor` 无效 | Android 15+ 忽略；MIUI 12 也无效 → 自绘 DecorView 顶部色块（负 margin + clipToPadding=false + bringToFront） |
| 7 | MIUI 图标亮暗被覆盖 | MIUI 按背景色自动对比度，无视 `LIGHT_STATUS_BAR`（dumpsys 已确认标志写入；官方插件同环境下也无效，像素对比 0/5320） |
| 8 | MIUI WebView 不报 prefers-color-scheme | `Configuration` 是 night 但 `matchMedia(dark)=false` → 靠 set-force-dark 注入 `data-theme` |
| 9 | MIUI forceDark 反色灾难 | `setForceDarkAllowed(false)` 即可关掉；页面恢复 CSS 真实颜色 |
| 10 | 老 WebView 无安全区 env() | WebView 87 的 `env(safe-area-inset-top)=0px`（133 返回 49px）→ 用 to-edge 注入的 `--safe-area-inset-*` |
| 11 | Capacitor 默认内容在状态栏下 | `SystemBars` 插件给 DecorView 加 padding（WebView<140 或页面无 viewport-fit=cover 时）→ to-edge 插件接管 insets 监听器 |
| 12 | `onConfigurationChanged` 旋转也会触发 | 事件去重（只有 isDark/insets 真变化才派发） |
| 13 | CDP 评估挂起 | WebSocket 连接时 app 被杀；webview-eval 加 30s 超时；MIUI 会杀后台进程（`has died: cch CRE`） |
| 14 | 官方 status-bar 的 `getInfo().overlays` 误导 | 它只读 `SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN`，不代表 WebView 真铺到状态栏下（实际内容在状态栏下方） |
| 15 | MIUI 手势模式假报导航栏 insets | `getSystemWindowInsetBottom`/`getStableInsetBottom` 都报 130px，但窗口实际铺满 → API29 用 `getWindowVisibleDisplayFrame()` 反推 |
| 16 | `Plugin.getConfig()` 是插件私有配置块 | 只含 `plugins.<id>` 节点，读不到全局 appName → 用 application label；`Plugin.getAppId()` 基类自带 |
| 17 | MIUI `getMode()` 返回瞬时刷新率 | 设置 90Hz 时 `getMode()/getRefreshRate()` 报 50（智能刷新率动态降档）；用户档位存 `Settings.System` 的 `user_refresh_rate`（MIUI）/ `peak_refresh_rate`（Android 11+，@hide 常量，用字符串键读） |
| 18 | iOS 26 移除 deprecated API | `UIStatusBarManager.statusBarFrame` 在 iOS 26 SDK 标记 **obsoleted（编译期就报错）**，`windowScene.interfaceOrientation` 同理 → 状态栏高度改用 `safeAreaInsets.top`（两者本就相等），旋转角改用 `UIDevice.orientation` |
| 19 | autotest 断言字段名与 API 结构脱节 | `statusBar.heightPx`（旧扁平结构）vs `statusBar.px.height`（现结构）；Android 冒烟是文本断言测不出，只有 iOS CI autotest 能抓 → 改 API 结构时同步改 autotest |
| 20 | CI 日志拿不到时怎么诊断 | 公开仓库无 token 拉不到 logs/artifact（403）；让仓库 owner 建 PAT（读权限即可）→ 下载 run logs zip 与 artifact（sim-console.log 里有完整 PLUGIN_AUTOTEST_RESULT，注意步骤日志 2000 字符截断，artifact 里的完整） |
| 21 | cutout 数据「看起来像错的」 | `boundingRects` 的 left/top/right/bottom 是**矩形四边坐标**（不是到边距离）；系统给的是**挖孔安全区矩形**（会贴屏幕边），真实圆孔在内部、看起来不贴边；横屏时坐标系换成 2400×1080（y=939~1080 即贴近底边）→ 已加 width/height/centerPx/centerCss 让数据自解释（960f52a） |

设备实测数据（真机 M2007J3SC / MIUI 12 / WebView 87）：

- WebView bounds 默认 `[0,90][1080,2180]`（模拟器 `[0,128][1080,2274]`）
- 系统深色模式：`cmd uimode night` = yes；App `Configuration` 含 night
- `matchMedia('(prefers-color-scheme: dark)')` = **false**（MIUI）；模拟器 = true
- 状态栏：蓝底→白图标、白底→深图标；`vsysui=...LIGHT_STATUS_BAR`（dark 样式时）
- to-edge enable 后：真机 `[0,0][1080,2180]`，insets `{top:33}`；模拟器 `[0,0][1080,2400]`，`{top:49,bottom:48}`

## 9. 网络与 CI

- GitHub 仓库公开：`https://github.com/Cinichengbuweikong/tmp_testionic`
- iOS workflow 每次 push 自动跑（约 8~10 分钟，免费）；本地 `git push` 用 GCM 凭据（浏览器弹窗授权）。
- 未认证 GitHub API 约 60 次/小时/出口 IP，注意限流；失败时改用 badge SVG 或让用户看网页。
- 国内网络：npm 官方源可用；Android Maven 已配国内镜像；模拟器 WebView 与系统镜像已缓存。

## 10. 当前状态 / 未完成事项

- ✅ capacitor-system-info（13 个独立只读 API）：iOS CI 全绿；Android 双端实测通过。
  `getCutoutInfo()` 已增强（width/height + centerPx/centerCss，960f52a）。
- ✅ capacitor-fullscreen（沉浸式全屏）：iOS CI 全绿（59a9e64）；Android 双端截图验证通过。
- ✅ capacitor-native-rotation **0.2.0**（原 capacitor-rotation-listener 改名）：新增
  `lock/unlock/getLock` 主动方向控制（视频全屏播放场景）。真机实测：lock(landscape) → 横屏
  （截图 2400×1080、rotation landscape/90）；unlock → 竖屏 portrait/0。**iOS CI 全绿**（65eac4c）。
  坑：iOS 的 `requestGeometryUpdate` 是 **UIWindowScene** 的方法（走 `view.window?.windowScene`），
  不是 UIViewController 的。
- ✅ capacitor-native-statusbar **0.2.0**：修复暗色模式 force dark 导致白色失效/橙色偏暗——
  给自绘色块单独 `setForceDarkAllowed(false)`；实测 白色→rgb(228,232,227)、橙色→精确 #FF5722。
- ✅ **capacitor-data-channel**（二进制数据通道）：本地 HTTP + WebSocket Server 大文件/实时流传输；
  真机实测 File 上传 105.8MB **806ms/131MB/s、内存 +4.2MB**；WS 10MB 往返 181ms/55MB/s、
  64KB 帧 1.7ms/588fps、空闲 CPU 0%；rootDir 支持默认/相对/绝对路径（Android 10 公共目录受
  scoped storage 限制，已验证并给出明确错误）；Range/404/CORS 全通过；双端冒烟 PASS。
  **iOS CI 待定**：Swift 编译错误（fileprivate）已修（198c1b6），运行验证待测（详见 5.9 节）。
- ✅ **capacitor-foreground-state**（前后台状态，原 `capacitor-app-state`，2026-11-07 改名）：真机实测
  HOME 切后台/回前台事件与 `backgroundDuration=3232ms` 全通过；iOS CI 待验证（详见 5.10 节）。
- ✅ **capacitor-native-files**（本地文件系统，新增）：11 个 API；真机验证方法注册与
  `getInfo` 无效 URI 行为；选择器为系统 UI 需手动验证；iOS CI 待验证（详见 5.11 节）。
- 📄 **C/C++ 插件调研文档**：`docs/capacitor-cpp-bridge-research.md`（Android NDK+CMake / iOS SPM
  双 target / 零拷贝 / 坑清单 / 推荐实现顺序），后续按文档实现 `capacitor-cpp-bridge` 模板。
- ✅ capacitor-keyboard-avoiding（键盘避让）：真机实测键盘事件与补差逻辑全通过
  （键盘弹出 height 337.45css/928px、enable 无双重缩小、关闭事件正常）；双端冒烟 PASS；
  **iOS CI 全绿**（e4a1fe0 attempt 2；attempt 1 是模拟器 flaky——App 未启动、console 为空，
  重跑即过，遇到了就重跑）。
- ⚠️ **未提交**：`src/assets/base.css`（`--vt-c-black: #202020`；暗色 `--color-background: var(--vt-c-black)`，
  原来 debug 用的 `red` 已替换）。用户倾向保留，待其确认后提交。
- 真机（`32e93a6d`）为 MIUI 手势模式（无底部导航栏）；模拟器（`emulator-5554`）按需启动
  （2026-11-05 晚被用户关闭，需要时重新启动）。
- 遗留可选任务：MIUI 状态栏图标强制控制（未攻破）；iOS 上 data-channel 的 WebView fetch 是否
  受 ATS/混合内容限制（已加原生 self-test 区分，待 CI 结果确认）。
- 🔴 **用户反馈（2026-11-05 晚）**：简单查看后认为"还是有问题的，各种地方都要改一下"，
  但**未列出具体问题**，且当天已疲劳暂停。**下次恢复第一件事：请用户指出具体问题点，
  逐条确认后再改**（不要自行猜测大改）。可能涉及：data-channel 的 rootDir/WS 文档与行为、
  foreground-state（原 app-state）/ native-files 的 API 细节与 README、测试页/冒烟脚本的断言等。

> **2026-11-07 进展**：data-channel 已按用户要求完成 6 轮加固（职责收敛 → OTP 鉴权 + 双 server
> → 逐条 OTP + 协议 → 批量 OTP → 性能基准 + 安全讨论 → 可续传上传 + 结构化错误），
> 真机/模拟器/iOS CI 全绿；`capacitor-app-state` 已改名 `capacitor-foreground-state`。

## 11. 新对话快速恢复 checklist

1. 让我读 `HANDOFF.md`（本文件）+ 需要的插件 README；
2. 确认设备：`adb devices`（真机 `32e93a6d` / 模拟器 `emulator-5554`，没开就按第 3 节启动）；
3. 改完代码后 `npm run android:deploy`（装到真机/模拟器），`npm run verify:android` 跑冒烟；
4. 涉及 iOS：`npx cap sync ios` + `npm run verify:ios`，然后 `git push` 看 CI；
5. 新插件：复制 `plugins/capacitor-native-basics` 结构，按第 6 节规则命名与实现。

---

## 12. 2026-12-05 全插件 README / HANDOFF 复查（Android 静态问题）

**结论先说**：20 个插件的 README 里**没有"待修的 Android 静态问题清单"**。
README 里记录的 Android 内容分两类，都已处理完：

1. **已修复的 bug 复盘**（保留作资料，不是待办）：`native-statusbar` 的 force dark 反色 / 旋转
   Insets 缓存、`cpp-bridge` 的 JNI 坑、`native-files` 的 Capacitor Range bug、`linux` 的
   exec/ANSI/网络问题等；
2. **设计限制**：绝大多数是 `（iOS）` 专属（iOS 没有等价能力），不是 bug。

真正还挂着"未修"清单的是 `HANDOFF.md §5 / §测试视角审计` 和
`plugins/capacitor-linux/README.md §4.3（仍存在）/ §4.5（决定不修）`。本轮从中修了两个
仍然存在、修复成本低的问题：

| 问题 | 修复 |
|---|---|
| 控制台 socket（`/dev/ttyAMA0`）连不上时，`start()` 仍等满 `bootTimeout`（默认 180s）才超时 | `startPumps()` 直接抛 `CONSOLE_UNAVAILABLE`；`start()` 捕获后置 `ERROR` + 杀 QEMU + 立即抛出。用户从"卡 3 分钟"变成"秒级报错" |
| `fetch-ish-ios-runtime.sh` 复用 `ios/ish-vendor` 时不校验 `ISH_COMMIT`，指定新 commit 也会静默构建旧引擎 | 复用前 `git rev-parse HEAD` 校验；不匹配直接报错并提示 `rm -rf ios/ish-vendor`（之前只在 README 里靠人记） |

**仍然保留（评估后决定不动，理由见 README §4.3/§4.5）**：
`start()` 准备阶段不可取消、每代 start 的 socket/pump/latch 共享、`stop()` 的 poweroff 写在
console 上、`reset()` 不等 QEMU 完全退出、`getInfo()` 的 bridge 线程 I/O、exec 单次 ~2.5s、
`fetch-linux-runtime.py` 先删后建（构建期，重跑即可）。

**本轮回归**：

- `npm run audit:plugins`：20 个插件，`未发现结构性问题`；
- `npm run verify:ios`：全部通过；
- Android 真机 `VITE_AUTOTEST_ONLY=final`：全绿（UTF-8/ANSI/按键/apk/端口转发/中断/
  stop-during-exec/大输出截断）；
- CI（push 后）见 GitHub Actions。

---

## 13. 2026-12-05 插件包名统一（去掉 testionic）

所有插件的 Android 包名 / Gradle namespace / JNI 符号 / iOS 队列 label 全部从
`com.testionic.*` 改成 **插件名**（npm 包名去掉连字符），例如：

| 插件 | 旧包名 | 新包名 |
|---|---|---|
| capacitor-back-button | `com.testionic.backbutton` | `capacitorbackbutton` |
| capacitor-linux | `com.testionic.linux` | `capacitorlinux` |
| capacitor-native-rotation | `com.testionic.rotation` | `capacitornativerotation` |
| capacitor-secure-storage | `com.testionic.securestorage` | `capacitorsecurestorage` |
| （其余同理，20 个插件） | | |

要点：

- Java 源码目录用 `git mv` 移动（`android/src/main/java/com/testionic/<x>` → `<新名>`），历史保留；
- `build.gradle` 的 `namespace`、`AndroidManifest` 里的 service 类名、`KeepaliveService` 的
  ACTION 字符串、`bridge.cpp` 的 JNI 符号（`Java_com_testionic_*` → `Java_capacitor*`）同步改；
- 5 个插件原来用的是模板占位 `com.myplugin.hello`，一并改成自己的名字；
- `capacitor.plugins.json` 由 `npx cap sync android` 重新生成（未入库）；
- iOS：只有串行队列 label（`com.testionic.capinux.*`）和 secure-storage 的 Keychain service
  改到新前缀，Swift 类名/模块名不变；
- **宿主 App 的 `applicationId`（`com.myapp.testionic`）不动**——那是 App 自己的包名，
  与插件无关；文档里出现的 `com.myapp.testionic` 都是指宿主 App。

顺带修的两个测试脚本问题（与改名无关，但会挡住回归）：

- `scripts/smoke-test.js`：页面现在有 3 个 `<pre>`，脚本原来取第一个（Python 面板），
  改成取 `pre.output`；「一键自检」改成 `clickAndWait`（异步操作 900ms 不够）。
- 全量 autotest 的 linux 段：`exec('read name; ...')` 依赖 tty stdin，但 exec 从
  2026-12-04 起走 9p 文件通道、**不共享 tty**，改成验证控制台 shell 的 stdin 回声。

**回归**：

- 真机全量 autotest：`ok:true`（25 个插件全部注册成功）；
- 模拟器 `npm run verify:android`：**PASS**；
- 真机 `verify:android`：仅 `fileUrl` 失败，原因是 **Android 10 + targetSdk 36** 下
  `requestLegacyExternalStorage` 失效、又不存在 `MANAGE_EXTERNAL_STORAGE`，
  写 `/storage/emulated/0/Documents` 必然 EACCES（环境限制，与本轮改动无关）；
- Android `assembleDebug` 通过；`npm run verify:ios` / `tsc --noEmit` 通过；CI 见 Actions。

---

## 14. 2026-12-05 跨平台错误码审计（新增自动检查）

起因：`native-files.readFile` 在 Android 返回 `NOT_A_FILE`、iOS 返回 `NOT_FOUND`，
而 README 的错误码表写的是 `NOT_FOUND` / `IS_A_DIRECTORY` —— 典型的"两份实现漂移"。

**修复**：

- `native-files`：Android `readFile` 拆成 `NOT_FOUND`（不存在）/ `IS_A_DIRECTORY`（是目录）；
  iOS 补上目录检查（之前读目录会落到通用错误）。
- `python`：Android `exec` / `run` 增加会话预校验（`SESSION_NOT_FOUND`，与 iOS 一致，
  以前会被包成 `PYTHON_EXEC_FAILED`，`run` 甚至会先 resolve 再发 `sessionError`）；
  `initialize` 的 `PYTHON_START_FAILED` 改为 `PYTHON_INIT_FAILED`（与 iOS 一致）；
  README 补了"错误码速查"表。

**新增自动检查 `npm run audit:errors`**（`scripts/audit-error-codes.mjs`）：

- 按**方法**切开 Android/Swift，收集 `call.reject("CODE: ...")` / `call.reject(msg, "CODE")` /
  `throw XxxError("CODE: ...")` 里的错误码，对比同名方法两端是否重叠；
- 完全没有交集 → ⚠️（`--strict` 时 exit 1）；部分交集 → 提示；一端无码（helper 产生）→ 跳过；
- 已知的"同名但语义不同"用脚本内 `ALLOW` 白名单标注原因（目前只有 `linux.restart`）；
- 已串进 `npm run audit:plugins`（非 strict），CI 需要更严格时加 `--strict` 即可。

**回归**：真机 `exec(bad session)` / `run(bad session)` → `SESSION_NOT_FOUND`；
`native-files` 三种情况（缺失/目录/正常）验证通过；`npm run audit:plugins` 通过；
`verify:android`（模拟器）PASS；CI 见 Actions。

