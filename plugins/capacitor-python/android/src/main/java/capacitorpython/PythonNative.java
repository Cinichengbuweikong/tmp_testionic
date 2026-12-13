package capacitorpython;

import android.content.Context;
import android.util.Base64;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * 给 **App 原生代码（Java/Kotlin）** 用的 capacitor-python facade。
 *
 * <p>Python 侧对应 API 见 `capython/native.py`：
 *
 * <pre>
 * // Python -> 原生
 * PythonNative.registerHandler("app.info", payload -> "{\"message\":\"hello\"}");
 * // Python 侧: native.call("app.info", {...}) -> {"message":"hello"}
 *
 * // 原生 -> Python
 * PythonNative.registerHandler 之外，Python 侧:
 *   native.register("py.add", lambda args: {"sum": args["a"] + args["b"]})
 * String json = PythonNative.call(sessionId, "py.add", "{\"a\":2,\"b\":3}", 30000);
 * // json = {"ok":true,"result":{"sum":5}}
 * </pre>
 *
 * <p>所有方法都是**阻塞**的（内部切到 Python 执行线程），不要在 Android 主线程调用；
 * 在后台线程/协程里调用。初始化/会话创建失败会抛 RuntimeException。
 */
public final class PythonNative {

    /** Python 侧 native.call() 调用的原生 handler；返回值必须是 JSON 字符串。 */
    public interface NativeHandler {
        String handle(String payloadJson) throws Exception;
    }

    /** Python 侧 native.emit() 调用的原生事件监听。 */
    public interface NativeListener {
        void onNativeEvent(String topic, String payloadJson);
    }

    /** 异步执行的结果回调（回调线程是 Python 执行线程）。 */
    public interface ResultListener {
        void onResult(String json);

        void onError(String message);
    }

    private static volatile boolean keepSessionsOnBridgeDestroy = false;

    private PythonNative() {}

    // ---------------------------------------------------------------- lifecycle

    /**
     * 启动解释器（幂等），返回 CPython 版本。会阻塞到 Chaquopy 初始化完成。
     */
    public static String initialize(Context context) {
        Context appContext = context.getApplicationContext();
        return await(120, TimeUnit.SECONDS, () -> {
            PythonEngine.ensureStarted(appContext);
            return PythonEngine.pythonVersion();
        });
    }

    public static String createSession(Context context, String name) {
        Context appContext = context.getApplicationContext();
        return await(60, TimeUnit.SECONDS, () -> {
            PythonEngine.ensureStarted(appContext);
            return PythonEngine.createSession(name).id;
        });
    }

    /**
     * 原生持有会话时调用：Activity 销毁不 terminateAll，只摘掉插件自己的输出 sink。
     * 默认 false（和旧行为一致）。
     */
    public static void setKeepSessionsOnBridgeDestroy(boolean keep) {
        keepSessionsOnBridgeDestroy = keep;
    }

    public static boolean shouldKeepSessionsOnBridgeDestroy() {
        return keepSessionsOnBridgeDestroy;
    }

    // ---------------------------------------------------------------- native -> Python

    /**
     * 执行 Python 代码并等待，返回 runtime 的 JSON：`{ok,result?}` / `{ok:false,type,message,traceback}`。
     */
    public static String execBlocking(String sessionId, String code, long timeoutMs) {
        Future<String> future = PythonEngine.EXECUTOR.submit(
                () -> PythonEngine.run(sessionId, code).toString());
        return get(future, timeoutMs);
    }

    /** 异步执行；结果通过 listener 返回。 */
    public static void execAsync(String sessionId, String code, long timeoutMs, ResultListener listener) {
        PythonEngine.EXECUTOR.execute(() -> {
            try {
                String json = execBlocking(sessionId, code, timeoutMs);
                listener.onResult(json);
            } catch (Throwable error) {
                listener.onError(String.valueOf(error.getMessage()));
            }
        });
    }

    /**
     * 调用 Python 侧 `native.register(name, fn)` 注册的函数，返回 `{ok,result}` JSON。
     */
    public static String call(String sessionId, String function, String argsJson, long timeoutMs) {
        Future<String> future = PythonEngine.EXECUTOR.submit(
                () -> PythonEngine.runNative(sessionId, function, argsJson));
        return get(future, timeoutMs);
    }

    /** 向 Python 发一个事件（调用注册的 handler 并丢弃返回值）。 */
    public static void emit(String sessionId, String function, String argsJson) {
        PythonEngine.EXECUTOR.execute(() -> {
            try {
                PythonEngine.runNative(sessionId, function, argsJson);
            } catch (Throwable ignored) {
                // 事件是 fire-and-forget
            }
        });
    }

    /**
     * 双向桥自测：注册原生 handler，Python 调原生；再让原生调 Python 的 py.info / py.add；
     * 另开第二个会话验证 handler 的会话隔离。返回 JSON；插件 nativeDemo 使用。
     */
    public static synchronized String selfTest(Context context) {
        String sessionId = null;
        String secondSessionId = null;
        try {
            initialize(context);
            registerHandler(SELF_TEST_TOPIC, payload -> "{\"message\":\"hello-from-native\"}");
            sessionId = createSession(context, "py-native-demo");
            JSONObject exec = new JSONObject(execBlocking(sessionId, SELF_TEST_SCRIPT, 120_000));
            if (!exec.optBoolean("ok", false)) {
                throw new IllegalStateException("exec failed: " + exec);
            }
            JSONObject info = new JSONObject(call(sessionId, "py.info", "{}", 30_000));
            JSONObject add = new JSONObject(call(sessionId, "py.add", "{\"a\":2,\"b\":3}", 30_000));
            if (!info.optBoolean("ok", false) || !add.optBoolean("ok", false)) {
                throw new IllegalStateException("call failed: info=" + info + " add=" + add);
            }

            // 多会话隔离：A/B 注册同名 who，原生分别调，必须得到 A/B 而不是互相覆盖。
            secondSessionId = createSession(context, "py-native-demo-b");
            JSONObject secondExec = new JSONObject(execBlocking(secondSessionId, SELF_TEST_SECOND_SCRIPT, 60_000));
            if (!secondExec.optBoolean("ok", false)) {
                throw new IllegalStateException("second session exec failed: " + secondExec);
            }
            String whoA = call(sessionId, "who", "{}", 30_000);
            String whoB = call(secondSessionId, "who", "{}", 30_000);
            String a = new JSONObject(whoA).optString("result", "");
            String b = new JSONObject(whoB).optString("result", "");
            if (!"A".equals(a) || !"B".equals(b)) {
                throw new IllegalStateException("session isolation failed: A=" + whoA + " B=" + whoB);
            }

            JSONObject result = new JSONObject();
            result.put("ok", true);
            result.put("pythonToNative", info.getJSONObject("result").opt("pythonToNative"));
            result.put("nativeToPython", add.getJSONObject("result"));
            result.put("multiSession", new JSONObject().put("a", a).put("b", b));
            return result.toString();
        } catch (Throwable error) {
            try {
                JSONObject result = new JSONObject();
                result.put("ok", false);
                result.put("type", error.getClass().getSimpleName());
                result.put("message", String.valueOf(error.getMessage()));
                return result.toString();
            } catch (Exception ignored) {
                return "{\"ok\":false,\"type\":\"Error\",\"message\":\"self-test failed\"}";
            }
        } finally {
            unregisterHandler(SELF_TEST_TOPIC);
            if (sessionId != null) {
                PythonEngine.terminateSession(sessionId);
            }
            if (secondSessionId != null) {
                PythonEngine.terminateSession(secondSessionId);
            }
        }
    }

    private static final String SELF_TEST_TOPIC = "__capython_self_test__";

    private static final String SELF_TEST_SCRIPT = String.join("\n",
            "import json",
            "import capython.native as native",
            "_call_result = None",
            "def _add(args):",
            "    return {'sum': args.get('a', 0) + args.get('b', 0)}",
            "def _info(args):",
            "    return {'pythonToNative': _call_result}",
            "native.register('py.add', _add)",
            "native.register('py.info', _info)",
            "native.register('who', lambda args: 'A')",
            "_call_result = native.call('" + SELF_TEST_TOPIC + "', {'from': 'python'})",
            "print('PY_NATIVE_READY ' + json.dumps(_call_result))",
            "");

    private static final String SELF_TEST_SECOND_SCRIPT = String.join("\n",
            "import capython.native as native",
            "native.register('who', lambda args: 'B')",
            "");

    // ---------------------------------------------------------------- 默认原生 handler

    private static volatile boolean defaultHandlersInstalled;

    /**
     * 安装默认原生 handler（目前是 http.request）。插件 load 时调用；幂等。
     *
     * <p>Python 侧：`native.call("http.request", {"url": "...", "method": "GET"})`。
     * 这是桥的内置能力，不是新的 JS 插件 API。
     */
    public static void installDefaultHandlers() {
        if (defaultHandlersInstalled) {
            return;
        }
        synchronized (PythonNative.class) {
            if (defaultHandlersInstalled) {
                return;
            }
            registerHandler("http.request", PythonNative::httpRequest);
            defaultHandlersInstalled = true;
        }
    }

    /** 阻塞式原生 HTTP（Python 线程调用；只支持 http/https，响应上限 2MB）。 */
    private static String httpRequest(String payloadJson) throws Exception {
        JSONObject args = new JSONObject(
                payloadJson == null || payloadJson.isEmpty() ? "{}" : payloadJson);
        String urlText = args.optString("url", "");
        if (urlText.isEmpty()) {
            throw new IllegalArgumentException("http.request: url is required");
        }
        URL url = new URL(urlText);
        String scheme = url.getProtocol() == null ? "" : url.getProtocol().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            throw new IllegalArgumentException("http.request: only http/https is allowed");
        }
        String method = args.optString("method", "GET").toUpperCase(Locale.ROOT);
        int timeoutMs = Math.max(1_000, Math.min(args.optInt("timeoutMs", 30_000), 60_000));

        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        try {
            connection.setRequestMethod(method);
            connection.setConnectTimeout(timeoutMs);
            connection.setReadTimeout(timeoutMs);
            connection.setInstanceFollowRedirects(true);

            JSONObject headers = args.optJSONObject("headers");
            if (headers != null) {
                java.util.Iterator<String> keys = headers.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    connection.setRequestProperty(key, headers.optString(key, ""));
                }
            }

            byte[] body = null;
            if (args.has("body")) {
                body = args.optString("body", "").getBytes(StandardCharsets.UTF_8);
            } else if (args.has("bodyBase64")) {
                body = Base64.decode(args.optString("bodyBase64", ""), Base64.DEFAULT);
            }
            if (body != null) {
                connection.setDoOutput(true);
                try (OutputStream output = connection.getOutputStream()) {
                    output.write(body);
                }
            }

            int status = connection.getResponseCode();
            InputStream input = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
            byte[] data = readLimited(input, 2 * 1024 * 1024);

            JSONObject result = new JSONObject();
            result.put("status", status);
            result.put("url", url.toString());
            JSONObject responseHeaders = new JSONObject();
            for (Map.Entry<String, List<String>> entry : connection.getHeaderFields().entrySet()) {
                if (entry.getKey() == null) {
                    continue; // 第一项是状态行
                }
                responseHeaders.put(entry.getKey(), String.join(", ", entry.getValue()));
            }
            result.put("headers", responseHeaders);
            // 文本与 base64 都返回：调用方自己决定怎么解释二进制
            result.put("body", new String(data, StandardCharsets.UTF_8));
            result.put("bodyBase64", Base64.encodeToString(data, Base64.NO_WRAP));
            return result.toString();
        } finally {
            connection.disconnect();
        }
    }

    private static byte[] readLimited(InputStream input, int limit) throws IOException {
        if (input == null) {
            return new byte[0];
        }
        try (InputStream stream = input; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[16 * 1024];
            int total = 0;
            int read;
            while ((read = stream.read(buffer)) > 0) {
                total += read;
                if (total > limit) {
                    throw new IOException("http.request: response exceeds " + limit + " bytes");
                }
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        }
    }

    // ---------------------------------------------------------------- Python -> native

    /** 注册 Python 侧 native.call(topic, ...) / native.emit(topic, ...) 的 handler。 */
    public static void registerHandler(String topic, NativeHandler handler) {
        PythonBridge.registerNativeHandler(topic, handler::handle);
    }

    public static void unregisterHandler(String topic) {
        PythonBridge.unregisterNativeHandler(topic);
    }

    /** 监听 Python 侧 native.emit() 的事件。 */
    public static void addNativeListener(NativeListener listener) {
        PythonBridge.addNativeListener(listener::onNativeEvent);
    }

    public static void removeNativeListener(NativeListener listener) {
        PythonBridge.removeNativeListener(listener::onNativeEvent);
    }

    // ---------------------------------------------------------------- helpers

    private interface Task<T> {
        T run() throws Exception;
    }

    private static <T> T await(long timeout, TimeUnit unit, Task<T> task) {
        Future<T> future = PythonEngine.EXECUTOR.submit(task::run);
        try {
            return future.get(timeout, unit);
        } catch (ExecutionException error) {
            Throwable cause = error.getCause() == null ? error : error.getCause();
            throw new RuntimeException(String.valueOf(cause.getMessage()), cause);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("interrupted", interrupted);
        } catch (TimeoutException timeoutError) {
            future.cancel(true);
            throw new RuntimeException("timeout after " + timeout + " " + unit, timeoutError);
        }
    }

    private static String get(Future<String> future, long timeoutMs) {
        try {
            return future.get(Math.max(1, timeoutMs), TimeUnit.MILLISECONDS);
        } catch (ExecutionException error) {
            Throwable cause = error.getCause() == null ? error : error.getCause();
            throw new RuntimeException(String.valueOf(cause.getMessage()), cause);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("interrupted", interrupted);
        } catch (TimeoutException timeoutError) {
            future.cancel(true);
            throw new RuntimeException("timeout after " + timeoutMs + "ms", timeoutError);
        }
    }
}
