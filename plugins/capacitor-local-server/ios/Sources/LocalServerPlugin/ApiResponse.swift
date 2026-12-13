import Foundation

/// 传给原生路由处理函数的响应对象。
///
/// 两种写法：
///
/// ```swift
/// // 1) 原生直接响应
/// res.sendJson("{\"ok\":true}")
///
/// // 2) 交给 WebView 里的 JS 处理（阻塞等待，超时/没监听都会自动写出错误响应）
/// res.forwardToJs()
/// ```
///
/// 处理函数返回时如果既没有 `send*` 也没有 `forwardToJs()`，服务会自动回
/// `500 E_ROUTE_NO_RESPONSE`。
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

    /// 底层响应（需要更细的控制时用）。
    var raw: HttpResponse { return target }

    var request: ApiRequest { return apiRequest }

    var isSent: Bool { return target.isSent }

    var status: Int { return target.status }

    @discardableResult
    func setStatus(_ status: Int) -> ApiResponse {
        target.setStatus(status)
        return self
    }

    @discardableResult
    func setHeader(_ name: String, _ value: String) -> ApiResponse {
        target.setHeader(name, value)
        return self
    }

    @discardableResult
    func setContentType(_ contentType: String) -> ApiResponse {
        target.setContentType(contentType)
        return self
    }

    /// 原始字节响应体。
    @discardableResult
    func send(_ body: Data) -> ApiResponse {
        target.send(body)
        return self
    }

    /// 文本响应体（默认 `text/plain; charset=utf-8`）。
    @discardableResult
    func sendText(_ text: String) -> ApiResponse {
        target.sendText(text)
        return self
    }

    /// HTML 响应体。
    @discardableResult
    func sendHtml(_ html: String) -> ApiResponse {
        target.sendHtml(html)
        return self
    }

    /// JSON 响应体（必须是合法 JSON 文本）。
    @discardableResult
    func sendJson(_ json: String) -> ApiResponse {
        target.sendJson(json)
        return self
    }

    /// 空响应（204 等）。
    @discardableResult
    func sendEmpty(_ status: Int) -> ApiResponse {
        target.empty(status)
        return self
    }

    /// 统一错误体：`{"error": "...", "code": "E_..."}`。
    @discardableResult
    func sendError(_ status: Int, _ code: String, _ message: String? = nil) -> ApiResponse {
        target.sendError(status, code, message)
        return self
    }

    /// 把请求交给 WebView 里的 JS（阻塞当前工作线程，最多 `jsTimeoutMs`）。
    ///
    /// - 没有 JS 监听 → `503 E_NO_JS_LISTENER`；
    /// - JS 超时未回应 → `504 E_JS_TIMEOUT`；
    /// - 服务停止 → `503 E_SERVER_STOPPED`。
    func forwardToJs() {
        guard let forwarder = forwarder else {
            sendError(503, "E_FORWARD_UNAVAILABLE", "forwarding to JS is not available on this server")
            return
        }
        forwarder.forward(apiRequest, self)
    }
}
