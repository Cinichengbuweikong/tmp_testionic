import Darwin
import Foundation
import PythonShim

/**
 * 给 **App 原生 Swift 代码** 用的 capacitor-python facade。
 *
 * <p>Python 侧对应 API 见 `capython/native.py`：
 *
 * ```python
 * import capython.native as native
 * native.register("py.add", lambda args: {"sum": args["a"] + args["b"]})
 * native.call("app.info", {"from": "python"})
 * ```
 *
 * <p>原生侧：
 * ```swift
 * PythonNative.shared.registerHandler("app.info") { _ in "{\"message\":\"hello\"}" }
 * let sid = try PythonNative.shared.createSession(name: "native")
 * let json = PythonNative.shared.call(session: sid, function: "py.add",
 *                                     argsJson: "{\"a\":2,\"b\":3}")
 * // json = {"ok":true,"result":{"sum":5}}
 * ```
 *
 * <p>所有 exec/call 都是阻塞的（Python 执行线程）；不要在主线程调用。
 */
public final class PythonNative {

    public static let shared = PythonNative()

    public typealias NativeHandler = (String) throws -> String
    public typealias EventListener = (String, String) -> Void

    private let lock = NSLock()
    private var handlers: [String: NativeHandler] = [:]
    private var listeners: [UUID: EventListener] = [:]
    private var keepSessionsOnBridgeDestroy = false
    private var initialized = false
    private var callbacksInstalled = false
    private var defaultHandlersInstalled = false
    private let selfTestLock = NSLock()

    private init() {}

    // MARK: - lifecycle

    /// 安装 Python -> 原生的 C 回调（幂等；不启动解释器）。
    ///
    /// 插件 `load()` 会调用它，因此纯 JS 首次 `Python.initialize()` + `native.call`
    /// 也能工作，不要求 App 先调用 `PythonNative.initialize()`。
    public func installCallbacks() {
        lock.lock()
        if callbacksInstalled {
            lock.unlock()
            return
        }
        callbacksInstalled = true
        lock.unlock()

        cp_set_message(pyMessageBridge)
        cp_set_native_call(pyCallBridge)
    }

    /// 启动解释器并安装 Python -> 原生的 C 回调（幂等）。
    public func initialize() throws {
        lock.lock()
        if initialized {
            lock.unlock()
            _ = try? PythonEngineIOS.shared.start()
            return
        }
        lock.unlock()

        installCallbacks()
        _ = try PythonEngineIOS.shared.start()

        lock.lock()
        initialized = true
        lock.unlock()
    }

    public func createSession(name: String) throws -> String {
        try PythonEngineIOS.shared.createSession(name: name).id
    }

    /// 安装默认原生 handler（目前是 http.request）。插件 load 时调用；幂等。
    ///
    /// Python 侧：`native.call("http.request", {"url": "...", "method": "GET"})`。
    /// 这是桥的内置能力，不是新的 JS 插件 API。
    public func installDefaultHandlers() {
        lock.lock()
        if defaultHandlersInstalled {
            lock.unlock()
            return
        }
        defaultHandlersInstalled = true
        lock.unlock()
        registerHandler("http.request") { payload in
            try Self.httpRequest(payloadJson: payload)
        }
    }

    /// 阻塞式原生 HTTP（Python 线程调用；只支持 http/https，响应上限 2MB）。
    private static func httpRequest(payloadJson: String) throws -> String {
        guard let data = payloadJson.data(using: .utf8),
              let object = try? JSONSerialization.jsonObject(with: data),
              let args = object as? [String: Any],
              let urlText = args["url"] as? String,
              let url = URL(string: urlText),
              let scheme = url.scheme?.lowercased(),
              scheme == "http" || scheme == "https" else {
            throw NSError(domain: "capacitor-python", code: 30, userInfo: [
                NSLocalizedDescriptionKey: "http.request: valid http/https url is required"
            ])
        }
        let method = (args["method"] as? String ?? "GET").uppercased()
        let timeoutMs = min(max(args["timeoutMs"] as? Int ?? 30_000, 1_000), 60_000)
        let timeout = TimeInterval(timeoutMs) / 1000.0

        var request = URLRequest(url: url, timeoutInterval: timeout)
        request.httpMethod = method
        if let headers = args["headers"] as? [String: String] {
            for (key, value) in headers {
                request.setValue(value, forHTTPHeaderField: key)
            }
        }
        if let body = args["body"] as? String {
            request.httpBody = body.data(using: .utf8)
        } else if let bodyBase64 = args["bodyBase64"] as? String {
            request.httpBody = Data(base64Encoded: bodyBase64)
        }

        let semaphore = DispatchSemaphore(value: 0)
        var responseData: Data?
        var response: HTTPURLResponse?
        var responseError: Error?
        URLSession.shared.dataTask(with: request) { data, urlResponse, error in
            responseData = data
            response = urlResponse as? HTTPURLResponse
            responseError = error
            semaphore.signal()
        }.resume()

        if semaphore.wait(timeout: .now() + timeout + 2) == .timedOut {
            throw NSError(domain: "capacitor-python", code: 31, userInfo: [
                NSLocalizedDescriptionKey: "http.request: timeout after \(timeoutMs)ms"
            ])
        }
        if let responseError {
            throw responseError
        }
        guard let response else {
            throw NSError(domain: "capacitor-python", code: 32, userInfo: [
                NSLocalizedDescriptionKey: "http.request: no HTTP response"
            ])
        }
        let body = responseData ?? Data()
        if body.count > 2 * 1024 * 1024 {
            throw NSError(domain: "capacitor-python", code: 33, userInfo: [
                NSLocalizedDescriptionKey: "http.request: response exceeds 2MB"
            ])
        }
        var headers: [String: String] = [:]
        for (key, value) in response.allHeaderFields {
            headers[String(describing: key)] = String(describing: value)
        }
        var result: [String: Any] = [
            "status": response.statusCode,
            "url": url.absoluteString,
            "headers": headers
        ]
        if let text = String(data: body, encoding: .utf8) {
            result["body"] = text
        } else {
            result["bodyBase64"] = body.base64EncodedString()
        }
        return Self.jsonString(result)
    }

    /// 原生持有会话时使用：Activity/VC 销毁不要清空会话（iOS 侧仅记录标志）。
    public func setKeepSessionsOnBridgeDestroy(_ keep: Bool) {
        lock.lock()
        keepSessionsOnBridgeDestroy = keep
        lock.unlock()
    }

    public func shouldKeepSessionsOnBridgeDestroy() -> Bool {
        lock.lock()
        defer { lock.unlock() }
        return keepSessionsOnBridgeDestroy
    }

    // MARK: - native -> Python

    /// 执行 Python 代码并等待，返回 runtime 的 JSON：`{ok,result?}` / `{ok:false,...}`。
    public func exec(session: String, code: String, timeoutMs: Int = 120_000) -> String {
        // timeoutMs 目前由调用方保证；实际阻塞在 Python 执行线程上。
        PythonEngineIOS.shared.runSync(sessionId: session, source: code)
    }

    public func execAsync(session: String, code: String, timeoutMs: Int = 120_000,
                          completion: @escaping (String) -> Void) {
        PythonEngineIOS.shared.run(sessionId: session, source: code, completion: completion)
    }

    /// 调用 Python 侧 `native.register(name, fn)` 注册的函数，返回 `{ok,result}` JSON。
    public func call(session: String, function: String, argsJson: String = "{}",
                     timeoutMs: Int = 30_000) -> String {
        PythonEngineIOS.shared.runNativeSync(sessionId: session, name: function, argsJson: argsJson)
    }

    /// 向 Python 发一个事件（调用注册的 handler 并丢弃返回值）。
    public func emit(session: String, function: String, argsJson: String = "{}") {
        _ = PythonEngineIOS.shared.runNativeSync(sessionId: session, name: function, argsJson: argsJson)
    }

    /// 双向桥自测：Python 调原生 + 原生调 Python，并验证两个会话的同名 handler 不串。
    public func selfTest() -> String {
        selfTestLock.lock()
        defer { selfTestLock.unlock() }

        var session: String?
        var secondSession: String?
        defer {
            unregisterHandler(Self.selfTestTopic)
            if let session {
                PythonEngineIOS.shared.terminate(id: session)
            }
            if let secondSession {
                PythonEngineIOS.shared.terminate(id: secondSession)
            }
        }

        do {
            try initialize()
            registerHandler(Self.selfTestTopic) { _ in
                "{\"message\":\"hello-from-native\"}"
            }
            session = try createSession(name: "py-native-demo")
            let execJson = exec(session: session!, code: Self.selfTestScript)
            guard let execResult = Self.jsonObject(execJson), execResult["ok"] as? Bool == true else {
                throw NSError(domain: "capacitor-python", code: 20, userInfo: [
                    NSLocalizedDescriptionKey: "exec failed: \(execJson)"
                ])
            }
            let infoJson = call(session: session!, function: "py.info")
            let addJson = call(session: session!, function: "py.add", argsJson: "{\"a\":2,\"b\":3}")
            guard let info = Self.jsonObject(infoJson), info["ok"] as? Bool == true,
                  let add = Self.jsonObject(addJson), add["ok"] as? Bool == true else {
                throw NSError(domain: "capacitor-python", code: 21, userInfo: [
                    NSLocalizedDescriptionKey: "call failed: info=\(infoJson) add=\(addJson)"
                ])
            }

            // 多会话隔离：A/B 注册同名 who；原生分别调，必须得到 A/B。
            secondSession = try createSession(name: "py-native-demo-b")
            let secondExecJson = exec(session: secondSession!, code: Self.selfTestSecondScript)
            guard let secondExec = Self.jsonObject(secondExecJson),
                  secondExec["ok"] as? Bool == true else {
                throw NSError(domain: "capacitor-python", code: 22, userInfo: [
                    NSLocalizedDescriptionKey: "second session exec failed: \(secondExecJson)"
                ])
            }
            let whoA = call(session: session!, function: "who")
            let whoB = call(session: secondSession!, function: "who")
            let a = Self.jsonObject(whoA)?["result"] as? String ?? ""
            let b = Self.jsonObject(whoB)?["result"] as? String ?? ""
            guard a == "A", b == "B" else {
                throw NSError(domain: "capacitor-python", code: 23, userInfo: [
                    NSLocalizedDescriptionKey: "session isolation failed: A=\(whoA) B=\(whoB)"
                ])
            }

            let infoResult = info["result"] as? [String: Any] ?? [:]
            let payload: [String: Any] = [
                "ok": true,
                "pythonToNative": infoResult["pythonToNative"] ?? NSNull(),
                "nativeToPython": add["result"] ?? NSNull(),
                "multiSession": ["a": a, "b": b]
            ]
            return Self.jsonString(payload)
        } catch {
            var payload: [String: Any] = [
                "ok": false,
                "type": String(describing: type(of: error))
            ]
            payload["message"] = String(describing: error)
            return Self.jsonString(payload)
        }
    }

    private static let selfTestTopic = "__capython_self_test__"

    private static let selfTestScript = """
    import json
    import capython.native as native
    _call_result = None
    def _add(args):
        return {'sum': args.get('a', 0) + args.get('b', 0)}
    def _info(args):
        return {'pythonToNative': _call_result}
    native.register('py.add', _add)
    native.register('py.info', _info)
    native.register('who', lambda args: 'A')
    _call_result = native.call('__capython_self_test__', {'from': 'python'})
    print('PY_NATIVE_READY ' + json.dumps(_call_result))
    """

    private static let selfTestSecondScript = """
    import capython.native as native
    native.register('who', lambda args: 'B')
    """

    private static func jsonObject(_ text: String) -> [String: Any]? {
        guard let data = text.data(using: .utf8),
              let object = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            return nil
        }
        return object
    }

    // MARK: - Python -> native

    /// 注册 Python 侧 `native.call(topic, ...)` 的 handler；返回值必须是 JSON 字符串。
    public func registerHandler(_ topic: String, _ handler: @escaping NativeHandler) {
        lock.lock()
        handlers[topic] = handler
        lock.unlock()
    }

    public func unregisterHandler(_ topic: String) {
        lock.lock()
        handlers.removeValue(forKey: topic)
        lock.unlock()
    }

    /// 监听 Python 侧 `native.emit(topic, ...)` 的事件。
    @discardableResult
    public func addEventListener(_ listener: @escaping EventListener) -> UUID {
        let id = UUID()
        lock.lock()
        listeners[id] = listener
        lock.unlock()
        return id
    }

    public func removeEventListener(_ id: UUID) {
        lock.lock()
        listeners.removeValue(forKey: id)
        lock.unlock()
    }

    // MARK: - C callbacks (must be file-scope so they can be C function pointers)

    fileprivate func handleMessage(topic: String, payload: String) {
        lock.lock()
        let current = Array(listeners.values)
        lock.unlock()
        for listener in current {
            listener(topic, payload)
        }
    }

    fileprivate func handleCall(topic: String, payload: String) -> String {
        lock.lock()
        let handler = handlers[topic]
        lock.unlock()
        guard let handler else {
            var payload: [String: Any] = ["ok": false, "type": "NO_HANDLER"]
            payload["message"] = "no native handler for topic: \(topic)"
            return Self.jsonString(payload)
        }
        do {
            let raw = try handler(payload)
            let value: Any
            if let data = raw.data(using: .utf8),
               let parsed = try? JSONSerialization.jsonObject(with: data) {
                value = parsed
            } else {
                value = raw
            }
            return Self.jsonString(["ok": true, "result": value])
        } catch {
            var payload: [String: Any] = [
                "ok": false,
                "type": String(describing: type(of: error))
            ]
            payload["message"] = String(describing: error)
            return Self.jsonString(payload)
        }
    }

    private static func jsonString(_ object: [String: Any]) -> String {
        guard let data = try? JSONSerialization.data(withJSONObject: object),
              let text = String(data: data, encoding: .utf8) else {
            return "{\"ok\":false,\"type\":\"Error\",\"message\":\"json encode failed\"}"
        }
        return text
    }
}

// MARK: - C 回调（全局函数指针，不能捕获上下文）

private let pyMessageBridge: cp_message_fn = { topic, payload in
    guard let topic, let payload else { return }
    PythonNative.shared.handleMessage(
        topic: String(cString: topic),
        payload: String(cString: payload)
    )
}

private let pyCallBridge: cp_native_call_fn = { topic, payload, _ in
    let topicString = topic.map { String(cString: $0) } ?? ""
    let payloadString = payload.map { String(cString: $0) } ?? "{}"
    let json = PythonNative.shared.handleCall(topic: topicString, payload: payloadString)
    return strdup(json)
}
