import Foundation

/// 待写出的 HTTP 响应。
///
/// 处理函数往里塞状态码 / 头 / 响应体（内存 Data 或文件区间），
/// `HttpServerCore` 在处理器返回后统一写出。
final class HttpResponse {

    private(set) var status: Int = 200
    private(set) var headers: [(name: String, value: String)] = []
    private(set) var body = Data()
    private(set) var fileURL: URL?
    private(set) var fileStart: Int64 = 0
    private(set) var fileEnd: Int64 = -1
    private(set) var isFileMode = false
    private(set) var isSent = false

    /// 仅用于请求日志：命中的路由 id。
    var logRouteId = ""
    /// 仅用于请求日志：是否转交给了 JS。
    var logForwardedToJs = false

    /// 已写出的响应体长度（文件模式为区间长度）。
    var bodyLength: Int64 {
        if isFileMode {
            return max(0, fileEnd - fileStart + 1)
        }
        return Int64(body.count)
    }

    // MARK: - 头

    @discardableResult
    func setHeader(_ name: String, _ value: String) -> HttpResponse {
        guard !name.isEmpty else { return self }
        removeHeader(name)
        headers.append((name: name, value: value))
        return self
    }

    @discardableResult
    func setHeaderIfAbsent(_ name: String, _ value: String) -> HttpResponse {
        guard !name.isEmpty else { return self }
        if hasHeader(name) {
            return self
        }
        headers.append((name: name, value: value))
        return self
    }

    func removeHeader(_ name: String) {
        let lower = name.lowercased()
        headers.removeAll { $0.name.lowercased() == lower }
    }

    func hasHeader(_ name: String) -> Bool {
        let lower = name.lowercased()
        return headers.contains { $0.name.lowercased() == lower }
    }

    func headerValue(_ name: String) -> String? {
        let lower = name.lowercased()
        return headers.first { $0.name.lowercased() == lower }?.value
    }

    @discardableResult
    func setContentType(_ contentType: String) -> HttpResponse {
        return setHeaderIfAbsent("Content-Type", contentType)
    }

    // MARK: - 响应体

    @discardableResult
    func setStatus(_ status: Int) -> HttpResponse {
        if status >= 100 && status <= 599 {
            self.status = status
        }
        return self
    }

    @discardableResult
    func send(_ data: Data) -> HttpResponse {
        body = data
        fileURL = nil
        isFileMode = false
        fileEnd = -1
        isSent = true
        return self
    }

    @discardableResult
    func sendText(_ text: String) -> HttpResponse {
        setContentType("text/plain; charset=utf-8")
        return send(Data(text.utf8))
    }

    @discardableResult
    func sendJson(_ json: String) -> HttpResponse {
        setContentType("application/json; charset=utf-8")
        return send(Data(json.utf8))
    }

    @discardableResult
    func sendHtml(_ html: String) -> HttpResponse {
        setContentType("text/html; charset=utf-8")
        return send(Data(html.utf8))
    }

    /// 文件区间响应（`end` 含）。
    @discardableResult
    func sendFile(_ url: URL, start: Int64, end: Int64) -> HttpResponse {
        fileURL = url
        fileStart = start
        fileEnd = end
        isFileMode = true
        body = Data()
        isSent = true
        return self
    }

    /// 空响应（204 / 304 / 预检等）。
    @discardableResult
    func empty(_ status: Int) -> HttpResponse {
        setStatus(status)
        body = Data()
        fileURL = nil
        isFileMode = false
        fileEnd = -1
        isSent = true
        return self
    }

    @discardableResult
    func redirect(_ location: String, _ status: Int) -> HttpResponse {
        setStatus(status)
        setHeader("Location", location)
        return empty(status)
    }

    /// 统一的错误响应体：`{"error": "...", "code": "E_..."}`。
    @discardableResult
    func sendError(_ status: Int, _ code: String, _ message: String? = nil) -> HttpResponse {
        setStatus(status)
        let text: String
        if let message = message, !message.isEmpty {
            text = message
        } else {
            text = code
        }
        return sendJson(Json.object(["error": text, "code": code]))
    }
}

/// 极简 JSON 构造器（只用于 HTTP 响应体，不解析）。
enum Json {

    /// 构造 JSON 对象；值支持 String / NSNumber / Bool / NSNull / 数组 / 字典。
    static func object(_ values: [String: Any]) -> String {
        var parts: [String] = []
        for key in values.keys.sorted() {
            parts.append("\(quote(key)):\(value(values[key]!))")
        }
        return "{" + parts.joined(separator: ",") + "}"
    }

    static func array(_ values: [Any]) -> String {
        return "[" + values.map { value($0) }.joined(separator: ",") + "]"
    }

    static func quote(_ text: String) -> String {
        var result = "\""
        for scalar in text.unicodeScalars {
            switch scalar.value {
            case 0x22: result += "\\\""
            case 0x5C: result += "\\\\"
            case 0x0A: result += "\\n"
            case 0x0D: result += "\\r"
            case 0x09: result += "\\t"
            case 0x08: result += "\\b"
            case 0x0C: result += "\\f"
            case 0x00..<0x20:
                result += String(format: "\\u%04x", scalar.value)
            default:
                result.unicodeScalars.append(scalar)
            }
        }
        result += "\""
        return result
    }

    private static func value(_ raw: Any) -> String {
        if raw is NSNull {
            return "null"
        }
        if let text = raw as? String {
            return quote(text)
        }
        if let bool = raw as? Bool {
            return bool ? "true" : "false"
        }
        if let number = raw as? Int {
            return String(number)
        }
        if let number = raw as? Int64 {
            return String(number)
        }
        if let number = raw as? Double {
            return String(number)
        }
        if let dictionary = raw as? [String: Any] {
            return object(dictionary)
        }
        if let items = raw as? [Any] {
            return array(items)
        }
        return quote(String(describing: raw))
    }
}
