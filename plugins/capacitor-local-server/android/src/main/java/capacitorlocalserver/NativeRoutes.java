package capacitorlocalserver;

import android.os.Process;
import android.os.SystemClock;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * ============================================================================
 * **模板扩展点：你的原生 API 路由都写在这里**
 * ============================================================================
 *
 * 这是一个"插件模板"：本插件本身只提供静态服务、API 服务的骨架与 JS 转发能力，
 * 真正的业务接口由**使用者在原生侧**继续添加——也就是在这个文件里加路由。
 *
 * ## 怎么加一条路由
 *
 * ```java
 * // 方式 1：直接响应（最常见）
 * registry.addNative(
 *     "my.hello",            // 路由 id（唯一，JS 侧用它开关路由）
 *     "GET",                 // 方法：GET/POST/PUT/PATCH/DELETE/HEAD/OPTIONS/ANY
 *     "/api/my/hello",       // 路径：支持 :param 与结尾 *
 *     "说明文字（会出现在 listRoutes()）",
 *     (req, res) -> res.sendJson(Json.object("ok", true))
 * );
 *
 * // 方式 2：先处理后决定交给 WebView 里的 JS
 * registry.addNative("my.mixed", "ANY", "/api/my/mixed", "原生判断后转交 JS", (req, res) -> {
 *     if ("native".equals(req.query("mode"))) {
 *         res.sendText("handled by native");
 *         return;
 *     }
 *     res.forwardToJs();   // 阻塞等待 JS 的 respondToRequest（超时自动 504）
 * });
 * ```
 *
 * ## 拿到请求 / 写出响应
 *
 * - 请求：`req.method()` / `req.path()` / `req.query("k")` / `req.header("k")` /
 *   `req.params()`（`:param`）/ `req.body()` / `req.bodyText()` / `req.bodyBase64()`
 * - 响应：`res.sendJson(String)` / `res.sendText(String)` / `res.send(byte[])` /
 *   `res.sendHtml(String)` / `res.sendEmpty(204)` / `res.setStatus(int)` /
 *   `res.setHeader(k, v)` / `res.sendError(status, "E_XXX", "message")`
 *
 * ## 注意
 *
 * - 处理函数跑在**独立的工作线程**（不是主线程），可以放心做阻塞 IO；
 * - 处理函数必须写出响应（`send*` 或 `forwardToJs()`），否则服务会回
 *   `500 E_ROUTE_NO_RESPONSE`；
 * - 原生路由**不能从 JS 删除**，只能 `setRouteEnabled` 开关；要"删掉"就删这里的注册。
 *
 * iOS 侧对应文件：`ios/Sources/LocalServerPlugin/NativeRoutes.swift`（保持两边路由一致）。
 */
final class NativeRoutes {

    private NativeRoutes() {
    }

    /** 插件加载时调用一次；重复的 id / method+path 会抛异常，被 `load()` 捕获并记日志（该路由不生效，但不会崩 App）。 */
    static void register(RouteRegistry registry) {
        // ------------------------------------------------------------ 示例 1：健康检查
        registry.addNative(
            "native.health",
            "GET",
            "/api/health",
            "健康检查：服务是否活着（原生直接响应 + 写响应头）",
            (req, res) -> {
                // 写响应头：客户端（curl / fetch / JS）都能读到
                res.setHeader("X-Server-Platform", "android");
                res.setHeader("X-Route-Id", "native.health");
                res.sendJson(
                    Json.object(
                        "ok",
                        true,
                        "server",
                        "capacitor-local-server",
                        "platform",
                        "android",
                        "uptimeMs",
                        SystemClock.uptimeMillis() - Process.getStartUptimeMillis(),
                        "now",
                        System.currentTimeMillis()
                    )
                );
            }
        );

        // ------------------------------------------------------------ 示例 2：回显请求
        registry.addNative(
            "native.echo",
            "ANY",
            "/api/echo",
            "回显请求信息（方法 / 路径 / 查询 / 头 / 请求体），调试用",
            (req, res) ->
                res.sendJson(
                    Json.object(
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
                        "contentType",
                        req.contentType(),
                        "bodyBytes",
                        req.bodyBytes(),
                        "bodyText",
                        req.bodyText(),
                        "bodyBase64",
                        req.bodyBase64()
                    )
                )
        );

        // ------------------------------------------------------------ 示例 3：处理请求体
        registry.addNative(
            "native.upper",
            "POST",
            "/api/native/upper",
            "把请求体当成 UTF-8 文本转大写（演示读取请求体）",
            (req, res) -> {
                String text = req.bodyText();
                res.sendJson(
                    Json.object(
                        "upper",
                        text.toUpperCase(Locale.ROOT),
                        "bytes",
                        req.bodyBytes(),
                        "contentType",
                        req.contentType()
                    )
                );
            }
        );

        // ------------------------------------------------------------ 示例 4：路径参数
        registry.addNative(
            "native.user",
            "GET",
            "/api/users/:id",
            "路径参数示例：/api/users/42",
            (req, res) ->
                res.sendJson(
                    Json.object("id", req.params().get("id"), "found", false, "note", "这里是模板示例，换成你自己的逻辑")
                )
        );

        // ------------------------------------------------------------ 示例 5：请求头 / 响应头
        //
        // 原生处理函数既能**读请求头**（req.headers() / req.header("x-client-tag")），
        // 也能**写响应头**（res.setHeader / res.setHeaders / res.setHeaderIfAbsent）。
        registry.addNative(
            "native.headers",
            "GET",
            "/api/native/headers",
            "读请求头 + 写响应头（原生）",
            (req, res) -> {
                String tag = req.header("x-client-tag");
                Map<String, String> extra = new LinkedHashMap<>();
                extra.put("X-Route-Id", "native.headers");
                res.setHeaders(extra);
                res.setHeader("X-Response-From", "native");
                res.setHeader("X-Echo-Tag", tag == null ? "" : tag);
                res.sendJson(Json.object("tag", tag == null ? "" : tag, "headers", req.headers()));
            }
        );

        // ------------------------------------------------------------ 示例 6：交给 JS 处理（通配）
        //
        // 这是"原生路由把请求转交 JS"的演示：所有 /api/js/... 都转交给 WebView 里的
        // requestReceived 监听者处理。JS 侧可以用 createJsRouter 再细分具体路径，
        // 也可以动态 addRoute 出精确路由（那样就不需要这条通配）。
        registry.addNative(
            "native.js",
            "ANY",
            "/api/js/*",
            "转交给 JS 处理（requestReceived 事件）",
            (req, res) -> res.forwardToJs()
        );
    }
}
