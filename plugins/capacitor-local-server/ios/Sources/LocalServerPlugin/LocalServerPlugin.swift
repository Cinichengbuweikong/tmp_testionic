import Capacitor
import CoreFoundation
import Foundation

/// LocalServer 插件（iOS 侧，jsName = "LocalServer"）。
///
/// ======================= 两个独立服务 =======================
///
/// - **静态文件服务**（`startStaticServer`）：把设备上的**绝对路径**目录通过 HTTP 暴露；
/// - **API 服务**（`startApiServer`）：路由表 + 原生/JS 混合处理。
///
/// 两者可以分别启停、同时运行（端口由调用方保证不同）。
///
/// ======================= 路由在哪里 =======================
///
/// 原生路由写在 `NativeRoutes.swift`（模板扩展点）；JS 侧可以开关路由、动态添加/删除
/// **只转交给 JS** 的路由。请求转交 JS 的流程：
///
/// ```
/// 原生工作线程 → notifyListeners("requestReceived") → JS 处理 →
/// respondToRequest({ requestId, bodyBase64, ... }) → 工作线程被唤醒 → 写回响应
/// ```
///
/// ======================= 线程模型 =======================
///
/// - 服务启停、状态查询在主线程（和 Capacitor 的约定一致）；
/// - HTTP 请求在全局并发队列；转交 JS 时会阻塞该工作线程等回应（有超时）；
/// - `respondToRequest` 在 Capacitor 插件线程，只做一次信号唤醒。
@objc(LocalServerPlugin)
public class LocalServerPlugin: CAPPlugin, CAPBridgedPlugin, ApiServer.JsBridge, ApiServer.Observer, StaticFileServer.Observer,
    WebSocketServer.JsBridge, WebSocketServer.Observer {

    public let identifier = "LocalServerPlugin"
    public let jsName = "LocalServer"
    public let pluginMethods: [CAPPluginMethod] = [
        CAPPluginMethod(name: "startStaticServer", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "stopStaticServer", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "getStaticServerInfo", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "startApiServer", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "stopApiServer", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "getApiServerInfo", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "listRoutes", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "setRouteEnabled", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "addRoute", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "removeRoute", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "respondToRequest", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "startWebSocketServer", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "stopWebSocketServer", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "getWebSocketServerInfo", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "listWsRoutes", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "setWsRouteEnabled", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "addWsRoute", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "removeWsRoute", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "wsSend", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "wsCloseConnection", returnType: CAPPluginReturnPromise)
    ]

    private static let eventRequest = "requestReceived"
    private static let eventLog = "requestLog"
    private static let eventState = "stateChanged"
    private static let eventWsConnection = "wsConnection"
    private static let eventWsMessage = "wsMessage"
    private static let eventWsClose = "wsClose"

    private static let defaultHost = "127.0.0.1"
    private static let defaultMaxConnections = 16
    private static let defaultMaxBodyBytes: Int64 = 32 * 1024 * 1024
    private static let defaultJsTimeoutMs: Int64 = 30_000

    private let routes = RouteRegistry()
    private let broker = JsRequestBroker()
    private let wsRoutes = WsRouteRegistry()

    private var staticServer: StaticFileServer?
    private var apiServer: ApiServer?
    private var webSocketServer: WebSocketServer?

    deinit {
        webSocketServer?.stop()
        apiServer?.stop()
        staticServer?.stop()
    }

    override public func load() {
        super.load()
        do {
            try NativeRoutes.register(routes)
        } catch {
            CAPLog.print("[LocalServer] native route registration failed: \(error)")
        }
        do {
            try NativeWsRoutes.register(wsRoutes)
        } catch {
            CAPLog.print("[LocalServer] native WebSocket route registration failed: \(error)")
        }
    }

    // ================================================================ 静态文件服务

    @objc func startStaticServer(_ call: CAPPluginCall) {
        DispatchQueue.main.async { [weak self] in
            guard let self = self else { return }
            do {
                if let server = self.staticServer, server.isRunning {
                    call.resolve(self.staticServerInfo())
                    return
                }
                var options = StaticFileServer.Options()
                options.host = try self.readHost(call)
                options.port = try self.readPort(call)
                options.maxConnections = self.clamp(call.getInt("maxConnections", Self.defaultMaxConnections), 1, 64)
                if let indexFiles = self.readStringArray(call, "indexFiles") {
                    options.indexFiles = indexFiles
                }
                options.directoryListing = call.getBool("directoryListing", false)
                options.spaFallback = call.getBool("spaFallback", false)
                options.enableRange = call.getBool("enableRange", true)
                options.showHidden = call.getBool("showHidden", false)
                options.cacheControl = self.nonEmpty(call.getString("cacheControl", "no-store"), "no-store")
                if options.cacheControl.contains("\r") || options.cacheControl.contains("\n") {
                    throw LocalServerError(code: "E_INVALID_HEADER", message: "cacheControl must not contain CR/LF")
                }
                options.headers = try self.readHeaders(call.getObject("headers"))
                options.accessControl = try self.readAccessControl(call.getObject("accessControl"))

                let root = try self.resolveRootDir(call.getString("rootDir"))
                let server = StaticFileServer(root: root, options: options, observer: self)
                _ = try server.start()
                self.staticServer = server
                call.resolve(self.staticServerInfo())
                self.notifyStateChanged()
            } catch {
                self.staticServer?.stop()
                self.staticServer = nil
                self.reject(call, "startStaticServer", error)
            }
        }
    }

    @objc func stopStaticServer(_ call: CAPPluginCall) {
        DispatchQueue.main.async { [weak self] in
            guard let self = self else { return }
            self.staticServer?.stop()
            call.resolve(self.staticServerInfo())
            self.notifyStateChanged()
        }
    }

    @objc func getStaticServerInfo(_ call: CAPPluginCall) {
        DispatchQueue.main.async { [weak self] in
            guard let self = self else { return }
            call.resolve(self.staticServerInfo())
        }
    }

    // ================================================================ API 服务

    @objc func startApiServer(_ call: CAPPluginCall) {
        DispatchQueue.main.async { [weak self] in
            guard let self = self else { return }
            var addedRoutes: [String] = []
            do {
                if let server = self.apiServer, server.isRunning {
                    call.resolve(self.apiServerInfo())
                    return
                }
                let host = try self.readHost(call)
                let port = try self.readPort(call)
                let maxConnections = self.clamp(call.getInt("maxConnections", Self.defaultMaxConnections), 1, 64)
                // JS 可能传非法数字（NaN / Infinity / 1e300）：Int64(Double) 在越界时会 crash，先夹紧
                let maxBodyBytes = self.safeBodyBytes(call.getDouble("maxBodyBytes", Double(Self.defaultMaxBodyBytes)))
                var jsTimeoutMs = Int64(call.getInt("jsTimeoutMs", Int(Self.defaultJsTimeoutMs)))
                if jsTimeoutMs < 1000 {
                    jsTimeoutMs = 1000
                }
                let accessControl = try self.readAccessControl(call.getObject("accessControl"))
                let headers = try self.readHeaders(call.getObject("headers"))

                if let routeArray = call.getArray("routes") {
                    for (index, raw) in routeArray.enumerated() {
                        guard let item = raw as? [String: Any] else {
                            throw LocalServerError(code: "INVALID_ROUTE", message: "routes[\(index)] must be an object")
                        }
                        let route = try self.routes.addJs(
                            id: item["id"] as? String,
                            method: (item["method"] as? String) ?? "GET",
                            path: (item["path"] as? String) ?? "",
                            enabled: (item["enabled"] as? Bool) ?? true,
                            detail: (item["description"] as? String) ?? ""
                        )
                        addedRoutes.append(route.id)
                    }
                }

                if let disabledRoutes = call.getArray("disabledRoutes") {
                    for raw in disabledRoutes {
                        guard let routeId = raw as? String, !routeId.isEmpty else { continue }
                        guard let route = self.routes.byId(routeId) else {
                            throw LocalServerError(code: "E_NOT_FOUND", message: "disabledRoutes -> \(routeId)")
                        }
                        route.enabled = false
                    }
                }

                let server = ApiServer(
                    host: host,
                    port: port,
                    maxConnections: maxConnections,
                    maxBodyBytes: maxBodyBytes,
                    jsTimeoutMs: jsTimeoutMs,
                    accessControl: accessControl,
                    extraHeaders: headers,
                    registry: self.routes,
                    broker: self.broker,
                    bridge: self,
                    observer: self
                )
                _ = try server.start()
                self.apiServer = server
                call.resolve(self.apiServerInfo())
                self.notifyStateChanged()
            } catch {
                for routeId in addedRoutes {
                    try? self.routes.removeJs(routeId)
                }
                self.apiServer?.stop()
                self.apiServer = nil
                self.reject(call, "startApiServer", error)
            }
        }
    }

    @objc func stopApiServer(_ call: CAPPluginCall) {
        DispatchQueue.main.async { [weak self] in
            guard let self = self else { return }
            self.apiServer?.stop()
            call.resolve(self.apiServerInfo())
            self.notifyStateChanged()
        }
    }

    @objc func getApiServerInfo(_ call: CAPPluginCall) {
        DispatchQueue.main.async { [weak self] in
            guard let self = self else { return }
            call.resolve(self.apiServerInfo())
        }
    }

    // ================================================================ 路由管理

    @objc func listRoutes(_ call: CAPPluginCall) {
        let snapshot = routes.snapshot()
        var items: [[String: Any]] = []
        var enabled = 0
        var nativeCount = 0
        for route in snapshot {
            items.append(routeInfo(route))
            if route.enabled {
                enabled += 1
            }
            if route.source == "native" {
                nativeCount += 1
            }
        }
        let summary: [String: Any] = [
            "total": snapshot.count,
            "enabled": enabled,
            "native": nativeCount,
            "js": snapshot.count - nativeCount
        ]
        call.resolve([
            "routes": items,
            "summary": summary
        ])
    }

    @objc func setRouteEnabled(_ call: CAPPluginCall) {
        guard let routeId = call.getString("routeId"), !routeId.isEmpty else {
            call.reject("routeId is required", "E_INVALID_ROUTE_ID")
            return
        }
        guard let route = routes.byId(routeId) else {
            call.reject("route not found: \(routeId)", "E_NOT_FOUND")
            return
        }
        route.enabled = call.getBool("enabled", true)
        call.resolve(routeInfo(route))
        notifyStateChanged()
    }

    @objc func addRoute(_ call: CAPPluginCall) {
        guard let server = apiServer, server.isRunning else {
            call.reject("API server is not running; call startApiServer() first", "E_SERVER_NOT_RUNNING")
            return
        }
        do {
            let route = try routes.addJs(
                id: call.getString("id"),
                method: call.getString("method", "GET"),
                path: call.getString("path") ?? "",
                enabled: call.getBool("enabled", true),
                detail: call.getString("description") ?? ""
            )
            call.resolve(routeInfo(route))
            notifyStateChanged()
        } catch {
            reject(call, "addRoute", error)
        }
    }

    @objc func removeRoute(_ call: CAPPluginCall) {
        guard let routeId = call.getString("routeId"), !routeId.isEmpty else {
            call.reject("routeId is required", "E_INVALID_ROUTE_ID")
            return
        }
        guard let route = routes.byId(routeId) else {
            call.resolve(["removed": false, "reason": "NOT_FOUND"])
            return
        }
        guard route.source == "js" else {
            call.resolve(["removed": false, "reason": "NATIVE_ROUTE"])
            return
        }
        guard let server = apiServer, server.isRunning else {
            call.resolve(["removed": false, "reason": "SERVER_NOT_RUNNING"])
            return
        }
        do {
            try routes.removeJs(routeId)
            call.resolve(["removed": true])
            notifyStateChanged()
        } catch {
            reject(call, "removeRoute", error)
        }
    }

    // ================================================================ JS 回应

    @objc func respondToRequest(_ call: CAPPluginCall) {
        guard let requestId = call.getString("requestId"), !requestId.isEmpty else {
            call.reject("requestId is required", "E_INVALID_REQUEST_ID")
            return
        }
        let status = call.getInt("status", 200)
        guard status >= 100 && status <= 599 else {
            resolveRespond(call, false, "INVALID_STATUS")
            return
        }

        var headers: [String: String] = [:]
        if let object = call.getObject("headers") {
            for (name, rawValue) in object {
                guard let value = headerValueString(rawValue), validateHeader(name, value) == nil else {
                    resolveRespond(call, false, "INVALID_HEADER")
                    return
                }
                headers[name] = value
            }
        }
        if let contentType = call.getString("contentType"), !contentType.isEmpty,
           !headers.keys.contains(where: { $0.lowercased() == "content-type" }) {
            guard validateHeader("Content-Type", contentType) == nil else {
                resolveRespond(call, false, "INVALID_HEADER")
                return
            }
            headers["Content-Type"] = contentType
        }

        let rawBase64 = call.getString("bodyBase64") ?? ""
        let cleaned = rawBase64.filter { !$0.isWhitespace }
        var body = Data()
        if !cleaned.isEmpty {
            guard let decoded = Data(base64Encoded: cleaned) else {
                resolveRespond(call, false, "INVALID_BASE64")
                return
            }
            body = decoded
        }

        let failure = broker.complete(requestId, JsRequestBroker.JsResponse.ok(status: status, headers: headers, body: body))
        resolveRespond(call, failure == nil, failure)
    }

    // ================================================================ WebSocket 服务

    @objc func startWebSocketServer(_ call: CAPPluginCall) {
        DispatchQueue.main.async { [weak self] in
            guard let self = self else { return }
            var addedRoutes: [String] = []
            do {
                if let server = self.webSocketServer, server.isRunning {
                    call.resolve(self.webSocketServerInfo())
                    return
                }
                let host = try self.readHost(call)
                let port = try self.readPort(call)
                let maxConnections = self.clamp(call.getInt("maxConnections", Self.defaultMaxConnections), 1, 64)
                let maxMessageBytes = self.safeBodyBytes(call.getDouble("maxMessageBytes", Double(WebSocketServer.defaultMaxMessageBytes)))
                let accessControl = try self.readAccessControl(call.getObject("accessControl"))

                if let routeArray = call.getArray("routes") {
                    for (index, raw) in routeArray.enumerated() {
                        guard let item = raw as? [String: Any] else {
                            throw LocalServerError(code: "INVALID_ROUTE", message: "routes[\(index)] must be an object")
                        }
                        let route = try self.wsRoutes.addJs(
                            id: item["id"] as? String,
                            path: (item["path"] as? String) ?? "",
                            enabled: (item["enabled"] as? Bool) ?? true,
                            detail: (item["description"] as? String) ?? ""
                        )
                        addedRoutes.append(route.id)
                    }
                }
                if let disabledRoutes = call.getArray("disabledRoutes") {
                    for raw in disabledRoutes {
                        guard let routeId = raw as? String, !routeId.isEmpty else { continue }
                        guard let route = self.wsRoutes.byId(routeId) else {
                            throw LocalServerError(code: "E_NOT_FOUND", message: "disabledRoutes -> \(routeId)")
                        }
                        route.enabled = false
                    }
                }

                let server = WebSocketServer(
                    host: host,
                    port: port,
                    maxConnections: maxConnections,
                    maxMessageBytes: maxMessageBytes,
                    accessControl: accessControl,
                    registry: self.wsRoutes,
                    bridge: self,
                    observer: self
                )
                _ = try server.start()
                self.webSocketServer = server
                call.resolve(self.webSocketServerInfo())
                self.notifyStateChanged()
            } catch {
                self.wsRoutes.rollbackJs(addedRoutes)
                self.webSocketServer?.stop()
                self.webSocketServer = nil
                self.reject(call, "startWebSocketServer", error)
            }
        }
    }

    @objc func stopWebSocketServer(_ call: CAPPluginCall) {
        DispatchQueue.main.async { [weak self] in
            guard let self = self else { return }
            self.webSocketServer?.stop()
            self.wsRoutes.removeAllJs()
            call.resolve(self.webSocketServerInfo())
            self.notifyStateChanged()
        }
    }

    @objc func getWebSocketServerInfo(_ call: CAPPluginCall) {
        DispatchQueue.main.async { [weak self] in
            guard let self = self else { return }
            call.resolve(self.webSocketServerInfo())
        }
    }

    // ---------------------------------------------------------------- WebSocket 路由

    @objc func listWsRoutes(_ call: CAPPluginCall) {
        let snapshot = wsRoutes.snapshot()
        var items: [[String: Any]] = []
        var enabled = 0
        var nativeCount = 0
        var jsCount = 0
        for route in snapshot {
            items.append(wsRouteInfo(route))
            if route.enabled {
                enabled += 1
            }
            if route.source == "native" {
                nativeCount += 1
            } else {
                jsCount += 1
            }
        }
        let summary: [String: Any] = [
            "total": snapshot.count,
            "enabled": enabled,
            "native": nativeCount,
            "js": jsCount
        ]
        call.resolve([
            "routes": items,
            "summary": summary
        ])
    }

    @objc func setWsRouteEnabled(_ call: CAPPluginCall) {
        guard let routeId = call.getString("routeId"), !routeId.isEmpty else {
            call.reject("routeId is required", "E_INVALID_ROUTE_ID")
            return
        }
        guard let route = wsRoutes.byId(routeId) else {
            call.reject("route not found: \(routeId)", "E_NOT_FOUND")
            return
        }
        route.enabled = call.getBool("enabled", true)
        call.resolve(wsRouteInfo(route))
        notifyStateChanged()
    }

    @objc func addWsRoute(_ call: CAPPluginCall) {
        guard let server = webSocketServer, server.isRunning else {
            call.reject("WebSocket server is not running; call startWebSocketServer() first", "E_SERVER_NOT_RUNNING")
            return
        }
        do {
            let route = try wsRoutes.addJs(
                id: call.getString("id"),
                path: call.getString("path") ?? "",
                enabled: call.getBool("enabled", true),
                detail: call.getString("description") ?? ""
            )
            call.resolve(wsRouteInfo(route))
            notifyStateChanged()
        } catch {
            reject(call, "addWsRoute", error)
        }
    }

    @objc func removeWsRoute(_ call: CAPPluginCall) {
        guard let routeId = call.getString("routeId"), !routeId.isEmpty else {
            call.reject("routeId is required", "E_INVALID_ROUTE_ID")
            return
        }
        guard let route = wsRoutes.byId(routeId) else {
            call.resolve(["removed": false, "reason": "NOT_FOUND"])
            return
        }
        guard route.source == "js" else {
            call.resolve(["removed": false, "reason": "NATIVE_ROUTE"])
            return
        }
        guard let server = webSocketServer, server.isRunning else {
            call.resolve(["removed": false, "reason": "SERVER_NOT_RUNNING"])
            return
        }
        do {
            try wsRoutes.removeJs(routeId)
            call.resolve(["removed": true])
            notifyStateChanged()
        } catch {
            reject(call, "removeWsRoute", error)
        }
    }

    // ---------------------------------------------------------------- WebSocket 发送 / 关闭

    @objc func wsSend(_ call: CAPPluginCall) {
        guard let connectionId = call.getString("connectionId"), !connectionId.isEmpty else {
            call.reject("connectionId is required", "E_INVALID_CONNECTION_ID")
            return
        }
        let text = call.getString("text")
        let bodyBase64 = call.getString("bodyBase64")
        if (text == nil) == (bodyBase64 == nil) {
            resolveWsSend(call, false, "INVALID_MESSAGE")
            return
        }
        var body = Data()
        if text == nil, let bodyBase64 = bodyBase64 {
            let cleaned = bodyBase64.filter { !$0.isWhitespace }
            guard let decoded = Data(base64Encoded: cleaned) else {
                resolveWsSend(call, false, "INVALID_BASE64")
                return
            }
            body = decoded
        }
        guard let server = webSocketServer, let connection = server.connection(withId: connectionId) else {
            resolveWsSend(call, false, "UNKNOWN_CONNECTION")
            return
        }
        if !connection.isOpen {
            resolveWsSend(call, false, "CONNECTION_CLOSED")
            return
        }
        if let text = text {
            if Int64(text.utf8.count) > server.effectiveMaxMessageBytes {
                resolveWsSend(call, false, "MESSAGE_TOO_LARGE")
                return
            }
            let ok = connection.sendText(text)
            resolveWsSend(call, ok, ok ? nil : (connection.isOpen ? "SEND_FAILED" : "CONNECTION_CLOSED"))
        } else {
            if Int64(body.count) > server.effectiveMaxMessageBytes {
                resolveWsSend(call, false, "MESSAGE_TOO_LARGE")
                return
            }
            let ok = connection.sendBinary(body)
            resolveWsSend(call, ok, ok ? nil : (connection.isOpen ? "SEND_FAILED" : "CONNECTION_CLOSED"))
        }
    }

    @objc func wsCloseConnection(_ call: CAPPluginCall) {
        guard let connectionId = call.getString("connectionId"), !connectionId.isEmpty else {
            call.reject("connectionId is required", "E_INVALID_CONNECTION_ID")
            return
        }
        let code = call.getInt("code", 1000)
        guard WsConnection.isValidCloseCode(code) else {
            resolveWsSend(call, false, "INVALID_CODE")
            return
        }
        let reason = call.getString("reason") ?? ""
        guard reason.utf8.count <= 123 else {
            resolveWsSend(call, false, "INVALID_REASON")
            return
        }
        guard let server = webSocketServer, let connection = server.connection(withId: connectionId) else {
            resolveWsSend(call, false, "UNKNOWN_CONNECTION")
            return
        }
        if !connection.isOpen {
            resolveWsSend(call, false, "CONNECTION_CLOSED")
            return
        }
        connection.close(code: code, reason: reason)
        resolveWsSend(call, true, nil)
    }

    private func resolveWsSend(_ call: CAPPluginCall, _ ok: Bool, _ reason: String?) {
        var result: [String: Any] = ["ok": ok]
        if !ok, let reason = reason {
            result["reason"] = reason
        }
        call.resolve(result)
    }

    // ================================================================ ApiServer.JsBridge

    /// 内部可见即可：`ApiServer.JsBridge` 是 internal 协议（插件模板不对外暴露服务内核类型）。
    var hasJsHandler: Bool {
        return hasListeners(Self.eventRequest)
    }

    func deliver(_ payload: [String: Any]) {        DispatchQueue.main.async { [weak self] in
            self?.notifyListeners(Self.eventRequest, data: payload)
        }
    }

    // ================================================================ WebSocketServer.JsBridge / Observer

    func hasHandler() -> Bool {
        return hasListeners(Self.eventWsConnection)
    }

    func onOpen(_ connection: WsConnection) {
        guard let request = connection.request else { return }
        let payload: [String: Any] = [
            "connectionId": connection.id,
            "routeId": request.routeId,
            "routePath": request.routePath,
            "path": request.path,
            "url": request.target,
            "query": request.query,
            "headers": request.headers,
            "params": request.params,
            "remoteAddress": request.remoteAddress,
            "connectedAt": request.connectedAt
        ]
        deliverWsEvent(Self.eventWsConnection, payload)
    }

    func onMessage(_ connection: WsConnection, _ message: WsMessage) {
        let payload: [String: Any] = [
            "connectionId": connection.id,
            "routeId": connection.request?.routeId ?? "",
            "isBinary": message.isBinary,
            "text": message.text ?? "",
            "bodyBase64": message.body.base64EncodedString(),
            "bodyBytes": message.bytes,
            "receivedAt": message.receivedAt
        ]
        deliverWsEvent(Self.eventWsMessage, payload)
    }

    func onClose(_ connection: WsConnection) {
        let payload: [String: Any] = [
            "connectionId": connection.id,
            "routeId": connection.request?.routeId ?? "",
            "code": connection.closeCode,
            "reason": connection.closeReason,
            "closedAt": HttpUtil.nowMillis()
        ]
        deliverWsEvent(Self.eventWsClose, payload)
    }

    func onWsError(_ message: String, _ error: Error?) {
        CAPLog.print("[LocalServer] websocket \(message): \(error.map { String(describing: $0) } ?? "unknown")")
    }

    private func deliverWsEvent(_ event: String, _ payload: [String: Any]) {
        DispatchQueue.main.async { [weak self] in
            self?.notifyListeners(event, data: payload)
        }
    }

    // ================================================================ 观测

    func onRequestLog(_ entry: ServerLog) {
        guard hasListeners(Self.eventLog) else {
            return
        }
        let payload: [String: Any] = [
            "server": entry.server,
            "method": entry.method,
            "path": entry.path,
            "status": entry.status,
            "bytes": entry.bytes,
            "durationMs": entry.durationMs,
            "routeId": entry.routeId,
            "forwardedToJs": entry.forwardedToJs,
            "remoteAddress": entry.remoteAddress,
            "timestamp": entry.timestamp
        ]
        DispatchQueue.main.async { [weak self] in
            self?.notifyListeners(Self.eventLog, data: payload)
        }
    }

    func onError(_ server: String, _ message: String, _ error: Error?) {
        CAPLog.print("[LocalServer] \(server): \(message) -> \(error.map { String(describing: $0) } ?? "unknown")")
    }

    // ================================================================ 状态快照

    private func staticServerInfo() -> [String: Any] {
        let running = staticServer?.isRunning ?? false
        let options = staticServer?.currentOptions
        let port = Int(staticServer?.port ?? 0)
        return [
            "running": running,
            "port": running ? port : 0,
            "baseUrl": running ? baseUrl(host: options?.host ?? Self.defaultHost, port: port) : "",
            "host": options?.host ?? "",
            "rootPath": staticServer?.rootPath ?? "",
            "indexFiles": options?.indexFiles ?? [],
            "directoryListing": options?.directoryListing ?? false,
            "spaFallback": options?.spaFallback ?? false,
            "enableRange": options?.enableRange ?? true,
            "showHidden": options?.showHidden ?? false,
            "cacheControl": options?.cacheControl ?? "no-store",
            "maxConnections": options?.maxConnections ?? Self.defaultMaxConnections,
            "accessControl": accessControlInfo(options?.accessControl),
            "requests": staticServer?.requests ?? 0,
            "bytesServed": staticServer?.bytesServed ?? 0,
            "startedAt": running ? (staticServer?.startedAt ?? 0) : 0
        ]
    }

    private func apiServerInfo() -> [String: Any] {
        let running = apiServer?.isRunning ?? false
        let host = apiServer?.host ?? ""
        let port = Int(apiServer?.boundPort ?? 0)
        return [
            "running": running,
            "port": running ? port : 0,
            "baseUrl": running ? baseUrl(host: host, port: port) : "",
            "host": host,
            "routeCount": routes.count,
            "enabledRouteCount": routes.enabledCount,
            "nativeRouteCount": routes.nativeCount,
            "jsRouteCount": routes.jsCount,
            "requests": apiServer?.requests ?? 0,
            "pendingJsRequests": apiServer?.pendingJsRequests ?? 0,
            "maxBodyBytes": apiServer?.maxBodyBytes ?? Self.defaultMaxBodyBytes,
            "maxConnections": apiServer?.maxConnections ?? Self.defaultMaxConnections,
            "jsTimeoutMs": apiServer?.jsTimeoutMs ?? Self.defaultJsTimeoutMs,
            "accessControl": accessControlInfo(apiServer?.accessControl),
            "startedAt": running ? (apiServer?.startedAt ?? 0) : 0
        ]
    }

    private func webSocketServerInfo() -> [String: Any] {
        let running = webSocketServer?.isRunning ?? false
        let host = webSocketServer?.host ?? ""
        let port = Int(webSocketServer?.port ?? 0)
        return [
            "running": running,
            "port": running ? port : 0,
            "baseUrl": running ? wsBaseUrl(host: host, port: port) : "",
            "host": host,
            "routeCount": wsRoutes.count,
            "enabledRouteCount": wsRoutes.enabledCount,
            "nativeRouteCount": wsRoutes.nativeCount,
            "jsRouteCount": wsRoutes.jsCount,
            "connections": webSocketServer?.totalConnections ?? 0,
            "activeConnections": webSocketServer?.activeConnections ?? 0,
            "messagesReceived": webSocketServer?.receivedMessages ?? 0,
            "messagesSent": webSocketServer?.sentMessages ?? 0,
            "maxMessageBytes": webSocketServer?.maxMessageBytes ?? WebSocketServer.defaultMaxMessageBytes,
            "maxConnections": webSocketServer?.maxConnections ?? Self.defaultMaxConnections,
            "accessControl": accessControlInfo(webSocketServer?.accessControl),
            "startedAt": running ? (webSocketServer?.startedAt ?? 0) : 0
        ]
    }

    private func wsRouteInfo(_ route: WsRoute) -> [String: Any] {
        return [
            "id": route.id,
            "path": route.path,
            "source": route.source,
            "enabled": route.enabled,
            "description": route.detail,
            "createdAt": route.createdAt,
            "connections": route.connections,
            "activeConnections": route.activeConnections,
            "messagesReceived": route.messagesReceived,
            "failures": route.failures,
            "lastConnectionAt": route.lastConnectionAt
        ]
    }

    private func wsBaseUrl(host: String, port: Int) -> String {
        let http = baseUrl(host: host, port: port)
        return "ws" + String(http.dropFirst(4))
    }

    private func accessControlInfo(_ control: AccessControl?) -> [String: Any] {
        let resolved = control ?? AccessControl.allowAll()
        return [
            "allowedOrigins": resolved.allowedOrigins,
            "requireToken": resolved.requireToken,
            "tokenCount": resolved.tokens.count,
            "tokenHeader": resolved.tokenHeader,
            "tokenQueryParam": resolved.tokenQueryParam,
            "allowMissingOrigin": resolved.allowMissingOrigin
        ]
    }

    private func routeInfo(_ route: Route) -> [String: Any] {
        return [
            "id": route.id,
            "method": route.method,
            "path": route.path,
            "source": route.source,
            "enabled": route.enabled,
            "description": route.detail,
            "createdAt": route.createdAt,
            "requests": route.requests,
            "failures": route.failures,
            "lastRequestAt": route.lastRequestAt
        ]
    }

    private func notifyStateChanged() {
        DispatchQueue.main.async { [weak self] in
            guard let self = self else { return }
            var state: [String: Any] = [:]
            if self.staticServer?.isRunning == true {
                state["staticServer"] = self.staticServerInfo()
            } else {
                state["staticServer"] = NSNull()
            }
            if self.apiServer?.isRunning == true {
                state["apiServer"] = self.apiServerInfo()
            } else {
                state["apiServer"] = NSNull()
            }
            if self.webSocketServer?.isRunning == true {
                state["webSocketServer"] = self.webSocketServerInfo()
            } else {
                state["webSocketServer"] = NSNull()
            }
            self.notifyListeners(Self.eventState, data: state)
        }
    }

    // ================================================================ 参数解析

    private struct LocalServerError: Error, LocalizedError {
        let code: String
        let message: String
        var errorDescription: String? {
            return message
        }
    }

    private func readHost(_ call: CAPPluginCall) throws -> String {
        let host = nonEmpty(call.getString("host", Self.defaultHost), Self.defaultHost)
        let allowed = ["127.0.0.1", "::1", "localhost", "0.0.0.0"]
        guard allowed.contains(host) else {
            throw LocalServerError(
                code: "E_INVALID_HOST",
                message: "host must be 127.0.0.1, ::1, localhost or 0.0.0.0 (got \(host))"
            )
        }
        return host
    }

    private func readPort(_ call: CAPPluginCall) throws -> UInt16 {
        let port = call.getInt("port", 0)
        guard port >= 0 && port <= 65535 else {
            throw LocalServerError(code: "E_INVALID_PORT", message: "port must be 0..65535 (got \(port))")
        }
        return UInt16(port)
    }

    /// 把 JS 给的 `maxBodyBytes`（Double）安全转成 Int64：负数 → 0（不限制），
    /// NaN / Infinity / 越界 → 回默认值，绝不 crash。
    private func safeBodyBytes(_ raw: Double) -> Int64 {
        if !raw.isFinite {
            return Self.defaultMaxBodyBytes
        }
        if raw < 0 {
            return 0
        }
        if raw >= Double(Int64.max / 2) {
            return Int64.max / 2
        }
        return Int64(raw)
    }

    private func readStringArray(_ call: CAPPluginCall, _ key: String) -> [String]? {
        guard let raw = call.getArray(key) else {
            return nil
        }
        let values = raw.compactMap { $0 as? String }
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
        return values.isEmpty ? nil : values
    }

    private func readHeaders(_ object: [String: Any]?) throws -> [String: String] {
        var headers: [String: String] = [:]
        guard let object = object else {
            return headers
        }
        for (name, rawValue) in object {
            guard let value = headerValueString(rawValue), validateHeader(name, value) == nil else {
                throw LocalServerError(code: "E_INVALID_HEADER", message: "invalid header: \(name)")
            }
            headers[name] = value
        }
        return headers
    }

    private func readAccessControl(_ object: [String: Any]?) throws -> AccessControl {
        guard let object = object else {
            return AccessControl.allowAll()
        }
        let origins = (object["allowedOrigins"] as? [Any])?.compactMap { $0 as? String }
        let tokens = (object["tokens"] as? [Any])?.compactMap { $0 as? String }
        let requireToken = (object["requireToken"] as? Bool) ?? false
        let tokenHeader = object["tokenHeader"] as? String
        let tokenQueryParam = object["tokenQueryParam"] as? String
        let allowMissingOrigin = (object["allowMissingOrigin"] as? Bool) ?? true
        return try AccessControl.create(
            allowedOrigins: origins,
            requireToken: requireToken,
            tokens: tokens,
            tokenHeader: tokenHeader,
            tokenQueryParam: tokenQueryParam,
            allowMissingOrigin: allowMissingOrigin
        )
    }

    private func resolveRootDir(_ option: String?) throws -> URL {
        guard var raw = option?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else {
            throw LocalServerError(code: "E_INVALID_ROOT", message: "rootDir is required (absolute path on this device)")
        }
        if raw.hasPrefix("file://") {
            raw = String(raw.dropFirst("file://".count))
        }
        guard raw.hasPrefix("/") else {
            throw LocalServerError(code: "E_INVALID_ROOT", message: "rootDir must be an absolute path (got \(raw))")
        }
        let url = URL(fileURLWithPath: raw).standardizedFileURL
        var isDirectory: ObjCBool = false
        guard FileManager.default.fileExists(atPath: url.path, isDirectory: &isDirectory) else {
            throw LocalServerError(code: "E_INVALID_ROOT", message: "directory does not exist: \(raw)")
        }
        guard isDirectory.boolValue else {
            throw LocalServerError(code: "E_INVALID_ROOT", message: "not a directory: \(raw)")
        }
        guard FileManager.default.isReadableFile(atPath: url.path) else {
            throw LocalServerError(code: "E_INVALID_ROOT", message: "directory is not readable: \(raw)")
        }
        return url
    }

    // ================================================================ 工具

    private func baseUrl(host: String, port: Int) -> String {
        var hostPart = host.isEmpty ? Self.defaultHost : host
        if hostPart == "0.0.0.0" {
            hostPart = "127.0.0.1"
        } else if hostPart == "::1" {
            hostPart = "[::1]"
        }
        return "http://\(hostPart):\(port)"
    }

    private func resolveRespond(_ call: CAPPluginCall, _ ok: Bool, _ reason: String?) {
        var result: [String: Any] = ["ok": ok]
        if !ok, let reason = reason {
            result["reason"] = reason
        }
        call.resolve(result)
    }

    /// 把 JS 的响应头/配置头值转成字符串。
    ///
    /// 与 Android 的 `JSONObject.optString` 行为对齐：字符串原样；数字/布尔也接受
    /// （`true` → `"true"`、`5` → `"5"`、`5.0` → `"5.0"`），其它类型视为非法。
    private func headerValueString(_ raw: Any) -> String? {
        if let text = raw as? String {
            return text
        }
        if let number = raw as? NSNumber {
            if CFGetTypeID(number) == CFBooleanGetTypeID() {
                return number.boolValue ? "true" : "false"
            }
            return number.stringValue
        }
        return nil
    }

    private func reject(_ call: CAPPluginCall, _ method: String, _ error: Error) {
        let described = describe(error)
        CAPLog.print("[LocalServer] \(method) failed: \(described.message)")
        call.reject("\(method) failed: \(described.message)", described.code)
    }

    private func describe(_ error: Error) -> (code: String, message: String) {
        if let local = error as? LocalServerError {
            return (local.code, local.message)
        }
        if let routeError = error as? Route.RouteError {
            return (Self.codePrefix(routeError.message), routeError.message)
        }
        if let configError = error as? AccessControl.ConfigError {
            return ("INVALID_ACCESS_CONTROL", configError.message)
        }
        if let serverError = error as? HttpServerCore.ServerError {
            let message = serverError.errorDescription ?? "\(serverError)"
            let lower = message.lowercased()
            if lower.contains("already in use") || lower.contains("48") {
                return ("E_PORT_IN_USE", message)
            }
            return ("E_START_FAILED", message)
        }
        let message = error.localizedDescription
        return ("E_START_FAILED", message)
    }

    private static func codePrefix(_ message: String) -> String {
        guard let colon = message.firstIndex(of: ":") else {
            return "INVALID_ROUTE"
        }
        return String(message[..<colon])
    }

    private func validateHeader(_ name: String, _ value: String) -> String? {
        if name.isEmpty || name.count > 128 {
            return "INVALID_HEADER_NAME"
        }
        for scalar in name.unicodeScalars {
            let code = scalar.value
            let allowed = (code >= 0x41 && code <= 0x5A)
                || (code >= 0x61 && code <= 0x7A)
                || (code >= 0x30 && code <= 0x39)
                || code == 0x2D || code == 0x5F
            if !allowed {
                return "INVALID_HEADER_NAME"
            }
        }
        if value.count > 8192 || value.contains("\r") || value.contains("\n") || value.contains("\0") {
            return "INVALID_HEADER_VALUE"
        }
        return nil
    }

    private func nonEmpty(_ value: String?, _ fallback: String) -> String {
        guard let trimmed = value?.trimmingCharacters(in: .whitespacesAndNewlines), !trimmed.isEmpty else {
            return fallback
        }
        return trimmed
    }

    private func clamp(_ value: Int, _ lower: Int, _ upper: Int) -> Int {
        return max(lower, min(upper, value))
    }
}
