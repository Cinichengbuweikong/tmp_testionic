package capacitorpython;

import org.json.JSONObject;
import org.json.JSONTokener;

import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Python ↔ Java ↔ JS 的桥。
 *
 * Python 侧（`capython.runtime`）通过 Chaquopy 的 `jclass` 直接调用这里的**静态方法**：
 *   - `emit(sessionId, stream, text)`：stdout/stderr 实时转发；
 *   - `readLine(sessionId)`：阻塞式读取 stdin（JS 通过 `writeStdin` 把行推进队列）；
 *   - `nativeCall(topic, payload, timeoutMs)`：Python → 原生同步请求，返回 JSON；
 *   - `nativeEmit(topic, payload)`：Python → 原生事件（不等待结果）。
 *
 * 原生 → Python 的入口在 `PythonNative`，它调用 `PythonEngine.runNative()`。
 */
public final class PythonBridge {

    /** 输出回调（由 PythonEngine 安装，最终转到 Capacitor 的 notifyListeners）。 */
    public interface Sink {
        void emit(String sessionId, String stream, String text);
    }

    /** Python 侧 `native.call()` 调用的原生 handler。返回值必须是 JSON 字符串。 */
    public interface NativeHandler {
        String handle(String payloadJson) throws Exception;
    }

    /** Python 侧 `native.emit()` 调用的原生事件监听。 */
    public interface NativeListener {
        void onNativeEvent(String topic, String payloadJson);
    }

    private static final CopyOnWriteArrayList<Sink> SINKS = new CopyOnWriteArrayList<>();
    private static final CopyOnWriteArrayList<NativeListener> NATIVE_LISTENERS = new CopyOnWriteArrayList<>();
    private static final Map<String, NativeHandler> NATIVE_HANDLERS = new ConcurrentHashMap<>();
    private static final Map<String, BlockingQueue<String>> STDIN = new ConcurrentHashMap<>();
    private static final Map<String, Boolean> ACTIVE = new ConcurrentHashMap<>();

    private PythonBridge() {}

    /** 兼容旧调用：设置唯一 sink（会清掉之前的 sink）。新代码建议 addSink/removeSink。 */
    public static void setSink(Sink value) {
        SINKS.clear();
        if (value != null) {
            SINKS.add(value);
        }
    }

    public static void addSink(Sink value) {
        if (value != null) {
            SINKS.addIfAbsent(value);
        }
    }

    public static void removeSink(Sink value) {
        if (value != null) {
            SINKS.remove(value);
        }
    }

    /** Python 侧调用：转发一段输出。 */
    public static void emit(String sessionId, String stream, String text) {
        if (sessionId == null || text == null) {
            return;
        }
        for (Sink sink : SINKS) {
            try {
                sink.emit(sessionId, stream, text);
            } catch (Throwable ignored) {
                // 一个监听者出错不能影响其他监听者/用户代码
            }
        }
    }

    // ---------------------------------------------------------------- Python -> native

    /** 注册原生 handler（由 Python 侧 native.call(topic, ...) 调用）。 */
    public static void registerNativeHandler(String topic, NativeHandler handler) {
        if (topic == null || topic.isEmpty() || handler == null) {
            throw new IllegalArgumentException("topic / handler is required");
        }
        NATIVE_HANDLERS.put(topic, handler);
    }

    public static void unregisterNativeHandler(String topic) {
        if (topic != null) {
            NATIVE_HANDLERS.remove(topic);
        }
    }

    public static void addNativeListener(NativeListener listener) {
        if (listener != null) {
            NATIVE_LISTENERS.addIfAbsent(listener);
        }
    }

    public static void removeNativeListener(NativeListener listener) {
        if (listener != null) {
            NATIVE_LISTENERS.remove(listener);
        }
    }

    /**
     * Python 侧调用（同步）：执行原生 handler 并返回 `{ok,result}` / `{ok:false,type,message}` JSON。
     *
     * <p>handler 在 Python 调用线程上执行；不要做会阻塞很久的主线程工作。
     * timeoutMs 目前只作为协议参数保留（handler 自己负责超时），MVP 不强制。
     */
    public static String nativeCall(String topic, String payloadJson, int timeoutMs) {
        NativeHandler handler = topic == null ? null : NATIVE_HANDLERS.get(topic);
        if (handler == null) {
            return errorJson("NO_HANDLER", "no native handler for topic: " + topic);
        }
        try {
            String result = handler.handle(payloadJson == null || payloadJson.isEmpty() ? "{}" : payloadJson);
            JSONObject out = new JSONObject();
            out.put("ok", true);
            if (result == null) {
                out.put("result", JSONObject.NULL);
            } else {
                try {
                    out.put("result", new JSONTokener(result).nextValue());
                } catch (Exception notJson) {
                    // handler 返回的不是 JSON：按字符串结果处理，避免静默丢数据
                    out.put("result", result);
                }
            }
            return out.toString();
        } catch (Throwable error) {
            return errorJson(error.getClass().getSimpleName(),
                    error.getMessage() == null ? String.valueOf(error) : error.getMessage());
        }
    }

    /** Python 侧调用：发一个原生事件，不等待结果。 */
    public static void nativeEmit(String topic, String payloadJson) {
        String payload = payloadJson == null ? "{}" : payloadJson;
        for (NativeListener listener : NATIVE_LISTENERS) {
            try {
                listener.onNativeEvent(topic, payload);
            } catch (Throwable ignored) {
                // 事件监听失败不能影响 Python
            }
        }
    }

    private static String errorJson(String type, String message) {
        try {
            JSONObject out = new JSONObject();
            out.put("ok", false);
            out.put("type", type);
            out.put("message", message == null ? "" : message);
            return out.toString();
        } catch (Exception impossible) {
            return "{\"ok\":false,\"type\":\"Error\",\"message\":\"native bridge error\"}";
        }
    }

    // ---------------------------------------------------------------- stdin

    public static void registerSession(String sessionId) {
        ACTIVE.put(sessionId, Boolean.TRUE);
        STDIN.computeIfAbsent(sessionId, key -> new LinkedBlockingQueue<>());
    }

    public static void unregisterSession(String sessionId) {
        ACTIVE.remove(sessionId);
        STDIN.remove(sessionId);
    }

    /** JS 侧调用：把一行（不含换行，由 Python 侧补）放进队列。 */
    public static void pushStdin(String sessionId, String line) {
        BlockingQueue<String> queue = STDIN.get(sessionId);
        if (queue != null) {
            queue.add(line);
        }
    }

    /**
     * Python 侧调用（阻塞）：取下一行。
     *
     * @return 一行文本（带 `\n`）；会话结束或超时无输入时返回 null → Python 侧按 EOF 处理
     */
    public static String readLine(String sessionId) {
        BlockingQueue<String> queue = STDIN.get(sessionId);
        if (queue == null) {
            return null;
        }
        // 最多等 30s：既能让 input() 真正"等用户输入"，又不会让被终止的会话永久挂住
        long deadline = System.currentTimeMillis() + 30_000L;
        while (ACTIVE.containsKey(sessionId) && System.currentTimeMillis() < deadline) {
            try {
                String line = queue.poll(200, TimeUnit.MILLISECONDS);
                if (line != null) {
                    return line.endsWith("\n") ? line : line + "\n";
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
        return null;
    }
}
