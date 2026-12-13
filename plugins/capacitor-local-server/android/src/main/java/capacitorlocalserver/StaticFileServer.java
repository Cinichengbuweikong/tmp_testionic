package capacitorlocalserver;

import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * **静态文件服务**（Android）。
 *
 * 把一个**绝对路径目录**通过 HTTP 暴露出去：`GET` / `HEAD`、index 文件、可选目录列表、
 * 可选 SPA 回退、单段 `Range`（206）、可选访问控制。所有路径都会做 canonical 校验，
 * 解析到根目录之外（含 `..`、指向外面的软链）一律 404。
 */
final class StaticFileServer implements HttpServerCore.Handler, HttpServerCore.Observer {

    /** 日志 / 错误回调。 */
    interface Observer {
        void onRequestLog(ServerLog entry);

        void onError(String server, String message, Throwable error);
    }

    /** 启动参数（由插件从 `PluginCall` 解析后传入）。 */
    static final class Options {
        String host = "127.0.0.1";
        int port;
        int maxConnections = 16;
        String[] indexFiles = new String[] { "index.html" };
        boolean directoryListing;
        boolean spaFallback;
        boolean enableRange = true;
        boolean showHidden;
        String cacheControl = "no-store";
        Map<String, String> headers = new LinkedHashMap<>();
        AccessControl accessControl = AccessControl.allowAll();
    }

    private static final String TAG = "LocalServerStatic";
    private static final String CORS_METHODS = "GET, HEAD, OPTIONS";

    private final File root;
    private final Options options;
    private final Observer observer;
    private final HttpServerCore core;
    private final AtomicLong bytesServed = new AtomicLong();

    private volatile long startedAt;

    StaticFileServer(File root, Options options, Observer observer) {
        this.root = root;
        this.options = options;
        this.observer = observer;
        this.core = new HttpServerCore(
            "local-server-static",
            options.host,
            options.port,
            options.maxConnections,
            1024 * 1024, // 静态服务不读请求体，给个 1MB 的宽松上限
            this,
            this
        );
    }

    // ---------------------------------------------------------------- 生命周期

    int start() throws IOException {
        int bound = core.start();
        startedAt = System.currentTimeMillis();
        return bound;
    }

    void stop() {
        core.stop();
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

    long bytesServed() {
        return bytesServed.get();
    }

    int activeConnections() {
        return core.activeConnections();
    }

    File root() {
        return root;
    }

    Options options() {
        return options;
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
            Cors.apply(
                response,
                options.accessControl,
                request.header("origin"),
                CORS_METHODS,
                request.header("access-control-request-headers")
            );
            for (Map.Entry<String, String> header : options.headers.entrySet()) {
                response.setHeaderIfAbsent(header.getKey(), header.getValue());
            }
        }
    }

    private void handleInternal(HttpRequest request, HttpResponse response) throws IOException {
        String origin = request.header("origin");

        if ("OPTIONS".equals(request.method)) {
            if (origin != null && !options.accessControl.isOriginAllowed(origin)) {
                response.sendError(403, "E_ORIGIN_DENIED", "origin not allowed: " + origin);
                return;
            }
            response.empty(204);
            return;
        }

        AccessControl.Decision decision = options.accessControl.check(request);
        if (decision == AccessControl.Decision.ORIGIN_DENIED) {
            response.sendError(403, "E_ORIGIN_DENIED", "origin not allowed: " + origin);
            return;
        }
        if (decision == AccessControl.Decision.TOKEN_DENIED) {
            response.setHeader("WWW-Authenticate", "Bearer realm=\"capacitor-local-server\"");
            response.sendError(401, "E_UNAUTHORIZED", "missing or invalid token");
            return;
        }

        boolean head = "HEAD".equals(request.method);
        if (!head && !"GET".equals(request.method)) {
            response.setHeader("Allow", "GET, HEAD");
            response.sendError(405, "E_METHOD_NOT_ALLOWED", "static file server only supports GET / HEAD");
            return;
        }

        String path = request.path;
        if (path.indexOf('\0') >= 0) {
            response.sendError(400, "E_BAD_PATH", "invalid path");
            return;
        }
        String[] segments = HttpUtil.segments(path);
        for (String segment : segments) {
            if ("..".equals(segment)) {
                response.sendError(400, "E_BAD_PATH", "path traversal is not allowed");
                return;
            }
        }
        if (!options.showHidden) {
            for (String segment : segments) {
                if (segment.startsWith(".")) {
                    response.sendError(404, "E_NOT_FOUND", "not found");
                    return;
                }
            }
        }

        File target = resolve(segments);
        if (target == null) {
            response.sendError(404, "E_NOT_FOUND", "not found");
            return;
        }

        if (target.isDirectory()) {
            if (!path.endsWith("/")) {
                String location = HttpUtil.encodePath(path) + "/";
                String query = request.rawQuery;
                if (!query.isEmpty()) {
                    location = location + "?" + query;
                }
                response.setStatus(302);
                response.setHeader("Location", location);
                response.empty(302);
                return;
            }
            File index = findIndex(target);
            if (index != null) {
                serveFile(index, request, response);
                return;
            }
            if (options.directoryListing) {
                serveListing(target, path, response);
                return;
            }
            response.sendError(404, "E_NOT_FOUND", "directory has no index file");
            return;
        }

        if (target.isFile()) {
            serveFile(target, request, response);
            return;
        }

        if (options.spaFallback) {
            File index = new File(root, "index.html");
            if (index.isFile() && isInsideRoot(index)) {
                serveFile(index, request, response);
                return;
            }
        }

        response.sendError(404, "E_NOT_FOUND", "file not found: " + path);
    }

    // ---------------------------------------------------------------- 路径解析

    /**
     * 把 URL 段解析成根目录下的 File（canonical 校验）。
     *
     * @return 解析失败（逃出根目录 / 非法路径）返回 `null`
     */
    private File resolve(String[] segments) throws IOException {
        StringBuilder relative = new StringBuilder();
        for (String segment : segments) {
            if (relative.length() > 0) {
                relative.append('/');
            }
            relative.append(segment);
        }
        File candidate = relative.length() == 0 ? root : new File(root, relative.toString());
        String rootCanonical = root.getCanonicalPath();
        String candidateCanonical = candidate.getCanonicalPath();
        boolean inside = candidateCanonical.equals(rootCanonical)
            || candidateCanonical.startsWith(rootCanonical + File.separator);
        if (!inside) {
            Log.w(TAG, "rejected path outside root: " + candidateCanonical);
            return null;
        }
        return new File(candidateCanonical);
    }

    /** 判断文件解析软链后是否仍在根目录内（index / SPA 回退也要过这一关，防止根目录里的软链逃逸）。 */
    private boolean isInsideRoot(File candidate) {
        try {
            String rootCanonical = root.getCanonicalPath();
            String canonical = candidate.getCanonicalPath();
            return canonical.equals(rootCanonical) || canonical.startsWith(rootCanonical + File.separator);
        } catch (IOException e) {
            return false;
        }
    }

    private File findIndex(File directory) {
        for (String name : options.indexFiles) {
            if (name == null) {
                continue;
            }
            String trimmed = name.trim();
            // 只接受根目录下的纯文件名：不允许分隔符 / .. / NUL（避免通过 indexFiles 逃出根目录）
            if (trimmed.isEmpty() || trimmed.equals(".") || trimmed.equals("..")
                || trimmed.indexOf('/') >= 0 || trimmed.indexOf('\\') >= 0 || trimmed.indexOf('\0') >= 0) {
                continue;
            }
            File candidate = new File(directory, trimmed);
            if (candidate.isFile() && isInsideRoot(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- 文件响应

    private void serveFile(File file, HttpRequest request, HttpResponse response) throws IOException {
        long size = file.length();
        // 不可读的文件按 404 处理（否则会回一个 500 / 半截响应）
        if (!file.canRead()) {
            response.sendError(404, "E_NOT_FOUND", "file is not readable");
            return;
        }
        String contentType = HttpUtil.mimeType(file.getName());
        long start = 0;
        long end = size - 1;
        boolean partial = false;

        if (options.enableRange && size > 0) {
            HttpUtil.Range range = HttpUtil.parseRange(request.header("range"), size);
            if (range.requested) {
                if (range.range == null) {
                    response.setHeader("Content-Range", "bytes */" + size);
                    response.sendError(416, "E_RANGE_NOT_SATISFIABLE", "invalid range");
                    return;
                }
                start = range.range[0];
                end = range.range[1];
                partial = true;
            }
        }

        response.setHeader("Content-Type", contentType);
        response.setHeader("Cache-Control", options.cacheControl);
        response.setHeader("Accept-Ranges", options.enableRange ? "bytes" : "none");
        long lastModified = file.lastModified();
        if (lastModified > 0) {
            response.setHeader("Last-Modified", HttpUtil.httpDate(lastModified));
        }

        if (partial) {
            response.setStatus(206);
            response.setHeader("Content-Range", "bytes " + start + "-" + end + "/" + size);
        }

        if (size <= 0) {
            response.setStatus(partial ? 206 : 200);
            response.sendBytes(new byte[0]);
            return;
        }
        response.sendFile(file, start, end);
    }

    // ---------------------------------------------------------------- 目录列表

    private void serveListing(File directory, String path, HttpResponse response) {
        File[] children = directory.listFiles();
        List<File> entries = new ArrayList<>();
        if (children != null) {
            Collections.addAll(entries, children);
        }
        final String base = path.endsWith("/") ? path : path + "/";
        Collections.sort(entries, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                boolean aDir = a.isDirectory();
                boolean bDir = b.isDirectory();
                if (aDir != bDir) {
                    return aDir ? -1 : 1;
                }
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });

        StringBuilder html = new StringBuilder(1024);
        html.append("<!doctype html><html><head><meta charset=\"utf-8\">");
        html.append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">");
        html.append("<title>Index of ").append(HttpUtil.htmlEscape(path)).append("</title>");
        html.append("<style>body{font:15px/1.5 -apple-system,system-ui,sans-serif;margin:24px;color:#222}");
        html.append("h1{font-size:16px;font-weight:600;word-break:break-all}ul{list-style:none;padding:0}");
        html.append("li{padding:4px 0;border-bottom:1px solid #eee}a{color:#0b62d0;text-decoration:none}");
        html.append("a:hover{text-decoration:underline}.size{color:#888;font-size:13px;margin-left:8px}");
        html.append(".hint{margin-top:24px;color:#aaa;font-size:12px}</style></head><body>");
        html.append("<h1>Index of ").append(HttpUtil.htmlEscape(path)).append("</h1><ul>");
        if (!"/".equals(base)) {
            html.append("<li><a href=\"../\">../</a></li>");
        }
        for (File entry : entries) {
            if (!options.showHidden && entry.getName().startsWith(".")) {
                continue;
            }
            boolean isDirectory = entry.isDirectory();
            String name = entry.getName() + (isDirectory ? "/" : "");
            String href = HttpUtil.encodePath(base + name);
            html.append("<li><a href=\"").append(HttpUtil.htmlEscape(href)).append("\">");
            html.append(HttpUtil.htmlEscape(name)).append("</a>");
            if (!isDirectory) {
                html.append("<span class=\"size\">").append(HttpUtil.humanSize(entry.length())).append("</span>");
            }
            html.append("</li>");
        }
        html.append("</ul><p class=\"hint\">capacitor-local-server</p></body></html>");
        response.setHeader("Cache-Control", "no-store");
        response.sendHtml(html.toString());
    }

    // ---------------------------------------------------------------- 观测

    @Override
    public void onRequestCompleted(HttpRequest request, HttpResponse response, long bytesSent, long durationMs) {
        // HEAD / 204 / 304 不发送 body，不要把这些响应里"声明长度"算进已服务字节数
        boolean bodySent = request != null && !request.isHead()
            && response.status() != 204 && response.status() != 304 && response.status() >= 200;
        if (bodySent && response.status() < 400) {
            bytesServed.addAndGet(response.bodyLength());
        }
        if (observer == null) {
            return;
        }
        try {
            observer.onRequestLog(
                new ServerLog(
                    "static",
                    request == null ? "" : request.method,
                    request == null ? "" : request.path,
                    "",
                    request == null ? "" : request.remoteAddress,
                    response.status(),
                    bytesSent,
                    durationMs,
                    false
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
        Log.w(
            TAG,
            message + ": " + (error == null ? "unknown" : error.getClass().getSimpleName() + " " + error.getMessage())
        );
        if (observer != null) {
            try {
                observer.onError("static", message, error);
            } catch (Exception ignored) {
                // 忽略
            }
        }
    }
}
