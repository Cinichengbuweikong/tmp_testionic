import Foundation

/// HTTP 小工具：URL 解码 / 查询串 / MIME / 状态短语 / Range / HTML 转义 / 日期。
enum HttpUtil {

    // MARK: - URL

    /// 百分号解码（UTF-8）。
    ///
    /// - Parameter plusAsSpace: 查询串里 `+` 代表空格；路径里 `+` 是普通字符
    /// - Returns: 解码结果；非法 `%` 序列返回 `nil`（调用方回 400）
    static func percentDecode(_ value: String, plusAsSpace: Bool) -> String? {
        let shouldDecode = value.contains("%") || (plusAsSpace && value.contains("+"))
        if !shouldDecode {
            return value
        }
        let utf8 = Array(value.utf8)
        var bytes: [UInt8] = []
        bytes.reserveCapacity(utf8.count)
        var index = 0
        while index < utf8.count {
            let byte = utf8[index]
            if byte == 0x25 { // '%'
                guard index + 2 < utf8.count,
                      let high = hexValue(utf8[index + 1]),
                      let low = hexValue(utf8[index + 2]) else {
                    return nil
                }
                bytes.append((high << 4) | low)
                index += 3
            } else if byte == 0x2B && plusAsSpace { // '+'
                bytes.append(0x20)
                index += 1
            } else {
                bytes.append(byte)
                index += 1
            }
        }
        if let decoded = String(bytes: bytes, encoding: .utf8) {
            return decoded
        }
        return String(decoding: bytes, as: UTF8.self)
    }

    private static func hexValue(_ byte: UInt8) -> UInt8? {
        switch byte {
        case 0x30...0x39: // 0-9
            return byte - 0x30
        case 0x41...0x46: // A-F
            return byte - 0x41 + 10
        case 0x61...0x66: // a-f
            return byte - 0x61 + 10
        default:
            return nil
        }
    }

    /// 解析查询串；重复键取第一个值。
    static func parseQuery(_ rawQuery: String?) -> [String: String] {
        var query: [String: String] = [:]
        guard let raw = rawQuery, !raw.isEmpty else {
            return query
        }
        for pair in raw.split(separator: "&", omittingEmptySubsequences: true) {
            let parts = pair.split(separator: "=", maxSplits: 1, omittingEmptySubsequences: false)
            let rawKey = String(parts.first ?? "")
            let rawValue = parts.count > 1 ? String(parts[1]) : ""
            guard let key = percentDecode(rawKey, plusAsSpace: true),
                  let value = percentDecode(rawValue, plusAsSpace: true),
                  !key.isEmpty else {
                continue
            }
            if query[key] == nil {
                query[key] = value
            }
        }
        return query
    }

    /// 把已解码的路径按 `/` 切成非空段。
    static func segments(_ path: String) -> [String] {
        return path.split(separator: "/", omittingEmptySubsequences: true).map { String($0) }
    }

    /// 规范化 Origin（小写、去掉结尾 `/`）。
    static func normalizeOrigin(_ origin: String?) -> String {
        guard var normalized = origin?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() else {
            return ""
        }
        while normalized.hasSuffix("/") {
            normalized.removeLast()
        }
        return normalized
    }

    /// 给目录列表 / Location 用：按字节做百分号编码（保留 `/` 与 unreserved 字符）。
    static func encodePath(_ path: String) -> String {
        var result = ""
        result.reserveCapacity(path.count + 16)
        for byte in Array(path.utf8) {
            let isUnreserved = (byte >= 0x41 && byte <= 0x5A) // A-Z
                || (byte >= 0x61 && byte <= 0x7A) // a-z
                || (byte >= 0x30 && byte <= 0x39) // 0-9
                || byte == 0x2D || byte == 0x5F || byte == 0x2E || byte == 0x7E // - _ . ~
                || byte == 0x2F // '/'
            if isUnreserved {
                result.append(Character(UnicodeScalar(byte)))
            } else {
                result += String(format: "%%%02X", byte)
            }
        }
        return result
    }

    // MARK: - MIME / 状态码

    static func mimeType(_ fileName: String) -> String {
        let lower = fileName.lowercased()
        if lower.hasSuffix(".html") || lower.hasSuffix(".htm") { return "text/html; charset=utf-8" }
        if lower.hasSuffix(".css") { return "text/css; charset=utf-8" }
        if lower.hasSuffix(".js") || lower.hasSuffix(".mjs") { return "text/javascript; charset=utf-8" }
        if lower.hasSuffix(".json") || lower.hasSuffix(".map") { return "application/json; charset=utf-8" }
        if lower.hasSuffix(".txt") || lower.hasSuffix(".log") || lower.hasSuffix(".md") {
            return "text/plain; charset=utf-8"
        }
        if lower.hasSuffix(".xml") { return "application/xml; charset=utf-8" }
        if lower.hasSuffix(".svg") { return "image/svg+xml" }
        if lower.hasSuffix(".csv") { return "text/csv; charset=utf-8" }
        if lower.hasSuffix(".wasm") { return "application/wasm" }
        if lower.hasSuffix(".png") { return "image/png" }
        if lower.hasSuffix(".jpg") || lower.hasSuffix(".jpeg") { return "image/jpeg" }
        if lower.hasSuffix(".gif") { return "image/gif" }
        if lower.hasSuffix(".webp") { return "image/webp" }
        if lower.hasSuffix(".bmp") { return "image/bmp" }
        if lower.hasSuffix(".ico") { return "image/x-icon" }
        if lower.hasSuffix(".woff") { return "font/woff" }
        if lower.hasSuffix(".woff2") { return "font/woff2" }
        if lower.hasSuffix(".ttf") { return "font/ttf" }
        if lower.hasSuffix(".otf") { return "font/otf" }
        if lower.hasSuffix(".mp4") || lower.hasSuffix(".m4v") { return "video/mp4" }
        if lower.hasSuffix(".webm") { return "video/webm" }
        if lower.hasSuffix(".mov") { return "video/quicktime" }
        if lower.hasSuffix(".mp3") { return "audio/mpeg" }
        if lower.hasSuffix(".m4a") { return "audio/mp4" }
        if lower.hasSuffix(".wav") { return "audio/wav" }
        if lower.hasSuffix(".ogg") { return "audio/ogg" }
        if lower.hasSuffix(".pdf") { return "application/pdf" }
        if lower.hasSuffix(".zip") { return "application/zip" }
        return "application/octet-stream"
    }

    static func statusText(_ status: Int) -> String {
        switch status {
        case 200: return "OK"
        case 201: return "Created"
        case 202: return "Accepted"
        case 204: return "No Content"
        case 206: return "Partial Content"
        case 301: return "Moved Permanently"
        case 302: return "Found"
        case 304: return "Not Modified"
        case 400: return "Bad Request"
        case 401: return "Unauthorized"
        case 403: return "Forbidden"
        case 404: return "Not Found"
        case 405: return "Method Not Allowed"
        case 408: return "Request Timeout"
        case 409: return "Conflict"
        case 411: return "Length Required"
        case 413: return "Payload Too Large"
        case 416: return "Range Not Satisfiable"
        case 429: return "Too Many Requests"
        case 431: return "Request Header Fields Too Large"
        case 500: return "Internal Server Error"
        case 501: return "Not Implemented"
        case 503: return "Service Unavailable"
        case 504: return "Gateway Timeout"
        default: return status >= 500 ? "Server Error" : "OK"
        }
    }

    // MARK: - Range

    struct RangeResult {
        let requested: Bool
        let range: (start: Int64, end: Int64)?
    }

    /// 解析单段 `Range: bytes=start-end`（只支持单段）。
    static func parseRange(_ header: String?, size: Int64) -> RangeResult {
        guard let raw = header?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else {
            return RangeResult(requested: false, range: nil)
        }
        guard raw.lowercased().hasPrefix("bytes=") else {
            return RangeResult(requested: true, range: nil)
        }
        let spec = String(raw.dropFirst(6)).trimmingCharacters(in: .whitespaces)
        guard !spec.contains(","), size > 0 else {
            return RangeResult(requested: true, range: nil)
        }
        let parts = spec.split(separator: "-", maxSplits: 1, omittingEmptySubsequences: false)
        guard parts.count == 2 else {
            return RangeResult(requested: true, range: nil)
        }
        var start: Int64
        var end: Int64
        if parts[0].isEmpty {
            guard let suffix = Int64(parts[1]), suffix > 0 else {
                return RangeResult(requested: true, range: nil)
            }
            start = max(0, size - suffix)
            end = size - 1
        } else {
            guard let parsedStart = Int64(parts[0]) else {
                return RangeResult(requested: true, range: nil)
            }
            start = parsedStart
            if parts[1].isEmpty {
                end = size - 1
            } else {
                // 非数字的 end（例如 bytes=0-abc）必须是 416，不能退化成整文件
                guard let parsedEnd = Int64(parts[1]) else {
                    return RangeResult(requested: true, range: nil)
                }
                end = parsedEnd
            }
        }
        guard start >= 0, start < size, end >= start else {
            return RangeResult(requested: true, range: nil)
        }
        return RangeResult(requested: true, range: (start, min(end, size - 1)))
    }

    // MARK: - 展示

    static func htmlEscape(_ value: String) -> String {
        var escaped = value
        escaped = escaped.replacingOccurrences(of: "&", with: "&amp;")
        escaped = escaped.replacingOccurrences(of: "<", with: "&lt;")
        escaped = escaped.replacingOccurrences(of: ">", with: "&gt;")
        escaped = escaped.replacingOccurrences(of: "\"", with: "&quot;")
        escaped = escaped.replacingOccurrences(of: "'", with: "&#39;")
        return escaped
    }

    static func humanSize(_ bytes: Int64) -> String {
        if bytes < 1024 {
            return "\(bytes) B"
        }
        var value = Double(bytes)
        let units = ["KB", "MB", "GB", "TB"]
        var unit = 0
        while value >= 1024 && unit < units.count - 1 {
            value /= 1024
            unit += 1
        }
        return String(format: "%.1f %@", value, units[unit])
    }

    private static let httpDateFormatter: DateFormatter = {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = TimeZone(identifier: "GMT")
        formatter.dateFormat = "EEE, dd MMM yyyy HH:mm:ss 'GMT'"
        return formatter
    }()

    /// RFC 1123 日期（HTTP 头用）。
    static func httpDate(_ date: Date) -> String {
        return httpDateFormatter.string(from: date)
    }

    static func nowMillis() -> Int64 {
        return Int64(Date().timeIntervalSince1970 * 1000)
    }

    static func fileSize(_ url: URL) -> Int64 {
        let attributes = try? FileManager.default.attributesOfItem(atPath: url.path)
        return (attributes?[.size] as? NSNumber)?.int64Value ?? 0
    }
}
