import Foundation

/// 传给原生路由处理函数的响应对象。
///
/// ======================= 两种写法 =======================
///
/// ```swift
/// // 1) 原生直接响应
/// res.setHeader("X-Trace-Id", traceId)
/// res.sendJson(Json.object(["ok": true]))
///
/// // 2) 交给 WebView 里的 JS 处理（阻塞当前工作线程，超时/没监听都会自动写出错误响应）
/// res.forwardToJs()
/// ```
///
/// 处理函数返回时如果既没有 `send*` 也没有 `forwardToJs()`，服务会自动回
/// `500 E_ROUTE_NO_RESPONSE`。
///
/// ======================= 响应头规则 =======================
///
/// - `setHeader(name, value)`：写一个响应头，**同名（大小写不敏感）会被替换**；
/// - `setHeaders(dict)`：批量写；`setHeaderIfAbsent(name, value)`：不存在才写；
/// - `setContentType(value)`：等价于 `setHeaderIfAbsent("Content-Type", value)`；
/// - `sendText` / `sendJson` / `sendHtml` 会自动补 `Content-Type`（没有设置过才补）；
/// - 由插件管理的头**不能覆盖**：`Connection`、`Content-Length`、`Transfer-Encoding`、`Date`
///   （服务端统一写，写了也会被忽略）；
/// - CORS 头（`Access-Control-Allow-*`）默认由插件按 ACL 追加，处理函数可以自己写同名头覆盖；
/// - 原生侧直接写头时，**值里不能有 `\r` / `\n`**（否则会破坏响应报文）。
final class ApiResponse {

    /// 把请求转交给 JS 的能力（由 `ApiServer` 实现）。
    protocol Forwarder: AnyObject {
        func forward(_ request: ApiRequest, _ response: ApiResponse)
    }

    private let target: HttpResponse
    private let apiRequest: ApiRequest
    private weak var forwarder: Forwarder?

    init(target: HttpResponse, request: ApiRequest, forwarder: Forwarder?) {
        self.target = target
        self.apiRequest = request
        self.forwarder = forwarder
    }

    /// 底层 `HttpResponse`（需要更细的控制时用）。
    var raw: HttpResponse { return target }

    /// 本次请求（路由 / 参数 / 方法等）。
    var request: ApiRequest { return apiRequest }

    /// 处理函数是否已经写出了响应（`send*` / `forwardToJs` 之后为 `true`）。
    var isSent: Bool { return target.isSent }

    /// 当前状态码（默认 `200`）。
    var status: Int { return target.status }

    /// 设置状态码（100–599，超出范围会被忽略并保持原值）。
    @discardableResult
    func setStatus(_ status: Int) -> ApiResponse {
        target.setStatus(status)
        return self
    }

    /// 写一个响应头（同名大小写不敏感、后写的覆盖先写的）。
    ///
    /// 例：`res.setHeader("X-Request-Id", id)`。
    @discardableResult
    func setHeader(_ name: String, _ value: String) -> ApiResponse {
        target.setHeader(name, value)
        return self
    }

    /// 批量写响应头（每一项都按 `setHeader` 的规则覆盖同名头）。
    @discardableResult
    func setHeaders(_ headers: [String: String]) -> ApiResponse {
        for (name, value) in headers {
            target.setHeader(name, value)
        }
        return self
    }

    /// 只有当前没有同名响应头时才写（用于保留默认的 `Content-Type` / CORS 等）。
    @discardableResult
    func setHeaderIfAbsent(_ name: String, _ value: String) -> ApiResponse {
        target.setHeaderIfAbsent(name, value)
        return self
    }

    /// 设置 `Content-Type`（已设置过则保持不变）。
    @discardableResult
    func setContentType(_ contentType: String) -> ApiResponse {
        target.setContentType(contentType)
        return self
    }

    /// 原始字节响应体（二进制安全；`Data()` = 空 body）。
    @discardableResult
    func send(_ body: Data) -> ApiResponse {
        target.send(body)
        return self
    }

    /// 文本响应体，UTF-8；没有设置过 `Content-Type` 时补 `text/plain; charset=utf-8`。
    @discardableResult
    func sendText(_ text: String) -> ApiResponse {
        target.sendText(text)
        return self
    }

    /// HTML 响应体，UTF-8；没有设置过 `Content-Type` 时补 `text/html; charset=utf-8`。
    @discardableResult
    func sendHtml(_ html: String) -> ApiResponse {
        target.sendHtml(html)
        return self
    }

    /// JSON 响应体（`json` 必须是合法 JSON 文本）；没有设置过 `Content-Type` 时补
    /// `application/json; charset=utf-8`。
    @discardableResult
    func sendJson(_ json: String) -> ApiResponse {
        target.sendJson(json)
        return self
    }

    /// 空响应（例如 `sendEmpty(204)`）；会设置状态码并立即标记为已响应。
    @discardableResult
    func sendEmpty(_ status: Int) -> ApiResponse {
        target.empty(status)
        return self
    }

    /// 统一错误响应：`{"error": "...", "code": "E_..."}`，`Content-Type: application/json`。
    ///
    /// - Parameters:
    ///   - status: HTTP 状态码（例如 400 / 404 / 500）
    ///   - code: 稳定的错误码（例如 `E_BAD_ID`），客户端可以程序化判断
    ///   - message: 人类可读说明；为空时用 `code` 代替
    @discardableResult
    func sendError(_ status: Int, _ code: String, _ message: String? = nil) -> ApiResponse {
        target.sendError(status, code, message)
        return self
    }

    /// 把请求交给 WebView 里的 JS（**阻塞当前工作线程**，最多 `jsTimeoutMs`）。
    ///
    /// 结果：
    /// - 没有 `requestReceived` 监听者 → `503 E_NO_JS_LISTENER`；
    /// - JS 超时未回应 → `504 E_JS_TIMEOUT`；
    /// - 服务停止 → `503 E_SERVER_STOPPED`；
    /// - JS 正常回应 → 用 JS 给的状态码 / 响应头 / base64 响应体写出。
    ///
    /// 调用**之前**用 `setHeader` 设置的头会保留；JS 回应里的同名头会覆盖它，
    /// 状态码与响应体以 JS 为准。调用后不需要再 `send*`。
    func forwardToJs() {
        guard let forwarder = forwarder else {
            sendError(503, "E_FORWARD_UNAVAILABLE", "forwarding to JS is not available on this server")
            return
        }
        forwarder.forward(apiRequest, self)
    }
}
