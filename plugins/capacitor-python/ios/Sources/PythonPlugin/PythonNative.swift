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

    private init() {}

    // MARK: - lifecycle

    /// 启动解释器并安装 Python -> 原生的 C 回调（幂等）。
    public func initialize() throws {
        lock.lock()
        if initialized {
            lock.unlock()
            _ = try? PythonEngineIOS.shared.start()
            return
        }
        lock.unlock()

        cp_set_message(pyMessageBridge)
        cp_set_native_call(pyCallBridge)
        _ = try PythonEngineIOS.shared.start()

        lock.lock()
        initialized = true
        lock.unlock()
    }

    public func createSession(name: String) throws -> String {
        try PythonEngineIOS.shared.createSession(name: name).id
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

    /// 双向桥自测：注册 app.info，Python 调原生；再让原生调 Python 的 py.info / py.add。
    public func selfTest() -> String {
        do {
            try initialize()
            registerHandler("app.info") { _ in
                "{\"message\":\"hello-from-native\"}"
            }
            let session = try createSession(name: "py-native-demo")
            let execJson = exec(session: session, code: Self.selfTestScript)
            guard let exec = Self.jsonObject(execJson), exec["ok"] as? Bool == true else {
                throw NSError(domain: "capacitor-python", code: 20, userInfo: [
                    NSLocalizedDescriptionKey: "exec failed: \(execJson)"
                ])
            }
            let infoJson = call(session: session, function: "py.info")
            let addJson = call(session: session, function: "py.add", argsJson: "{\"a\":2,\"b\":3}")
            guard let info = Self.jsonObject(infoJson), info["ok"] as? Bool == true,
                  let add = Self.jsonObject(addJson), add["ok"] as? Bool == true else {
                throw NSError(domain: "capacitor-python", code: 21, userInfo: [
                    NSLocalizedDescriptionKey: "call failed: info=\(infoJson) add=\(addJson)"
                ])
            }
            let infoResult = info["result"] as? [String: Any] ?? [:]
            let payload: [String: Any] = [
                "ok": true,
                "pythonToNative": infoResult["pythonToNative"] ?? NSNull(),
                "nativeToPython": add["result"] ?? NSNull()
            ]
            return jsonString(payload)
        } catch {
            var payload: [String: Any] = [
                "ok": false,
                "type": String(describing: type(of: error))
            ]
            payload["message"] = String(describing: error)
            return jsonString(payload)
        }
    }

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
    _call_result = native.call('app.info', {'from': 'python'})
    print('PY_NATIVE_READY ' + json.dumps(_call_result))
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
            return jsonString(["ok": false, "type": "NO_HANDLER",
                               "message": "no native handler for topic: \(topic)"])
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
            return jsonString(["ok": true, "result": value])
        } catch {
            return jsonString(["ok": false, "type": String(describing: type(of: error)),
                               "message": String(describing: error)])
        }
    }

    private func jsonString(_ object: [String: Any]) -> String {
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
