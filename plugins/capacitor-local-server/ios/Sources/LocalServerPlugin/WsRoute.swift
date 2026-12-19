import Foundation

/// 一条 WebSocket 路由（只有 path；规则与 HTTP `Route` 的路径一致）。
///
/// - `source = "native"`：处理函数来自 `NativeWsRoutes`（模板扩展点）；
/// - `source = "js"`：没有原生处理函数，命中后总是转交给 JS（`wsConnection` 等事件）。
final class WsRoute {

    enum Segment {
        case literal(String)
        case param(String)
        case wildcard
    }

    typealias NativeHandler = (WsRequest, WsConnection) -> Void

    let id: String
    let path: String
    /// `native` 或 `js`。
    let source: String
    let detail: String
    let createdAt: Int64
    let segments: [Segment]
    let score: Int
    let nativeHandler: NativeHandler?

    private let stateLock = NSLock()
    private var _enabled: Bool
    private var _connections: Int64 = 0
    private var _activeConnections: Int64 = 0
    private var _messagesReceived: Int64 = 0
    private var _failures: Int64 = 0
    private var _lastConnectionAt: Int64 = 0

    private init(
        id: String,
        path: String,
        source: String,
        detail: String,
        enabled: Bool,
        handler: NativeHandler?
    ) {
        self.id = id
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

    static func nativeRoute(id: String, path: String, detail: String, handler: @escaping NativeHandler) throws -> WsRoute {
        return try create(id: id, path: path, source: "native", detail: detail, enabled: true, handler: handler)
    }

    static func jsRoute(id: String, path: String, enabled: Bool, detail: String) throws -> WsRoute {
        return try create(id: id, path: path, source: "js", detail: detail, enabled: enabled, handler: nil)
    }

    private static func create(
        id: String,
        path: String,
        source: String,
        detail: String,
        enabled: Bool,
        handler: NativeHandler?
    ) throws -> WsRoute {
        let trimmedId = id.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmedId.isEmpty {
            throw Route.RouteError(message: "INVALID_ROUTE: id is required")
        }
        if trimmedId.count > 64 || trimmedId.contains(" ") {
            throw Route.RouteError(message: "INVALID_ROUTE: id must be <= 64 chars without spaces")
        }
        let normalizedPath = try Route.normalizePath(path)
        return WsRoute(
            id: trimmedId,
            path: normalizedPath,
            source: source,
            detail: detail,
            enabled: enabled,
            handler: handler
        )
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

    var connections: Int64 {
        stateLock.lock()
        defer { stateLock.unlock() }
        return _connections
    }

    var activeConnections: Int64 {
        stateLock.lock()
        defer { stateLock.unlock() }
        return _activeConnections
    }

    var messagesReceived: Int64 {
        stateLock.lock()
        defer { stateLock.unlock() }
        return _messagesReceived
    }

    var failures: Int64 {
        stateLock.lock()
        defer { stateLock.unlock() }
        return _failures
    }

    var lastConnectionAt: Int64 {
        stateLock.lock()
        defer { stateLock.unlock() }
        return _lastConnectionAt
    }

    func recordConnection() {
        stateLock.lock()
        _connections += 1
        _activeConnections += 1
        _lastConnectionAt = HttpUtil.nowMillis()
        stateLock.unlock()
    }

    func recordDisconnect() {
        stateLock.lock()
        _activeConnections = max(0, _activeConnections - 1)
        stateLock.unlock()
    }

    func recordMessage() {
        stateLock.lock()
        _messagesReceived += 1
        stateLock.unlock()
    }

    func recordFailure() {
        stateLock.lock()
        _failures += 1
        stateLock.unlock()
    }

    // MARK: - 匹配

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
