package capacitorlocalserver;

import android.util.Log;

import com.getcapacitor.JSObject;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * **API 服务**（Android）。
 *
 * 职责：访问控制 → 路由匹配 → 原生处理函数 / 转交 JS → 统一 CORS 与日志。
 *
 * 路由处理规则（详见 {@link RouteRegistry}）：
 * - 命中原生路由：调用它的处理函数，处理函数可以自己响应，也可以 `res.forwardToJs()`；
 * - 命中 JS 路由：总是转交 JS（派发 `requestReceived`，等 `respondToRequest`）；
 * - 路径匹配但方法不匹配 → 405 + `Allow`；
 * - 路径不匹配 → 404；路由被禁用 → 404（`E_ROUTE_DISABLED`）。
 */
final class ApiServer implements HttpServerCore.Handler, HttpServerCore.Observer, ApiResponse.Forwarder {

    private static final String TAG = "LocalServerApi";

    /** 转交 JS 的能力（插件实现：派发 `requestReceived` 事件）。 */
    interface JsBridge {
        /** 当前是否有 `requestReceived` 监听者。 */
        boolean hasJsHandler();

        /** 派发请求（插件内部会切到主线程）。 */
        void deliver(JSObject payload);
    }

    /** 日志 / 错误回调。 */
    interface Observer {
        void onRequestLog(ServerLog entry);

        void onError(String server, String message, Throwable error);
    }

    private final RouteRegistry registry;
    private final JsRequestBroker broker;
    private final JsBridge bridge;
    private final AccessControl accessControl;
    private final long jsTimeoutMs;
    private final long maxBodyBytes;
    private final String host;
    private final Map<String, String> extraHeaders;
    private final Observer observer;
    private final HttpServerCore core;

    private volatile long startedAt;

    ApiServer(
        String host,
        int port,
        int maxConnections,
        long maxBodyBytes,
        long jsTimeoutMs,
        AccessControl accessControl,
        Map<String, String> extraHeaders,
        RouteRegistry registry,
        JsRequestBroker broker,
        JsBridge bridge,
        Observer observer
    ) {
        this.registry = registry;
        this.broker = broker;
        this.bridge = bridge;
        this.accessControl = accessControl == null ? AccessControl.allowAll() : accessControl;
        this.jsTimeoutMs = jsTimeoutMs <= 0 ? 30_000L : jsTimeoutMs;
        this.maxBodyBytes = maxBodyBytes;
        this.host = host == null || host.trim().isEmpty() ? "127.0.0.1" : host.trim();
        this.extraHeaders = extraHeaders == null ? new LinkedHashMap<String, String>() : extraHeaders;
        this.observer = observer;
        this.core = new HttpServerCore("local-server-api", this.host, port, maxConnections, maxBodyBytes, this, this);
    }

    // ---------------------------------------------------------------- 生命周期

    int start() throws IOException {
        int bound = core.start();
        startedAt = System.currentTimeMillis();
        return bound;
    }

    void stop() {
        broker.failAll("SERVER_STOPPED");
        core.stop();
        registry.removeAllJs();
        startedAt = 0;
    }

    boolean isRunning() {
        return core.isRunning();
    }

    int port() {
        return core.port();
    }

    long startedAt() {
        return startedAt;
    }

    long requests() {
        return core.totalRequests();
    }

    int activeConnections() {
        return core.activeConnections();
    }

    int maxConnections() {
        return core.maxConnections();
    }

    int pendingJsRequests() {
        return broker == null ? 0 : broker.pendingCount();
    }

    long jsTimeoutMs() {
        return jsTimeoutMs;
    }

    String host() {
        return host;
    }

    long maxBodyBytes() {
        return maxBodyBytes;
    }

    AccessControl accessControl() {
        return accessControl;
    }

    // ---------------------------------------------------------------- 请求处理

    @Override
    public void handle(HttpRequest request, HttpResponse response) {
        try {
            handleInternal(request, response);
        } catch (Exception e) {
            report("unhandled error for " + request.method + " " + request.path, e);
            if (!response.isSent()) {
                response.sendError(500, "E_SERVER_ERROR", "internal error");
            }
        } finally {
            addCors(response, request.header("origin"), request.header("access-control-request-headers"));
            applyExtraHeaders(response);
        }
    }

    private void handleInternal(HttpRequest request, HttpResponse response) throws Exception {
        String origin = request.header("origin");

        // CORS 预检：浏览器预检不会带 Authorization，必须免鉴权
        if ("OPTIONS".equals(request.method)) {
            if (origin != null && !accessControl.isOriginAllowed(origin)) {
                response.sendError(403, "E_ORIGIN_DENIED", "origin not allowed: " + origin);
                return;
            }
            response.empty(204);
            return;
        }

        AccessControl.Decision decision = accessControl.check(request);
        if (decision == AccessControl.Decision.ORIGIN_DENIED) {
            response.sendError(403, "E_ORIGIN_DENIED", "origin not allowed: " + origin);
            return;
        }
        if (decision == AccessControl.Decision.TOKEN_DENIED) {
            response.setHeader("WWW-Authenticate", "Bearer realm=\"capacitor-local-server\"");
            response.sendError(401, "E_UNAUTHORIZED", "missing or invalid token");
            return;
        }

        RouteRegistry.Match match = registry.match(request.method, request.path);
        if (match.route == null) {
            if (!match.pathMatched) {
                response.sendError(404, "E_NO_ROUTE", "no route for " + request.method + " " + request.path);
                return;
            }
            String allow = RouteRegistry.joinAllowed(match.allowedMethods);
            if (!allow.isEmpty()) {
                response.setHeader("Allow", allow);
            }
            response.sendError(405, "E_METHOD_NOT_ALLOWED", "method not allowed for " + request.path);
            return;
        }

        Route route = match.route;
        response.setLogHint(route.id, route.isJsOnly());
        if (!route.isEnabled()) {
            response.sendError(404, "E_ROUTE_DISABLED", "route \"" + route.id + "\" is disabled");
            return;
        }

        route.requests.incrementAndGet();
        route.lastRequestAt.set(System.currentTimeMillis());

        ApiRequest apiRequest = new ApiRequest(request, route, match.params);
        ApiResponse apiResponse = new ApiResponse(response, apiRequest, this);

        if (route.isJsOnly()) {
            apiResponse.forwardToJs();
        } else {
            route.nativeHandler().handle(apiRequest, apiResponse);
            if (!apiResponse.isSent()) {
                response.sendError(
                    500,
                    "E_ROUTE_NO_RESPONSE",
                    "route \"" + route.id + "\" finished without sending a response"
                );
            }
        }

        if (response.status() >= 500) {
            route.failures.incrementAndGet();
        }
    }

    // ---------------------------------------------------------------- 转交 JS

    @Override
    public void forward(ApiRequest request, ApiResponse response) {
        String routeId = request.route() == null ? "" : request.route().id;
        HttpResponse raw = response.raw();
        raw.setLogHint(routeId, true);

        if (bridge == null || !bridge.hasJsHandler()) {
            response.sendError(
                503,
                "E_NO_JS_LISTENER",
                "no listener for \"requestReceived\"; call LocalServer.addListener('requestReceived', ...) before starting the server"
            );
            return;
        }

        String requestId = broker.newRequestId();
        broker.register(requestId);
        try {
            bridge.deliver(request.toJsPayload(requestId, jsTimeoutMs));
        } catch (Exception e) {
            broker.complete(requestId, JsRequestBroker.JsResponse.failure("CANCELLED"));
            broker.discard(requestId);
            report("cannot deliver request to JS", e);
            response.sendError(503, "E_JS_DELIVERY_FAILED", "cannot deliver the request to JS");
            return;
        }

        JsRequestBroker.JsResponse reply;
        try {
            reply = broker.await(requestId, jsTimeoutMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            broker.complete(requestId, JsRequestBroker.JsResponse.failure("CANCELLED"));
            broker.discard(requestId);
            response.sendError(503, "E_SERVER_STOPPED", "server is stopping");
            return;
        }

        if (reply == null) {
            response.sendError(
                504,
                "E_JS_TIMEOUT",
                "JS handler did not call respondToRequest within " + jsTimeoutMs + "ms"
            );
            return;
        }
        if (reply.failure != null) {
            String code = "SERVER_STOPPED".equals(reply.failure) ? "E_SERVER_STOPPED" : "E_JS_FORWARD_FAILED";
            response.sendError(503, code, "JS forwarding aborted: " + reply.failure);
            return;
        }

        for (Map.Entry<String, String> header : reply.headers.entrySet()) {
            response.setHeader(header.getKey(), header.getValue());
        }
        response.setStatus(reply.status);
        response.send(reply.body);
    }

    // ---------------------------------------------------------------- CORS / 头

    private void addCors(HttpResponse response, String origin, String requestedHeaders) {
        Cors.apply(
            response,
            accessControl,
            origin,
            "GET, POST, PUT, PATCH, DELETE, HEAD, OPTIONS",
            requestedHeaders
        );
    }

    private void applyExtraHeaders(HttpResponse response) {
        for (Map.Entry<String, String> header : extraHeaders.entrySet()) {
            response.setHeaderIfAbsent(header.getKey(), header.getValue());
        }
    }

    // ---------------------------------------------------------------- 观测

    @Override
    public void onRequestCompleted(HttpRequest request, HttpResponse response, long bytesSent, long durationMs) {
        if (observer == null) {
            return;
        }
        try {
            observer.onRequestLog(
                new ServerLog(
                    "api",
                    request == null ? "" : request.method,
                    request == null ? "" : request.path,
                    response.logRouteId(),
                    request == null ? "" : request.remoteAddress,
                    response.status(),
                    bytesSent,
                    durationMs,
                    response.logForwardedToJs()
                )
            );
        } catch (Exception ignored) {
            // 观测回调不能影响服务
        }
    }

    @Override
    public void onError(String message, Throwable error) {
        report(message, error);
    }

    private void report(String message, Throwable error) {
        Log.w(TAG, message + ": " + (error == null ? "unknown" : error.getClass().getSimpleName() + " " + error.getMessage()));
        if (observer != null) {
            try {
                observer.onError("api", message, error);
            } catch (Exception ignored) {
                // 忽略
            }
        }
    }

    /** 供调试：路由总数的快照。 */
    List<Route> routes() {
        return registry.snapshot();
    }
}
