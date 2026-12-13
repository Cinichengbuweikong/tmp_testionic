"""capython.native —— Python 与 App 原生代码的双向桥（同进程，不经过 socket）。

Python 侧公开 API:

    import capython.native as native

    # Python -> 原生（同步拿结果；原生 handler 在 Python 调用线程上执行）
    result = native.call("app.info", {"from": "python"})

    # Python -> 原生（只发事件，不等结果）
    native.emit("app.event", {"value": 1})

    # 原生 -> Python（原生通过 PythonNative.call 调这个 handler）
    def add(args):
        return {"sum": args.get("a", 0) + args.get("b", 0)}

    native.register("py.add", add)

协议统一为 JSON:
    Python -> 原生: native.call(topic, payload) -> 原生 {ok, result} envelope
    原生 -> Python: PythonNative.call(session, "py.add", argsJson) -> {ok, result}
"""

import json
import threading

_HANDLERS = {}
_local = threading.local()


def _current_session():
    return getattr(_local, "session_id", "__default__") or "__default__"


def _set_current_session(session_id):
    _local.session_id = session_id or "__default__"

_PLATFORM = "unknown"

try:
    # Android / Chaquopy：Python 直接调用 public static Java 方法。
    from java import jclass

    _Bridge = jclass("capacitorpython.PythonBridge")
    _PLATFORM = "android"

    def _native_call(topic, payload_json, timeout_ms):
        return _Bridge.nativeCall(topic, payload_json, int(timeout_ms))

    def _native_emit(topic, payload_json):
        _Bridge.nativeEmit(topic, payload_json)

except Exception:  # noqa: BLE001 - iOS 没有 java 模块，正常走下一分支
    try:
        # iOS：PythonShim 注册的 C 模块。
        import capython_bridge as _Bridge

        _PLATFORM = "ios"

        def _native_call(topic, payload_json, timeout_ms):
            return _Bridge.call(topic, payload_json, int(timeout_ms))

        def _native_emit(topic, payload_json):
            _Bridge.post(topic, payload_json)

    except Exception:  # noqa: BLE001 - Web/Pyodide 或引擎未初始化
        _Bridge = None

        def _native_call(topic, payload_json, timeout_ms):
            raise RuntimeError("PY_NATIVE_BRIDGE_UNAVAILABLE")

        def _native_emit(topic, payload_json):
            raise RuntimeError("PY_NATIVE_BRIDGE_UNAVAILABLE")


def register(name, handler):
    """注册一个供原生调用的 Python 函数（只属于当前会话）。handler 接收 dict，返回 JSON 可序列化值。"""
    if not name:
        raise ValueError("native.register: name is required")
    if not callable(handler):
        raise TypeError("native.register: handler must be callable")
    session = _current_session()
    _HANDLERS.setdefault(session, {})[str(name)] = handler
    return handler


def unregister(name):
    session = _current_session()
    _HANDLERS.get(session, {}).pop(str(name), None)


def _dispatch(session_id, name, payload):
    session = session_id or "__default__"
    bucket = _HANDLERS.get(session)
    if bucket is None:
        # 兼容在会话外注册的全局 handler
        bucket = _HANDLERS.get("__default__", {})
    handler = bucket.get(str(name))
    if handler is None:
        raise KeyError("PY_NATIVE_NO_HANDLER: " + str(name))
    return handler(payload)


def call(topic, payload=None, timeout=30.0):
    """调用原生 handler 并等待结果；原生异常会以 RuntimeError 抛回 Python。"""
    raw = _native_call(
        str(topic),
        json.dumps(payload if payload is not None else {}, ensure_ascii=False),
        int(float(timeout) * 1000),
    )
    if raw is None:
        raise RuntimeError("PY_NATIVE_CALL_FAILED: empty response")
    data = json.loads(raw)
    if not isinstance(data, dict) or not data.get("ok"):
        raise RuntimeError(
            "PY_NATIVE_CALL_FAILED: %s: %s"
            % (data.get("type", "NativeError") if isinstance(data, dict) else "NativeError",
               data.get("message", str(data)) if isinstance(data, dict) else str(data))
        )
    return data.get("result")


def emit(topic, payload=None):
    """向原生发一个事件（不等待结果）。"""
    _native_emit(
        str(topic),
        json.dumps(payload if payload is not None else {}, ensure_ascii=False),
    )


def platform():
    return _PLATFORM
