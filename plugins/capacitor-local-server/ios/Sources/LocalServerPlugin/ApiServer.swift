import Capacitor
import Foundation

/// **API 服务**（iOS）。
///
/// 职责：访问控制 → 路由匹配 → 原生处理函数 / 转交 JS → 统一 CORS 与日志。
///
/// 路由处理规则（详见 `RouteRegistry`）：
/// - 命中原生路由：调用它的处理函数，处理函数可以自己响应，也可以 `res.forwardToJs()`；
/// - 命中 JS 路由：总是转交 JS（派发 `requestReceived`，等 `respondToRequest`）；
/// - 路径匹配但方法不匹配 → 405 + `Allow`；
/// - 路径不匹配 → 404；路由被禁用 → 404（`E_ROUTE_DISABLED`）。
final class ApiServer: HttpServerCore.Observer, ApiResponse.Forwarder {

    /// 转交 JS 的能力（插件实现：派发 `requestReceived` 事件）。
    protocol JsBridge: AnyObject {
        var hasJsHandler: Bool { get }
        func deliver(_ payload: [String: Any])
    }

    /// 日志 / 错误回调。
    protocol Observer: AnyObject {
        func onRequestLog(_ entry: ServerLog)
        func onError(_ server: String, _ message: String, _ error: Error?)
    }

    private let registry: RouteRegistry
    private let broker: JsRequestBroker
    private weak var bridge: JsBridge?
    let accessControl: AccessControl
    let jsTimeoutMs: Int64
    let maxBodyBytes: Int64
    let host: String
    let maxConnections: Int
    private let requestedPort: UInt16
    private let extraHeaders: [String: String]
    private weak var observer: Observer?
    private var core: HttpServerCore?

    private(set) var startedAt: Int64 = 0

    init(
        host: String,
        port: UInt16,
        maxConnections: Int,
        maxBodyBytes: Int64,
        jsTimeoutMs: Int64,
        accessControl: AccessControl,
        extraHeaders: [String: String],
        registry: RouteRegistry,
        broker: JsRequestBroker,
        bridge: JsBridge?,
        observer: Observer?
    ) {
        self.host = host
        self.maxConnections = max(1, maxConnections)
        self.maxBodyBytes = maxBodyBytes
        self.jsTimeoutMs = jsTimeoutMs <= 0 ? 30_000 : jsTimeoutMs
        self.requestedPort = port
        self.accessControl = accessControl
        self.extraHeaders = extraHeaders
        self.registry = registry
        self.broker = broker
        self.bridge = bridge
        self.observer = observer
    }

    // MARK: - 生命周期

    func start() throws -> UInt16 {
        if let existing = core, existing.isRunning {
            return existing.port
        }
        let newCore = HttpServerCore(
            name: "local-server-api",
            host: host,
            port: requestedPort,
            maxConnections: maxConnections,
            maxBodyBytes: maxBodyBytes,
            handler: { [weak self] request, response in
                self?.handle(request, response)
            },
            observer: self
        )
        self.core = newCore
        let bound = try newCore.start()
        startedAt = HttpUtil.nowMillis()
        CAPLog.print("[LocalServer] api server started on \(host):\(bound) routes=\(registry.count)")
        return bound
    }

    func stop() {
        broker.failAll("SERVER_STOPPED")
        core?.stop()
        core = nil
        registry.removeAllJs()
        startedAt = 0
    }

    var isRunning: Bool {
        return core?.isRunning ?? false
    }

    var boundPort: UInt16 {
        return core?.port ?? 0
    }

    var requests: Int64 {
        return core?.totalRequests ?? 0
    }

    var activeConnections: Int {
        return core?.activeConnections ?? 0
    }

    var pendingJsRequests: Int {
        return broker.pendingCount
    }

    // MARK: - 请求处理

    private func handle(_ request: HttpRequest, _ response: HttpResponse) {
        handleInternal(request, response)
        Cors.apply(
            response,
            accessControl,
            origin: request.header("origin"),
            allowMethods: "GET, POST, PUT, PATCH, DELETE, HEAD, OPTIONS",
            requestedHeaders: request.header("access-control-request-headers")
        )
        for (name, value) in extraHeaders {
            response.setHeaderIfAbsent(name, value)
        }
    }

    private func handleInternal(_ request: HttpRequest, _ response: HttpResponse) {
        let origin = request.header("origin")

        // CORS 预检：浏览器预检不会带 Authorization，必须免鉴权
        if request.method == "OPTIONS" {
            if let origin = origin, !accessControl.isOriginAllowed(origin) {
                response.sendError(403, "E_ORIGIN_DENIED", "origin not allowed: \(origin)")
                return
            }
            response.empty(204)
            return
        }

        switch accessControl.check(request) {
        case .originDenied:
            response.sendError(403, "E_ORIGIN_DENIED", "origin not allowed: \(origin ?? "")")
            return
        case .tokenDenied:
            response.setHeader("WWW-Authenticate", "Bearer realm=\"capacitor-local-server\"")
            response.sendError(401, "E_UNAUTHORIZED", "missing or invalid token")
            return
        case .allow:
            break
        }

        let match = registry.match(method: request.method, path: request.path)
        guard let route = match.route else {
            if !match.pathMatched {
                response.sendError(404, "E_NO_ROUTE", "no route for \(request.method) \(request.path)")
                return
            }
            let allow = RouteRegistry.joinAllowed(match.allowedMethods)
            if !allow.isEmpty {
                response.setHeader("Allow", allow)
            }
            response.sendError(405, "E_METHOD_NOT_ALLOWED", "method not allowed for \(request.path)")
            return
        }

        response.logRouteId = route.id
        response.logForwardedToJs = route.isJsOnly

        guard route.enabled else {
            response.sendError(404, "E_ROUTE_DISABLED", "route \"\(route.id)\" is disabled")
            return
        }

        route.recordRequest()

        let apiRequest = ApiRequest(http: request, route: route, params: match.params)
        let apiResponse = ApiResponse(target: response, request: apiRequest, forwarder: self)

        if route.isJsOnly {
            apiResponse.forwardToJs()
        } else if let handler = route.nativeHandler {
            handler(apiRequest, apiResponse)
            if !apiResponse.isSent {
                response.sendError(
                    500,
                    "E_ROUTE_NO_RESPONSE",
                    "route \"\(route.id)\" finished without sending a response"
                )
            }
        } else {
            response.sendError(500, "E_ROUTE_NO_RESPONSE", "route \"\(route.id)\" has no handler")
        }

        if response.status >= 500 {
            route.recordFailure()
        }
    }

    // MARK: - 转交 JS

    func forward(_ request: ApiRequest, _ response: ApiResponse) {
        response.raw.logRouteId = request.route.id
        response.raw.logForwardedToJs = true

        guard let bridge = bridge, bridge.hasJsHandler else {
            response.sendError(
                503,
                "E_NO_JS_LISTENER",
                "no listener for \"requestReceived\"; call LocalServer.addListener('requestReceived', ...) before starting the server"
            )
            return
        }

        let requestId = broker.newRequestId()
        broker.register(requestId)
        bridge.deliver(request.toJsPayload(requestId: requestId, timeoutMs: jsTimeoutMs))

        guard let reply = broker.await(requestId, timeoutMs: jsTimeoutMs) else {
            response.sendError(
                504,
                "E_JS_TIMEOUT",
                "JS handler did not call respondToRequest within \(jsTimeoutMs)ms"
            )
            return
        }
        if let failure = reply.failure {
            let code = failure == "SERVER_STOPPED" ? "E_SERVER_STOPPED" : "E_JS_FORWARD_FAILED"
            response.sendError(503, code, "JS forwarding aborted: \(failure)")
            return
        }

        for (name, value) in reply.headers {
            response.setHeader(name, value)
        }
        response.setStatus(reply.status)
        response.send(reply.body)
    }

    // MARK: - 观测

    func onRequestCompleted(request: HttpRequest?, response: HttpResponse, bytesSent: Int64, durationMs: Int64) {
        observer?.onRequestLog(
            ServerLog(
                server: "api",
                method: request?.method ?? "",
                path: request?.path ?? "",
                routeId: response.logRouteId,
                remoteAddress: request?.remoteAddress ?? "",
                status: response.status,
                bytes: bytesSent,
                durationMs: durationMs,
                forwardedToJs: response.logForwardedToJs
            )
        )
    }

    func onError(_ message: String, _ error: Error?) {
        CAPLog.print("[LocalServer] api \(message): \(error.map { String(describing: $0) } ?? "unknown")")
        observer?.onError("api", message, error)
    }
}
