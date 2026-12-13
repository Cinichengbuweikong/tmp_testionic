import Foundation

/// 传给原生路由处理函数的请求（`HttpRequest` + 命中的路由 + 路径参数）。
final class ApiRequest {

    let http: HttpRequest
    let route: Route
    let params: [String: String]

    init(http: HttpRequest, route: Route, params: [String: String]) {
        self.http = http
        self.route = route
        self.params = params
    }

    var method: String { return http.method }
    var path: String { return http.path }
    var url: String { return http.target }
    var remoteAddress: String { return http.remoteAddress }
    var receivedAt: Int64 { return http.receivedAt }
    var query: [String: String] { return http.query }
    var headers: [String: String] { return http.headers }
    var contentType: String { return http.contentType }
    var body: Data { return http.body }
    var bodyText: String { return http.bodyText }
    var bodyBase64: String { return http.bodyBase64 }
    var bodyBytes: Int { return http.body.count }

    func queryValue(_ name: String) -> String? {
        return http.queryValue(name)
    }

    func header(_ name: String) -> String? {
        return http.header(name)
    }

    /// 转成 `requestReceived` 事件载荷。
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
