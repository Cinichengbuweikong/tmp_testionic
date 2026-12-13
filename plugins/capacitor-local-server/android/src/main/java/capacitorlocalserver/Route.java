package capacitorlocalserver;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 一条 API 路由。
 *
 * - `source = "native"`：处理函数来自 {@link NativeRoutes}（模板扩展点），可以自己响应，
 *   也可以调用 `ApiResponse.forwardToJs()` 交给 JS；
 * - `source = "js"`：没有原生处理函数，命中后**总是**转交给 JS。
 *
 * 路径模式规则（与 `src/helpers.ts` 的 `compileRoutePath` 必须一致）：
 * - `:name` 匹配**一段**，捕获进 `params`；
 * - 结尾的 `*` 匹配**剩余全部**（可以是 0 段）；
 * - 其它按字面量精确匹配（区分大小写）。
 */
final class Route {

    /** 原生处理函数。 */
    interface NativeHandler {
        void handle(ApiRequest request, ApiResponse response) throws Exception;
    }

    static final String METHOD_ANY = "ANY";

    private static final List<String> ALLOWED_METHODS = new ArrayList<>();

    static {
        ALLOWED_METHODS.add("GET");
        ALLOWED_METHODS.add("POST");
        ALLOWED_METHODS.add("PUT");
        ALLOWED_METHODS.add("PATCH");
        ALLOWED_METHODS.add("DELETE");
        ALLOWED_METHODS.add("HEAD");
        ALLOWED_METHODS.add("OPTIONS");
        ALLOWED_METHODS.add(METHOD_ANY);
    }

    private static final int KIND_LITERAL = 0;
    private static final int KIND_PARAM = 1;
    private static final int KIND_WILDCARD = 2;

    /** 编译后的路径段。 */
    private static final class Segment {
        final int kind;
        final String value;

        Segment(int kind, String value) {
            this.kind = kind;
            this.value = value;
        }
    }

    final String id;
    /** 大写方法或 {@link #METHOD_ANY}。 */
    final String method;
    final String path;
    /** `native` 或 `js`。 */
    final String source;
    final String description;
    final long createdAt;

    private final Segment[] segments;
    private final int score;

    final AtomicLong requests = new AtomicLong();
    final AtomicLong failures = new AtomicLong();
    final AtomicLong lastRequestAt = new AtomicLong();

    /** `null` = 总是转交给 JS。 */
    private final NativeHandler nativeHandler;
    private volatile boolean enabled;

    private Route(
        String id,
        String method,
        String path,
        String source,
        String description,
        long createdAt,
        boolean enabled,
        NativeHandler handler
    ) {
        this.id = id;
        this.method = method;
        this.path = path;
        this.source = source;
        this.description = description == null ? "" : description;
        this.createdAt = createdAt;
        this.enabled = enabled;
        this.nativeHandler = handler;
        List<Segment> compiled = new ArrayList<>();
        int literalCount = 0;
        int paramCount = 0;
        for (String part : HttpUtil.segments(path)) {
            if ("*".equals(part)) {
                compiled.add(new Segment(KIND_WILDCARD, ""));
            } else if (part.startsWith(":")) {
                compiled.add(new Segment(KIND_PARAM, part.substring(1)));
                paramCount++;
            } else {
                compiled.add(new Segment(KIND_LITERAL, part));
                literalCount++;
            }
        }
        this.segments = compiled.toArray(new Segment[0]);
        this.score = literalCount * 2 + paramCount;
    }

    /** 创建原生路由（处理函数不能为空）。 */
    static Route nativeRoute(
        String id,
        String method,
        String path,
        String description,
        NativeHandler handler
    ) {
        if (handler == null) {
            throw new IllegalArgumentException("INVALID_ROUTE: native route needs a handler");
        }
        return create(id, method, path, "native", description, true, handler);
    }

    /** 创建 JS 路由（没有原生处理函数，命中后转交 JS）。 */
    static Route jsRoute(String id, String method, String path, boolean enabled, String description) {
        return create(id, method, path, "js", description, enabled, null);
    }

    private static Route create(
        String id,
        String method,
        String path,
        String source,
        String description,
        boolean enabled,
        NativeHandler handler
    ) {
        if (id == null || id.trim().isEmpty()) {
            throw new IllegalArgumentException("INVALID_ROUTE: id is required");
        }
        if (id.length() > 64 || id.indexOf(' ') >= 0) {
            throw new IllegalArgumentException("INVALID_ROUTE: id must be <= 64 chars without spaces");
        }
        String normalizedMethod = method == null || method.trim().isEmpty()
            ? "GET"
            : method.trim().toUpperCase(Locale.ROOT);
        if (!ALLOWED_METHODS.contains(normalizedMethod)) {
            throw new IllegalArgumentException("INVALID_ROUTE_METHOD: " + method);
        }
        String normalizedPath = normalizePath(path);
        return new Route(id.trim(), normalizedMethod, normalizedPath, source, description, System.currentTimeMillis(), enabled, handler);
    }

    /** 校验 + 规范化路径（必须以 `/` 开头；`*` 只能是最后一段；参数名合法）。 */
    static String normalizePath(String path) {
        if (path == null) {
            throw new IllegalArgumentException("INVALID_ROUTE_PATH: path is required");
        }
        String trimmed = path.trim();
        if (!trimmed.startsWith("/")) {
            throw new IllegalArgumentException("INVALID_ROUTE_PATH: path must start with \"/\"");
        }
        if (trimmed.indexOf('?') >= 0 || trimmed.indexOf('#') >= 0) {
            throw new IllegalArgumentException("INVALID_ROUTE_PATH: path must not contain \"?\" or \"#\"");
        }
        if (trimmed.length() > 512) {
            throw new IllegalArgumentException("INVALID_ROUTE_PATH: path is too long");
        }
        String[] parts = HttpUtil.segments(trimmed);
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if ("*".equals(part)) {
                if (i != parts.length - 1) {
                    throw new IllegalArgumentException("INVALID_ROUTE_PATH: \"*\" is only allowed as the last segment");
                }
                continue;
            }
            if (part.startsWith(":")) {
                String name = part.substring(1);
                if (!name.matches("[A-Za-z_][A-Za-z0-9_]*")) {
                    throw new IllegalArgumentException("INVALID_ROUTE_PATH: bad parameter name \"" + part + "\"");
                }
            }
        }
        return trimmed;
    }

    boolean isEnabled() {
        return enabled;
    }

    void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    boolean isJsOnly() {
        return nativeHandler == null;
    }

    NativeHandler nativeHandler() {
        return nativeHandler;
    }

    /** 方法是否匹配（`HEAD` 请求额外匹配 `GET` 路由；`HEAD` 路由只匹配 `HEAD`；`ANY` 匹配全部）。 */
    boolean matchesMethod(String requestMethod) {
        if (METHOD_ANY.equals(method)) {
            return true;
        }
        if ("HEAD".equals(method)) {
            // HEAD 路由只回答 HEAD（GET 路由才额外兼任 HEAD）
            return "HEAD".equals(requestMethod);
        }
        String effective = "HEAD".equals(requestMethod) ? "GET" : requestMethod;
        return method.equals(effective);
    }

    /**
     * 路径匹配。
     *
     * @return 命中时返回捕获的 `params`（可能为空 Map）；不命中返回 `null`
     */
    Map<String, String> matchPath(String requestPath) {
        String[] parts = HttpUtil.segments(requestPath);
        Map<String, String> params = new LinkedHashMap<>();
        int index = 0;
        for (Segment segment : segments) {
            if (segment.kind == KIND_WILDCARD) {
                return params;
            }
            if (index >= parts.length) {
                return null;
            }
            if (segment.kind == KIND_LITERAL) {
                if (!segment.value.equals(parts[index])) {
                    return null;
                }
            } else {
                params.put(segment.value, parts[index]);
            }
            index++;
        }
        return index == parts.length ? params : null;
    }

    int score() {
        return score;
    }
}
