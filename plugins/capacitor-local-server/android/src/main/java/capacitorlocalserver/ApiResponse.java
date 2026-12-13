package capacitorlocalserver;

import java.nio.charset.StandardCharsets;

/**
 * 传给原生路由处理函数的响应对象。
 *
 * 两种写法：
 *
 * ```java
 * // 1) 原生直接响应
 * res.sendJson("{\"ok\":true}");
 *
 * // 2) 交给 WebView 里的 JS 处理（阻塞等待，超时/没监听都会自动写出错误响应）
 * res.forwardToJs();
 * ```
 *
 * 处理函数返回时如果既没有 `send*` 也没有 `forwardToJs()`，服务会自动回
 * `500 E_ROUTE_NO_RESPONSE`（方便发现忘写响应）。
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

    /** 底层响应（需要更细的控制时用）。 */
    HttpResponse raw() {
        return target;
    }

    ApiRequest request() {
        return request;
    }

    boolean isSent() {
        return target.isSent();
    }

    int status() {
        return target.status();
    }

    ApiResponse setStatus(int status) {
        target.setStatus(status);
        return this;
    }

    ApiResponse setHeader(String name, String value) {
        target.setHeader(name, value);
        return this;
    }

    ApiResponse setContentType(String contentType) {
        target.setContentType(contentType);
        return this;
    }

    /** 原始字节响应体。 */
    ApiResponse send(byte[] body) {
        target.sendBytes(body);
        return this;
    }

    /** 文本响应体（默认 `text/plain; charset=utf-8`）。 */
    ApiResponse sendText(String text) {
        target.sendText(text);
        return this;
    }

    /** HTML 响应体。 */
    ApiResponse sendHtml(String html) {
        target.sendHtml(html);
        return this;
    }

    /** JSON 响应体（`json` 必须是合法 JSON 文本）。 */
    ApiResponse sendJson(String json) {
        target.sendJson(json);
        return this;
    }

    /** 空响应（204 / 200 等）。 */
    ApiResponse sendEmpty(int status) {
        target.empty(status);
        return this;
    }

    /** 统一错误体：`{"error": "...", "code": "E_..."}`。 */
    ApiResponse sendError(int status, String code, String message) {
        target.sendError(status, code, message);
        return this;
    }

    /**
     * 把请求交给 WebView 里的 JS（阻塞当前工作线程，最多 `jsTimeoutMs`）。
     *
     * - 没有 JS 监听 → `503 E_NO_JS_LISTENER`；
     * - JS 超时未回应 → `504 E_JS_TIMEOUT`；
     * - 服务停止 → `503 E_SERVER_STOPPED`。
     */
    void forwardToJs() {
        if (forwarder == null) {
            sendError(503, "E_FORWARD_UNAVAILABLE", "forwarding to JS is not available on this server");
            return;
        }
        forwarder.forward(request, this);
    }

    /** 便捷方法：把字符串按 UTF-8 装进响应体。 */
    static byte[] utf8(String text) {
        return text == null ? new byte[0] : text.getBytes(StandardCharsets.UTF_8);
    }
}
