package capacitorlocalserver;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 待写出的 HTTP 响应。
 *
 * 处理函数往里塞状态码 / 头 / 响应体（内存字节或文件区间），
 * {@link HttpServerCore} 在处理器返回后统一写出（处理器自己也可以多次覆盖，
 * 最后一次生效）。
 */
final class HttpResponse {

    private static final byte[] EMPTY = new byte[0];

    private int status = 200;
    private final LinkedHashMap<String, String> headers = new LinkedHashMap<>();
    private byte[] body = EMPTY;
    private File file;
    private long fileStart;
    private long fileEnd;
    private boolean fileMode;
    private boolean sent;
    /** 仅用于请求日志：命中的路由 id。 */
    private String logRouteId = "";
    /** 仅用于请求日志：是否转交给了 JS。 */
    private boolean logForwardedToJs;

    void setLogHint(String routeId, boolean forwardedToJs) {
        this.logRouteId = routeId == null ? "" : routeId;
        this.logForwardedToJs = forwardedToJs;
    }

    String logRouteId() {
        return logRouteId;
    }

    boolean logForwardedToJs() {
        return logForwardedToJs;
    }

    int status() {
        return status;
    }

    Map<String, String> headers() {
        return headers;
    }

    byte[] body() {
        return body;
    }

    File file() {
        return file;
    }

    long fileStart() {
        return fileStart;
    }

    long fileEnd() {
        return fileEnd;
    }

    boolean isFileMode() {
        return fileMode;
    }

    boolean isSent() {
        return sent;
    }

    /** 已写出的响应体长度（文件模式为区间长度）。 */
    long bodyLength() {
        if (fileMode) {
            return Math.max(0, fileEnd - fileStart + 1);
        }
        return body.length;
    }

    HttpResponse setStatus(int status) {
        if (status >= 100 && status <= 599) {
            this.status = status;
        }
        return this;
    }

    HttpResponse setHeader(String name, String value) {
        if (name == null || name.isEmpty() || value == null) {
            return this;
        }
        // 同名（大小写不敏感）替换，避免出现两个 "Content-Type" 之类的重复头
        String existing = null;
        for (String key : headers.keySet()) {
            if (key.equalsIgnoreCase(name)) {
                existing = key;
                break;
            }
        }
        if (existing != null) {
            headers.remove(existing);
        }
        headers.put(name, value);
        return this;
    }

    HttpResponse setHeaderIfAbsent(String name, String value) {
        if (name == null || name.isEmpty() || value == null) {
            return this;
        }
        for (String key : headers.keySet()) {
            if (key.equalsIgnoreCase(name)) {
                return this;
            }
        }
        headers.put(name, value);
        return this;
    }

    boolean hasHeader(String name) {
        for (String key : headers.keySet()) {
            if (key.equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    HttpResponse setContentType(String contentType) {
        return setHeaderIfAbsent("Content-Type", contentType);
    }

    /** 内存响应体。 */
    HttpResponse sendBytes(byte[] bytes) {
        this.body = bytes == null ? EMPTY : bytes;
        this.fileMode = false;
        this.file = null;
        this.sent = true;
        return this;
    }

    HttpResponse sendText(String text) {
        setContentType("text/plain; charset=utf-8");
        return sendBytes((text == null ? "" : text).getBytes(StandardCharsets.UTF_8));
    }

    HttpResponse sendJson(String json) {
        setContentType("application/json; charset=utf-8");
        return sendBytes((json == null ? "" : json).getBytes(StandardCharsets.UTF_8));
    }

    HttpResponse sendHtml(String html) {
        setContentType("text/html; charset=utf-8");
        return sendBytes((html == null ? "" : html).getBytes(StandardCharsets.UTF_8));
    }

    /** 文件区间响应（`end` 含）。 */
    HttpResponse sendFile(File file, long start, long end) {
        this.file = file;
        this.fileStart = start;
        this.fileEnd = end;
        this.fileMode = true;
        this.body = EMPTY;
        this.sent = true;
        return this;
    }

    /** 空响应（204 / 304 / 预检等）。 */
    HttpResponse empty(int status) {
        setStatus(status);
        this.body = EMPTY;
        this.fileMode = false;
        this.file = null;
        this.sent = true;
        return this;
    }

    HttpResponse redirect(String location, int status) {
        setStatus(status);
        setHeader("Location", location);
        return empty(status);
    }

    /** 统一的错误响应体：`{"error": "...", "code": "E_..."}`。 */
    HttpResponse sendError(int status, String code, String message) {
        String text = message == null || message.isEmpty() ? code : message;
        return setStatus(status).sendJson(Json.object("error", text, "code", code));
    }

    /** 供日志用：响应体的 `Content-Type`（小写）。 */
    String contentType() {
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            if (entry.getKey().toLowerCase(Locale.ROOT).equals("content-type")) {
                return entry.getValue();
            }
        }
        return "";
    }
}
