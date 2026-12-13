package capacitorlinux;

import android.os.Build;
import android.util.Log;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Capacitor 桥：把 JS 调用翻译成 {@link LinuxVm} 的操作，并把 VM 事件转发成 Capacitor 事件。
 *
 * <h3>职责边界</h3>
 * 这一层只做四件事：参数校验、线程调度、结果/错误码映射、事件转发。
 * 真正的 QEMU / 9p / exec 协议都在 {@link LinuxVm} 里。
 *
 * <h3>线程（改方法时选对执行器）</h3>
 * <pre>
 *   worker（单线程，vm.worker()）  start / restart / reset / exec / setApkMirror
 *   ioWorker（单线程）             stop / write / 端口转发相关
 *   keyWorker（本类持有）          sendKey 的 repeat 循环（中间有 sleep）
 *   bridge 线程（直接返回）        getCapabilities / getStatus / getInfo / getShareDir / listPortForwards
 * </pre>
 * 原则：会阻塞几十毫秒以上的都别放 bridge 线程；"重"操作放 worker，"短 IO"放 ioWorker。
 *
 * <h3>事件</h3>
 * <ul>
 *   <li>{@code consoleOutput}：{@code {data, stream}}，<b>原始字节</b>——控制字符
 *       （ANSI 颜色/清屏、CSI、OSC）由 JS 门面按需过滤，原生不再丢弃任何内容；</li>
 *   <li>{@code vmState}：{@code {state, detail}}，状态机每次变化都发；</li>
 *   <li>{@code vmExited}：{@code {code, uptimeMs, requested, reason}}，QEMU 进程退出；</li>
 *   <li>{@code engineLog}：QEMU 自己的 stderr（调试用，非稳定接口）。</li>
 * </ul>
 *
 * <h3>ANSI 控制字符</h3>
 * 2026-12 起，原生只负责原样上报，**不做任何过滤**。
 * 需要纯文本时由调用方使用 JS 工具（`capacitor-linux/utils` 的 `ansiStrip` /
 * `AnsiStreamFilter`）；原始输出则直接交给 xterm.js。
 *
 * <h3>静态 sharedVm</h3>
 * VM 是进程级单例：Activity 重建（旋转/换主题）时重新 attach，而不是把客户机杀掉重来。
 * 真正的清理发生在进程被杀（QEMU 是子进程，随进程一起结束）。
 */
@CapacitorPlugin(name = "Linux")
public class LinuxPlugin extends Plugin implements LinuxVm.Listener {

    static final String TAG = "CapacitorLinux";

    /**
     * Process-wide VM. Keeping it static means an Activity recreation (rotation,
     * theme change) re-attaches to the running VM instead of killing it.
     */
    private static LinuxVm sharedVm;

    private static final Object LOCK = new Object();

    private LinuxVm vm;

    /** sendKey 专用线程：repeat 之间有 sleep（最多 100×30ms），不能占住 ioWorker，
     *  否则同时发起的 write()/stop() 会被拖慢。 */
    private final java.util.concurrent.ExecutorService keyWorker =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "caphinux-sendkey");
                t.setDaemon(true);
                return t;
            });

    @Override
    public void load() {
        synchronized (LOCK) {
            if (sharedVm == null) {
                sharedVm = new LinuxVm(getContext(), this);
            } else {
                sharedVm.attachListener(this);
            }
            vm = sharedVm;
        }
    }

    @Override
    protected void handleOnDestroy() {
        // Detach only: the VM keeps running if the app is still alive, so a
        // configuration change does not lose the guest's state.
        synchronized (LOCK) {
            if (sharedVm != null) {
                sharedVm.detachListener(this);
            }
        }
        // keyWorker 是 per-plugin 实例的；Activity 重建时旧实例必须释放线程。
        keyWorker.shutdownNow();
        super.handleOnDestroy();
    }


    // ------------------------------------------------------------------ events

    @Override
    public void onOutput(boolean stderr, String data) {
        // 原样上报：ANSI/CSI/OSC 由 JS 门面（src/ansi.ts）决定过滤还是交给终端渲染。
        JSObject ev = new JSObject();
        ev.put("data", data);
        ev.put("stream", stderr ? "stderr" : "stdout");
        notifyListeners("consoleOutput", ev);
    }

    @Override
    public void onEngineLog(String line) {
        // QEMU's own stderr is the first place to look when the VM fails to boot.
        Log.i(TAG, "qemu: " + line);
        JSObject ev = new JSObject();
        ev.put("line", line);
        notifyListeners("engineLog", ev);
    }

    @Override
    public void onStateChanged(LinuxVm.State state, String detail) {
        JSObject ev = new JSObject();
        ev.put("state", state.name().toLowerCase(Locale.ROOT));
        ev.put("detail", detail);
        notifyListeners("vmState", ev);
    }

    @Override
    public void onExit(int code, long uptimeMs, boolean requested, String reason) {
        JSObject ev = new JSObject();
        ev.put("code", code);
        ev.put("uptimeMs", uptimeMs);
        ev.put("requested", requested);
        ev.put("reason", reason);
        notifyListeners("vmExited", ev);
    }

    // --------------------------------------------------------------- utilities

    private static boolean isSupportedAbi() {
        for (String abi : Build.SUPPORTED_ABIS) {
            if ("arm64-v8a".equals(abi)) {
                return true;
            }
        }
        return false;
    }

    /** 宿主是否真的打包了 QEMU（不是只看设备 ABI）。 */
    private boolean enginePresent() {
        try {
            File qemu = new File(getContext().getApplicationInfo().nativeLibraryDir,
                    "libqemu-system-aarch64.so");
            return qemu.isFile();
        } catch (Exception e) {
            return false;
        }
    }

    private JSObject capabilities() {
        boolean abi = isSupportedAbi();
        boolean engine = abi && enginePresent();
        JSObject ret = new JSObject();
        ret.put("platform", "android");
        ret.put("supported", abi && engine);
        ret.put("engine", "qemu-tcg");
        ret.put("architecture", "aarch64");
        ret.put("nativeExecution", false);
        ret.put("isolation", "process");
        ret.put("apkAvailable", true);
        ret.put("persistence", "disk");
        JSObject minimum = new JSObject();
        minimum.put("androidSdk", 24);
        // ⚠️ 必须是 JSArray/JSONArray：直接放 Java String[] 会被 JSONObject.toString()
        // 序列化成 "[Ljava.lang.String;@abcd"，JS 端看到的就是一串乱码。
        JSArray abis = new JSArray();
        abis.put("arm64-v8a");
        minimum.put("abis", abis);
        minimum.put("deviceRamMb", 2048);
        ret.put("minimum", minimum);
        JSArray reasons = new JSArray();
        if (!abi) {
            reasons.put("this device has no arm64-v8a ABI; the bundled QEMU emulator is arm64 only");
        } else if (!engine) {
            reasons.put("libqemu-system-aarch64.so is missing from nativeLibraryDir; "
                    + "the app must package extractNativeLibs=true and the plugin runtime assets");
        }
        ret.put("reasons", reasons);
        return ret;
    }

    private boolean checkRunning(PluginCall call) {
        if (!vm.isRunning()) {
            call.reject("VM_NOT_RUNNING: call start() first", "VM_NOT_RUNNING");
            return false;
        }
        return true;
    }

    // ----------------------------------------------------------------- methods

    /**
     * 设备/平台能力（**不启动 VM**）。
     *
     * <p>`supported` 只看 ABI（是否含 `arm64-v8a`）；运行时缺失（没跑 fetch-runtime）
     * 由 `getInfo().runtimeBundled/executablePresent` 和 `start()` 的 `ENGINE_MISSING` 体现。
     */
    @PluginMethod
    public void getCapabilities(PluginCall call) {
        call.resolve(capabilities());
    }

    /**
     * 运行时信息（**不启动 VM**）：发行版/内核/QEMU 版本、运行时是否已解包、磁盘大小、state 等。
     *
     * <p>只做 stat/长度这类轻量操作，所以直接在 bridge 线程返回。
     */
    @PluginMethod
    public void getInfo(PluginCall call) {
        JSObject ret = vm.info();
        JSObject caps = capabilities();
        ret.put("supported", caps.getBool("supported"));
        ret.put("state", vm.getState().name().toLowerCase(Locale.ROOT));
        call.resolve(ret);
    }

    /**
     * 状态快照：state/running/uptime/exitCode/lastError/rootfsMode/persistence/portForwards 等。
     *
     * <p>纯内存读取（`status()` 会读少量文件大小），bridge 线程直接返回。
     */
    @PluginMethod
    public void getStatus(PluginCall call) {
        call.resolve(vm.status());
    }

    /**
     * 启动 VM。阻塞到客户机打印 READY 标记或超时（`bootTimeoutMs`，默认 180s），
     * 所以在 `worker` 线程上跑。
     *
     * <p>校验：`memoryMb` 256..4096、`cpus` 1..8、`diskSizeMb` 64..8192；
     * 错误码：`UNSUPPORTED_DEVICE` / `ALREADY_RUNNING` / `INVALID_OPTION` /
     * `ENGINE_MISSING` / `BOOT_TIMEOUT` / `START_ABORTED`。
     */
    @PluginMethod
    public void start(PluginCall call) {
        if (!isSupportedAbi()) {
            call.reject("UNSUPPORTED_DEVICE: arm64-v8a is required", "UNSUPPORTED_DEVICE");
            return;
        }
        if (vm.isRunning()) {
            call.reject("ALREADY_RUNNING", "ALREADY_RUNNING");
            return;
        }
        final int memoryMb = call.getInt("memoryMb", 1024);
        final int cpus = call.getInt("cpus", 2);
        final String kernelArgs = call.getString("kernelCmdline");
        final long bootTimeoutMs = call.getInt("bootTimeoutMs", 180000);
        // rootfsMode: "ram"（默认，root 在内存）或 "disk"（整个 root 落盘，持久化）
        // persistent:true 是旧写法，等价于 rootfsMode:"disk"。
        String mode = call.getString("rootfsMode");
        if (mode == null) {
            mode = call.getBoolean("persistent", false) ? "disk" : "ram";
        }
        final String rootfsMode = mode;
        final boolean persistent = "disk".equalsIgnoreCase(rootfsMode) || call.getBoolean("persistent", false);
        final int diskSizeMb = call.getInt("diskSizeMb", "disk".equalsIgnoreCase(rootfsMode) ? 2048 : 1024);
        final String forwardPorts = call.getString("forwardPorts");
        if (memoryMb < 256 || memoryMb > 4096) {
            call.reject("INVALID_OPTION: memoryMb must be 256..4096", "INVALID_OPTION");
            return;
        }
        if (cpus < 1 || cpus > 8) {
            call.reject("INVALID_OPTION: cpus must be 1..8", "INVALID_OPTION");
            return;
        }
        if (persistent && (diskSizeMb < 64 || diskSizeMb > 8192)) {
            call.reject("INVALID_OPTION: diskSizeMb must be 64..8192", "INVALID_OPTION");
            return;
        }
        vm.worker().execute(() -> {
            try {
                vm.start(memoryMb, cpus, kernelArgs, bootTimeoutMs, persistent, diskSizeMb, rootfsMode,
                forwardPorts);
                JSObject ret = vm.status();
                ret.put("booted", true);
                call.resolve(ret);
            } catch (Exception e) {
                Log.e(TAG, "start failed", e);
                String msg = e.getMessage() == null ? e.toString() : e.getMessage();
                call.reject(msg, msg.contains(":") ? msg.substring(0, msg.indexOf(':')) : "START_FAILED");
            }
        });
    }

    /**
     * 停止 VM。先往控制台写 `sync; poweroff -f`（最多等 3s），8s 内没退出就强杀 QEMU；
     * `force:true` 直接杀。跑在 `ioWorker` 上（不占 bridge 线程）。
     */
    @PluginMethod
    public void stop(PluginCall call) {
        final boolean force = call.getBoolean("force", false);
        if (!vm.isRunning()) {
            call.resolve(vm.status());
            return;
        }
        vm.ioWorker().execute(() -> {
            try {
                vm.stop(force);
                // Give the waiter thread a moment to publish the final state.
                // LinuxVm.stop 最多等 8s poweroff + kill 3s/2s；旧循环只等 5s，
                // 会在“stop 成功”后返回 state=stopping。
                for (int i = 0; i < 300 && vm.isRunning(); i++) {
                    Thread.sleep(50);
                }
                call.resolve(vm.status());
            } catch (Exception e) {
                call.reject(e.getMessage() == null ? e.toString() : e.getMessage(), "STOP_FAILED");
            }
        });
    }

    /**
     * 重启：`stop(false)` → 等进程退出 → `start(...)`。参数校验与 {@link #start} 相同，
     * 磁盘模式会保留 `disk.img`（数据不丢）。
     */
    @PluginMethod
    public void restart(PluginCall call) {
        // 与 start() 保持一致：不支持 arm64 的设备直接给出明确的错误，
        // 否则会去执行 arm64 的 qemu 二进制，报一个难以理解的 exec 错误。
        if (!isSupportedAbi()) {
            call.reject("UNSUPPORTED_DEVICE: arm64-v8a is required", "UNSUPPORTED_DEVICE");
            return;
        }
        final int memoryMb = call.getInt("memoryMb", 1024);
        final int cpus = call.getInt("cpus", 2);
        final String kernelArgs = call.getString("kernelCmdline");
        final long bootTimeoutMs = call.getInt("bootTimeoutMs", 180000);
        // rootfsMode: "ram"（默认，root 在内存）或 "disk"（整个 root 落盘，持久化）
        // persistent:true 是旧写法，等价于 rootfsMode:"disk"。
        String mode = call.getString("rootfsMode");
        if (mode == null) {
            mode = call.getBoolean("persistent", false) ? "disk" : "ram";
        }
        final String rootfsMode = mode;
        final boolean persistent = "disk".equalsIgnoreCase(rootfsMode) || call.getBoolean("persistent", false);
        final int diskSizeMb = call.getInt("diskSizeMb", "disk".equalsIgnoreCase(rootfsMode) ? 2048 : 1024);
        if (memoryMb < 256 || memoryMb > 4096) {
            call.reject("INVALID_OPTION: memoryMb must be 256..4096", "INVALID_OPTION");
            return;
        }
        if (cpus < 1 || cpus > 8) {
            call.reject("INVALID_OPTION: cpus must be 1..8", "INVALID_OPTION");
            return;
        }
        if (persistent && (diskSizeMb < 64 || diskSizeMb > 8192)) {
            call.reject("INVALID_OPTION: diskSizeMb must be 64..8192", "INVALID_OPTION");
            return;
        }
        final String forwardPorts = call.getString("forwardPorts");
        vm.worker().execute(() -> {
            try {
                if (vm.isRunning()) {
                    vm.stop(false);
                    for (int i = 0; i < 200 && vm.isRunning(); i++) {
                        Thread.sleep(50);
                    }
                }
                vm.start(memoryMb, cpus, kernelArgs, bootTimeoutMs, persistent, diskSizeMb, rootfsMode,
                forwardPorts);
                call.resolve(vm.status());
            } catch (Exception e) {
                call.reject(e.getMessage() == null ? e.toString() : e.getMessage(), "RESTART_FAILED");
            }
        });
    }

    /**
     * 往客户机终端写字节（键盘输入）。
     *
     * <p>跑在 `ioWorker` 上，真正写字节在 `LinuxVm.consoleWriter`；
     * 最多等 5s，超时 reject `WRITE_PARTIAL`（数据仍在后台继续写）。
     * 成功返回 `{written}`。
     */
    @PluginMethod
    public void write(PluginCall call) {
        String data = call.getString("data");
        if (data == null) {
            call.reject("INVALID_ARGUMENT: data is required", "INVALID_ARGUMENT");
            return;
        }
        if (!checkRunning(call)) {
            return;
        }
        String encoding = call.getString("encoding", "utf8");
        final byte[] bytes;
        if ("base64".equals(encoding)) {
            try {
                bytes = android.util.Base64.decode(data, android.util.Base64.DEFAULT);
            } catch (IllegalArgumentException e) {
                // 不捕获的话 Capacitor 会把反射调用异常包成 RuntimeException 重抛，进程直接崩。
                call.reject("INVALID_ARGUMENT: invalid base64 data", "INVALID_ARGUMENT");
                return;
            }
        } else {
            bytes = data.getBytes(StandardCharsets.UTF_8);
        }
        vm.ioWorker().execute(() -> {
            try {
                // 最多等 5s：客户机不读控制台（前台跑着长命令、或粘贴了很大一段）时
                // socket 写会阻塞；超时按文档返回 WRITE_PARTIAL，数据仍在后台继续写。
                if (!vm.writeConsole(bytes, 5000)) {
                    call.reject("WRITE_PARTIAL: 客户机没有及时消费控制台（" + bytes.length
                            + " 字节），写入仍在后台继续", "WRITE_PARTIAL");
                    return;
                }
                JSObject ok = new JSObject();
                ok.put("written", bytes.length);
                call.resolve(ok);
            } catch (Exception e) {
                String msg = e.getMessage() == null ? e.toString() : e.getMessage();
                call.reject(msg, msg.startsWith("WRITE_DROPPED") ? "WRITE_DROPPED" : "WRITE_FAILED");
            }
        });
    }

    /**
     * 设置 apk 源（国内镜像能大幅提升 `apk add` 速度）。
     *
     * <p>两种用法：
     * <pre>
     *   setApkMirror({ url: 'https://mirrors.tuna.tsinghua.edu.cn/alpine' })
     *   setApkMirror({ lines: ['https://.../v3.23/main', 'https://.../v3.23/community'] })
     *   setApkMirror({})            // 恢复出厂默认源
     * </pre>
     * 配置会存到 9p 共享目录，ram / disk 两种模式都持久；运行中会立刻生效。
     */
    @PluginMethod
    public void setApkMirror(PluginCall call) {
        final String url = call.getString("url");
        final com.getcapacitor.JSArray linesArray = call.getArray("lines");
        final String[] lines;
        if (linesArray == null) {
            lines = null;
        } else {
            lines = new String[linesArray.length()];
            for (int i = 0; i < linesArray.length(); i++) {
                try {
                    lines[i] = linesArray.getString(i);
                } catch (Exception e) {
                    lines[i] = null;
                }
            }
        }
        vm.worker().execute(() -> {
            try {
                call.resolve(vm.setApkMirror(url, lines));
            } catch (Exception e) {
                call.reject(e.getMessage() == null ? e.toString() : e.getMessage(), "MIRROR_FAILED");
            }
        });
    }

    /** 读当前 apk 源配置。 */
    @PluginMethod
    public void getApkMirror(PluginCall call) {
        call.resolve(vm.getApkMirror());
    }

    /**
     * 共享目录：宿主路径 + 客户机挂载点（`/mnt/host`）+ 是否可用。**不启动 VM**。
     */
    @PluginMethod
    public void getShareDir(PluginCall call) {
        java.io.File dir = vm.shareDir();
        JSObject ret = new JSObject();
        ret.put("hostPath", dir.getAbsolutePath());
        ret.put("guestPath", LinuxVm.GUEST_SHARE_DIR);
        ret.put("exists", dir.isDirectory());
        ret.put("available", vm.isRunning());
        try {
            String[] names = dir.list();
            ret.put("hostEntries", names == null ? 0 : names.length);
        } catch (Exception ignored) {
            ret.put("hostEntries", 0);
        }
        // 9p is mounted by /init at boot; report where to look if it is missing.
        ret.put("note", "files placed in hostPath appear in the guest as "
                + LinuxVm.GUEST_SHARE_DIR + " (9p over virtio). Verify inside the VM with "
                + "`mount | grep 9p`; if missing, the 9p kernel modules failed to load.");
        call.resolve(ret);
    }

    /**
     * 新建/覆盖一条端口转发规则（`hostPort` → `guestPort`，只绑宿主 `127.0.0.1`）。
     *
     * <p>VM 运行中会立刻通过 QEMU monitor 生效；未运行时只存规则（`active:false`），
     * 等下次 `start()` 拼进 `hostfwd`。失败会回滚到旧规则。
     */
    @PluginMethod
    public void setPortForward(PluginCall call) {
        final int hostPort = call.getInt("hostPort", 0);
        final int guestPort = call.getInt("guestPort", 0);
        final boolean enabled = call.getBoolean("enabled", true);
        if (hostPort < 1 || hostPort > 65535 || guestPort < 1 || guestPort > 65535) {
            call.reject("INVALID_PORT: hostPort/guestPort 必须在 1..65535", "INVALID_PORT");
            return;
        }
        vm.ioWorker().execute(() -> {
            try {
                call.resolve(vm.setPortForward(hostPort, guestPort, enabled));
            } catch (Exception e) {
                call.reject(e.getMessage() == null ? e.toString() : e.getMessage(), "PORT_FORWARD_FAILED");
            }
        });
    }

    /**
     * 开关一条**已存在**的规则（不改端口）。运行中即时生效，未运行时只改期望状态。
     */
    @PluginMethod
    public void setPortForwardEnabled(PluginCall call) {
        final int hostPort = call.getInt("hostPort", 0);
        final boolean enabled = call.getBoolean("enabled", false);
        vm.ioWorker().execute(() -> {
            try {
                call.resolve(vm.setPortForwardEnabled(hostPort, enabled));
            } catch (Exception e) {
                call.reject(e.getMessage() == null ? e.toString() : e.getMessage(), "PORT_FORWARD_FAILED");
            }
        });
    }

    /**
     * 删除规则：运行中先移除 hostfwd，再从内存里删掉。
     */
    @PluginMethod
    public void removePortForward(PluginCall call) {
        final int hostPort = call.getInt("hostPort", 0);
        vm.ioWorker().execute(() -> {
            try {
                boolean removed = vm.removePortForward(hostPort);
                JSObject ret = new JSObject();
                // 1 = 确实删了一条；0 = 本来就没有（不再谎报成功）
                ret.put("removed", removed ? 1 : 0);
                call.resolve(ret);
            } catch (Exception e) {
                call.reject(e.getMessage() == null ? e.toString() : e.getMessage(), "PORT_FORWARD_FAILED");
            }
        });
    }

    /**
     * 列出所有规则。`enabled` 是期望状态、`active` 是"此刻真的在监听"（stop 后为 false）。
     */
    @PluginMethod
    public void listPortForwards(PluginCall call) {
        JSObject ret = new JSObject();
        ret.put("forwards", vm.listPortForwards());
        call.resolve(ret);
    }

    /**
     * 发送特殊键（`enter`/`tab`/方向键/`f1`..`f12`/`ctrl+a`.. 等，键表见 {@link LinuxVm#keyBytes}）。
     *
     * <p>跑在 `keyWorker` 上（`repeat` 之间要 sleep，不能占 ioWorker）；
     * 每次写最多等 2s。`ctrl+c` / `break` 还会中断正在跑的 `exec`（返回 code 130）。
     */
    @PluginMethod
    public void sendKey(PluginCall call) {
        final String key = call.getString("key");
        if (key == null || key.trim().isEmpty()) {
            call.reject("INVALID_ARGUMENT: key is required", "INVALID_ARGUMENT");
            return;
        }
        if (!checkRunning(call)) {
            return;
        }
        final byte[] bytes = LinuxVm.keyBytes(key);
        if (bytes == null) {
            call.reject("INVALID_ARGUMENT: unknown key '" + key + "'", "INVALID_ARGUMENT");
            return;
        }
        final int repeat = Math.max(1, Math.min(100, call.getInt("repeat", 1)));
        keyWorker.execute(() -> {
            try {
                for (int i = 0; i < repeat; i++) {
                    if (!vm.writeConsole(bytes, 2000)) {
                        call.reject("WRITE_PARTIAL: 客户机没有及时消费控制台（按键）", "WRITE_PARTIAL");
                        return;
                    }
                    if (repeat > 1) {
                        // Give the guest time to react (e.g. arrow keys in a TUI);
                        // otherwise every repeat lands as one burst.
                        Thread.sleep(30);
                    }
                }
                // 与 iOS 保持一致：返回实际写入的字节数（调用方可以据此确认按键生效）
                JSObject ret = new JSObject();
                ret.put("written", bytes.length * repeat);
                call.resolve(ret);
            } catch (Exception e) {
                String msg = e.getMessage() == null ? e.toString() : e.getMessage();
                call.reject(msg, msg.startsWith("WRITE_DROPPED") ? "WRITE_DROPPED" : "SEND_KEY_FAILED");
            }
        });
    }

    /**
     * 执行一条命令并拿完整结果（`code/stdout/stderr/durationMs/timedOut/interrupted`）。
     *
     * <p>跑在 `worker` 上；内部是 9p 文件通道（见 {@link LinuxVm#exec}），
     * 与终端完全解耦。输出超过 8 MiB 会截断并附标记。
     */
    @PluginMethod
    public void exec(PluginCall call) {
        final String command = call.getString("command");
        if (command == null || command.trim().isEmpty()) {
            call.reject("INVALID_ARGUMENT: command is required", "INVALID_ARGUMENT");
            return;
        }
        if (!checkRunning(call)) {
            return;
        }
        final long timeoutMs = call.getInt("timeoutMs", 30000);
        vm.worker().execute(() -> {
            try {
                JSObject out = vm.exec(command, timeoutMs);
                // 原样返回：控制字符的取舍在 JS 门面（exec 的 ansiStrip 选项）里做。
                call.resolve(out);
            } catch (Exception e) {
                call.reject(e.getMessage() == null ? e.toString() : e.getMessage(), "EXEC_FAILED");
            }
        });
    }

    /** 删除/重建虚拟机：停机 + 按需删磁盘/rootfs（下次 start 会重新初始化）。 */
    @PluginMethod
    public void reset(PluginCall call) {
        final boolean deleteDisk = call.getBoolean("deleteDisk", true);
        final boolean deleteRootfs = call.getBoolean("deleteRootfs", false);
        vm.worker().execute(() -> {
            try {
                call.resolve(vm.reset(deleteDisk, deleteRootfs));
            } catch (Exception e) {
                call.reject(e.getMessage() == null ? e.toString() : e.getMessage(), "RESET_FAILED");
            }
        });
    }
}
