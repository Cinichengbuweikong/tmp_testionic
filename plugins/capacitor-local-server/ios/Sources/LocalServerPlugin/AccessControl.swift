import Foundation

/// 简单的访问控制（静态服务 / API 服务共用）。
///
/// 判定顺序：
/// 1. **来源**：配了 `allowedOrigins` 就只放行这些 Origin；没有 `Origin` 头时看
///    `allowMissingOrigin`（默认放行，方便 curl / 原生客户端）；
/// 2. **token**：`requireToken` 时必须带 `tokens` 里的某一个，从 `tokenHeader`
///    （默认 `authorization`，支持 `Bearer x` / `Token x` / 裸值）或 `tokenQueryParam`
///    （默认 `access_token`）读取。
///
/// 目标是挡住"同设备上的其它 App / 局域网浏览器随手访问"，不是公网级鉴权。
final class AccessControl {

    enum Decision {
        case allow
        case originDenied
        case tokenDenied
    }

    static let defaultTokenHeader = "authorization"
    static let defaultTokenQuery = "access_token"

    struct ConfigError: Error, LocalizedError {
        let message: String
        var errorDescription: String? {
            return message
        }
    }

    let allowedOrigins: [String]
    let requireToken: Bool
    let tokens: [String]
    let tokenHeader: String
    let tokenQueryParam: String
    let allowMissingOrigin: Bool

    private init(
        allowedOrigins: [String],
        requireToken: Bool,
        tokens: [String],
        tokenHeader: String,
        tokenQueryParam: String,
        allowMissingOrigin: Bool
    ) {
        self.allowedOrigins = allowedOrigins
        self.requireToken = requireToken
        self.tokens = tokens
        self.tokenHeader = tokenHeader
        self.tokenQueryParam = tokenQueryParam
        self.allowMissingOrigin = allowMissingOrigin
    }

    /// 允许一切来源（不传 `accessControl` 时的默认行为）。
    static func allowAll() -> AccessControl {
        return AccessControl(
            allowedOrigins: [],
            requireToken: false,
            tokens: [],
            tokenHeader: defaultTokenHeader,
            tokenQueryParam: defaultTokenQuery,
            allowMissingOrigin: true
        )
    }

    static func create(
        allowedOrigins: [String]?,
        requireToken: Bool,
        tokens: [String]?,
        tokenHeader: String?,
        tokenQueryParam: String?,
        allowMissingOrigin: Bool
    ) throws -> AccessControl {
        var origins: [String] = []
        for origin in allowedOrigins ?? [] {
            let normalized = HttpUtil.normalizeOrigin(origin)
            guard !normalized.isEmpty else { continue }
            guard normalized.count <= 512,
                  !normalized.contains("\r"),
                  !normalized.contains("\n") else {
                continue
            }
            if !origins.contains(normalized) {
                origins.append(normalized)
            }
        }
        var tokenList: [String] = []
        for token in tokens ?? [] where !token.isEmpty {
            if !tokenList.contains(token) {
                tokenList.append(token)
            }
        }
        if requireToken && tokenList.isEmpty {
            throw ConfigError(message: "INVALID_ACCESS_CONTROL: requireToken needs at least one token")
        }
        let header = (tokenHeader?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false)
            ? tokenHeader!.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            : defaultTokenHeader
        let queryParam = tokenQueryParam?.trimmingCharacters(in: .whitespacesAndNewlines) ?? defaultTokenQuery
        return AccessControl(
            allowedOrigins: origins,
            requireToken: requireToken,
            tokens: tokenList,
            tokenHeader: header,
            tokenQueryParam: queryParam,
            allowMissingOrigin: allowMissingOrigin
        )
    }

    func check(_ request: HttpRequest) -> Decision {
        return check(headers: request.headers, query: request.query)
    }

    /// WebSocket 握手等"没有 HttpRequest"的场景：headers 键必须小写，query 已解码。
    func check(headers: [String: String], query: [String: String]) -> Decision {
        let origin = headers["origin"]
        if let origin = origin, !origin.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            if !isOriginAllowed(origin) {
                return .originDenied
            }
        } else if !allowMissingOrigin {
            return .originDenied
        }
        if requireToken && !hasValidToken(headers: headers, query: query) {
            return .tokenDenied
        }
        return .allow
    }

    func isOriginAllowed(_ origin: String) -> Bool {
        let normalized = HttpUtil.normalizeOrigin(origin)
        if normalized.isEmpty {
            return false
        }
        if allowedOrigins.isEmpty {
            return true
        }
        return allowedOrigins.contains(normalized)
    }

    /// 需要回显的 `Access-Control-Allow-Origin`（`nil` = 不回）。
    func corsOrigin(_ origin: String?) -> String? {
        guard let origin = origin?.trimmingCharacters(in: .whitespacesAndNewlines), !origin.isEmpty else {
            return nil
        }
        return isOriginAllowed(origin) ? origin : nil
    }

    private func hasValidToken(headers: [String: String], query: [String: String]) -> Bool {
        if let fromHeader = headers[tokenHeader], matchesToken(stripScheme(fromHeader)) {
            return true
        }
        if !tokenQueryParam.isEmpty {
            if let fromQuery = query[tokenQueryParam]?.trimmingCharacters(in: .whitespacesAndNewlines),
               matchesToken(fromQuery) {
                return true
            }
        }
        return false
    }

    private func matchesToken(_ candidate: String) -> Bool {
        if candidate.isEmpty {
            return false
        }
        let candidateBytes = Array(candidate.utf8)
        var matched = false
        for token in tokens {
            if AccessControl.timingSafeEquals(candidateBytes, Array(token.utf8)) {
                matched = true
            }
        }
        return matched
    }

    /// 常量时间比较（避免按字节泄露）。
    private static func timingSafeEquals(_ lhs: [UInt8], _ rhs: [UInt8]) -> Bool {
        if lhs.count != rhs.count {
            return false
        }
        var difference: UInt8 = 0
        for index in 0..<lhs.count {
            difference |= lhs[index] ^ rhs[index]
        }
        return difference == 0
    }

    /// 去掉 `Bearer ` / `Token ` 前缀（大小写不敏感）。
    private func stripScheme(_ value: String) -> String {
        let trimmed = value.trimmingCharacters(in: .whitespacesAndNewlines)
        let lower = trimmed.lowercased()
        if lower.hasPrefix("bearer ") {
            return String(trimmed.dropFirst(7)).trimmingCharacters(in: .whitespacesAndNewlines)
        }
        if lower.hasPrefix("token ") {
            return String(trimmed.dropFirst(6)).trimmingCharacters(in: .whitespacesAndNewlines)
        }
        return trimmed
    }
}
