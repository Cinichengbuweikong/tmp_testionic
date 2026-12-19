import Foundation

/// WebSocket 路由表（原生 + JS），与 HTTP 的 `RouteRegistry` 分开。
///
/// 匹配规则和 HTTP 一样：按特异性分数取最高（同分取注册更早的）。
final class WsRouteRegistry {

    struct Match {
        let route: WsRoute
        let params: [String: String]
    }

    private let lock = NSLock()
    private var routeList: [WsRoute] = []
    private var jsSequence = 0

    // MARK: 注册

    func addNative(
        id: String,
        path: String,
        detail: String,
        handler: @escaping WsRoute.NativeHandler
    ) throws -> WsRoute {
        let route = try WsRoute.nativeRoute(id: id, path: path, detail: detail, handler: handler)
        lock.lock()
        defer { lock.unlock() }
        try assertUniqueLocked(route)
        routeList.append(route)
        return route
    }

    func addJs(id: String?, path: String, enabled: Bool, detail: String) throws -> WsRoute {
        lock.lock()
        defer { lock.unlock() }
        var routeId = id?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if routeId.isEmpty {
            repeat {
                jsSequence += 1
                routeId = "ws-\(jsSequence)"
            } while byIdLocked(routeId) != nil
        }
        let route = try WsRoute.jsRoute(id: routeId, path: path, enabled: enabled, detail: detail)
        try assertUniqueLocked(route)
        routeList.append(route)
        return route
    }

    private func assertUniqueLocked(_ route: WsRoute) throws {
        for existing in routeList {
            if existing.id == route.id {
                throw Route.RouteError(message: "DUPLICATE_ROUTE_ID: \(route.id)")
            }
            if existing.path == route.path {
                throw Route.RouteError(message: "DUPLICATE_ROUTE: \(route.path)")
            }
        }
    }

    // MARK: 查询 / 修改

    func byId(_ id: String?) -> WsRoute? {
        lock.lock()
        defer { lock.unlock() }
        return byIdLocked(id)
    }

    private func byIdLocked(_ id: String?) -> WsRoute? {
        guard let id = id else {
            return nil
        }
        return routeList.first { $0.id == id }
    }

    /// 删除一条 JS 路由；不存在 / 原生路由分别抛 NOT_FOUND / NATIVE_ROUTE。
    func removeJs(_ id: String) throws {
        lock.lock()
        defer { lock.unlock() }
        guard let route = byIdLocked(id) else {
            throw Route.RouteError(message: "NOT_FOUND: \(id)")
        }
        if route.source != "js" {
            throw Route.RouteError(message: "NATIVE_ROUTE: \(id) can only be disabled")
        }
        routeList.removeAll { $0 === route }
    }

    /// 移除所有 JS 路由（停服务时调用）。
    func removeAllJs() {
        lock.lock()
        defer { lock.unlock() }
        routeList.removeAll { $0.source == "js" }
    }

    func rollbackJs(_ ids: [String]) {
        lock.lock()
        defer { lock.unlock() }
        for id in ids {
            if let route = byIdLocked(id), route.source == "js" {
                routeList.removeAll { $0 === route }
            }
        }
    }

    func snapshot() -> [WsRoute] {
        lock.lock()
        defer { lock.unlock() }
        return routeList
    }

    var count: Int {
        lock.lock()
        defer { lock.unlock() }
        return routeList.count
    }

    var enabledCount: Int {
        lock.lock()
        defer { lock.unlock() }
        return routeList.filter { $0.enabled }.count
    }

    var nativeCount: Int {
        lock.lock()
        defer { lock.unlock() }
        return routeList.filter { $0.source == "native" }.count
    }

    var jsCount: Int {
        lock.lock()
        defer { lock.unlock() }
        return routeList.filter { $0.source == "js" }.count
    }

    // MARK: 匹配

    func match(_ path: String) -> Match? {
        lock.lock()
        let routes = routeList
        lock.unlock()

        var bestRoute: WsRoute?
        var bestParams: [String: String] = [:]
        var bestScore = -1
        for route in routes {
            guard let params = route.matchPath(path) else {
                continue
            }
            if route.score > bestScore {
                bestRoute = route
                bestParams = params
                bestScore = route.score
            }
        }
        guard let route = bestRoute else {
            return nil
        }
        return Match(route: route, params: bestParams)
    }
}
