package capacitorlocalserver;

import android.util.Base64;
import android.util.Log;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * **WebSocket 服务内核**（Android，RFC 6455 子集，零第三方依赖）。
 *
 * 和 {@link HttpServerCore} / {@link ApiServer} 完全独立：自己的端口、路由表、ACL、连接限流。
 *
 * 一次连接的生命周期：
 * 1. 读 HTTP/1.1 握手请求（GET + Upgrade: websocket + Sec-WebSocket-Key/Version 13）；
 * 2. ACL（Origin 白名单 + token）→ 路由匹配（{@link WsRouteRegistry}）→ 禁用 / 无监听者拒绝；
 * 3. 回 `101 Switching Protocols`；
 * 4. 交给路由的原生处理函数（{@link WsRoute.NativeHandler}）或转交 JS（`forwardToJs()`）；
 * 5. 连接关闭后清理、计数。
 *
 * 协议限制（够用就好的子集）：不支持子协议（Sec-WebSocket-Protocol）、不支持扩展
 * （permessage-deflate 等）、不做 keep-alive 式的 ping 心跳（客户端 ping 会自动 pong）。
 */
final class WebSocketServer {

    /** 转交 JS 用的桥（由插件实现）。 */
    interface JsBridge {
        boolean hasHandler();

        void onOpen(WsConnection connection);

        void onMessage(WsConnection connection, WsMessage message);

        void onClose(WsConnection connection);
    }

    interface Observer {
        void onWsError(String message, Throwable error);
    }

    static final long DEFAULT_MAX_MESSAGE_BYTES = 32L * 1024 * 1024;
    /** 即使 `maxMessageBytes = 0`（不限制）也不会超过这个值。 */
    static final long HARD_MAX_MESSAGE_BYTES = 64L * 1024 * 1024;

    private static final int HANDSHAKE_TIMEOUT_MS = 20_000;
    private static final int MAX_HEADER_LINE = 8192;
    private static final int MAX_HEADER_LINES = 64;
    private static final int MAX_HEADER_TOTAL = 32 * 1024;
    private static final String WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    private static final String TAG = "LocalServerWs";

    /** 握手阶段的 HTTP 错误：带状态码 / 错误码 / 额外响应头。 */
    static final class HandshakeError extends RuntimeException {
        final int status;
        final String code;
        final Map<String, String> extraHeaders;

        HandshakeError(int status, String code, String message, Map<String, String> extraHeaders) {
            super(message);
            this.status = status;
            this.code = code;
            this.extraHeaders = extraHeaders;
        }

        HandshakeError(int status, String code, String message) {
            this(status, code, message, null);
        }
    }

    private static final class Handshake {
        String method;
        String target;
        String path;
        String rawQuery;
        Map<String, String> query;
        Map<String, String> headers;
        String key;
        WsRoute route;
        Map<String, String> params;
    }

    private final String host;
    private final int requestedPort;
    private final int maxConnections;
    private final long configuredMaxMessageBytes;
    private final long effectiveMaxMessageBytes;
    private final AccessControl accessControl;
    private final WsRouteRegistry registry;
    private final JsBridge bridge;
    private final Observer observer;

    private final Object lock = new Object();
    private final Semaphore slots;
    private final Map<String, WsConnection> connections = new ConcurrentHashMap<>();
    private final AtomicLong connectionsTotal = new AtomicLong();
    private final AtomicLong messagesReceived = new AtomicLong();
    private final AtomicLong messagesSent = new AtomicLong();

    private ServerSocket serverSocket;
    private ExecutorService executor;
    private Thread acceptThread;
    private volatile boolean running;
    private volatile int boundPort;
    private volatile long startedAt;

    WebSocketServer(
        String host,
        int port,
        int maxConnections,
        long maxMessageBytes,
        AccessControl accessControl,
        WsRouteRegistry registry,
        JsBridge bridge,
        Observer observer
    ) {
        this.host = host == null || host.trim().isEmpty() ? "127.0.0.1" : host.trim();
        this.requestedPort = port;
        this.maxConnections = Math.max(1, maxConnections);
        this.configuredMaxMessageBytes = Math.max(0, maxMessageBytes);
        this.effectiveMaxMessageBytes = this.configuredMaxMessageBytes <= 0
            ? HARD_MAX_MESSAGE_BYTES
            : Math.min(this.configuredMaxMessageBytes, HARD_MAX_MESSAGE_BYTES);
        this.accessControl = accessControl == null ? AccessControl.allowAll() : accessControl;
        this.registry = registry;
        this.bridge = bridge;
        this.observer = observer;
        this.slots = new Semaphore(this.maxConnections);
    }

    // ---------------------------------------------------------------- 生命周期

    int start() throws IOException {
        synchronized (lock) {
            if (running) {
                return boundPort;
            }
            ServerSocket socket = new ServerSocket();
            try {
                socket.setReuseAddress(true);
                InetSocketAddress address;
                if (isWildcardHost(host)) {
                    address = new InetSocketAddress(InetAddress.getByName("0.0.0.0"), requestedPort);
                } else {
                    address = new InetSocketAddress(InetAddress.getByName(host), requestedPort);
                }
                socket.bind(address, 50);
                boundPort = socket.getLocalPort();
                serverSocket = socket;
                executor = Executors.newCachedThreadPool(runnable -> {
                    Thread thread = new Thread(runnable, "local-server-ws-worker");
                    thread.setDaemon(true);
                    return thread;
                });
                running = true;
                startedAt = System.currentTimeMillis();
                acceptThread = new Thread(this::acceptLoop, "local-server-ws-accept");
                acceptThread.setDaemon(true);
                acceptThread.start();
                Log.i(TAG, "websocket server listening on " + host + ":" + boundPort);
                return boundPort;
            } catch (IOException e) {
                closeQuietly(socket);
                throw e;
            }
        }
    }

    void stop() {
        ServerSocket socket;
        Thread accept;
        ExecutorService pool;
        synchronized (lock) {
            if (!running && serverSocket == null) {
                return;
            }
            running = false;
            socket = serverSocket;
            serverSocket = null;
            accept = acceptThread;
            acceptThread = null;
            pool = executor;
            executor = null;
        }
        closeQuietly(socket);
        if (accept != null) {
            accept.interrupt();
            try {
                accept.join(300);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        // 关闭连接要写 close 帧（网络 IO 不能做在主线程上：Android StrictMode 会抛
        // NetworkOnMainThreadException），所以交给一个临时后台线程。
        final List<WsConnection> closing = new ArrayList<>(connections.values());
        if (!closing.isEmpty()) {
            Thread closer = new Thread(() -> {
                for (WsConnection connection : closing) {
                    try {
                        connection.close(1001, "server stopping");
                    } catch (Exception ignored) {
                        // 忽略单个连接关闭失败
                    }
                }
            }, "local-server-ws-closer");
            closer.setDaemon(true);
            closer.start();
            try {
                closer.join(800);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (pool != null) {
            pool.shutdownNow();
            try {
                pool.awaitTermination(500, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        // 兜底：stop 期间才完成握手的连接（极少见）直接关 socket，不再写 close 帧
        for (WsConnection connection : new ArrayList<>(connections.values())) {
            connection.forceCloseQuietly();
        }
        connections.clear();
        boundPort = 0;
        startedAt = 0;
        Log.i(TAG, "websocket server stopped");
    }

    boolean isRunning() {
        return running;
    }

    int port() {
        return running ? boundPort : 0;
    }

    String host() {
        return host;
    }

    long maxMessageBytes() {
        return configuredMaxMessageBytes;
    }

    /** 实际生效的单条消息上限（`0` 时是硬上限；大于硬上限时按硬上限）。 */
    long limitBytes() {
        return effectiveMaxMessageBytes;
    }

    long maxConnections() {
        return maxConnections;
    }

    AccessControl accessControl() {
        return accessControl;
    }

    WsRouteRegistry registry() {
        return registry;
    }

    JsBridge bridge() {
        return bridge;
    }

    long startedAt() {
        return startedAt;
    }

    long connectionsTotal() {
        return connectionsTotal.get();
    }

    int activeConnections() {
        return connections.size();
    }

    long messagesReceived() {
        return messagesReceived.get();
    }

    long messagesSent() {
        return messagesSent.get();
    }

    WsConnection connection(String connectionId) {
        return connectionId == null ? null : connections.get(connectionId);
    }

    void recordMessageReceived(WsRoute route) {
        messagesReceived.incrementAndGet();
        if (route != null) {
            route.messagesReceived.incrementAndGet();
        }
    }

    void recordMessageSent() {
        messagesSent.incrementAndGet();
    }

    void recordFailure(WsRoute route) {
        if (route != null) {
            route.failures.incrementAndGet();
        }
    }

    // ---------------------------------------------------------------- 接受连接

    private void acceptLoop() {
        while (running) {
            ServerSocket socket;
            ExecutorService pool;
            synchronized (lock) {
                socket = serverSocket;
                pool = executor;
            }
            if (socket == null || pool == null) {
                return;
            }
            Socket client;
            try {
                client = socket.accept();
            } catch (IOException e) {
                if (!running) {
                    return;
                }
                continue;
            }
            if (!slots.tryAcquire()) {
                closeQuietly(client);
                continue;
            }
            try {
                pool.execute(() -> {
                    try {
                        handleConnection(client);
                    } finally {
                        slots.release();
                    }
                });
            } catch (RejectedExecutionException e) {
                slots.release();
                closeQuietly(client);
            }
        }
    }

    private void handleConnection(Socket socket) {
        WsConnection connection = null;
        OutputStream out = null;
        try {
            socket.setSoTimeout(HANDSHAKE_TIMEOUT_MS);
            socket.setTcpNoDelay(true);
            InputStream in = new BufferedInputStream(socket.getInputStream(), 16 * 1024);
            out = new BufferedOutputStream(socket.getOutputStream(), 32 * 1024);

            Handshake handshake;
            try {
                handshake = readHandshake(in);
            } catch (HandshakeError e) {
                writeHttpError(out, e.status, e.code, e.getMessage(), e.extraHeaders);
                return;
            }

            WsRoute route = handshake.route;
            if (!running) {
                writeHttpError(out, 503, "E_SERVER_STOPPED", "server is stopping", null);
                return;
            }
            String remote = "";
            if (socket.getInetAddress() != null) {
                remote = socket.getInetAddress().getHostAddress();
            }
            WsRequest request = new WsRequest(
                handshake.method,
                handshake.path,
                handshake.target,
                handshake.query,
                handshake.headers,
                route.id,
                route.path,
                handshake.params,
                remote,
                System.currentTimeMillis()
            );

            writeHandshake(out, handshake.key);

            connection = new WsConnection(
                this,
                socket,
                in,
                out,
                "ws-" + UUID.randomUUID().toString(),
                request,
                route
            );
            connections.put(connection.id(), connection);
            connectionsTotal.incrementAndGet();
            route.connections.incrementAndGet();
            route.activeConnections.incrementAndGet();
            route.lastConnectionAt.set(System.currentTimeMillis());
            socket.setSoTimeout(0); // 长连接：不再有握手超时

            try {
                if (route.isJsOnly()) {
                    connection.forwardToJs();
                } else {
                    route.nativeHandler().handle(request, connection);
                }
            } catch (Exception e) {
                route.failures.incrementAndGet();
                reportError("handler failed for " + route.id, e);
                connection.close(1011, "handler error");
            }
            if (connection.isOpen()) {
                connection.close(1000, "handler returned");
            }
        } catch (SocketTimeoutException e) {
            try {
                writeHttpError(out, 408, "E_REQUEST_TIMEOUT", "websocket handshake timed out", null);
            } catch (IOException ignored) {
                // 对端已断开
            }
        } catch (IOException e) {
            Log.d(TAG, "connection ended: " + e.getMessage());
        } catch (Exception e) {
            reportError("unexpected websocket failure", e);
        } finally {
            if (connection != null) {
                connections.remove(connection.id());
                connection.route().activeConnections.decrementAndGet();
            }
            closeQuietly(socket);
            slots.release();
        }
    }

    // ---------------------------------------------------------------- 握手

    private Handshake readHandshake(InputStream in) throws IOException {
        Handshake h = new Handshake();
        String requestLine = readLine(in, MAX_HEADER_LINE);
        while (requestLine != null && requestLine.isEmpty()) {
            requestLine = readLine(in, MAX_HEADER_LINE);
        }
        if (requestLine == null) {
            throw new HandshakeError(400, "E_BAD_REQUEST", "empty request line");
        }
        String[] parts = requestLine.split(" +", 3);
        if (parts.length < 2) {
            throw new HandshakeError(400, "E_BAD_REQUEST", "malformed request line");
        }
        h.method = parts[0].toUpperCase(Locale.ROOT);
        h.target = parts[1];
        String version = parts.length >= 3 ? parts[2].trim() : "";
        h.headers = readHeaders(in);

        if (!"GET".equals(h.method)) {
            Map<String, String> extra = new LinkedHashMap<>();
            extra.put("Allow", "GET");
            throw new HandshakeError(405, "E_METHOD_NOT_ALLOWED", "websocket handshake requires GET", extra);
        }
        if (!"HTTP/1.1".equals(version)) {
            throw new HandshakeError(400, "E_BAD_REQUEST", "websocket handshake requires HTTP/1.1");
        }
        if (!headerHasToken(h.headers.get("upgrade"), "websocket")
            || !headerHasToken(h.headers.get("connection"), "upgrade")) {
            throw new HandshakeError(
                400,
                "E_NOT_WEBSOCKET",
                "expected a WebSocket upgrade request (Upgrade: websocket, Connection: Upgrade)"
            );
        }
        String wsVersion = h.headers.get("sec-websocket-version");
        if (wsVersion == null || !"13".equals(wsVersion.trim())) {
            Map<String, String> extra = new LinkedHashMap<>();
            extra.put("Sec-WebSocket-Version", "13");
            throw new HandshakeError(426, "E_VERSION_UNSUPPORTED", "Sec-WebSocket-Version 13 required", extra);
        }
        String key = h.headers.get("sec-websocket-key");
        if (key == null || key.trim().isEmpty() || !isValidWsKey(key.trim())) {
            throw new HandshakeError(400, "E_BAD_REQUEST", "missing or invalid Sec-WebSocket-Key");
        }
        h.key = key.trim();

        String rawPath = h.target;
        String rawQuery = "";
        int queryAt = h.target.indexOf('?');
        if (queryAt >= 0) {
            rawPath = h.target.substring(0, queryAt);
            rawQuery = h.target.substring(queryAt + 1);
        }
        if (rawPath.startsWith("http://") || rawPath.startsWith("https://")) {
            int slashAt = rawPath.indexOf('/', rawPath.indexOf("://") + 3);
            rawPath = slashAt >= 0 ? rawPath.substring(slashAt) : "/";
        }
        String decoded = HttpUtil.decode(rawPath, false);
        if (decoded == null) {
            throw new HandshakeError(400, "E_BAD_PATH", "invalid percent-encoding in path");
        }
        if (decoded.isEmpty()) {
            decoded = "/";
        } else if (!decoded.startsWith("/")) {
            decoded = "/" + decoded;
        }
        h.path = decoded;
        h.rawQuery = rawQuery;
        h.query = HttpUtil.parseQuery(rawQuery);

        AccessControl.Decision decision = accessControl.check(h.headers, h.query);
        if (decision == AccessControl.Decision.ORIGIN_DENIED) {
            throw new HandshakeError(403, "E_ORIGIN_DENIED", "origin not allowed: " + h.headers.get("origin"));
        }
        if (decision == AccessControl.Decision.TOKEN_DENIED) {
            Map<String, String> extra = new LinkedHashMap<>();
            extra.put("WWW-Authenticate", "Bearer realm=\"capacitor-local-server\"");
            throw new HandshakeError(401, "E_UNAUTHORIZED", "missing or invalid token", extra);
        }

        WsRouteRegistry.Match match = registry.match(h.path);
        if (match == null) {
            throw new HandshakeError(404, "E_NO_ROUTE", "no WebSocket route for " + h.path);
        }
        if (!match.route.isEnabled()) {
            throw new HandshakeError(404, "E_ROUTE_DISABLED", "route \"" + match.route.id + "\" is disabled");
        }
        if (match.route.isJsOnly() && (bridge == null || !bridge.hasHandler())) {
            throw new HandshakeError(
                503,
                "E_NO_JS_LISTENER",
                "no listener for \"wsConnection\"; call LocalServer.addListener('wsConnection', ...) before starting the server"
            );
        }
        h.route = match.route;
        h.params = match.params;
        return h;
    }

    private String readLine(InputStream in, int maxLength) throws IOException {
        StringBuilder sb = new StringBuilder(64);
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') {
                int length = sb.length();
                if (length > 0 && sb.charAt(length - 1) == '\r') {
                    sb.setLength(length - 1);
                }
                return sb.toString();
            }
            sb.append((char) (b & 0xff));
            if (sb.length() > maxLength) {
                throw new HandshakeError(431, "E_HEADERS_TOO_LARGE", "header line too long");
            }
        }
        if (sb.length() == 0) {
            return null;
        }
        throw new HandshakeError(400, "E_BAD_REQUEST", "unexpected EOF in handshake");
    }

    private Map<String, String> readHeaders(InputStream in) throws IOException {
        LinkedHashMap<String, String> headers = new LinkedHashMap<>();
        int total = 0;
        for (int i = 0; i < MAX_HEADER_LINES; i++) {
            String line = readLine(in, MAX_HEADER_LINE);
            if (line == null) {
                throw new HandshakeError(400, "E_BAD_REQUEST", "unexpected EOF in headers");
            }
            if (line.isEmpty()) {
                return headers;
            }
            total += line.length();
            if (total > MAX_HEADER_TOTAL) {
                throw new HandshakeError(431, "E_HEADERS_TOO_LARGE", "headers too large");
            }
            int colon = line.indexOf(':');
            if (colon <= 0) {
                continue;
            }
            String name = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            String value = line.substring(colon + 1).trim();
            if (!name.isEmpty()) {
                headers.put(name, value);
            }
        }
        throw new HandshakeError(431, "E_HEADERS_TOO_LARGE", "too many headers");
    }

    private void writeHandshake(OutputStream out, String key) throws IOException {
        String accept = wsAccept(key);
        String response = "HTTP/1.1 101 Switching Protocols\r\n"
            + "Upgrade: websocket\r\n"
            + "Connection: Upgrade\r\n"
            + "Sec-WebSocket-Accept: " + accept + "\r\n"
            + "\r\n";
        out.write(response.getBytes(StandardCharsets.ISO_8859_1));
        out.flush();
    }

    private static String wsAccept(String key) throws IOException {
        try {
            MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
            byte[] digest = sha1.digest((key + WS_GUID).getBytes(StandardCharsets.ISO_8859_1));
            return Base64.encodeToString(digest, Base64.NO_WRAP);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException("SHA-1 unavailable", e);
        }
    }

    private static void writeHttpError(
        OutputStream out,
        int status,
        String code,
        String message,
        Map<String, String> extraHeaders
    ) throws IOException {
        if (out == null) {
            return;
        }
        String body = Json.object("error", message == null ? "" : message, "code", code);
        byte[] bodyBytes = body.getBytes(StandardCharsets.UTF_8);
        StringBuilder sb = new StringBuilder(256);
        sb.append("HTTP/1.1 ").append(status).append(' ').append(HttpUtil.statusText(status)).append("\r\n");
        sb.append("Content-Type: application/json; charset=utf-8\r\n");
        sb.append("Content-Length: ").append(bodyBytes.length).append("\r\n");
        sb.append("Connection: close\r\n");
        if (extraHeaders != null) {
            for (Map.Entry<String, String> header : extraHeaders.entrySet()) {
                sb.append(header.getKey()).append(": ").append(header.getValue()).append("\r\n");
            }
        }
        sb.append("\r\n");
        out.write(sb.toString().getBytes(StandardCharsets.ISO_8859_1));
        out.write(bodyBytes);
        out.flush();
    }

    private static boolean headerHasToken(String header, String token) {
        if (header == null) {
            return false;
        }
        for (String part : header.split(",")) {
            if (token.equalsIgnoreCase(part.trim())) {
                return true;
            }
        }
        return false;
    }

    private static boolean isValidWsKey(String key) {
        try {
            byte[] decoded = Base64.decode(key, Base64.DEFAULT);
            return decoded != null && decoded.length == 16;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static boolean isWildcardHost(String host) {
        return "0.0.0.0".equals(host) || "*".equals(host) || "::".equals(host) || "[::]".equals(host);
    }

    private void reportError(String message, Throwable error) {
        Log.w(TAG, message + ": " + (error == null ? "unknown" : error.getClass().getSimpleName() + " " + error.getMessage()));
        if (observer != null) {
            try {
                observer.onWsError(message, error);
            } catch (Exception ignored) {
                // 观测回调不能影响服务
            }
        }
    }

    private static void closeQuietly(ServerSocket socket) {
        if (socket == null) {
            return;
        }
        try {
            socket.close();
        } catch (IOException ignored) {
            // 忽略
        }
    }

    private static void closeQuietly(Socket socket) {
        if (socket == null) {
            return;
        }
        try {
            socket.close();
        } catch (IOException ignored) {
            // 忽略
        }
    }
}
