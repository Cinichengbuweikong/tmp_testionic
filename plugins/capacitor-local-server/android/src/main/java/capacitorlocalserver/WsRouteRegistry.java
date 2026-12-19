package capacitorlocalserver;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * WebSocket 路由表（原生 + JS），与 HTTP 的 {@link RouteRegistry} 分开。
 *
 * 匹配规则和 HTTP 一样：先在路径匹配的路由里按特异性分数取最高（同分取注册更早的）。
 */
final class WsRouteRegistry {

    static final class Match {
        final WsRoute route;
        final Map<String, String> params;

        Match(WsRoute route, Map<String, String> params) {
            this.route = route;
            this.params = params;
        }
    }

    private final List<WsRoute> routes = new ArrayList<>();
    private int jsSequence = 0;

    // ---------------------------------------------------------------- 注册

    synchronized WsRoute addNative(String id, String path, String description, WsRoute.NativeHandler handler) {
        WsRoute route = WsRoute.nativeRoute(id, path, description, handler);
        assertUnique(route);
        routes.add(route);
        return route;
    }

    synchronized WsRoute addJs(String id, String path, boolean enabled, String description) {
        String routeId = id == null ? "" : id.trim();
        if (routeId.isEmpty()) {
            do {
                jsSequence++;
                routeId = "ws-" + jsSequence;
            } while (byIdLocked(routeId) != null);
        }
        WsRoute route = WsRoute.jsRoute(routeId, path, enabled, description);
        assertUnique(route);
        routes.add(route);
        return route;
    }

    private void assertUnique(WsRoute route) {
        for (WsRoute existing : routes) {
            if (existing.id.equals(route.id)) {
                throw new IllegalArgumentException("DUPLICATE_ROUTE_ID: " + route.id);
            }
            if (existing.path.equals(route.path)) {
                throw new IllegalArgumentException("DUPLICATE_ROUTE: " + route.path);
            }
        }
    }

    // ---------------------------------------------------------------- 查询 / 修改

    synchronized WsRoute byId(String id) {
        return byIdLocked(id);
    }

    private WsRoute byIdLocked(String id) {
        if (id == null) {
            return null;
        }
        for (WsRoute route : routes) {
            if (route.id.equals(id)) {
                return route;
            }
        }
        return null;
    }

    /** 删除一条 JS 路由；不存在 / 原生路由分别抛 NOT_FOUND / NATIVE_ROUTE。 */
    synchronized WsRoute removeJs(String id) {
        WsRoute route = byIdLocked(id);
        if (route == null) {
            throw new IllegalArgumentException("NOT_FOUND: " + id);
        }
        if (!"js".equals(route.source)) {
            throw new IllegalArgumentException("NATIVE_ROUTE: " + id + " can only be disabled");
        }
        routes.remove(route);
        return route;
    }

    /** 移除所有 JS 路由（停服务时调用）。 */
    synchronized void removeAllJs() {
        List<WsRoute> keep = new ArrayList<>();
        for (WsRoute route : routes) {
            if (!"js".equals(route.source)) {
                keep.add(route);
            }
        }
        routes.clear();
        routes.addAll(keep);
    }

    synchronized void rollbackJs(List<String> ids) {
        for (String id : ids) {
            WsRoute route = byIdLocked(id);
            if (route != null && "js".equals(route.source)) {
                routes.remove(route);
            }
        }
    }

    synchronized List<WsRoute> snapshot() {
        return new ArrayList<>(routes);
    }

    synchronized int count() {
        return routes.size();
    }

    synchronized int enabledCount() {
        int count = 0;
        for (WsRoute route : routes) {
            if (route.isEnabled()) {
                count++;
            }
        }
        return count;
    }

    synchronized int nativeCount() {
        int count = 0;
        for (WsRoute route : routes) {
            if ("native".equals(route.source)) {
                count++;
            }
        }
        return count;
    }

    synchronized int jsCount() {
        return routes.size() - nativeCount();
    }

    // ---------------------------------------------------------------- 匹配

    /** 找一条最匹配的 WebSocket 路由；没有匹配返回 `null`。 */
    synchronized Match match(String requestPath) {
        WsRoute best = null;
        Map<String, String> bestParams = null;
        int bestScore = -1;
        for (WsRoute route : routes) {
            Map<String, String> params = route.matchPath(requestPath);
            if (params == null) {
                continue;
            }
            if (route.score() > bestScore) {
                best = route;
                bestParams = params;
                bestScore = route.score();
            }
        }
        if (best == null) {
            return null;
        }
        return new Match(best, bestParams == null ? Collections.<String, String>emptyMap() : bestParams);
    }
}
