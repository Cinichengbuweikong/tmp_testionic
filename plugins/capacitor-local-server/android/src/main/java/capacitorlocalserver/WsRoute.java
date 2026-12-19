package capacitorlocalserver;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 一条 WebSocket 路由。
 *
 * 与 HTTP 的 {@link Route} 相同的部分：
 * - `source = "native"`：处理函数来自 {@link NativeWsRoutes}（模板扩展点）；
 * - `source = "js"`：没有原生处理函数，命中后**总是**转交给 JS（{@code wsConnection} 等事件）；
 * - 路径模式规则一致：`:name` 匹配一段、结尾 `*` 匹配剩余全部（可为 0 段）、字面量区分大小写；
 * - 特异性排序一致（字面量*2 + 参数，同分取注册更早的）。
 *
 * 不同的部分：WebSocket 只有路径，没有 HTTP method，也没有"一问一答"的响应。
 */
final class WsRoute {

    /** 原生处理函数：在独立工作线程上执行，可以阻塞（{@link WsConnection#receive()}）。 */
    interface NativeHandler {
        void handle(WsRequest request, WsConnection connection) throws Exception;
    }

    private static final int KIND_LITERAL = 0;
    private static final int KIND_PARAM = 1;
    private static final int KIND_WILDCARD = 2;

    private static final class Segment {
        final int kind;
        final String value;

        Segment(int kind, String value) {
            this.kind = kind;
            this.value = value;
        }
    }

    final String id;
    final String path;
    /** `native` 或 `js`。 */
    final String source;
    final String description;
    final long createdAt;

    private final Segment[] segments;
    private final int score;
    /** `null` = 总是转交给 JS。 */
    private final NativeHandler nativeHandler;
    private volatile boolean enabled;

    final AtomicLong connections = new AtomicLong();
    final AtomicInteger activeConnections = new AtomicInteger();
    final AtomicLong messagesReceived = new AtomicLong();
    final AtomicLong failures = new AtomicLong();
    final AtomicLong lastConnectionAt = new AtomicLong();

    private WsRoute(
        String id,
        String path,
        String source,
        String description,
        long createdAt,
        boolean enabled,
        NativeHandler handler
    ) {
        this.id = id;
        this.path = path;
        this.source = source;
        this.description = description == null ? "" : description;
        this.createdAt = createdAt;
        this.enabled = enabled;
        this.nativeHandler = handler;

        Compiled compiled = compile(path);
        this.segments = compiled.segments;
        this.score = compiled.score;
    }

    private static final class Compiled {
        final Segment[] segments;
        final int score;

        Compiled(Segment[] segments, int score) {
            this.segments = segments;
            this.score = score;
        }
    }

    private static Compiled compile(String path) {
        java.util.List<Segment> compiled = new java.util.ArrayList<>();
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
        return new Compiled(compiled.toArray(new Segment[0]), literalCount * 2 + paramCount);
    }

    /** 创建原生路由（处理函数不能为空）。 */
    static WsRoute nativeRoute(String id, String path, String description, NativeHandler handler) {
        if (handler == null) {
            throw new IllegalArgumentException("INVALID_ROUTE: native WebSocket route needs a handler");
        }
        return create(id, path, "native", description, true, handler);
    }

    /** 创建 JS 路由（没有原生处理函数，命中后转交 JS）。 */
    static WsRoute jsRoute(String id, String path, boolean enabled, String description) {
        return create(id, path, "js", description, enabled, null);
    }

    private static WsRoute create(
        String id,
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
        String normalizedPath = Route.normalizePath(path);
        return new WsRoute(id.trim(), normalizedPath, source, description, System.currentTimeMillis(), enabled, handler);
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

    int score() {
        return score;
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
}
