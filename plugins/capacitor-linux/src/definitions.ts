/**
 * capacitor-linux — 在 App 内运行一个**真正的 Linux 虚拟机**。
 *
 * 设计要点（细节见 README）：
 * - Android 用 QEMU（TCG 软件模拟）+ 官方 Alpine 内核/rootfs，全部离线随 APK 分发；
 * - 客户机是独立进程：Linux 崩溃（kernel panic / OOM / 死循环）只杀 QEMU，不连累 App；
 * - 控制台是真实的串口（/dev/ttyAMA0），所以 stdin/stdout/stderr 是**流式**的，
 *   运行中的程序（node、python、vi…）都能正常交互；
 * - `exec()` 在 Android 上走 9p 文件通道（宿主写请求文件、客户机 exec-agent 执行并回写），
 *   与 tty 完全解耦 —— Ctrl-C / 超时都不会把交互 shell 带死；iOS 则用常驻 shell 的标记协议；
 * - 两端都支持：iOS 用进程内的 iSH-ARM64 引擎（realfs，客户机 `/` 就是宿主目录）。
 */

/** VM 生命周期状态。 */
export type LinuxVmState =
  | 'stopped'
  | 'starting'
  | 'running'
  | 'stopping'
  | 'crashed'
  | 'error';

/** `getCapabilities()` 的返回：这台设备/这个平台能不能跑，以及跑的是什么。 */
export interface LinuxApkMirrorOptions {
  /** base 地址，例如 https://mirrors.tuna.tsinghua.edu.cn/alpine */
  url?: string;
  /** 完整 repositories 内容（优先级高于 url） */
  lines?: string[];
}

export interface LinuxApkMirror {
  /** 单行 base 配置时返回它；多行配置或未配置时为 null */
  url: string | null;
  /** 当前配置的行（未配置时为空数组） */
  lines: string[];
  /** 是否已配置（false = 使用出厂默认源） */
  configured: boolean;
}

export interface LinuxApkMirrorResult extends LinuxApkMirror {
  /** 是否已在运行中的客户机里立即应用 */
  applied: boolean;
}

export interface LinuxCapabilities {
  /** 当前平台。 */
  platform: 'android' | 'ios' | 'web';
  /** 是否可用。false 时看 `reasons`。 */
  supported: boolean;
  /** 运行时引擎。Android=`qemu-tcg`，iOS=`ish-arm64`；不支持时是 `none`。 */
  engine: 'qemu-tcg' | 'ish-arm64' | 'none';
  /** 客户机架构。 */
  architecture: string;
  /** 是否直接在本机执行客户机二进制（QEMU 是模拟执行，所以是 false）。 */
  nativeExecution: boolean;
  /** 隔离级别：`process` = 独立进程（崩溃不影响 App）；`none` = 无隔离。 */
  isolation: 'process' | 'none';
  /** 客户机里是否自带 apk 包管理器（Alpine）。 */
  apkAvailable: boolean;
  /**
   * 重启后数据是否保留。
   * - `none`：rootfs 在内存里，重启即恢复初始状态；
   * - `disk`：rootfs/data 落盘（Android `rootfsMode:'disk'`、iOS realfs）；
   * - `data-disk`：只有数据盘落盘（Android 旧写法 `persistent:true`）。
   */
  persistence: 'none' | 'disk' | 'data-disk';
  /** 最低要求（超出时应当先判断 `supported`）。 */
  minimum: {
    /** Android API level。 */
    androidSdk?: number;
    /** 需要的 ABI 列表（当前只有 arm64-v8a）。 */
    abis?: string[];
    /** 建议的最小物理内存（MB）。 */
    deviceRamMb?: number;
    /** iOS 最低版本（iOS 只返回这个）。 */
    iosVersion?: string;
    /** Web 端的最低 WebView/浏览器版本（当前不支持）。 */
    webViewMajor?: number;
  };
  /** 不支持时的原因（人类可读，可直接展示/记录日志）。 */
  reasons: string[];
}

/** VM 与随包运行时（kernel/rootfs/QEMU）的版本信息。 */
export interface LinuxInfo {
  /** 是否支持当前平台。 */
  supported: boolean;
  /** 发行版名（alpine）。 */
  distribution: string;
  /** 发行版版本，例如 `3.23.8`。 */
  distributionVersion?: string;
  /** 客户机内核版本，例如 `6.18.60-0-virt`。 */
  kernelRelease?: string;
  /** QEMU 版本，例如 `1:11.1.3`。 */
  qemuVersion?: string;
  /** 引擎名。 */
  engine: string;
  architecture: string;
  /**
   * rootfs 形态。Android 返回 `ram`（initramfs，解压进内存）或 `disk`；
   * 老版本类型里写的是 `initramfs`，为了兼容两种字符串都保留。
   */
  rootfsMode: 'ram' | 'initramfs' | 'disk';
  /** 是否直接执行客户机二进制（false = 模拟）。 */
  nativeExecution: boolean;
  /** apk 是否可用。 */
  apkAvailable: boolean;
  /** QEMU 可执行文件的绝对路径（在 nativeLibraryDir 里）。 */
  executable: string;
  /** QEMU 可执行文件是否存在（false 通常意味着宿主 App 没开 extractNativeLibs）。 */
  executablePresent: boolean;
  /** 随包运行时是否已解压到 App 私有目录。 */
  runtimeExtracted: boolean;
  /** APK 里是否带了运行时资源（false 说明没跑 `npm run fetch-runtime`）。 */
  runtimeBundled: boolean;
  /** runtimeBundled=false 时的原因。 */
  runtimeError?: string;
  /** kernel 字节数。 */
  kernelBytes?: number;
  /** rootfs 字节数（压缩后）。 */
  rootfsBytes?: number;
  /** QEMU 二进制 + 依赖库字节数。 */
  qemuBytes?: number;
  /** iOS：共享目录是否已挂到客户机 /mnt/host。 */
  shareMounted?: boolean;
  state: LinuxVmState;
}

/** `start()` / `restart()` 的可选项。 */
export interface LinuxStartOptions {
  /** 客户机内存（MB）。默认 1024，范围 256..4096。 */
  memoryMb?: number;
  /** 客户机 vCPU 数。默认 2，范围 1..8。 */
  cpus?: number;
  /**
   * 追加到内核命令行。默认已包含 `console=ttyAMA0 rdinit=/init loglevel=6 panic=1`，
   * 一般只在调试时用（例如加 `initcall_debug`）。
   */
  kernelCmdline?: string;
  /**
   * 等待 `/init` 打印就绪标记的超时（ms），默认 180000。
   * 超时会杀掉 QEMU 并 reject `BOOT_TIMEOUT`。
   */
  bootTimeoutMs?: number;
  /**
   * rootfs 的形态：
   * - `'ram'`（默认）：内核把 `rootfs.cpio` 解压进内存当根，启动快、不占存储；
   *   重启即还原（`apk add` 的包不保留）。
   * - `'disk'`：**整个 rootfs 落到一块 raw ext4 镜像上**——首次启动由客户机自己
   *   `mkfs.ext4` 并从只读的 tar 载荷（`rootfs.tar`，作为 /dev/vdb 挂进去）解包，
   *   之后 `switch_root` 到磁盘。**整块盘都是持久的**：`apk add` 的包、改过的文件、
   *   家目录全部保留；代价是首次启动多花约 1 分钟、占 `diskSizeMb` 存储。
   *
   * iOS 忽略这个参数（永远是 realfs/disk 形态）。
   *
   * 这就是"为什么不能把 rootfs 解压到 App 可写目录再启动"的答案：**能**，
   * 而且 `'disk'` 就是这么做的——注意客户机要的是**块设备/ext4**（QEMU 用 virtio-blk
   * 提供），不是宿主目录；宿主目录那种方案是 9p（可以直接 `getShareDir()` 看到）。
   */
  rootfsMode?: 'ram' | 'disk';
  /**
   * 旧版 Android 持久化开关；等价于 `rootfsMode:'disk'`（仅 Android）。
   * @deprecated 请使用 `rootfsMode:'disk'`。
   */
  persistent?: boolean;
  /**
   * 持久化数据盘大小（MB），默认：`rootfsMode:'disk'` 时 2048，否则 1024。
   * 范围 64..8192。`'ram'` 模式下只有 `persistent:true` 才会用到。
   */
  diskSizeMb?: number;

  /**
   * **仅 iOS**：首次解包所用 rootfs.tar 的路径（默认插件 Resources 里的 rootfs.tar）。
   * 已 boot 后更换路径会被拒绝；一般只在自定义 rootfs 时用。
   */
  rootfsArchivePath?: string;

  /**
   * 端口转发（**仅 Android**）：让宿主机（WebView 所在进程）能访问客户机里的服务。
   * 格式 `"8080:80,2222:22"`，含义是 `宿主端口:客户机端口`，只绑 127.0.0.1。
   *
   * 例：客户机里 `python3 -m http.server 8000`，然后
   * `start({ forwardPorts: '8080:8000' })` → 宿主 `http://127.0.0.1:8080` 就能访问。
   *
   * **仅 Android**：iOS 请在启动后用 `setPortForward({ hostPort, guestPort })` 建规则
   * （iOS 侧是宿主进程内的 TCP 代理，支持 enable/disable/remove）。
   */
  forwardPorts?: string;
}

/** `getStatus()` 的返回。 */
export interface LinuxStatus {
  state: LinuxVmState;
  /**
   * `running` 在 Android = state 为 starting/running/stopping；iOS 旧版只表示
   * shell pid > 0（starting 时为 false）。跨平台判断请优先看 `state`。
   */
  running: boolean;
  /** QEMU 进程 pid（Android 当前不返回；保留字段兼容）。 */
  pid?: number;
  /** 启动时刻（Unix ms）。 */
  startedAt?: number;
  /** 已运行时长（ms）。 */
  uptimeMs?: number;
  /** 进程退出码（退出后才有）。 */
  exitCode?: number;
  memoryMb: number;
  cpus: number;
  /** 控制台设备（客户机内部路径）。 */
  consoleTty: string;
  /** stderr 侧信道设备（客户机内部路径）。 */
  stderrTty: string;
  /** 当前是否挂着持久化数据盘。 */
  persistence?: 'none' | 'disk' | 'data-disk';
  /** 客户机 rootfs 形态（Android 有值，iOS 为 `disk`）。 */
  rootfsMode?: string;
  /** 当前端口转发规则（iOS/Android 都返回）。 */
  forwardPorts?: string;
  /** 客户机 shell 的 pid（iOS；Android 通常没有）。 */
  shellPid?: number;
  /** 当前端口转发规则（iOS/Android 都返回）。 */
  portForwards?: LinuxPortForwardRule[];
  /** 宿主侧共享目录（客户机 `/mnt/host`）。 */
  shareDir?: string;
  /** 客户机里的共享目录挂载点。 */
  guestShareDir?: string;
  /** 持久化数据盘镜像的字节数（`persistence:'disk'` 时）。 */
  diskBytes?: number;
  /** 上一次错误。 */
  lastError?: string;
}

/** `write()` 的参数。 */
/** `write()` 的返回值（两端原生都返回实际写入的字节数）。 */
export interface LinuxWriteResult {
  written: number;
}

/** `sendKey()` 的返回值（= 单键字节数 × repeat）。 */
export interface LinuxSendKeyResult {
  written: number;
}

export interface LinuxWriteOptions {
  /** 要写到客户机 stdin 的内容。 */
  data: string;
  /** 编码：`utf8`（默认）或 `base64`（二进制安全）。 */
  encoding?: 'utf8' | 'base64';
}

/**
 * `sendKey()` 支持的按键名。
 *
 * - `ctrl+a` … `ctrl+z`：终端控制字符（Ctrl-C = `0x03`、Ctrl-D = `0x04`、
 *   Ctrl-Y = `0x19`（readline 的 yank）、Ctrl-Z = `0x1a` …），
 *   这些是**真正的**控制字节：客户机 tty 会把 Ctrl-C 变成 SIGINT 交给前台进程组，
 *   所以能中断 `sleep`/`node`/`cat` 这类正在运行的程序；
 * - `f1` … `f12` 是 xterm 标准序列（F1–F4 = `ESC OP…OS`，F5–F12 = `ESC[15~…24~`）；
 * - `pause` / `break` 没有统一序列，插件约定：pause = `0x13`（Ctrl-S/XOFF），
 *   break = `0x03`（Ctrl-C/SIGINT，和 Windows 控制台的 Break 语义一致）；
 * - 光标/编辑键是 xterm 序列（`ESC[A` 一类），客户机 `TERM=xterm-256color`；
 * - `enter` 发的是 `\r`（CR，就是真实终端回车发的东西，客户机 `ICRNL` 会转成 `\n`）。
 */
export type LinuxKeyName =
  | 'ctrl+a'
  | 'ctrl+b'
  | 'ctrl+c'
  | 'ctrl+d'
  | 'ctrl+e'
  | 'ctrl+f'
  | 'ctrl+g'
  | 'ctrl+h'
  | 'ctrl+i'
  | 'ctrl+j'
  | 'ctrl+k'
  | 'ctrl+l'
  | 'ctrl+m'
  | 'ctrl+n'
  | 'ctrl+o'
  | 'ctrl+p'
  | 'ctrl+q'
  | 'ctrl+r'
  | 'ctrl+s'
  | 'ctrl+t'
  | 'ctrl+u'
  | 'ctrl+v'
  | 'ctrl+w'
  | 'ctrl+x'
  | 'ctrl+y'
  | 'ctrl+z'
  | 'enter'
  | 'tab'
  | 'shift+tab'
  | 'backspace'
  | 'escape'
  | 'space'
  | 'pause'
  | 'break'
  | 'up'
  | 'down'
  | 'left'
  | 'right'
  | 'home'
  | 'end'
  | 'pageup'
  | 'pagedown'
  | 'insert'
  | 'delete'
  | 'f1'
  | 'f2'
  | 'f3'
  | 'f4'
  | 'f5'
  | 'f6'
  | 'f7'
  | 'f8'
  | 'f9'
  | 'f10'
  | 'f11'
  | 'f12'
  | (string & {});

/** `getShareDir()` 的返回：宿主目录 ↔ 客户机挂载点。 */
export interface LinuxShareDir {
  /**
   * 宿主侧目录（App 私有目录里，绝对路径）。
   *
   * 把文件放进这里，客户机里 `/mnt/host` 就能直接看到；反过来客户机里
   * `cp /root/a /mnt/host/` 之后，宿主也能读到。
   */
  hostPath: string;
  /** 客户机里的挂载点（`/mnt/host`）。 */
  guestPath: string;
  /** 宿主目录是否已创建。 */
  exists: boolean;
  /** VM 是否在运行且共享目录已挂载。 */
  available: boolean;
  /** 共享目录是否真的挂载成功（iOS 新增；Android 恒为 true/缺省）。 */
  mounted?: boolean;
  /** 宿主目录里的条目数（方便快速确认写进去了）。 */
  hostEntries?: number;
  /** 提示/排错信息。 */
  note?: string;
}

/** `sendKey()` 的参数。 */
export interface LinuxSendKeyOptions {
  /** 按键名（见 `LinuxKeyName`，大小写不敏感）。 */
  key: LinuxKeyName;
  /** 连续发送次数，默认 1，范围 1..100（例如 `{ key: 'down', repeat: 5 }`）。 */
  repeat?: number;
}

/** 一条端口转发规则：宿主 loopback → 客户机 loopback。 */
export interface LinuxPortForwardRule {
  /** 宿主侧监听端口（只绑定 127.0.0.1）。 */
  hostPort: number;
  /** 客户机里的目标端口（127.0.0.1）。 */
  guestPort: number;
  /** 期望是否启用（stop 后规则保留，所以可能 enabled=true 但 active=false）。 */
  enabled: boolean;
  /** 当前是否真的有监听/转发在生效。 */
  active?: boolean;
}

/** `setPortForward()` 的参数。 */
export interface LinuxPortForwardOptions {
  hostPort: number;
  guestPort: number;
  /** 默认 true。 */
  enabled?: boolean;
}

/** `setPortForwardEnabled()` 的参数。 */
export interface LinuxSetPortForwardEnabledOptions {
  hostPort: number;
  enabled: boolean;
}

/** `listPortForwards()` 的返回。 */
export interface LinuxPortForwardList {
  forwards: LinuxPortForwardRule[];
}

/** `exec()` 的参数。 */
/** `reset()` 的参数：选择要清掉哪些东西。 */
export interface LinuxResetOptions {
  /** 删掉持久化磁盘镜像（`rootfsMode:'disk'` 的数据）；默认 true。 */
  deleteDisk?: boolean;
  /** 删掉解包出来的 rootfs（下次 start 会重新解包）；默认 false（保留，省时间）。 */
  deleteRootfs?: boolean;
}

/** `reset()` 的结果。 */
export interface LinuxResetResult {
  /** 实际删掉的路径。 */
  deletedPaths: string[];
  /** 释放的字节数（近似）。 */
  freedBytes: number;
  /** 复位后的状态。 */
  state: LinuxVmState;
}

export interface LinuxExecOptions {
  /** 在客户机里执行的 shell 命令（可以包含引号、换行、管道等）。 */
  command: string;
  /**
   * 超时（ms），默认 30000。
   * - Android：超时会创建 kill 文件杀整组（不向 tty 写 Ctrl-C），返回 `timedOut:true`；
   * - iOS：超时会向控制台发 Ctrl-C，返回 `timedOut:true`。
   * 超时不会强杀宿主侧执行线程。
   */
  timeoutMs?: number;
}

/** `exec()` 的返回。 */
export interface LinuxExecResult {
  /**
   * 命令退出码（被 Ctrl-C 中断时为 130）。
   * 超时：iOS -3、Android -1（看 `timedOut`）；Android 输出超限为 -2（看 `truncated`）。
   */
  code: number;
  /** 标准输出（Android/iOS 都保留原始 ANSI 控制序列）。 */
  stdout: string;
  /** 标准错误（Android 来自独立 err 文件；iOS 的 pty 合并到 stdout，通常为空）。 */
  stderr: string;
  /** 耗时（ms）。 */
  durationMs: number;
  /** 是否超时。 */
  timedOut: boolean;
  /**
   * 是否被 `sendKey('ctrl+c')` / `write('\u0003')` 中断。
   *
   * 为什么需要这个字段：shell 在前台任务被 SIGINT 杀掉后会**中止整条命令列表**，
   * `exec()` 的结束标记因此永远不会打印。插件检测到这个情况会立即返回
   * （`code: 130`、`interrupted: true`），而不是干等到超时。
   */
  interrupted: boolean;
  /** Android：输出超过宿主上限（每流 8 MiB，总计 16 MiB）被截断。 */
  truncated?: boolean;
  /**
   * 是否因为 `stop()`（VM 停止）而被中止。
   * Android 会立刻返回并置 true（code=-1、timedOut=false）；
   * iOS 停止时同样是立即返回，但以 `timedOut:true` 表示。
   */
  aborted?: boolean;
}

/** `consoleOutput` 事件的 payload。 */
export interface LinuxConsoleEvent {
  /**
   * 这一块输出（UTF-8 解码后的**原始**终端文本）。
   *
   * 带 `ESC[31m`、`ESC[2J`、`\r`、退格等控制序列，可以直接 `term.write(ev.data)`；
   * 要纯文本请用 `capacitor-linux/utils` 的 `ansiStrip()` / `AnsiStreamFilter`。
   */
  data: string;
  /** Android: stdout=控制台(ttyAMA0)，stderr=侧信道(ttyAMA1)；iOS pty 合并，通常是 stdout。 */
  stream: 'stdout' | 'stderr';
}

/** `vmState` 事件的 payload。 */
export interface LinuxStateEvent {
  state: LinuxVmState;
  /** 附加说明（错误原因等）。 */
  detail?: string | null;
}

/** `vmExited` 事件的 payload。 */
export interface LinuxExitEvent {
  /** 进程退出码。 */
  code: number;
  /** 运行时长（ms）。 */
  uptimeMs: number;
  /** 是否是调用方主动 stop() 导致的退出。 */
  requested: boolean;
  /** `requested` / `guest-exit` / `engine-exit`。 */
  reason: string;
}

/** `engineLog` 事件的 payload：QEMU 自己的 stderr（不是客户机输出）。 */
export interface LinuxEngineLogEvent {
  line: string;
}

export interface LinuxPlugin {
  /**
   * 这台设备能不能跑，跑的是什么引擎，最低要求是什么。
   * 不启动 VM、不读资产，很快。
   */
  getCapabilities(): Promise<LinuxCapabilities>;

  /** 运行时版本信息（Alpine/kernel/QEMU/体积）与当前状态。 */
  getInfo(): Promise<LinuxInfo>;

  /** 当前状态（pid/运行时长/退出码等）。 */
  getStatus(): Promise<LinuxStatus>;

  /**
   * 启动 VM。首次调用会先把 kernel/rootfs 解压到 App 私有目录（约 15MB，几百毫秒），
   * 然后启动 QEMU 并等待 `/init` 打印就绪标记（真机 TCG 大约 10–20 秒）。
   */
  start(options?: LinuxStartOptions): Promise<LinuxStatus>;

  /** 关机：先尝试 `poweroff -f`，8 秒没退出就杀进程。`force: true` 直接杀。 */
  stop(options?: { force?: boolean }): Promise<LinuxStatus>;

  /** 停止（如果在跑）再启动。 */
  restart(options?: LinuxStartOptions): Promise<LinuxStatus>;

  /**
   * 宿主与客户机之间的共享目录。
   *
   * 这是"和 Linux 交换文件"的官方通道：rootfs 本体是 initramfs（在内存里），
   * 宿主上并没有一份可写的 rootfs 目录，所以插件给了一个**双向共享目录**——
   * 宿主放进去的文件，客户机 `/mnt/host` 立即可见；客户机写进去的文件，宿主也能读。
   * 实现是 9p（QEMU `-virtfs` + 客户机 9p 模块），不是拷贝，两边看到的是同一份数据。
   */
  getShareDir(): Promise<LinuxShareDir>;

  /**
   * 设置/更新一条端口转发：宿主 `127.0.0.1:hostPort` → 客户机 `127.0.0.1:guestPort`。
   *
   * - 只绑定宿主 loopback，不暴露到局域网；
   * - 需要先 `start()`（VM 正在运行）；
   * - 重复设置同一个 `hostPort` 会覆盖旧规则；
   * - `enabled` 默认 true；之后可用 `setPortForwardEnabled()` 单独开关。
   *
   * Android 走 QEMU user-net 的 hostfwd（QEMU monitor 动态增删）；
   * iOS 用宿主侧 TCP 代理转发到 iSH 的 guest loopback。
   */
  /**
   * 设置 apk 源（国内镜像可改善 `apk add` 的网络耗时）。
   *
   * - `url`：base 地址，客户机自动展开成 `<base>/v<major.minor>/main` 与 `.../community`
   * - `lines`：完整的多行 repositories 内容
   * - 两者都不传：恢复出厂默认源
   *
   * 配置持久化（Android 在 9p 共享目录、iOS 在 Documents/linuxvm），
   * ram / disk 两种模式重启后都生效；VM 运行中立即生效。
   */
  setApkMirror(options?: LinuxApkMirrorOptions): Promise<LinuxApkMirrorResult>;

  /** 读当前 apk 源配置（不会访问客户机）。 */
  getApkMirror(): Promise<LinuxApkMirror>;

  setPortForward(options: LinuxPortForwardOptions): Promise<LinuxPortForwardRule>;

  /** 开启/关闭一条已存在的端口转发规则。 */
  setPortForwardEnabled(options: LinuxSetPortForwardEnabledOptions): Promise<LinuxPortForwardRule>;

  /**
   * 删除一条规则（同时停止监听）。
   *
   * 返回 `removed`：`1` = 确实删掉了一条；`0` = 本来就没有这条规则
   *（不会像旧版那样“返回成功但端口仍在”）。
   */
  removePortForward(options: { hostPort: number }): Promise<{ removed: number }>;

  /** 列出当前规则（按 hostPort 排序）。 */
  listPortForwards(): Promise<LinuxPortForwardList>;

  /** 往客户机 stdin 写数据（相当于在终端里敲键盘）。 */
  write(options: LinuxWriteOptions): Promise<LinuxWriteResult>;

  /**
   * 发送一个"特殊键"，例如 Ctrl-C / Ctrl-D / 方向键 / F1。
   *
   * 与 `write({ data: '\u0003' })` 等价，但把终端控制序列集中在一处：
   * Ctrl-C 发的是真正的 `0x03`，客户机 tty 会据此给前台进程组发 SIGINT
   * （所以能中断正在运行的程序）；方向键发 xterm 的 `ESC[A` 一类序列。
   */
  sendKey(options: LinuxSendKeyOptions): Promise<LinuxSendKeyResult>;

  /**
   * 在客户机里执行一条命令并拿到**完整的** stdout/stderr。
   *
   * 实现（两端不同）：
   * - **Android**：9p 文件通道 —— 宿主写 `req-<id>`，客户机 `/run/exec-agent.sh`
   *   在子 shell 里执行并把 `out`/`err`/`code` 写回。与 tty 完全解耦，所以
   *   Ctrl-C / 超时不会卡死后续 exec；命令输出**不会**进 `consoleOutput`。
   * - **iOS**：常驻交互 shell 里用标记协议执行，命令跑在子 shell 里
   *   （`exit` 不会杀掉常驻 shell，`cd`/`export` 也不会泄漏到下一次）。
   *
   * 同一时刻只允许一个 exec（Android 排队、iOS 直接 `BUSY`）。
   * 中断：`sendKey('ctrl+c')` / `write('\u0003')` → `{code:130, interrupted:true}`。
   */
  exec(options: LinuxExecOptions): Promise<LinuxExecResult>;

  /**
   * 删除 / 重建虚拟机：先停机，再按需清掉持久化磁盘与解包出来的 rootfs。
   * 下次 `start()` 会得到一台"全新"的机器（磁盘重新 mkfs、rootfs 重新解包）。
   *
   * - Android：`deleteDisk` 删 `files/linuxvm/disk.img`（默认 true）；
   *   `deleteRootfs` 删 `files/linuxvm/alpine/`（默认 false）。
   * - iOS：`deleteDisk` 清 `boot.log` 等运行时产物；`deleteRootfs` 删 `Documents/linuxvm/ish-root`
   *   和 `.rootfs-ok` 标记（默认 false）。
   */
  reset(options?: LinuxResetOptions): Promise<LinuxResetResult>;

  /**
   * 客户机控制台输出（流式，**原始**控制序列，不过滤）。
   *
   * ```ts
   * const h = await Linux.addListener('consoleOutput', (ev) => term.write(ev.data));
   * // 纯文本展示：用 capacitor-linux/utils 的 ansiStrip / AnsiStreamFilter
   * ```
   */
  addListener(
    eventName: 'consoleOutput',
    listenerFunc: (event: LinuxConsoleEvent) => void,
  ): Promise<import('@capacitor/core').PluginListenerHandle>;

  /** VM 状态变化。 */
  addListener(
    eventName: 'vmState',
    listenerFunc: (event: LinuxStateEvent) => void,
  ): Promise<import('@capacitor/core').PluginListenerHandle>;

  /** VM 进程退出（崩溃也能收到）。 */
  addListener(
    eventName: 'vmExited',
    listenerFunc: (event: LinuxExitEvent) => void,
  ): Promise<import('@capacitor/core').PluginListenerHandle>;

  /** QEMU 引擎日志（排错用）。 */
  addListener(
    eventName: 'engineLog',
    listenerFunc: (event: LinuxEngineLogEvent) => void,
  ): Promise<import('@capacitor/core').PluginListenerHandle>;

  /**
   * 同步取出 `Linux` 对象（其它插件用的是 registerPlugin 返回的 proxy，
   * Capacitor 内部把插件实例挂在 proxy 上）。
   */
  /** 移除某个事件的全部监听器（桥内置）。 */
  removeAllListeners(): Promise<void>;
}
