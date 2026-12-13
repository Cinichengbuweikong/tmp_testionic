import Foundation

/// 传给原生路由处理函数的请求（`HttpRequest` + 命中的路由 + 路径参数）。
///
/// 生命周期：由 `ApiServer` 在请求命中路由后创建，只在本次处理函数调用期间有效。
/// 线程：处理函数跑在全局并发队列，可以安全地做阻塞 IO。
///
/// ```swift
/// _ = try registry.addNative(id: "demo", method: "POST", path: "/api/demo/:id", detail: "示例") { req, res in
///     let id = req.params["id"] ?? ""            // 路径参数
///     let q = req.queryValue("q")                // 查询参数
///     let ua = req.header("user-agent")           // 单个请求头（键小写）
///     let all = req.headers                       // 全部请求头（键小写）
///     let text = req.bodyText                     // 请求体（UTF-8 文本）
///     let raw = req.body                          // 请求体（原始 Data）
///     res.setHeader("X-Id", id)                   // 写响应头
///     res.sendJson(Json.object(["ok": true]))
/// }
/// ```
final class ApiRequest {

    /// 底层 `HttpRequest`（需要更细的控制时用；一般用下面的便捷属性即可）。
    let http: HttpRequest
    /// 命中的路由对象（包含 id / method / path / source 等）。
    let route: Route
    /// 路径参数（`:param` 命中的部分；没有则为空字典）。
    let params: [String: String]

    init(http: HttpRequest, route: Route, params: [String: String]) {
        self.http = http
        self.route = route
        self.params = params
    }

    /// HTTP 方法，大写（例如 `GET` / `POST`）。
    var method: String { return http.method }
    /// URL 解码后的请求路径，以 `/` 开头（例如 `/api/users/42`）。
    var path: String { return http.path }
    /// 原始请求目标（含查询串，例如 `/api/users/42?x=1`）。
    var url: String { return http.target }
    /// 对端地址（例如 `127.0.0.1`）。
    var remoteAddress: String { return http.remoteAddress }
    /// 收到请求的时间（epoch ms）。
    var receivedAt: Int64 { return http.receivedAt }
    /// 全部查询参数（已 URL 解码；重复键取第一个）。
    var query: [String: String] { return http.query }
    /// 全部请求头（**键一律小写**；同名头只保留最后一个）。
    var headers: [String: String] { return http.headers }
    /// 请求的 `Content-Type`（没有则为空串）。
    var contentType: String { return http.contentType }
    /// 请求体原始字节（没有请求体时是空 `Data`，不是 nil）。
    var body: Data { return http.body }
    /// 请求体按 UTF-8 解码成文本（二进制请求体不保证可读）。
    var bodyText: String { return http.bodyText }
    /// 请求体的 base64（没有请求体时是空串）。
    var bodyBase64: String { return http.bodyBase64 }
    /// 请求体字节数（= `body.count`）。
    var bodyBytes: Int { return http.body.count }

    /// 读一个查询参数；不存在返回 `nil`。
    func queryValue(_ name: String) -> String? {
        return http.queryValue(name)
    }

    /// 读一个请求头（`name` 大小写不敏感）；不存在返回 `nil`。
    func header(_ name: String) -> String? {
        return http.header(name)
    }

    /// 转成 `requestReceived` 事件载荷（字段含义见 README 的 "事件" 一节）。
    ///
    /// - Parameters:
    ///   - requestId: 本次请求的 id（JS 回应时必须带上）
    ///   - timeoutMs: 等待 JS 回应的超时（毫秒）
    func toJsPayload(requestId: String, timeoutMs: Int64) -> [String: Any] {
        return [
            "requestId": requestId,
            "routeId": route.id,
            "routePath": route.path,
            "method": http.method,
            "path": http.path,
            "url": http.target,
            "query": http.query,
            "headers": http.headers,
            "params": params,
            "bodyBase64": http.bodyBase64,
            "bodyBytes": http.body.count,
            "contentType": http.contentType,
            "remoteAddress": http.remoteAddress,
            "receivedAt": http.receivedAt,
            "timeoutMs": timeoutMs
        ]
    }
}
