import Foundation

/// 一次 WebSocket 握手请求（连接建立后传给原生处理函数 / JS 的 `wsConnection` 事件）。
final class WsRequest {

    let method: String
    let path: String
    /// 握手请求的原始 target（含查询串）。
    let target: String
    let query: [String: String]
    /// 请求头（名字全部小写，同名只保留最后一个）。
    let headers: [String: String]
    let routeId: String
    let routePath: String
    let params: [String: String]
    let remoteAddress: String
    let connectedAt: Int64

    init(
        method: String,
        path: String,
        target: String,
        query: [String: String],
        headers: [String: String],
        routeId: String,
        routePath: String,
        params: [String: String],
        remoteAddress: String,
        connectedAt: Int64
    ) {
        self.method = method
        self.path = path
        self.target = target
        self.query = query
        self.headers = headers
        self.routeId = routeId
        self.routePath = routePath
        self.params = params
        self.remoteAddress = remoteAddress
        self.connectedAt = connectedAt
    }

    /// 大小写不敏感地读一个请求头；不存在返回 `nil`。
    func header(_ name: String) -> String? {
        return headers[name.lowercased()]
    }

    func queryParam(_ name: String) -> String? {
        return query[name]
    }

    func param(_ name: String) -> String? {
        return params[name]
    }

    /// 原始 target（含查询串）。
    func url() -> String {
        return target
    }
}
