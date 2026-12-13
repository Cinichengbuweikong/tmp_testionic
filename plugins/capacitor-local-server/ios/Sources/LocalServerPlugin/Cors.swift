import Foundation

/// CORS 响应头（两个服务共用，避免两端漂移）。
enum Cors {

    /// 没带 `Access-Control-Request-Headers` 时的默认允许列表。
    private static let defaultAllowHeaders = "Authorization, Content-Type, Range, X-Requested-With"

    /// 按访问控制回显 CORS 头（`allowedOrigins` 为空时回显任何来源）。
    ///
    /// - Parameters:
    ///   - allowMethods: 该服务支持的方法列表
    ///   - requestedHeaders: 浏览器预检带来的 `Access-Control-Request-Headers`（可为 nil）；
    ///     会与默认列表合并 —— 否则浏览器带自定义头（例如 `X-Client-Tag`）的真实请求会被预检挡掉
    static func apply(
        _ response: HttpResponse,
        _ accessControl: AccessControl,
        origin: String?,
        allowMethods: String,
        requestedHeaders: String? = nil
    ) {
        guard let allowed = accessControl.corsOrigin(origin) else {
            return
        }
        response.setHeaderIfAbsent("Access-Control-Allow-Origin", allowed)
        response.setHeaderIfAbsent("Vary", "Origin")
        response.setHeaderIfAbsent("Access-Control-Allow-Methods", allowMethods)
        response.setHeaderIfAbsent("Access-Control-Allow-Headers", mergeHeaders(defaultAllowHeaders, requestedHeaders))
        response.setHeaderIfAbsent("Access-Control-Max-Age", "600")
    }

    /// 合并"默认允许头"和浏览器请求的头（大小写不敏感去重，保留第一次出现的写法）。
    static func mergeHeaders(_ defaults: String, _ requested: String?) -> String {
        var ordered: [(key: String, value: String)] = []
        collect(&ordered, defaults)
        collect(&ordered, requested)
        return ordered.map { $0.value }.joined(separator: ", ")
    }

    private static func collect(_ ordered: inout [(key: String, value: String)], _ raw: String?) {
        guard let raw = raw?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else {
            return
        }
        for item in raw.split(separator: ",") {
            let name = String(item).trimmingCharacters(in: .whitespacesAndNewlines)
            guard !name.isEmpty, isValidHeaderName(name) else {
                continue
            }
            let key = name.lowercased()
            if !ordered.contains(where: { $0.key == key }) {
                ordered.append((key: key, value: name))
            }
        }
    }

    private static func isValidHeaderName(_ name: String) -> Bool {
        for scalar in name.unicodeScalars {
            let value = scalar.value
            let ok = (value >= 0x41 && value <= 0x5A)
                || (value >= 0x61 && value <= 0x7A)
                || (value >= 0x30 && value <= 0x39)
                || value == 0x2D || value == 0x5F
            if !ok {
                return false
            }
        }
        return true
    }
}
