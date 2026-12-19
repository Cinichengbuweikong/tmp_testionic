package capacitorlocalserver;

import android.util.Log;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.net.BindException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * LocalServer 插件（Android 侧，jsName = "LocalServer"）。
 *
 * ======================= 两个独立服务 =======================
 *
 * - **静态文件服务**（`startStaticServer`）：把设备上的**绝对路径**目录通过 HTTP 暴露；
 * - **API 服务**（`startApiServer`）：路由表 + 原生/JS 混合处理。
 *
 * 两者可以分别启停、同时运行（端口由调用方保证不同）。
 *
 * ======================= 路由在哪里 =======================
 *
 * 原生路由写在 {@link NativeRoutes}（模板扩展点）；JS 侧可以开关路由、动态添加/删除
 * **只转交给 JS** 的路由。请求转交 JS 的流程：
 *
 * ```
 * 原生工作线程 → notifyListeners("requestReceived") → JS 处理 →
 * respondToRequest({ requestId, bodyBase64, ... }) → 工作线程被唤醒 → 写回响应
 * ```
 *
 * ======================= 线程模型 =======================
 *
 * - 服务启停、状态查询在主线程（和 Capacitor 的约定一致）；
 * - HTTP 请求在独立工作线程；转交 JS 时会阻塞该工作线程等回应（有超时）；
 * - `respondToRequest` 在 Capacitor 插件线程，只做一次计数信号唤醒。
 */
@CapacitorPlugin(name = "LocalServer")
public class LocalServerPlugin extends Plugin implements ApiServer.JsBridge, ApiServer.Observer, StaticFileServer.Observer,
    WebSocketServer.JsBridge, WebSocketServer.Observer {

    private static final String TAG = "LocalServer";

    private static final String EVENT_REQUEST = "requestReceived";
    private static final String EVENT_LOG = "requestLog";
    private static final String EVENT_STATE = "stateChanged";
    private static final String EVENT_WS_CONNECTION = "wsConnection";
    private static final String EVENT_WS_MESSAGE = "wsMessage";
    private static final String EVENT_WS_CLOSE = "wsClose";

    private static final String DEFAULT_HOST = "127.0.0.1";
    private static final int DEFAULT_MAX_CONNECTIONS = 16;
    private static final long DEFAULT_MAX_BODY_BYTES = 32L * 1024 * 1024;
    private static final long DEFAULT_JS_TIMEOUT_MS = 30_000L;

    private final RouteRegistry routes = new RouteRegistry();
    private final JsRequestBroker broker = new JsRequestBroker();
    private final WsRouteRegistry wsRoutes = new WsRouteRegistry();

    private StaticFileServer staticServer;
    private ApiServer apiServer;
    private WebSocketServer webSocketServer;

    @Override
    public void load() {
        // 原生路由写错（重复 id / 非法 path）不应该让整个插件加载失败、更不应该崩 App，
        // 记录日志后继续（与 iOS 侧行为一致）。
        try {
            NativeRoutes.register(routes);
        } catch (RuntimeException e) {
            Log.e(TAG, "native route registration failed: " + safeMessage(e));
        }
        try {
            NativeWsRoutes.register(wsRoutes);
        } catch (RuntimeException e) {
            Log.e(TAG, "native WebSocket route registration failed: " + safeMessage(e));
        }
        super.load();
    }

    // ================================================================ 静态文件服务

    @PluginMethod
    public void startStaticServer(PluginCall call) {
        getBridge().executeOnMainThread(() -> {
            try {
                if (staticServer != null && staticServer.isRunning()) {
                    call.resolve(staticServerInfo());
                    return;
                }
                StaticFileServer.Options options = new StaticFileServer.Options();
                options.host = readHost(call);
                options.port = readPort(call);
                options.maxConnections = clamp(readInt(call, "maxConnections", DEFAULT_MAX_CONNECTIONS), 1, 64);
                options.indexFiles = readStringArray(call.getArray("indexFiles"), new String[] { "index.html" });
                options.directoryListing = Boolean.TRUE.equals(call.getBoolean("directoryListing", Boolean.FALSE));
                options.spaFallback = Boolean.TRUE.equals(call.getBoolean("spaFallback", Boolean.FALSE));
                options.enableRange = !Boolean.FALSE.equals(call.getBoolean("enableRange", Boolean.TRUE));
                options.showHidden = Boolean.TRUE.equals(call.getBoolean("showHidden", Boolean.FALSE));
                options.cacheControl = nonEmpty(call.getString("cacheControl", "no-store"), "no-store");
                if (options.cacheControl.indexOf('\r') >= 0 || options.cacheControl.indexOf('\n') >= 0) {
                    throw new IllegalArgumentException("E_INVALID_HEADER: cacheControl must not contain CR/LF");
                }
                options.headers = readHeaders(call.getObject("headers", null));
                options.accessControl = readAccessControl(call.getObject("accessControl", null));

                File root = resolveRootDir(call.getString("rootDir", null));
                StaticFileServer server = new StaticFileServer(root, options, this);
                server.start();
                staticServer = server;
                Log.i(TAG, "static server started on " + options.host + ":" + server.port() + " root=" + root.getAbsolutePath());
                call.resolve(staticServerInfo());
                notifyStateChanged();
            } catch (Exception e) {
                if (staticServer != null && staticServer.isRunning()) {
                    staticServer.stop();
                }
                staticServer = null;
                reject(call, "startStaticServer", e);
            }
        });
    }

    @PluginMethod
    public void stopStaticServer(PluginCall call) {
        getBridge().executeOnMainThread(() -> {
            if (staticServer != null) {
                staticServer.stop();
            }
            call.resolve(staticServerInfo());
            notifyStateChanged();
        });
    }

    @PluginMethod
    public void getStaticServerInfo(PluginCall call) {
        getBridge().executeOnMainThread(() -> call.resolve(staticServerInfo()));
    }

    // ================================================================ API 服务

    @PluginMethod
    public void startApiServer(PluginCall call) {
        getBridge().executeOnMainThread(() -> {
            List<String> addedRoutes = new ArrayList<>();
            try {
                if (apiServer != null && apiServer.isRunning()) {
                    call.resolve(apiServerInfo());
                    return;
                }
                String host = readHost(call);
                int port = readPort(call);
                int maxConnections = clamp(readInt(call, "maxConnections", DEFAULT_MAX_CONNECTIONS), 1, 64);
                long maxBodyBytes = readLong(call, "maxBodyBytes", DEFAULT_MAX_BODY_BYTES);
                if (maxBodyBytes < 0) {
                    maxBodyBytes = 0;
                }
                long jsTimeoutMs = readLong(call, "jsTimeoutMs", DEFAULT_JS_TIMEOUT_MS);
                if (jsTimeoutMs < 1000) {
                    jsTimeoutMs = 1000;
                }
                AccessControl accessControl = readAccessControl(call.getObject("accessControl", null));
                Map<String, String> headers = readHeaders(call.getObject("headers", null));

                JSArray routeArray = call.getArray("routes");
                if (routeArray != null) {
                    for (int i = 0; i < routeArray.length(); i++) {
                        Object raw = routeArray.opt(i);
                        if (!(raw instanceof JSONObject)) {
                            throw new IllegalArgumentException("INVALID_ROUTE: routes[" + i + "] must be an object");
                        }
                        JSONObject item = (JSONObject) raw;
                        Route route = routes.addJs(
                            item.optString("id", null),
                            item.optString("method", "GET"),
                            item.optString("path", null),
                            !item.has("enabled") || item.optBoolean("enabled", true),
                            item.optString("description", null)
                        );
                        addedRoutes.add(route.id);
                    }
                }

                JSArray disabledRoutes = call.getArray("disabledRoutes");
                if (disabledRoutes != null) {
                    for (int i = 0; i < disabledRoutes.length(); i++) {
                        String routeId = disabledRoutes.optString(i, null);
                        if (routeId == null || routeId.isEmpty()) {
                            continue;
                        }
                        Route route = routes.byId(routeId);
                        if (route == null) {
                            throw new IllegalArgumentException("E_NOT_FOUND: disabledRoutes[" + i + "] -> " + routeId);
                        }
                        route.setEnabled(false);
                    }
                }

                ApiServer server = new ApiServer(
                    host,
                    port,
                    maxConnections,
                    maxBodyBytes,
                    jsTimeoutMs,
                    accessControl,
                    headers,
                    routes,
                    broker,
                    this,
                    this
                );
                server.start();
                apiServer = server;
                Log.i(
                    TAG,
                    "api server started on " + host + ":" + server.port() + " routes=" + routes.count() + " (js=" + routes.jsCount() + ")"
                );
                call.resolve(apiServerInfo());
                notifyStateChanged();
            } catch (Exception e) {
                rollbackJsRoutes(addedRoutes);
                if (apiServer != null && apiServer.isRunning()) {
                    apiServer.stop();
                }
                apiServer = null;
                reject(call, "startApiServer", e);
            }
        });
    }

    @PluginMethod
    public void stopApiServer(PluginCall call) {
        getBridge().executeOnMainThread(() -> {
            if (apiServer != null) {
                apiServer.stop();
            }
            call.resolve(apiServerInfo());
            notifyStateChanged();
        });
    }

    @PluginMethod
    public void getApiServerInfo(PluginCall call) {
        getBridge().executeOnMainThread(() -> call.resolve(apiServerInfo()));
    }

    // ================================================================ 路由管理

    @PluginMethod
    public void listRoutes(PluginCall call) {
        List<Route> snapshot = routes.snapshot();
        JSArray array = new JSArray();
        int enabled = 0;
        int nativeCount = 0;
        int jsCount = 0;
        for (Route route : snapshot) {
            array.put(routeInfo(route));
            if (route.isEnabled()) {
                enabled++;
            }
            if ("native".equals(route.source)) {
                nativeCount++;
            } else {
                jsCount++;
            }
        }
        JSObject summary = new JSObject();
        summary.put("total", snapshot.size());
        summary.put("enabled", enabled);
        summary.put("native", nativeCount);
        summary.put("js", jsCount);

        JSObject result = new JSObject();
        result.put("routes", array);
        result.put("summary", summary);
        call.resolve(result);
    }

    @PluginMethod
    public void setRouteEnabled(PluginCall call) {
        String routeId = call.getString("routeId", null);
        if (routeId == null || routeId.isEmpty()) {
            call.reject("routeId is required", "E_INVALID_ROUTE_ID");
            return;
        }
        Boolean enabled = call.getBoolean("enabled", Boolean.TRUE);
        Route route = routes.byId(routeId);
        if (route == null) {
            call.reject("route not found: " + routeId, "E_NOT_FOUND");
            return;
        }
        route.setEnabled(enabled == null || enabled);
        call.resolve(routeInfo(route));
        notifyStateChanged();
    }

    @PluginMethod
    public void addRoute(PluginCall call) {
        if (apiServer == null || !apiServer.isRunning()) {
            call.reject("API server is not running; call startApiServer() first", "E_SERVER_NOT_RUNNING");
            return;
        }
        try {
            Route route = routes.addJs(
                call.getString("id", null),
                call.getString("method", "GET"),
                call.getString("path", null),
                !Boolean.FALSE.equals(call.getBoolean("enabled", Boolean.TRUE)),
                call.getString("description", null)
            );
            call.resolve(routeInfo(route));
            notifyStateChanged();
        } catch (IllegalArgumentException e) {
            call.reject(safeMessage(e), errorCode(e));
        }
    }

    @PluginMethod
    public void removeRoute(PluginCall call) {
        String routeId = call.getString("routeId", null);
        if (routeId == null || routeId.isEmpty()) {
            call.reject("routeId is required", "E_INVALID_ROUTE_ID");
            return;
        }
        Route route = routes.byId(routeId);
        if (route == null) {
            call.resolve(removeResult(false, "NOT_FOUND"));
            return;
        }
        if (!"js".equals(route.source)) {
            call.resolve(removeResult(false, "NATIVE_ROUTE"));
            return;
        }
        if (apiServer == null || !apiServer.isRunning()) {
            call.resolve(removeResult(false, "SERVER_NOT_RUNNING"));
            return;
        }
        routes.removeJs(routeId);
        call.resolve(removeResult(true, null));
        notifyStateChanged();
    }

    // ================================================================ JS 回应

    @PluginMethod
    public void respondToRequest(PluginCall call) {
        String requestId = call.getString("requestId", null);
        if (requestId == null || requestId.isEmpty()) {
            call.reject("requestId is required", "E_INVALID_REQUEST_ID");
            return;
        }

        int status = readInt(call, "status", 200);
        if (status < 100 || status > 599) {
            resolveRespond(call, false, "INVALID_STATUS");
            return;
        }

        Map<String, String> headers = new LinkedHashMap<>();
        JSObject headerObject = call.getObject("headers", null);
        if (headerObject != null) {
            Iterator<String> keys = headerObject.keys();
            while (keys.hasNext()) {
                String name = keys.next();
                String value = headerObject.optString(name, null);
                String problem = validateHeader(name, value);
                if (problem != null) {
                    resolveRespond(call, false, "INVALID_HEADER");
                    return;
                }
                headers.put(name, value);
            }
        }
        String contentType = call.getString("contentType", null);
        if (contentType != null && !contentType.isEmpty() && !hasHeader(headers, "content-type")) {
            if (validateHeader("Content-Type", contentType) != null) {
                resolveRespond(call, false, "INVALID_HEADER");
                return;
            }
            headers.put("Content-Type", contentType);
        }

        String bodyBase64 = call.getString("bodyBase64", "");
        byte[] body = new byte[0];
        if (bodyBase64 != null && !bodyBase64.isEmpty()) {
            try {
                body = Base64Util.decodeStrict(bodyBase64);
            } catch (IllegalArgumentException e) {
                resolveRespond(call, false, "INVALID_BASE64");
                return;
            }
        }

        String failure = broker.complete(requestId, JsRequestBroker.JsResponse.ok(status, headers, body));
        resolveRespond(call, failure == null, failure);
    }

    // ================================================================ WebSocket 服务

    @PluginMethod
    public void startWebSocketServer(PluginCall call) {
        getBridge().executeOnMainThread(() -> {
            List<String> addedRoutes = new ArrayList<>();
            try {
                if (webSocketServer != null && webSocketServer.isRunning()) {
                    call.resolve(webSocketServerInfo());
                    return;
                }
                String host = readHost(call);
                int port = readPort(call);
                int maxConnections = clamp(readInt(call, "maxConnections", DEFAULT_MAX_CONNECTIONS), 1, 64);
                long maxMessageBytes = readLong(call, "maxMessageBytes", WebSocketServer.DEFAULT_MAX_MESSAGE_BYTES);
                if (maxMessageBytes < 0) {
                    maxMessageBytes = 0;
                }
                AccessControl accessControl = readAccessControl(call.getObject("accessControl", null));

                JSArray routeArray = call.getArray("routes");
                if (routeArray != null) {
                    for (int i = 0; i < routeArray.length(); i++) {
                        Object raw = routeArray.opt(i);
                        if (!(raw instanceof JSONObject)) {
                            throw new IllegalArgumentException("INVALID_ROUTE: routes[" + i + "] must be an object");
                        }
                        JSONObject item = (JSONObject) raw;
                        WsRoute route = wsRoutes.addJs(
                            item.optString("id", null),
                            item.optString("path", null),
                            !item.has("enabled") || item.optBoolean("enabled", true),
                            item.optString("description", null)
                        );
                        addedRoutes.add(route.id);
                    }
                }

                JSArray disabledRoutes = call.getArray("disabledRoutes");
                if (disabledRoutes != null) {
                    for (int i = 0; i < disabledRoutes.length(); i++) {
                        String routeId = disabledRoutes.optString(i, null);
                        if (routeId == null || routeId.isEmpty()) {
                            continue;
                        }
                        WsRoute route = wsRoutes.byId(routeId);
                        if (route == null) {
                            throw new IllegalArgumentException("E_NOT_FOUND: disabledRoutes[" + i + "] -> " + routeId);
                        }
                        route.setEnabled(false);
                    }
                }

                WebSocketServer server = new WebSocketServer(
                    host,
                    port,
                    maxConnections,
                    maxMessageBytes,
                    accessControl,
                    wsRoutes,
                    this,
                    this
                );
                server.start();
                webSocketServer = server;
                Log.i(TAG, "websocket server started on " + host + ":" + server.port() + " routes=" + wsRoutes.count());
                call.resolve(webSocketServerInfo());
                notifyStateChanged();
            } catch (Exception e) {
                wsRoutes.rollbackJs(addedRoutes);
                if (webSocketServer != null && webSocketServer.isRunning()) {
                    webSocketServer.stop();
                }
                webSocketServer = null;
                reject(call, "startWebSocketServer", e);
            }
        });
    }

    @PluginMethod
    public void stopWebSocketServer(PluginCall call) {
        getBridge().executeOnMainThread(() -> {
            if (webSocketServer != null) {
                webSocketServer.stop();
            }
            wsRoutes.removeAllJs();
            call.resolve(webSocketServerInfo());
            notifyStateChanged();
        });
    }

    @PluginMethod
    public void getWebSocketServerInfo(PluginCall call) {
        getBridge().executeOnMainThread(() -> call.resolve(webSocketServerInfo()));
    }

    // ---------------------------------------------------------------- WebSocket 路由

    @PluginMethod
    public void listWsRoutes(PluginCall call) {
        List<WsRoute> snapshot = wsRoutes.snapshot();
        JSArray array = new JSArray();
        int enabled = 0;
        int nativeCount = 0;
        int jsCount = 0;
        for (WsRoute route : snapshot) {
            array.put(wsRouteInfo(route));
            if (route.isEnabled()) {
                enabled++;
            }
            if ("native".equals(route.source)) {
                nativeCount++;
            } else {
                jsCount++;
            }
        }
        JSObject summary = new JSObject();
        summary.put("total", snapshot.size());
        summary.put("enabled", enabled);
        summary.put("native", nativeCount);
        summary.put("js", jsCount);

        JSObject result = new JSObject();
        result.put("routes", array);
        result.put("summary", summary);
        call.resolve(result);
    }

    @PluginMethod
    public void setWsRouteEnabled(PluginCall call) {
        String routeId = call.getString("routeId", null);
        if (routeId == null || routeId.isEmpty()) {
            call.reject("routeId is required", "E_INVALID_ROUTE_ID");
            return;
        }
        WsRoute route = wsRoutes.byId(routeId);
        if (route == null) {
            call.reject("route not found: " + routeId, "E_NOT_FOUND");
            return;
        }
        Boolean enabled = call.getBoolean("enabled", Boolean.TRUE);
        route.setEnabled(enabled == null || enabled);
        call.resolve(wsRouteInfo(route));
        notifyStateChanged();
    }

    @PluginMethod
    public void addWsRoute(PluginCall call) {
        if (webSocketServer == null || !webSocketServer.isRunning()) {
            call.reject("WebSocket server is not running; call startWebSocketServer() first", "E_SERVER_NOT_RUNNING");
            return;
        }
        try {
            WsRoute route = wsRoutes.addJs(
                call.getString("id", null),
                call.getString("path", null),
                !Boolean.FALSE.equals(call.getBoolean("enabled", Boolean.TRUE)),
                call.getString("description", null)
            );
            call.resolve(wsRouteInfo(route));
            notifyStateChanged();
        } catch (IllegalArgumentException e) {
            call.reject(safeMessage(e), errorCode(e));
        }
    }

    @PluginMethod
    public void removeWsRoute(PluginCall call) {
        String routeId = call.getString("routeId", null);
        if (routeId == null || routeId.isEmpty()) {
            call.reject("routeId is required", "E_INVALID_ROUTE_ID");
            return;
        }
        WsRoute route = wsRoutes.byId(routeId);
        if (route == null) {
            call.resolve(removeResult(false, "NOT_FOUND"));
            return;
        }
        if (!"js".equals(route.source)) {
            call.resolve(removeResult(false, "NATIVE_ROUTE"));
            return;
        }
        if (webSocketServer == null || !webSocketServer.isRunning()) {
            call.resolve(removeResult(false, "SERVER_NOT_RUNNING"));
            return;
        }
        wsRoutes.removeJs(routeId);
        call.resolve(removeResult(true, null));
        notifyStateChanged();
    }

    // ---------------------------------------------------------------- WebSocket 发送 / 关闭

    @PluginMethod
    public void wsSend(PluginCall call) {
        String connectionId = call.getString("connectionId", null);
        if (connectionId == null || connectionId.isEmpty()) {
            call.reject("connectionId is required", "E_INVALID_CONNECTION_ID");
            return;
        }
        JSONObject data = call.getData();
        Object rawText = data.has("text") && !data.isNull("text") ? data.opt("text") : null;
        Object rawBody = data.has("bodyBase64") && !data.isNull("bodyBase64") ? data.opt("bodyBase64") : null;
        if ((rawText == null) == (rawBody == null)) {
            resolveWsSend(call, false, "INVALID_MESSAGE");
            return;
        }
        boolean textMode = rawText != null;
        if (textMode && !(rawText instanceof String)) {
            resolveWsSend(call, false, "INVALID_MESSAGE");
            return;
        }
        if (!textMode && !(rawBody instanceof String)) {
            resolveWsSend(call, false, "INVALID_BASE64");
            return;
        }
        byte[] body = null;
        if (!textMode) {
            try {
                body = Base64Util.decodeStrict((String) rawBody);
            } catch (IllegalArgumentException e) {
                resolveWsSend(call, false, "INVALID_BASE64");
                return;
            }
        }
        WsConnection connection = webSocketServer == null ? null : webSocketServer.connection(connectionId);
        if (connection == null) {
            resolveWsSend(call, false, "UNKNOWN_CONNECTION");
            return;
        }
        if (!connection.isOpen()) {
            resolveWsSend(call, false, "CONNECTION_CLOSED");
            return;
        }
        long limit = webSocketServer.limitBytes();
        if (textMode) {
            if (((String) rawText).getBytes(java.nio.charset.StandardCharsets.UTF_8).length > limit) {
                resolveWsSend(call, false, "MESSAGE_TOO_LARGE");
                return;
            }
        } else if (body.length > limit) {
            resolveWsSend(call, false, "MESSAGE_TOO_LARGE");
            return;
        }
        boolean ok = textMode ? connection.sendText((String) rawText) : connection.sendBinary(body);
        if (ok) {
            resolveWsSend(call, true, null);
        } else {
            resolveWsSend(call, false, connection.isOpen() ? "SEND_FAILED" : "CONNECTION_CLOSED");
        }
    }

    @PluginMethod
    public void wsCloseConnection(PluginCall call) {
        String connectionId = call.getString("connectionId", null);
        if (connectionId == null || connectionId.isEmpty()) {
            call.reject("connectionId is required", "E_INVALID_CONNECTION_ID");
            return;
        }
        int code = readInt(call, "code", 1000);
        if (!WsConnection.isValidCloseCode(code)) {
            resolveWsClose(call, false, "INVALID_CODE");
            return;
        }
        String reason = call.getString("reason", "");
        if (reason == null) {
            reason = "";
        }
        if (reason.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 123) {
            resolveWsClose(call, false, "INVALID_REASON");
            return;
        }
        WsConnection connection = webSocketServer == null ? null : webSocketServer.connection(connectionId);
        if (connection == null) {
            resolveWsClose(call, false, "UNKNOWN_CONNECTION");
            return;
        }
        if (!connection.isOpen()) {
            resolveWsClose(call, false, "CONNECTION_CLOSED");
            return;
        }
        connection.close(code, reason);
        resolveWsClose(call, true, null);
    }

    private void resolveWsSend(PluginCall call, boolean ok, String reason) {
        JSObject result = new JSObject();
        result.put("ok", ok);
        if (!ok && reason != null) {
            result.put("reason", reason);
        }
        call.resolve(result);
    }

    private void resolveWsClose(PluginCall call, boolean ok, String reason) {
        JSObject result = new JSObject();
        result.put("ok", ok);
        if (!ok && reason != null) {
            result.put("reason", reason);
        }
        call.resolve(result);
    }

    // ================================================================ 生命周期

    @Override
    protected void handleOnDestroy() {
        if (webSocketServer != null) {
            webSocketServer.stop();
        }
        if (apiServer != null) {
            apiServer.stop();
        }
        if (staticServer != null) {
            staticServer.stop();
        }
        super.handleOnDestroy();
    }

    // ================================================================ ApiServer.JsBridge

    @Override
    public boolean hasJsHandler() {
        return hasListeners(EVENT_REQUEST);
    }

    @Override
    public void deliver(JSObject payload) {
        // 从工作线程派发 → 切到主线程再走桥（notifyListeners 内部会 eval）
        getBridge().executeOnMainThread(() -> {
            try {
                notifyListeners(EVENT_REQUEST, payload);
            } catch (Exception e) {
                Log.w(TAG, "cannot deliver request to JS: " + safeMessage(e));
            }
        });
    }

    // ================================================================ WebSocketServer.JsBridge / Observer

    @Override
    public boolean hasHandler() {
        return hasListeners(EVENT_WS_CONNECTION);
    }

    @Override
    public void onOpen(WsConnection connection) {
        WsRequest request = connection.request();
        JSObject payload = new JSObject();
        payload.put("connectionId", connection.id());
        payload.put("routeId", request.routeId());
        payload.put("routePath", request.routePath());
        payload.put("path", request.path());
        payload.put("url", request.url());
        payload.put("query", mapToJSObject(request.query()));
        payload.put("headers", mapToJSObject(request.headers()));
        payload.put("params", mapToJSObject(request.params()));
        payload.put("remoteAddress", request.remoteAddress());
        payload.put("connectedAt", request.connectedAt());
        deliverWsEvent(EVENT_WS_CONNECTION, payload);
    }

    @Override
    public void onMessage(WsConnection connection, WsMessage message) {
        JSObject payload = new JSObject();
        payload.put("connectionId", connection.id());
        payload.put("routeId", connection.request().routeId());
        payload.put("isBinary", message.isBinary());
        payload.put("text", message.isText() ? message.text() : "");
        payload.put(
            "bodyBase64",
            message.bytes() == 0 ? "" : android.util.Base64.encodeToString(message.body(), android.util.Base64.NO_WRAP)
        );
        payload.put("bodyBytes", message.bytes());
        payload.put("receivedAt", message.receivedAt());
        deliverWsEvent(EVENT_WS_MESSAGE, payload);
    }

    @Override
    public void onClose(WsConnection connection) {
        JSObject payload = new JSObject();
        payload.put("connectionId", connection.id());
        payload.put("routeId", connection.request().routeId());
        payload.put("code", connection.closeCode());
        payload.put("reason", connection.closeReason());
        payload.put("closedAt", System.currentTimeMillis());
        deliverWsEvent(EVENT_WS_CLOSE, payload);
    }

    @Override
    public void onWsError(String message, Throwable error) {
        Log.w(TAG, "websocket: " + message + " -> " + (error == null ? "unknown" : safeMessage(error)));
    }

    private void deliverWsEvent(String event, JSObject payload) {
        getBridge().executeOnMainThread(() -> {
            try {
                notifyListeners(event, payload);
            } catch (Exception e) {
                Log.w(TAG, "cannot deliver " + event + " to JS: " + safeMessage(e));
            }
        });
    }

    private static JSObject mapToJSObject(Map<String, String> map) {
        JSObject object = new JSObject();
        for (Map.Entry<String, String> entry : map.entrySet()) {
            object.put(entry.getKey(), entry.getValue());
        }
        return object;
    }

    // ================================================================ 观测（日志事件）

    @Override
    public void onRequestLog(ServerLog entry) {
        if (!hasListeners(EVENT_LOG)) {
            return;
        }
        JSObject payload = new JSObject();
        payload.put("server", entry.server);
        payload.put("method", entry.method);
        payload.put("path", entry.path);
        payload.put("status", entry.status);
        payload.put("bytes", entry.bytes);
        payload.put("durationMs", entry.durationMs);
        payload.put("routeId", entry.routeId);
        payload.put("forwardedToJs", entry.forwardedToJs);
        payload.put("remoteAddress", entry.remoteAddress);
        payload.put("timestamp", entry.timestamp);
        getBridge().executeOnMainThread(() -> {
            try {
                notifyListeners(EVENT_LOG, payload);
            } catch (Exception ignored) {
                // 忽略
            }
        });
    }

    @Override
    public void onError(String server, String message, Throwable error) {
        Log.w(TAG, server + ": " + message + " -> " + (error == null ? "unknown" : safeMessage(error)));
    }

    // ================================================================ 状态快照

    private JSObject staticServerInfo() {
        boolean running = staticServer != null && staticServer.isRunning();
        StaticFileServer.Options options = staticServer == null ? null : staticServer.options();
        JSObject info = new JSObject();
        info.put("running", running);
        info.put("port", running ? staticServer.port() : 0);
        info.put("baseUrl", running ? baseUrl(options.host, staticServer.port()) : "");
        info.put("host", options == null ? "" : options.host);
        info.put("rootPath", staticServer == null || staticServer.root() == null ? "" : staticServer.root().getAbsolutePath());
        info.put("indexFiles", toJSArray(options == null ? new String[0] : options.indexFiles));
        info.put("directoryListing", options != null && options.directoryListing);
        info.put("spaFallback", options != null && options.spaFallback);
        info.put("enableRange", options == null || options.enableRange);
        info.put("showHidden", options != null && options.showHidden);
        info.put("cacheControl", options == null ? "no-store" : options.cacheControl);
        info.put("maxConnections", options == null ? DEFAULT_MAX_CONNECTIONS : options.maxConnections);
        info.put("accessControl", accessControlInfo(options == null ? null : options.accessControl));
        info.put("requests", staticServer == null ? 0 : staticServer.requests());
        info.put("bytesServed", staticServer == null ? 0 : staticServer.bytesServed());
        info.put("startedAt", running ? staticServer.startedAt() : 0);
        return info;
    }

    private JSObject apiServerInfo() {
        boolean running = apiServer != null && apiServer.isRunning();
        String host = apiServer == null ? "" : apiServer.host();
        JSObject info = new JSObject();
        info.put("running", running);
        info.put("port", running ? apiServer.port() : 0);
        info.put("baseUrl", running ? baseUrl(host, apiServer.port()) : "");
        info.put("host", host);
        info.put("routeCount", routes.count());
        info.put("enabledRouteCount", routes.enabledCount());
        info.put("nativeRouteCount", routes.nativeCount());
        info.put("jsRouteCount", routes.jsCount());
        info.put("requests", apiServer == null ? 0 : apiServer.requests());
        info.put("pendingJsRequests", apiServer == null ? 0 : apiServer.pendingJsRequests());
        info.put("maxBodyBytes", apiServer == null ? DEFAULT_MAX_BODY_BYTES : apiServer.maxBodyBytes());
        info.put("maxConnections", apiServer == null ? DEFAULT_MAX_CONNECTIONS : apiServer.maxConnections());
        info.put("jsTimeoutMs", apiServer == null ? DEFAULT_JS_TIMEOUT_MS : apiServer.jsTimeoutMs());
        info.put("accessControl", accessControlInfo(apiServer == null ? null : apiServer.accessControl()));
        info.put("startedAt", running ? apiServer.startedAt() : 0);
        return info;
    }

    private JSObject webSocketServerInfo() {
        boolean running = webSocketServer != null && webSocketServer.isRunning();
        String host = webSocketServer == null ? "" : webSocketServer.host();
        JSObject info = new JSObject();
        info.put("running", running);
        info.put("port", running ? webSocketServer.port() : 0);
        info.put("baseUrl", running ? wsBaseUrl(host, webSocketServer.port()) : "");
        info.put("host", host);
        info.put("routeCount", wsRoutes.count());
        info.put("enabledRouteCount", wsRoutes.enabledCount());
        info.put("nativeRouteCount", wsRoutes.nativeCount());
        info.put("jsRouteCount", wsRoutes.jsCount());
        info.put("connections", webSocketServer == null ? 0 : webSocketServer.connectionsTotal());
        info.put("activeConnections", webSocketServer == null ? 0 : webSocketServer.activeConnections());
        info.put("messagesReceived", webSocketServer == null ? 0 : webSocketServer.messagesReceived());
        info.put("messagesSent", webSocketServer == null ? 0 : webSocketServer.messagesSent());
        info.put(
            "maxMessageBytes",
            webSocketServer == null ? WebSocketServer.DEFAULT_MAX_MESSAGE_BYTES : webSocketServer.maxMessageBytes()
        );
        info.put("maxConnections", webSocketServer == null ? DEFAULT_MAX_CONNECTIONS : webSocketServer.maxConnections());
        info.put("accessControl", accessControlInfo(webSocketServer == null ? null : webSocketServer.accessControl()));
        info.put("startedAt", running ? webSocketServer.startedAt() : 0);
        return info;
    }

    private JSObject wsRouteInfo(WsRoute route) {
        JSObject info = new JSObject();
        info.put("id", route.id);
        info.put("path", route.path);
        info.put("source", route.source);
        info.put("enabled", route.isEnabled());
        info.put("description", route.description);
        info.put("createdAt", route.createdAt);
        info.put("connections", route.connections.get());
        info.put("activeConnections", route.activeConnections.get());
        info.put("messagesReceived", route.messagesReceived.get());
        info.put("failures", route.failures.get());
        info.put("lastConnectionAt", route.lastConnectionAt.get());
        return info;
    }

    private String wsBaseUrl(String host, int port) {
        // baseUrl() 返回 http://host:port；改成 ws:// 即可（host 的格式规则完全一样）。
        return "ws" + baseUrl(host, port).substring(4);
    }

    private JSObject accessControlInfo(AccessControl control) {
        AccessControl resolved = control == null ? AccessControl.allowAll() : control;
        JSObject info = new JSObject();
        info.put("allowedOrigins", toJSArray(resolved.allowedOrigins.toArray(new String[0])));
        info.put("requireToken", resolved.requireToken);
        info.put("tokenCount", resolved.tokens.size());
        info.put("tokenHeader", resolved.tokenHeader);
        info.put("tokenQueryParam", resolved.tokenQueryParam);
        info.put("allowMissingOrigin", resolved.allowMissingOrigin);
        return info;
    }

    private JSObject routeInfo(Route route) {
        JSObject info = new JSObject();
        info.put("id", route.id);
        info.put("method", route.method);
        info.put("path", route.path);
        info.put("source", route.source);
        info.put("enabled", route.isEnabled());
        info.put("description", route.description);
        info.put("createdAt", route.createdAt);
        info.put("requests", route.requests.get());
        info.put("failures", route.failures.get());
        info.put("lastRequestAt", route.lastRequestAt.get());
        return info;
    }

    private void notifyStateChanged() {
        getBridge().executeOnMainThread(() -> {
            JSObject state = new JSObject();
            state.put(
                "staticServer",
                staticServer != null && staticServer.isRunning() ? staticServerInfo() : JSONObject.NULL
            );
            state.put("apiServer", apiServer != null && apiServer.isRunning() ? apiServerInfo() : JSONObject.NULL);
            state.put(
                "webSocketServer",
                webSocketServer != null && webSocketServer.isRunning() ? webSocketServerInfo() : JSONObject.NULL
            );
            try {
                notifyListeners(EVENT_STATE, state);
            } catch (Exception ignored) {
                // 忽略
            }
        });
    }

    // ================================================================ 参数解析

    private String readHost(PluginCall call) {
        String host = nonEmpty(call.getString("host", DEFAULT_HOST), DEFAULT_HOST);
        if (!"127.0.0.1".equals(host) && !"::1".equals(host) && !"localhost".equals(host) && !"0.0.0.0".equals(host)) {
            throw new IllegalArgumentException(
                "E_INVALID_HOST: host must be 127.0.0.1, ::1, localhost or 0.0.0.0 (got " + host + ")"
            );
        }
        return host;
    }

    private int readPort(PluginCall call) {
        int port = readInt(call, "port", 0);
        if (port < 0 || port > 65535) {
            throw new IllegalArgumentException("E_INVALID_PORT: port must be 0..65535 (got " + port + ")");
        }
        return port;
    }

    private int readInt(PluginCall call, String key, int fallback) {
        Integer value = call.getInt(key, fallback);
        return value == null ? fallback : value;
    }

    /** `getLong()` 只认 Long 类型的 JSON 值（小整数会被解析成 Integer），所以自己转。 */
    private long readLong(PluginCall call, String key, long fallback) {
        Object raw = call.getData().opt(key);
        if (raw instanceof Number) {
            return ((Number) raw).longValue();
        }
        if (raw instanceof String) {
            try {
                return Long.parseLong(((String) raw).trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private String[] readStringArray(JSArray array, String[] fallback) {
        if (array == null || array.length() == 0) {
            return fallback;
        }
        List<String> values = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            String value = array.optString(i, null);
            if (value != null && !value.trim().isEmpty()) {
                values.add(value.trim());
            }
        }
        return values.isEmpty() ? fallback : values.toArray(new String[0]);
    }

    private Map<String, String> readHeaders(JSObject object) {
        Map<String, String> headers = new LinkedHashMap<>();
        if (object == null) {
            return headers;
        }
        Iterator<String> keys = object.keys();
        while (keys.hasNext()) {
            String name = keys.next();
            String value = object.optString(name, null);
            if (name == null || value == null) {
                continue;
            }
            if (validateHeader(name, value) != null) {
                throw new IllegalArgumentException("INVALID_HEADER: " + name);
            }
            headers.put(name, value);
        }
        return headers;
    }

    private AccessControl readAccessControl(JSObject object) {
        if (object == null) {
            return AccessControl.allowAll();
        }
        List<String> origins = new ArrayList<>();
        JSONArray originArray = object.optJSONArray("allowedOrigins");
        if (originArray != null) {
            for (int i = 0; i < originArray.length(); i++) {
                String origin = originArray.optString(i, null);
                if (origin != null && !origin.trim().isEmpty()) {
                    origins.add(origin.trim());
                }
            }
        }
        List<String> tokens = new ArrayList<>();
        JSONArray tokenArray = object.optJSONArray("tokens");
        if (tokenArray != null) {
            for (int i = 0; i < tokenArray.length(); i++) {
                String token = tokenArray.optString(i, null);
                if (token != null && !token.isEmpty()) {
                    tokens.add(token);
                }
            }
        }
        boolean requireToken = object.optBoolean("requireToken", false);
        String tokenHeader = object.optString("tokenHeader", AccessControl.DEFAULT_TOKEN_HEADER);
        String tokenQuery = object.optString("tokenQueryParam", AccessControl.DEFAULT_TOKEN_QUERY);
        boolean allowMissingOrigin = object.optBoolean("allowMissingOrigin", true);
        return AccessControl.create(origins, requireToken, tokens, tokenHeader, tokenQuery, allowMissingOrigin);
    }

    private File resolveRootDir(String option) {
        String raw = option == null ? "" : option.trim();
        if (raw.isEmpty()) {
            throw new IllegalArgumentException("E_INVALID_ROOT: rootDir is required (absolute path on this device)");
        }
        if (raw.startsWith("file://")) {
            raw = raw.substring("file://".length());
        }
        if (!raw.startsWith("/")) {
            throw new IllegalArgumentException("E_INVALID_ROOT: rootDir must be an absolute path (got " + raw + ")");
        }
        File directory = new File(raw);
        if (!directory.exists()) {
            throw new IllegalArgumentException("E_INVALID_ROOT: directory does not exist: " + raw);
        }
        if (!directory.isDirectory()) {
            throw new IllegalArgumentException("E_INVALID_ROOT: not a directory: " + raw);
        }
        if (!directory.canRead()) {
            throw new IllegalArgumentException("E_INVALID_ROOT: directory is not readable: " + raw);
        }
        try {
            return new File(directory.getCanonicalPath());
        } catch (IOException e) {
            throw new IllegalArgumentException("E_INVALID_ROOT: " + e.getMessage());
        }
    }

    // ================================================================ 工具

    private String baseUrl(String host, int port) {
        String hostPart = host == null ? DEFAULT_HOST : host;
        if ("0.0.0.0".equals(hostPart)) {
            // 对外访问要用设备 IP；这里给 loopback，方便 App 内直接访问
            hostPart = "127.0.0.1";
        } else if ("::1".equals(hostPart)) {
            hostPart = "[::1]";
        }
        return "http://" + hostPart + ":" + port;
    }

    private static JSArray toJSArray(String[] values) {
        JSArray array = new JSArray();
        if (values != null) {
            for (String value : values) {
                array.put(value);
            }
        }
        return array;
    }

    private JSObject removeResult(boolean removed, String reason) {
        JSObject result = new JSObject();
        result.put("removed", removed);
        if (reason != null) {
            result.put("reason", reason);
        }
        return result;
    }

    private void resolveRespond(PluginCall call, boolean ok, String reason) {
        JSObject result = new JSObject();
        result.put("ok", ok);
        if (!ok && reason != null) {
            result.put("reason", reason);
        }
        call.resolve(result);
    }

    private void rollbackJsRoutes(List<String> addedIds) {
        for (String id : addedIds) {
            try {
                routes.removeJs(id);
            } catch (IllegalArgumentException ignored) {
                // 已经删掉了
            }
        }
    }

    private void reject(PluginCall call, String method, Exception error) {
        String message = method + " failed: " + safeMessage(error);
        Log.w(TAG, message);
        call.reject(message, errorCode(error));
    }

    /** 把异常映射成稳定的错误码（JS 侧可程序化处理）。 */
    private String errorCode(Exception error) {
        if (error instanceof BindException) {
            return "E_PORT_IN_USE";
        }
        if (error instanceof UnknownHostException) {
            return "E_INVALID_HOST";
        }
        String message = error.getMessage();
        if (message != null) {
            int colon = message.indexOf(':');
            String prefix = colon > 0 ? message.substring(0, colon) : message;
            if (prefix.startsWith("E_") || prefix.startsWith("INVALID_") || prefix.startsWith("DUPLICATE_")
                || prefix.startsWith("NOT_FOUND") || prefix.startsWith("NATIVE_ROUTE")) {
                return prefix;
            }
        }
        return "E_START_FAILED";
    }

    private static String validateHeader(String name, String value) {
        if (name == null || name.isEmpty() || name.length() > 128) {
            return "INVALID_HEADER_NAME";
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            boolean allowed = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                || c == '-' || c == '_';
            if (!allowed) {
                return "INVALID_HEADER_NAME";
            }
        }
        if (value == null || value.length() > 8192) {
            return "INVALID_HEADER_VALUE";
        }
        if (value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0 || value.indexOf('\0') >= 0) {
            return "INVALID_HEADER_VALUE";
        }
        return null;
    }

    private static boolean hasHeader(Map<String, String> headers, String name) {
        for (String key : headers.keySet()) {
            if (key.equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    private static String nonEmpty(String value, String fallback) {
        return value == null || value.trim().isEmpty() ? fallback : value.trim();
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static String safeMessage(Throwable error) {
        if (error == null) {
            return "unknown error";
        }
        String message = error.getMessage();
        if (message == null || message.isEmpty()) {
            return error.getClass().getSimpleName();
        }
        return message;
    }
}
