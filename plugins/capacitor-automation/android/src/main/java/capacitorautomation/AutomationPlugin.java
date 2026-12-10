package capacitorautomation;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Base64;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/**
 * Android 自动化插件。
 *
 * 主路径是 AccessibilityService；root/Shizuku 作为特殊按键与 API 29 截屏的后端。
 * 所有动作在急停后立即拒绝。
 */
@CapacitorPlugin(name = "Automation")
public class AutomationPlugin extends Plugin {

    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private static final Object OCR_LOCK = new Object();
    private static volatile TextRecognizer OCR_CLIENT;
    private final Runnable emergencyListener = () -> {
        JSObject event = new JSObject();
        event.put("stopped", true);
        event.put("reason", EmergencyStop.REASON_VOLUME_COMBO);
        notifyListeners("emergencyStop", event);
    };

    @Override
    public void load() {
        EmergencyStop.addListener(emergencyListener);
    }

    @Override
    protected void handleOnDestroy() {
        EmergencyStop.removeListener(emergencyListener);
        executor.shutdownNow();
    }

    @PluginMethod
    public void getCapabilities(PluginCall call) {
        executor.execute(() -> {
            try {
                JSObject out = new JSObject();
                boolean accessibility = isAccessibilityEnabled();
                boolean root = RootShell.isAvailable();
                boolean shizuku = ShizukuShell.isAvailable();
                boolean shizukuAuthorized = ShizukuShell.isAuthorized();
                out.put("platform", "android");
                out.put("accessibility", true);
                out.put("accessibilityEnabled", accessibility);
                out.put("gestures", Build.VERSION.SDK_INT >= Build.VERSION_CODES.N);
                out.put("overlay", Settings.canDrawOverlays(getContext()));
                out.put("screenshot", root || shizukuAuthorized);
                out.put("ocr", true);
                out.put("root", root);
                out.put("shizuku", shizuku);
                out.put("shizukuAuthorized", shizukuAuthorized);
                out.put("keyInjection", root ? "root" : shizukuAuthorized ? "shizuku" : "accessibility");
                out.put("emergencyStop", true);
                out.put("sdkInt", Build.VERSION.SDK_INT);
                call.resolve(out);
            } catch (Throwable error) {
                call.reject("CAPABILITIES_FAILED: " + error.getMessage(), String.valueOf(error.getMessage()));
            }
        });
    }

    @PluginMethod
    public void isAccessibilityEnabled(PluginCall call) {
        JSObject out = new JSObject();
        out.put("enabled", isAccessibilityEnabled());
        call.resolve(out);
    }

    @PluginMethod
    public void openAccessibilitySettings(PluginCall call) {
        try {
            Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(intent);
            call.resolve();
        } catch (Throwable error) {
            call.reject("OPEN_SETTINGS_FAILED: " + error.getMessage(), String.valueOf(error.getMessage()));
        }
    }

    @PluginMethod
    public void openOverlaySettings(PluginCall call) {
        try {
            Intent intent = new Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getContext().getPackageName())
            );
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(intent);
            call.resolve();
        } catch (Throwable error) {
            call.reject("OPEN_SETTINGS_FAILED: " + error.getMessage(), String.valueOf(error.getMessage()));
        }
    }

    @PluginMethod
    public void requestShizukuPermission(PluginCall call) {
        Activity activity = getActivity();
        if (activity == null) {
            call.reject("NO_ACTIVITY");
            return;
        }
        activity.runOnUiThread(() -> ShizukuShell.requestPermission(activity));
        JSObject out = new JSObject();
        out.put("granted", ShizukuShell.isAuthorized());
        call.resolve(out);
    }

    @PluginMethod
    public void isRootAvailable(PluginCall call) {
        executor.execute(() -> {
            JSObject out = new JSObject();
            out.put("available", RootShell.isAvailable());
            call.resolve(out);
        });
    }

    @PluginMethod
    public void getScreenInfo(PluginCall call) {
        try {
            WindowManager wm = (WindowManager) getContext().getSystemService(Context.WINDOW_SERVICE);
            DisplayMetrics metrics = new DisplayMetrics();
            wm.getDefaultDisplay().getRealMetrics(metrics);
            JSObject out = new JSObject();
            out.put("width", metrics.widthPixels);
            out.put("height", metrics.heightPixels);
            out.put("density", metrics.density);
            out.put("rotation", wm.getDefaultDisplay().getRotation());
            call.resolve(out);
        } catch (Throwable error) {
            call.reject("SCREEN_INFO_FAILED: " + error.getMessage(), String.valueOf(error.getMessage()));
        }
    }

    @PluginMethod
    public void dumpTree(PluginCall call) {
        if (blocked(call)) return;
        final int maxDepth = call.getInt("maxDepth", 30);
        final int maxNodes = call.getInt("maxNodes", 2000);
        final boolean visibleOnly = Boolean.TRUE.equals(call.getBoolean("visibleOnly", true));
        executor.execute(() -> {
            try {
                JSONObject tree = withService(service ->
                    service.dumpTree(maxDepth, maxNodes, visibleOnly), 10000);
                call.resolve(new JSObject(tree.toString()));
            } catch (Throwable error) {
                call.reject("DUMP_TREE_FAILED: " + error.getMessage(), String.valueOf(error.getMessage()));
            }
        });
    }

    @PluginMethod
    public void find(PluginCall call) {
        if (blocked(call)) return;
        final String text = call.getString("text");
        final String id = call.getString("id");
        final String description = call.getString("description");
        final String className = call.getString("className");
        final boolean exact = Boolean.TRUE.equals(call.getBoolean("exact", false));
        executor.execute(() -> {
            try {
                List<JSONObject> list = withService(service -> {
                    List<android.view.accessibility.AccessibilityNodeInfo> nodes =
                        service.findNodes(text, id, description, className, exact);
                    List<JSONObject> result = new java.util.ArrayList<>();
                    for (android.view.accessibility.AccessibilityNodeInfo node : nodes) {
                        AutomationAccessibilityService.AutomationNodeInfo info = service.nodeInfo(node);
                        if (info != null) result.add(info.toJson());
                    }
                    return result;
                }, 8000);
                JSArray array = new JSArray();
                for (JSONObject node : list) array.put(node);
                JSObject out = new JSObject();
                out.put("nodes", array);
                call.resolve(out);
            } catch (Throwable error) {
                call.reject("FIND_FAILED: " + error.getMessage(), String.valueOf(error.getMessage()));
            }
        });
    }

    @PluginMethod
    public void tap(PluginCall call) {
        if (blocked(call)) return;
        final int x = call.getInt("x", -1);
        final int y = call.getInt("y", -1);
        if (x < 0 || y < 0) {
            call.reject("INVALID_ARGUMENT: x/y 必填", "INVALID_ARGUMENT");
            return;
        }
        executor.execute(() -> {
            try {
                boolean ok = withService(service -> service.tap(x, y), 5000);
                if (!ok) ok = privilegedTap(x, y);
                if (!ok) throw new IllegalStateException("tap 失败：无障碍或 root/Shizuku 不可用");
                call.resolve();
            } catch (Throwable error) {
                call.reject("TAP_FAILED: " + error.getMessage(), String.valueOf(error.getMessage()));
            }
        });
    }

    @PluginMethod
    public void tapOn(PluginCall call) {
        if (blocked(call)) return;
        final String text = call.getString("text");
        final String id = call.getString("id");
        final String description = call.getString("description");
        final String className = call.getString("className");
        final boolean exact = Boolean.TRUE.equals(call.getBoolean("exact", false));
        final int index = call.getInt("index", 0);
        executor.execute(() -> {
            try {
                TapAttempt attempt = withService(service -> {
                    List<android.view.accessibility.AccessibilityNodeInfo> nodes =
                        service.findNodes(text, id, description, className, exact);
                    TapAttempt result = new TapAttempt();
                    if (nodes.isEmpty()) {
                        return result;
                    }
                    android.view.accessibility.AccessibilityNodeInfo node =
                        nodes.get(Math.max(0, Math.min(index, nodes.size() - 1)));
                    result.info = service.nodeInfo(node);
                    result.tapped = service.tapNode(node);
                    return result;
                }, 8000);
                // 注意：root fallback 必须在 withService 外执行，不能阻塞无障碍主线程。
                if (!attempt.tapped && attempt.info != null) {
                    attempt.tapped = privilegedTap(
                        attempt.info.bounds.centerX(),
                        attempt.info.bounds.centerY()
                    );
                }
                JSObject out = new JSObject();
                out.put("tapped", attempt.tapped);
                if (attempt.info != null) out.put("node", attempt.info.toJson());
                call.resolve(out);
            } catch (Throwable error) {
                call.reject("TAP_ON_FAILED: " + error.getMessage(), String.valueOf(error.getMessage()));
            }
        });
    }

    @PluginMethod
    public void swipe(PluginCall call) {
        if (blocked(call)) return;
        final int fromX = call.getInt("fromX", -1);
        final int fromY = call.getInt("fromY", -1);
        final int toX = call.getInt("toX", -1);
        final int toY = call.getInt("toY", -1);
        final long duration = call.getInt("durationMs", 300);
        if (fromX < 0 || fromY < 0 || toX < 0 || toY < 0) {
            call.reject("INVALID_ARGUMENT: fromX/fromY/toX/toY 必填", "INVALID_ARGUMENT");
            return;
        }
        executor.execute(() -> {
            try {
                boolean ok = withService(
                    service -> service.swipe(fromX, fromY, toX, toY, duration), 5000);
                if (!ok) ok = privilegedSwipe(fromX, fromY, toX, toY, duration);
                if (!ok) throw new IllegalStateException("swipe 失败：无障碍或 root/Shizuku 不可用");
                call.resolve();
            } catch (Throwable error) {
                call.reject("SWIPE_FAILED: " + error.getMessage(), String.valueOf(error.getMessage()));
            }
        });
    }

    @PluginMethod
    public void longPress(PluginCall call) {
        if (blocked(call)) return;
        final int x = call.getInt("x", -1);
        final int y = call.getInt("y", -1);
        final long duration = call.getInt("durationMs", 600);
        if (x < 0 || y < 0) {
            call.reject("INVALID_ARGUMENT: x/y 必填", "INVALID_ARGUMENT");
            return;
        }
        executor.execute(() -> {
            try {
                boolean ok = withService(service -> service.longPress(x, y, duration), 5000);
                if (!ok) throw new IllegalStateException("longPress 失败");
                call.resolve();
            } catch (Throwable error) {
                call.reject("LONG_PRESS_FAILED: " + error.getMessage(), String.valueOf(error.getMessage()));
            }
        });
    }

    @PluginMethod
    public void text(PluginCall call) {
        if (blocked(call)) return;
        final String value = call.getString("text", "");
        executor.execute(() -> {
            try {
                boolean ok = withService(service -> service.setText(value), 5000);
                String backend = ok ? "accessibility" : "";
                if (!ok) {
                    // WebView/自绘输入框有时不支持 ACTION_SET_TEXT：退回 root/Shizuku 的 input text。
                    // 先按 End + Backspace 清掉已有文本，避免 input text 变成追加。
                    String current = null;
                    try {
                        current = withService(service -> service.editableText(), 3000);
                    } catch (Throwable ignored) {
                        // 无法读取时直接尝试追加
                    }
                    StringBuilder command = new StringBuilder();
                    // WebView 不会可靠地暴露 FOCUS_INPUT，无法知道当前输入框文本长度；
                    // 固定发送足够多的 Backspace，确保清空当前焦点输入框（不会影响其它窗口）。
                    command.append("input keyevent 123;");
                    int deletes = 40;
                    if (current != null && current.length() > 0) {
                        deletes = Math.min(60, current.length() + 8);
                    }
                    for (int i = 0; i < deletes; i++) {
                        command.append("input keyevent 67;");
                    }
                    String escaped = value.replace("'", "'\\''").replace(" ", "%s");
                    command.append("input text '").append(escaped).append("'");
                    String cmd = command.toString();
                    if (RootShell.isAvailable()) {
                        ok = RootShell.exec(cmd, 25000).code == 0;
                        if (ok) backend = "root";
                    } else if (ShizukuShell.isAuthorized()) {
                        ok = ShizukuShell.exec(cmd, 25000).code == 0;
                        if (ok) backend = "shizuku";
                    }
                }
                JSObject out = new JSObject();
                out.put("ok", ok);
                if (ok) out.put("backend", backend);
                call.resolve(out);
            } catch (Throwable error) {
                call.reject("TEXT_FAILED: " + error.getMessage(), String.valueOf(error.getMessage()));
            }
        });
    }

    @PluginMethod
    public void key(PluginCall call) {
        if (blocked(call)) return;
        final String name = call.getString("name", "").trim().toLowerCase();
        executor.execute(() -> {
            try {
                String backend = injectKey(name);
                JSObject out = new JSObject();
                out.put("backend", backend);
                call.resolve(out);
            } catch (Throwable error) {
                call.reject("KEY_FAILED: " + error.getMessage(), String.valueOf(error.getMessage()));
            }
        });
    }

    @PluginMethod
    public void shell(PluginCall call) {
        if (blocked(call)) return;
        final String command = call.getString("command", "");
        final String backend = call.getString("backend", "auto");
        final long timeoutMs = Math.max(1000, Math.min(120000, call.getInt("timeoutMs", 15000)));
        if (command.isEmpty()) {
            call.reject("INVALID_ARGUMENT: command 不能为空", "INVALID_ARGUMENT");
            return;
        }
        executor.execute(() -> {
            try {
                if ("root".equals(backend)) {
                    if (!RootShell.isAvailable()) throw new IllegalStateException("root 不可用");
                    RootShell.Result r = RootShell.exec(command, timeoutMs);
                    resolveShell(call, "root", r.code, r.stdout, r.stderr, r.timedOut);
                    return;
                }
                if ("shizuku".equals(backend)) {
                    if (!ShizukuShell.isAuthorized()) throw new IllegalStateException("Shizuku 未授权");
                    ShizukuShell.Result r = ShizukuShell.exec(command, timeoutMs);
                    resolveShell(call, "shizuku", r.code, r.stdout, r.stderr, r.timedOut);
                    return;
                }
                if (RootShell.isAvailable()) {
                    RootShell.Result r = RootShell.exec(command, timeoutMs);
                    resolveShell(call, "root", r.code, r.stdout, r.stderr, r.timedOut);
                } else if (ShizukuShell.isAuthorized()) {
                    ShizukuShell.Result r = ShizukuShell.exec(command, timeoutMs);
                    resolveShell(call, "shizuku", r.code, r.stdout, r.stderr, r.timedOut);
                } else {
                    call.reject("SHELL_UNAVAILABLE: 需要 root 或已授权的 Shizuku", "SHELL_UNAVAILABLE");
                }
            } catch (Throwable error) {
                call.reject("SHELL_FAILED: " + error.getMessage(), String.valueOf(error.getMessage()));
            }
        });
    }

    private void resolveShell(
        PluginCall call,
        String backend,
        int code,
        String stdout,
        String stderr,
        boolean timedOut
    ) throws Exception {
        JSObject out = new JSObject();
        out.put("code", code);
        out.put("stdout", stdout == null ? "" : stdout);
        out.put("stderr", stderr == null ? "" : stderr);
        out.put("backend", backend);
        out.put("timedOut", timedOut);
        call.resolve(out);
    }

    @PluginMethod
    public void screenshot(PluginCall call) {
        if (blocked(call)) return;
        executor.execute(() -> {
            try {
                JSObject shot = captureScreen();
                call.resolve(shot);
            } catch (Throwable error) {
                call.reject("SCREENSHOT_FAILED: " + error.getMessage(), String.valueOf(error.getMessage()));
            }
        });
    }

    @PluginMethod
    public void ocr(PluginCall call) {
        if (blocked(call)) return;
        final String base64 = call.getString("base64");
        final int maxWidth = Math.max(240, call.getInt("maxWidth", 540));
        final JSObject region = call.getObject("region");
        executor.execute(() -> {
            long started = System.currentTimeMillis();
            long screenshotMs = 0;
            try {
                Bitmap bitmap;
                if (base64 != null && !base64.isEmpty()) {
                    byte[] bytes = Base64.decode(base64, Base64.DEFAULT);
                    bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                } else {
                    Captured captured = captureBitmap();
                    screenshotMs = System.currentTimeMillis() - started;
                    bitmap = captured.bitmap;
                }
                if (bitmap == null) {
                    throw new IllegalStateException("图片解码失败");
                }
                int offsetX = 0;
                int offsetY = 0;
                if (region != null) {
                    int x = Math.max(0, region.getInteger("x", 0));
                    int y = Math.max(0, region.getInteger("y", 0));
                    int w = Math.max(1, Math.min(bitmap.getWidth() - x, region.getInteger("width", bitmap.getWidth())));
                    int h = Math.max(1, Math.min(bitmap.getHeight() - y, region.getInteger("height", bitmap.getHeight())));
                    bitmap = Bitmap.createBitmap(bitmap, x, y, w, h);
                    offsetX = x;
                    offsetY = y;
                }
                float scale = 1f;
                if (bitmap.getWidth() > maxWidth) {
                    scale = maxWidth / (float) bitmap.getWidth();
                    int targetHeight = Math.max(1, Math.round(bitmap.getHeight() * scale));
                    bitmap = Bitmap.createScaledBitmap(bitmap, maxWidth, targetHeight, true);
                }
                long ocrStart = System.currentTimeMillis();
                Text result;
                synchronized (OCR_LOCK) {
                    result = Tasks.await(
                        recognizer().process(InputImage.fromBitmap(bitmap, 0)),
                        30,
                        TimeUnit.SECONDS
                    );
                }
                long ocrMs = System.currentTimeMillis() - ocrStart;
                JSArray blocks = new JSArray();
                for (Text.TextBlock block : result.getTextBlocks()) {
                    Rect bounds = block.getBoundingBox();
                    if (bounds == null) continue;
                    JSObject b = new JSObject();
                    b.put("text", block.getText());
                    JSObject box = new JSObject();
                    box.put("x", offsetX + Math.round(bounds.left / scale));
                    box.put("y", offsetY + Math.round(bounds.top / scale));
                    box.put("width", Math.max(1, Math.round(bounds.width() / scale)));
                    box.put("height", Math.max(1, Math.round(bounds.height() / scale)));
                    b.put("bounds", box);
                    b.put("confidence", 1.0);
                    blocks.put(b);
                }
                JSObject timing = new JSObject();
                timing.put("screenshotMs", screenshotMs);
                timing.put("ocrMs", ocrMs);
                timing.put("totalMs", System.currentTimeMillis() - started);
                timing.put("scale", scale);
                JSObject out = new JSObject();
                out.put("text", result.getText());
                out.put("blocks", blocks);
                out.put("timings", timing);
                call.resolve(out);
            } catch (Throwable error) {
                call.reject("OCR_FAILED: " + error.getMessage(), String.valueOf(error.getMessage()));
            }
        });
    }

    @PluginMethod
    public void isEmergencyStopped(PluginCall call) {
        JSObject out = new JSObject();
        out.put("stopped", EmergencyStop.isStopped());
        call.resolve(out);
    }

    @PluginMethod
    public void resetEmergencyStop(PluginCall call) {
        EmergencyStop.reset();
        JSObject out = new JSObject();
        out.put("stopped", false);
        call.resolve(out);
    }

    @PluginMethod
    public void emergencyStop(PluginCall call) {
        EmergencyStop.requestStop("api");
        call.resolve();
    }

    // ------------------------------------------------------------------ helpers

    private static TextRecognizer recognizer() {
        TextRecognizer client = OCR_CLIENT;
        if (client == null) {
            synchronized (OCR_LOCK) {
                client = OCR_CLIENT;
                if (client == null) {
                    client = TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build());
                    OCR_CLIENT = client;
                }
            }
        }
        return client;
    }

    private boolean blocked(PluginCall call) {
        if (EmergencyStop.isStopped()) {
            call.reject("EMERGENCY_STOPPED: 自动化已急停，请先 resetEmergencyStop()", "EMERGENCY_STOPPED");
            return true;
        }
        return false;
    }

    private boolean isAccessibilityEnabled() {
        Context context = getContext();
        int enabled = Settings.Secure.getInt(
            context.getContentResolver(),
            Settings.Secure.ACCESSIBILITY_ENABLED,
            0
        );
        if (enabled != 1) return false;
        String services = Settings.Secure.getString(
            context.getContentResolver(),
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        );
        if (services == null) return false;
        String expected = context.getPackageName() + "/capacitorautomation.AutomationAccessibilityService";
        return services.contains(expected);
    }

    private <T> T withService(ServiceTask<T> task, long timeoutMs) throws Exception {
        AutomationAccessibilityService service = AutomationAccessibilityService.getInstance();
        if (service == null) {
            throw new IllegalStateException("无障碍服务未开启");
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return task.run(service);
        }
        FutureTask<T> future = new FutureTask<>((Callable<T>) () -> task.run(service));
        mainHandler.post(future);
        return future.get(timeoutMs, TimeUnit.MILLISECONDS);
    }

    private interface ServiceTask<T> {
        T run(AutomationAccessibilityService service) throws Exception;
    }

    private static final class TapAttempt {
        boolean tapped;
        AutomationAccessibilityService.AutomationNodeInfo info;
    }

    private boolean privilegedTap(int x, int y) {
        return runPrivileged("input tap " + x + " " + y, 5000) == 0;
    }

    private boolean privilegedSwipe(int x1, int y1, int x2, int y2, long duration) {
        return runPrivileged(
            "input swipe " + x1 + " " + y1 + " " + x2 + " " + y2 + " " + Math.max(50, duration),
            8000
        ) == 0;
    }

    private int runPrivileged(String command, long timeoutMs) {
        RootShell.Result root = RootShell.isAvailable()
            ? RootShell.exec(command, timeoutMs)
            : new RootShell.Result(-1, "", "root unavailable", false);
        if (root.code == 0) return 0;
        if (ShizukuShell.isAuthorized()) {
            ShizukuShell.Result shizuku = ShizukuShell.exec(command, timeoutMs);
            return shizuku.code;
        }
        return -1;
    }

    private String injectKey(String name) {
        if (name.isEmpty()) {
            throw new IllegalArgumentException("name 不能为空");
        }
        if (name.equals("back") || name.equals("home") || name.equals("recents") || name.equals("notifications")) {
            boolean ok = false;
            try {
                ok = withService(service -> service.globalAction(name), 3000);
            } catch (Throwable ignored) {
                // 无障碍不可用时继续走 root/Shizuku
            }
            if (ok) return "accessibility";
        }
        int code = keyCode(name);
        if (code <= 0) {
            throw new IllegalArgumentException("不支持的按键：" + name);
        }
        boolean root = RootShell.isAvailable();
        if (root) {
            RootShell.Result r = RootShell.exec("input keyevent " + code, 5000);
            if (r.code == 0) return "root";
        }
        if (ShizukuShell.isAuthorized()) {
            ShizukuShell.Result r = ShizukuShell.exec("input keyevent " + code, 5000);
            if (r.code == 0) return "shizuku";
        }
        throw new IllegalStateException("没有可用的按键注入后端");
    }

    private int keyCode(String name) {
        switch (name) {
            case "enter":
                return 66;
            case "tab":
                return 61;
            case "escape":
            case "esc":
                return 111;
            case "space":
                return 62;
            case "backspace":
                return 67;
            case "delete":
            case "del":
                return 112;
            case "up":
                return 19;
            case "down":
                return 20;
            case "left":
                return 21;
            case "right":
                return 22;
            case "home":
                return 3;
            case "end":
                return 123;
            case "pageup":
                return 92;
            case "pagedown":
                return 93;
            case "power":
                return 26;
            case "volume_up":
                return 24;
            case "volume_down":
                return 25;
            default:
                if (name.matches("f([1-9]|1[0-2])")) {
                    return 130 + Integer.parseInt(name.substring(1));
                }
                return -1;
        }
    }

    private JSObject captureScreen() throws Exception {
        Captured captured = captureBitmap();
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        captured.bitmap.compress(Bitmap.CompressFormat.PNG, 100, png);
        byte[] bytes = png.toByteArray();
        JSObject out = new JSObject();
        out.put("format", "png");
        out.put("width", captured.bitmap.getWidth());
        out.put("height", captured.bitmap.getHeight());
        out.put("base64", Base64.encodeToString(bytes, Base64.NO_WRAP));
        out.put("path", captured.path);
        return out;
    }

    private static final class Captured {
        final Bitmap bitmap;
        final String path;

        Captured(Bitmap bitmap, String path) {
            this.bitmap = bitmap;
            this.path = path;
        }
    }

    /**
     * 直接读取 screencap 的 raw RGBA，避免 PNG 编码/解码开销。
     * raw 头是 12 字节小端：width, height, format，后面是 width*height*4。
     */
    private Captured captureBitmap() throws Exception {
        File raw = new File(getContext().getCacheDir(), "automation-screen.raw");
        int rawCode = runPrivileged("screencap " + raw.getAbsolutePath(), 10000);
        if (rawCode == 0 && raw.exists() && raw.length() > 12) {
            byte[] bytes = readFile(raw);
            ByteBuffer header = ByteBuffer.wrap(bytes, 0, 12).order(ByteOrder.LITTLE_ENDIAN);
            int width = header.getInt();
            int height = header.getInt();
            int format = header.getInt();
            long pixels = (long) width * height * 4L;
            if (width > 0 && height > 0 && format > 0 && bytes.length >= 12 + pixels) {
                Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                ByteBuffer data = ByteBuffer.wrap(bytes, 12, (int) pixels);
                bitmap.copyPixelsFromBuffer(data);
                return new Captured(bitmap, raw.getAbsolutePath());
            }
        }
        // raw 不可用时退回 PNG。
        File file = new File(getContext().getCacheDir(), "automation-screen.png");
        int code = runPrivileged("screencap -p " + file.getAbsolutePath(), 12000);
        if (code != 0 || !file.exists() || file.length() == 0) {
            throw new IllegalStateException("截屏失败：需要 root 或已授权的 Shizuku");
        }
        Bitmap bitmap = BitmapFactory.decodeFile(file.getAbsolutePath());
        if (bitmap == null) {
            throw new IllegalStateException("截屏 PNG 解码失败");
        }
        return new Captured(bitmap, file.getAbsolutePath());
    }

    private static byte[] readFile(File file) throws Exception {
        try (FileInputStream input = new FileInputStream(file);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int n;
            while ((n = input.read(buffer)) >= 0) {
                output.write(buffer, 0, n);
            }
            return output.toByteArray();
        }
    }
}
