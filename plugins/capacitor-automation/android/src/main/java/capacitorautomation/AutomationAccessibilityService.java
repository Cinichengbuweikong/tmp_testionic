package capacitorautomation;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** 无障碍服务：节点树、点击/滑动、全局按键、按键过滤急停。 */
public class AutomationAccessibilityService extends AccessibilityService {

    private static volatile AutomationAccessibilityService instance;

    public static AutomationAccessibilityService getInstance() {
        return instance;
    }

    public static boolean isRunning() {
        return instance != null;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        EmergencyStop.setAppContext(this);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // 不需要持续监听事件；查询时直接取当前窗口。
    }

    @Override
    public void onInterrupt() {}

    @Override
    public boolean onKeyEvent(KeyEvent event) {
        EmergencyStop.onKeyEvent(event);
        // 绝不吞掉音量键；急停也允许系统继续调节音量。
        return false;
    }

    @Override
    public void onDestroy() {
        if (instance == this) {
            instance = null;
        }
        super.onDestroy();
    }

    public JSONObject screenJson() throws Exception {
        WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        Display display = wm.getDefaultDisplay();
        DisplayMetrics metrics = new DisplayMetrics();
        display.getRealMetrics(metrics);
        JSONObject screen = new JSONObject();
        screen.put("width", metrics.widthPixels);
        screen.put("height", metrics.heightPixels);
        screen.put("density", metrics.density);
        screen.put("rotation", display.getRotation());
        return screen;
    }

    public JSONObject dumpTree(int maxDepth, int maxNodes, boolean visibleOnly) throws Exception {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        JSONObject result = new JSONObject();
        result.put("screen", screenJson());
        if (root == null) {
            result.put("nodes", new JSONArray());
            return result;
        }
        String pkg = root.getPackageName() == null ? null : root.getPackageName().toString();
        if (pkg != null) {
            result.put("packageName", pkg);
        }
        JSONArray nodes = new JSONArray();
        AtomicInteger count = new AtomicInteger();
        JSONObject node = serialize(root, 0, maxDepth, maxNodes, visibleOnly, count);
        if (node != null) {
            nodes.put(node);
        }
        result.put("nodes", nodes);
        return result;
    }

    private JSONObject serialize(
        AccessibilityNodeInfo node,
        int depth,
        int maxDepth,
        int maxNodes,
        boolean visibleOnly,
        AtomicInteger count
    ) throws Exception {
        if (node == null || count.get() >= maxNodes) {
            return null;
        }
        if (visibleOnly && !node.isVisibleToUser()) {
            return null;
        }
        count.incrementAndGet();
        JSONObject out = new JSONObject();
        String id = node.getViewIdResourceName();
        if (id != null) out.put("id", id);
        CharSequence text = node.getText();
        if (text != null) out.put("text", text.toString());
        CharSequence desc = node.getContentDescription();
        if (desc != null) out.put("description", desc.toString());
        CharSequence cls = node.getClassName();
        if (cls != null) out.put("className", cls.toString());
        CharSequence pkg = node.getPackageName();
        if (pkg != null) out.put("packageName", pkg.toString());
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        JSONObject b = new JSONObject();
        b.put("x", bounds.left);
        b.put("y", bounds.top);
        b.put("width", bounds.width());
        b.put("height", bounds.height());
        out.put("bounds", b);
        out.put("clickable", node.isClickable());
        out.put("scrollable", node.isScrollable());
        out.put("editable", node.isEditable());
        out.put("enabled", node.isEnabled());
        out.put("visible", node.isVisibleToUser());

        if (depth < maxDepth && node.getChildCount() > 0 && count.get() < maxNodes) {
            JSONArray children = new JSONArray();
            for (int i = 0; i < node.getChildCount() && count.get() < maxNodes; i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child == null) continue;
                JSONObject childJson = serialize(child, depth + 1, maxDepth, maxNodes, visibleOnly, count);
                if (childJson != null) children.put(childJson);
            }
            if (children.length() > 0) {
                out.put("children", children);
            }
        }
        return out;
    }

    /**
     * 轻量探测当前窗口：给自动化代码判断“先走无障碍树还是直接 OCR”。
     * 只遍历最多 600 个节点，不返回完整树。
     */
    public org.json.JSONObject foregroundInfo() throws Exception {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            throw new IllegalStateException("当前没有活动窗口");
        }
        final int[] counts = new int[]{0, 0, 0}; // total, text, clickable
        final boolean[] webView = new boolean[]{false};
        inspectForeground(root, counts, webView, 0);
        org.json.JSONObject out = new org.json.JSONObject();
        out.put("packageName", stringOf(root.getPackageName()));
        out.put("webView", webView[0]);
        out.put("nodeCount", counts[0]);
        out.put("textNodeCount", counts[1]);
        out.put("clickableNodeCount", counts[2]);
        out.put("treeAvailable", counts[0] > 0);
        // WebView 只有容器、没有暴露 DOM 文本时，必须走 OCR；有文本节点优先树。
        String recommended;
        if (counts[1] > 0) {
            recommended = "tree";
        } else if (webView[0]) {
            recommended = "ocr";
        } else {
            recommended = counts[2] > 0 ? "tree" : "ocr";
        }
        out.put("recommended", recommended);
        return out;
    }

    private void inspectForeground(
        AccessibilityNodeInfo node,
        int[] counts,
        boolean[] webView,
        int depth
    ) {
        if (node == null || depth > 30 || counts[0] >= 600) return;
        counts[0]++;
        String className = stringOf(node.getClassName());
        if (className.toLowerCase().contains("webview")) {
            webView[0] = true;
        }
        if (node.getText() != null && node.getText().length() > 0) {
            counts[1]++;
        } else if (node.getContentDescription() != null && node.getContentDescription().length() > 0) {
            counts[1]++;
        }
        if (node.isClickable()) {
            counts[2]++;
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            inspectForeground(node.getChild(i), counts, webView, depth + 1);
        }
    }

    public List<AccessibilityNodeInfo> findNodes(
        String text,
        String id,
        String description,
        String className,
        boolean exact
    ) {
        List<AccessibilityNodeInfo> out = new ArrayList<>();
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root != null) {
            collect(root, text, id, description, className, exact, out, 0);
        }
        return out;
    }

    private void collect(
        AccessibilityNodeInfo node,
        String text,
        String id,
        String description,
        String className,
        boolean exact,
        List<AccessibilityNodeInfo> out,
        int depth
    ) {
        if (node == null || depth > 80 || out.size() > 500) {
            return;
        }
        if (
            matches(stringOf(node.getText()), text, exact) &&
            matches(node.getViewIdResourceName(), id, exact) &&
            matches(stringOf(node.getContentDescription()), description, exact) &&
            matches(stringOf(node.getClassName()), className, exact)
        ) {
            if (text != null || id != null || description != null || className != null) {
                out.add(node);
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            collect(node.getChild(i), text, id, description, className, exact, out, depth + 1);
        }
    }

    private static String stringOf(CharSequence value) {
        return value == null ? null : value.toString();
    }

    private static boolean matches(String value, String query, boolean exact) {
        if (query == null || query.isEmpty()) {
            return true;
        }
        if (value == null) {
            return false;
        }
        return exact ? value.equals(query) : value.toLowerCase().contains(query.toLowerCase());
    }

    public AutomationNodeInfo nodeInfo(AccessibilityNodeInfo node) {
        if (node == null) {
            return null;
        }
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        return new AutomationNodeInfo(
            node.getViewIdResourceName(),
            stringOf(node.getText()),
            stringOf(node.getContentDescription()),
            stringOf(node.getClassName()),
            stringOf(node.getPackageName()),
            bounds
        );
    }

    public boolean tapNode(AccessibilityNodeInfo node) {
        if (node == null) {
            return false;
        }
        AccessibilityNodeInfo clickable = node;
        while (clickable != null && !clickable.isClickable()) {
            clickable = clickable.getParent();
        }
        if (clickable != null && clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return true;
        }
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        if (bounds.width() <= 0 || bounds.height() <= 0) {
            return false;
        }
        return tap(bounds.centerX(), bounds.centerY());
    }

    public boolean tap(int x, int y) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            return false;
        }
        Path path = new Path();
        path.moveTo(x, y);
        GestureDescription.StrokeDescription stroke =
            new GestureDescription.StrokeDescription(path, 0, 50);
        GestureDescription gesture = new GestureDescription.Builder().addStroke(stroke).build();
        return dispatchGesture(gesture, null, null);
    }

    public boolean swipe(int fromX, int fromY, int toX, int toY, long durationMs) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            return false;
        }
        Path path = new Path();
        path.moveTo(fromX, fromY);
        path.lineTo(toX, toY);
        GestureDescription.StrokeDescription stroke =
            new GestureDescription.StrokeDescription(path, 0, Math.max(50, durationMs));
        GestureDescription gesture = new GestureDescription.Builder().addStroke(stroke).build();
        return dispatchGesture(gesture, null, null);
    }

    public boolean longPress(int x, int y, long durationMs) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            return false;
        }
        Path path = new Path();
        path.moveTo(x, y);
        GestureDescription.StrokeDescription stroke =
            new GestureDescription.StrokeDescription(path, 0, Math.max(400, durationMs));
        GestureDescription gesture = new GestureDescription.Builder().addStroke(stroke).build();
        return dispatchGesture(gesture, null, null);
    }

    public String editableText() {
        AccessibilityNodeInfo focused = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (focused == null) {
            focused = findFocusedEditable(getRootInActiveWindow(), 0);
        }
        if (focused == null) {
            focused = findFirstEditable(getRootInActiveWindow(), 0);
        }
        if (focused == null) return null;
        CharSequence text = focused.getText();
        return text == null ? "" : text.toString();
    }

    public boolean setText(String text) {
        AccessibilityNodeInfo focused = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (focused == null) {
            focused = findFocusedEditable(getRootInActiveWindow(), 0);
        }
        if (focused == null) {
            // WebView / 部分自绘输入框不会把 FOCUS_INPUT 暴露出来：
            // 退而求其次，找当前可见的第一个 editable 节点并先聚焦。
            AccessibilityNodeInfo root = getRootInActiveWindow();
            focused = findFirstEditable(root, 0);
            if (focused != null) {
                focused.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
            }
        }
        if (focused == null) {
            return false;
        }
        android.os.Bundle args = new android.os.Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        return focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
    }

    private AccessibilityNodeInfo findFocusedEditable(AccessibilityNodeInfo node, int depth) {
        if (node == null || depth > 80) return null;
        if (node.isEditable() && node.isFocused() && node.isVisibleToUser()) {
            return node;
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo result = findFocusedEditable(node.getChild(i), depth + 1);
            if (result != null) return result;
        }
        return null;
    }

    private AccessibilityNodeInfo findFirstEditable(AccessibilityNodeInfo node, int depth) {
        if (node == null || depth > 80) return null;
        if (node.isEditable() && node.isVisibleToUser()) {
            return node;
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo result = findFirstEditable(node.getChild(i), depth + 1);
            if (result != null) return result;
        }
        return null;
    }

    public boolean globalAction(String name) {
        int action;
        switch (name) {
            case "back":
                action = GLOBAL_ACTION_BACK;
                break;
            case "home":
                action = GLOBAL_ACTION_HOME;
                break;
            case "recents":
                action = GLOBAL_ACTION_RECENTS;
                break;
            case "notifications":
                action = GLOBAL_ACTION_NOTIFICATIONS;
                break;
            default:
                return false;
        }
        return performGlobalAction(action);
    }

    /** 供插件返回的轻量节点信息。 */
    public static final class AutomationNodeInfo {
        public final String id;
        public final String text;
        public final String description;
        public final String className;
        public final String packageName;
        public final Rect bounds;

        AutomationNodeInfo(
            String id,
            String text,
            String description,
            String className,
            String packageName,
            Rect bounds
        ) {
            this.id = id;
            this.text = text;
            this.description = description;
            this.className = className;
            this.packageName = packageName;
            this.bounds = bounds;
        }

        public JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            if (id != null) o.put("id", id);
            if (text != null) o.put("text", text);
            if (description != null) o.put("description", description);
            if (className != null) o.put("className", className);
            if (packageName != null) o.put("packageName", packageName);
            JSONObject b = new JSONObject();
            b.put("x", bounds.left);
            b.put("y", bounds.top);
            b.put("width", bounds.width());
            b.put("height", bounds.height());
            o.put("bounds", b);
            return o;
        }
    }
}
