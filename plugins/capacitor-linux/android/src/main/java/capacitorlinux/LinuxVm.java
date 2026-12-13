package capacitorlinux;

import android.content.Context;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.system.Os;
import android.util.Log;

import com.getcapacitor.JSObject;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 一台跑在 QEMU TCG 里的 Alpine Linux（QEMU 是**独立子进程**）。
 *
 * <h3>为什么是 QEMU（而不是 chroot / proot）</h3>
 * Android 10+ 的应用一旦 {@code targetSdk >= 29} 就跑在 {@code untrusted_app} 域里，
 * SELinux 只允许对 {@code apk_data_file}（也就是 {@code nativeLibraryDir}）执行
 * {@code execute_no_trans}。解包到 App 私有目录里的二进制**不能 execve**，所以
 * proot 那类方案只对 {@code targetSdk <= 28} 的老 App 有效。QEMU 绕开了这个限制：
 * 客户机里的东西一条指令都不会在 Android 上真执行，只有 QEMU 自己从
 * {@code nativeLibraryDir} 被 exec。
 *
 * <h3>隔离</h3>
 * QEMU 是独立进程：客户机 kernel panic / 死循环 / OOM 只会杀掉它，App 不受影响。
 * 插件通过 {@code vmExited} 事件告知，随后可以重新 {@link #start}。
 *
 * <h3>通道（这是理解本文件的关键）</h3>
 * <pre>
 *   ttyAMA0  ← QEMU chardev unix socket ── 用户终端（console）：read/write/sendKey 走它
 *   ttyAMA1  ← 第二条串口（当前保留，exec 已不再用它承载 stderr）
 *   monitor  ← QEMU HMP unix socket ────── 运行中增删 hostfwd（端口转发）
 *   virtio-9p ──────────────────────────── shareDir ↔ 客户机 /mnt/host（exec 通道也在这里）
 *   virtio-blk ─────────────────────────── disk.img（rootfsMode='disk'）
 *   virtio-net ─────────────────────────── user 网络 + hostfwd
 * </pre>
 *
 * <h3>exec 协议（2026-12-04 重做，务必先读）</h3>
 * <b>exec 不走 tty</b>：早期版本把命令写进 ttyAMA0，Ctrl-C 会打乱 tty 的前台进程组、
 * 把交互 shell 一起带走，导致"中断之后下一次 exec 永远等不到输出"。现在改成文件通道：
 * <pre>
 *   宿主：写  shareDir/.capinux-exec/req-&lt;id&gt;      （内容就是命令本身）
 *   客户机：/run/exec-agent.sh（init.sh 启动，setsid 常驻）轮询
 *           ( . req; rc=$?; echo $rc &gt; code-&lt;id&gt; ) &gt; out-&lt;id&gt; 2&gt; err-&lt;id&gt; &amp;
 *           轮询 kill-&lt;id&gt; → kill -9 -$child（整组，子进程不残留）
 *   宿主：轮询 code-&lt;id&gt; → 读 out/err/code → 清理
 * </pre>
 * 于是：Ctrl-C / 超时只影响那条命令，交互 shell 和后续 exec 都不受影响。
 *
 * <h3>rootfsMode</h3>
 * <ul>
 *   <li>{@code ram}（默认）：内核把 {@code rootfs.cpio}（gzip）解进内存当根；重启还原。</li>
 *   <li>{@code disk}：额外挂 {@code disk.img}（raw ext4，sparse）与只读的
 *       {@code rootfs.tar}；客户机自己的 {@code /init}（init-bootstrap.sh）负责 mkfs、
 *       解包、版本戳比对，然后 {@code switch_root}。整盘持久，{@code apk add} 会留下。</li>
 * </ul>
 *
 * <h3>状态机</h3>
 * <pre>
 *   STOPPED ──start()──&gt; STARTING ──READY 标记──&gt; RUNNING
 *      ^                    │                        │
 *      │                    └─超时/退出─&gt; ERROR       └─stop()──&gt; STOPPING ──&gt; STOPPED
 *      └───────────────────────────── 崩溃 ──&gt; CRASHED
 * </pre>
 * {@link #setState} 负责发 {@code vmState}；{@link #waitForExit} 负责
 * 唤醒 start() 的 ready latch（否则 start 会干等满超时）。
 *
 * <h3>线程模型</h3>
 * <ul>
 *   <li>{@code worker}（单线程）：{@link #start} / {@link #restart} / {@link #reset} /
 *       {@link #exec} / {@link #setApkMirror} 这些"重"操作；</li>
 *   <li>{@code ioWorker}（单线程）：{@link #stop}、{@link #write}、端口转发；
 *       里面不要做长阻塞；</li>
 *   <li>{@code consoleWriter}（单线程，有界队列）：真正往控制台 socket 写字节。
 *       写 socket 是阻塞的，所以调用方用 {@link #writeConsole} 带超时；</li>
 *   <li>pump 线程：读串口 socket → 增量 UTF-8 解码 → 事件/exec 缓冲；</li>
 *   <li>{@code caphinux-wait}：{@code Process.waitFor()} 收尾。</li>
 * </ul>
 *
 * <h3>不变量（改代码时不要破坏）</h3>
 * <ol>
 *   <li>QEMU 参数只在 {@link #buildCommand} 里拼；内核与模块必须来自同一个 Alpine 包
 *       （见 {@code runtime.lock.json}）。</li>
 *   <li>exec 永远走 9p 文件通道，不要退回写 tty。</li>
 *   <li>{@code portForwards} 的所有访问都在 {@code portForwardLock} 内。</li>
 *   <li>{@code disk.img} 只允许变大（缩容会截断 ext4）。</li>
 *   <li>控制台写入必须经过 {@code consoleWriter}（有超时），否则会卡住 ioWorker。</li>
 * </ol>
 *
 * <h3>这个文件里的章节</h3>
 * 字段/常量 → paths → 运行时解包 → 端口转发 → status → start/buildCommand → I/O(pump/write)
 * → exec → reset → stop → 进程辅助 → 工具函数。
 */
public class LinuxVm {

    public static final String TAG = "CapacitorLinux";

    /** Printed by /init right before the login shell is spawned. */
    public static final String READY_MARKER = "capinux: ready";

    /** ASCII unit separator: cannot collide with anything a terminal prints. */
    private static final char SEP = '\u001f';

    public enum State { STOPPED, STARTING, RUNNING, STOPPING, CRASHED, ERROR }

    public interface Listener {
        /** Console (ttyAMA0) bytes. {@code stderr} is the ttyAMA1 side-channel. */
        void onOutput(boolean stderr, String data);

        /** QEMU's own stderr (engine diagnostics, not guest output). */
        void onEngineLog(String line);

        void onStateChanged(State state, String detail);

        void onExit(int code, long uptimeMs, boolean requested, String reason);
    }

    private final Context context;
    private volatile Listener listener;
    /** Boot/stop/exec run here, serialised: the console has one foreground slot. */
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "caphinux-vm");
        t.setDaemon(true);
        return t;
    });
    /**
     * stdin writes and stop() must NOT queue behind a long-running exec(): if
     * they did, typing into an interactive program would block until that
     * program exits (or its exec() times out).
     */
    private final ExecutorService ioWorker = Executors.newFixedThreadPool(1, r -> {
        Thread t = new Thread(r, "caphinux-io");
        t.setDaemon(true);
        return t;
    });
    /** Guards interleaving of console writes (exec's command line vs user bytes). */
    private final Object writeLock = new Object();

    /** Used while no plugin is attached (bridge destroyed / app backgrounded). */
    private static final Listener NOOP = new Listener() {
        @Override
        public void onOutput(boolean stderr, String data) {
        }

        @Override
        public void onEngineLog(String line) {
        }

        @Override
        public void onStateChanged(State state, String detail) {
        }

        @Override
        public void onExit(int code, long uptimeMs, boolean requested, String reason) {
        }
    };

    private volatile Process process;
    /** 每次 start() 递增；旧 pump/waiter 用它与当前运行实例隔离。 */
    private final AtomicLong runSeq = new AtomicLong();
    private volatile long runId;
    private volatile State state = State.STOPPED;
    private volatile long startedAt = 0L;
    private volatile long stoppedAt = 0L;
    private volatile int exitCode = Integer.MIN_VALUE;
    private volatile boolean stopRequested = false;
    private volatile String lastError = null;
    private volatile String configSummary = "";
    private volatile int memoryMb = 1024;
    private volatile int cpus = 2;
    private volatile boolean persistent = false;
    /** "ram" (initramfs root) or "disk" (whole rootfs on /dev/vda, persistent). */
    private volatile String rootfsMode = "ram";
    /** 端口转发规则（"8080:80,2222:22"），null/空表示不转发。 */
    private volatile String forwardPorts = null;
    /**
     * 上一次 `start({ forwardPorts })` 字符串解析出来的 hostPort 集合。
     * 下一次 start() 要先移除这些规则，再按新字符串重建；运行时 setPortForward()
     * 加的规则不受影响。
     */
    private final java.util.Set<Integer> staticForwardHosts = new java.util.HashSet<>();
    /** 运行时端口转发规则：hostPort -> guestPort。 */
    public static final class PortForward {
        public final int hostPort;
        public final int guestPort;
        public final boolean enabled;
        PortForward(int hostPort, int guestPort, boolean enabled) {
            this.hostPort = hostPort;
            this.guestPort = guestPort;
            this.enabled = enabled;
        }
    }
    private final java.util.Map<Integer, PortForward> portForwards = new java.util.TreeMap<>();
    private final Object portForwardLock = new Object();
    private volatile int diskSizeMb = 1024;

    private LocalSocket stderrSocket;
    private LocalSocket consoleSocket;
    /** Write side of the console chardev (/dev/ttyAMA0). */
    private volatile OutputStream consoleOut;
    /** True once the /dev/ttyAMA1 socket is connected (exec needs it for stderr). */
    private volatile boolean stderrAvailable = false;
    private Thread stdoutPump;
    private Thread stderrPump;
    private Thread enginePump;
    private Thread engineOutPump;
    private Thread waiter;

    /** Serialises exec(): the guest console is a single foreground process slot. */
    private final Object execLock = new Object();

    /** Set while an exec() is in flight; console chunks are mirrored into it. */
    private final Object captureLock = new Object();
    private ExecCapture outCapture;
    private ExecCapture errCapture;
    /**
     * Ctrl-C (or Ctrl-\) arrived while an exec() was running. A shell aborts the
     * rest of a command list when the foreground job dies from SIGINT, so the
     * exec's trailing end-marker is never printed: fail fast instead of waiting
     * for the timeout.
     */
    private volatile boolean execInterrupted = false;
    /** Wall clock of the last Ctrl-C/Ctrl-\ we sent; used to tell "wedged" from "busy". */
    private volatile long lastInterruptAt = 0L;

    /**
     * 用 application context 构造（不要传 Activity，否则会泄漏）。
     * 此时不会启动任何东西；{@link #start} 才会拉起 QEMU。
     */
    public LinuxVm(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    /** Re-points the event sink after an Activity/bridge recreation. */
    public void attachListener(Listener newListener) {
        if (newListener != null) {
            this.listener = newListener;
        }
    }

    /**
     * 摘掉监听器（Activity 销毁时）。只有当前监听器是它时才清空，
     * 避免把新 attach 的实例误清掉。VM 本身继续运行。
     */
    public void detachListener(Listener oldListener) {
        if (this.listener == oldListener) {
            this.listener = NOOP;
        }
    }

    // ------------------------------------------------------------------ paths

    private File workDir() {
        return new File(context.getFilesDir(), "linuxvm");
    }

    private File rootfsDir() {
        return new File(workDir(), "alpine");
    }

    private File kernelFile() {
        return new File(rootfsDir(), "kernel");
    }

    private File rootfsFile() {
        return new File(rootfsDir(), "rootfs.cpio.gz");
    }

    private File stampFile() {
        return new File(rootfsDir(), "runtime.stamp");
    }

    /** Host-side directory shared with the guest (mounted at {@link #GUEST_SHARE_DIR}). */
    public File shareDir() {
        File dir = new File(workDir(), "share");
        if (!dir.isDirectory()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    /**
     * Raw image backing the guest's persistent root (rootfsMode 'disk') or the
     * legacy data disk (/dev/vda in both cases).
     *
     * <p>Created sparse (a full-size file of zeroes would cost real storage) and
     * formatted by the guest on first boot, which is why the rootfs carries
     * e2fsprogs.
     */
    public File diskFile() {
        return new File(workDir(), "disk.img");
    }

    /** Read-only tar payload the guest unpacks into the disk on first boot. */
    private File rootfsTarFile() {
        return new File(rootfsDir(), "rootfs.tar");
    }

    /** Extracts assets/linux/rootfs.tar (only needed for rootfsMode 'disk'). */
    private void ensureRootfsPayload() throws Exception {
        String manifestJson = readAsset("linux/manifest.json");
        JSONObject manifest = new JSONObject(manifestJson);
        JSONObject disk = manifest.optJSONObject("rootfsDisk");
        if (disk == null) {
            throw new IllegalStateException("RUNTIME_MISSING: manifest has no rootfsDisk entry; "
                    + "re-run scripts/fetch-linux-runtime.py");
        }
        String asset = disk.getString("asset");
        String sha = disk.getString("sha256");
        long bytes = disk.getLong("bytes");
        File stamp = new File(rootfsDir(), "payload.stamp");
        if (rootfsTarFile().isFile() && stamp.isFile() && sha.equals(readText(stamp))) {
            return;
        }
        Log.i(TAG, "extracting disk rootfs payload (" + bytes / 1048576 + " MB)");
        copyAsset(asset, rootfsTarFile(), bytes, sha);
        try (FileOutputStream out = new FileOutputStream(stamp)) {
            out.write(sha.getBytes(StandardCharsets.UTF_8));
        }
    }

    private String readAsset(String asset) throws IOException {
        try (InputStream in = context.getAssets().open(asset)) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            return bos.toString("UTF-8");
        }
    }

    private static String readText(File file) {
        try (FileInputStream in = new FileInputStream(file)) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[512];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            return bos.toString("UTF-8").trim();
        } catch (IOException e) {
            return "";
        }
    }

    /**
     * 删除/重建虚拟机：先停机，再按需删掉持久化磁盘镜像和解包出来的 rootfs。
     *
     * <p>不删 APK 里的原始资源（那是只读的），只删运行时产物，所以下次 `start()`
     * 会得到一台"全新"的虚拟机（磁盘会重新 mkfs + 解包）。
     *
     * @param deleteDisk   删 `files/linuxvm/disk.img`
     * @param deleteRootfs 删 `files/linuxvm/alpine/`（下次启动重新解压 kernel/rootfs）
     */
    public synchronized JSObject reset(boolean deleteDisk, boolean deleteRootfs) throws Exception {
        stop(true);
        clearPortForwards();
        JSONArray deleted = new JSONArray();
        long freed = 0;

        if (deleteDisk) {
            File disk = diskFile();
            if (disk.isFile()) {
                freed += disk.length();
                if (disk.delete()) deleted.put(disk.getAbsolutePath());
            }
        }
        if (deleteRootfs) {
            File dir = rootfsDir();
            if (dir.isDirectory()) {
                for (File f : listFilesRecursive(dir)) {
                    freed += f.length();
                }
                if (deleteRecursive(dir)) deleted.put(dir.getAbsolutePath());
            }
        }
        // 日志和 marker 一起清掉，避免误导
        File[] leftovers = {new File(workDir(), "boot.log"), new File(rootfsDir(), ".rootfs-ok"),
                new File(workDir(), "disk.img.stamp")};
        for (File f : leftovers) {
            if (f.isFile() && f.delete()) deleted.put(f.getAbsolutePath());
        }

        JSObject ret = new JSObject();
        ret.put("deletedPaths", deleted);
        ret.put("freedBytes", freed);
        ret.put("state", state.name().toLowerCase(Locale.ROOT));
        return ret;
    }

    private static java.util.List<File> listFilesRecursive(File dir) {
        java.util.List<File> out = new java.util.ArrayList<>();
        File[] kids = dir.listFiles();
        if (kids == null) return out;
        for (File k : kids) {
            if (k.isDirectory()) out.addAll(listFilesRecursive(k));
            else out.add(k);
        }
        return out;
    }

    private static boolean deleteRecursive(File file) {
        if (file.isDirectory()) {
            File[] kids = file.listFiles();
            if (kids != null) {
                for (File k : kids) deleteRecursive(k);
            }
        }
        return file.delete();
    }


    /**
     * `-netdev` 的取值：user-mode（SLIRP）+ 端口转发规则。
     *
     * <p>所有规则统一存在 {@link #portForwards} 里（`start({forwardPorts})` 的字符串在
     * {@link #start} 里被解析进同一张表）。这里只遍历规则表：唯一数据源，
     * `listPortForwards()` / `removePortForward()` 和 QEMU 实际参数才不会脱节。
     */
    private String netDevSpec() {
        StringBuilder sb = new StringBuilder("user,id=net0");
        synchronized (portForwardLock) {
            for (PortForward pf : portForwards.values()) {
                if (pf.enabled) {
                    sb.append(",hostfwd=tcp:127.0.0.1:").append(pf.hostPort)
                            .append("-:").append(pf.guestPort);
                }
            }
        }
        return sb.toString();
    }

    /**
     * 把 `start({ forwardPorts })` 的字符串解析进 {@link #portForwards}。
     *
     * <p>以前这串只存在 {@link #forwardPorts} 字段里、直接拼进 QEMU 的 -netdev，而
     * `setPortForward()` 的规则存在另一张表。结果：`listPortForwards()` 看不到启动参数里的
     * 规则，`removePortForward()` 对它们“假成功”。现在两种规则同一张表：
     *
     * <ul>
     *   <li>上一次 start 字符串解析出来的规则先移除；运行时 setPortForward 的规则保留；</li>
     *   <li>新字符串和运行时规则撞同一个 hostPort 时，**启动参数优先**（和以前 -netdev 的
     *       拼接顺序一致）；</li>
     *   <li>非法/重复条目按老样子记日志后忽略，不会让 start 失败。</li>
     * </ul>
     */
    private void applyStartForwardPorts(String raw) {
        synchronized (portForwardLock) {
            for (Integer host : staticForwardHosts) {
                portForwards.remove(host);
            }
            staticForwardHosts.clear();
            if (raw == null) {
                return;
            }
            for (String part : raw.split(",")) {
                String rule = part.trim();
                if (rule.isEmpty()) {
                    continue;
                }
                String[] pair = rule.split(":");
                if (pair.length != 2) {
                    Log.w(TAG, "ignoring bad forwardPorts entry: " + rule);
                    continue;
                }
                try {
                    int hostPort = Integer.parseInt(pair[0].trim());
                    int guestPort = Integer.parseInt(pair[1].trim());
                    if (hostPort < 1 || hostPort > 65535 || guestPort < 1 || guestPort > 65535) {
                        Log.w(TAG, "ignoring out-of-range forwardPorts entry: " + rule);
                        continue;
                    }
                    if (hostPort == guestPort) {
                        Log.w(TAG, "ignoring forwardPorts entry with hostPort == guestPort: " + rule);
                        continue;
                    }
                    if (!staticForwardHosts.add(hostPort)) {
                        Log.w(TAG, "ignoring duplicate forwardPorts host port: " + rule);
                        continue;
                    }
                    portForwards.put(hostPort, new PortForward(hostPort, guestPort, true));
                } catch (NumberFormatException e) {
                    Log.w(TAG, "ignoring non-numeric forwardPorts entry: " + rule);
                }
            }
        }
    }

    // ------------------------------------------------------- port forwarding

    /**
     * 新建/覆盖一条端口转发规则（宿主 127.0.0.1:hostPort → 客户机 guestPort）。
     *
     * <p>运行中通过 QEMU HMP monitor 立刻生效；未运行时只存进 map，等下次
     * {@link #start} 由 {@link #netDevSpec} 拼成 `hostfwd`。新规则添加失败会回滚旧规则
     * （否则会出现"改一下端口转发就全没了"）。
     */
    public JSObject setPortForward(int hostPort, int guestPort, boolean enabled) throws Exception {
        if (state == State.STARTING || state == State.STOPPING) {
            throw new IllegalStateException("BUSY_STARTING: VM 正在启动/停止，稍后再设置端口转发");
        }
        if (hostPort < 1 || hostPort > 65535 || guestPort < 1 || guestPort > 65535) {
            throw new IllegalArgumentException("INVALID_PORT: hostPort/guestPort 必须在 1..65535");
        }
        if (hostPort == guestPort) {
            throw new IllegalArgumentException("INVALID_PORT: hostPort 不能等于 guestPort");
        }
        synchronized (portForwardLock) {
            PortForward old = portForwards.get(hostPort);
            if (isRunning() && old != null && old.enabled) {
                monitorForwardRemove(hostPort);
            }
            if (enabled && isRunning()) {
                try {
                    monitorForwardAdd(hostPort, guestPort);
                } catch (Exception e) {
                    // 新规则加不上时，尽量把旧规则恢复，避免“改一下端口转发就全没了”。
                    boolean restored = false;
                    if (old != null && old.enabled && isRunning()) {
                        try {
                            monitorForwardAdd(old.hostPort, old.guestPort);
                            restored = true;
                        } catch (Exception ignored) {
                        }
                    }
                    if (old != null && old.enabled && !restored) {
                        // 回滚也失败：不能继续让 status 报 active:true。
                        portForwards.remove(hostPort);
                        staticForwardHosts.remove(hostPort);
                    }
                    throw e;
                }
            }
            PortForward pf = new PortForward(hostPort, guestPort, enabled);
            portForwards.put(hostPort, pf);
            // 运行时设置后这条规则归运行时管，不再被下一次 start 的字符串清掉。
            staticForwardHosts.remove(hostPort);
            return portForwardObject(pf);
        }
    }

    /**
     * 开关一条已存在的规则（端口不变）。运行中即时增删 hostfwd；未运行只改期望状态。
     */
    public JSObject setPortForwardEnabled(int hostPort, boolean enabled) throws Exception {
        if (state == State.STARTING || state == State.STOPPING) {
            throw new IllegalStateException("BUSY_STARTING: VM 正在启动/停止，稍后再切换端口转发");
        }
        synchronized (portForwardLock) {
            PortForward old = portForwards.get(hostPort);
            if (old == null) {
                throw new IllegalArgumentException("NOT_FOUND: 没有 hostPort=" + hostPort + " 的转发规则");
            }
            if (isRunning()) {
                if (enabled && !old.enabled) {
                    monitorForwardAdd(hostPort, old.guestPort);
                } else if (!enabled && old.enabled) {
                    monitorForwardRemove(hostPort);
                }
            }
            PortForward pf = new PortForward(hostPort, old.guestPort, enabled);
            portForwards.put(hostPort, pf);
            return portForwardObject(pf);
        }
    }

    /**
     * 删除规则：运行中先移除 hostfwd，再从 map 删除。
     *
     * @return true = 确实删掉了一条规则；false = 本来就没有这条规则（不再“假成功”）
     */
    public boolean removePortForward(int hostPort) throws Exception {
        synchronized (portForwardLock) {
            PortForward old = portForwards.get(hostPort);
            if (old == null) {
                staticForwardHosts.remove(hostPort);
                return false;
            }
            if (isRunning() && old.enabled) {
                try {
                    monitorForwardRemove(hostPort);
                } catch (Exception e) {
                    // hostfwd_remove 失败通常表示 QEMU 里本来就没有这条（例如启动时
                    // hostfwd 绑端口失败）。规则表还是要清掉，避免留下“幽灵规则”。
                    Log.w(TAG, "hostfwd_remove failed for " + hostPort + ": " + e.getMessage());
                }
            }
            portForwards.remove(hostPort);
            staticForwardHosts.remove(hostPort);
            return true;
        }
    }

    /**
     * 规则列表。`enabled` 是期望状态，`active` 是"此刻是否真的在监听"
     * （VM 停止后规则还在，但 active=false）。
     */
    public JSONArray listPortForwards() {
        JSONArray arr = new JSONArray();
        synchronized (portForwardLock) {
            for (PortForward pf : portForwards.values()) {
                arr.put(portForwardObject(pf));
            }
        }
        return arr;
    }

    /**
     * 清空所有规则（reset 时用）。
     */
    public void clearPortForwards() {
        synchronized (portForwardLock) {
            for (PortForward pf : portForwards.values()) {
                if (pf.enabled && isRunning()) {
                    try {
                        monitorForwardRemove(pf.hostPort);
                    } catch (Exception ignored) {
                    }
                }
            }
            portForwards.clear();
            staticForwardHosts.clear();
            forwardPorts = null;
        }
    }

    private JSObject portForwardObject(PortForward pf) {
        JSObject o = new JSObject();
        o.put("hostPort", pf.hostPort);
        o.put("guestPort", pf.guestPort);
        o.put("enabled", pf.enabled);
        o.put("active", pf.enabled && isRunning());
        return o;
    }

    /** 通过 QEMU HMP monitor 动态加 hostfwd。 */
    private void monitorForwardAdd(int hostPort, int guestPort) throws Exception {
        String response = monitorCommand("hostfwd_add net0 tcp:127.0.0.1:" + hostPort + "-:" + guestPort);
        if (monitorFailed(response)) {
            throw new IllegalStateException("PORT_FORWARD_FAILED: " + response.trim());
        }
    }

    private void monitorForwardRemove(int hostPort) throws Exception {
        String response = monitorCommand("hostfwd_remove net0 tcp:127.0.0.1:" + hostPort);
        if (monitorFailed(response)) {
            throw new IllegalStateException("PORT_FORWARD_FAILED: " + response.trim());
        }
    }

    private boolean monitorFailed(String response) {
        String lower = response.toLowerCase(Locale.ROOT);
        return lower.contains("could not") || lower.contains("error:") || lower.contains("invalid parameter");
    }

    private String monitorCommand(String command) throws Exception {
        File monitor = monitorSocketFile();
        if (!monitor.exists()) {
            throw new IOException("MONITOR_UNAVAILABLE: QEMU monitor socket 不存在（" + monitor + "）");
        }
        LocalSocket socket = new LocalSocket();
        try {
            socket.connect(new LocalSocketAddress(monitorSocketFile().getAbsolutePath(),
                    LocalSocketAddress.Namespace.FILESYSTEM));
            socket.setSoTimeout(3000);
            InputStream in = socket.getInputStream();
            OutputStream out = socket.getOutputStream();
            readMonitorPrompt(in); // 初始 banner/prompt
            out.write((command + "\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
            return readMonitorPrompt(in);
        } finally {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    private String readMonitorPrompt(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] chunk = new byte[1024];
        while (true) {
            int n = in.read(chunk);
            if (n < 0) {
                break;
            }
            buf.write(chunk, 0, n);
            String text = buf.toString("UTF-8");
            if (text.contains("(qemu)")) {
                break;
            }
        }
        return buf.toString("UTF-8");
    }

    /** String.join 是 API 26+；minSdk 24 上会 NoSuchMethodError。 */
    private static String joinArgs(java.util.List<String> args) {
        StringBuilder sb = new StringBuilder();
        for (String a : args) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(a);
        }
        return sb.toString();
    }

    /** Ensures the disk image exists with the requested (sparse) size. */
    private void ensureDisk(int sizeMb) throws IOException {
        File disk = diskFile();
        long want = (long) sizeMb * 1024 * 1024;
        if (disk.isFile()) {
            long current = disk.length();
            if (current == want) {
                return;
            }
            if (current > want) {
                // 绝不截断正在使用的 ext4；保留现有更大的磁盘（status.diskBytes 会显示实际大小）。
                // 旧实现直接 throw，导致用默认 diskSizeMb 重启大磁盘 VM 永远失败。
                Log.w(TAG, "disk.img is larger than requested (" + current + " > " + want
                        + "); keeping existing size");
                return;
            }
        }
        try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(disk, "rw")) {
            raf.setLength(want);   // sparse: no blocks are allocated until written
        }
    }

    /** Where the guest sees {@link #shareDir()} (9p mount, created by /init). */
    public static final String GUEST_SHARE_DIR = "/mnt/host";

    private File stderrSocketFile() {
        return new File(workDir(), "ttyAMA1.sock");
    }

    private File monitorSocketFile() {
        return new File(workDir(), "monitor.sock");
    }

    private File consoleSocketFile() {
        return new File(workDir(), "ttyAMA0.sock");
    }

    private String nativeLibraryDir() {
        return context.getApplicationInfo().nativeLibraryDir;
    }

    private File qemuBinary() {
        return new File(nativeLibraryDir(), "libqemu-system-aarch64.so");
    }

    // ----------------------------------------------------------------- status

    /**
     * 当前状态机状态（volatile 读，无需加锁）。
     */
    public State getState() {
        return state;
    }

    /**
     * 是否"活着"：STARTING / RUNNING / STOPPING 都算（用于 API 校验与 stop 幂等），
     * 需要"能执行命令"请判 {@code getState() == RUNNING}。
     */
    public boolean isRunning() {
        State s = state;
        return s == State.STARTING || s == State.RUNNING || s == State.STOPPING;
    }

    /**
     * 状态快照（getStatus 的返回体）：state/running/pid/startedAt/uptime/exitCode/
     * lastError/rootfsMode/persistence/portForwards/shareDir 等。
     *
     * <p>只读内存 + 少量文件 stat，所以直接跑在 bridge 线程。
     */
    public JSObject status() {
        JSObject ret = new JSObject();
        ret.put("state", state.name().toLowerCase(Locale.ROOT));
        ret.put("running", isRunning());
        if (startedAt > 0) {
            ret.put("startedAt", startedAt);
            ret.put("uptimeMs", Math.max(0, (stoppedAt > 0 ? stoppedAt : System.currentTimeMillis()) - startedAt));
        }
        if (exitCode != Integer.MIN_VALUE) {
            ret.put("exitCode", exitCode);
        }
        ret.put("memoryMb", memoryMb);
        ret.put("cpus", cpus);
        ret.put("consoleTty", "/dev/ttyAMA0");
        ret.put("stderrTty", "/dev/ttyAMA1");
        ret.put("persistence", "disk".equals(rootfsMode) ? "disk" : (persistent ? "data-disk" : "none"));
        ret.put("rootfsMode", rootfsMode);
        ret.put("forwardPorts", forwardPorts == null ? "" : forwardPorts);
        ret.put("portForwards", listPortForwards());
        ret.put("shareDir", shareDir().getAbsolutePath());
        ret.put("guestShareDir", GUEST_SHARE_DIR);
        if (persistent) {
            ret.put("diskBytes", diskFile().length());
        }
        if (lastError != null) {
            ret.put("lastError", lastError);
        }
        return ret;
    }

    /** Reads the bundled manifest (versions/sizes) without touching the VM. */
    public JSObject info() {
        JSObject ret = new JSObject();
        ret.put("distribution", "alpine");
        ret.put("engine", "qemu-tcg");
        ret.put("architecture", "aarch64");
        ret.put("rootfsMode", rootfsMode);
        ret.put("nativeExecution", false);
        ret.put("apkAvailable", true);
        ret.put("executable", qemuBinary().getAbsolutePath());
        ret.put("executablePresent", qemuBinary().isFile());
        ret.put("runtimeExtracted", rootfsFile().isFile() && kernelFile().isFile());
        try (InputStream in = context.getAssets().open("linux/manifest.json")) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            JSONObject manifest = new JSONObject(bos.toString("UTF-8"));
            ret.put("distributionVersion", manifest.optString("distributionVersion"));
            ret.put("kernelRelease", manifest.optString("kernelRelease"));
            JSONObject qemu = manifest.optJSONObject("qemu");
            if (qemu != null) {
                ret.put("qemuVersion", qemu.optString("version"));
                ret.put("qemuBytes", qemu.optLong("bytes"));
            }
            JSONObject kernel = manifest.optJSONObject("kernel");
            if (kernel != null) {
                ret.put("kernelBytes", kernel.optLong("bytes"));
            }
            JSONObject rootfs = manifest.optJSONObject("rootfs");
            if (rootfs != null) {
                ret.put("rootfsBytes", rootfs.optLong("bytes"));
            }
            ret.put("runtimeBundled", true);
        } catch (Exception e) {
            ret.put("runtimeBundled", false);
            ret.put("runtimeError", "assets/linux/manifest.json missing: run `npm run fetch-runtime` "
                    + "in plugins/capacitor-linux, then `npm run build:plugins`");
        }
        ret.put("state", state.name().toLowerCase(Locale.ROOT));
        return ret;
    }

    // ------------------------------------------------------------------- start

    /** Boots the VM. Blocking; call from a worker thread. */
    public void start(int memoryMb, int cpus, String extraKernelArgs, long bootTimeoutMs,
                      boolean persistent, int diskSizeMb, String rootfsMode,
                      String forwardPorts) throws Exception {
        if (isRunning()) {
            throw new IllegalStateException("ALREADY_RUNNING");
        }
        if (!qemuBinary().isFile()) {
            throw new IllegalStateException("ENGINE_MISSING: " + qemuBinary() + " not found. "
                    + "The host app must package native libraries with extractNativeLibs=true "
                    + "(android.packaging.jniLibs.useLegacyPackaging = true) and the plugin's "
                    + "runtime/ must have been generated with `npm run fetch-runtime`.");
        }
        // 先进入 STARTING 再解包/建盘：首次启动要复制几十 MB，期间 stop() 必须
        // 能看到 VM 是“启动中”，而不是静默 no-op。
        try {
        long thisRun = runSeq.incrementAndGet();
        this.runId = thisRun;
        CountDownLatch thisReady = new CountDownLatch(1);
        this.stopRequested = false;
        this.exitCode = Integer.MIN_VALUE;
        this.lastError = null;
        this.startedAt = 0L;
        this.stoppedAt = 0L;
        setState(State.STARTING, null);
        try {
            ensureRuntimeExtracted();
        } catch (Exception e) {
            lastError = "runtime extraction failed: " + e.getMessage();
            setState(State.ERROR, lastError);
            throw e;
        }
        if (stopRequested) {
            lastError = "start aborted by stop() before QEMU launch";
            setState(State.STOPPED, lastError);
            throw new IllegalStateException("START_ABORTED: " + lastError);
        }

        this.memoryMb = memoryMb;
        this.cpus = cpus;
        this.persistent = persistent;
        this.rootfsMode = "disk".equalsIgnoreCase(rootfsMode) ? "disk" : "ram";
        this.forwardPorts = forwardPorts;
        // 启动参数里的端口转发也进规则表（否则 list/remove 看不到它们）。
        // 必须在 netDevSpec() 之前执行。
        applyStartForwardPorts(forwardPorts);
        this.diskSizeMb = diskSizeMb;

        File dir = workDir();
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("cannot create " + dir);
        }
        File share = shareDir();
        if (!share.isDirectory()) {
            throw new IOException("cannot create share dir " + share);
        }
        // 上一轮 exec 的投递文件（req-/out-/err-/code-/kill-/running-）如果残留，
        // 客户机代理会去执行旧请求；崩溃退出时也可能留下垃圾，这里统一清掉。
        cleanupExecDropDir();

        // Stale sockets from a previous run would make QEMU refuse to bind.
        for (File stale : new File[]{consoleSocketFile(), stderrSocketFile(), monitorSocketFile()}) {
            if (stale.exists() && !stale.delete()) {
                Log.w(TAG, "could not delete stale socket " + stale);
            }
        }

        List<String> cmd = new ArrayList<>();
        cmd.add(qemuBinary().getAbsolutePath());
        cmd.add("-M");
        cmd.add("virt");
        cmd.add("-cpu");
        cmd.add("max");
        cmd.add("-smp");
        cmd.add(String.valueOf(cpus));
        cmd.add("-m");
        cmd.add(String.valueOf(memoryMb));
        cmd.add("-display");
        cmd.add("none");
        // Both serial ports are unix sockets owned by QEMU: a pipe on stdio
        // buffers guest input unpredictably (a write can sit until the next
        // write wakes it), a socket delivers immediately and keeps the two
        // channels symmetric.
        cmd.add("-chardev");
        cmd.add("socket,id=ttyS0,path=" + consoleSocketFile().getAbsolutePath() + ",server=on,wait=off");
        cmd.add("-serial");
        cmd.add("chardev:ttyS0");         // /dev/ttyAMA0: the console (stdin + stdout)
        cmd.add("-chardev");
        cmd.add("socket,id=ttyS1,path=" + stderrSocketFile().getAbsolutePath() + ",server=on,wait=off");
        cmd.add("-serial");
        cmd.add("chardev:ttyS1");         // /dev/ttyAMA1: exec()'s stderr side-channel
        // HMP monitor：运行时 hostfwd_add/hostfwd_remove，用于端口转发开关。
        cmd.add("-monitor");
        cmd.add("unix:" + monitorSocketFile().getAbsolutePath() + ",server=on,wait=off");
        cmd.add("-netdev");
        cmd.add(netDevSpec());
        cmd.add("-device");
        // mmio 变体：实测 virtio-net-pci 会让这台机器上的 QEMU 直接退出，
        // 所以用 virtio-net-device；它需要客户机加载 virtio_mmio.ko
        // （已加进 background-modules，ram 模式也会加载）。
        cmd.add("virtio-net-device,netdev=net0");
        // Host <-> guest file share. The guest mounts this at /mnt/host
        // (see scripts/vm/init.sh); security_model=none maps all guest access
        // to the app's uid, which is what we want inside our own sandbox.
        cmd.add("-virtfs");
        cmd.add("local,path=" + shareDir().getAbsolutePath()
                + ",mount_tag=hostshare,security_model=none,multidevs=remap");
        if ("disk".equals(rootfsMode)) {
            // Persistent root: /dev/vda is a raw ext4 image the guest formats on
            // first boot, /dev/vdb is the read-only tar payload it unpacks once.
            // Everything (including `apk add`) then lives on the disk.
            ensureDisk(diskSizeMb);
            ensureRootfsPayload();
            cmd.add("-drive");
            cmd.add("file=" + diskFile().getAbsolutePath()
                    + ",format=raw,if=virtio,cache=writeback");
            cmd.add("-drive");
            cmd.add("file=" + rootfsTarFile().getAbsolutePath()
                    + ",format=raw,if=virtio,readonly=on");
        } else if (persistent) {
            // Legacy "data disk only" mode: rootfs stays in RAM, /root & friends
            // are bind-mounted onto the disk.
            ensureDisk(diskSizeMb);
            cmd.add("-drive");
            cmd.add("file=" + diskFile().getAbsolutePath()
                    + ",format=raw,if=virtio,cache=writeback");
        }
        cmd.add("-kernel");
        cmd.add(kernelFile().getAbsolutePath());
        cmd.add("-initrd");
        cmd.add(rootfsFile().getAbsolutePath());
        // capinux.rootfs tells the bootstrap init whether to expect a disk
        // (scripts/vm/init-bootstrap.sh): with "ram" it skips the /dev/vda wait.
        StringBuilder args = new StringBuilder("console=ttyAMA0 rdinit=/init loglevel=6 panic=1 capinux.rootfs=")
                .append(rootfsMode);
        if (extraKernelArgs != null && !extraKernelArgs.trim().isEmpty()) {
            args.append(' ').append(extraKernelArgs.trim());
        }
        cmd.add("-append");
        cmd.add(args.toString());
        cmd.add("-no-reboot");            // panic=1 reboots -> QEMU exits, app survives
        configSummary = "qemu " + joinArgs(cmd);

        // 解包/建盘期间可能被 stop()：不要再启动 QEMU。
        if (stopRequested) {
            lastError = "start aborted by stop() before QEMU launch";
            setState(State.STOPPED, lastError);
            throw new IllegalStateException("START_ABORTED: " + lastError);
        }

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(dir);
        java.util.Map<String, String> env = pb.environment();
        env.put("LD_LIBRARY_PATH", nativeLibraryDir());  // QEMU's bundled .so closure
        env.put("HOME", dir.getAbsolutePath());
        env.put("TMPDIR", new File(dir, "tmp").getAbsolutePath());
        env.put("TZ", "UTC");
        new File(dir, "tmp").mkdirs();

        Process p;
        try {
            p = pb.start();
        } catch (Exception e) {
            // 启动失败必须回滚状态，否则 start() 永远 ALREADY_RUNNING、stop() 永远 STOPPING。
            lastError = "failed to start QEMU: " + e;
            setState(State.ERROR, lastError);
            throw new IllegalStateException(lastError, e);
        }
        this.process = p;
        this.startedAt = System.currentTimeMillis();

        try {
            startPumps(p, thisRun, thisReady);
        } catch (RuntimeException e) {
            // 控制台 socket 不可用（不能交互）——直接收尾，别让它干等 bootTimeout。
            lastError = e.getMessage();
            setState(State.ERROR, lastError);
            killProcess();
            closeQuietly();
            throw e;
        }

        // Wait for /init's readiness marker; a TCG boot takes ~10-20 s on a phone.
        boolean ready = thisReady.await(bootTimeoutMs, TimeUnit.MILLISECONDS);
        if (!ready) {
            String detail = "VM did not become ready within " + (bootTimeoutMs / 1000) + "s";
            if (!isAlive(p)) {
                detail = "VM process exited before becoming ready (code " + exitValueOf(p) + ")";
            }
            lastError = detail;
            setState(State.ERROR, detail);
            killProcess();
            throw new IllegalStateException("BOOT_TIMEOUT: " + detail);
        }
        // stop()/崩溃可能与 ready 同时发生：不要无条件覆盖成 RUNNING。
        if (stopRequested || !isAlive(p)) {
            String detail = stopRequested ? "start aborted by stop()" : "VM exited during boot";
            lastError = detail;
            if (state == State.STARTING) {
                setState(State.STOPPED, detail);
            }
            killProcess();
            throw new IllegalStateException("START_ABORTED: " + detail);
        }
        if (state == State.STARTING) {
            setState(State.RUNNING, null);
        }
        } catch (Exception startError) {
            // 解包/建盘/参数校验等准备阶段失败时，必须把 STARTING 收尾成 ERROR，
            // 否则状态会永久卡在 STARTING。
            if (state == State.STARTING) {
                lastError = startError.getMessage() == null ? startError.toString() : startError.getMessage();
                setState(State.ERROR, lastError);
                killProcess();
                closeQuietly();
            }
            throw startError;
        }
    }

    private void startPumps(Process p, long generation, CountDownLatch ready) {
        // QEMU creates the listening sockets during chardev setup; connect with
        // a short retry loop before reading from them.
        consoleSocket = connectSocket(consoleSocketFile(), "console");
        stderrSocket = connectSocket(stderrSocketFile(), "stderr");
        stderrAvailable = stderrSocket != null;
        if (consoleSocket == null) {
            // 控制台 socket 连不上 = 客户机根本没法交互。以前这里只记日志，
            // start() 会一直等 READY 标记等满 bootTimeout（默认 180s）才超时，
            // 用户看到的就是"卡了 3 分钟才报错"。现在直接快速失败。
            Log.e(TAG, "console socket missing: cannot talk to the guest");
            listener.onEngineLog("error: /dev/ttyAMA0 socket unavailable");
            throw new IllegalStateException("CONSOLE_UNAVAILABLE: /dev/ttyAMA0 socket did not appear");
        }

        stdoutPump = new Thread(() -> pump(consoleSocket, false, generation, ready), "caphinux-console");
        stderrPump = new Thread(() -> pump(stderrSocket, true, generation, ready), "caphinux-ttyS1");
        enginePump = new Thread(() -> pumpEngine(p.getErrorStream(), generation), "caphinux-qemu-stderr");
        // QEMU stdout 也必须排空：ProcessBuilder 默认 PIPE，超过管道容量会把 QEMU 卡死。
        engineOutPump = new Thread(() -> pumpEngine(p.getInputStream(), generation), "caphinux-qemu-stdout");
        waiter = new Thread(() -> waitForExit(p, generation, ready), "caphinux-wait");
        for (Thread t : new Thread[]{stdoutPump, stderrPump, enginePump, engineOutPump, waiter}) {
            t.setDaemon(true);
            t.start();
        }
        if (consoleSocket != null) {
            try {
                consoleOut = consoleSocket.getOutputStream();
            } catch (IOException e) {
                Log.e(TAG, "console output stream: " + e.getMessage());
            }
        }
    }

    /** Connects to one of QEMU's unix-socket chardevs, retrying until it exists. */
    private LocalSocket connectSocket(File path, String label) {
        for (int i = 0; i < 200; i++) {
            if (process == null || !isAlive(process)) {
                Log.w(TAG, "qemu exited before the " + label + " socket appeared");
                return null;
            }
            LocalSocket s = new LocalSocket();
            try {
                s.connect(new LocalSocketAddress(path.getAbsolutePath(),
                        LocalSocketAddress.Namespace.FILESYSTEM));
                return s;
            } catch (IOException e) {
                try {
                    s.close();
                } catch (IOException ignored) {
                }
                try {
                    Thread.sleep(50);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return null;
                }
            }
        }
        Log.w(TAG, label + " socket unavailable: " + path);
        return null;
    }

    /** Reads one chardev socket. {@code socket == null} -> nothing to read. */
    private void pump(LocalSocket socket, boolean isStderrChannel, long generation, CountDownLatch ready) {
        if (socket == null) {
            return;
        }
        byte[] buf = new byte[8192];
        // 增量 UTF-8 解码：中文字/emoji 可能被切在两个 read 之间，
        // 每块独立 new String(...) 会把它变成 U+FFFD（乱码）。
        // 用 CharsetDecoder + ByteBuffer 残留，跨块保持半个字符。
        CharsetDecoder utf8Decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPLACE)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPLACE);
        java.nio.ByteBuffer utf8In = java.nio.ByteBuffer.allocate(buf.length + 16);
        // The readiness marker can straddle two reads, so match against a
        // rolling tail instead of the current chunk alone.
        StringBuilder readyTail = new StringBuilder();
        try {
            InputStream src = socket.getInputStream();
            while (generation == runId) {
                int n = src.read(buf);
                if (n < 0) {
                    break;
                }
                if (n == 0) {
                    continue;
                }
                String chunk;
                {
                    utf8In.put(buf, 0, n);
                    utf8In.flip();
                    java.nio.CharBuffer chars = java.nio.CharBuffer.allocate(
                            (int) (utf8In.remaining() * 1.2) + 16);
                    utf8Decoder.decode(utf8In, chars, false);
                    chars.flip();
                    chunk = chars.toString();
                    utf8In.compact();
                }
                if (!isStderrChannel && ready.getCount() > 0) {
                    readyTail.append(chunk);
                    if (readyTail.length() > 4096) {
                        readyTail.delete(0, readyTail.length() - 4096);
                    }
                    if (readyTail.indexOf(READY_MARKER) >= 0) {
                        ready.countDown();
                    }
                }
                if (generation != runId) {
                    break;
                }
                synchronized (captureLock) {
                    ExecCapture cap = isStderrChannel ? errCapture : outCapture;
                    if (cap != null) {
                        cap.append(chunk);
                    }
                }
                try {
                    listener.onOutput(isStderrChannel, chunk);
                } catch (Throwable dispatchError) {
                    // 单个监听器异常不能杀死 pump，否则 QEMU 的输出没人读，终端会假死。
                    Log.w(TAG, "console listener failed: " + dispatchError);
                }
            }
        } catch (Exception e) {
            // Socket/stream closed when the VM stops; not an error.
            Log.d(TAG, "pump(" + isStderrChannel + ") ended: " + e.getMessage());
        }
    }

    private void pumpEngine(InputStream in, long generation) {
        byte[] buf = new byte[4096];
        StringBuilder line = new StringBuilder();
        try {
            int n;
            while (generation == runId && (n = in.read(buf)) >= 0) {
                for (int i = 0; i < n; i++) {
                    char c = (char) (buf[i] & 0xff);
                    if (c == '\n') {
                        if (line.length() > 0) {
                            if (generation == runId) {
                                try {
                                    listener.onEngineLog(line.toString());
                                } catch (Throwable ignored) {
                                }
                            }
                            line.setLength(0);
                        }
                    } else if (c != '\r') {
                        line.append(c);
                    }
                }
            }
        } catch (IOException ignored) {
        }
        if (line.length() > 0 && generation == runId) {
            try {
                listener.onEngineLog(line.toString());
            } catch (Throwable ignored) {
            }
        }
    }

    private void waitForExit(Process p, long generation, CountDownLatch ready) {
        int code = 0;
        try {
            code = p.waitFor();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        // 旧进程的 waiter 不能影响新一代 VM：不 countDown 新 latch、不 close 新 socket、
        // 不覆盖新状态。旧 socket 随旧进程退出关闭。
        if (generation != runId) {
            Log.d(TAG, "stale waiter ignored (run " + generation + ", current " + runId + ")");
            return;
        }
        exitCode = code;
        stoppedAt = System.currentTimeMillis();
        long uptime = startedAt > 0 ? stoppedAt - startedAt : 0;
        boolean requested = stopRequested;
        State prevState = state;
        ready.countDown();   // 进程已经退出，别让 start() 干等到 bootTimeout
        closeQuietly();
        String reason = requested ? "requested" : (code == 0 ? "guest-exit" : "engine-exit");
        if (!requested && code == 0) {
            // guest 自己 `poweroff -f`：PSCI SYSTEM_OFF 正常退出，不是崩溃。
            // （panic 也会以 0 退出，这是 -no-reboot + panic=1 的已知取舍。）
            lastError = null;
            setState(State.STOPPED, null);
        } else if (!requested) {
            // 启动阶段失败（BOOT_TIMEOUT / QEMU 起不来）时 start() 已经 setState(ERROR)，
            // 这里不要把更明确的 error 覆盖成 crashed —— 否则用户会看到“没开机却 crashed”。
            if (prevState == State.ERROR) {
                setState(State.ERROR, lastError);
            } else {
                lastError = "VM exited unexpectedly (code " + code + ")";
                setState(State.CRASHED, lastError);
            }
        } else {
            setState(State.STOPPED, null);
        }
        listener.onExit(code, uptime, requested, reason);
    }

    // --------------------------------------------------------------------- I/O

    /**
     * 控制台写入专用的单线程执行器。
     *
     * <p>为什么需要：写 socket 是**阻塞**的。客户机不读控制台时（例如前台在跑
     * `sleep 60`，或者一次粘贴了 1MB），QEMU 的 chardev 缓冲塞满后 socket 写会一直阻塞，
     * 把 ioWorker 卡死 —— 连带 `stop()` 的 poweroff 也写不出去（实测 1MB 写入 12s 未返回）。
     *
     * <p>所以所有控制台写入都提交到这个线程，调用方只等一个有上限的时间：
     * 超时就返回 false（调用方报 `WRITE_PARTIAL`），数据仍在后台继续写、不会丢。
     */
    private final ExecutorService consoleWriter = new java.util.concurrent.ThreadPoolExecutor(
            1, 1, 0L, TimeUnit.MILLISECONDS,
            new java.util.concurrent.LinkedBlockingQueue<Runnable>(4),
            r -> {
                Thread t = new Thread(r, "caphinux-console-writer");
                t.setDaemon(true);
                return t;
            },
            // 队列满 = 客户机长期不消费；直接拒绝，调用方报 WRITE_PARTIAL，
            // 而不是把大段数据无限堆在内存里。
            (r, executor) -> {
                throw new java.util.concurrent.RejectedExecutionException("console writer busy");
            });

    /**
     * 写控制台并最多等待 {@code timeoutMs}。
     *
     * @return true = 已经写完；false = 超时（写入仍在后台继续，可能稍后完成）
     */
    public boolean writeConsole(byte[] data, long timeoutMs) throws IOException {
        if (!isRunning()) {
            throw new IllegalStateException("VM_NOT_RUNNING");
        }
        final java.util.concurrent.Future<?> future;
        try {
            future = consoleWriter.submit(() -> {
                try {
                    write(data);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException e) {
            // 队列满 = 这条数据压根没排队，不能告诉调用方“仍在后台继续写”。
            throw new IOException("WRITE_DROPPED: console writer queue is full; data was not queued", e);
        }
        try {
            future.get(Math.max(100, timeoutMs), TimeUnit.MILLISECONDS);
            return true;
        } catch (java.util.concurrent.TimeoutException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (java.util.concurrent.ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException && cause.getCause() instanceof IOException) {
                throw (IOException) cause.getCause();
            }
            throw new IOException(String.valueOf(cause), cause);
        }
    }

    /** Writes raw bytes to the guest console (what a user types in a terminal). */
    public void write(byte[] data) throws IOException {
        if (!isRunning()) {
            throw new IllegalStateException("VM_NOT_RUNNING");
        }
        for (byte b : data) {
            if (b == 0x03 || b == 0x1c) {   // Ctrl-C / Ctrl-\
                markInterrupt();
                break;
            }
        }
        synchronized (writeLock) {
            OutputStream out = consoleOut;
            if (out == null) {
                throw new IllegalStateException("CONSOLE_UNAVAILABLE");
            }
            out.write(data);
            out.flush();
        }
    }

    /** Notes that the user pressed an interrupt key (see {@link #execInterrupted}). */
    public void markInterrupt() {
        lastInterruptAt = System.currentTimeMillis();
        String id = execInFlightId;
        if (id == null) {
            return;
        }
        execInterrupted = true;
        // 通知客户机的 exec 代理 kill 掉这条命令（文件通道，不碰 tty）
        try {
            File kill = new File(execDropDir(), "kill-" + id);
            //noinspection ResultOfMethodCallIgnored
            kill.createNewFile();
        } catch (Exception e) {
            Log.w(TAG, "exec kill request failed: " + e.getMessage());
        }
    }

    /**
     * Runs {@code command} inside the guest and returns its separated output.
     *
     * <p>The command is base64-encoded so quotes/newlines survive the trip
     * through the console, written to a temp script and executed with
     * {@code sh}. stdout stays on ttyAMA0, stderr is redirected to ttyAMA1
     * (which the plugin reads from a socket), so the two streams never mix.
     */
    /** 当前正在跑的 exec 的 id（markInterrupt 用它写 kill 文件）。 */
    private volatile String execInFlightId = null;

    /**
     * 确认客户机的 exec 代理活着（它每轮都会 touch .alive）。
     *
     * <p>代理没起来时（9p 没挂上、init 脚本被改坏等），exec 只会一直等到超时，
     * 报错信息也看不出原因。这里快速失败，给出可操作的错误。
     */
    private void ensureExecAgentAlive(File dir) throws IllegalStateException {
        File alive = new File(dir, ".alive");
        long now = System.currentTimeMillis();
        if (alive.isFile() && now - alive.lastModified() < 10000) {
            return;
        }
        // 给启动留够余量：客户机的代理要等 9p 挂载完成后才起来（/mnt/host 是后台挂载的），
        // 实测 start() 刚 resolve 时它可能还没就绪。
        long deadline = now + 30000;
        while (System.currentTimeMillis() < deadline) {
            if (alive.isFile() && System.currentTimeMillis() - alive.lastModified() < 10000) {
                return;
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        throw new IllegalStateException(
                "EXEC_AGENT_UNAVAILABLE: 客户机的 exec 代理没有响应（9p 共享目录 /mnt/host 未挂载，"
                        + "或 /init 里的 exec-agent 没起来）");
    }

    /** 清掉 exec 投递目录里的残留（只删我们自己的前缀，保留用户文件）。 */
    private void cleanupExecDropDir() {
        File dir = new File(shareDir(), ".capinux-exec");
        // 上一轮遗留的 .alive（9p 上 mtime 可能还很新）会让 ensureExecAgentAlive
        // 误以为新客户机的 agent 已经起来。启动时必须清掉。
        //noinspection ResultOfMethodCallIgnored
        new File(dir, ".alive").delete();
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File f : files) {
            String name = f.getName();
            if (name.startsWith("req-") || name.startsWith("out-") || name.startsWith("err-")
                    || name.startsWith("code-") || name.startsWith("kill-")
                    || name.startsWith("running-") || name.startsWith("tmp-")) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
    }

    /** exec 请求/结果的投放目录（9p 共享目录里的隐藏子目录）。 */
    private File execDropDir() {
        File dir = new File(shareDir(), ".capinux-exec");
        if (!dir.isDirectory()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    private static void writeTextFile(File f, String text) throws IOException {
        FileOutputStream out = new FileOutputStream(f);
        try {
            out.write(text.getBytes(StandardCharsets.UTF_8));
            out.flush();
            out.getFD().sync();
        } finally {
            out.close();
        }
    }

    /** exec 单条输出的读取上限（8 MiB）。客户机可能产出 GB 级输出（`cat` 大文件），
     *  整块读进内存会直接把 App 打爆；超出部分截断并注明。 */
    private static final int MAX_EXEC_OUTPUT_BYTES = 8 * 1024 * 1024;

    private static String readTextFile(File f) {
        long length = f.length();
        try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
            int cap = (int) Math.min(length, MAX_EXEC_OUTPUT_BYTES);
            byte[] buf = new byte[cap];
            int read = 0;
            while (read < cap) {
                int n = in.read(buf, read, cap - read);
                if (n < 0) {
                    break;
                }
                read += n;
            }
            String text = new String(buf, 0, read, StandardCharsets.UTF_8);
            if (length > MAX_EXEC_OUTPUT_BYTES) {
                text += "\n[capinux: output truncated, " + length + " bytes total]";
            }
            return text;
        } catch (Exception e) {
            return "";
        }
    }

    /** 宿主侧的 apk 源配置文件名（放在 9p 共享目录里，客户机开机时读取）。 */
    public static final String MIRROR_FILE = ".capinux-mirror";
    /** 存在 = .capinux-mirror 是完整 repositories 内容（lines 模式），否则是 base URL。 */
    private static final String MIRROR_MODE_FILE = ".capinux-mirror-lines";

    private File mirrorFile() {
        return new File(shareDir(), MIRROR_FILE);
    }

    private File mirrorModeFile() {
        return new File(shareDir(), MIRROR_MODE_FILE);
    }

    /**
     * 设置 apk 源。
     *
     * <p>两种写法：
     * <ul>
     *   <li>{@code url} 传 base（如 {@code https://mirrors.tuna.tsinghua.edu.cn/alpine}），
     *       客户机会自动展开成 {@code <base>/v<major.minor>/main} 与 {@code .../community}；</li>
     *   <li>{@code lines} 传完整的多行 repositories 内容，原样写入。</li>
     * </ul>
     * 两者都为空 = 恢复出厂默认源。
     *
     * <p>配置存在 9p 共享目录里，所以 **ram / disk 两种模式都持久**（重启后仍生效）；
     * 虚拟机正在运行时还会立刻应用，不用重启。
     */
    public JSObject setApkMirror(String url, String[] lines) throws Exception {
        File f = mirrorFile();
        String content = null;
        if (lines != null && lines.length > 0) {
            StringBuilder sb = new StringBuilder();
            for (String line : lines) {
                if (line != null && !line.trim().isEmpty()) {
                    sb.append(line.trim()).append('\n');
                }
            }
            if (sb.length() > 0) {
                content = sb.toString();
            }
        } else if (url != null && !url.trim().isEmpty()) {
            content = url.trim() + "\n";
        }

        boolean applied = false;
        boolean fullLines = lines != null && lines.length > 0 && content != null;
        if (content == null) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
            //noinspection ResultOfMethodCallIgnored
            mirrorModeFile().delete();
        } else {
            writeTextFile(f, content);
            if (fullLines) {
                writeTextFile(mirrorModeFile(), "");
            } else {
                //noinspection ResultOfMethodCallIgnored
                mirrorModeFile().delete();
            }
        }
        if (isRunning()) {
            try {
                String arg = content == null ? "--reset" : (fullLines ? "--file" : "");
                JSObject result = exec("sh /etc/capinux/apply-mirror.sh " + arg + " 2>&1",
                        30000);
                applied = result.optInt("code", -1) == 0;
                if (!applied) {
                    Log.w(TAG, "apply mirror returned code " + result.optInt("code", -1)
                            + ": " + result.optString("stdout", ""));
                }
            } catch (Exception e) {
                Log.w(TAG, "apply mirror failed: " + e.getMessage());
            }
        }
        JSObject ret = getApkMirror();
        ret.put("applied", applied);
        return ret;
    }

    /** 读当前的 apk 源配置（不访问客户机）。 */
    public JSObject getApkMirror() {
        JSObject ret = new JSObject();
        File f = mirrorFile();
        JSONArray lines = new JSONArray();
        String url = null;
        if (f.isFile()) {
            String text = readTextFile(f);
            String[] parts = text.split("\n");
            for (String part : parts) {
                if (part != null && !part.trim().isEmpty()) {
                    lines.put(part.trim());
                }
            }
            if (lines.length() == 1) {
                try {
                    url = lines.getString(0);
                } catch (org.json.JSONException ignored) {
                    url = null;
                }
            }
        }
        ret.put("url", url);
        ret.put("lines", lines);
        ret.put("configured", lines.length() > 0);
        return ret;
    }

    /**
     * 在客户机里执行一条命令（文件通道）。
     *
     * <p>为什么不走 tty：Ctrl-C 会打乱 tty 的前台进程组，导致"中断之后下一句 exec
     * 永远等不到 BEGIN"（时序竞态，试过看门狗/独立串口/进程组 kill 都不稳）。
     * 这里把命令写成 9p 共享目录里的文件，由客户机的 /run/exec-agent.sh 执行并回写
     * out-/err-/code-，全程不碰 tty，也就不会被 Ctrl-C 影响。
     */
    public JSObject exec(String command, long timeoutMs) throws Exception {
        if (state != State.RUNNING) {
            throw new IllegalStateException("VM_NOT_RUNNING");
        }

        File dir = execDropDir();
        ensureExecAgentAlive(dir);

        String id = Long.toHexString(System.nanoTime());
        File req = new File(dir, "req-" + id);
        File out = new File(dir, "out-" + id);
        File err = new File(dir, "err-" + id);
        File code = new File(dir, "code-" + id);
        File kill = new File(dir, "kill-" + id);


        long t0 = System.currentTimeMillis();
        execInFlightId = id;
        execInterrupted = false;
        // 先写临时文件再原子 rename：客户机轮询 req-*，直接写 req-<id> 时可能
        // source 到只写了一半的命令（大命令尤其明显）。
        File reqTmp = new File(dir, "tmp-req-" + id);
        try {
            //noinspection ResultOfMethodCallIgnored
            out.delete();
            //noinspection ResultOfMethodCallIgnored
            err.delete();
            //noinspection ResultOfMethodCallIgnored
            code.delete();
            try {
                writeTextFile(reqTmp, command + "\n");
                if (!reqTmp.renameTo(req)) {
                    throw new IOException("atomic rename failed");
                }
            } catch (IOException e) {
                //noinspection ResultOfMethodCallIgnored
                reqTmp.delete();
                throw new IllegalStateException("EXEC_DROP_FAILED: " + e.getMessage());
            }
            final long tAfterReq = System.currentTimeMillis();

            long deadline = t0 + Math.max(1000, timeoutMs);
            boolean interrupted = false;
            boolean aborted = false;
            boolean outputLimit = false;
            long tSeen = 0L;
            while (System.currentTimeMillis() < deadline) {
                if (code.isFile()) {
                    tSeen = System.currentTimeMillis();
                    break;
                }
                // 防止 `yes`/`cat /dev/zero` 把宿主 9p 目录写到爆盘：到 2×8MiB
                // 就杀整组并返回 -2（读取时每个流仍各自截断到 8MiB）。
                if (out.length() + err.length() > MAX_EXEC_OUTPUT_BYTES * 2L) {
                    outputLimit = true;
                    try {
                        //noinspection ResultOfMethodCallIgnored
                        kill.createNewFile();
                    } catch (Exception ignored) {
                    }
                    break;
                }
                if (execInterrupted) {
                    interrupted = true;
                    break;
                }
                // 注意用 state != RUNNING 而不是 !isRunning()：STOPPING 也算“running”，
                // 用户 stop() 之后如果还等到 exec 超时（默认 30s）就太难受了。
                if (state != State.RUNNING) {
                    aborted = true;
                    break;
                }
                Thread.sleep(20);
            }

            boolean timedOut = !code.isFile() && !interrupted && !aborted && !outputLimit;
            int exitCode = -1;
            if (code.isFile()) {
                // 文件刚出现时内容可能还没落盘（9p + 客户机 flush），最多再等 1s
                String text = "";
                long waitUntil = System.currentTimeMillis() + 1000;
                while (System.currentTimeMillis() < waitUntil) {
                    text = readTextFile(code).trim();
                    if (!text.isEmpty()) {
                        break;
                    }
                    Thread.sleep(20);
                }
                try {
                    exitCode = Integer.parseInt(text);
                } catch (Exception ignored) {
                    exitCode = -1;
                }
            }
            if (timedOut) {
                // 超时也要把命令杀掉：否则客户机代理会一直堵在那条命令上，
                // 紧接着的下一次 exec 只能排队到超时（实测）。
                try {
                    //noinspection ResultOfMethodCallIgnored
                    kill.createNewFile();
                } catch (Exception ignored) {
                    // ignore
                }
            }
            if (interrupted) {
                exitCode = 130;
                // 等客户机代理把这条请求收尾（写回 code-<id>），否则它会继续堵在
                // 被打断的命令上，紧接着的 exec 会排在后面直到超时。
                long waitUntil = System.currentTimeMillis() + 3000;
                while (System.currentTimeMillis() < waitUntil && !code.isFile() && isRunning()) {
                    Thread.sleep(20);
                }
            }
            if (outputLimit) {
                exitCode = -2;
                long waitUntil = System.currentTimeMillis() + 3000;
                while (System.currentTimeMillis() < waitUntil && !code.isFile() && isRunning()) {
                    Thread.sleep(20);
                }
            }
            if (timedOut) {
                long waitUntil = System.currentTimeMillis() + 3000;
                while (System.currentTimeMillis() < waitUntil && !code.isFile() && isRunning()) {
                    Thread.sleep(20);
                }
            }

            String stdout = readTextFile(out);
            String stderr = readTextFile(err);
            long tDone = System.currentTimeMillis();
            {
                android.util.Log.i(TAG, "exec timing: write=" + (tAfterReq - t0)
                        + "ms guest=" + ((tSeen == 0 ? tDone : tSeen) - tAfterReq)
                        + "ms read=" + (tDone - (tSeen == 0 ? tDone : tSeen))
                        + "ms total=" + (tDone - t0) + "ms cmd=" + command.substring(0, Math.min(20, command.length())));
            }

            JSObject ret = new JSObject();
            ret.put("code", exitCode);
            ret.put("stdout", stdout);
            ret.put("stderr", stderr);
            ret.put("durationMs", System.currentTimeMillis() - t0);
            ret.put("timedOut", timedOut);
            ret.put("interrupted", interrupted);
            if (outputLimit) {
                ret.put("truncated", true);
            }
            if (aborted) {
                ret.put("aborted", true);
            }
            return ret;
        } finally {
            // 无论正常返回还是抛异常（例如 sleep 被中断），都要清掉状态，
            // 否则下一次 exec 会被残留的 execInterrupted 误判成"被打断"。
            execInFlightId = null;
            execInterrupted = false;
            //noinspection ResultOfMethodCallIgnored
            req.delete();
            //noinspection ResultOfMethodCallIgnored
            out.delete();
            //noinspection ResultOfMethodCallIgnored
            err.delete();
            //noinspection ResultOfMethodCallIgnored
            code.delete();
            // kill-<id> 留给客户机代理自己删（宿主提前删会导致它看不到、命令继续跑）
        }
    }

    // -------------------------------------------------------------------- stop

    /** Asks the guest to power off, then falls back to SIGKILL. Blocking. */
    public void stop(boolean force) {
        if (!isRunning()) {
            return;
        }
        stopRequested = true;
        setState(State.STOPPING, null);
        Process p = process;
        if (force) {
            killProcess();
            return;
        }
        boolean wrote = false;
        try {
            // `sync` first: with rootfsMode 'disk' an unclean poweroff leaves the ext4
            // journal dirty and the next boot pays for a replay (measured ~20s).
            // 用 writeConsole 带超时：客户机不读控制台时不至于把 stop() 一起卡死。
            wrote = writeConsole("sync; poweroff -f\n".getBytes(StandardCharsets.UTF_8), 3000);
        } catch (Exception e) {
            Log.w(TAG, "poweroff write failed: " + e.getMessage());
        }
        if (!wrote) {
            Log.w(TAG, "poweroff could not be written in 3s (console busy), killing qemu");
            killProcess();
            return;
        }
        try {
            if (p != null && !waitForTimeout(p, 8000)) {
                Log.w(TAG, "guest did not power off in 8s, killing qemu");
                killProcess();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            killProcess();
        }
    }

    private void killProcess() {
        Process p = process;
        if (p == null) {
            return;
        }
        p.destroy();
        try {
            if (!waitForTimeout(p, 3000)) {
                destroyForcibly(p);
                waitForTimeout(p, 2000);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            destroyForcibly(p);
        }
    }

    // --- Process helpers ------------------------------------------------
    // Process.isAlive()/waitFor(long,TimeUnit)/destroyForcibly() are API 26+.
    // This plugin targets Android 7.0 (API 24), so they are emulated here.

    /** {@code Process.isAlive()} without requiring API 26. */
    private static boolean isAlive(Process p) {
        if (p == null) {
            return false;
        }
        try {
            p.exitValue();
            return false;
        } catch (IllegalThreadStateException e) {
            return true;
        }
    }

    /** Waits up to {@code timeoutMs}; returns true when the process has exited. */
    private static boolean waitForTimeout(Process p, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (!isAlive(p)) {
                return true;
            }
            Thread.sleep(25);
        }
        return !isAlive(p);
    }

    /** {@code Process.destroyForcibly()} via reflection (API 26+), else destroy(). */
    private static void destroyForcibly(Process p) {
        try {
            Process.class.getMethod("destroyForcibly").invoke(p);
        } catch (Exception e) {
            p.destroy();
        }
    }

    private void closeQuietly() {
        for (LocalSocket s : new LocalSocket[]{consoleSocket, stderrSocket}) {
            if (s != null) {
                try {
                    s.close();
                } catch (IOException ignored) {
                }
            }
        }
        consoleSocket = null;
        stderrSocket = null;
        consoleOut = null;
        stderrAvailable = false;
        process = null;
    }

    /**
     * "重"操作的执行器（单线程）：start/restart/reset/exec/setApkMirror。
     * 单线程天然避免并发 start，也让 exec 串行化。
     */
    public ExecutorService worker() {
        return worker;
    }

    /** Executor for operations that must not wait for the current exec(). */
    public ExecutorService ioWorker() {
        return ioWorker;
    }

    /**
     * 进程/插件销毁时的收尾：停 VM 并关闭各执行器。仅测试或明确要丢弃 VM 时调用。
     */
    public void shutdown() {
        stopRequested = true;
        killProcess();
        worker.shutdownNow();
        ioWorker.shutdownNow();
        consoleWriter.shutdownNow();
    }

    /**
     * 上次 {@link #buildCommand} 拼出的 QEMU 命令行（诊断用，不含环境变量）。
     */
    public String configSummary() {
        return configSummary;
    }

    // ------------------------------------------------------- runtime extraction

    /**
     * Copies kernel + rootfs out of the APK once per runtime version.
     *
     * <p>The stamp holds the manifest's sha256 of both files, so upgrading
     * Alpine (new runtime) re-extracts automatically while a normal app start
     * does no work.
     */
    private void ensureRuntimeExtracted() throws Exception {
        File dir = rootfsDir();
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("cannot create " + dir);
        }
        String manifestJson;
        try (InputStream in = context.getAssets().open("linux/manifest.json")) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            manifestJson = bos.toString("UTF-8");
        } catch (IOException e) {
            throw new IllegalStateException("RUNTIME_MISSING: assets/linux/manifest.json not found. "
                    + "Run `npm run fetch-runtime` in plugins/capacitor-linux and rebuild the app.", e);
        }
        JSONObject manifest = new JSONObject(manifestJson);
        JSONObject kernel = manifest.getJSONObject("kernel");
        JSONObject rootfs = manifest.getJSONObject("rootfs");
        String want = kernel.getString("sha256") + ":" + rootfs.getString("sha256");

        String have = null;
        if (stampFile().isFile()) {
            try (FileInputStream in = new FileInputStream(stampFile())) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[512];
                int n;
                while ((n = in.read(buf)) > 0) {
                    bos.write(buf, 0, n);
                }
                have = bos.toString("UTF-8").trim();
            }
        }
        if (want.equals(have) && kernelFile().isFile() && rootfsFile().isFile()) {
            return;
        }

        Log.i(TAG, "extracting VM runtime (" + kernel.optLong("bytes") / 1048576 + " MB kernel + "
                + rootfs.optLong("bytes") / 1048576 + " MB rootfs)");
        // Asset names come from the manifest: AAPT renames some assets (.gz is
        // stripped), so never hardcode them here.
        copyAsset(kernel.getString("asset"), kernelFile(), kernel.getLong("bytes"), kernel.getString("sha256"));
        copyAsset(rootfs.getString("asset"), rootfsFile(), rootfs.getLong("bytes"), rootfs.getString("sha256"));
        try (FileOutputStream out = new FileOutputStream(stampFile())) {
            out.write(want.getBytes(StandardCharsets.UTF_8));
        }
    }

    private void copyAsset(String asset, File dest, long expectBytes, String expectSha) throws Exception {
        File tmp = new File(dest.getParentFile(), dest.getName() + ".part");
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        long total = 0;
        try (InputStream in = context.getAssets().open(asset);
             FileOutputStream out = new FileOutputStream(tmp)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                md.update(buf, 0, n);
                total += n;
            }
        }
        if (expectBytes > 0 && total != expectBytes) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw new IOException("asset " + asset + " truncated (" + total + " != " + expectBytes + ")");
        }
        String sha = hex(md.digest());
        if (expectSha != null && !expectSha.isEmpty() && !expectSha.equals(sha)) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw new IOException("asset " + asset + " sha256 mismatch (got " + sha + ")");
        }
        if (!tmp.renameTo(dest)) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw new IOException("cannot move " + tmp + " to " + dest);
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format(Locale.ROOT, "%02x", b));
        }
        return sb.toString();
    }

    // --------------------------------------------------------------- utilities

    /**
     * Maps a key name to the bytes a real terminal sends for it.
     *
     * <p>Ctrl+letter is the terminal control character (Ctrl-C = 0x03, Ctrl-D =
     * 0x04, Ctrl-Z = 0x1a ...). The guest's tty turns Ctrl-C into SIGINT for the
     * foreground process group, which is what lets it interrupt a running
     * program. Cursor/editing keys use xterm sequences; the guest's TERM is
     * xterm-256color (set in /init).
     *
     * @return the sequence, or {@code null} when the name is unknown
     */
    /**
     * 按键名 -> 终端字节序列（与 iOS 的 LinuxPlugin.keyBytes() 保持一致）。
     *
     * - `ctrl+a` … `ctrl+z` 由下面的通用分支覆盖：Ctrl+Y = 0x19（readline 的 yank 字节）；
     * - `f1` … `f12` 用 xterm 序列：F1–F4 = `ESC O P/Q/R/S`，F5–F12 = `ESC [ 15~/17~/…/24~`；
     * - 别名：`return` / `esc` / `bs` / `pgup` / `pgdn` / `ins` / `del` / `backtab`。
     */
    public static byte[] keyBytes(String rawKey) {
        if (rawKey == null) {
            return null;
        }
        String key = rawKey.trim().toLowerCase(Locale.ROOT);
        if (key.startsWith("ctrl+") && key.length() == 6) {
            char c = key.charAt(5);
            if (c >= 'a' && c <= 'z') {
                return new byte[]{(byte) (c - 'a' + 1)};
            }
            if (c == '@' || c == ' ') {
                return new byte[]{0x00};
            }
        }
        switch (key) {
            case "enter":
            case "return":
                return new byte[]{0x0d};              // CR: what a real return key sends
            case "tab":
                return new byte[]{0x09};
            case "shift+tab":
            case "backtab":
                return new byte[]{0x1b, '[', 'Z'};
            case "backspace":
            case "bs":
                return new byte[]{0x7f};
            case "escape":
            case "esc":
                return new byte[]{0x1b};
            case "space":
                return new byte[]{0x20};
            // Pause/Break 在终端里没有统一序列：这里用历史约定 + Windows 控制台语义。
            // pause = XOFF (Ctrl+S)，break = SIGINT (Ctrl+C)
            case "pause":
                return new byte[]{0x13};
            case "break":
                return new byte[]{0x03};
            case "up":
                return new byte[]{0x1b, '[', 'A'};
            case "down":
                return new byte[]{0x1b, '[', 'B'};
            case "right":
                return new byte[]{0x1b, '[', 'C'};
            case "left":
                return new byte[]{0x1b, '[', 'D'};
            case "home":
                return new byte[]{0x1b, '[', 'H'};
            case "end":
                return new byte[]{0x1b, '[', 'F'};
            case "pageup":
            case "pgup":
                return new byte[]{0x1b, '[', '5', '~'};
            case "pagedown":
            case "pgdn":
                return new byte[]{0x1b, '[', '6', '~'};
            case "insert":
            case "ins":
                return new byte[]{0x1b, '[', '2', '~'};
            case "delete":
            case "del":
                return new byte[]{0x1b, '[', '3', '~'};
            case "f1":
                return new byte[]{0x1b, 'O', 'P'};
            case "f2":
                return new byte[]{0x1b, 'O', 'Q'};
            case "f3":
                return new byte[]{0x1b, 'O', 'R'};
            case "f4":
                return new byte[]{0x1b, 'O', 'S'};
            case "f5":
                return new byte[]{0x1b, '[', '1', '5', '~'};
            case "f6":
                return new byte[]{0x1b, '[', '1', '7', '~'};
            case "f7":
                return new byte[]{0x1b, '[', '1', '8', '~'};
            case "f8":
                return new byte[]{0x1b, '[', '1', '9', '~'};
            case "f9":
                return new byte[]{0x1b, '[', '2', '0', '~'};
            case "f10":
                return new byte[]{0x1b, '[', '2', '1', '~'};
            case "f11":
                return new byte[]{0x1b, '[', '2', '3', '~'};
            case "f12":
                return new byte[]{0x1b, '[', '2', '4', '~'};
            default:
                return null;
        }
    }

    private void setState(State next, String detail) {
        state = next;
        listener.onStateChanged(next, detail);
    }

    private static int exitValueOf(Process p) {
        try {
            return p.exitValue();
        } catch (Exception e) {
            return -1;
        }
    }

    /** Accumulates one stream of an exec() call and extracts the payload. */
    private static final class ExecCapture {
        /** 单条 exec 最多捕获 4MB，超出就截断并结束（避免 OOM/正则 O(n²)）。 */
        private static final int MAX_CAPTURE = 4 * 1024 * 1024;
        private final StringBuilder raw = new StringBuilder();
        private final String begin;
        private final Pattern endPattern;
        volatile boolean finished = false;
        volatile int exitCode = -1;
        private int beginIndex = -1;
        private int payloadEnd = -1;

        ExecCapture(String begin, String id) {
            this.begin = begin;
            // Guest emits: \x1f E <id> : <exitcode> \x1f
            this.endPattern = Pattern.compile(
                    Pattern.quote(SEP + "E" + id + ":") + "(-?\\d+)" + Pattern.quote(String.valueOf(SEP)));
        }

        /** True once the guest started executing this command (BEGIN marker seen). */
        synchronized boolean hasBegun() {
            return beginIndex >= 0;
        }

        synchronized void append(String chunk) {
            if (finished) {
                return;
            }
            if (raw.length() >= MAX_CAPTURE) {
                finished = true;
                payloadEnd = raw.length();
                exitCode = -2;   // 输出被截断（未拿到结束标记）
                return;
            }
            int room = MAX_CAPTURE - raw.length();
            raw.append(chunk.length() <= room ? chunk : chunk.substring(0, room));
            if (beginIndex < 0) {
                int i = raw.indexOf(begin);
                if (i >= 0) {
                    beginIndex = i + begin.length();
                }
            }
            if (beginIndex >= 0) {
                Matcher m = endPattern.matcher(raw);
                if (m.find(beginIndex)) {
                    try {
                        exitCode = Integer.parseInt(m.group(1));
                    } catch (NumberFormatException ignored) {
                        exitCode = -1;
                    }
                    payloadEnd = m.start();
                    finished = true;
                }
            }
            if (!finished && raw.length() >= MAX_CAPTURE) {
                payloadEnd = raw.length();
                exitCode = -2;
                finished = true;
            }
        }

        synchronized String text() {
            if (beginIndex < 0) {
                return "";
            }
            int endAt = payloadEnd >= 0 ? payloadEnd : raw.length();
            return raw.substring(Math.min(beginIndex, endAt), Math.min(endAt, raw.length()));
        }
    }
}
