package capacitorlocalserver;

import com.getcapacitor.JSObject;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 传给原生路由处理函数的请求（{@link HttpRequest} + 命中的路由 + 路径参数）。
 *
 * 生命周期：由 {@link ApiServer} 在请求命中路由后创建，只在本次处理函数调用期间有效。
 * 线程：处理函数跑在 HTTP 工作线程上，可以安全地做阻塞 IO（不要切到主线程再长时间阻塞）。
 *
 * <pre>{@code
 * registry.addNative("demo", "POST", "/api/demo/:id", "示例", (req, res) -> {
 *     String id = req.params().get("id");          // 路径参数
 *     String q = req.query("q");                    // 查询参数
 *     String ua = req.header("user-agent");         // 单个请求头（键小写）
 *     Map<String, String> all = req.headers();      // 全部请求头（键小写）
 *     String text = req.bodyText();                 // 请求体（UTF-8 文本）
 *     byte[] raw = req.body();                      // 请求体（原始字节）
 *     res.setHeader("X-Id", id);                    // 写响应头
 *     res.sendJson(Json.object("ok", true));
 * });
 * }</pre>
 */
final class ApiRequest {

    private final HttpRequest http;
    private final Route route;
    private final Map<String, String> params;

    ApiRequest(HttpRequest http, Route route, Map<String, String> params) {
        this.http = http;
        this.route = route;
        this.params = params == null ? Collections.<String, String>emptyMap() : params;
    }

    /** 底层 {@link HttpRequest}（需要更细的控制时用；一般用下面的便捷方法即可）。 */
    HttpRequest http() {
        return http;
    }

    /** 命中的路由对象（包含 id / method / path / source 等）。 */
    Route route() {
        return route;
    }

    /** HTTP 方法，大写（例如 `GET` / `POST`）。 */
    String method() {
        return http.method;
    }

    /** URL 解码后的请求路径，以 `/` 开头（例如 `/api/users/42`）。 */
    String path() {
        return http.path;
    }

    /** 原始请求目标（含查询串，例如 `/api/users/42?x=1`）。 */
    String url() {
        return http.target;
    }

    /** 对端地址（例如 `127.0.0.1`）。 */
    String remoteAddress() {
        return http.remoteAddress;
    }

    /** 收到请求的时间（epoch ms）。 */
    long receivedAt() {
        return http.receivedAt;
    }

    /**
     * 全部查询参数（已 URL 解码；重复键取第一个；只读）。
     *
     * 例：`/api/x?a=1&b=%E4%B8%AD` → `{a=1, b=中}`。
     */
    Map<String, String> query() {
        return http.query;
    }

    /**
     * 全部请求头（**键一律小写**；同名头只保留最后一个；只读）。
     *
     * 例：`User-Agent: curl/8` → `{user-agent=curl/8}`。
     */
    Map<String, String> headers() {
        return http.headers;
    }

    /**
     * 路径参数（`:param` 命中的部分）。
     *
     * 例：路由 `/api/users/:id` 命中 `/api/users/42` → `{id=42}`。
     * 没有 `:param` 时为空 Map。
     */
    Map<String, String> params() {
        return params;
    }

    /**
     * 读一个查询参数。
     *
     * @return 不存在时返回 `null`
     */
    String query(String name) {
        return http.query(name);
    }

    /**
     * 读一个请求头（`name` 大小写不敏感，内部按小写查找）。
     *
     * @return 不存在时返回 `null`
     */
    String header(String name) {
        return http.header(name);
    }

    /** 请求的 `Content-Type`（没有则为空串）。 */
    String contentType() {
        return http.contentType();
    }

    /** 请求体原始字节（没有请求体时是长度为 0 的数组，不是 `null`）。 */
    byte[] body() {
        return http.body;
    }

    /** 请求体按 UTF-8 解码成文本（二进制请求体不保证可读）。 */
    String bodyText() {
        return http.bodyText();
    }

    /** 请求体的 base64（`body()` 为空时是空串）。 */
    String bodyBase64() {
        return http.bodyBase64();
    }

    /** 请求体字节数（= `body().length`）。 */
    int bodyBytes() {
        return http.bodyBytes();
    }

    /**
     * 转成 `requestReceived` 事件载荷（字段含义见 README 的 "事件" 一节）。
     *
     * @param requestId 本次请求的 id（JS 回应时必须带上）
     * @param timeoutMs 等待 JS 回应的超时（毫秒）
     */
    JSObject toJsPayload(String requestId, long timeoutMs) {
        JSObject payload = new JSObject();
        payload.put("requestId", requestId);
        payload.put("routeId", route.id);
        payload.put("routePath", route.path);
        payload.put("method", http.method);
        payload.put("path", http.path);
        payload.put("url", http.target);
        payload.put("query", toJsObject(http.query));
        payload.put("headers", toJsObject(http.headers));
        payload.put("params", toJsObject(params));
        payload.put("bodyBase64", http.bodyBase64());
        payload.put("bodyBytes", http.bodyBytes());
        payload.put("contentType", http.contentType());
        payload.put("remoteAddress", http.remoteAddress);
        payload.put("receivedAt", http.receivedAt);
        payload.put("timeoutMs", timeoutMs);
        return payload;
    }

    private static JSObject toJsObject(Map<String, String> map) {
        JSObject object = new JSObject();
        for (Map.Entry<String, String> entry : new LinkedHashMap<>(map).entrySet()) {
            object.put(entry.getKey(), entry.getValue());
        }
        return object;
    }
}
