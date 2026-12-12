# capacitor-python / capacitor-linux 与「原生」互通：可行性研究

> 2026-12-12。范围：只回答两条链路 —— **Python ↔ 原生**、**Linux（客户机）↔ 原生**。
> 「原生」指 App 自己的 Java/Kotlin/Swift 代码（MainActivity / AppDelegate / 另一个插件），
> 不是 WebView 里的 JS。JS↔原生已经由 Capacitor 桥覆盖，本报告不重复。
>
> 结论只基于仓库现有实现（文末有 `文件:行` 索引）；需要真机/模拟器才能确认的点单独标了
> **【未实测】**。

---

## 0. 结论（TL;DR）

**可以，两条链路都不需要引入新进程模型、新引擎或新协议栈。**

| 链路 | Android | iOS | 现状差什么 |
|---|---|---|---|
| **Python → 原生** | ✅ **今天就能用**。Chaquopy 允许 Python 里 `from java import jclass` 直接调宿主 Java（插件自己的 `runtime.py` 就这么调 `PythonBridge`） | ⚠️ 只有 `capython_bridge.emit/readline` 两个固定回调，且只能到「插件」这一层 | iOS 加 1 个 C 函数（`post`） |
| **原生 → Python** | ⚠️ Chaquopy 的 `Python` API 本身可用，但插件的 `PythonEngine`/`PythonSession` 是 package-private，没有公开入口 | ⚠️ `PythonShim.cp_run` 可用，但 `PythonShim` 不是 SPM product，App 侧 import 不到 | 两端各加一个 **public facade** |
| **Linux → 原生** | ✅ **今天就能用**。`LinuxVm` 是 public，`attachListener(Listener)` 能收到控制台/侧信道字节；9p 共享目录原生可直接读；客户机还可经 SLIRP `10.0.2.2` 反连宿主（**2026-12-12 真机实测通过**） | ✅ C API `capish_shell_set_output_cb` 已存在；realfs 下客户机 `/` 就是宿主目录，文件直接读 | 监听器是**单播**，要改成扇出；`capish_exec` 没被插件用，但已实现 |
| **原生 → Linux** | ✅ **今天就能用**。`LinuxVm.exec()` / `write()` / `shareDir()` 都是 public | ✅ `capish_exec()`（C，已实现）+ `capish_shell_write` 可用；内核启动后即可用 | iOS 要暴露成 facade/product；Android 只差一个 `sharedVm` 访问器 |

一句话：**Android 侧已经有 80% 的零件，只是没对外「开门」；iOS 侧是「有引擎 API，但都被插件私有封装挡住了」。**
两边加起来大约 **4–6 人日** 就能做出可用的双向通道（不含业务协议和 UI）。

---

## 1. 先厘清「原生」指谁：进程模型

这一节决定了「通信」到底是**函数调用**还是**跨进程 IPC**。

| 组件 | Android | iOS |
|---|---|---|
| CPython | **App 进程内**（Chaquopy，`Python.start(new AndroidPlatform(ctx))`） | **App 进程内**（静态 libPython，`Py_Initialize`） |
| Linux 引擎 | **QEMU 子进程**（`/data/.../linuxvm/qemu`），控制面在 App 进程（unix socket ×2 + monitor socket） | **App 进程内**（iSH-ARM64，`libcapish.a`） |
| 宿主 ↔ 客户机边界 | 串口 socket、9p（`-virtfs`）、SLIRP 网络 | iSH 内核（同一进程）+ realfs + 宿主 socket |
| 原生代码（你的 Java/Swift） | 同一进程 | 同一进程 |

由此得到两个重要推论：

1. **Python ↔ 原生在两端都是「同进程函数调用」**，不是 IPC，天然可双向、微秒级。
   两端都不涉及独立进程；`docs/python-plugin-research.md` 里说的 `:python` 独立进程
   只是**路线图**，当前没做。
2. **Linux ↔ 原生在 Android 上是「跨 QEMU 边界」**（只能走串口/9p/网络），
   **在 iOS 上其实是「同进程 + 同一个文件系统 + 同一套 socket」**（iSH 的 socket 就是
   Darwin socket，见 `plugins/capacitor-linux/ios/Sources/LinuxPlugin/PortForwarder.swift:8-9`）。
   所以 iOS 的 Linux 通道比 Android 更「便宜」。

> 如果「原生」指的是**独立进程/Service**（例如让 Python 在 `:python` 进程里跑、通过 AIDL 通信），
> 那就不是本报告的结论了：插件当前没有这种隔离，`docs/python-plugin-research.md:15`
> 估计要 3–5 周。见 §5。

---

## 2. Python ↔ 原生

### 2.1 现状盘点

#### Android

| 方向 | 现有能力 | 证据 |
|---|---|---|
| 原生 → Python | `Python.getInstance()`（Chaquopy 公共 API）`getModule("capython.runtime")` → `callAttr("run", sid, code)` 可直接执行。但：① 插件把 `PythonEngine`/`PythonSession` 写成 package-private；② Chaquopy 在插件模块里是 `implementation`，不传递到 app 的**编译** classpath。外部要自己 `Python.start()` 得先加 Chaquopy 依赖 | `PythonEngine.java:34`（`final class PythonEngine`）、`PythonEngine.java:62-78`（`ensureStarted` 用的是 Chaquopy 公共 API）、`PythonSession.java:6`、`android/build.gradle:71-78`（无 `api`） |
| Python → 原生 | **完全开放**：Python 侧 `from java import jclass` 可以调任意 public static Java 方法。插件自己就用它调 `capacitorpython.PythonBridge.emit/readLine` | `android/src/main/python/capython/runtime.py:23-25`、`PythonBridge.java:38,68` |
| 输出流（Python → 原生/JS） | `PythonBridge.setSink(...)` 是**单例**，`PythonPlugin.load()` 会覆盖它；之后再绑原生监听会互相顶掉 | `PythonBridge.java:33`、`PythonPlugin.java:31-39` |
| 输入流（原生 → Python） | `PythonBridge.pushStdin(sessionId, line)` 是 **public static**，配合 Python 侧 `input()`/`sys.stdin.readline()` 就能当命令通道用（见 §2.4 的 30s 坑） | `PythonBridge.java:56`、`runtime.py:64-75` |
| 生命周期 | `PythonPlugin.handleOnDestroy()` → `PythonEngine.terminateAll()`：Activity 销毁会杀掉所有会话，原生侧想「长期持有 Python」要先绕开这一句 | `PythonPlugin.java:42-44` |

#### iOS

| 方向 | 现有能力 | 证据 |
|---|---|---|
| 原生 → Python | `cp_run(session, source)`（C）能跑任意代码并拿 JSON；但 `PythonShim` 只是 target，不是 product，App 侧 `import PythonShim` 失败 | `PythonShim.c:218`、`Package.swift:16-18`（products 只有 `CapacitorPython`） |
| Python → 原生 | 只有 `capython_bridge.emit(session, stream, text)` 和 `readline(session)` 两个函数；没有通用的「调用原生」入口 | `PythonShim.c:111-123`、`ios/.../python/capython/runtime.py:21` |
| 输出流 | `PythonEngineIOS.emit` → `delegate.pythonDidEmit` → `notifyListeners`；delegate 是**单个**，插件自己占着 | `PythonEngineIOS.swift:255-257`、`PythonPlugin.swift:35-42` |
| 输入流 | `PythonEngineIOS.pushStdin`（Swift，internal）→ `readLine`；只能从 Swift 模块内调用 | `PythonEngineIOS.swift:226-251` |
| 能力短板 | iOS 的 CPython 没有 `lib-dynload`：`zlib`/`_ctypes`/`_struct` 等 C 扩展缺失（`six` 都 import 不了）；`_socket` 属同类动态模块，**大概率也缺失（未单独实测）** | `plugins/capacitor-python/README.md:923-926`、同文件 `:999-1000` |

### 2.2 缺口的本质

不是「做不到」，而是**没有对外 API**：

1. **Android**：`PythonEngine`/`PythonSession` 是包私有；`Sink` 单例；`handleOnDestroy` 会清空会话。
2. **iOS**：`PythonShim` 不是 product；`PythonEngineIOS` 的方法都是 internal；桥模块只有 emit/readline。
3. **两端共同**：没有「多监听器」；没有「调用一个已注册的 Python 函数」的稳定入口（只能拼源码）；
   没有「原生注册的异步消息回调」。

### 2.3 推荐实现（最小改动）

#### Android：新增 `capacitorpython.PythonNative`（public facade）

```java
// plugins/capacitor-python/android/src/main/java/capacitorpython/PythonNative.java
public final class PythonNative {
    public interface OutputListener { void onOutput(String sessionId, String stream, String text); }
    public interface ResultListener { void onResult(String executionId, String result, String error); }

    public static void initialize(Context ctx);                       // 后台线程调 ensureStarted
    public static String createSession(Context ctx, String name);     // 返回 sessionId
    public static String execBlocking(String sessionId, String code); // 阻塞，返回 runtime.run 的 JSON
    public static void execAsync(String sessionId, String code, ResultListener cb);
    public static void pushLine(String sessionId, String line);       // 原生 → input()
    public static ListenerHandle addOutputListener(OutputListener l);
    public static void setKeepSessionsOnBridgeDestroy(boolean keep);   // 让 handleOnDestroy 不清会话
}
```

配套改动（都很小）：

| 位置 | 改动 |
|---|---|
| `PythonBridge.java:33` | `Sink` 单例 → `CopyOnWriteArrayList<Sink>`，`addSink/removeSink`，emit 时遍历 |
| `PythonPlugin.java:31-39` | `load()` 改成 `addSink`，`handleOnDestroy` 里 `removeSink`（而不是直接 terminateAll，按上面的 keep 开关决定） |
| `PythonEngine.java` | 把 `ensureStarted/run/createSession` 的可见性从包私有改成 `public`（或用同包 facade 包一层，二者等价） |
| `PythonNative.java` | 新文件；内部用 `PythonEngine.EXECUTOR` 或自建线程池，**不要**占用 Capacitor 的插件线程 |

Python 侧不需要改：`from java import jclass; jclass('com.example.NativeBus').onEvent(json)` 今天就能跑。

#### iOS：新增 `PythonNative`（public Swift）+ 1 个 C 函数

```swift
// plugins/capacitor-python/ios/Sources/PythonPlugin/PythonNative.swift
public final class PythonNative {
    public static let shared = PythonNative()
    public func initialize() throws -> String
    public func createSession(name: String) throws -> String
    @discardableResult public func exec(session: String, code: String) -> String   // JSON
    public func execAsync(session: String, code: String, completion: @escaping (String) -> Void)
    public func pushLine(session: String, line: String)
    public func addOutputListener(_ l: @escaping (_ session: String, _ stream: String, _ text: String) -> Void) -> UUID
    public func removeOutputListener(_ id: UUID)
}
```

C 侧（`PythonShim.c`）加一个和 `emit` 对称的函数，注册进 `capython_bridge`：

```c
// PythonShim.h
typedef void (*cp_message_fn)(const char *topic, const char *payload);
void cp_set_message_handler(cp_message_fn handler);
// capython_bridge.post(topic, payload) —— Python → 原生（异步）
static PyObject *bridge_post(PyObject *self, PyObject *args);   // Py_BEGIN_ALLOW_THREADS 包住回调
```

Swift 侧在 `initialize()` 里 `cp_set_message_handler { topic, payload in ... }` 分发给 `PythonNative` 的监听器。
`runtime.py` 里加一个 3 行的 helper（`native_post = getattr(capython_bridge, 'post', None)`）。

`PythonEngineIOS` 的 `delegate` 单例保持不动，`PythonNative` 只做**第二层扇出**；`PythonPlugin.load()`
继续占 delegate，互不影响。

### 2.4 这条链路的真实限制（做方案时必须接受）

1. **GIL**：原生 → Python 是「拿 GIL 执行」，如果 Python 正在跑纯 Python 死循环，调用会等
   `sys.setswitchinterval`（默认 5ms）后插进去；不卡死，但有延迟。如果 Python 卡在**持有 GIL 的 C 调用**里
   （绝大多数阻塞式 C 调用会释放 GIL），才是真的会等。
2. **Android `readLine` 有 30s 上限**：`PythonBridge.readLine` 每 30s 返回一次 `null`（EOF），
   所以「Python 主循环里 `input()` 等原生命令」这种用法会每 30s 醒一次；要做长驻 worker，
   要么改成可取消的无限等待，要么改用 `execAsync` 回调。
   （iOS 的 `PythonEngineIOS.readLine` 同样是 30s。）
3. **`sys.stdout` 代理是线程级的**：用户代码自己 `threading.Thread` 里 `print()` 没有 session 关联，
   输出会被丢掉（README 已写明）。原生消息通道不要依赖 `print`。
4. **崩溃无隔离**：CPython 段错误会带走 App（iOS 尤其，Android 也是同一进程）。这是现有设计，
   不是本方案引入的。
5. **iOS 的 CPython 没有 `lib-dynload`**（README 明确列出 `zlib`/`ssl`/`sqlite3`/`_ctypes`；
   `_socket` 属同一类动态模块，**未单独实测**）：Python 侧大概率不能开 TCP；原生↔Python 只能走
   C 桥 / 文件。（Android 的 Python 有完整 socket。）
6. **R8/ProGuard**：如果走 `jclass('...')` 反射式调用，release 构建需要 keep 规则（当前 `minifyEnabled false`，没问题）。

---

## 3. Linux ↔ 原生

### 3.1 Android：现有零件其实很全

`LinuxVm` 本身就是 public 的，且已经暴露了原生最需要的东西：

| 能力 | API | 证据 |
|---|---|---|
| 拿 VM 实例 | ❌ 没有：`LinuxPlugin.sharedVm` 是 `private static`，`vm` 是 `private` | `LinuxPlugin.java:59,63` |
| 执行命令 | ✅ `public JSObject exec(String command, long timeoutMs)`（阻塞、串行） | `LinuxVm.java:1487`、`:223-224`（execLock） |
| 写控制台 stdin | ✅ `public void write(byte[])` / `writeConsole(byte[], timeout)` | `LinuxVm.java:1246,1212` |
| 共享目录 | ✅ `public File shareDir()`（= `/mnt/host` 的宿主侧） | `LinuxVm.java:289`、`:911-913` |
| 收输出 | ✅ `public interface Listener { onOutput(stderr, data); onEngineLog; onStateChanged; onExit }` + `attachListener` | `LinuxVm.java:129-139,250` |
| 生命周期 | ✅ 进程级单例（旋转/换主题不杀 VM），`load()` 里 attach | `LinuxPlugin.java:75-84` |

两个缺口：

1. **没有 public 的 `getSharedVm()`**。原生代码要么拿不到实例，要么自己 `new LinuxVm()`（会造出第二台 VM，
   和插件抢 console socket）。修法：把 `load()` 里的创建逻辑抽成
   `public static LinuxVm acquire(Context)`（double-checked），`load()` 调它。
2. **监听器是单播**：`private volatile Listener listener`，`attachListener` 直接覆盖；插件自己占着。
   原生要收输出必须改成 `CopyOnWriteArrayList<Listener>`（`attachListener` 保留为「设置主监听器」语义，
   新增 `addListener/removeListener`）。注意 `LinuxVm` 的 `listener` 在 `pump()` 里每块输出都调一次
   （`LinuxVm.java:1118`），扇出成本可以忽略。

另外几条「原生专用」通道（今天就能用，不用改 QEMU）：

| 通道 | 怎么用 | 优点 / 代价 |
|---|---|---|
| **9p 共享目录** | 原生写 `<files>/linuxvm/share/xxx`，客户机 `/mnt/host/xxx` 立即可见；反向客户机写、原生读 | 零改动、双向；每次文件操作 ~146ms（TCG+9p），适合控制消息/文件，不适合高频小包 |
| **ttyAMA1 侧信道** | QEMU 已经把它接到一个 unix socket（`-chardev socket,id=ttyS1` + `-serial chardev:ttyS1`）；`pump(..., true)` 把字节交给 `onOutput(true, ...)` | 现在**只读**；客户端 `/dev/ttyAMA1` 目前没有读者。要双向得：① 暴露 `stderrSocket.getOutputStream()`；② 客户机起一个读 `/dev/ttyAMA1` 的守护脚本。延迟毫秒级，且**不会污染 ttyAMA0 的交互 shell** |
| **TCP** | 宿主→客户机：`hostfwd`（已有 `setPortForward`）；客户机→宿主：SLIRP 的 `10.0.2.2`（`netDevSpec` 没加 `restrict=on`，`init.sh:106` 默认路由就是 10.0.2.2） | 最低延迟、最适合长连接；**反连（客户机→宿主 10.0.2.2）已实测**（2026-12-12，客机 → App 内原生监听器），见 §6 |

> 关于 `10.0.2.2`：QEMU 用户态网络的固定布局是 guest `10.0.2.15`、宿主侧（DHCP/防火墙）`10.0.2.2`、
> DNS `10.0.2.3`（[QEMU 文档](https://www.qemu.org/docs/master/system/devices/net.html)）。
> slirp 的惯例是把 `10.0.2.2` 落到宿主 loopback；Android 模拟器也是同样约定。
> 但本仓库的 QEMU 是自编译的、跑在手机里，**必须实测**再依赖它（风险清单 #1）。

### 3.2 iOS：C API 已就绪，但没暴露

| 能力 | API | 证据 |
|---|---|---|
| 引擎是否可用 / 启动 | `capish_available()`、`capish_start_state()`、`capish_start_sync(root)` | `CapISHBridge.h:33,52,104` |
| 原生 → 客户机执行命令 | ✅ `int capish_exec(cmd, on_line, on_done, user)` —— **已实现，但插件自己没用**（插件走常驻 shell 的标记协议） | `CapISHBridge.h:42`、`CapISHBridge.m:75-145` |
| 取消 | ✅ `capish_kill(pid, sig)` | `CapISHBridge.h:48`、`CapISHBridge.m:147` |
| 写常驻 shell stdin | ✅ `capish_shell_write[_quiet]` / `_wrapper` | `CapISHBridge.h:94-96`、`capish-shell-ios.c:291-299` |
| 收输出 | ⚠️ `capish_shell_set_output_cb(cb)` **全局唯一一个**；插件在 `start()` 里装了自己的 `ShellSink` | `capish-shell-ios.c:64,74`、`LinuxPlugin.swift:402` |
| 文件 | ✅ realfs：客户机 `/` = `<Documents>/linuxvm/ish-root`；共享目录 `<Documents>/linuxvm/share` ↔ `/mnt/host` | `LinuxPlugin.swift:20-21,384-388,792` |
| 网络 | ✅ 客户机 socket 就是宿主 socket：宿主可直接连客户机 127.0.0.1 端口；客户机也可直接连宿主 127.0.0.1 端口 | `PortForwarder.swift:8-9`、`LinuxPlugin.swift:773-775` |

缺口同样是「没开门」：`CapISHBridge` 不是 SPM product（`Package.swift:54-69` 只是 target），
`LinuxPlugin` 的路径/状态都是 private。推荐加一个 public Swift facade（放在 `LinuxPlugin` target 里即可，
不用改 product）：

```swift
// plugins/capacitor-linux/ios/Sources/LinuxPlugin/LinuxNative.swift
public final class LinuxNative {
    public static let shared = LinuxNative()
    public var isRunning: Bool { get }               // capish_start_state() == 2
    public var guestRootURL: URL { get }             // <Documents>/linuxvm/ish-root
    public var shareURL: URL { get }                 // <Documents>/linuxvm/share
    @discardableResult
    public func exec(_ command: String,
                     onLine: ((_ line: String, _ isStderr: Bool) -> Void)?,
                     onDone: ((_ code: Int32, _ pid: Int32) -> Void)?) -> Int32   // capish_exec
    public func write(_ data: String) -> Int         // capish_shell_write_wrapper
    public func addOutputListener(_ l: @escaping (_ data: String, _ isStderr: Bool) -> Void) -> UUID
}
```

配套：`ShellSink`（`LinuxPlugin.swift:1274`）里加一个监听器数组，`handle()` 里除了喂 `ExecCollector`
再分发给 native 监听器。**注意**：`ShellSink` 会用 `ExecCollector` 吞掉 exec 的标记行，
native 监听器看到的是「已去掉标记」的流，这正是想要的。

### 3.3 客户机 → 原生 的「数据上行」方案对比

这是两条链路里唯一需要做**协议设计**的地方（下行直接调函数即可）。按「要不要改客户机」排序：

| 方案 | Android | iOS | 延迟 | 吞吐 | 要改什么 |
|---|---|---|---|---|---|
| **A. 控制台输出** | `consoleOutput` 已有；原生 `Listener.onOutput` 直接拿 | `ShellSink` 已有 | ms | 中 | 客机程序 `printf` + 行协议；会和终端输出混在一起，需前缀/标记 |
| **B. 共享目录文件** | 9p：客机写 `$SHARE/out/*`，原生 `FileObserver`/轮询 | realfs：客机写 `share/...`，原生 `DispatchSource`/`FSEventStream` | 10–150ms | 中 | 客机写文件；原生监听目录。零 QEMU 改动 |
| **C. 第二串口 ttyAMA1** | 客机 `cat /dev/ttyAMA1` 读写；原生加 `getOutputStream()` + 扇出 | ❌ 无对应物（iSH 没有第二条串口） | 1–5ms | 中低 | 插件加写口 + 客机守护脚本；要用 `stty -echo` 防回显 |
| **D. TCP（客机当 server）** | `hostfwd` 已有（宿主连 `127.0.0.1:hostPort`） | 直接连 `127.0.0.1:guestPort`（同一 socket 栈） | ms | 高 | 客机跑 server（busybox `nc` 循环，或自备静态 agent），原生连 |
| **E. TCP（客机当 client）** | 客机连 `10.0.2.2:<宿主端口>`（SLIRP，已实测） | 客机连 `127.0.0.1:<宿主端口>`（同一 socket 栈） | ms | 高 | 原生起 `ServerSocket`/`NWListener`；Android 已在真机验证 |
| **F. Unix domain socket** | ❌ 9p 不代理 socket，跨 QEMU 不可用 | ✅ 客机 socket = 宿主 socket，路径 UDS 可用 | ms | 高 | 仅 iOS 可用；共享目录里放 socket 文件 |

**建议**：先做 **D（TCP，由宿主经 hostfwd 发起）**——它是现成的、两端都支持的，而且**一条 TCP
连接天然全双工**（见 §3.3.1），拿到连接后客机就能往回推，不需要依赖「客机主动连宿主」。
B（9p 文件）留作兜底（客机没跑 TCP 服务、或只需要偶尔丢个文件时用）；C（ttyAMA1）是 Android
独有的「低延迟串口总线」，值得做但优先级最后。

### 3.3.1 更简单：直接用现成的端口转发做 TCP 通道（推荐先试）

如果需求只是「原生和 Linux 互相发数据」，**不需要动插件**：端口转发本身就是一个 TCP 数据面，
而且**一条 TCP 连接天然全双工**。只要由**宿主发起**连接，就同时得到两个方向：

```
原生 Socket ──127.0.0.1:hostPort── QEMU hostfwd ──► 客机 10.0.2.15:guestPort
     ▲                                                       │
     └────────────── 同一条连接，双向读写 ◄─────────────────┘
```

iOS 更简单：**不需要 PortForwarder**，原生直接连客机 `127.0.0.1:guestPort`
（客机 socket 就是宿主 socket，`PortForwarder.swift:8-9`）。

#### 三个必须知道的平台事实

| 事实 | 依据 | 影响 |
|---|---|---|
| Android 的 `hostfwd` 目标**不是客机 loopback**，而是客机 IP `10.0.2.15` | QEMU 文档：guestaddr 省略时取 DHCP 起始地址 x.x.x.15；libslirp `soassign_guest_addr_if_needed()` 注释也说明空 guest 地址用 `vdhcp_startaddr` | **客机服务要监听 `10.0.2.15`，或监听所有地址**（`0.0.0.0` / 双栈 `::`；busybox `nc -l` 默认就是 `::`）。只监听 `127.0.0.1` 会连不上；README 3.7 图里的「客户机 127.0.0.1」在 Android 上不准确 |
| 客机 → 宿主 `10.0.2.2` 会被 slirp 翻译成宿主 `127.0.0.1` | libslirp `sotranslate_out4()`：`vhost_addr → loopback_addr`，除非 `disable_host_loopback`（`restrict=on` 会关掉） | 反向也可用；插件的 `netDevSpec` 没设 `restrict`。**2026-12-12 真机实测通过**（客机 `nc 10.0.2.2:29999` → App 内原生 `ServerSocket`） |
| iOS 不需要端口转发 | `PortForwarder.swift:8-9`、`LinuxPlugin.swift:773-775` | 原生直接连 `127.0.0.1:guestPort`；客机 → 原生也直接连宿主 `127.0.0.1:port` |

#### 客机侧有什么工具（已实际检查 `rootfs.tar`）

- 有：`nc`（busybox 链接，`-l -p` 可用；`-e` 是否编译进去需要在客机里 `nc --help` 确认）、
  `wget`（支持 `--post-data`）、`base64`、`awk`、`sed`、`sh`；
- **没有**：`socat`、`python3`、`httpd` applet。
- 所以「常驻 server」只能靠 `nc` 循环，或自己往 rootfs 里塞一个静态小 agent；
  一次性事件则完全不用常驻进程：`printf '...' | nc -w 2 10.0.2.2 PORT` 就够。

#### 最小配方

**宿主 → 客机**（长连接或请求/响应）：

```ts
// JS 侧一次性配置（也可以由原生 accessor 调）
await Linux.start({ forwardPorts: '28999:19999' });
await Linux.exec({ command: 'nc -lk -p 19999 -e /bin/sh >/dev/null 2>&1 &' });
```

```java
// 原生：普通 Socket，之后双向读写
Socket s = new Socket("127.0.0.1", 28999);
```

**客机 → 宿主**（一次性事件，不需要常驻 agent）：

```java
// 原生：只监听 loopback；端口建议随机 + 带 token
ServerSocket ss = new ServerSocket(29999, 8, InetAddress.getByName("127.0.0.1"));
// accept → 读一行
```

```sh
# 客机
printf 'EVENT task-done 42\n' | nc -w 2 10.0.2.2 29999
```

#### 已验证（2026-12-12，真机 Redmi K30S / Android 10 / 32e93a6d）

用 `build/recover/base.apk`（带 Linux runtime 的旧构建）安装后开始实测；VM 启动 12.1s，
客机 `BusyBox v1.37.0` 的 `nc` 支持 `-e` 与 `-lk`。

| 测试 | 做法 | 结果 |
|---|---|---|
| 客机监听所有地址 | 客机 `nc -lk -p 19999 -e /bin/sh`；`/proc/net/tcp6` 显示 `:: :4E1F`（双栈） | ✅ |
| 宿主 → 客机 | `setPortForward(28999→19999)`；PC 经 `adb forward` 连 `127.0.0.1:28999`，发 `echo HOST_TO_GUEST_OK` | ✅ 收到 `HOST_TO_GUEST_OK` |
| 客机只监听 127.0.0.1 | 客机 `nc -l -p 19998 -s 127.0.0.1`；`/proc/net/tcp` 显示 `0100007F:4E1E`；转发 28998→19998 | ❌ PC 连上后收不到数据（QEMU 连的是 10.0.2.15） |
| 客机只监听 10.0.2.15 | 客机 `nc -lk -p 19990 -s 10.0.2.15`；`/proc/net/tcp` 显示 `0F02000A:4E16`；转发 28990→19990 | ✅ PC 收到 `HOST_VIA_ETH0_BIND_OK`；客机本机连 `127.0.0.1:19990` 被拒（rc=1） |
| 客机 → 宿主 | PC 监听 29999（`adb reverse` 到手机 127.0.0.1）；客机 `printf 'GUEST_TO_HOST_OK\n' \| nc -w 5 10.0.2.2 29999` | ✅ PC 收到 `GUEST_TO_HOST_OK`，客机收到 `HOST_ACK` |
| 客机自连 | 客机 `nc 127.0.0.1 19999` / `nc 10.0.2.15 19999` | ✅ 都通（10.0.2.15 是客机自己的 eth0） |
| 手机 → 手机 Wi-Fi IP:28999 | `adb shell nc 192.168.43.1 28999` | ❌ Connection refused（转发只绑 127.0.0.1） |
| 手机 → 127.0.0.1:19999 | `adb shell nc 127.0.0.1 19999` | ❌ Connection refused（客机 19999 在 VM 里，手机上不存在） |
| 手机 `/proc/net/tcp` | 只看到 `0100007F:7147` / `0100007F:7146`（127.0.0.1 的 hostfwd） | ✅ 没有 4E1F/4E1E |

客机里 `ip -4 addr`：`lo 127.0.0.1` + `eth0 10.0.2.15/24`，默认路由 `via 10.0.2.2`；
手机里 `ip -4 addr`：`lo 127.0.0.1` + `rmnet 10.8.64.58` + `wlan1 192.168.43.1`。
**这是两个不同的网络世界**：客机的 `0.0.0.0`/`::` 只覆盖 VM 内的 lo/eth0，不是手机的网卡；
手机上唯一多出来的监听是 `127.0.0.1:hostPort`（hostfwd），局域网/公网都进不来。
真正的残余风险只有「手机上的其它 App 能连 127.0.0.1:hostPort」，用随机端口 + 协议里带 token 即可。

#### 这条路省掉了什么、代价是什么

| | 端口转发 TCP | 9p 共享目录 | console + exec | 原生 facade |
|---|---|---|---|---|
| 改插件 | **0 行**（规则由 JS 设；纯原生则加 `getSharedVm()`） | 0 行（`vm.shareDir()`） | 要 accessor + Listener 扇出 | 两端各 150~250 行 |
| 客机侧 | 长连接需要 `nc` 循环/agent；一次性事件不需要 | 不需要 | 不需要 | 不需要 |
| 双向 | ✅ 一条连接 | ✅ 文件 | ✅ console 读写 | ✅ |
| 延迟 | 连接内 ms；每起一个 `nc` 约 300ms（TCG fork） | 10–150ms | 15–250ms | ms |
| 适合 | 长连接、流式、结构化协议、事件 | 低速率事件、文件 | 终端/命令 | 全都要且不想让 JS 参与 |
| 风险 | 端口/VM 生命周期、agent 启动、loopback 对全设备可见 | 轮询/延迟 | 和终端输出混流 | 代码多、需真机验证 |

#### 控制面：纯原生时最少要什么

- 启动 VM / 设转发 / 起 agent 仍然是 `Linux` 的 API。如果 App 的 JS 已经 `start()`，
  原生侧 **0 行**；如果必须纯原生，加一个
  `public static LinuxVm acquire(Context)`（或 `LinuxPlugin.getSharedVm()`），
  然后直接调已 public 的 `vm.start(...)` / `vm.setPortForward(...)` / `vm.exec(...)`。约 20 行，
  比完整 facade（多监听器 + 消息协议 + 扇出）小一个数量级。

> 结论：**先试 TCP**（0 插件改动，宿主发起，双向）；如果客机侧不想常驻 agent，
> 就「宿主→客机用 exec/端口转发，客机→宿主用 `printf | nc` 一次性上报」。
> 9p 文件通道是兜底，原生 facade 留给「必须拿到 console/exec 事件流」的场景。

### 3.4 这条链路的真实限制

1. **exec 的语义**：Android `exec()` 约 **2s**（TCG fork ≈300ms/次，README 3.5 有完整归因），
   而且**串行**（`execLock`）；iOS 的 `exec()` 走常驻 shell 标记协议，没有 QEMU TCG 的 fork 开销，
   通常更快（未单独实测具体数值），但**同一时刻只允许一个**（第二个 `BUSY`，`LinuxPlugin.swift:1134`）。
   原生和 JS 同时 exec 会互相排队/报 BUSY —— 原生侧不要拿 exec 当高频 RPC。
2. **控制台只有一个前台**：`write()` 写的是 ttyAMA0 的 stdin（交互 shell / 前台程序）。
   原生写和 JS 终端输入会交错；`writeLock` 只保护 exec 的命令行 vs 用户字节，不保护两个原生写入者。
3. **9p 的延迟和一致性**：单文件创建 ~146ms（README）；`init.sh:119` 没有显式 `cache=`，
   实测 exec 的请求文件能被客机看到（说明新文件可见），但高频/强一致场景建议用 TCP。
4. **UTF-8 假设**：`pump()` 用流式 UTF-8 解码（`LinuxVm.java:1092-1101`），二进制协议需要 base64。
5. **iOS 单回调 + 主队列**：`capish_exec` 的 line/done 回调在**主队列**（`ISHShellExecutor.h` 注释），
   大输出会压主线程；`capish_shell_set_output_cb` 只有一个，必须扇出。
6. **iOS 端口冲突**：客机 listen 的端口就是宿主端口（同一 socket 栈），原生自己 listen 时要避开客机端口，
   这也正是 `PortForwarder` 要求 `hostPort != guestPort` 的原因（`LinuxPlugin.swift:921`）。
7. **崩溃**：iSH 是进程内引擎，客机内核 panic 会带走 App（README 已知限制）；Android 的 QEMU 是子进程，
   崩溃只死 QEMU。

---

## 4. 如果目标是「原生作为总线」（N 方通信）

上面的 facade 是**点对点**的。如果最终要 Python / Linux / 原生（/JS）多方互发，建议加一个
**很薄的 native 消息总线**，而不是让每两个插件互相 import：

```
        ┌────────────── native 总线（进程内单例） ──────────────┐
        │  post(topic, payload) / addListener(topic, cb)       │
        └───▲──────────────▲──────────────────▲───────────────┘
            │              │                  │
   Python(jclass / C 桥)  Linux 插件适配层    JS 插件（可选，新事件）
                              │
                       客机 agent（文件/TCP/串口）
```

- Android：`NativeBus` 用 static + `CopyOnWriteArrayList`；Python 直接 `jclass('...NativeBus').post(...)`。
- iOS：Swift 单例 + `cp_set_message_handler` 给 Python；Linux 侧在 `ShellSink` 扇出处接。
- 协议：`{topic:string, id?:string, replyTo?:string, payload:json}`，二进制用 base64。
- 成本：比点对点多 **1–2 人日**，但后面加第三个运行时（比如 Lua/Node）时不用再改前两个。

**不建议**一上来就做总线：先把 §2.3 / §3.2 的 facade 做出来，总线只是 facade 之上 50 行调度。

---

## 5. 「原生」= 独立进程 的情况（不是当前架构）

如果要求 Python / Linux 跑在**独立进程或 Service** 里（例如 WebView 被回收后仍继续跑）：

| 项 | Android | iOS |
|---|---|---|
| Python | 需要 `android:process=":python"` + Bound Service + AIDL/LocalSocket；Chaquopy 官方不建议独立进程（`docs/python-plugin-research.md:15,36-37`，估计 3–5 周） | **不可行**：iOS 禁止 fork/exec，无法起第二个 Python 进程 |
| Linux | QEMU 本来就是子进程，控制面可以搬到 Service；工作量中等 | iSH 是进程内引擎，无法独立进程 |

结论：**当前「原生 = 同进程的 Java/Swift」是唯一现实的形态**；本报告的方案都建立在这个前提上。

---

## 6. 路线图与工作量

| 阶段 | 内容 | 平台 | 估计 |
|---|---|---|---|
| P1 | `PythonNative` facade + `Sink` 扇出 + `getSharedVm()` + `LinuxVm.Listener` 扇出 | Android | 0.5–1 人日 |
| P2 | 同上（Swift facade + `cp_set_message_handler` + `ShellSink` 扇出 + 路径暴露） | iOS | 1–1.5 人日 |
| P3 | 客机 ↔ 原生消息通道：先 D/E（TCP；宿主经 hostfwd 发起，iOS 直连），再 B（9p 文件兜底） | 双端 | 1–2 人日 |
| P4 | 自动化验证脚本（native probe）+ 文档 + autotest 钩子 | 双端 | 0.5–1 人日 |
| P5（可选） | native 总线 / ttyAMA1 串口总线 | 双端 | 1–2 人日 |

**P1 的验收标准**（Android，真机）：
1. `MainActivity`（或一个临时 native probe）`PythonNative.execAsync` 跑 `print('NATIVE-PY-OK')`，
   native 监听器收到 `NATIVE-PY-OK`，JS 的 `sessionOutput` 也照常收到（扇出没破坏原链路）；
2. Python 里 `jclass('...NativeProbe').ping('PONG')` 能回调到 Java 并拿到返回值；
3. `LinuxNative.acquire(ctx).exec("echo LINUX-OK")` 返回 `code=0, stdout="LINUX-OK\n"`；
4. 客户机 `echo GUEST-UP > /mnt/host/msg` 后，native 在 1s 内收到文件事件；
5. JS 页面同时开着的终端/控制台不因为 native 监听而丢事件。

**P2 的验收标准**（iOS，CI 编译 + 模拟器）：
1. `LinuxNative.shared.exec("echo IOS-OK")` 的 onLine 收到 `IOS-OK`；
2. `PythonNative.shared.exec(session:code:)` 收到 JSON；`capython_bridge.post` 能到 Swift；
3. `capish_shell_set_output_cb` 扇出后，插件原有的 `consoleOutput` 不受影响。

---

## 7. 未验证 / 风险清单

| # | 项 | 影响 | 怎么验 |
|---|---|---|---|
| 1 | **Android 客户机 → 宿主 `10.0.2.2`** | 决定「客机主动推」是否能用 TCP | libslirp `sotranslate_out4()` 明确把 `vhost_addr` 翻成 `loopback_addr`（`restrict=on` 才关），插件没设 `restrict`；✅ 2026-12-12 真机：客机 `printf ... \| nc -w 5 10.0.2.2 29999` → App 进程内原生 `ServerSocket` 收到 `GUEST_TO_NATIVE ...` 并回 `NATIVE_ACK ...` |
| 2 | iOS 真机/模拟器上的 `capish_exec` | 决定 iOS 原生→客机是否能不用常驻 shell | 模拟器跑 `LinuxNative.exec("uname -a")` |
| 3 | iOS Python 的 `_socket` 缺失 | 决定 Python↔原生能否走 TCP（目前只能文件/C 桥） | 模拟器 `import socket`；预期 `ModuleNotFoundError: _socket` |
| 4 | 真机上的监听器扇出对性能的影响 | console 输出高频（如 `yes`）时扇出成本 | 真机跑 `yes` 1s 看 JS/native 两侧 |
| 5 | 长驻 Python worker 的 30s EOF | 输入通道不能用「`input()` 无限等」 | 已经在代码里确认（`PythonBridge.java:74`、`PythonEngineIOS.swift:243`） |
| 6 | Android QEMU 运行时的获取 | 本机 `plugins/capacitor-linux/runtime/` 不存在，验证前要 `python3 scripts/fetch-linux-runtime.py`（~85MB）+ arm64 真机 | — |
| 7 | iOS 构建依赖 `Python.xcframework` | 本仓库 `plugins/capacitor-python/ios/Python.xcframework` 不存在（fetch 脚本生成），Windows 上无法本地编译 iOS | 走 CI |

---

## 8. 证据索引（本次阅读的代码位置）

### capacitor-python

| 文件 | 行 | 内容 |
|---|---|---|
| `plugins/capacitor-python/android/src/main/java/capacitorpython/PythonEngine.java` | 34, 49, 62-78, 88, 145 | package-private 引擎；执行线程池；Chaquopy 启动；session；run |
| `.../PythonBridge.java` | 20-33, 38, 56, 68-87 | 单 Sink；emit；pushStdin；readLine(30s) |
| `.../PythonPlugin.java` | 31-39, 42-44, 162-245 | load 设 Sink；destroy 杀会话；exec/run 事件 |
| `.../PythonSession.java` | 6 | package-private |
| `android/src/main/python/capython/runtime.py` | 23-25, 36-54, 57-75, 115-147 | `jclass` 调 Java；stdout 代理；stdin；run |
| `ios/Sources/PythonPlugin/PythonEngineIOS.swift` | 26-30, 204-222, 226-251, 255-257 | public 类但方法 internal；runSync；pushStdin/readLine；emit |
| `ios/Sources/PythonShim/PythonShim.c` | 77-123, 127-182, 218-223 | `capython_bridge` 只有 emit/readline；cp_init；cp_run |
| `ios/Sources/PythonShim/include/PythonShim.h` | 全文 | 对外 C API（cp_init/cp_run/cp_version） |
| `ios/Sources/PythonPlugin/PythonPlugin.swift` | 35-42, 136-160 | delegate；exec |
| `Package.swift` | 16-18, 22-51 | products 只有 CapacitorPython；PythonShim/Python 不是 product |
| `README.md` | 923-926, 999-1000 | iOS 无 lib-dynload（zlib/ssl/sqlite3/_ctypes/_struct 等） |

### capacitor-linux

| 文件 | 行 | 内容 |
|---|---|---|
| `plugins/capacitor-linux/android/src/main/java/capacitorlinux/LinuxVm.java` | 117, 129-139, 142, 250-264, 289, 437-482, 890-913, 1009-1039, 1067-1124, 1212, 1246, 1487 | public VM；单 Listener；attach；shareDir；netDevSpec；QEMU 参数；pump；write；exec |
| `.../LinuxPlugin.java` | 51, 59-63, 75-84, 102-135 | private sharedVm；load attach；输出事件 |
| `scripts/vm/init.sh` | 28-30, 106, 116-124, 179-230 | ttyAMA1 说明；默认路由 10.0.2.2；9p 挂载；exec-agent |
| `ios/Sources/CapISHBridge/include/CapISHBridge.h` | 33, 42-48, 86-114 | capish_exec / kill / shell write / 单输出回调 |
| `ios/Sources/CapISHBridge/CapISHBridge.m` | 63-157 | capish_available / capish_exec 实现（ISHShellExecutor，回调主队列）/ kill |
| `scripts/vm/capish-shell-ios.c` | 64-76, 121-128, 291-299 | 全局输出回调；tty write；shell write |
| `ios/Sources/LinuxPlugin/LinuxPlugin.swift` | 20-21, 29, 384-388, 402, 773-775, 792, 921, 1108-1114, 1121-1160, 1274 | realfs/share；class；启动挂 share；装 shell 回调；socket 说明；guestRoot；端口不等；emitConsole；exec BUSY；ShellSink |
| `ios/Sources/LinuxPlugin/PortForwarder.swift` | 8-9, 72 | 客机 socket = 宿主 socket；只绑 loopback |
| `Package.swift` | 24-26, 54-69 | product 只有 CapacitorLinux；CapISHBridge 只是 target |
| `README.md` | 431-460, 476-482, 736, 1208, 1262 | exec 延迟归因；端口转发方向；事件表；并发语义；getInfo I/O |

### 其它

| 文件 | 内容 |
|---|---|
| `android/capacitor.build.gradle` | 所有插件模块都是 app 的 `implementation` 依赖（app 原生代码能看到插件的 public 类） |
| `android/app/src/main/AndroidManifest.xml` | 已有 `INTERNET` 权限（Python/Linux 起 socket 需要） |
| `ios/App/CapApp-SPM/Package.swift` | App 同时依赖 CapacitorPython / CapacitorLinux |
| `plugins/capacitor-data-channel/android/.../DataChannelServer.java:110` | 现成的 native HTTP/WS server，但**只绑 127.0.0.1 + Origin 白名单**，客机连进来会被拒（可改造，但不建议先动它） |
