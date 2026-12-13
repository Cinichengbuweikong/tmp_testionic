import Foundation

/// CORS 响应头（两个服务共用，避免两端漂移）。
enum Cors {

    /// 按访问控制回显 CORS 头（`allowedOrigins` 为空时回显任何来源）。
    ///
    /// - Parameter allowMethods: 该服务支持的方法列表
    static func apply(_ response: HttpResponse, _ accessControl: AccessControl, origin: String?, allowMethods: String) {
        guard let allowed = accessControl.corsOrigin(origin) else {
            return
        }
        response.setHeaderIfAbsent("Access-Control-Allow-Origin", allowed)
        response.setHeaderIfAbsent("Vary", "Origin")
        response.setHeaderIfAbsent("Access-Control-Allow-Methods", allowMethods)
        response.setHeaderIfAbsent("Access-Control-Allow-Headers", "Authorization, Content-Type, Range, X-Requested-With")
        response.setHeaderIfAbsent("Access-Control-Max-Age", "600")
    }
}
