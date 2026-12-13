import Foundation

/// 一条请求日志（插件把它转成 `requestLog` 事件）。
struct ServerLog {
    /// `static` 或 `api`。
    let server: String
    let method: String
    let path: String
    let routeId: String
    let remoteAddress: String
    let status: Int
    let bytes: Int64
    let durationMs: Int64
    let forwardedToJs: Bool
    let timestamp: Int64

    init(
        server: String,
        method: String,
        path: String,
        routeId: String,
        remoteAddress: String,
        status: Int,
        bytes: Int64,
        durationMs: Int64,
        forwardedToJs: Bool
    ) {
        self.server = server
        self.method = method
        self.path = path
        self.routeId = routeId
        self.remoteAddress = remoteAddress
        self.status = status
        self.bytes = bytes
        self.durationMs = durationMs
        self.forwardedToJs = forwardedToJs
        self.timestamp = HttpUtil.nowMillis()
    }
}
