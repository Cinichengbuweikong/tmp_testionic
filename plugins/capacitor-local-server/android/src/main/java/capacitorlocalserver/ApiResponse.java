package capacitorlocalserver;

import java.util.Map;

/**
 * 传给原生路由处理函数的响应对象。
 *
 * ======================= 两种写法 =======================
 *
 * <pre>{@code
 * // 1) 原生直接响应
 * res.setHeader("X-Trace-Id", traceId);
 * res.sendJson(Json.object("ok", true));
 *
 * // 2) 交给 WebView 里的 JS 处理（阻塞当前工作线程，超时/没监听都会自动写出错误响应）
 * res.forwardToJs();
 * }</pre>
 *
 * 处理函数返回时如果既没有 `send*` 也没有 `forwardToJs()`，服务会自动回
 * `500 E_ROUTE_NO_RESPONSE`（方便发现忘写响应）。
 *
 * ======================= 响应头规则 =======================
 *
 * - `setHeader(name, value)`：写一个响应头，**同名（大小写不敏感）会被替换**；
 * - `setHeaders(map)`：批量写；`setHeaderIfAbsent(name, value)`：不存在才写；
 * - `setContentType(value)`：等价于 `setHeaderIfAbsent("Content-Type", value)`；
 * - `sendText` / `sendJson` / `sendHtml` 会自动补 `Content-Type`（没有设置过才补）；
 * - 由插件管理的头**不能覆盖**：`Connection`、`Content-Length`、`Transfer-Encoding`、`Date`
 *   （服务端统一写，写了也会被忽略）；
 * - CORS 头（`Access-Control-Allow-*`）默认由插件按 ACL 追加，处理函数可以自己写同名头覆盖
 *   （自己覆盖就要自己保证正确）；
 * - 原生侧直接写头时，**值里不能有 `\r` / `\n`**（否则会破坏响应报文）。
 */
final class ApiResponse {

    /** 把请求转交给 JS 的能力（由 {@link ApiServer} 实现）。 */
    interface Forwarder {
        void forward(ApiRequest request, ApiResponse response);
    }

    private final HttpResponse target;
    private final ApiRequest request;
    private final Forwarder forwarder;

    ApiResponse(HttpResponse target, ApiRequest request, Forwarder forwarder) {
        this.target = target;
        this.request = request;
        this.forwarder = forwarder;
    }

    /** 底层 {@link HttpResponse}（需要更细的控制时用）。 */
    HttpResponse raw() {
        return target;
    }

    /** 本次请求（路由 / 参数 / 方法等）。 */
    ApiRequest request() {
        return request;
    }

    /** 处理函数是否已经写出了响应（`send*` / `forwardToJs` 之后为 `true`）。 */
    boolean isSent() {
        return target.isSent();
    }

    /** 当前状态码（默认 `200`）。 */
    int status() {
        return target.status();
    }

    /**
     * 设置状态码（100–599，超出范围会被忽略并保持原值）。
     *
     * 一般直接用 `sendError` / `sendEmpty` 的封装即可。
     */
    ApiResponse setStatus(int status) {
        target.setStatus(status);
        return this;
    }

    /**
     * 写一个响应头（同名大小写不敏感、后写的覆盖先写的）。
     *
     * 例：`res.setHeader("X-Request-Id", id)`。
     */
    ApiResponse setHeader(String name, String value) {
        target.setHeader(name, value);
        return this;
    }

    /**
     * 批量写响应头；`null` 或空 Map 时什么都不做。
     *
     * 例：
     * <pre>{@code
     * Map<String, String> headers = new LinkedHashMap<>();
     * headers.put("X-A", "1");
     * headers.put("X-B", "2");
     * res.setHeaders(headers);
     * }</pre>
     */
    ApiResponse setHeaders(Map<String, String> headers) {
        if (headers == null) {
            return this;
        }
        for (Map.Entry<String, String> header : headers.entrySet()) {
            target.setHeader(header.getKey(), header.getValue());
        }
        return this;
    }

    /**
     * 只有当前没有同名响应头时才写（用于保留默认的 `Content-Type` / CORS 等）。
     */
    ApiResponse setHeaderIfAbsent(String name, String value) {
        target.setHeaderIfAbsent(name, value);
        return this;
    }

    /** 设置 `Content-Type`（已设置过则保持不变）。 */
    ApiResponse setContentType(String contentType) {
        target.setContentType(contentType);
        return this;
    }

    /** 原始字节响应体（二进制安全；空数组 = 空 body）。 */
    ApiResponse send(byte[] body) {
        target.sendBytes(body);
        return this;
    }

    /** 文本响应体，UTF-8；没有设置过 `Content-Type` 时补 `text/plain; charset=utf-8`。 */
    ApiResponse sendText(String text) {
        target.sendText(text);
        return this;
    }

    /** HTML 响应体，UTF-8；没有设置过 `Content-Type` 时补 `text/html; charset=utf-8`。 */
    ApiResponse sendHtml(String html) {
        target.sendHtml(html);
        return this;
    }

    /** JSON 响应体（`json` 必须是合法 JSON 文本）；没有设置过 `Content-Type` 时补 `application/json; charset=utf-8`。 */
    ApiResponse sendJson(String json) {
        target.sendJson(json);
        return this;
    }

    /** 空响应（例如 `sendEmpty(204)`）；会设置状态码并立即标记为已响应。 */
    ApiResponse sendEmpty(int status) {
        target.empty(status);
        return this;
    }

    /**
     * 统一错误响应：`{"error": "...", "code": "E_..."}`，`Content-Type: application/json`。
     *
     * @param status  HTTP 状态码（例如 400 / 404 / 500）
     * @param code    稳定的错误码（例如 `E_BAD_ID`），客户端可以程序化判断
     * @param message 人类可读说明；为空时用 `code` 代替
     */
    ApiResponse sendError(int status, String code, String message) {
        target.sendError(status, code, message);
        return this;
    }

    /**
     * 把请求交给 WebView 里的 JS（**阻塞当前工作线程**，最多 `jsTimeoutMs`）。
     *
     * 结果：
     * - 没有 `requestReceived` 监听者 → `503 E_NO_JS_LISTENER`；
     * - JS 超时未回应 → `504 E_JS_TIMEOUT`；
     * - 服务停止 → `503 E_SERVER_STOPPED`；
     * - JS 正常回应 → 用 JS 给的状态码 / 响应头 / base64 响应体写出。
     *
     * 调用**之前**用 `setHeader` 设置的头会保留；JS 回应里的同名头会覆盖它，
     * 状态码与响应体以 JS 为准。调用后不需要再 `send*`。
     */
    void forwardToJs() {
        if (forwarder == null) {
            sendError(503, "E_FORWARD_UNAVAILABLE", "forwarding to JS is not available on this server");
            return;
        }
        forwarder.forward(request, this);
    }
}
