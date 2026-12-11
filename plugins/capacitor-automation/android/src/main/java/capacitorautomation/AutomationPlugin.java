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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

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
    private volatile ScenarioRun activeScenario;
    private volatile JSObject lastScenarioStatus;
    private final Runnable emergencyListener = () -> {
        ScenarioRun run = activeScenario;
        if (run != null) {
            run.stop("emergency");
        }
        JSObject event = new JSObject();
        event.put("stopped", true);
        event.put("reason", EmergencyStop.REASON_VOLUME_COMBO);
        notifyListeners("emergencyStop", event);
    };

    @Override
    public void load() {
        EmergencyStop.setAppContext(getContext());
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
                out.put("appShell", true);
                JSArray shellBackends = new JSArray();
                if (root) shellBackends.put("root");
                if (shizukuAuthorized) shellBackends.put("shizuku");
                shellBackends.put("app");
                out.put("shellBackends", shellBackends);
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
    public void getForegroundInfo(PluginCall call) {
        if (blocked(call)) return;
        executor.execute(() -> {
            try {
                org.json.JSONObject info = withService(AutomationAccessibilityService::foregroundInfo, 5000);
                call.resolve(new JSObject(info.toString()));
            } catch (Throwable error) {
                call.reject("FOREGROUND_INFO_FAILED: " + error.getMessage(), String.valueOf(error.getMessage()));
            }
        });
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
                if ("app".equals(backend) || "local".equals(backend)) {
                    LocalShell.Result r = LocalShell.exec(command, timeoutMs);
                    resolveShell(call, "app", r.code, r.stdout, r.stderr, r.timedOut);
                    return;
                }
                if (RootShell.isAvailable()) {
                    RootShell.Result r = RootShell.exec(command, timeoutMs);
                    resolveShell(call, "root", r.code, r.stdout, r.stderr, r.timedOut);
                } else if (ShizukuShell.isAuthorized()) {
                    ShizukuShell.Result r = ShizukuShell.exec(command, timeoutMs);
                    resolveShell(call, "shizuku", r.code, r.stdout, r.stderr, r.timedOut);
                } else {
                    // 没有 root/Shizuku 时回退到 App 本地 shell（权限受限，但 shell 永远可用）。
                    LocalShell.Result r = LocalShell.exec(command, timeoutMs);
                    resolveShell(call, "app", r.code, r.stdout, r.stderr, r.timedOut);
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
            try {
                call.resolve(performOcr(base64, maxWidth, region));
            } catch (Throwable error) {
                call.reject("OCR_FAILED: " + error.getMessage(), String.valueOf(error.getMessage()));
            }
        });
    }

    /** 同步 OCR（在插件 executor 或 runner 线程调用）。 */
    private JSObject performOcr(String base64, int maxWidth, JSObject region) throws Exception {
        OcrData data = recognizeOcr(base64, maxWidth, region);
        JSArray blocks = new JSArray();
        for (Text.TextBlock block : data.result.getTextBlocks()) {
            Rect bounds = block.getBoundingBox();
            if (bounds == null) continue;
            JSObject b = new JSObject();
            b.put("text", block.getText());
            JSObject box = new JSObject();
            box.put("x", data.offsetX + Math.round(bounds.left / data.scale));
            box.put("y", data.offsetY + Math.round(bounds.top / data.scale));
            box.put("width", Math.max(1, Math.round(bounds.width() / data.scale)));
            box.put("height", Math.max(1, Math.round(bounds.height() / data.scale)));
            b.put("bounds", box);
            b.put("confidence", 1.0);
            blocks.put(b);
        }
        JSObject timing = new JSObject();
        timing.put("screenshotMs", data.screenshotMs);
        timing.put("ocrMs", data.ocrMs);
        timing.put("totalMs", data.totalMs);
        timing.put("scale", data.scale);
        JSObject out = new JSObject();
        out.put("text", data.result.getText());
        out.put("blocks", blocks);
        out.put("timings", timing);
        return out;
    }

    private static final class OcrData {
        final Text result;
        final int offsetX;
        final int offsetY;
        final float scale;
        final long screenshotMs;
        final long ocrMs;
        final long totalMs;

        OcrData(Text result, int offsetX, int offsetY, float scale, long screenshotMs, long ocrMs, long totalMs) {
            this.result = result;
            this.offsetX = offsetX;
            this.offsetY = offsetY;
            this.scale = scale;
            this.screenshotMs = screenshotMs;
            this.ocrMs = ocrMs;
            this.totalMs = totalMs;
        }
    }

    private OcrData recognizeOcr(String base64, int maxWidth, JSObject region) throws Exception {
        long started = System.currentTimeMillis();
        long screenshotMs = 0;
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
            int x = Math.max(0, Math.min(bitmap.getWidth() - 1, region.getInteger("x", 0)));
            int y = Math.max(0, Math.min(bitmap.getHeight() - 1, region.getInteger("y", 0)));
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
        return new OcrData(result, offsetX, offsetY, scale, screenshotMs, ocrMs, System.currentTimeMillis() - started);
    }

    private static final class OcrCandidate {
        final String text;
        final Rect bounds;

        OcrCandidate(String text, Rect bounds) {
            this.text = text;
            this.bounds = bounds;
        }
    }

    /**
     * 收集所有匹配候选，按阅读顺序（从上到下、从左到右）排序。
     * granularity=line 最稳；block 适合整块文案；element 适合同一行多个相同元素。
     */
    private List<OcrCandidate> collectOcrCandidates(
        OcrData data,
        String query,
        String mode,
        boolean caseSensitive,
        String granularity
    ) {
        List<OcrCandidate> out = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        for (Text.TextBlock block : data.result.getTextBlocks()) {
            if ("block".equals(granularity)) {
                addOcrCandidate(out, seen, data, block.getText(), block.getBoundingBox(), query, mode, caseSensitive);
                continue;
            }
            if (block.getLines().isEmpty()) {
                addOcrCandidate(out, seen, data, block.getText(), block.getBoundingBox(), query, mode, caseSensitive);
                continue;
            }
            for (Text.Line line : block.getLines()) {
                if (!"element".equals(granularity)) {
                    addOcrCandidate(out, seen, data, line.getText(), line.getBoundingBox(), query, mode, caseSensitive);
                } else if (line.getElements().isEmpty()) {
                    addOcrCandidate(out, seen, data, line.getText(), line.getBoundingBox(), query, mode, caseSensitive);
                } else {
                    for (Text.Element element : line.getElements()) {
                        addOcrCandidate(out, seen, data, element.getText(), element.getBoundingBox(), query, mode, caseSensitive);
                    }
                }
            }
        }
        out.sort(Comparator
            .comparingInt((OcrCandidate c) -> c.bounds.top)
            .thenComparingInt(c -> c.bounds.left));
        return out;
    }

    private void addOcrCandidate(
        List<OcrCandidate> out,
        HashSet<String> seen,
        OcrData data,
        String value,
        Rect rawBounds,
        String query,
        String mode,
        boolean caseSensitive
    ) {
        if (value == null || rawBounds == null || !ocrTextMatches(value, query, mode, caseSensitive)) {
            return;
        }
        Rect bounds = new Rect(
            data.offsetX + Math.round(rawBounds.left / data.scale),
            data.offsetY + Math.round(rawBounds.top / data.scale),
            data.offsetX + Math.round(rawBounds.right / data.scale),
            data.offsetY + Math.round(rawBounds.bottom / data.scale)
        );
        String key = value + "@" + bounds.left + "," + bounds.top + "," + bounds.right + "," + bounds.bottom;
        if (seen.add(key)) {
            out.add(new OcrCandidate(value, bounds));
        }
    }

    private boolean ocrTextMatches(String value, String query, String mode, boolean caseSensitive) {
        if (value == null || query == null || query.isEmpty()) return false;
        if ("regex".equals(mode)) {
            int flags = caseSensitive ? 0 : Pattern.CASE_INSENSITIVE;
            return Pattern.compile(query, flags).matcher(value).find();
        }
        if ("exact".equals(mode)) {
            return caseSensitive ? value.equals(query) : value.equalsIgnoreCase(query);
        }
        return caseSensitive ? value.contains(query) : value.toLowerCase().contains(query.toLowerCase());
    }

    @PluginMethod
    public void runScenario(PluginCall call) {
        if (blocked(call)) return;
        JSArray steps = call.getArray("steps");
        if (steps == null || steps.length() == 0) {
            call.reject("SCENARIO_EMPTY: steps 不能为空", "SCENARIO_EMPTY");
            return;
        }
        ScenarioRun current = activeScenario;
        if (current != null && current.isRunning()) {
            call.reject("SCENARIO_RUNNING: 已有场景在运行", "SCENARIO_RUNNING");
            return;
        }
        String name = call.getString("name", "scenario");
        ScenarioRun run = new ScenarioRun(name, steps);
        activeScenario = run;
        run.start();
        JSObject out = new JSObject();
        out.put("started", true);
        out.put("name", name);
        out.put("steps", steps.length());
        call.resolve(out);
    }

    @PluginMethod
    public void stopScenario(PluginCall call) {
        ScenarioRun run = activeScenario;
        if (run != null) {
            run.stop("api");
        }
        JSObject out = new JSObject();
        out.put("stopping", run != null);
        call.resolve(out);
    }

    @PluginMethod
    public void getScenarioStatus(PluginCall call) {
        ScenarioRun run = activeScenario;
        JSObject out;
        if (run != null) {
            out = run.status();
        } else if (lastScenarioStatus != null) {
            out = lastScenarioStatus;
        } else {
            out = new JSObject();
            out.put("running", false);
            out.put("status", "idle");
        }
        call.resolve(out);
    }

    private final class ScenarioRun implements Runnable {
        private final String name;
        private final JSArray steps;
        private final long startedAt = System.currentTimeMillis();
        private volatile Thread thread;
        private volatile boolean stopped;
        private volatile String stopReason;
        private volatile String state = "running";
        private volatile int index;
        private volatile String currentType = "";

        ScenarioRun(String name, JSArray steps) {
            this.name = name;
            this.steps = steps;
        }

        void start() {
            thread = new Thread(this, "automation-scenario");
            thread.setDaemon(true);
            thread.start();
        }

        boolean isRunning() {
            return "running".equals(state);
        }

        void stop(String reason) {
            if (!"running".equals(state)) return;
            stopped = true;
            stopReason = reason;
            Thread t = thread;
            if (t != null) t.interrupt();
            RootShell.killAll();
            ShizukuShell.killAll();
            LocalShell.killAll();
        }

        JSObject status() {
            JSObject out = new JSObject();
            out.put("running", isRunning());
            out.put("name", name);
            out.put("status", state);
            out.put("index", index);
            out.put("total", steps.length());
            out.put("type", currentType);
            out.put("stopReason", stopReason == null ? "" : stopReason);
            out.put("elapsedMs", System.currentTimeMillis() - startedAt);
            return out;
        }

        private boolean ensureRunning() {
            if (!stopped && !EmergencyStop.isStopped()) return true;
            if (EmergencyStop.isStopped() && stopReason == null) {
                stopReason = "emergency";
            }
            if (state.equals("running")) state = "stopped";
            return false;
        }

        private void emit(String event, JSObject data) {
            mainHandler.post(() -> notifyListeners(event, data));
        }

        private void sleepInterruptible(long ms) {
            long end = System.currentTimeMillis() + Math.max(0, ms);
            while (System.currentTimeMillis() < end) {
                if (!ensureRunning()) throw new StoppedException();
                long left = end - System.currentTimeMillis();
                try {
                    Thread.sleep(Math.max(20, Math.min(100, left)));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new StoppedException();
                }
            }
            if (!ensureRunning()) throw new StoppedException();
        }

        @Override
        public void run() {
            JSObject started = new JSObject();
            started.put("name", name);
            started.put("total", steps.length());
            emit("scenarioStarted", started);
            String message = "";
            try {
                for (index = 0; index < steps.length(); index++) {
                    if (!ensureRunning()) throw new StoppedException();
                    JSObject step = new JSObject(steps.getJSONObject(index).toString());
                    currentType = step.optString("type", "");
                    JSObject progress = status();
                    progress.put("message", "开始 " + currentType);
                    emit("scenarioProgress", progress);
                    execute(step);
                }
                if (ensureRunning()) {
                    state = "completed";
                    message = "场景完成";
                }
            } catch (StoppedException e) {
                state = "stopped";
                message = "已停止：" + (stopReason == null ? "api" : stopReason);
            } catch (Throwable e) {
                if (stopped || EmergencyStop.isStopped()) {
                    // 手动 stop 会 interrupt 正在等待的 shell/IO 线程，不能算 failed。
                    state = "stopped";
                    if (stopReason == null) {
                        stopReason = EmergencyStop.isStopped() ? "emergency" : "api";
                    }
                    message = "已停止：" + stopReason;
                } else {
                    state = "failed";
                    message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                }
            } finally {
                if (EmergencyStop.isStopped() && !"completed".equals(state)) {
                    state = "stopped";
                    if (stopReason == null) stopReason = "emergency";
                }
                JSObject finished = status();
                finished.put("message", message);
                lastScenarioStatus = finished;
                // 旧场景线程结束时不能清掉刚刚启动的新场景。
                if (activeScenario == this) {
                    activeScenario = null;
                }
                emit("scenarioFinished", finished);
            }
        }

        private void execute(JSObject step) throws Exception {
            String type = step.optString("type", "");
            switch (type) {
                case "wait": {
                    sleepInterruptible(step.optInt("ms", 500));
                    return;
                }
                case "shell": {
                    String command = step.optString("command", "");
                    if (command.isEmpty()) throw new IllegalArgumentException("shell.command 为空");
                    String backend = step.optString("backend", "auto");
                    long timeout = Math.max(1000, Math.min(120000, step.optInt("timeoutMs", 15000)));
                    int code = runShellCommand(command, backend, timeout);
                    if (!ensureRunning()) throw new StoppedException();
                    if (code != 0 && !step.optBoolean("optional", false)) {
                        throw new IllegalStateException("shell 返回 " + code + "：" + command);
                    }
                    log("shell[" + backend + "] code=" + code + " " + command);
                    return;
                }
                case "findTap": {
                    String text = step.optString("text", "");
                    String id = step.optString("id", "");
                    String description = step.optString("description", "");
                    String className = step.optString("className", "");
                    boolean exact = step.optBoolean("exact", false);
                    int nodeIndex = step.optInt("index", 0);
                    TapAttempt attempt = withService(service -> {
                        List<android.view.accessibility.AccessibilityNodeInfo> nodes =
                            service.findNodes(text, id, description, className, exact);
                        TapAttempt result = new TapAttempt();
                        if (nodes.isEmpty()) return result;
                        android.view.accessibility.AccessibilityNodeInfo node =
                            nodes.get(Math.max(0, Math.min(nodeIndex, nodes.size() - 1)));
                        result.info = service.nodeInfo(node);
                        result.tapped = service.tapNode(node);
                        return result;
                    }, 8000);
                    if (!attempt.tapped && attempt.info != null) {
                        attempt.tapped = privilegedTap(attempt.info.bounds.centerX(), attempt.info.bounds.centerY());
                    }
                    if (!attempt.tapped) {
                        if (step.optBoolean("optional", false)) {
                            log("findTap 未找到可点击节点，optional 跳过");
                            return;
                        }
                        throw new IllegalStateException("findTap 没找到可点击节点");
                    }
                    if (!ensureRunning()) throw new StoppedException();
                    return;
                }
                case "ocrTap": {
                    String query = step.optString("text", "");
                    if (query.isEmpty()) throw new IllegalArgumentException("ocrTap.text 为空");
                    String mode = step.optString("match", "contains");
                    String granularity = step.optString("granularity", "line");
                    boolean caseSensitive = step.optBoolean("caseSensitive", false);
                    boolean optional = step.optBoolean("optional", false);
                    boolean doTap = step.optBoolean("tap", true);
                    int wantedIndex = step.optInt("index", 0);
                    int maxWidth = Math.max(240, step.optInt("maxWidth", 540));
                    int offsetX = step.optInt("offsetX", 0);
                    int offsetY = step.optInt("offsetY", 0);
                    long timeoutMs = Math.max(200, Math.min(30000, step.optInt("timeoutMs", 3000)));
                    long intervalMs = Math.max(100, Math.min(5000, step.optInt("intervalMs", 300)));
                    JSONObject rawRegion = step.optJSONObject("region");
                    JSObject region = rawRegion == null ? null : new JSObject(rawRegion.toString());
                    long deadline = System.currentTimeMillis() + timeoutMs;
                    List<OcrCandidate> matches = new ArrayList<>();
                    int polls = 0;
                    while (true) {
                        if (!ensureRunning()) throw new StoppedException();
                        OcrData data = recognizeOcr(null, maxWidth, region);
                        polls++;
                        matches = collectOcrCandidates(data, query, mode, caseSensitive, granularity);
                        if (!matches.isEmpty()) break;
                        long left = deadline - System.currentTimeMillis();
                        if (left <= 0) break;
                        sleepInterruptible(Math.min(intervalMs, left));
                    }
                    if (matches.isEmpty()) {
                        String detail = "ocrTap 未找到「" + query + "」（" + matches.size() + " 个候选，" + polls + " 次 OCR）";
                        if (optional) {
                            log(detail + "，optional 跳过");
                            return;
                        }
                        throw new IllegalStateException(detail);
                    }
                    int selected = wantedIndex < 0 ? matches.size() + wantedIndex : wantedIndex;
                    if (selected < 0 || selected >= matches.size()) {
                        String detail = "ocrTap 候选越界：index=" + wantedIndex + "，共 " + matches.size() + " 个";
                        if (optional) {
                            log(detail + "，optional 跳过");
                            return;
                        }
                        throw new IllegalStateException(detail);
                    }
                    OcrCandidate candidate = matches.get(selected);
                    int tapX = candidate.bounds.centerX() + offsetX;
                    int tapY = candidate.bounds.centerY() + offsetY;
                    log("ocrTap「" + candidate.text + "」候选 " + matches.size() + "，选 #" + selected
                        + " @" + tapX + "," + tapY + "（" + polls + " 次 OCR）");
                    if (!doTap) return;
                    boolean ok = withService(service -> service.tap(tapX, tapY), 5000);
                    if (!ok) ok = privilegedTap(tapX, tapY);
                    if (!ok) throw new IllegalStateException("ocrTap 点击失败：" + tapX + "," + tapY);
                    if (!ensureRunning()) throw new StoppedException();
                    return;
                }
                case "tap": {
                    int x = step.optInt("x", -1);
                    int y = step.optInt("y", -1);
                    if (x < 0 || y < 0) throw new IllegalArgumentException("tap 坐标无效");
                    boolean ok = withService(service -> service.tap(x, y), 5000);
                    if (!ok) ok = privilegedTap(x, y);
                    if (!ok) throw new IllegalStateException("tap 失败：" + x + "," + y);
                    return;
                }
                case "swipe": {
                    int fx = step.optInt("fromX", 0);
                    int fy = step.optInt("fromY", 0);
                    int tx = step.optInt("toX", 0);
                    int ty = step.optInt("toY", 0);
                    long duration = Math.max(50, step.optInt("durationMs", 300));
                    boolean ok = withService(service -> service.swipe(fx, fy, tx, ty, duration), 5000);
                    if (!ok) {
                        int code = runPrivileged("input swipe " + fx + " " + fy + " " + tx + " " + ty + " " + duration, 8000);
                        ok = code == 0;
                    }
                    if (!ok) throw new IllegalStateException("swipe 失败");
                    return;
                }
                case "key": {
                    injectKey(step.optString("name", ""));
                    if (!ensureRunning()) throw new StoppedException();
                    return;
                }
                case "text": {
                    String text = step.optString("text", "");
                    boolean ok = withService(service -> service.setText(text), 5000);
                    if (!ok) {
                        // 简单回退：清空后用 input text 输入。
                        String escaped = text.replace("'", "'\\''").replace(" ", "%s");
                        int code = runPrivileged(
                            "input keyevent 123; input keyevent 67; input keyevent 67; input text '" + escaped + "'",
                            10000
                        );
                        ok = code == 0;
                    }
                    if (!ok) throw new IllegalStateException("text 失败");
                    if (!ensureRunning()) throw new StoppedException();
                    return;
                }
                case "screenshot": {
                    JSObject shot = captureScreen();
                    log("screenshot " + shot.optInt("width", 0) + "x" + shot.optInt("height", 0));
                    if (!ensureRunning()) throw new StoppedException();
                    return;
                }
                case "log": {
                    log(step.optString("text", ""));
                    return;
                }
                default:
                    throw new IllegalArgumentException("未知 step type：" + type);
            }
        }

        private void log(String message) {
            JSObject data = status();
            data.put("message", message);
            emit("scenarioProgress", data);
        }
    }

    private static final class StoppedException extends RuntimeException {
        StoppedException() {
            super("scenario stopped");
        }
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

    private int runShellCommand(String command, String backend, long timeoutMs) throws Exception {
        if ("root".equals(backend)) {
            if (!RootShell.isAvailable()) throw new IllegalStateException("root 不可用");
            return RootShell.exec(command, timeoutMs).code;
        }
        if ("shizuku".equals(backend)) {
            if (!ShizukuShell.isAuthorized()) throw new IllegalStateException("Shizuku 未授权");
            return ShizukuShell.exec(command, timeoutMs).code;
        }
        if ("app".equals(backend) || "local".equals(backend)) {
            return LocalShell.exec(command, timeoutMs).code;
        }
        if (RootShell.isAvailable()) {
            return RootShell.exec(command, timeoutMs).code;
        }
        if (ShizukuShell.isAuthorized()) {
            return ShizukuShell.exec(command, timeoutMs).code;
        }
        return LocalShell.exec(command, timeoutMs).code;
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
