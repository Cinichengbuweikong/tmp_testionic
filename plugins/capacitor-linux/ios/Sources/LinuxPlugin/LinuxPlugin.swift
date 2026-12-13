import Foundation
import Capacitor
import CapISHBridge
import CryptoKit

/**
 * iOS 侧的 capacitor-linux：引擎是 **iSH-ARM64**（AArch64 用户态 Linux 模拟器，
 * 跑在 App 进程内；隔离级别是 `none`，不是 Android 的独立 QEMU 进程）。
 *
 * 三层结构：
 * - `CapISHBridge`：Swift ↔ C 的稳定边界（编译时没有引擎就退化成桩，返回明确错误）；
 * - `scripts/vm/capish-boot-ios.c`：一次性 boot（mount realfs rootfs、挂 /mnt/host、
 *   become_first_process），之后不能再 `mount_root`；
 * - `scripts/vm/capish-shell-ios.c`：在客户机里用 `pty_open_fake()` 造 PTY、跑常驻
 *   `/bin/sh -i`，Swift 的 `write()`/`sendKey()` 写 tty，`exec()` 用 BEGIN/END 标记
 *   在同一个 shell 里执行命令并收集 stdout。
 *
 * 对外能力：
 * - `start/stop/restart/reset`、`getStatus/getInfo/getCapabilities/getShareDir`；
 * - `write/sendKey`（PTY stdin）、`exec`（单命令）、`consoleOutput`（流式 stdout）；
 * - realfs：客户机 `/` 就是 `<Documents>/linuxvm/ish-root`，共享目录另外挂在
 *   `<Documents>/linuxvm/share` → `/mnt/host`。
 *
 * 关键限制（详见 README/第 7 节）：
 * - boot 是进程级一次性的，已 boot 后不能换/重解 rootfs，必须重启 App；
 * - 没有独立进程隔离：iSH `die()`/assert/内核级崩溃会带走 App；
 * - 没有 `vmExited/engineLog` 事件；`vmState` 会发，也可以轮询 `getStatus()`。
 */
@objc(LinuxPlugin)
public class LinuxPlugin: CAPPlugin, CAPBridgedPlugin {
    public let identifier = "LinuxPlugin"
    public let jsName = "Linux"
    public let pluginMethods: [CAPPluginMethod] = [
        CAPPluginMethod(name: "getCapabilities", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "getInfo", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "getStatus", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "setApkMirror", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "getApkMirror", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "start", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "stop", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "restart", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "write", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "sendKey", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "getShareDir", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "setPortForward", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "setPortForwardEnabled", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "removePortForward", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "listPortForwards", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "exec", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "reset", returnType: CAPPluginReturnPromise)
    ]

    /// boot 用**专用串行队列**：
    /// iSH 的 `current` 是线程局部（__thread），`become_first_process()` 会把它设在
    /// 调用者线程上。如果借用 GCD 的全局池线程，那条线程之后可能被用来跑别的任务，
    /// 语义会很脏。固定一条自己的线程，既干净也不占用池线程。
    private let bootQueue = DispatchQueue(label: "capacitorlinux.boot", qos: .userInitiated)
    /// VM 状态。线程安全（bridge 线程会读、boot 线程会写），变化时自动发 `vmState`。
    /// 用锁保护的计算属性而不是 didSet：后者在跨线程读写 `state` 时是数据竞争。
    private let stateLock = NSLock()
    private var stateValue = "stopped"
    private var state: String {
        get {
            stateLock.lock()
            defer { stateLock.unlock() }
            return stateValue
        }
        set {
            stateLock.lock()
            let changed = stateValue != newValue
            stateValue = newValue
            stateLock.unlock()
            if changed {
                notifyListeners("vmState", data: ["state": newValue])
            }
        }
    }
    private var startedAt: Date?
    private var execCounter = 0

    /// 端口转发规则：hostPort -> guestPort。
    ///
    /// - `enabled` 是**期望状态**：规则可以在 start 前设置、stop 后保留；
    /// - 实际监听由 `forwarders[hostPort]` 是否存活决定，`getStatus().portForwards.active`
    ///   才是“现在真的在转发”；
    /// - `reset()` 是例外：它会清空所有规则（重建 VM 后旧端口映射不再有意义）。
    private struct ForwardRule {
        let hostPort: UInt16
        let guestPort: UInt16
        var enabled: Bool
    }
    private var forwardRules: [UInt16: ForwardRule] = [:]
    private var forwarders: [UInt16: PortForwarder] = [:]


    /// iSH 客户机的网络走宿主 socket，但 musl 的 DNS 解析只读 `/etc/resolv.conf`；
    /// Alpine minirootfs 里这个文件是**空**的，所以 `apk add` / `wget` 一律 DNS 失败。
    /// 首次启动时补一份默认 DNS；用户自己改过（非空）就不覆盖。
    static func ensureGuestResolvConf(_ rootDir: String) {
        let fm = FileManager.default
        let path = rootDir + "/etc/resolv.conf"
        let existing = (try? String(contentsOfFile: path, encoding: .utf8))?
            .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if !existing.isEmpty { return }
        try? fm.createDirectory(atPath: rootDir + "/etc", withIntermediateDirectories: true)
        let text = """
        # 由 capacitor-linux 写入：iSH 客户机的网络走宿主 socket，需要 DNS 服务器
        nameserver 223.5.5.5
        nameserver 119.29.29.29
        nameserver 1.1.1.1

        """
        try? text.write(toFile: path, atomically: true, encoding: .utf8)
        capishLog("guest resolv.conf written -> \(path)")
    }

    /// 找到打进 App 的 `rootfs.tar`。
    ///
    /// 不能用 `Bundle.module`：Capacitor 的 iOS 工程是**用 Xcode 集成 SPM 包**的方式构建的，
    /// 那种情况下 SwiftPM 不会生成 `Bundle.module`（实测报 "type 'Bundle' has no member 'module'"）。
    /// 所以按可能性从高到低找：主 bundle 根目录 → 主 bundle/Resources → 本类所在 bundle。
    static func findBundledRootfs() -> URL? {
        // Xcode 集成 SPM 时，资源会被打进一个**单独的 .bundle**（名字形如
        // `<包名>_<target>.bundle`，包名里的 - 会变成 _），不在 App 主 bundle 根目录，
        // 所以这里直接扫 App 里的所有 .bundle 找 rootfs.tar，比猜名字可靠。
        let fm = FileManager.default
        let main = Bundle.main.bundleURL

        // 1) 主 bundle 根目录（少数集成方式会直接拷进去）
        for name in ["rootfs.tar", "Resources/rootfs.tar"] {
            let url = main.appendingPathComponent(name)
            if fm.fileExists(atPath: url.path) { return url }
        }

        // 2) 扫 main bundle 下的每个 *.bundle
        if let entries = try? fm.contentsOfDirectory(at: main, includingPropertiesForKeys: nil) {
            for dir in entries where dir.pathExtension == "bundle" {
                let direct = dir.appendingPathComponent("rootfs.tar")
                if fm.fileExists(atPath: direct.path) { return direct }
                if let b = Bundle(url: dir), let u = b.url(forResource: "rootfs", withExtension: "tar") {
                    return u
                }
            }
        }

        // 3) 本类所在 bundle（静态链接时通常等于 main bundle）
        let classBundle = Bundle(for: LinuxPlugin.self)
        if let u = classBundle.url(forResource: "rootfs", withExtension: "tar") {
            return u
        }
        return nil
    }

    /// rootfs.tar 的内容指纹。不能把 bundle 绝对路径写进 marker：iOS 每次安装/升级
    /// 都会给 bundle 容器换 UUID，否则升级后会把 Documents 里正在使用的 rootfs 当成
    /// “换了来源”重新解包，用户数据全丢。
    private static func archiveFingerprint(_ path: String) -> String? {
        guard let stream = InputStream(fileAtPath: path) else { return nil }
        stream.open()
        defer { stream.close() }
        var hasher = SHA256()
        var buffer = [UInt8](repeating: 0, count: 64 * 1024)
        while true {
            let n = stream.read(&buffer, maxLength: buffer.count)
            if n <= 0 { break }
            hasher.update(data: Data(buffer[0..<n]))
        }
        return hasher.finalize().map { String(format: "%02x", $0) }.joined()
    }


    // ------------------------------------------------------------ capabilities

    /// 返回平台能力/引擎/最低要求。iOS 的 `isolation` 恒为 `none`、`engine` 为 `ish-arm64`；
    /// 没有链接引擎时 `supported:false` 并在 `reasons` 里给出原因。
    /// WebView 重建/刷新后 Capacitor 会新建插件实例：这里重新把它挂到 ShellSink 上。
    /// 否则客户机还在跑，但 consoleOutput 事件会静默丢失（Android 侧在 load() 里做了同样的事）。
    @objc override public func load() {
        ShellSink.shared.attach(plugin: self)
    }

    @objc func getCapabilities(_ call: CAPPluginCall) {
        let available = capish_available() != 0
        var reasons: [String] = []
        if !available {
            reasons.append(String(cString: capish_unavailable_reason()))
        }
        call.resolve([
            "platform": "ios",
            "supported": available,
            "engine": available ? "ish-arm64" : "none",
            "architecture": "aarch64",
            "nativeExecution": false,
            "isolation": "none",
            "apkAvailable": available,
            "persistence": "disk",
            "minimum": [
                "iosVersion": "15.0"
            ],
            "reasons": reasons
        ])
    }

    /// 运行时信息（不启动 VM）：发行版/引擎、rootfs 是否已解包、共享目录是否挂载。
    /// `runtimeExtracted`/`runtimeBundled` 是真实文件检查，不是 `supported` 的别名。
    @objc func getInfo(_ call: CAPPluginCall) {
        let available = capish_available() != 0
        let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
        let extracted = FileManager.default.fileExists(
            atPath: docs.appendingPathComponent("linuxvm/ish-root").path)
        let bundled = LinuxPlugin.findBundledRootfs() != nil
        // 与 getStatus() 保持一致（state 的读写都有锁，跨线程安全）
        if state == "running" && capish_shell_pid_wrapper() <= 0 {
            state = "stopped"
        }
        let infoState = state
        call.resolve([
            "supported": available,
            "distribution": "alpine",
            "engine": available ? "ish-arm64" : "none",
            "architecture": "aarch64",
            "rootfsMode": "disk",
            "nativeExecution": false,
            "apkAvailable": available,
            "executable": "ISHShellExecutor",
            "executablePresent": available,
            "runtimeExtracted": extracted,
            "runtimeBundled": bundled,
            "shareMounted": capish_share_mounted_wrapper() != 0,
            "runtimeError": available ? "" : String(cString: capish_unavailable_reason()),
            "state": infoState
        ])
    }

    /// getStatus()/stop() 共用的状态结构，保证两边返回同一套字段。
    /// `portForwards` 里同时有 desired(`enabled`) 和 actual(`active`)：
    /// stop 后规则仍保留，但 active=false，调用方不要只看 enabled。
    private func statusPayload() -> [String: Any] {
        // shell 可能已经被外部杀掉（guest 崩溃/进程退出），不要还报 running。
        let shellPid = capish_shell_pid_wrapper()
        // shell 可能已被外部杀掉（guest 崩溃/进程退出）：置 stopped 并让 vmState 通知出去。
        // state 的 setter 有锁，从 bridge 线程改也是安全的。
        if state == "running" && shellPid <= 0 {
            state = "stopped"
        }
        let effectiveState = state
        // forwardRules 由 forwardQueue 写，这里必须加锁读快照（map 时锁已释放）。
        let rules = withRules { Array(forwardRules.values) }
            .sorted { $0.hostPort < $1.hostPort }
            .map(forwardRuleDict)
        var payload: [String: Any] = [
            "state": effectiveState,
            "running": shellPid > 0,
            "memoryMb": 0,
            "cpus": 0,
            "consoleTty": "",
            "stderrTty": "",
            "persistence": "disk",
            "rootfsMode": "disk",
            "shellPid": Int(shellPid),
            "portForwards": rules
        ]
        if let startedAt = startedAt {
            payload["startedAt"] = Int(startedAt.timeIntervalSince1970 * 1000)
            payload["uptimeMs"] = Int(Date().timeIntervalSince(startedAt) * 1000)
        }
        if capish_available() == 0 {
            payload["lastError"] = String(cString: capish_unavailable_reason())
        }
        return payload
    }

    /// VM/shell 状态。iOS 有 `vmState` 事件；`getStatus()` 仍适合首屏/兜底轮询。
    /// `running` 以真实 shell pid 为准，`state` 在 shell 意外退出后会回落 `stopped`。
    @objc func getStatus(_ call: CAPPluginCall) {
        call.resolve(statusPayload())
    }

    // --------------------------------------------------------------- lifecycle

    /// 启动 VM（Android）或 iSH boot + 常驻 shell（iOS）。
    ///
    /// 关键顺序：先解包 rootfs → 补 DNS/share → `capish_start_sync()` → `capish_shell_start()`。
    /// iOS 的 boot 是进程级一次性的：已 boot 且状态正常时只重拉 shell；
    /// 需要换/重解 rootfs 时直接 `RESTART_APP_REQUIRED`，绝不删正在用的 `ish-root`。
    @objc func start(_ call: CAPPluginCall) {
        guard capish_available() != 0 else {
            call.reject(String(cString: capish_unavailable_reason()), "ENGINE_MISSING")
            return
        }
        // 并发 start 的保护：boot 在串行队列上跑，重复调用必须早退，
        // 否则第二个 call 会覆盖状态、并把 boot.log 清掉。
        if state == "starting" {
            // 与 Android 的 BUSY_STARTING 对齐（之前这里用的是 ALREADY_RUNNING，
            // 语义不对：VM 还没起来，只是正在启动）。
            call.reject("BUSY_STARTING: state=\(state)", "BUSY_STARTING")
            return
        }
        if state == "running" && capish_shell_pid_wrapper() > 0 {
            call.reject("ALREADY_RUNNING: state=\(state)", "ALREADY_RUNNING")
            return
        }
        if state == "running" {
            // shell 被外部杀了（guest 崩溃/kill -9），进程还在但 state 还是 running；
            // 允许 start() 重新拉起常驻 shell，而不是永远 ALREADY_RUNNING。
            capishLog("start(): state=running but shell pid<=0, restarting shell")
            state = "stopped"
        }
        // iSH 的 boot 是进程级一次性初始化：
        //  - 正在 boot（1）不能再进；
        //  - 上次 boot 失败（3）不能简单重来（mount_root 可能只做了一半），只能重启 App。
        // 已经 boot 成功（2）是允许的：stop() 后再 start() 只重启 shell。
        let bootState = capish_start_state()
        if bootState == 1 {
            call.reject("BOOTING: 客户机正在启动", "BUSY_STARTING")
            return
        }
        if bootState == 3 {
            call.reject("RESTART_APP_REQUIRED: 上次 boot 失败，iSH 的进程级状态不能安全复用；请重启 App",
                        "RESTART_APP_REQUIRED")
            return
        }

        let bootTimeoutMs = max(5000, call.getInt("bootTimeoutMs", 120000))
        let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
        let linuxDir = docs.appendingPathComponent("linuxvm")
        // realfs：客户机的 `/` 就是 `<root>` 这个目录本身（fakefs 才要 <root>/data）
        let rootDir = linuxDir.appendingPathComponent("ish-root").path
        // rootfs 来源优先级：显式参数 > SPM 资源 > Documents 里的文件
        var archive = call.getString("rootfsArchivePath")
        if archive == nil, let bundled = LinuxPlugin.findBundledRootfs() {
            archive = bundled.path
        }
        let archivePath = archive ?? linuxDir.appendingPathComponent("rootfs.tar").path

        state = "starting"
        startedAt = nil
        capishLog("start() called, archive=\(archivePath)")

        // 整个 start() 只允许 settle 一次：boot 成功/失败/超时三者竞争时，
        // 先到先得，避免同一个 CAPPluginCall 被 resolve/reject 两次。
        let settle = ResolveOnce()

        // 用 DispatchGroup 给"解包 + boot"一个真实的上限（sync boot 本身没有超时）。
        let done = DispatchGroup()
        done.enter()
        bootQueue.async { [weak self] in
            guard let self = self else { done.leave(); return }
            defer { done.leave() }

            // 1) 首次启动：解包 rootfs。用 marker 文件判断，避免"解到一半也认为完成"。
            let marker = linuxDir.appendingPathComponent(".rootfs-ok").path
            // 用内容指纹而不是 bundle 绝对路径：App 升级后 bundle 容器 UUID 会变。
            let archiveFingerprint = LinuxPlugin.archiveFingerprint(archivePath)
            let needExtract: Bool = {
                // rootfs 目录被手动删掉、但 marker 还在时也要重新解包。
                guard FileManager.default.fileExists(atPath: rootDir) else { return true }
                guard FileManager.default.fileExists(atPath: marker) else { return true }
                let recorded = ((try? String(contentsOfFile: marker, encoding: .utf8)) ?? "")
                    .trimmingCharacters(in: .whitespacesAndNewlines)
                if let archiveFingerprint, recorded == archiveFingerprint {
                    return false
                }
                // 兼容旧版本 marker（存的是 bundle/tar 绝对路径）：只要 rootfs 还在就
                // 迁移到新指纹，避免升级后第一次 start 把用户数据重新解包掉。
                if recorded.hasPrefix("/"), recorded.hasSuffix("rootfs.tar"),
                   FileManager.default.fileExists(atPath: rootDir),
                   let archiveFingerprint {
                    try? archiveFingerprint.write(toFile: marker, atomically: true, encoding: .utf8)
                    capishLog("migrated legacy rootfs marker -> content fingerprint")
                    return false
                }
                return true
            }()
            if needExtract && capish_start_state() == 2 {
                // iSH 已经 boot 过：此时删 ish-root 再解包会破坏正在使用的 mount/fd，
                // 只能重启 App 后重新解包。
                guard settle.claim() else { return }
                DispatchQueue.main.async {
                    self.state = "stopped"
                    call.reject("RESTART_APP_REQUIRED: 已 boot 的进程内 VM 不能替换/重新解包 rootfs；"
                                + "请重启 App 后再 start()", "RESTART_APP_REQUIRED")
                }
                return
            }
            if needExtract {
                guard FileManager.default.fileExists(atPath: archivePath) else {
                    guard settle.claim() else { return }
                    DispatchQueue.main.async {
                        self.state = "stopped"
                        call.reject("ROOTFS_MISSING: 需要把 rootfs.tar 放到 \(archivePath)"
                                    + "（或用 start({ rootfsArchivePath }) 指定）", "ROOTFS_MISSING")
                    }
                    return
                }
                guard let archiveFingerprint else {
                    guard settle.claim() else { return }
                    DispatchQueue.main.async {
                        self.state = "error"
                        call.reject("ROOTFS_READ_FAILED: 无法读取 \(archivePath)", "ROOTFS_READ_FAILED")
                    }
                    return
                }
                capishLog("extracting rootfs -> \(rootDir)")
                // 重新解包前清掉旧目录，避免上次半成品残留
                try? FileManager.default.removeItem(atPath: rootDir)
                let rc = capish_rootfs_install(archivePath, rootDir)
                capishLog("extract rc=\(rc)")
                if rc != 0 {
                    guard settle.claim() else { return }
                    let reason = String(cString: capish_rootfs_install_error())
                    DispatchQueue.main.async {
                        self.state = "error"
                        call.reject("ROOTFS_EXTRACT_FAILED: " + reason, "ROOTFS_EXTRACT_FAILED")
                    }
                    return
                }
                try? archiveFingerprint.write(toFile: marker, atomically: true, encoding: .utf8)
            }

            // rootfs 就绪后补 DNS（apk 在线安装 python3 等依赖它）
            LinuxPlugin.ensureGuestResolvConf(rootDir)
            // 之前用 setApkMirror() 存过源的话，这里在每次 boot 后重新应用一次
            _ = self.applyApkMirror()

            // 共享目录：<Documents>/linuxvm/share ↔ 客户机 /mnt/host（realfs 挂载）
            let shareDir = linuxDir.appendingPathComponent("share")
            try? FileManager.default.createDirectory(at: shareDir, withIntermediateDirectories: true)
            try? FileManager.default.createDirectory(
                atPath: rootDir + "/mnt/host", withIntermediateDirectories: true)
            setenv("CAPISH_SHARE", shareDir.path, 1)

            // 2) 同步 boot（单线程；C 里 mount_root → become_first_process → do_execve
            //    → create_piped_stdio → task_start，全部在这条线程上顺序做完）
            let bootLog = linuxDir.appendingPathComponent("boot.log").path
            try? FileManager.default.removeItem(atPath: bootLog)
            setenv("CAPISH_LOG", bootLog, 1)
            capishLog("build id = \(String(cString: capish_build_id()))")
            let startRc = capish_start_sync(rootDir)
            capishLog("capish_start_sync returned \(startRc), state=\(capish_start_state())")
            var shellPid: Int32 = -1
            if startRc == 0 {
                // 启动常驻交互 shell（pipes + 读线程）；write()/sendKey()/exec() 都走它
                ShellSink.shared.attach(plugin: self)
                capish_shell_set_output_wrapper(capishShellOutput)
                shellPid = capish_shell_start_wrapper()
                capishLog("shell pid=\(shellPid)")
            }
            // C 侧文件日志回放（线程里 stderr 有时抓不到）
            if let text = try? String(contentsOfFile: bootLog, encoding: .utf8) {
                for line in text.split(separator: "\n").suffix(30) {
                    capishLog("boot.log| " + String(line))
                }
            }
            if startRc != 0 {
                guard settle.claim() else { return }
                let reason = String(cString: capish_start_error())
                capishLog("BOOT_FAILED: " + reason)
                DispatchQueue.main.async {
                    self.state = "error"
                    call.reject("BOOT_FAILED: " + reason, "BOOT_FAILED")
                }
                return
            }
            if shellPid <= 0 {
                guard settle.claim() else { return }
                let reason = "常驻 shell 启动失败 (pid=\(shellPid))"
                capishLog("SHELL_FAILED: " + reason)
                DispatchQueue.main.async {
                    self.state = "error"
                    call.reject("SHELL_FAILED: " + reason, "SHELL_FAILED")
                }
                return
            }
            let bootLines = (try? String(contentsOfFile: bootLog, encoding: .utf8))?
                .split(separator: "\n").count ?? 0
            capishLog("STATE startRc=\(startRc) state=\(capish_start_state()) shellPid=\(shellPid) bootLogLines=\(bootLines)")
            // 主线程可能被 guest 的输出/解释器饿住（实测出现过 JS 拿不到结果）。
            // 这里加一个"只生效一次"的闸门：主线程 3 秒内没发出结果，就从后台直接 resolve。
            capishLog("schedule resolve (main + 3s fallback)")
            DispatchQueue.main.async {
                let claimed = settle.claim()
                // 如果 BOOT_TIMEOUT 已经 claims，boot 线程随后才成功：调用方已经收到
                // reject，但真实 VM 是 running，状态/forwarder 仍要如实更新。
                self.state = "running"
                self.startedAt = Date()
                // 端口转发在队列上恢复（start/stop 都要等 listener 就绪/释放，不占主线程）
                self.forwardQueue.async { self.restoreForwarders() }
                if claimed {
                    call.resolve([
                        "state": self.state,
                        "running": true,
                        "memoryMb": 0,
                        "cpus": 0,
                        "consoleTty": "",
                        "stderrTty": "",
                        // realfs 的 rootfs 就落在 Documents 里，重启 App 也在 → 是持久的
                        "persistence": "disk",
                        "rootfsMode": "disk",
                        "rootfsDir": rootDir,
                        "shellPid": Int(shellPid),
                        "booted": true
                    ])
                }
            }
            DispatchQueue.global(qos: .userInitiated).asyncAfter(deadline: .now() + 3.0) {
                if settle.claim() {
                    capishLog("!!! 主线程 3s 内没发出 start() 结果 -> 从后台兜底 resolve")
                    self.state = "running"
                    self.startedAt = Date()
                    self.forwardQueue.async { self.restoreForwarders() }
                    call.resolve([
                        "state": "running",
                        "running": true,
                        "memoryMb": 0,
                        "cpus": 0,
                        "consoleTty": "",
                        "stderrTty": "",
                        "persistence": "disk",
                        "rootfsMode": "disk",
                        "rootfsDir": rootDir,
                        "shellPid": Int(shellPid),
                        "booted": true
                    ])
                }
            }
        }

        // 超时保护：到点就 reject（boot 线程如果还在跑，它会自己完成/失败，
        // 但 JS 侧不会无限期挂住）。
        // ⚠️ 不能在主线程上等：闭包里是 `DispatchQueue.main.async { call.resolve }`，
        // 主线程一旦被 wait 堵住，那个 resolve 就永远排不上队 -> JS 永远拿不到结果。
        DispatchQueue.global(qos: .userInitiated).async {
        if done.wait(timeout: .now() + .milliseconds(bootTimeoutMs)) == .timedOut {
            capishLog("BOOT_TIMEOUT after \(bootTimeoutMs)ms, state=\(capish_start_state())")
            // 卡住时也要看到 C 侧进度：回放 boot.log
            let bootLogPath = linuxDir.appendingPathComponent("boot.log").path
            if let text = try? String(contentsOfFile: bootLogPath, encoding: .utf8) {
                capishLog("timeout boot.log lines=\(text.split(separator: "\n").count)")
                for line in text.split(separator: "\n").suffix(30) {
                    capishLog("timeout.log| " + String(line))
                }
            } else {
                capishLog("timeout: boot.log 不存在")
            }
            guard settle.claim() else { return }
            DispatchQueue.main.async {
                self.state = "error"
                call.reject("BOOT_TIMEOUT: 客户机没有在 \(bootTimeoutMs)ms 内就绪（state=\(capish_start_state())）",
                            "BOOT_TIMEOUT")
            }
        }
        }
    }

    @objc func stop(_ call: CAPPluginCall) {
        // iOS 没有"关机"：iSH 是进程内模拟，只能杀掉客户机 shell/进程。
        // ⚠️ 不要 capish_reset_state()：iSH 的 boot（mount_root/become_first_process）
        // 是**进程级的一次性初始化**，复位后重新 boot 未经验证，容易把 App 带走。
        // 保留 boot 状态；再次 start() 时 capish_start_sync() 看到 state=2 会直接跳过，
        // 只重新拉起常驻 shell（capish_shell_start 支持幂等/重启）。
        if state == "starting" {
            call.reject("BUSY_STARTING: 等 start() 完成后再 stop", "BUSY_STARTING")
            return
        }
        if capish_start_state() == 1 {
            call.reject("BUSY_STARTING: iSH boot 仍在进行，不能安全 stop", "BUSY_STARTING")
            return
        }
        ShellSink.shared.abort()
        _ = capish_shell_kill_wrapper(9)
        state = "stopped"
        startedAt = nil
        // 关 listener 要等 .cancelled（最多 1s/条），放到队列上做，完成后从主线程 resolve。
        forwardQueue.async { [weak self] in
            guard let self = self else { return }
            self.stopAllForwarders()
            DispatchQueue.main.async {
                call.resolve(self.statusPayload())
            }
        }
    }

    /// 删除/重建虚拟机：iOS 侧没有独立磁盘镜像，"持久化"就是 Documents 里的 rootfs 目录。
    /// - deleteDisk:   清掉 <Documents>/linuxvm/boot.log 等运行时产物（默认 true）
    /// - deleteRootfs: 删掉解包出来的 ish-root（下次 start 会重新解包；默认 false）
    @objc func reset(_ call: CAPPluginCall) {
        let deleteDisk = call.getBool("deleteDisk", true)
        let deleteRootfs = call.getBool("deleteRootfs", false)
        let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
        let linuxDir = docs.appendingPathComponent("linuxvm")
        let fm = FileManager.default
        var deleted: [String] = []
        var freed = 0

        if state == "starting" {
            call.reject("BUSY_STARTING: 等 start() 完成后再 reset", "BUSY_STARTING")
            return
        }
        if capish_start_state() == 1 {
            call.reject("BUSY_STARTING: iSH boot 仍在进行，不能安全 reset", "BUSY_STARTING")
            return
        }
        let booted = capish_start_state() == 2
        // iSH 的 boot 是进程级一次性初始化；已 boot 后删 rootfs 再 start 会走未验证的
        // “二次 mount_root” 路径。宁可明确拒绝，也不要把 App 带崩。
        if deleteRootfs && booted {
            call.reject("RESTART_APP_REQUIRED: 已 boot 的进程内 VM 不能删 rootfs；"
                        + "请先杀掉 App 重开，再 reset({ deleteRootfs:true })",
                        "RESTART_APP_REQUIRED")
            return
        }
        ShellSink.shared.abort()
        _ = capish_shell_kill_wrapper(9)
        forwardQueue.async { [weak self] in
            guard let self = self else { return }
            self.stopAllForwarders()
            self.withRules { self.forwardRules.removeAll() }
        }
        if !booted {
            capish_reset_state()
        }
        state = "stopped"
        startedAt = nil

        if deleteDisk {
            for name in ["boot.log"] {
                let url = linuxDir.appendingPathComponent(name)
                if let size = (try? fm.attributesOfItem(atPath: url.path))?[.size] as? Int {
                    freed += size
                }
                if (try? fm.removeItem(at: url)) != nil { deleted.append(url.path) }
            }
        }
        if deleteRootfs {
            let root = linuxDir.appendingPathComponent("ish-root")
            if fm.fileExists(atPath: root.path) {
                if let en = fm.enumerator(at: root, includingPropertiesForKeys: [.fileSizeKey]) {
                    for case let f as URL in en {
                        if let size = (try? f.resourceValues(forKeys: [.fileSizeKey]))?.fileSize {
                            freed += size
                        }
                    }
                }
                if (try? fm.removeItem(at: root)) != nil { deleted.append(root.path) }
            }
            let marker = linuxDir.appendingPathComponent(".rootfs-ok")
            if (try? fm.removeItem(at: marker)) != nil { deleted.append(marker.path) }
        }

        call.resolve([
            "deletedPaths": deleted,
            "freedBytes": freed,
            "state": state
        ])
    }

    @objc func restart(_ call: CAPPluginCall) {
        // 只重启客户机 shell；boot 状态保留（原因见 stop() 的注释）。
        if state == "starting" {
            call.reject("BUSY_STARTING: 等 start() 完成后再 restart", "BUSY_STARTING")
            return
        }
        if capish_start_state() == 1 {
            call.reject("BUSY_STARTING: iSH boot 仍在进行，不能安全 restart", "BUSY_STARTING")
            return
        }
        ShellSink.shared.abort()
        // 先让队列把 listener 关掉，再 start()；两者都在同一个串行队列上，顺序有保证。
        forwardQueue.async { [weak self] in
            self?.stopAllForwarders()
        }
        _ = capish_shell_kill_wrapper(9)
        state = "stopped"
        startedAt = nil
        // start() 会走 capish_start_sync()（state=2 时直接跳过）→ 重新拉 shell
        start(call)
    }

    // ------------------------------------------------------------------- stdin

    /// 往客户机 shell 的 stdin 写字节（UTF-8 或 base64）。返回实际写入字节数；
    /// pty 缓冲区满时 C 层会循环写最多 0.5s，仍写不完则 reject `WRITE_PARTIAL`。
    @objc func write(_ call: CAPPluginCall) {
        guard capish_shell_pid_wrapper() > 0 else {
            call.reject("NOT_RUNNING: 先 start()（客户机 shell 还没起来）", "NOT_RUNNING")
            return
        }
        // 兼容两种入参：{data} 或 {text}
        let text = call.getString("data") ?? call.getString("text") ?? ""
        // encoding: 'utf8'（默认）| 'base64'（传二进制）
        let encoding = (call.getString("encoding") ?? "utf8").lowercased()
        let bytes: [UInt8]
        if encoding == "base64" {
            // 不用 .ignoreUnknownCharacters：否则非法 base64 会静默变成 0 字节，
            // 调用方看到的是成功而不是 INVALID_ARGUMENT（和 Android 对齐）。
            guard let data = Data(base64Encoded: text) else {
                call.reject("INVALID_ARGUMENT: invalid base64 data", "INVALID_ARGUMENT")
                return
            }
            bytes = Array(data)
        } else {
            bytes = Array(text.utf8)
        }
        if bytes.isEmpty {
            // 和 Android 一致：空 data 是成功的 0 字节写入。
            call.resolve(["written": 0])
            return
        }
        let written = bytes.withUnsafeBufferPointer { buf -> Int32 in
            guard let base = buf.baseAddress else { return -1 }
            return capish_shell_write_wrapper(base, Int32(buf.count))
        }
        if written < 0 || Int(written) < bytes.count {
            call.reject("WRITE_PARTIAL: 只写入 \(written)/\(bytes.count) 字节（客户机没及时消费 pty）",
                        "WRITE_PARTIAL")
            return
        }
        // 和 Android 一样扫描整个 buffer：`x\u0003` 也应中断当前 exec。
        if bytes.contains(0x03) || bytes.contains(0x1c) {
            ShellSink.shared.interruptActiveExec()
        }
        call.resolve(["written": Int(written)])
    }

    /// 发送特殊键。键名 → 字节序列的映射集中在 `keyBytes(for:)`；
    /// `ctrl+c`/`break` 还会立即结束正在运行的 `exec()`（返回 code 130）。
    @objc func sendKey(_ call: CAPPluginCall) {
        guard capish_shell_pid_wrapper() > 0 else {
            call.reject("NOT_RUNNING: 先 start()（客户机 shell 还没起来）", "NOT_RUNNING")
            return
        }
        guard let key = call.getString("key")?.lowercased(), !key.isEmpty else {
            call.reject("INVALID_ARGUMENT: key is required", "INVALID_ARGUMENT")
            return
        }
        guard let bytes = LinuxPlugin.keyBytes(key) else {
            call.reject("UNKNOWN_KEY: " + key, "UNKNOWN_KEY")
            return
        }
        let repeatCount = max(1, min(100, call.getInt("repeat", 1)))
        var written = 0
        for _ in 0..<repeatCount {
            let n = bytes.withUnsafeBufferPointer { buf -> Int32 in
                guard let base = buf.baseAddress else { return -1 }
                return capish_shell_write_wrapper(base, Int32(buf.count))
            }
            if n < 0 { break }
            written += Int(n)
        }
        if written != bytes.count * repeatCount {
            call.reject("WRITE_PARTIAL: 只写入 \(written)/\(bytes.count * repeatCount) 字节（客户机没及时消费 pty）",
                        "WRITE_PARTIAL")
            return
        }
        if written > 0 && (key == "ctrl+c" || key == "ctrl+\\" || key == "break") {
            ShellSink.shared.interruptActiveExec()
        }
        call.resolve(["written": written])
    }

    /// 特殊键 → 终端字节序列（与 Android 侧 `sendKey` 的键名保持一致）。
    static func keyBytes(_ key: String) -> [UInt8]? {
        switch key {
        case "enter", "return": return [0x0d]
        case "tab": return [0x09]
        case "shift+tab", "backtab": return Array("\u{1b}[Z".utf8)
        case "backspace", "bs": return [0x7f]
        case "esc", "escape": return [0x1b]
        case "space": return [0x20]
        // Pause/Break 在终端里没有统一序列：这里用历史约定 + Windows 控制台语义。
        // pause = XOFF (Ctrl+S)，break = SIGINT (Ctrl+C)
        case "pause": return [0x13]
        case "break": return [0x03]
        case "up": return Array("\u{1b}[A".utf8)
        case "down": return Array("\u{1b}[B".utf8)
        case "right": return Array("\u{1b}[C".utf8)
        case "left": return Array("\u{1b}[D".utf8)
        case "home": return Array("\u{1b}[H".utf8)
        case "end": return Array("\u{1b}[F".utf8)
        case "pageup", "pgup": return Array("\u{1b}[5~".utf8)
        case "pagedown", "pgdn": return Array("\u{1b}[6~".utf8)
        case "insert", "ins": return Array("\u{1b}[2~".utf8)
        case "delete", "del": return Array("\u{1b}[3~".utf8)
        // xterm 的标准 F 键序列（与 Android 侧 LinuxVm.keyBytes() 逐字节一致）
        case "f1": return Array("\u{1b}OP".utf8)
        case "f2": return Array("\u{1b}OQ".utf8)
        case "f3": return Array("\u{1b}OR".utf8)
        case "f4": return Array("\u{1b}OS".utf8)
        case "f5": return Array("\u{1b}[15~".utf8)
        case "f6": return Array("\u{1b}[17~".utf8)
        case "f7": return Array("\u{1b}[18~".utf8)
        case "f8": return Array("\u{1b}[19~".utf8)
        case "f9": return Array("\u{1b}[20~".utf8)
        case "f10": return Array("\u{1b}[21~".utf8)
        case "f11": return Array("\u{1b}[23~".utf8)
        case "f12": return Array("\u{1b}[24~".utf8)
        default:
            if key == "ctrl+\\" { return [0x1c] }
            if key.hasPrefix("ctrl+"), key.count == 6, let c = key.dropFirst(5).first {
                if c == "@" || c == " " {
                    return [0x00]        // ctrl+@ / ctrl+space = NUL
                }
                if let ascii = c.asciiValue, ascii >= 97, ascii <= 122 {
                    return [ascii - 96]  // ctrl+a=0x01 … ctrl+y=0x19（yank）… ctrl+z=0x1a
                }
            }
            return nil
        }
    }

    // ------------------------------------------------------------------- share

    /// 共享目录信息。iOS 是 realfs 挂载（`<Documents>/linuxvm/share` ↔ `/mnt/host`），
    /// `mounted` 反映 boot 时 do_mount 是否成功；`available` 还要求引擎存在。
    @objc func getShareDir(_ call: CAPPluginCall) {
        // realfs 下客户机的 / 就是 <Documents>/linuxvm/ish-root；
        // 共享目录单独放在 <Documents>/linuxvm/share，并在 boot 时用 realfs 挂到 /mnt/host。
        let docs = NSSearchPathForDirectoriesInDomains(.documentDirectory, .userDomainMask, true).first ?? ""
        let share = (docs as NSString).appendingPathComponent("linuxvm/share")
        let exists = FileManager.default.fileExists(atPath: share)
        let mounted = capish_share_mounted_wrapper() != 0
        let shellRunning = capish_shell_pid_wrapper() > 0
        call.resolve([
            "hostPath": share,
            "guestPath": "/mnt/host",
            "exists": exists,
            "mounted": mounted,
            "available": capish_available() != 0 && mounted && shellRunning,
            "note": mounted
                ? "iOS：realfs 把 hostPath 挂到客户机 /mnt/host（双向、实时）；在“文件”App 里也能看到 Documents"
                : "iOS：共享目录尚未挂载（VM 未 boot 成功或 no_mount）；hostPath 已创建"
        ])
    }

    // ------------------------------------------------------------- port forward

    /*
     * iOS 与 Android 的实现差异（维护时先看这里）：
     *
     * - Android：QEMU user-net 的 hostfwd。规则写进 -netdev，或运行时通过 QEMU HMP
     *   monitor 的 hostfwd_add/remove 动态增删；宿主端口由 QEMU 监听。
     * - iOS：没有 QEMU，iSH 的 guest socket 本身就是宿主 socket。这里不修改 iSH，
     *   而是起一个 App 内的 TCP 代理（PortForwarder）监听宿主 loopback，再连
     *   guest loopback。这样支持 hostPort != guestPort，也能显式开关。
     *
     * 不要把 iOS 的规则写进 iSH 或 C shell：代理完全在 Swift 层，guest 无需知道。
     * 规则生命周期：start 前可配置；start 成功 restore；stop 停止监听但保留规则；
     * reset 清空规则；setPortForwardEnabled 只切 desired/enabled 状态。
     */

    /// 设置/更新一条端口转发：宿主 `127.0.0.1:hostPort` → 客户机 `127.0.0.1:guestPort`。
    /// `enabled` 默认 true。已存在的 hostPort 会覆盖（先停旧的再建新的）。
    // -------------------------------------------------------------- apk mirror

    private var linuxDirURL: URL {
        FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("linuxvm")
    }

    /// realfs 的客户机 `/`（iSH 的 root 就是这个宿主目录）。
    private var guestRootURL: URL { linuxDirURL.appendingPathComponent("ish-root") }

    private var mirrorConfigURL: URL { linuxDirURL.appendingPathComponent(".capinux-mirror") }

    /// 读当前的 apk 源配置（不访问客户机，纯宿主文件）。
    @objc func getApkMirror(_ call: CAPPluginCall) {
        call.resolve(apkMirrorPayload())
    }

    /// 设置 apk 源。iOS 是 realfs（客户机 `/` = 宿主 `ish-root/`），所以直接写
    /// `<root>/etc/apk/repositories`，无需 9p；配置同时存一份在 `linuxvm/.capinux-mirror`，
    /// 下次 start() 时会自动重新应用。
    @objc func setApkMirror(_ call: CAPPluginCall) {
        let url = call.getString("url")?.trimmingCharacters(in: .whitespacesAndNewlines)
        let lines = (call.getArray("lines", String.self) ?? [])
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
        let fm = FileManager.default
        try? fm.createDirectory(at: linuxDirURL, withIntermediateDirectories: true)
        if !lines.isEmpty {
            try? (lines.joined(separator: "\n") + "\n")
                .write(to: mirrorConfigURL, atomically: true, encoding: .utf8)
        } else if let url = url, !url.isEmpty {
            try? (url + "\n").write(to: mirrorConfigURL, atomically: true, encoding: .utf8)
        } else {
            try? fm.removeItem(at: mirrorConfigURL)
        }
        let applied: Bool
        if capish_shell_pid_wrapper() > 0 {
            applied = applyApkMirror()
        } else {
            // 仅写入配置，等下次 start() 应用；不能声称已在运行中的客户机立即生效。
            applied = false
        }
        var ret = apkMirrorPayload()
        ret["applied"] = applied
        call.resolve(ret)
    }

    private func apkMirrorLines() -> [String] {
        guard let text = try? String(contentsOf: mirrorConfigURL, encoding: .utf8) else { return [] }
        return text.split(separator: "\n")
            .map { $0.trimmingCharacters(in: .whitespaces) }
            .filter { !$0.isEmpty }
    }

    private func apkMirrorPayload() -> [String: Any] {
        let lines = apkMirrorLines()
        // 显式构造字典：三元表达式里混 String / NSNull 交给类型推断容易出问题
        var dict: [String: Any] = [
            "lines": lines,
            "configured": !lines.isEmpty,
        ]
        dict["url"] = lines.count == 1 ? lines[0] : NSNull()
        return dict
    }

    /// 客户机 `/etc/alpine-release` → `v3.23`（用于把 base URL 展开成 main/community）。
    private func alpineBranch() -> String {
        let release = guestRootURL.appendingPathComponent("etc/alpine-release")
        if let text = try? String(contentsOf: release, encoding: .utf8) {
            let parts = text.trimmingCharacters(in: .whitespacesAndNewlines).split(separator: ".")
            if parts.count >= 2 { return "v\(parts[0]).\(parts[1])" }
        }
        return "v3.23"
    }

    /// 把配置写进客户机；rootfs 还没解包时返回 false（等 start() 时再应用）。
    @discardableResult
    private func applyApkMirror() -> Bool {
        let fm = FileManager.default
        guard fm.fileExists(atPath: guestRootURL.path) else { return false }
        let repos = guestRootURL.appendingPathComponent("etc/apk/repositories")
        let lines = apkMirrorLines()
        do {
            if lines.isEmpty {
                // 恢复出厂默认源（构建时写进 rootfs 的那份）
                let fallback = guestRootURL.appendingPathComponent("etc/capinux/repositories.default")
                if let text = try? String(contentsOf: fallback, encoding: .utf8) {
                    try text.write(to: repos, atomically: true, encoding: .utf8)
                } else {
                    let branch = alpineBranch()
                    let text = "https://dl-cdn.alpinelinux.org/alpine/\(branch)/main\n"
                        + "https://dl-cdn.alpinelinux.org/alpine/\(branch)/community\n"
                    try text.write(to: repos, atomically: true, encoding: .utf8)
                }
            } else if lines.count > 1 {
                try (lines.joined(separator: "\n") + "\n")
                    .write(to: repos, atomically: true, encoding: .utf8)
            } else {
                let base = lines[0].hasSuffix("/") ? String(lines[0].dropLast()) : lines[0]
                let branch = alpineBranch()
                let text = "\(base)/\(branch)/main\n\(base)/\(branch)/community\n"
                try text.write(to: repos, atomically: true, encoding: .utf8)
            }
            return true
        } catch {
            capishLog("applyApkMirror failed: \(error.localizedDescription)")
            return false
        }
    }

    // ------------------------------------------------------------ port forwarding
    //
    // 所有 listener 的创建/销毁都跑在 **forwardQueue** 上：NWListener.start() 会同步
    // 等到 .ready、stop() 会等 .cancelled —— 这些等待（最坏 1–2s/条）留在主线程会卡 UI。
    // forwardRules/forwarders 用 **forwardLock** 保护：statusPayload() 会在 bridge 线程读它们。

    private let forwardQueue = DispatchQueue(label: "capacitorlinux.forward-ops")
    private let forwardLock = NSLock()

    private func resolveOnMain(_ call: CAPPluginCall, _ data: [String: Any]) {
        DispatchQueue.main.async { call.resolve(data) }
    }

    private func rejectOnMain(_ call: CAPPluginCall, _ message: String, _ code: String) {
        DispatchQueue.main.async { call.reject(message, code) }
    }

    private func withRules<T>(_ body: () -> T) -> T {
        forwardLock.lock()
        defer { forwardLock.unlock() }
        return body()
    }

    private func ruleSnapshot(_ host: UInt16) -> ForwardRule? {
        withRules { forwardRules[host] }
    }

    @objc func setPortForward(_ call: CAPPluginCall) {
        guard let host = validPort(call.getInt("hostPort", 0)),
              let guest = validPort(call.getInt("guestPort", 0)) else {
            rejectOnMain(call, "INVALID_PORT: hostPort/guestPort 必须在 1..65535", "INVALID_PORT")
            return
        }
        guard host != guest else {
            rejectOnMain(call, "INVALID_PORT: hostPort 不能等于 guestPort（会与 guest 监听冲突）", "INVALID_PORT")
            return
        }
        let enabled = call.getBool("enabled", true)
        if withRules({ forwardRules[host] == nil && forwardRules.count >= 64 }) {
            rejectOnMain(call, "LIMIT_EXCEEDED: 最多 64 条端口转发规则", "LIMIT_EXCEEDED")
            return
        }
        forwardQueue.async { [weak self] in
            guard let self = self else { return }
            let running = capish_shell_pid_wrapper() > 0
            if let existing = self.ruleSnapshot(host), existing.guestPort == guest {
                // 同 hostPort/guestPort 重复 set：只更新 enabled、复用 listener
                // （NWListener.cancel() 是异步释放端口，stop+start 会 EADDRINUSE）
                var updated = existing
                updated.enabled = enabled
                self.withRules { self.forwardRules[host] = updated }
                if enabled && running {
                    do {
                        try self.startForwarder(host)
                    } catch {
                        updated.enabled = false
                        self.withRules { self.forwardRules[host] = updated }
                        rejectOnMain(call, "PORT_FORWARD_FAILED: \(error.localizedDescription)", "PORT_FORWARD_FAILED")
                        return
                    }
                } else if !enabled {
                    self.stopForwarder(host)
                }
                if let rule = self.ruleSnapshot(host) {
                    resolveOnMain(call, self.forwardRuleDict(rule))
                } else {
                    rejectOnMain(call, "NOT_FOUND", "NOT_FOUND")
                }
                return
            }
            self.stopForwarder(host)
            self.withRules {
                self.forwardRules[host] = ForwardRule(hostPort: host, guestPort: guest, enabled: enabled)
            }
            // 允许在 start 前先配置；VM 未运行时不启动代理，start 成功后会 restoreForwarders()
            if enabled && running {
                do {
                    try self.startForwarder(host)
                } catch {
                    self.withRules { self.forwardRules.removeValue(forKey: host) }
                    rejectOnMain(call, "PORT_FORWARD_FAILED: \(error.localizedDescription)", "PORT_FORWARD_FAILED")
                    return
                }
            }
            if let rule = self.ruleSnapshot(host) {
                resolveOnMain(call, self.forwardRuleDict(rule))
            } else {
                rejectOnMain(call, "NOT_FOUND", "NOT_FOUND")
            }
        }
    }

    @objc func setPortForwardEnabled(_ call: CAPPluginCall) {
        guard let host = validPort(call.getInt("hostPort", 0)) else {
            rejectOnMain(call, "INVALID_PORT", "INVALID_PORT")
            return
        }
        let enabled = call.getBool("enabled", false)
        forwardQueue.async { [weak self] in
            guard let self = self else { return }
            guard var rule = self.ruleSnapshot(host) else {
                rejectOnMain(call, "NOT_FOUND: 没有 hostPort=\(host) 的转发规则", "NOT_FOUND")
                return
            }
            rule.enabled = enabled
            self.withRules { self.forwardRules[host] = rule }
            if enabled && capish_shell_pid_wrapper() > 0 {
                do {
                    try self.startForwarder(host)
                } catch {
                    rule.enabled = false
                    self.withRules { self.forwardRules[host] = rule }
                    rejectOnMain(call, "PORT_FORWARD_FAILED: \(error.localizedDescription)", "PORT_FORWARD_FAILED")
                    return
                }
            } else {
                self.stopForwarder(host)
            }
            if let updated = self.ruleSnapshot(host) {
                resolveOnMain(call, self.forwardRuleDict(updated))
            } else {
                rejectOnMain(call, "NOT_FOUND", "NOT_FOUND")
            }
        }
    }

    @objc func removePortForward(_ call: CAPPluginCall) {
        guard let host = validPort(call.getInt("hostPort", 0)) else {
            rejectOnMain(call, "INVALID_PORT", "INVALID_PORT")
            return
        }
        forwardQueue.async { [weak self] in
            guard let self = self else { return }
            let existed = self.withRules { self.forwardRules.removeValue(forKey: host) != nil }
            self.stopForwarder(host)
            // 1 = 确实删了一条；0 = 本来就没有（和 Android 对齐，避免“假成功”）
            resolveOnMain(call, ["removed": existed ? 1 : 0])
        }
    }

    @objc func listPortForwards(_ call: CAPPluginCall) {
        forwardQueue.async { [weak self] in
            guard let self = self else { return }
            let rules = self.withRules { Array(self.forwardRules.values) }
            let list = rules.sorted { $0.hostPort < $1.hostPort }.map(self.forwardRuleDict)
            resolveOnMain(call, ["forwards": list])
        }
    }

    private func validPort(_ value: Int) -> UInt16? {
        guard value > 0, value <= 65535 else { return nil }
        return UInt16(value)
    }

    private func forwardRuleDict(_ rule: ForwardRule) -> [String: Any] {
        // enabled 是"期望状态"，active 是"当前代理真的在监听"；stop 后规则保留但 active=false。
        let active = withRules { forwarders[rule.hostPort]?.isRunning ?? false }
        return [
            "hostPort": Int(rule.hostPort),
            "guestPort": Int(rule.guestPort),
            "enabled": rule.enabled,
            "active": active
        ]
    }

    /// 只能在 forwardQueue 上调用。
    private func startForwarder(_ host: UInt16) throws {
        guard let rule = ruleSnapshot(host) else { return }
        if withRules({ forwarders[host]?.isRunning == true }) { return }
        let forwarder = PortForwarder(hostPort: rule.hostPort, guestPort: rule.guestPort)
        forwarder.onError = { [weak self, weak forwarder] message in
            capishLog("port forward \(host) error: \(message)")
            guard let self = self else { return }
            self.forwardQueue.async {
                // 旧 forwarder 的异步失败不能把同 hostPort 的新 forwarder 停掉。
                guard let forwarder = forwarder,
                      self.withRules({ self.forwarders[host] === forwarder }) else { return }
                self.stopForwarder(host)
            }
        }
        try forwarder.start()
        withRules { forwarders[host] = forwarder }
    }

    /// 只能在 forwardQueue 上调用。
    private func stopForwarder(_ host: UInt16) {
        let forwarder = withRules { forwarders.removeValue(forKey: host) }
        forwarder?.stop()
    }

    /// 只能在 forwardQueue 上调用。
    private func stopAllForwarders() {
        let hosts = withRules { Array(forwarders.keys) }
        for host in hosts {
            stopForwarder(host)
        }
    }

    /// VM 启动成功后，把之前保存的启用规则重新拉起来（stop/start 场景）。
    /// 只能在 forwardQueue 上调用。
    private func restoreForwarders() {
        let rules = withRules { Array(forwardRules.values) }
        for rule in rules where rule.enabled {
            do {
                try startForwarder(rule.hostPort)
            } catch {
                // 恢复失败不要留下"enabled 但没监听"的假状态。
                var updated = rule
                updated.enabled = false
                withRules { forwardRules[rule.hostPort] = updated }
                capishLog("port forward restore failed (host=\(rule.hostPort)): \(error.localizedDescription)")
            }
        }
    }

    // -------------------------------------------------------------------- exec

    /// 把客户机输出转发成 `consoleOutput` 事件（终端 UI 用）。
    ///
    /// **原样转发**：原生不做任何过滤。调用方需要纯文本时用 `capacitor-linux/utils`
    /// 的 `ansiStrip` / `AnsiStreamFilter`；直接交给 xterm.js 则保留颜色/光标/全屏程序。
    fileprivate func emitConsole(data: String, isStderr: Bool) {
        guard !data.isEmpty else { return }
        notifyListeners("consoleOutput", data: [
            "data": data,
            "stream": isStderr ? "stderr" : "stdout"
        ])
    }

    /// 在常驻 shell 里执行一条命令，返回 stdout/退出码。
    ///
    /// 实现协议：先写 `\x1fB<id>\x1f`，再写 `{ command ; }`，最后写
    /// `\x1fE<id>:<code>\x1f`；`ShellSink` 从 console 流里识别标记并回调。
    /// 同一时刻只允许一个 exec（Busy 直接 reject）；超时/用户 Ctrl-C 都会 resolve。
    @objc func exec(_ call: CAPPluginCall) {
        guard let command = call.getString("command"), !command.isEmpty else {
            call.reject("INVALID_ARGUMENT: command is required", "INVALID_ARGUMENT")
            return
        }
        guard capish_shell_pid_wrapper() > 0 else {
            call.reject("NOT_RUNNING: 先 start()（客户机 shell 还没起来）", "NOT_RUNNING")
            return
        }
        let timeoutMs = max(1000, call.getInt("timeoutMs", 30000))
        execCounter += 1
        let id = execCounter
        let collector = ExecCollector(id: id)
        guard ShellSink.shared.begin(collector) else {
            call.reject("BUSY: 另一个 exec() 正在运行；先等它返回", "BUSY")
            return
        }

        // 标记 + 命令 + 退出码标记，一次性写进 shell 的 stdin（pty）。
        // 每个标记后面都带 \n：shell 的 stdout 现在是 tty（行缓冲），
        // 不带换行的 printf 会留在客户机的 stdio 缓冲里，exec 永远等不到结束标记。
        // 用**子 shell** `( ... )` 而不是花括号 `{ ... }`：
        //  - `exec('exit')` 不会杀掉常驻交互 shell（Android 侧也是子 shell 语义）；
        //  - `cd` / `export` 不会泄漏到下一次 exec，两个平台行为一致。
        let wrapped = "printf '\\037B\(id)\\037\\n'; ( \(command) ) ; printf '\\037E\(id):%s\\037\\n' \"$?\"\n"
        let bytes = Array(wrapped.utf8)
        // exec 的包装命令行会被 shell 的行编辑器回显：先登记，让 ShellSink 把它从终端输出里吞掉。
        // （用户自己 write()/sendKey 的输入不登记，所以照常回显。）
        ShellSink.shared.expectEcho(wrapped)
        let written = bytes.withUnsafeBufferPointer { buf -> Int32 in
            guard let base = buf.baseAddress else { return -1 }
            return capish_shell_write_quiet_wrapper(base, Int32(buf.count))
        }
        let started = Date()
        if written < 0 || Int(written) < bytes.count {
            // 半条包装命令可能留在 shell 行编辑器中；发 Ctrl-C 清掉，避免下一次
            // exec 把新命令拼到旧行后面。
            var ctrlC: [UInt8] = [0x03]
            ctrlC.withUnsafeBufferPointer { buf in
                if let base = buf.baseAddress {
                    _ = capish_shell_write_wrapper(base, 1)
                }
            }
            // 一定要把收集器释放掉，否则后续所有 exec 都会一直 BUSY。
            ShellSink.shared.end()
            ShellSink.shared.clearEcho()
            call.reject("WRITE_FAILED: 无法完整写入客户机 shell (\(written)/\(bytes.count) bytes)",
                        "WRITE_FAILED")
            return
        }
        // 事件驱动：**不阻塞任何线程**。
        // 之前用 DispatchQueue.global + wait，在 iSH 的纯 CPU 解释器把全局队列线程饿住时，
        // 120s 的超时回调都跑不到（JS 卡在 exec 上）。这里改成：
        //  - 客户机输出里出现结束标记 -> collector.onFinish(true)
        //  - 超过 timeoutMs            -> collector.timeout()  -> onFinish(false)
        // 两者都在主线程 resolve，只可能触发一次。
        // 定时器放**后台队列**：主线程可能被 guest 的输出/解释器饿住，用 .main 会永远不触发。
        let execQueue = DispatchQueue(label: "capacitorlinux.exec")
        let timer = DispatchSource.makeTimerSource(queue: execQueue)
        timer.schedule(deadline: .now() + .milliseconds(timeoutMs))
        timer.setEventHandler {
            // 超时先发 Ctrl-C：否则前台命令会一直占着控制台，后面的 exec/write 全排在它后面。
            var ctrlC: [UInt8] = [0x03]
            ctrlC.withUnsafeBufferPointer { buf in
                if let base = buf.baseAddress {
                    _ = capish_shell_write_wrapper(base, 1)
                }
            }
            collector.timeout()
        }
        timer.resume()

        collector.onFinish = { ok in
            timer.cancel()
            ShellSink.shared.end()
            ShellSink.shared.clearEcho()
            let durationMs = Int(Date().timeIntervalSince(started) * 1000)
            // 原样返回：是否剥掉控制字符由 JS 门面按 exec 选项/全局开关决定。
            var outText = collector.stdout
            var errText = collector.stderr
            if collector.truncated {
                outText += "\n[capinux: output truncated at 8 MiB]"
            }
            if !ok {
                let interrupted = collector.interrupted
                call.resolve([
                    "code": interrupted ? 130 : -3,
                    "stdout": outText,
                    "stderr": errText,
                    "durationMs": durationMs,
                    "timedOut": !interrupted,
                    "interrupted": interrupted
                ])
                return
            }
            call.resolve([
                "code": collector.code,
                "stdout": outText,
                "stderr": errText,
                "durationMs": durationMs,
                "timedOut": false,
                "interrupted": false
            ])
        }
    }

}


/// 打诊断日志到 **stderr**：`simctl launch --console-pty` 只把 stderr 收进
/// sim-console.log（Swift 的 print() 走 stdout，抓不到），CI 才能看到。
///
/// ⚠️ 必须用 POSIX `fputs` 而不是 `FileHandle.standardError.write(_:)`：
/// 后者在 stderr 不可写时会抛 **NSFileHandleOperationException**（未捕获 → SIGABRT）。
/// 实测就是它把 App 崩掉的（日志里 "Terminating app due to uncaught exception
/// 'NSFileHandleOperationException' ... writeData:"）。fputs 只会静默失败。
private func capishLog(_ message: String) {
    let line = "capish-swift: " + message + "\n"
    line.withCString { _ = fputs($0, stderr) }
    fflush(stderr)

    // 同时写文件：模拟器里 stderr 可能丢行，文件是最可靠的通道（CI 会把它 cat 出来）。
    if let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first {
        let dir = docs.appendingPathComponent("linuxvm")
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let path = dir.appendingPathComponent("swift.log").path
        // 防止长期运行把日志无限写大：超过 1.5MB 就清空重来。
        if let attrs = try? FileManager.default.attributesOfItem(atPath: path),
           let size = attrs[.size] as? Int, size > 1_500_000 {
            try? FileManager.default.removeItem(atPath: path)
        }
        if let fh = FileHandle(forWritingAtPath: path) {
            fh.seekToEndOfFile()
            if let d = line.data(using: .utf8) { fh.write(d) }
            fh.closeFile()
        } else {
            try? line.write(toFile: path, atomically: true, encoding: .utf8)
        }
    }
}


/// 常驻 shell 的输出汇。
///
/// C 侧的回调是全局 C 函数指针（不能捕获上下文），所以经这个单例转发：
/// - 平时 → `consoleOutput` 事件（给终端 UI 用）
/// - `exec()` 期间 → 同时喂给当前收集器（按标记切分 stdout / 退出码）

/// 只让第一个调用者通过的闸门（主线程 resolve 与后台兜底 resolve 竞争时用）。
final class ResolveOnce {
    private let lock = NSLock()
    private var done = false

    func claim() -> Bool {
        lock.lock(); defer { lock.unlock() }
        if done { return false }
        done = true
        return true
    }
}

final class ShellSink {
    static let shared = ShellSink()

    private let lock = NSLock()
    private let utf8Lock = NSLock()
    private var utf8Carry = Data()
    private var collector: ExecCollector?
    private weak var plugin: LinuxPlugin?
    /// 等待从终端输出里吞掉的“输入回显”（exec 的包装命令行）。
    private var pendingEcho = ""

    func attach(plugin: LinuxPlugin) {
        lock.lock(); defer { lock.unlock() }
        self.plugin = plugin
    }

    /// exec 写包装命令行**之前**调用。
    /// busybox 的交互式 ash 自带行编辑器：它把 termios 切成 raw 模式并**自己逐字回显**输入
    /// （不看 ECHO 位），所以这段回显只能在这里过滤。
    /// 回显里可能夹着行编辑器/终端插入的换行，所以这里只记“可见字符”序列，
    /// 匹配时忽略 \r/\n（见 consumeEcho）。
    func expectEcho(_ text: String) {
        lock.lock(); defer { lock.unlock() }
        pendingEcho = text.hasSuffix("\n") ? String(text.dropLast()) : text
    }

    /// 从 payload 里吃掉 pendingEcho 对应的回显；返回剩下的真实输出。
    private func consumeEcho(_ payload: String) -> String {
        let chars = Array(payload)
        let expected = Array(pendingEcho)
        var i = 0
        var j = 0
        while i < chars.count {
            if j < expected.count {
                let ch = chars[i]
                if ch == "\r" || ch == "\n" {
                    // 行编辑器折行 / 回车：属于回显的一部分，吞掉
                    i += 1
                    continue
                }
                if ch == expected[j] {
                    i += 1
                    j += 1
                    continue
                }
            }
            break
        }
        if j == expected.count {
            // 整个回显吃完；同一 chunk 里后面的内容是真正的输出
            pendingEcho = ""
            return String(chars[i...])
        }
        if i == chars.count {
            // 这个 chunk 全是回显的一部分；等下一个 chunk
            pendingEcho = String(expected[j...])
            return ""
        }
        // 对不上（比如用户同时也在输入）：放弃过滤，把剩下的原样放行
        pendingEcho = ""
        return String(chars[i...])
    }

    /// exec 结束（成功/超时/写失败）时清掉还没吃完的回显，避免影响后续输出。
    func clearEcho() {
        lock.lock(); defer { lock.unlock() }
        pendingEcho = ""
    }

    /// 开始一次 exec 的收集；如果已经有一个在跑就返回 false（避免两个 exec 抢同一个 shell）。
    func begin(_ c: ExecCollector) -> Bool {
        lock.lock(); defer { lock.unlock() }
        if collector != nil { return false }
        collector = c
        return true
    }

    /// 用户按了 Ctrl-C/Ctrl-\：立刻结束当前 exec（code 130、interrupted:true），
    /// 和 Android 的 markInterrupt() 语义一致。
    func interruptActiveExec() {
        lock.lock()
        let c = collector
        if c != nil {
            collector = nil
            pendingEcho = ""
        }
        lock.unlock()
        c?.interrupt()
    }

    /// 中止当前 exec（stop/reset 时调用），让等待它的 Promise 立刻以超时形式返回，而不是干等到 timeout。
    func abort() {
        lock.lock()
        let c = collector
        collector = nil
        pendingEcho = ""
        lock.unlock()
        c?.timeout()
    }

    func end() {
        lock.lock(); defer { lock.unlock() }
        collector = nil
    }

    func handle(_ data: String, isStderr: Bool) {
        var payload = data

        lock.lock()
        if !pendingEcho.isEmpty {
            payload = consumeEcho(payload)
        }
        let plugin = self.plugin
        let c = collector
        lock.unlock()

        if payload.isEmpty { return }
        // 与 Android 对齐：exec() 运行期间的输出归 exec 所有，**不再**进 consoleOutput。
        // （否则终端 UI 会把 exec 的输出重复显示，两个平台的语义也不一致。）
        if c == nil, let plugin = plugin {
            DispatchQueue.main.async {
                plugin.emitConsole(data: payload, isStderr: isStderr)
            }
        }
        c?.feed(payload, isStderr: isStderr)
    }

    /// C 回调给的是原始字节。PTY 输出/guest write 都可能把一个 UTF-8 多字节字符
    /// 切到两个 chunk 里；每个 chunk 独立 `String(decoding:)` 会产生 U+FFFD。
    /// 这里保留最后 ≤3 个未完成字节，与下一个 chunk 拼接后再解码。
    func handleBytes(_ data: Data, isStderr: Bool) {
        utf8Lock.lock()
        var combined = utf8Carry
        combined.append(data)
        var decoded: String?
        var consumed = combined.count
        for cut in 0...min(3, combined.count) {
            let prefix = combined.prefix(combined.count - cut)
            if let text = String(data: prefix, encoding: .utf8) {
                decoded = text
                consumed = prefix.count
                break
            }
        }
        if let decoded {
            utf8Carry = Data(combined.suffix(combined.count - consumed))
            utf8Lock.unlock()
            handle(decoded, isStderr: isStderr)
        } else {
            // 真正的非法 UTF-8：按 replacement 解码，不能把 carry 永久卡住。
            let text = String(decoding: combined, as: UTF8.self)
            utf8Carry.removeAll()
            utf8Lock.unlock()
            handle(text, isStderr: isStderr)
        }
    }
}

/// 一次 `exec()` 的收集器：解析 `\x1fB<id>\x1f` / `\x1fE<id>:<code>\x1f` 标记。
final class ExecCollector {
    private let beginMark: String
    private let endMarkPrefix: String
    private let done = DispatchSemaphore(value: 0)
    private let lock = NSLock()
    private var buffer = ""
    private(set) var stdout = ""
    private(set) var stderr = ""
    private(set) var code = -1
    private(set) var started = false
    private(set) var finished = false
    /// 是否是被 Ctrl-C / Ctrl-\ 打断（code 130 的语义）
    /// 输出超过上限被截断（8 MiB）
    private(set) var truncated = false
    private(set) var interrupted = false
    /// 完成（找到结束标记或超时）时回调一次，参数 true=正常结束。
    /// 如果 finish 先于 onFinish 赋值（快速命令/iSH 输出线程），先把结果暂存，
    /// 等 onFinish 安装后再补发，避免 Promise 永远不 settle。
    private var pendingResult: Bool?
    var onFinish: ((Bool) -> Void)? {
        didSet {
            lock.lock()
            let pending = pendingResult
            pendingResult = nil
            let cb = onFinish
            lock.unlock()
            if let pending, let cb {
                cb(pending)
            }
        }
    }

    init(id: Int) {
        beginMark = "\u{1f}B\(id)\u{1f}"
        endMarkPrefix = "\u{1f}E\(id):"
    }

    func feed(_ chunk: String, isStderr: Bool) {
        lock.lock()
        if finished {
            lock.unlock()
            return
        }
        if isStderr {
            // shell 的 stdout/stderr 现在都走同一个 tty（行规程会合并两路），
            // 这里保留分路能力：stderr 不参与标记解析，直接收集。
            if stderr.utf8.count < 8 * 1024 * 1024 {
                stderr += chunk
            } else {
                truncated = true
            }
            lock.unlock()
            return
        }
        buffer += chunk
        // 上限按 **UTF-8 字节** 算；之前用 String.suffix(4M)（Characters），
        // CJK/emoji 可能一个字符占 3–4 字节，8MiB 实际只有 ~2-3M 字符，
        // suffix 永远不裁剪，缓冲区会无限增长（O(n²) 拷贝）。
        if buffer.utf8.count > 8 * 1024 * 1024 {
            let tail = Array(buffer.utf8.suffix(4 * 1024 * 1024))
            buffer = String(decoding: tail, as: UTF8.self)
            truncated = true
        }
        // 结束标记 `\x1fE<id>:<code>\x1f` 可能被拆成多个 chunk：
        // 只有找到前缀**并且**找到结尾的 \x1f 才算完整。
        guard let endRange = buffer.range(of: endMarkPrefix) else {
            lock.unlock()
            return
        }
        let rest = buffer[endRange.upperBound...]
        guard let close = rest.firstIndex(of: "\u{1f}") else {
            lock.unlock()
            return
        }
        let codeStr = String(rest[rest.startIndex..<close])
        code = Int(codeStr.trimmingCharacters(in: .whitespacesAndNewlines)) ?? -1

        // stdout = begin 标记与 end 标记之间的内容。
        // 标记是独占一行写入的（printf '...\n'），所以把 begin 后那个换行去掉，
        // 结果就是干净的命令输出；没有 begin 标记时退回“end 之前的全部内容”。
        let beforeEnd = String(buffer[buffer.startIndex..<endRange.lowerBound])
        if let beginRange = beforeEnd.range(of: beginMark) {
            started = true
            var text = String(beforeEnd[beginRange.upperBound...])
            // ⚠️ Swift 把 "\r\n" 当成**一个** Character（字素簇），
            // 所以这里只能 removeFirst()，不能 removeFirst(2) —— 否则会多吃掉输出的第一个字符。
            if text.hasPrefix("\r\n") || text.hasPrefix("\n") {
                text.removeFirst()
            }
            stdout = text
        } else {
            stdout = beforeEnd
        }

        finished = true
        done.signal()
        if onFinish == nil {
            pendingResult = true
        }
        let cb = onFinish
        lock.unlock()
        cb?(true)
    }

    /// 被用户 Ctrl-C/Ctrl-\ 打断：标记结束并回调（只生效一次）。
    func interrupt() {
        lock.lock()
        if finished { lock.unlock(); return }
        finished = true
        interrupted = true
        code = 130
        if onFinish == nil {
            pendingResult = false
        }
        let cb = onFinish
        lock.unlock()
        cb?(false)
    }

    /// 超时：标记结束并回调（只生效一次）。
    func timeout() {
        lock.lock()
        if finished { lock.unlock(); return }
        finished = true
        if onFinish == nil {
            pendingResult = false
        }
        let cb = onFinish
        lock.unlock()
        cb?(false)
    }

    /// 等结束（或超时）。返回 true 表示正常结束。
    func wait(ms: Int) -> Bool {
        if finished { return true }
        return done.wait(timeout: .now() + .milliseconds(ms)) == .success
    }
}

/// C -> Swift 的全局回调（不能捕获上下文，走单例转发）。
private let capishShellOutput: @convention(c) (UnsafePointer<CChar>?, Int32, Int32) -> Void = { ptr, len, isStderr in
    guard let ptr = ptr, len > 0 else { return }
    let buffer = UnsafeBufferPointer(start: UnsafeRawPointer(ptr).assumingMemoryBound(to: UInt8.self),
                                     count: Int(len))
    ShellSink.shared.handleBytes(Data(buffer: buffer), isStderr: isStderr != 0)
}
