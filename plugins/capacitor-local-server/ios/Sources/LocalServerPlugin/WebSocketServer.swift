import Capacitor
import Foundation
import Network
import CryptoKit

/// **WebSocket 服务内核**（iOS，RFC 6455 子集，Network.framework）。
///
/// 与 `HttpServerCore` / `ApiServer` 完全独立：自己的端口、路由表、ACL、连接限流。
/// 和 Android `WebSocketServer` 行为一致：
/// 1. HTTP/1.1 握手（GET + Upgrade: websocket + Sec-WebSocket-Key + Sec-WebSocket-Version: 13）；
/// 2. ACL（Origin 白名单 + token）→ 路由匹配（`WsRouteRegistry`）→ 禁用 / 无监听者拒绝；
/// 3. 101 Switching Protocols；
/// 4. 交给路由的原生处理函数，或 `forwardToJs()` 转交 JS；
/// 5. 关闭后清理、计数。
final class WebSocketServer {

    protocol JsBridge: AnyObject {
        func hasHandler() -> Bool
        func onOpen(_ connection: WsConnection)
        func onMessage(_ connection: WsConnection, _ message: WsMessage)
        func onClose(_ connection: WsConnection)
    }

    protocol Observer: AnyObject {
        func onWsError(_ message: String, _ error: Error?)
    }

    enum HandshakeOutcome {
        case accept(route: WsRoute, request: WsRequest, key: String)
        case reject(status: Int, code: String, message: String, extra: [String: String])
    }

    static let defaultMaxMessageBytes: Int64 = 32 * 1024 * 1024
    /// 即使 `maxMessageBytes = 0`（不限制）也不会超过这个值。
    static let hardMaxMessageBytes: Int64 = 64 * 1024 * 1024
    static let maxHandshakeBytes = 32 * 1024
    static let maxHeaderLine = 8192
    static let maxHeaderLines = 64
    private static let wsGuid = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"

    let host: String
    private let requestedPort: UInt16
    let maxConnections: Int
    let maxMessageBytes: Int64
    let effectiveMaxMessageBytes: Int64
    let accessControl: AccessControl
    let registry: WsRouteRegistry
    weak var bridge: JsBridge?
    weak var observer: Observer?

    private let queue = DispatchQueue(label: "capacitor.localserver.ws")
    private let startLock = NSLock()
    private let stateLock = NSLock()
    private let statsLock = NSLock()
    private let handlersLock = NSLock()
    private let slots: DispatchSemaphore
    private var listener: NWListener?
    private var boundPort: UInt16 = 0
    private var running = false
    private var startedAtValue: Int64 = 0
    private var connections: [String: WsConnection] = [:]
    private var connectionsTotal: Int64 = 0
    private var activeCount: Int = 0
    private var messagesReceivedCount: Int64 = 0
    private var messagesSentCount: Int64 = 0

    init(
        host: String,
        port: UInt16,
        maxConnections: Int,
        maxMessageBytes: Int64,
        accessControl: AccessControl,
        registry: WsRouteRegistry,
        bridge: JsBridge?,
        observer: Observer?
    ) {
        let connectionLimit = max(1, maxConnections)
        let configured = max(0, maxMessageBytes)
        self.host = host
        self.requestedPort = port
        self.maxConnections = connectionLimit
        self.maxMessageBytes = configured
        self.effectiveMaxMessageBytes = configured <= 0
            ? WebSocketServer.hardMaxMessageBytes
            : min(configured, WebSocketServer.hardMaxMessageBytes)
        self.accessControl = accessControl
        self.registry = registry
        self.bridge = bridge
        self.observer = observer
        self.slots = DispatchSemaphore(value: connectionLimit)
    }

    // MARK: - 生命周期

    func start() throws -> UInt16 {
        startLock.lock()
        defer { startLock.unlock() }

        stateLock.lock()
        let currentPort = running ? boundPort : 0
        stateLock.unlock()
        if currentPort != 0 {
            return currentPort
        }

        let parameters = NWParameters.tcp
        parameters.allowLocalEndpointReuse = true
        if WebSocketServer.isLoopbackHost(host) {
            #if !targetEnvironment(simulator)
            parameters.requiredInterfaceType = .loopback
            #endif
        }

        let newListener: NWListener
        do {
            if requestedPort == 0 {
                newListener = try NWListener(using: parameters)
            } else {
                guard let endpointPort = NWEndpoint.Port(rawValue: requestedPort) else {
                    throw HttpServerCore.ServerError.invalidPort(requestedPort)
                }
                newListener = try NWListener(using: parameters, on: endpointPort)
            }
        } catch {
            throw HttpServerCore.ServerError.listenFailed(String(describing: error))
        }

        let semaphore = DispatchSemaphore(value: 0)
        var assignedPort: UInt16 = 0
        var failure: String?

        newListener.stateUpdateHandler = { [weak newListener] state in
            switch state {
            case .ready:
                assignedPort = newListener?.port?.rawValue ?? 0
                semaphore.signal()
            case .failed(let error):
                failure = "\(error)"
                semaphore.signal()
            default:
                break
            }
        }
        newListener.newConnectionHandler = { [weak self] connection in
            guard let self = self else {
                connection.cancel()
                return
            }
            self.accept(connection)
        }
        newListener.start(queue: queue)

        if semaphore.wait(timeout: .now() + HttpServerCore.Limits.startTimeout) == .timedOut {
            newListener.cancel()
            throw HttpServerCore.ServerError.startTimeout
        }
        if let failure = failure {
            newListener.cancel()
            throw HttpServerCore.ServerError.listenFailed(failure)
        }
        if assignedPort == 0 {
            assignedPort = newListener.port?.rawValue ?? 0
        }
        if assignedPort == 0 {
            newListener.cancel()
            throw HttpServerCore.ServerError.listenFailed("listener did not report an assigned port")
        }

        stateLock.lock()
        self.listener = newListener
        self.boundPort = assignedPort
        self.running = true
        self.startedAtValue = HttpUtil.nowMillis()
        stateLock.unlock()
        CAPLog.print("[LocalServer] websocket listening on \(host):\(assignedPort)")
        return assignedPort
    }

    func stop() {
        startLock.lock()
        defer { startLock.unlock() }

        stateLock.lock()
        let current = listener
        listener = nil
        running = false
        boundPort = 0
        startedAtValue = 0
        stateLock.unlock()

        current?.cancel()

        handlersLock.lock()
        let pending = Array(connections.values)
        handlersLock.unlock()
        for connection in pending {
            if connection.upgraded {
                connection.close(code: 1001, reason: "server stopping")
            } else {
                connection.abort()
            }
        }
        CAPLog.print("[LocalServer] websocket stopped")
    }

    private static func isLoopbackHost(_ host: String) -> Bool {
        return host == "127.0.0.1" || host == "::1" || host == "localhost"
    }

    // MARK: - 状态 / 统计

    var isRunning: Bool {
        stateLock.lock()
        defer { stateLock.unlock() }
        return running
    }

    var port: UInt16 {
        stateLock.lock()
        defer { stateLock.unlock() }
        return running ? boundPort : 0
    }

    var startedAt: Int64 {
        stateLock.lock()
        defer { stateLock.unlock() }
        return startedAtValue
    }

    var totalConnections: Int64 {
        statsLock.lock()
        defer { statsLock.unlock() }
        return connectionsTotal
    }

    var activeConnections: Int {
        statsLock.lock()
        defer { statsLock.unlock() }
        return activeCount
    }

    var receivedMessages: Int64 {
        statsLock.lock()
        defer { statsLock.unlock() }
        return messagesReceivedCount
    }

    var sentMessages: Int64 {
        statsLock.lock()
        defer { statsLock.unlock() }
        return messagesSentCount
    }

    func connection(withId id: String) -> WsConnection? {
        handlersLock.lock()
        defer { handlersLock.unlock() }
        return connections[id]
    }

    func recordMessageReceived(_ route: WsRoute?) {
        statsLock.lock()
        messagesReceivedCount += 1
        statsLock.unlock()
        route?.recordMessage()
    }

    func recordMessageSent() {
        statsLock.lock()
        messagesSentCount += 1
        statsLock.unlock()
    }

    func recordFailure(_ route: WsRoute?) {
        route?.recordFailure()
    }

    private func reportError(_ message: String, _ error: Error?) {
        CAPLog.print("[LocalServer] websocket \(message): \(error.map { String(describing: $0) } ?? "unknown")")
        observer?.onWsError(message, error)
    }

    // MARK: - 接受连接

    private func accept(_ connection: NWConnection) {
        if WebSocketServer.isLoopbackHost(host) {
            #if !targetEnvironment(simulator)
            guard case let .hostPort(remoteHost, _) = connection.endpoint else {
                connection.cancel()
                return
            }
            let remote = "\(remoteHost)".lowercased()
            if remote != "127.0.0.1" && remote != "::1" && remote != "localhost" {
                CAPLog.print("[LocalServer] reject non-loopback websocket connection from \(remote)")
                connection.cancel()
                return
            }
            #endif
        }

        if slots.wait(timeout: .now()) != .success {
            connection.cancel()
            return
        }

        stateLock.lock()
        let alive = running
        stateLock.unlock()
        guard alive else {
            slots.signal()
            connection.cancel()
            return
        }

        let wsConnection = WsConnection(server: self, connection: connection, queue: queue)
        handlersLock.lock()
        connections[wsConnection.id] = wsConnection
        handlersLock.unlock()
        wsConnection.start()
    }

    func register(_ connection: WsConnection) {
        handlersLock.lock()
        connection.upgraded = true
        handlersLock.unlock()

        statsLock.lock()
        connectionsTotal += 1
        activeCount += 1
        statsLock.unlock()
        connection.route?.recordConnection()
    }

    func unregister(_ connection: WsConnection) {
        handlersLock.lock()
        let removed = connections.removeValue(forKey: connection.id) != nil
        let wasUpgraded = connection.upgraded
        handlersLock.unlock()

        if removed {
            if wasUpgraded {
                statsLock.lock()
                activeCount = max(0, activeCount - 1)
                statsLock.unlock()
                connection.route?.recordDisconnect()
            }
            slots.signal()
        }
    }

    // MARK: - 握手

    func processHandshake(
        method: String,
        target: String,
        version: String,
        headers: [String: String],
        remoteAddress: String
    ) -> HandshakeOutcome {
        if method != "GET" {
            return .reject(
                status: 405,
                code: "E_METHOD_NOT_ALLOWED",
                message: "websocket handshake requires GET",
                extra: ["Allow": "GET"]
            )
        }
        if version != "HTTP/1.1" {
            return .reject(status: 400, code: "E_BAD_REQUEST", message: "websocket handshake requires HTTP/1.1", extra: [:])
        }
        if !WebSocketServer.headerHasToken(headers["upgrade"], "websocket")
            || !WebSocketServer.headerHasToken(headers["connection"], "upgrade") {
            return .reject(
                status: 400,
                code: "E_NOT_WEBSOCKET",
                message: "expected a WebSocket upgrade request (Upgrade: websocket, Connection: Upgrade)",
                extra: [:]
            )
        }
        let wsVersion = headers["sec-websocket-version"]?.trimmingCharacters(in: .whitespaces) ?? ""
        if wsVersion != "13" {
            return .reject(
                status: 426,
                code: "E_VERSION_UNSUPPORTED",
                message: "Sec-WebSocket-Version 13 required",
                extra: ["Sec-WebSocket-Version": "13"]
            )
        }
        guard let key = headers["sec-websocket-key"]?.trimmingCharacters(in: .whitespaces),
              !key.isEmpty,
              let keyData = Data(base64Encoded: key),
              keyData.count == 16 else {
            return .reject(status: 400, code: "E_BAD_REQUEST", message: "missing or invalid Sec-WebSocket-Key", extra: [:])
        }

        var rawPath = target
        var rawQuery = ""
        if let queryAt = target.firstIndex(of: "?") {
            rawPath = String(target[..<queryAt])
            rawQuery = String(target[target.index(after: queryAt)...])
        }
        if rawPath.hasPrefix("http://") || rawPath.hasPrefix("https://"),
           let schemeRange = rawPath.range(of: "://"),
           let slash = rawPath[schemeRange.upperBound...].firstIndex(of: "/") {
            rawPath = String(rawPath[slash...])
        } else if rawPath.hasPrefix("http://") || rawPath.hasPrefix("https://") {
            rawPath = "/"
        }
        guard let decoded = HttpUtil.percentDecode(rawPath, plusAsSpace: false) else {
            return .reject(status: 400, code: "E_BAD_PATH", message: "invalid percent-encoding in path", extra: [:])
        }
        var path = decoded
        if path.isEmpty {
            path = "/"
        } else if !path.hasPrefix("/") {
            path = "/" + path
        }
        let query = HttpUtil.parseQuery(rawQuery)

        switch accessControl.check(headers: headers, query: query) {
        case .originDenied:
            return .reject(
                status: 403,
                code: "E_ORIGIN_DENIED",
                message: "origin not allowed: \(headers["origin"] ?? "")",
                extra: [:]
            )
        case .tokenDenied:
            return .reject(
                status: 401,
                code: "E_UNAUTHORIZED",
                message: "missing or invalid token",
                extra: ["WWW-Authenticate": "Bearer realm=\"capacitor-local-server\""]
            )
        case .allow:
            break
        }

        guard let match = registry.match(path) else {
            return .reject(status: 404, code: "E_NO_ROUTE", message: "no WebSocket route for \(path)", extra: [:])
        }
        let route = match.route
        if !route.enabled {
            return .reject(status: 404, code: "E_ROUTE_DISABLED", message: "route \"\(route.id)\" is disabled", extra: [:])
        }
        if route.isJsOnly && !(bridge?.hasHandler() ?? false) {
            return .reject(
                status: 503,
                code: "E_NO_JS_LISTENER",
                message: "no listener for \"wsConnection\"; call LocalServer.addListener('wsConnection', ...) before starting the server",
                extra: [:]
            )
        }

        let request = WsRequest(
            method: method,
            path: path,
            target: target,
            query: query,
            headers: headers,
            routeId: route.id,
            routePath: route.path,
            params: match.params,
            remoteAddress: remoteAddress,
            connectedAt: HttpUtil.nowMillis()
        )
        return .accept(route: route, request: request, key: key)
    }

    private static func headerHasToken(_ header: String?, _ token: String) -> Bool {
        guard let header = header else {
            return false
        }
        for part in header.split(separator: ",") {
            if part.trimmingCharacters(in: .whitespaces).lowercased() == token {
                return true
            }
        }
        return false
    }

    static func wsAcceptKey(_ key: String) -> String? {
        let digest = Insecure.SHA1.hash(data: Data((key + wsGuid).utf8))
        return Data(digest).base64EncodedString()
    }
}
