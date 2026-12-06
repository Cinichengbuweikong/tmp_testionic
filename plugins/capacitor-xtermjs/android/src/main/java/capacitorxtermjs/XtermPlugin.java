package capacitorxtermjs;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.WindowManager;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/**
 * capacitor-xtermjs 的 Android 原生侧。
 *
 * <h3>为什么需要原生侧</h3>
 * 终端渲染（xterm.js）完全在 WebView 里，原生不参与。这里只补 WebView 做不好的四件事：
 * <ol>
 *   <li>{@code copyToClipboard/readClipboard}：WebView 的 {@code navigator.clipboard}
 *       在 http/file 页面经常不可用；系统剪贴板稳定；</li>
 *   <li>{@code keepScreenOn}：终端里跑长任务时别锁屏（FLAG_KEEP_SCREEN_ON）；</li>
 *   <li>{@code hapticFeedback}：软键盘按键/回车给一点触感；</li>
 *   <li>{@code openExternal}：终端里的链接用系统浏览器打开。</li>
 * </ol>
 *
 * 所有方法都很快；剪贴板/窗口标志切到 UI 线程执行，结果仍回给调用方。
 */
@CapacitorPlugin(name = "Xterm")
public class XtermPlugin extends Plugin {

    /** 探测原生能力；WebView 侧据此决定是否显示"复制/粘贴/常亮"按钮。 */
    @PluginMethod
    public void getCapabilities(PluginCall call) {
        JSObject ret = new JSObject();
        ret.put("platform", "android");
        ret.put("nativeBridge", true);
        ret.put("clipboard", true);
        ret.put("readClipboard", true);
        ret.put("keepScreenOn", true);
        ret.put("haptics", true);
        ret.put("openExternal", true);
        call.resolve(ret);
    }

    /** 把文本写进系统剪贴板（终端选中复制、日志复制）。 */
    @PluginMethod
    public void copyToClipboard(PluginCall call) {
        final String text = call.getString("text");
        if (text == null) {
            call.reject("INVALID_ARGUMENT: text is required", "INVALID_ARGUMENT");
            return;
        }
        final Activity activity = getActivity();
        if (activity == null) {
            call.reject("NO_ACTIVITY: 当前没有可用的 Activity", "NO_ACTIVITY");
            return;
        }
        activity.runOnUiThread(() -> {
            ClipboardManager manager =
                (ClipboardManager) getContext().getSystemService(Context.CLIPBOARD_SERVICE);
            if (manager == null) {
                call.reject("CLIPBOARD_UNAVAILABLE: 系统剪贴板不可用", "CLIPBOARD_UNAVAILABLE");
                return;
            }
            manager.setPrimaryClip(ClipData.newPlainText("capacitor-xtermjs", text));
            JSObject ret = new JSObject();
            ret.put("copied", true);
            call.resolve(ret);
        });
    }

    /** 读系统剪贴板（终端里"粘贴"）。 */
    @PluginMethod
    public void readClipboard(PluginCall call) {
        final Activity activity = getActivity();
        if (activity == null) {
            call.reject("NO_ACTIVITY: 当前没有可用的 Activity", "NO_ACTIVITY");
            return;
        }
        activity.runOnUiThread(() -> {
            ClipboardManager manager =
                (ClipboardManager) getContext().getSystemService(Context.CLIPBOARD_SERVICE);
            if (manager == null || !manager.hasPrimaryClip()) {
                JSObject ret = new JSObject();
                ret.put("text", "");
                call.resolve(ret);
                return;
            }
            ClipData clip = manager.getPrimaryClip();
            String text = "";
            if (clip != null && clip.getItemCount() > 0) {
                CharSequence value = clip.getItemAt(0).coerceToText(getContext());
                text = value == null ? "" : value.toString();
            }
            JSObject ret = new JSObject();
            ret.put("text", text);
            call.resolve(ret);
        });
    }

    /** 保持屏幕常亮（终端长任务）。 */
    @PluginMethod
    public void keepScreenOn(PluginCall call) {
        final boolean enabled = call.getBoolean("enabled", false);
        final Activity activity = getActivity();
        if (activity == null) {
            JSObject ret = new JSObject();
            ret.put("enabled", false);
            call.resolve(ret);
            return;
        }
        activity.runOnUiThread(() -> {
            if (enabled) {
                activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            } else {
                activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            }
            JSObject ret = new JSObject();
            ret.put("enabled", enabled);
            call.resolve(ret);
        });
    }

    /** 一次触感反馈（按键/回车）。 */
    @PluginMethod
    public void hapticFeedback(PluginCall call) {
        String style = call.getString("style", "light");
        final int constant = hapticConstant(style == null ? "light" : style);
        final Activity activity = getActivity();
        if (activity == null) {
            call.resolve();
            return;
        }
        activity.runOnUiThread(() -> {
            View decor = activity.getWindow().getDecorView();
            if (decor != null) {
                decor.performHapticFeedback(constant);
            }
            call.resolve();
        });
    }

    /** 用系统浏览器打开 http(s)/mailto 链接。 */
    @PluginMethod
    public void openExternal(PluginCall call) {
        final String url = call.getString("url", "");
        Uri uri = Uri.parse(url);
        String scheme = uri.getScheme();
        if (scheme == null
            || (!"http".equalsIgnoreCase(scheme)
                && !"https".equalsIgnoreCase(scheme)
                && !"mailto".equalsIgnoreCase(scheme))) {
            call.reject("INVALID_URL: 只允许 http/https/mailto 链接", "INVALID_URL");
            return;
        }
        Intent intent = new Intent(Intent.ACTION_VIEW, uri);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            getContext().startActivity(intent);
        } catch (ActivityNotFoundException e) {
            call.reject("OPEN_FAILED: 没有可以打开该链接的应用", "OPEN_FAILED");
            return;
        }
        JSObject ret = new JSObject();
        ret.put("opened", true);
        call.resolve(ret);
    }

    /** 把风格名映射到 HapticFeedbackConstants（低版本 API 用相近的常量兜底）。 */
    private static int hapticConstant(String style) {
        switch (style.toLowerCase(java.util.Locale.ROOT)) {
            case "medium":
                return HapticFeedbackConstants.KEYBOARD_TAP;
            case "heavy":
                return HapticFeedbackConstants.LONG_PRESS;
            case "selection":
                return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? HapticFeedbackConstants.TEXT_HANDLE_MOVE
                    : HapticFeedbackConstants.CLOCK_TICK;
            case "success":
                return Build.VERSION.SDK_INT >= 30
                    ? HapticFeedbackConstants.CONFIRM
                    : HapticFeedbackConstants.LONG_PRESS;
            case "warning":
            case "error":
                return Build.VERSION.SDK_INT >= 30
                    ? HapticFeedbackConstants.REJECT
                    : HapticFeedbackConstants.LONG_PRESS;
            case "light":
            default:
                return HapticFeedbackConstants.CLOCK_TICK;
        }
    }
}
