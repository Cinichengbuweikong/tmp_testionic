package capacitorlocalserver;

import com.getcapacitor.JSObject;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 传给原生路由处理函数的请求（`HttpRequest` + 命中的路由 + 路径参数）。 */
final class ApiRequest {

    private final HttpRequest http;
    private final Route route;
    private final Map<String, String> params;

    ApiRequest(HttpRequest http, Route route, Map<String, String> params) {
        this.http = http;
        this.route = route;
        this.params = params == null ? Collections.<String, String>emptyMap() : params;
    }

    HttpRequest http() {
        return http;
    }

    Route route() {
        return route;
    }

    String method() {
        return http.method;
    }

    String path() {
        return http.path;
    }

    String url() {
        return http.target;
    }

    String remoteAddress() {
        return http.remoteAddress;
    }

    long receivedAt() {
        return http.receivedAt;
    }

    Map<String, String> query() {
        return http.query;
    }

    Map<String, String> headers() {
        return http.headers;
    }

    Map<String, String> params() {
        return params;
    }

    String query(String name) {
        return http.query(name);
    }

    String header(String name) {
        return http.header(name);
    }

    String contentType() {
        return http.contentType();
    }

    byte[] body() {
        return http.body;
    }

    String bodyText() {
        return http.bodyText();
    }

    String bodyBase64() {
        return http.bodyBase64();
    }

    int bodyBytes() {
        return http.bodyBytes();
    }

    /** 转成 `requestReceived` 事件载荷。 */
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
