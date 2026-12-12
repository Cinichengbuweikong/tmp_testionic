package com.myapp.testionic;

import android.content.Context;
import android.util.Log;

import org.json.JSONObject;

import capacitorpython.PythonNative;

/**
 * Python <-> App 原生双向调用示例。
 *
 * <p>触发：{@code adb shell am start -n com.myapp.testionic/.MainActivity --es pyNative 1}
 * （Activity 是 singleTask，走 onNewIntent）。
 *
 * <p>流程：
 * <ol>
 *   <li>原生注册 handler {@code app.info}；</li>
 *   <li>Python 里注册 {@code py.add}/{@code py.info}，然后 {@code native.call("app.info")}；</li>
 *   <li>原生 {@code PythonNative.call("py.add")} / {@code call("py.info")} 拿结果；</li>
 *   <li>logcat 输出 {@code PY_NATIVE_RESULT {"ok":true,...}}。</li>
 * </ol>
 */
public final class PythonNativeDemo {

    private static final String TAG = "PY_NATIVE";
    private static volatile boolean started;

    private PythonNativeDemo() {}

    public static void start(Context context) {
        if (started) {
            return;
        }
        started = true;
        Context appContext = context.getApplicationContext();
        new Thread(() -> run(appContext), "py-native-demo").start();
    }

    private static void run(Context context) {
        try {
            PythonNative.initialize(context);
            PythonNative.registerHandler("app.info", payload -> {
                // handler 在 Python 调用线程上执行；返回 JSON 值（不是 envelope）。
                return "{\"message\":\"hello-from-native\"}";
            });

            String sessionId = PythonNative.createSession(context, "py-native-demo");
            String script = String.join("\n",
                    "import json",
                    "import capython.native as native",
                    "_call_result = None",
                    "def _add(args):",
                    "    return {'sum': args.get('a', 0) + args.get('b', 0)}",
                    "def _info(args):",
                    "    return {'pythonToNative': _call_result}",
                    "native.register('py.add', _add)",
                    "native.register('py.info', _info)",
                    "_call_result = native.call('app.info', {'from': 'python'})",
                    "print('PY_NATIVE_READY ' + json.dumps(_call_result))",
                    "");

            String execJson = PythonNative.execBlocking(sessionId, script, 120_000);
            JSONObject exec = new JSONObject(execJson);
            if (!exec.optBoolean("ok", false)) {
                throw new IllegalStateException("exec failed: " + execJson);
            }

            String infoJson = PythonNative.call(sessionId, "py.info", "{}", 30_000);
            JSONObject info = new JSONObject(infoJson);
            if (!info.optBoolean("ok", false)) {
                throw new IllegalStateException("py.info failed: " + infoJson);
            }

            String addJson = PythonNative.call(sessionId, "py.add", "{\"a\":2,\"b\":3}", 30_000);
            JSONObject add = new JSONObject(addJson);
            if (!add.optBoolean("ok", false)) {
                throw new IllegalStateException("py.add failed: " + addJson);
            }

            JSONObject result = new JSONObject();
            result.put("ok", true);
            result.put("pythonToNative", info.getJSONObject("result").opt("pythonToNative"));
            result.put("nativeToPython", add.getJSONObject("result"));
            Log.i(TAG, "PY_NATIVE_RESULT " + result);
        } catch (Throwable error) {
            try {
                JSONObject result = new JSONObject();
                result.put("ok", false);
                result.put("type", error.getClass().getSimpleName());
                result.put("message", String.valueOf(error.getMessage()));
                Log.e(TAG, "PY_NATIVE_RESULT " + result);
            } catch (Exception ignored) {
                Log.e(TAG, "PY_NATIVE_RESULT {\"ok\":false,\"message\":\"unknown\"}");
            }
        }
    }
}
