package capacitorlocalserver;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 路由表（原生 + JS）。
 *
 * - **原生路由**在插件加载时由 {@link NativeRoutes#register} 注册，可以在 JS 侧开关但**不能删除**；
 * - **JS 路由**由 `addRoute` / `startApiServer({ routes })` 注册，`stopApiServer()` 时移除；
 * - 路由的启用状态跨服务启停保留。
 *
 * 匹配规则：先在"路径匹配"的路由里挑方法也匹配的，按特异性分数取最高（同分取注册更早的）；
 * 只有路径匹配、没有方法匹配时返回 405 需要的 `allowedMethods`。
 */
final class RouteRegistry {

    /** 匹配结果。 */
    static final class Match {
        final Route route;
        final Map<String, String> params;
        final List<String> allowedMethods;
        final boolean pathMatched;

        Match(Route route, Map<String, String> params, List<String> allowedMethods, boolean pathMatched) {
            this.route = route;
            this.params = params;
            this.allowedMethods = allowedMethods;
            this.pathMatched = pathMatched;
        }
    }

    private final List<Route> routes = new ArrayList<>();
    private int jsSequence = 0;

    /** 注册原生路由（id 或 `method + path` 重复时抛异常）。 */
    synchronized Route addNative(
        String id,
        String method,
        String path,
        String description,
        Route.NativeHandler handler
    ) {
        Route route = Route.nativeRoute(id, method, path, description, handler);
        assertUnique(route, null);
        routes.add(route);
        return route;
    }

    /** 注册 JS 路由（`id` 为空时自动生成 `js-N`）。 */
    synchronized Route addJs(String id, String method, String path, boolean enabled, String description) {
        String routeId = id == null ? "" : id.trim();
        if (routeId.isEmpty()) {
            do {
                jsSequence++;
                routeId = "js-" + jsSequence;
            } while (byId(routeId) != null);
        }
        Route route = Route.jsRoute(routeId, method, path, enabled, description);
        assertUnique(route, null);
        routes.add(route);
        return route;
    }

    private void assertUnique(Route route, Route ignore) {
        for (Route existing : routes) {
            if (existing == ignore) {
                continue;
            }
            if (existing.id.equals(route.id)) {
                throw new IllegalArgumentException("DUPLICATE_ROUTE_ID: " + route.id);
            }
            if (existing.method.equals(route.method) && existing.path.equals(route.path)) {
                throw new IllegalArgumentException("DUPLICATE_ROUTE: " + route.method + " " + route.path);
            }
        }
    }

    synchronized Route byId(String id) {
        if (id == null) {
            return null;
        }
        for (Route route : routes) {
            if (route.id.equals(id)) {
                return route;
            }
        }
        return null;
    }

    /**
     * 删除一条 JS 路由。
     *
     * @throws IllegalArgumentException 路由不存在（`NOT_FOUND`）或它是原生路由（`NATIVE_ROUTE`）
     */
    synchronized void removeJs(String id) {
        Route route = byId(id);
        if (route == null) {
            throw new IllegalArgumentException("NOT_FOUND: " + id);
        }
        if (!"js".equals(route.source)) {
            throw new IllegalArgumentException("NATIVE_ROUTE: " + id + " was registered by native code and can only be disabled");
        }
        routes.remove(route);
    }

    /** 移除所有 JS 路由（停服务时调用）。 */
    synchronized void removeAllJs() {
        for (int i = routes.size() - 1; i >= 0; i--) {
            if ("js".equals(routes.get(i).source)) {
                routes.remove(i);
            }
        }
    }

    synchronized List<Route> snapshot() {
        return new ArrayList<>(routes);
    }

    synchronized int count() {
        return routes.size();
    }

    synchronized int enabledCount() {
        int count = 0;
        for (Route route : routes) {
            if (route.isEnabled()) {
                count++;
            }
        }
        return count;
    }

    synchronized int nativeCount() {
        int count = 0;
        for (Route route : routes) {
            if ("native".equals(route.source)) {
                count++;
            }
        }
        return count;
    }

    synchronized int jsCount() {
        return routes.size() - nativeCount();
    }

    /** 找一条路由处理这次请求。 */
    synchronized Match match(String requestMethod, String requestPath) {
        Route best = null;
        Map<String, String> bestParams = null;
        int bestScore = -1;
        Set<String> allowed = new LinkedHashSet<>();
        boolean pathMatched = false;

        for (Route route : routes) {
            Map<String, String> params = route.matchPath(requestPath);
            if (params == null) {
                continue;
            }
            pathMatched = true;
            if (!route.matchesMethod(requestMethod)) {
                allowed.add(route.method);
                if ("GET".equals(route.method)) {
                    allowed.add("HEAD");
                }
                continue;
            }
            if (route.score() > bestScore) {
                best = route;
                bestParams = params;
                bestScore = route.score();
            }
        }

        if (best != null) {
            return new Match(best, bestParams == null ? Collections.<String, String>emptyMap() : bestParams, null, true);
        }
        if (pathMatched) {
            return new Match(null, Collections.<String, String>emptyMap(), new ArrayList<>(allowed), true);
        }
        return new Match(null, Collections.<String, String>emptyMap(), null, false);
    }

    /** 供 `listRoutes()` 用：`Allow` 头排序（GET 在前，ANY 最后）。 */
    static String joinAllowed(List<String> methods) {
        if (methods == null || methods.isEmpty()) {
            return "";
        }
        List<String> ordered = new ArrayList<>(methods);
        Collections.sort(ordered, (a, b) -> {
            int rankA = rank(a);
            int rankB = rank(b);
            if (rankA != rankB) {
                return rankA - rankB;
            }
            return a.compareTo(b);
        });
        StringBuilder sb = new StringBuilder();
        for (String method : ordered) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(method);
        }
        return sb.toString();
    }

    private static int rank(String method) {
        String normalized = method == null ? "" : method.toUpperCase(Locale.ROOT);
        switch (normalized) {
            case "GET":
                return 0;
            case "HEAD":
                return 1;
            case "POST":
                return 2;
            case "PUT":
                return 3;
            case "PATCH":
                return 4;
            case "DELETE":
                return 5;
            case "OPTIONS":
                return 6;
            default:
                return 7;
        }
    }
}
