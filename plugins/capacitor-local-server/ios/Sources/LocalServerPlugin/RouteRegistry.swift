import Foundation

/// 一条 API 路由。
///
/// - `source = "native"`：处理函数来自 `NativeRoutes`（模板扩展点），可以自己响应，
///   也可以调用 `ApiResponse.forwardToJs()` 交给 JS；
/// - `source = "js"`：没有原生处理函数，命中后**总是**转交给 JS。
///
/// 路径模式规则（与 `src/helpers.ts` 的 `compileRoutePath` 必须一致）：
/// - `:name` 匹配**一段**，捕获进 `params`；
/// - 结尾的 `*` 匹配**剩余全部**（可以是 0 段）；
/// - 其它按字面量精确匹配（区分大小写）。
final class Route {

    enum Segment {
        case literal(String)
        case param(String)
        case wildcard
    }

    struct RouteError: Error, LocalizedError {
        let message: String
        var errorDescription: String? {
            return message
        }
    }

    static let methodAny = "ANY"
    static let allowedMethods: Set<String> = ["GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS", "ANY"]

    let id: String
    let method: String
    let path: String
    /// `native` 或 `js`。
    let source: String
    /// 说明文字（会出现在 `listRoutes()` 里）。
    let detail: String
    let createdAt: Int64
    let segments: [Segment]
    let score: Int
    let nativeHandler: ((ApiRequest, ApiResponse) -> Void)?

    private let stateLock = NSLock()
    private var _enabled: Bool
    private var _requests: Int64 = 0
    private var _failures: Int64 = 0
    private var _lastRequestAt: Int64 = 0

    private init(
        id: String,
        method: String,
        path: String,
        source: String,
        detail: String,
        enabled: Bool,
        handler: ((ApiRequest, ApiResponse) -> Void)?
    ) {
        self.id = id
        self.method = method
        self.path = path
        self.source = source
        self.detail = detail
        self.createdAt = HttpUtil.nowMillis()
        self.nativeHandler = handler
        self._enabled = enabled

        var compiled: [Segment] = []
        var literalCount = 0
        var paramCount = 0
        for part in HttpUtil.segments(path) {
            if part == "*" {
                compiled.append(.wildcard)
            } else if part.hasPrefix(":") {
                compiled.append(.param(String(part.dropFirst())))
                paramCount += 1
            } else {
                compiled.append(.literal(part))
                literalCount += 1
            }
        }
        self.segments = compiled
        self.score = literalCount * 2 + paramCount
    }

    /// 创建原生路由（处理函数不能为空）。
    static func nativeRoute(
        id: String,
        method: String,
        path: String,
        detail: String,
        handler: @escaping (ApiRequest, ApiResponse) -> Void
    ) throws -> Route {
        return try create(id: id, method: method, path: path, source: "native", detail: detail, enabled: true, handler: handler)
    }

    /// 创建 JS 路由（没有原生处理函数，命中后转交 JS）。
    static func jsRoute(id: String, method: String, path: String, enabled: Bool, detail: String) throws -> Route {
        return try create(id: id, method: method, path: path, source: "js", detail: detail, enabled: enabled, handler: nil)
    }

    private static func create(
        id: String,
        method: String,
        path: String,
        source: String,
        detail: String,
        enabled: Bool,
        handler: ((ApiRequest, ApiResponse) -> Void)?
    ) throws -> Route {
        let trimmedId = id.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmedId.isEmpty {
            throw RouteError(message: "INVALID_ROUTE: id is required")
        }
        if trimmedId.count > 64 || trimmedId.contains(" ") {
            throw RouteError(message: "INVALID_ROUTE: id must be <= 64 chars without spaces")
        }
        let normalizedMethod = method.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? "GET"
            : method.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        if !allowedMethods.contains(normalizedMethod) {
            throw RouteError(message: "INVALID_ROUTE_METHOD: \(method)")
        }
        let normalizedPath = try normalizePath(path)
        return Route(
            id: trimmedId,
            method: normalizedMethod,
            path: normalizedPath,
            source: source,
            detail: detail,
            enabled: enabled,
            handler: handler
        )
    }

    /// 校验 + 规范化路径（必须以 `/` 开头；`*` 只能是最后一段；参数名合法）。
    static func normalizePath(_ path: String) throws -> String {
        let trimmed = path.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmed.hasPrefix("/") {
            throw RouteError(message: "INVALID_ROUTE_PATH: path must start with \"/\"")
        }
        if trimmed.contains("?") || trimmed.contains("#") {
            throw RouteError(message: "INVALID_ROUTE_PATH: path must not contain \"?\" or \"#\"")
        }
        if trimmed.count > 512 {
            throw RouteError(message: "INVALID_ROUTE_PATH: path is too long")
        }
        let parts = HttpUtil.segments(trimmed)
        for (index, part) in parts.enumerated() {
            if part == "*" {
                if index != parts.count - 1 {
                    throw RouteError(message: "INVALID_ROUTE_PATH: \"*\" is only allowed as the last segment")
                }
                continue
            }
            if part.hasPrefix(":") {
                if !Route.isValidParamName(String(part.dropFirst())) {
                    throw RouteError(message: "INVALID_ROUTE_PATH: bad parameter name \"\(part)\"")
                }
            }
        }
        return trimmed
    }

    private static func isValidParamName(_ name: String) -> Bool {
        if name.isEmpty {
            return false
        }
        for (index, scalar) in name.unicodeScalars.enumerated() {
            let value = scalar.value
            let isLetter = (value >= 0x41 && value <= 0x5A) || (value >= 0x61 && value <= 0x7A) || value == 0x5F
            let isDigit = value >= 0x30 && value <= 0x39
            if index == 0 && !isLetter {
                return false
            }
            if index > 0 && !isLetter && !isDigit {
                return false
            }
        }
        return true
    }

    // MARK: - 状态

    var enabled: Bool {
        get {
            stateLock.lock()
            defer { stateLock.unlock() }
            return _enabled
        }
        set {
            stateLock.lock()
            _enabled = newValue
            stateLock.unlock()
        }
    }

    var isJsOnly: Bool {
        return nativeHandler == nil
    }

    var requests: Int64 {
        stateLock.lock()
        defer { stateLock.unlock() }
        return _requests
    }

    var failures: Int64 {
        stateLock.lock()
        defer { stateLock.unlock() }
        return _failures
    }

    var lastRequestAt: Int64 {
        stateLock.lock()
        defer { stateLock.unlock() }
        return _lastRequestAt
    }

    func recordRequest() {
        stateLock.lock()
        _requests += 1
        _lastRequestAt = HttpUtil.nowMillis()
        stateLock.unlock()
    }

    func recordFailure() {
        stateLock.lock()
        _failures += 1
        stateLock.unlock()
    }

    // MARK: - 匹配

    /// 方法是否匹配（`HEAD` 请求额外匹配 `GET` 路由；`HEAD` 路由只匹配 `HEAD`；`ANY` 匹配全部）。
    func matchesMethod(_ requestMethod: String) -> Bool {
        if method == Route.methodAny {
            return true
        }
        if method == "HEAD" {
            // HEAD 路由只回答 HEAD（GET 路由才额外兼任 HEAD）
            return requestMethod == "HEAD"
        }
        let effective = requestMethod == "HEAD" ? "GET" : requestMethod
        return method == effective
    }

    /// 路径匹配；不命中返回 `nil`，命中返回捕获的 `params`（可能为空）。
    func matchPath(_ requestPath: String) -> [String: String]? {
        let parts = HttpUtil.segments(requestPath)
        var params: [String: String] = [:]
        var index = 0
        for segment in segments {
            switch segment {
            case .wildcard:
                return params
            case .literal(let value):
                if index >= parts.count || parts[index] != value {
                    return nil
                }
            case .param(let name):
                if index >= parts.count {
                    return nil
                }
                params[name] = parts[index]
            }
            index += 1
        }
        return index == parts.count ? params : nil
    }
}

// MARK: - 路由表

/// 路由表（原生 + JS）。
///
/// - **原生路由**在插件加载时由 `NativeRoutes.register` 注册，可以在 JS 侧开关但**不能删除**；
/// - **JS 路由**由 `addRoute` / `startApiServer({ routes })` 注册，`stopApiServer()` 时移除；
/// - 路由的启用状态跨服务启停保留。
///
/// 匹配规则：先在"路径匹配"的路由里挑方法也匹配的，按特异性分数取最高（同分取注册更早的）；
/// 只有路径匹配、没有方法匹配时返回 405 需要的 `allowedMethods`。
final class RouteRegistry {

    struct Match {
        let route: Route?
        let params: [String: String]
        let allowedMethods: [String]
        let pathMatched: Bool
    }

    private let lock = NSLock()
    private var routeList: [Route] = []
    private var jsSequence = 0

    // MARK: 注册

    func addNative(
        id: String,
        method: String,
        path: String,
        detail: String,
        handler: @escaping (ApiRequest, ApiResponse) -> Void
    ) throws -> Route {
        let route = try Route.nativeRoute(id: id, method: method, path: path, detail: detail, handler: handler)
        lock.lock()
        defer { lock.unlock() }
        try assertUniqueLocked(route)
        routeList.append(route)
        return route
    }

    func addJs(id: String?, method: String, path: String, enabled: Bool, detail: String) throws -> Route {
        lock.lock()
        defer { lock.unlock() }
        var routeId = id?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if routeId.isEmpty {
            repeat {
                jsSequence += 1
                routeId = "js-\(jsSequence)"
            } while byIdLocked(routeId) != nil
        }
        let route = try Route.jsRoute(id: routeId, method: method, path: path, enabled: enabled, detail: detail)
        try assertUniqueLocked(route)
        routeList.append(route)
        return route
    }

    private func assertUniqueLocked(_ route: Route) throws {
        for existing in routeList {
            if existing.id == route.id {
                throw Route.RouteError(message: "DUPLICATE_ROUTE_ID: \(route.id)")
            }
            if existing.method == route.method && existing.path == route.path {
                throw Route.RouteError(message: "DUPLICATE_ROUTE: \(route.method) \(route.path)")
            }
        }
    }

    // MARK: 查询

    func byId(_ id: String?) -> Route? {
        lock.lock()
        defer { lock.unlock() }
        return byIdLocked(id)
    }

    private func byIdLocked(_ id: String?) -> Route? {
        guard let id = id else {
            return nil
        }
        return routeList.first { $0.id == id }
    }

    /// 删除一条 JS 路由；不存在 / 原生路由分别抛 `NOT_FOUND` / `NATIVE_ROUTE`。
    func removeJs(_ id: String) throws {
        lock.lock()
        defer { lock.unlock() }
        guard let route = byIdLocked(id) else {
            throw Route.RouteError(message: "NOT_FOUND: \(id)")
        }
        if route.source != "js" {
            throw Route.RouteError(message: "NATIVE_ROUTE: \(id) was registered by native code and can only be disabled")
        }
        routeList.removeAll { $0 === route }
    }

    /// 移除所有 JS 路由（停服务时调用）。
    func removeAllJs() {
        lock.lock()
        defer { lock.unlock() }
        routeList.removeAll { $0.source == "js" }
    }

    func snapshot() -> [Route] {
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

    func match(method: String, path: String) -> Match {
        lock.lock()
        let routes = routeList
        lock.unlock()

        var bestRoute: Route?
        var bestParams: [String: String] = [:]
        var bestScore = -1
        var allowed: [String] = []
        var pathMatched = false

        for route in routes {
            guard let params = route.matchPath(path) else {
                continue
            }
            pathMatched = true
            if !route.matchesMethod(method) {
                if !allowed.contains(route.method) {
                    allowed.append(route.method)
                }
                if route.method == "GET" && !allowed.contains("HEAD") {
                    allowed.append("HEAD")
                }
                continue
            }
            if route.score > bestScore {
                bestRoute = route
                bestParams = params
                bestScore = route.score
            }
        }

        if let route = bestRoute {
            return Match(route: route, params: bestParams, allowedMethods: [], pathMatched: true)
        }
        return Match(route: nil, params: [:], allowedMethods: allowed, pathMatched: pathMatched)
    }

    /// 供 405 的 `Allow` 头排序使用。
    static func joinAllowed(_ methods: [String]) -> String {
        if methods.isEmpty {
            return ""
        }
        let ordered = methods.sorted { lhs, rhs in
            let rankLhs = rank(lhs)
            let rankRhs = rank(rhs)
            if rankLhs != rankRhs {
                return rankLhs < rankRhs
            }
            return lhs < rhs
        }
        return ordered.joined(separator: ", ")
    }

    private static func rank(_ method: String) -> Int {
        switch method.uppercased() {
        case "GET": return 0
        case "HEAD": return 1
        case "POST": return 2
        case "PUT": return 3
        case "PATCH": return 4
        case "DELETE": return 5
        case "OPTIONS": return 6
        default: return 7
        }
    }
}
