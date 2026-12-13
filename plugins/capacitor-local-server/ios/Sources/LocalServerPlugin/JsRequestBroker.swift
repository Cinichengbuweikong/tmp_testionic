import Foundation

/// "原生等 JS 回应"的同步点。
///
/// 每个转交给 JS 的请求在这里登记一个 `Pending`，工作线程阻塞在 `await`；
/// `respondToRequest` 在插件线程调用 `complete`。
///
/// 超时 / 停服务的处理：
/// - 超时：从表里移除并记入"已过期"小表（记住原因），JS 之后再回应会得到
///   `TIMED_OUT`（而不是含糊的 `UNKNOWN_REQUEST`）；
/// - 停服务：`failAll` 用失败结果唤醒所有等待者，让它们回 503。
final class JsRequestBroker {

    struct JsResponse {
        let status: Int
        let headers: [String: String]
        let body: Data
        /// 非 nil 表示这不是正常回应（`SERVER_STOPPED` / `CANCELLED`）。
        let failure: String?

        static func ok(status: Int, headers: [String: String], body: Data) -> JsResponse {
            return JsResponse(status: status, headers: headers, body: body, failure: nil)
        }

        static func failed(_ reason: String) -> JsResponse {
            return JsResponse(status: 0, headers: [:], body: Data(), failure: reason)
        }
    }

    private final class Pending {
        let semaphore = DispatchSemaphore(value: 0)
        var response: JsResponse?
        var done = false
    }

    private let expiredLimit = 64
    private let lock = NSLock()
    private var pending: [String: Pending] = [:]
    private var expiredOrder: [String] = []
    private var expiredReasons: [String: String] = [:]

    func newRequestId() -> String {
        return "req-" + UUID().uuidString
    }

    func register(_ requestId: String) {
        lock.lock()
        pending[requestId] = Pending()
        lock.unlock()
    }

    /// 交付 JS 的回应。
    ///
    /// **注意：成功后不能立刻从 `pending` 删除**——等待方可能还没执行到 `await()`
    /// （JS 回得很快时完全可能先发生），删早了会让 `await()` 误判成 `UNKNOWN_REQUEST`
    /// 并回 503。这里只标记 done，由 `await()` 取走后再删。
    ///
    /// - Returns: `nil` = 成功；否则是失败原因（`UNKNOWN_REQUEST` / `TIMED_OUT` / `ALREADY_RESPONDED`）
    func complete(_ requestId: String, _ response: JsResponse) -> String? {
        lock.lock()
        guard let entry = pending[requestId] else {
            let reason = expiredReasons[requestId] ?? "UNKNOWN_REQUEST"
            lock.unlock()
            return reason
        }
        if entry.done {
            lock.unlock()
            return "ALREADY_RESPONDED"
        }
        entry.done = true
        entry.response = response
        lock.unlock()
        entry.semaphore.signal()
        return nil
    }

    /// 等待 JS 回应；`nil` = 超时。
    func await(_ requestId: String, timeoutMs: Int64) -> JsResponse? {
        lock.lock()
        guard let entry = pending[requestId] else {
            lock.unlock()
            return JsResponse.failed("UNKNOWN_REQUEST")
        }
        lock.unlock()

        let waitMs = timeoutMs <= 0 ? 30_000 : timeoutMs
        let millis = Int(min(waitMs, 3_600_000))
        let result = entry.semaphore.wait(timeout: .now() + .milliseconds(millis))

        lock.lock()
        if entry.done {
            let response = entry.response
            pending.removeValue(forKey: requestId)
            rememberExpiredLocked(requestId, "ALREADY_RESPONDED")
            lock.unlock()
            return response
        }
        if result == .timedOut {
            entry.done = true
            pending.removeValue(forKey: requestId)
            rememberExpiredLocked(requestId, "TIMED_OUT")
            lock.unlock()
            return nil
        }
        entry.done = true
        pending.removeValue(forKey: requestId)
        rememberExpiredLocked(requestId, "ALREADY_RESPONDED")
        let response = entry.response
        lock.unlock()
        return response ?? JsResponse.failed("UNKNOWN_REQUEST")
    }

    /// 丢弃一个不会被 `await()` 取走的 pending 项（避免泄漏）。
    func discard(_ requestId: String) {
        lock.lock()
        pending.removeValue(forKey: requestId)
        lock.unlock()
    }

    /// 让所有正在等待的请求立即拿到失败结果（停服务时调用）。
    func failAll(_ reason: String) {
        lock.lock()
        let entries = pending
        pending.removeAll()
        for (_, entry) in entries where !entry.done {
            entry.done = true
            entry.response = JsResponse.failed(reason)
        }
        lock.unlock()
        for (_, entry) in entries where entry.done {
            entry.semaphore.signal()
        }
    }

    var pendingCount: Int {
        lock.lock()
        defer { lock.unlock() }
        return pending.count
    }

    private func rememberExpiredLocked(_ requestId: String, _ reason: String) {
        expiredReasons[requestId] = reason
        expiredOrder.append(requestId)
        while expiredOrder.count > expiredLimit {
            let oldest = expiredOrder.removeFirst()
            expiredReasons.removeValue(forKey: oldest)
        }
    }
}
