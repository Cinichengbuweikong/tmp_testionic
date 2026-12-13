package capacitorlocalserver;

import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** 解析完成的 HTTP 请求（只读）。 */
final class HttpRequest {

    private static final byte[] EMPTY = new byte[0];

    final String method;
    /** 原始请求目标（含查询串），例如 `/api/x?a=1`。 */
    final String target;
    /** 解码后的路径（以 `/` 开头）。 */
    final String path;
    /** 原始查询串（`?` 之后，未解码；没有则为空串）。 */
    final String rawQuery;
    final Map<String, String> query;
    final Map<String, String> headers;
    final byte[] body;
    final String remoteAddress;
    final long receivedAt;

    HttpRequest(
        String method,
        String target,
        String path,
        String rawQuery,
        Map<String, String> query,
        Map<String, String> headers,
        byte[] body,
        String remoteAddress,
        long receivedAt
    ) {
        this.method = method;
        this.target = target;
        this.path = path;
        this.rawQuery = rawQuery == null ? "" : rawQuery;
        this.query = query == null ? Collections.<String, String>emptyMap() : Collections.unmodifiableMap(new LinkedHashMap<>(query));
        this.headers = headers == null ? Collections.<String, String>emptyMap() : Collections.unmodifiableMap(new LinkedHashMap<>(headers));
        this.body = body == null ? EMPTY : body;
        this.remoteAddress = remoteAddress == null ? "" : remoteAddress;
        this.receivedAt = receivedAt;
    }

    String header(String name) {
        return headers.get(name.toLowerCase(Locale.ROOT));
    }

    String query(String name) {
        return query.get(name);
    }

    String contentType() {
        String value = header("content-type");
        return value == null ? "" : value;
    }

    boolean isHead() {
        return "HEAD".equals(method);
    }

    String bodyText() {
        return new String(body, StandardCharsets.UTF_8);
    }

    String bodyBase64() {
        return body.length == 0 ? "" : Base64.encodeToString(body, Base64.NO_WRAP);
    }

    int bodyBytes() {
        return body.length;
    }
}
