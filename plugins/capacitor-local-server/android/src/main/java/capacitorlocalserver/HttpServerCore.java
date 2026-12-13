package capacitorlocalserver;

import android.util.Log;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * **HTTP 服务内核**（Android，纯 Java + {@link ServerSocket}，零第三方依赖）。
 *
 * 静态文件服务（{@link StaticFileServer}）和 API 服务（{@link ApiServer}）各自持有一个实例，
 * 只负责"解析请求 → 交给 Handler → 写出响应"这件事：
 *
 * - 只支持 `Content-Length` 请求体（`Transfer-Encoding: chunked` 返回 411）；
 * - 每个连接只处理一个请求，响应后立即关闭（`Connection: close`，实现最简单也最可预测）；
 * - 请求头 / 请求体 / 连接数都有上限，避免被本机进程打爆；
 * - 默认只绑 `127.0.0.1`（`host` 传 `0.0.0.0` 才对外）。
 *
 * 这是一个**模板**：需要长连接（keep-alive / WebSocket）、多段 Range、gzip 之类的能力时，
 * 直接扩展这个类即可，两个服务会一起受益。
 */
final class HttpServerCore {

    /** 请求处理器：往里写 {@link HttpResponse}。 */
    interface Handler {
        void handle(HttpRequest request, HttpResponse response) throws Exception;
    }

    /** 日志 / 统计回调。 */
    interface Observer {
        void onRequestCompleted(HttpRequest request, HttpResponse response, long bytesSent, long durationMs);

        void onError(String message, Throwable error);
    }

    /** 协议层错误（解析阶段），携带要回给客户端的状态码与错误码。 */
    static final class ProtocolException extends IOException {
        final int status;
        final String code;

        ProtocolException(int status, String code, String message) {
            super(message);
            this.status = status;
            this.code = code;
        }
    }

    private static final String TAG = "LocalServerHttp";
    private static final int MAX_HEADER_LINE = 8192;
    private static final int MAX_HEADER_LINES = 64;
    private static final int MAX_HEADER_TOTAL = 32 * 1024;
    private static final int READ_TIMEOUT_MS = 20_000;
    private static final int MAX_BODY_HARD_LIMIT = 1024 * 1024 * 1024; // 1 GiB（maxBodyBytes=0 时的硬上限）
    private static final int COPY_BUFFER = 64 * 1024;

    private final String name;
    private final String host;
    private final int requestedPort;
    private final int maxConnections;
    private final long maxBodyBytes;
    private final Handler handler;
    private final Observer observer;

    private final Object lock = new Object();
    private final Semaphore slots;
    private final AtomicInteger active = new AtomicInteger();
    private final AtomicLong totalRequests = new AtomicLong();
    private final Set<Socket> openSockets = Collections.synchronizedSet(new LinkedHashSet<Socket>());

    private ServerSocket serverSocket;
    private ExecutorService executor;
    private Thread acceptThread;
    private volatile boolean running;
    private volatile int boundPort;

    HttpServerCore(
        String name,
        String host,
        int requestedPort,
        int maxConnections,
        long maxBodyBytes,
        Handler handler,
        Observer observer
    ) {
        this.name = name == null ? "server" : name;
        this.host = host == null || host.trim().isEmpty() ? "127.0.0.1" : host.trim();
        this.requestedPort = requestedPort;
        this.maxConnections = Math.max(1, maxConnections);
        this.maxBodyBytes = maxBodyBytes;
        this.handler = handler;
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
                    Thread thread = new Thread(runnable, name + "-worker");
                    thread.setDaemon(true);
                    return thread;
                });
                running = true;
                acceptThread = new Thread(this::acceptLoop, name + "-accept");
                acceptThread.setDaemon(true);
                acceptThread.start();
                Log.i(TAG, name + " listening on " + host + ":" + boundPort);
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
                accept.join(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        closeOpenSockets();
        if (pool != null) {
            pool.shutdownNow();
            try {
                pool.awaitTermination(700, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        boundPort = 0;
        Log.i(TAG, name + " stopped");
    }

    boolean isRunning() {
        return running;
    }

    int port() {
        return running ? boundPort : 0;
    }

    int activeConnections() {
        return active.get();
    }

    int maxConnections() {
        return maxConnections;
    }

    long totalRequests() {
        return totalRequests.get();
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
            active.incrementAndGet();
            try {
                final Socket accepted = client;
                pool.execute(() -> {
                    try {
                        serve(accepted);
                    } finally {
                        slots.release();
                        active.decrementAndGet();
                    }
                });
            } catch (RejectedExecutionException e) {
                slots.release();
                active.decrementAndGet();
                closeQuietly(client);
            }
        }
    }

    private void closeOpenSockets() {
        Object[] sockets;
        synchronized (openSockets) {
            sockets = openSockets.toArray();
            openSockets.clear();
        }
        for (Object item : sockets) {
            closeQuietly((Socket) item);
        }
    }

    // ---------------------------------------------------------------- 单个连接

    private void serve(Socket socket) {
        long startedAt = System.currentTimeMillis();
        HttpRequest request = null;
        HttpResponse response = new HttpResponse();
        long bytesSent = 0;
        OutputStream out = null;
        openSockets.add(socket);
        try {
            socket.setSoTimeout(READ_TIMEOUT_MS);
            socket.setTcpNoDelay(true);
            InputStream in = new BufferedInputStream(socket.getInputStream(), 16 * 1024);
            out = new BufferedOutputStream(socket.getOutputStream(), 32 * 1024);
            try {
                request = readRequest(in, out, socket);
            } catch (ProtocolException e) {
                response.sendError(e.status, e.code, e.getMessage());
                bytesSent = writeResponse(out, null, response);
                return;
            }
            totalRequests.incrementAndGet();
            try {
                handler.handle(request, response);
                if (!response.isSent()) {
                    response.sendError(500, "E_NO_RESPONSE", "handler produced no response");
                }
            } catch (Exception e) {
                reportError("handler failed: " + request.method + " " + request.path, e);
                if (!response.isSent()) {
                    response.sendError(500, "E_HANDLER_FAILED", "handler failed: " + describe(e));
                }
            }
            bytesSent = writeResponse(out, request, response);
        } catch (SocketTimeoutException e) {
            // 读请求超时：尽量回一个 408（和 iOS 端一致），再关闭连接
            if (out != null && !response.isSent()) {
                try {
                    response.sendError(408, "E_REQUEST_TIMEOUT", "request timed out");
                    bytesSent = writeResponse(out, null, response);
                } catch (IOException ignored) {
                    // 对端已断开
                }
            }
            reportError("read timeout", e);
        } catch (IOException e) {
            if (isPeerDisconnect(e)) {
                Log.d(TAG, name + " peer disconnected: " + e.getMessage());
            } else {
                reportError("connection failed", e);
            }
        } catch (Exception e) {
            reportError("unexpected failure", e);
        } finally {
            openSockets.remove(socket);
            closeQuietly(socket);
            if (observer != null) {
                try {
                    observer.onRequestCompleted(request, response, bytesSent, System.currentTimeMillis() - startedAt);
                } catch (Exception ignored) {
                    // 观测回调不能影响服务
                }
            }
        }
    }

    // ---------------------------------------------------------------- 请求解析

    private HttpRequest readRequest(InputStream in, OutputStream out, Socket socket) throws IOException {
        String requestLine = readLine(in, MAX_HEADER_LINE);
        if (requestLine == null) {
            throw new ProtocolException(400, "E_BAD_REQUEST", "empty request line");
        }
        while (requestLine.isEmpty()) {
            requestLine = readLine(in, MAX_HEADER_LINE);
            if (requestLine == null) {
                throw new ProtocolException(400, "E_BAD_REQUEST", "empty request line");
            }
        }
        String[] parts = requestLine.split(" +", 3);
        if (parts.length < 2) {
            throw new ProtocolException(400, "E_BAD_REQUEST", "malformed request line");
        }
        String method = parts[0].toUpperCase(Locale.ROOT);
        if (!isValidMethod(method)) {
            throw new ProtocolException(400, "E_BAD_REQUEST", "invalid method");
        }
        String target = parts[1];
        Map<String, String> headers = readHeaders(in);

        String rawPath = target;
        String rawQuery = "";
        int queryAt = target.indexOf('?');
        if (queryAt >= 0) {
            rawPath = target.substring(0, queryAt);
            rawQuery = target.substring(queryAt + 1);
        }
        // absolute-form（某些 HTTP 客户端会发完整 URL）
        if (rawPath.startsWith("http://") || rawPath.startsWith("https://")) {
            int slashAt = rawPath.indexOf('/', rawPath.indexOf("://") + 3);
            rawPath = slashAt >= 0 ? rawPath.substring(slashAt) : "/";
        }
        String path = HttpUtil.decode(rawPath, false);
        if (path == null) {
            throw new ProtocolException(400, "E_BAD_PATH", "invalid percent-encoding in path");
        }
        if (path.isEmpty()) {
            path = "/";
        } else if (!path.startsWith("/")) {
            path = "/" + path;
        }
        Map<String, String> query = HttpUtil.parseQuery(rawQuery);

        String transferEncoding = headers.get("transfer-encoding");
        if (transferEncoding != null && !transferEncoding.trim().isEmpty()
            && !"identity".equalsIgnoreCase(transferEncoding.trim())) {
            throw new ProtocolException(
                411,
                "E_LENGTH_REQUIRED",
                "chunked transfer-encoding is not supported; send Content-Length"
            );
        }

        long contentLength = 0;
        String rawLength = headers.get("content-length");
        if (rawLength != null && !rawLength.trim().isEmpty()) {
            try {
                contentLength = Long.parseLong(rawLength.trim());
            } catch (NumberFormatException e) {
                throw new ProtocolException(400, "E_BAD_REQUEST", "invalid Content-Length");
            }
            if (contentLength < 0) {
                throw new ProtocolException(400, "E_BAD_REQUEST", "invalid Content-Length");
            }
        }
        if (contentLength > 0 && maxBodyBytes > 0 && contentLength > maxBodyBytes) {
            throw new ProtocolException(
                413,
                "E_PAYLOAD_TOO_LARGE",
                "payload too large: " + contentLength + " > " + maxBodyBytes
            );
        }
        if (contentLength > MAX_BODY_HARD_LIMIT) {
            throw new ProtocolException(413, "E_PAYLOAD_TOO_LARGE", "payload too large");
        }

        byte[] body = new byte[0];
        if (contentLength > 0) {
            String expect = headers.get("expect");
            if (expect != null && expect.toLowerCase(Locale.ROOT).contains("100-continue")) {
                out.write("HTTP/1.1 100 Continue\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
                out.flush();
            }
            body = readExactly(in, (int) contentLength);
        }

        String remote = "";
        if (socket.getInetAddress() != null) {
            remote = socket.getInetAddress().getHostAddress();
        }
        return new HttpRequest(
            method,
            target,
            path,
            rawQuery,
            query,
            headers,
            body,
            remote,
            System.currentTimeMillis()
        );
    }

    private static boolean isValidMethod(String method) {
        if (method.isEmpty() || method.length() > 16) {
            return false;
        }
        for (int i = 0; i < method.length(); i++) {
            char c = method.charAt(i);
            if ((c < 'A' || c > 'Z') && c != '-' && c != '_') {
                return false;
            }
        }
        return true;
    }

    private Map<String, String> readHeaders(InputStream in) throws IOException {
        LinkedHashMap<String, String> headers = new LinkedHashMap<>();
        int total = 0;
        for (int i = 0; i < MAX_HEADER_LINES; i++) {
            String line = readLine(in, MAX_HEADER_LINE);
            if (line == null) {
                throw new ProtocolException(400, "E_BAD_REQUEST", "unexpected EOF in headers");
            }
            if (line.isEmpty()) {
                return headers;
            }
            total += line.length();
            if (total > MAX_HEADER_TOTAL) {
                throw new ProtocolException(431, "E_HEADERS_TOO_LARGE", "headers too large");
            }
            int colon = line.indexOf(':');
            if (colon <= 0) {
                continue;
            }
            String key = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            String value = line.substring(colon + 1).trim();
            headers.put(key, value);
        }
        throw new ProtocolException(431, "E_HEADERS_TOO_LARGE", "too many headers");
    }

    /** 按字节读一行（ISO-8859-1），去掉行尾 CR。 */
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
                throw new ProtocolException(431, "E_HEADERS_TOO_LARGE", "header line too long");
            }
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    private byte[] readExactly(InputStream in, int length) throws IOException {
        byte[] buffer = new byte[length];
        int read = 0;
        while (read < length) {
            int n = in.read(buffer, read, length - read);
            if (n < 0) {
                throw new ProtocolException(400, "E_BAD_BODY", "unexpected EOF: " + read + "/" + length);
            }
            read += n;
        }
        return buffer;
    }

    // ---------------------------------------------------------------- 响应写出

    private long writeResponse(OutputStream out, HttpRequest request, HttpResponse response) throws IOException {
        boolean headOnly = request != null && request.isHead();
        boolean bodyForbidden = response.status() == 204 || response.status() == 304 || response.status() < 200;
        long length = bodyForbidden ? 0 : response.bodyLength();
        StringBuilder head = new StringBuilder(256);
        head.append("HTTP/1.1 ").append(response.status()).append(' ').append(HttpUtil.statusText(response.status())).append("\r\n");
        head.append("Date: ").append(HttpUtil.httpDate(System.currentTimeMillis())).append("\r\n");
        head.append("Server: capacitor-local-server\r\n");
        head.append("Connection: close\r\n");
        head.append("Content-Length: ").append(length).append("\r\n");
        for (Map.Entry<String, String> entry : response.headers().entrySet()) {
            String key = entry.getKey();
            String lower = key.toLowerCase(Locale.ROOT);
            if ("connection".equals(lower) || "content-length".equals(lower) || "transfer-encoding".equals(lower)
                || "date".equals(lower)) {
                continue;
            }
            head.append(key).append(": ").append(entry.getValue()).append("\r\n");
        }
        head.append("\r\n");
        byte[] headBytes = head.toString().getBytes(StandardCharsets.ISO_8859_1);
        out.write(headBytes);
        long written = headBytes.length;

        if (!headOnly && !bodyForbidden) {
            if (response.isFileMode()) {
                File file = response.file();
                if (file != null) {
                    written += copyFileRange(file, response.fileStart(), length, out);
                }
            } else if (response.body().length > 0) {
                out.write(response.body());
                written += response.body().length;
            }
        }
        out.flush();
        return written;
    }

    private long copyFileRange(File file, long start, long length, OutputStream out) throws IOException {
        if (length <= 0) {
            return 0;
        }
        try (FileInputStream in = new FileInputStream(file)) {
            long skipped = 0;
            while (skipped < start) {
                long n = in.skip(start - skipped);
                if (n <= 0) {
                    break;
                }
                skipped += n;
            }
            byte[] buffer = new byte[COPY_BUFFER];
            long remaining = length;
            long copied = 0;
            while (remaining > 0) {
                int want = (int) Math.min(buffer.length, remaining);
                int read = in.read(buffer, 0, want);
                if (read < 0) {
                    break;
                }
                out.write(buffer, 0, read);
                copied += read;
                remaining -= read;
            }
            return copied;
        }
    }

    // ---------------------------------------------------------------- 工具

    private void reportError(String message, Throwable error) {
        if (observer != null) {
            try {
                observer.onError(message, error);
            } catch (Exception ignored) {
                // 忽略
            }
        }
        Log.w(TAG, name + " " + message + ": " + describe(error));
    }

    private static String describe(Throwable error) {
        if (error == null) {
            return "unknown";
        }
        String message = error.getMessage();
        return error.getClass().getSimpleName() + (message == null ? "" : ": " + message);
    }

    private static boolean isPeerDisconnect(IOException error) {
        String message = error.getMessage();
        if (message == null) {
            return false;
        }
        String lower = message.toLowerCase(Locale.ROOT);
        return lower.contains("epipe") || lower.contains("broken pipe") || lower.contains("connection reset")
            || lower.contains("socket closed") || lower.contains("eof");
    }

    private static boolean isWildcardHost(String host) {
        return "0.0.0.0".equals(host) || "*".equals(host) || "::".equals(host) || "[::]".equals(host);
    }

    static void closeQuietly(ServerSocket socket) {
        if (socket == null) {
            return;
        }
        try {
            socket.close();
        } catch (IOException ignored) {
            // 忽略
        }
    }

    static void closeQuietly(Socket socket) {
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
