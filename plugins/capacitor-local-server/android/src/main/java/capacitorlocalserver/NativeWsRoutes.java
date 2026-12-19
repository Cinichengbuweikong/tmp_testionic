package capacitorlocalserver;

/**
 * ============================================================================
 * **模板扩展点：你的原生 WebSocket 路由都写在这里**
 * ============================================================================
 *
 * 和 {@link NativeRoutes}（HTTP）对称：插件只提供 WebSocket 服务的骨架，业务路由由使用者在这里添加。
 *
 * ## 怎么加一条路由
 *
 * ```java
 * registry.addNative(
 *     "my.ws",                 // 路由 id（唯一，JS 侧用它开关路由）
 *     "/ws/my/:room",          // 路径：支持 :param 与结尾 *
 *     "说明文字（会出现在 listWsRoutes()）",
 *     (req, conn) -> {
 *         conn.sendText("welcome " + req.param("room"));
 *         WsMessage message;
 *         while ((message = conn.receive()) != null) {   // 阻塞读下一条消息
 *             conn.sendText(message.text());             // 回显文本
 *         }
 *     }
 * );
 * ```
 *
 * ## 拿到请求 / 收发消息
 *
 * - 握手信息：`req.path()` / `req.query()` / `req.query("k")` / `req.header("k")` /
 *   `req.headers()` / `req.params()`（`:param`）/ `req.remoteAddress()` / `req.routeId()`
 * - 读：`conn.receive()` 阻塞返回 {@link WsMessage}（文本 `text()` / 二进制 `body()`），
 *   连接关闭返回 `null`。自动处理分片、ping/pong、close。
 * - 写：`conn.sendText(String)` / `conn.sendBinary(byte[])`（线程安全，返回是否成功）；
 *   `conn.close(code, reason)` 主动关闭。
 * - 转交 JS：`conn.forwardToJs()` 阻塞到连接关闭；之后每条消息派发 `wsMessage` 事件。
 *
 * ## 注意
 *
 * - 处理函数跑在**独立工作线程**（每个连接一个），可以放心阻塞在 `receive()` 上；
 * - 处理函数返回时连接还开着的话，服务端会帮你 `close(1000)`；
 * - 每条连接只应由处理函数自己调用 `receive()`（不要在别的线程里并发读）；
 * - 原生路由**不能从 JS 删除**，只能 `setWsRouteEnabled` 开关。
 *
 * iOS 侧对应文件：`ios/Sources/LocalServerPlugin/NativeWsRoutes.swift`（保持两边路由一致）。
 */
final class NativeWsRoutes {

    private NativeWsRoutes() {
    }

    /** 插件加载时调用一次；重复的 id / path 会抛异常，被 `load()` 捕获并记日志（该路由不生效，但不会崩 App）。 */
    static void register(WsRouteRegistry registry) {
        // ------------------------------------------------------------ 示例 1：文本 / 二进制回显
        registry.addNative(
            "ws.echo",
            "/ws/echo",
            "回显：文本帧原样返回文本，二进制帧原样返回二进制",
            (req, conn) -> {
                WsMessage message;
                while ((message = conn.receive()) != null) {
                    if (message.isText()) {
                        conn.sendText(message.text());
                    } else {
                        conn.sendBinary(message.body());
                    }
                }
            }
        );

        // ------------------------------------------------------------ 示例 2：路径参数 + 连接即问候
        registry.addNative(
            "ws.hello",
            "/ws/hello/:name",
            "连接后先发一条问候（演示 :param / query），之后把文本消息加 echo: 前缀返回",
            (req, conn) -> {
                String lang = req.query("lang");
                conn.sendText("hello " + req.param("name") + (lang == null ? "" : " (" + lang + ")"));
                WsMessage message;
                while ((message = conn.receive()) != null) {
                    if (message.isText()) {
                        conn.sendText("echo: " + message.text());
                    } else {
                        conn.sendText("echo: [binary " + message.bytes() + " bytes]");
                    }
                }
            }
        );

        // ------------------------------------------------------------ 示例 3：握手信息（请求头 / query / 参数）
        registry.addNative(
            "ws.info",
            "/ws/info",
            "连接后发一条 JSON：握手请求的 method/path/query/headers/params/remoteAddress",
            (req, conn) -> {
                conn.sendText(
                    Json.object(
                        "from",
                        "native",
                        "routeId",
                        req.routeId(),
                        "method",
                        req.method(),
                        "path",
                        req.path(),
                        "url",
                        req.url(),
                        "query",
                        req.query(),
                        "headers",
                        req.headers(),
                        "params",
                        req.params(),
                        "remoteAddress",
                        req.remoteAddress(),
                        "connectedAt",
                        req.connectedAt()
                    )
                );
                // 保持连接打开，直到客户端关闭（或收到一条消息后回显它）
                WsMessage message;
                while ((message = conn.receive()) != null) {
                    if (message.isText()) {
                        conn.sendText("echo: " + message.text());
                    } else {
                        conn.sendBinary(message.body());
                    }
                }
            }
        );

        // ------------------------------------------------------------ 示例 4：转交给 JS（通配）
        //
        // 所有 /ws/js/... 的连接都转交给 WebView 里的 JS：
        // wsConnection → wsMessage… → wsClose；JS 用 wsSend / wsCloseConnection 操作连接。
        registry.addNative(
            "ws.js",
            "/ws/js/*",
            "转交给 JS 处理（wsConnection / wsMessage / wsClose 事件）",
            (req, conn) -> conn.forwardToJs()
        );
    }
}
