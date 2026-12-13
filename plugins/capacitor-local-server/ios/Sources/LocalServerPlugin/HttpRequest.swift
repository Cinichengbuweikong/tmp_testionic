import Foundation

/// 解析完成的 HTTP 请求（只读）。
struct HttpRequest {

    let method: String
    /// 原始请求目标（含查询串），例如 `/api/x?a=1`。
    let target: String
    /// 解码后的路径（以 `/` 开头）。
    let path: String
    /// 原始查询串（`?` 之后，未解码；没有则为空串）。
    let rawQuery: String
    let query: [String: String]
    /// 请求头（键小写）。
    let headers: [String: String]
    let body: Data
    let remoteAddress: String
    let receivedAt: Int64

    var isHead: Bool {
        return method == "HEAD"
    }

    var contentType: String {
        return header("content-type") ?? ""
    }

    var bodyBytes: Int {
        return body.count
    }

    var bodyText: String {
        return String(decoding: body, as: UTF8.self)
    }

    var bodyBase64: String {
        return body.isEmpty ? "" : body.base64EncodedString()
    }

    func header(_ name: String) -> String? {
        return headers[name.lowercased()]
    }

    func queryValue(_ name: String) -> String? {
        return query[name]
    }
}
