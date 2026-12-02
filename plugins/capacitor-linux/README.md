# capacitor-linux

在 Capacitor App 里跑一个**真正的 Linux 虚拟机**：官方 Alpine 内核 + 官方 minirootfs，
由 QEMU（TCG 软件模拟）在 App 的沙箱里执行。内核、rootfs、QEMU 全部随 APK 离线分发，
**启动不需要网络**；客户机是独立进程，**Linux 崩溃不会连累 App**。

- Android：✅ 真机实测（Alpine 3.23.8 / kernel 6.18.65 / QEMU 11.1.3，arm64）
- iOS：✅ 模拟器实测可用（iSH-ARM64 引擎：boot / 常驻 PTY shell / `exec` / `write` / `sendKey` 全部打通；**是 Android 的功能子集**，差异见第 7 节）
- Web：❌ 不支持（会返回明确的 `UNSUPPORTED_PLATFORM`）

**最低兼容版本**：Android **7.0（API 24）+ arm64-v8a**；iOS 声明为 **15.0**（`Package.swift` 的
`platforms: [.iOS(.v15)]`，与 Capacitor 8 一致）；已在 iOS 26.5 模拟器（Apple Silicon + Xcode 26.6）跑通，
真机尚未回归。

- API 24 不是拍脑袋定的：随包的 QEMU 二进制自己的 `.note.android.ident` 里写的是
  `minSdkVersion = 24`（`llvm-readelf -n` 可查），而插件里所有 `Process#isAlive()` /
  `destroyForcibly()` / `waitFor(long, TimeUnit)` 这类 **API 26+** 的方法都已经换成兼容实现
  （`LinuxVm.isAlive()` / `waitForTimeout()` / 反射 `destroyForcibly`）。
- **只支持 arm64-v8a**：没有 32 位（armeabi-v7a）的 QEMU 可用，所以 Android 7 的 32 位机型
  （很老的设备）跑不了；插件会在 `getCapabilities()` 里如实返回 `supported:false` + 原因。
- 实测机是 Android 10（API 29），API 24/25 只有静态推导（没有相应真机），这点在
  [已知限制](#8-已知限制) 里也写了。

```ts
import { Linux } from 'capacitor-linux';

const caps = await Linux.getCapabilities();
if (!caps.supported) console.log(caps.reasons);

await Linux.addListener('consoleOutput', (e) => term.write(e.data)); // 流式 stdout
await Linux.addListener('consoleOutput', (e) => {
  if (e.stream === 'stderr') logs.write(e.data);                     // 流式 stderr（独立通道）
});

await Linux.start();                       // 引导 Alpine，真机约 17~19 秒
await Linux.write({ data: 'apk add python3\n' });   // 相当于在终端里敲键盘
const r = await Linux.exec({ command: 'python3 -V' }); // stdout/stderr 分开返回
await Linux.stop();
```

---

## 1. 六个需求的实现情况

| # | 需求 | 结论 | 实现方式 |
|---|---|---|---|
| 1 | 小巧的 Linux 发行版 | ✅ | **Alpine 3.23.8**（minirootfs 压缩后 4.0MB）。换成 Debian/Ubuntu 也能跑，代价是 rootfs 变大（见[换发行版](#换发行版)） |
| 2 | 流式 stdin/stdout/stderr | ✅ | 客户机控制台是真实的 PL011 串口（`/dev/ttyAMA0`），字节级流式；stderr 走第二条串口（`/dev/ttyAMA1`），所以两条流**不混**。不是"命令结束才返回" |
| 3 | 能操作运行中的进程 | ✅ | 控制台是真 tty，`write()` 的字节直接进 tty；`node` / `python` / `vi` 这种交互式程序都能正常收输入、实时出输出。配套 `sendKey({key:'ctrl+c'})` 发终端控制序列（Ctrl-C 会真的给前台进程组发 SIGINT） |
| 4 | 便于后续修改/扩展/升级 | ✅ | 版本全部固定在 `runtime.lock.json`；`scripts/fetch-linux-runtime.py` 一条命令重建运行时；`scripts/vm/init.sh` 是客户机 init（可直接改）；ELF 改名/打补丁、串口布局、QEMU 参数都在代码里有注释 |
| 5 | Linux 崩溃不连累 App | ✅（Android） | QEMU 是**独立进程**；客户机 kernel panic → QEMU 退出 → 插件发 `vmExited`、状态变 `crashed`，App 继续运行（真机实测：panic 后重新 `start()` 立刻恢复）。**iOS 不是这个模型**：iSH 在 App 进程内跑，见第 7 节 |
| 6 | Web 可以不做；Android/iOS 用原生、不要 wasm | ✅ | Android 用原生 QEMU；iOS 用原生 iSH-ARM64（AArch64 客户机，与 Android 用同一份 Alpine rootfs），两端都不需要 wasm，见第 7 节 |

另外两个后续追加的能力：

| 需求 | 实现 |
|---|---|
| **和 rootfs 交换文件** | `getShareDir()`：宿主目录 ↔ 客户机 `/mnt/host`（Android 用 9p over virtio；iOS 用 realfs 挂载）。双向、实时、不是拷贝。见 [API](#46-getsharedir) |
| **rootfs 持久化** | `start({ rootfsMode: 'disk' })`：**整个 rootfs 落到一块 raw ext4 镜像**（App 私有目录里），客户机首次启动自己 `mkfs.ext4` + 从只读 tar 载荷解包 + `switch_root` 到磁盘 → `apk add` 的包、改过的文件、家目录全都保留（实测重启后 `file-5.46` 还在）。见 [rootfs 落盘](#47-rootfs-落盘--持久化start-rootfsmode-disk) |

### 为什么 Android 上"原生"只能是 QEMU 模拟

Android 10（API 29）起，`untrusted_app` 域在 SELinux 里**只允许 `execve` 标了 `apk_data_file` 的文件**，
也就是 `nativeLibraryDir`（APK 安装时解压的原生库目录）。App 自己解压到 `filesDir` 的 ELF
**不能 `execve`**（报 `EACCES`，而且因为 `dontaudit`，`dmesg`/logcat 里看不到拒绝记录）。
这就是 Termux/proot 一类方案必须把 `targetSdk` 停在 28 的原因。

QEMU 不受这条限制：客户机的指令由 QEMU 解释执行，**客户机里的程序从来不需要在 Android 上 `execve`**；
QEMU 自己在 `nativeLibraryDir` 里，`execve` 是允许的。附带好处是拿到了真正的内核隔离。

（真机实测：预编译的 Termux `qemu-system-aarch64-headless` 从 `nativeLibraryDir` 直接 exec 成功。）

---

## 2. 架构

```
┌──────────────────────────── WebView (JS) ────────────────────────────┐
│  Linux.start/write/exec  ·  consoleOutput / vmState / vmExited 事件   │
└───────────────────────────────┬──────────────────────────────────────┘
                     Capacitor 桥（JSON，事件 notifyListeners）
┌───────────────────────────────┴──────────────────────────────────────┐
│ LinuxPlugin（线程调度）  →  LinuxVm（生命周期 / 串口 / exec 协议）     │
│                                                                      │
│ ProcessBuilder ── execve ──► nativeLibraryDir/libqemu-system-aarch64.so
│        │                            │                                │
│        ├─ unix socket ttyAMA0.sock ─┤ 客户机 /dev/ttyAMA0 = 控制台     │
│        └─ unix socket ttyAMA1.sock ─┘ 客户机 /dev/ttyAMA1 = stderr 侧信道
└──────────────────────────────────────────────────────────────────────┘
                                     │
┌────────────────────────────────────┴─────────────────────────────────┐
│ QEMU (TCG, 独立进程)   -M virt -cpu max -m 1024 -smp 2               │
│   kernel = assets/linux/kernel（Alpine vmlinuz-virt 6.18.60）         │
│   rootfs = assets/linux/rootfs.cpio（离线 initramfs，6.3MB，含 e2fsprogs）│
│   网络   = -netdev user (SLIRP)  → 客户机 10.0.2.15/24，NAT 到宿主     │
│                                                                      │
│   Alpine 3.23.8：busybox + musl + apk + openrc，writable tmpfs root   │
│   /init：挂 proc/sys/dev → insmod 5 个 virtio 模块 → 配 SLIRP 网卡     │
│          → 打印 "capinux: ready" → 循环保持 root shell（setsid -c）    │
└──────────────────────────────────────────────────────────────────────┘
```

**为什么 rootfs 用 initramfs（cpio.gz）而不是磁盘镜像**：内核直接把 cpio 解到 RAM 里当 rootfs，
不需要 `mkfs`、不需要 loop 设备、不需要任何 root 权限，构建侧也不用 Linux 工具链
（构建脚本是纯 Python，Windows 上也能跑）。代价是**重启即还原**（见[已知限制](#8-已知限制)）。

**为什么两个串口**：一个 tty 上 stdout/stderr 天然合并（跟真实终端一样）。为了满足"stdout/stderr
分别流式返回"，第二条 16550 串口专门承载 stderr：`exec()` 把命令的 fd 2 重定向到 `/dev/ttyAMA1`，
插件从对应 socket 读取，两条流各带唯一标记，互不污染。

---

## 3. 安装与构建

### 3.1 宿主 App 必须做的事

1. **开启原生库解压**（否则 `nativeLibraryDir` 里没有 QEMU 可执行文件，`start()` 会返回
   `ENGINE_MISSING`）：

   ```gradle
   // android/app/build.gradle
   android {
       packaging {
           jniLibs {
               useLegacyPackaging = true   // -> AndroidManifest 的 android:extractNativeLibs="true"
           }
       }
   }
   ```

2. **生成运行时资源**（33MB 下载一次，产物不入库）：

   ```bash
   cd plugins/capacitor-linux
   python3 scripts/fetch-linux-runtime.py     # 产物在 plugins/capacitor-linux/runtime/
   ```

3. 然后照常构建：

   ```bash
   npm run build:plugins     # 本仓库约定：建 App 前先建插件
   npx cap sync android
   npm run android:deploy -- -Device <serial>
   ```

### 3.2 运行时资源是怎么来的（`scripts/fetch-linux-runtime.py`）

| 产物 | 来源 | 校验 |
|---|---|---|
| `assets/linux/kernel` | Alpine `linux-virt` 6.18.65 apk 里的 `boot/vmlinuz-virt`（10.4MB） | sha256 固定 |
| `assets/linux/rootfs.cpio` | Alpine 官方 `alpine-minirootfs-3.23.8-aarch64.tar.gz` + `scripts/vm/init.sh` + 13 个 `.ko` + e2fsprogs 等 6 个 `.apk` 的内容 | 构建后跑 `cpio-lint.py` 自检 |
| `jniLibs/arm64-v8a/libqemu-system-aarch64.so` | Termux 的 `qemu-system-aarch64-headless` 11.1.3（bionic/arm64 构建） | 仓库 index 里的 SHA256 |
| `jniLibs/arm64-v8a/lib*.so` | 上述 QEMU 的 `DT_NEEDED` 传递闭包（共 69 个库） | 逐个解析 ELF 校验，缺一个就报错 |

脚本里有两个**踩过的坑**，改脚本前务必知道：

1. **`jniLibs` 只打包 `lib*.so` 名字的文件**。`libz.so.1`、`libglib-2.0.so.0` 这类带版本号的库会被
   AGP **静默丢掉**，APK 里没有、运行时 `CANNOT LINK EXECUTABLE: library "libz.so.1" not found`。
   解决：`jni_name()` 把 `X.so.N` **同长度**改名为 `X_N.so`（`libz.so.1` → `libz_1.so`），
   然后用 `elf_rename_deps()` 就地改写所有 ELF 的 `DT_NEEDED`/`DT_SONAME` 字符串
   （长度不变才能原地改，否则会破坏动态段）。
2. **AAPT 会把 assets 里 `*.gz` 的扩展名去掉**（`rootfs.cpio.gz` → `rootfs.cpio`）。所以产物就叫
   `rootfs.cpio`（内容仍是 gzip，内核按 magic 识别），并且 Java 侧**从 manifest 读资产名**，
   不写死文件名。

另外 `build-initramfs.py` 必须按"目录 → 符号链接 → 文件"的顺序写 cpio：内核的 initramfs 解包器
**不跟随符号链接**，如果某个条目比它的父目录先出现、而父目录后面又是符号链接（Alpine 的 `/lib` 就是），
那个子树会被**静默丢弃**——表现为"APK 里有文件、客户机里没有"。`cpio-lint.py` 就是为这个坑写的，
`fetch-linux-runtime.py` 每次构建都会跑它，有问题直接失败。

---

## 4. API

所有方法都是 Promise。事件用 `addListener`（Capacitor 桥内置）。

### 4.1 `getCapabilities()`

```ts
interface LinuxCapabilities {
  platform: 'android' | 'ios' | 'web';
  supported: boolean;              // false 时看 reasons
  engine: 'qemu-tcg' | 'none';
  architecture: string;            // 'aarch64'
  nativeExecution: boolean;        // false：客户机是模拟执行
  isolation: 'process' | 'none';   // process = 崩溃不影响 App
  apkAvailable: boolean;           // 客户机自带 apk 包管理器
  persistence: 'none' | 'disk';    // 当前 none：重启还原
  minimum: {
    androidSdk?: number;           // 24
    abis?: string[];               // ['arm64-v8a']
    deviceRamMb?: number;          // 建议 2048（VM 默认占 1GB）
    webViewMajor?: number;
  };
  reasons: string[];
}
```

### 4.2 `start(options?)` → `LinuxStatus`

| 参数 | 类型 | 默认 | 说明 |
|---|---|---|---|
| `memoryMb` | number | 1024 | 客户机内存，256~4096 |
| `cpus` | number | 2 | 客户机 vCPU 数，1~8 |
| `kernelCmdline` | string | – | 追加到内核命令行（默认 `console=ttyAMA0 rdinit=/init loglevel=6 panic=1`） |
| `bootTimeoutMs` | number | 180000 | 等 `capinux: ready` 的超时；超时会杀 QEMU 并 reject `BOOT_TIMEOUT` |

首次 `start()` 会先把 kernel/rootfs 解压到 `files/linuxvm/alpine/`（约 15MB，几百毫秒，
用 sha256 戳记判断是否需要重新解压，所以升级运行时后会自动重解压）。

### 4.3 `stop({ force? })` / `restart(options?)`

`stop()` 先往控制台写 `poweroff -f`，8 秒不退出就杀进程；`force: true` 直接杀。
（`stop()` 走独立的 I/O 线程，不会排在正在阻塞的 `exec()` 后面。）

### 4.4 `write({ data, encoding? })`

往客户机 stdin 写字节。`encoding: 'utf8' | 'base64'`（默认 utf8，base64 可传二进制）。
这就是"键盘输入"：`write({ data: 'ls\n' })`、给 `read`/`input()`/REPL 喂数据都靠它。

#### 特殊键：`sendKey({ key, repeat? })`

终端控制序列集中在一处，等价于 `write({ data: '\u0003' })` 但更好用：

```ts
await Linux.sendKey({ key: 'ctrl+c' });          // 0x03 -> 客户机 tty 给前台进程组发 SIGINT
await Linux.sendKey({ key: 'ctrl+d' });          // 0x04 -> EOF
await Linux.sendKey({ key: 'ctrl+y' });          // 0x19 -> readline yank
await Linux.sendKey({ key: 'f5' });              // ESC[15~
await Linux.sendKey({ key: 'up', repeat: 3 });   // ESC[A x3（xterm 序列）
await Linux.sendKey({ key: 'tab' });             // 命令补全
```

| 分组 | 键名 |
|---|---|
| 控制键 | `ctrl+a` … `ctrl+z`（终端控制字符：Ctrl-C=0x03、Ctrl-D=0x04、Ctrl-Y=0x19(yank)、Ctrl-Z=0x1a、Ctrl-L=0x0c…） |
| 编辑键 | `enter`(CR)、`tab`、`shift+tab`、`backspace`(0x7f)、`escape`、`space` |
| 光标/翻页 | `up` `down` `left` `right` `home` `end` `pageup` `pagedown` `insert` `delete` |
| 功能键 | `f1` … `f12`（xterm 序列：F1–F4=`ESC O P…S`，F5–F12=`ESC [ 15~…24~`） |
| 特殊 | `pause`（0x13 / Ctrl-S / XOFF）、`break`（0x03 / Ctrl-C / SIGINT；终端里没有统一的 Break 序列，这是插件约定） |

- 演示 App 的「Linux 实验台」把按键分成 **常用 / 方向·编辑 / 功能键 / 特殊** 四组按钮，
  上面表里的键都能直接点（Ctrl+Y、F1–F12、Pause/Break、Insert/Delete、Home/End、PgUp/PgDn…）。
- **测试状态**：iOS 模拟器已用 `stty raw; dd | od` 逐字节验证：
  `ctrl+y=19`、`f5=1b 5b 31 35 7e`、`insert=1b 5b 32 7e`、`delete=1b 5b 33 7e`、
  `esc=1b`、`home=1b 5b 48`、`end=1b 5b 46`、`pageup=1b 5b 35 7e`、
  `pagedown=1b 5b 36 7e`、`pause=13`；`break` 实测能打断 `sleep`。
  **Android 侧代码已与 iOS 对齐，但本机没有 Android 环境，未编译/未真机验证**，需要后续回归。
- 键名大小写不敏感；还接受别名 `return`/`esc`/`pgup`/`pgdn`/`del`/`ins`。
- `repeat` 默认 1，最大 100（多次发送之间隔 30ms，避免 TUI 里被合并成一次按键）。
- 键名清单也导出成 `LINUX_KEY_NAMES` / `LINUX_COMMON_KEYS`（`import { LINUX_COMMON_KEYS } from 'capacitor-linux'`），方便做键盘条。
- 真机实测：`sleep 25` 运行中发 `ctrl+c` → 立即回到提示符（`DONE-9` 不再打印，符合 shell 语义）；
  若被中断的是 `exec()` 的进程，`exec()` 会立刻返回 `{ code: 130, interrupted: true }`，不再干等超时。
- ⚠️ 为了 Ctrl-C 之后控制台还能继续用，客户机里的交互 shell **关闭了 job control**
  （`/etc/profile.d/00-capinux-nojc.sh` 里的 `set +m`，`/init` 还有一层看门狗）。代价：
  **没有 Ctrl-Z / `fg` / `bg`**。原因见[已知限制](#8-已知限制)。

### 4.5 `exec({ command, timeoutMs? })` → `LinuxExecResult`

```ts
interface LinuxExecResult {
  code: number;       // 退出码（超时为 -1）
  stdout: string;     // 标准输出（ttyAMA0）
  stderr: string;     // 标准错误（ttyAMA1，独立通道）
  durationMs: number;
  timedOut: boolean;  // 超时会先发 Ctrl-C
}
```

实现：命令 **base64 编码**后写成客户机里的临时脚本 `/tmp/.capinux-exec-<id>.sh`，再
`sh 脚本 >/dev/ttyAMA0 2>/dev/ttyAMA1`，两端各自用 `\x1f B/E <id>` 标记包围，
插件按标记切出两条流。因此**命令里有引号、换行、管道都安全**。

要点：

- 同一时刻只允许一个 `exec()`（控制台只有一个前台进程）；
- 命令输出**同时**会出现在 `consoleOutput` 事件里（它确实打在控制台上）；
- 需要和进程**多轮交互**（REPL、`read`、`vi`）时，用 `write()` + `consoleOutput`，
  或者像示例那样先起 `exec()` 再 `write()`（两者现在可以并行：写入不会被阻塞）。

### 4.6 `getShareDir()`

宿主与客户机之间的**双向共享目录**（9p over virtio：QEMU `-virtfs` + 客户机
`9pnet_virtio`/`9p` 模块）。rootfs 本体在内存里，宿主上并没有一份可写的 rootfs 目录，
所以"和 Linux 交换文件"用这个通道：

```ts
const share = await Linux.getShareDir();
// { hostPath: '/data/user/0/<pkg>/files/linuxvm/share', guestPath: '/mnt/host', ... }

// 宿主 -> 客户机：用 @capacitor/filesystem / capacitor-native-files 往 hostPath 写文件后
await Linux.exec({ command: 'cp /mnt/host/config.json /root/ && cat /root/config.json' });

// 客户机 -> 宿主：客户机里写到 /mnt/host，宿主直接读 hostPath
await Linux.exec({ command: 'echo hello > /mnt/host/out.txt' });
```

返回字段：`hostPath`（宿主绝对路径，目录会自动创建）、`guestPath`（固定 `/mnt/host`）、
`exists`、`available`（VM 是否在跑）、`hostEntries`（宿主目录条目数）、`note`（排错提示）。

真机实测：宿主写入 `from-host.txt` → 客户机 `cat /mnt/host/from-host.txt` 读到；
客户机 `echo ... > /mnt/host/from-guest.txt` → 宿主 19 字节内容一致。

> 如果 `/mnt/host` 是空的：客户机里 `mount | grep 9p` 看有没有挂载；没有就是 9p 模块没加载
> （内核包和模块版本不匹配，见[升级 Alpine](#升级-alpine例如到-324x)）。

**iOS（realfs 挂载，2026-12-02 已实现）**

客户机 `/mnt/host` 由 iSH 的 **realfs** 直接挂到宿主 `<Documents>/linuxvm/share`：

| 字段 | iOS 值 |
|---|---|
| `hostPath` | `<App 容器>/Documents/linuxvm/share`（在“文件”App 的 App 文件夹里可见） |
| `guestPath` | `/mnt/host` |
| `exists` / `available` | 目录存在 / boot 完成 |

- 双向实时：宿主写 `from-host.txt` → 客户机 `cat /mnt/host/from-host.txt` 立刻能读；
  客户机 `echo FROM-GUEST > /mnt/host/from-guest.txt` → 宿主直接读 `…/share/from-guest.txt`。
- 实现：`start()` 里创建 share 目录和客户机挂载点，boot 时 `do_mount(&realfs, share, "/mnt/host", ...)`；
  `/proc/mounts` 里能看到 `…/share /mnt/host real rw 0 0`。
- 与 Android 的差别：不走 9p、不需要内核模块；没有 `hostEntries` 字段。
- share 目录在 `ish-root` **外面**，所以重装 App/重新解包 rootfs 不会丢里面的文件。

### 4.7 rootfs 落盘 / 持久化（`start({ rootfsMode: 'disk' })`）

默认是 `rootfsMode: 'ram'`：内核把 `rootfs.cpio` 解到内存当根，启动快（实测 **~25s**），
但重启即还原。改成 `'disk'`，**整个 rootfs 就落到一块磁盘镜像上**，`apk add` 的包也留得住：

```ts
await Linux.start({ rootfsMode: 'disk', diskSizeMb: 2048 });   // 首次启动约 1 分钟
await Linux.exec({ command: 'apk add --no-cache file' });       // 装到 /usr（在磁盘上）
await Linux.stop();
await Linux.start({ rootfsMode: 'disk', diskSizeMb: 2048 });   // 约 45s
await Linux.exec({ command: 'file --version' });                // ✅ 还在（真机实测）
```

它是怎么做的（这也是"能不能把 rootfs 解压到 App 可写目录再启动"的答案）：

1. App 在私有目录创建一个 **sparse raw 镜像**（`files/linuxvm/disk.img`，默认 2048MB）；
2. QEMU 把它挂成 `/dev/vda`，另外把 `assets/linux/rootfs.tar`（**同一份离线 rootfs 的 tar 版**）
   以只读方式挂成 `/dev/vdb`；
3. initramfs 里的 `/init` 换成 **`init-bootstrap.sh`**：加载 virtio_blk + ext4 模块 →
   已有文件系统就直接挂，没有就 `mkfs.ext4`（e2fsprogs 是构建期 bake 进 rootfs 的）→
   `gzip -dc /dev/vdb | tar -x -C /mnt` → **`switch_root` 到磁盘**；
4. 切过去之后跑的是磁盘里的 `/init`（就是 `scripts/vm/init.sh`），`/` 已经是 `/dev/vda`，
   所以 `/usr`、`/lib`、`/etc`、`/root` 全都是持久的。

#### 这些文件到底在哪（绝对路径）

`<appId>` 就是宿主 App 的包名（本仓库的示例 App 是 `com.myapp.testionic`）。
下表是**运行时**在设备上的真实路径，排错/取文件时直接用：

| 东西 | Android | iOS |
|---|---|---|
| App 私有根目录 | `/data/user/0/<appId>/files`（`context.getFilesDir()`；`/data/data/<appId>/files` 是同一个地方的旧软链） | `<App 容器>/Documents`（`NSSearchPathForDirectoriesInDomains(.documentDirectory…)`，iSH 引擎的 rootfs 也在这一层） |
| 工作目录 | `/data/user/0/<appId>/files/linuxvm` | `<App 容器>/Documents/linuxvm`（`boot.log` / `swift.log` / `.rootfs-ok`）；客户机根目录是 `…/linuxvm/ish-root` |
| **持久化磁盘镜像** | `/data/user/0/<appId>/files/linuxvm/disk.img` | 无 `disk.img`：iOS 用 iSH 的 **realfs**，客户机 `/` 直接就是 `…/linuxvm/ish-root`（宿主目录，天然持久） |
| 内核 / initramfs | `…/files/linuxvm/alpine/kernel`、`…/files/linuxvm/alpine/rootfs.cpio.gz` | — |
| **rootfs tar 载荷** | `…/files/linuxvm/alpine/rootfs.tar`（从 APK assets 解出） | `<App.app>/CapacitorLinux_LinuxPlugin.bundle/rootfs.tar`（SPM 资源，首次 `start()` 解到 `…/linuxvm/ish-root`） |
| QEMU 可执行文件 | `…/files/linuxvm/alpine/qemu-system-aarch64`（外加 `…/alpine/lib*.so`） | — |
| 共享目录（`getShareDir().hostPath`） | `/data/user/0/<appId>/files/linuxvm/share` | `<App 容器>/Documents`（目前只是把 Documents 暴露出去，尚未 bind 进客户机） |
| 客户机里的共享挂载点 | `/mnt/host` | —（未实现） |

`assets/linux/*`（`rootfs.tar`、`rootfs.cpio`、`kernel`、`manifest.json`）**在 Android 上是打进 APK 的**
（`AssetManager` 里叫 `linux/rootfs.tar`，注意 AAPT 会去掉 `.gz` 后缀，所以文件名不带扩展名），
运行时才解到上表的 `files/linuxvm/alpine/` 下；源码里的位置是
`plugins/capacitor-linux/runtime/android/assets/linux/`（构建产物，gitignore）。
iOS 侧没有 `disk.img`：`rootfs.tar` 由 `capish_extract_rootfs()`（zlib + 手写 tar 解析）直接解到
`Documents/linuxvm/ish-root`，然后用 iSH 的 realfs 把该目录当客户机 `/`（见第 7 节）。

实测（Redmi K30S）：首次启动 **~61s**（含 mkfs + 解包 15.7MB），之后 **~36–48s**；
`df -h /` → `/dev/vda 1.9G ... /`；重启后 `apk add file` 装的 `file-5.46`、手写的
`/usr/bin/capinux-test` 都还在。

**关于"占 2GB"**：`diskSizeMb: 2048` 是**镜像容量上限**，文件是 **sparse** 的——
只有真正写进去的块才占闪存。实测一个装过 `file`+`python3` 的盘 `df -h /` 只用了 **29MB**，
宿主侧 `ls -l` 看到的 2GB 是表观大小，`du -h` 才是真实占用。想更小就传 `diskSizeMb: 256`
（64..8192 可调）；`rootfsMode: 'ram'`（默认）则完全不建这个文件。

为什么是"块设备 + ext4"而不是"直接拿宿主目录当根"：客户机要的是一个**真实文件系统**，
QEMU 通过 virtio-blk 提供；宿主目录那条路是 9p（见 [`getShareDir()`](#46-getsharedir)），
可以做共享但作为根会很慢、也不支持完整的 POSIX 语义（设备节点、权限、hardlink 等）。
至于**为什么不 chroot**（无 root 的 App 根本做不到），见
[第 12 节 FAQ](#12-faq为什么不直接-chroot--为什么启动要二三十秒)。

`persistent: true` 是旧写法，等价于 `rootfsMode: 'disk'`（早期版本只把 `/root`、`/home`、
`/opt`、`/usr/local` bind 到数据盘上，包不持久；现在被整盘模式取代）。

### 4.8 事件

| 事件 | payload | 说明 |
|---|---|---|
| `consoleOutput` | `{ data, stream: 'stdout' \| 'stderr' }` | 控制台流式输出；`stream` 区分 stdout（ttyAMA0）与 stderr（ttyAMA1） |
| `vmState` | `{ state, detail }` | `stopped/starting/running/stopping/crashed/error` |
| `vmExited` | `{ code, uptimeMs, requested, reason }` | 进程退出；`requested:false` 即异常退出（含 kernel panic） |
| `engineLog` | `{ line }` | QEMU 自己的 stderr（排错用），同时打进 logcat（tag `CapacitorLinux`） |

> **演示 App 的终端预览不是 xterm.js**：`src/views/PluginTestView.vue` 里就是一个
> `<pre class="py-output">{{ linOutput }}</pre>`，把 `consoleOutput` 的 `data` 直接字符串追加，
> 所以没有光标定位、颜色、清屏、TUI 这些能力；这也是原生侧 `ansiStrip` 默认开、
> 先把 ANSI/控制字符剥掉的原因。
>
> iSH 源码里确实带 xterm.js（`app/Terminal.m` 加载的 `term.html`，iSH 自己的 App 界面用），
> 但我们只用它的 headless shell + PTY，**没有编译/使用那层 UI**。
> 想要真终端体验可以在演示页接 xterm.js：`term.write(ev.data)` + `term.onData(d => Linux.write({data:d}))`，
> 并 `start({ ansiStrip:false })` 拿原始字节。

### 4.9 `getInfo()` / `getStatus()`

`getInfo()` 返回发行版/内核/QEMU 版本、各文件字节数、可执行文件路径与存在性、是否已解压；
`getStatus()` 返回 `state/pid/uptimeMs/exitCode/memoryMb/cpus/persistence/shareDir/guestShareDir/diskBytes/lastError`。

---

## 5. 客户机里有什么

Alpine 3.23.8 的 minirootfs：busybox（含 `sh`、`vi`、`wget`、`nc` 等 applet）、musl、
`apk` 包管理器（apk-tools 3.0.9）、openrc、`/etc/apk/keys`（官方签名公钥）。

- `/init`（`scripts/vm/init.sh`）：PID 1。挂 proc/sys/dev/devpts，`insmod` **13 个内核模块**
  （`virtio_mmio/net/blk`、`netfs + 9p*`、`crc16 + mbcache + jbd2 + ext4`，全部来自同一个 `linux-virt`
  包），日志用 `mkfs.ext4` 来自 bake 进去的 `e2fsprogs`；然后挂 9p 共享目录、按需挂持久化数据盘，
  后台配 SLIRP 网卡，打印 `capinux: ready`，最后 `setsid -c sh -l` 循环保持 root shell。
- 网络：QEMU SLIRP，客户机固定 `10.0.2.15/24`、网关 `10.0.2.2`；DNS 指公共解析器
  （`1.1.1.1` / `8.8.8.8`）——**slirp 自带的 `10.0.2.3` 在 QEMU 11 上不响应**，实测会超时。
- `apk add` 真的能用（真机实测 `apk add python3` → 33 个包 / 50.2MiB，`python3 -c "print(2**10)"` → 1024）。

---

## 6. 维护与升级（给后来的人/AI）

### 文件地图

```
plugins/capacitor-linux/
├─ runtime.lock.json               ← 所有第三方版本 + sha256 都在这（改这里）
├─ scripts/
│  ├─ fetch-linux-runtime.py       ← 下载 + 校验 + 组装 runtime/（唯一入口）
│  ├─ build-initramfs.py           ← minirootfs + init + 模块 → cpio.gz
│  ├─ cpio-lint.py                 ← 按内核解包规则检查 cpio（防"静默丢文件"）
│  └─ vm/
│     ├─ init.sh                   ← 客户机 /init（PID 1，可直接改）
│     └─ udhcpc.sh                 ← DHCP 回退钩子
├─ android/src/main/java/com/testionic/linux/
│  ├─ LinuxPlugin.java             ← Capacitor 方法/事件、线程调度（exec/start 走串行 worker，write/stop 走 I/O worker）
│  └─ LinuxVm.java                 ← QEMU 进程、双串口、exec 协议、资产解压、崩溃检测
├─ ios/Sources/LinuxPlugin/LinuxPlugin.swift  ← iOS 插件（与 Android 同一套 JS API）
├─ ios/Sources/CapISHBridge/                  ← iSH 引擎的 C 桥（有引擎/无引擎两路编译）
├─ scripts/fetch-ish-ios-runtime.sh           ← macOS 上编 iSH-ARM64 → CapISH.xcframework
├─ scripts/dev-ios-local.sh                   ← 本地一键：引擎→web→cap sync→xcodebuild→模拟器
├─ scripts/vm/capish-boot-ios.c               ← 客户机 boot（mount_root/become_first_process/init）
├─ scripts/vm/capish-shell-ios.c              ← 常驻 PTY shell（pty_open_fake + 自定义 tty driver）
├─ scripts/vm/capish-rootfs-ios.c             ← rootfs.tar 解包（zlib + tar 解析）
└─ src/{definitions.ts,index.ts,web.ts}       ← TS 类型与 web 桩
```

### 升级 Alpine（例如到 3.24.x）

锁文件就在插件根目录：**`plugins/capacitor-linux/runtime.lock.json`**（相对仓库根；
旁边是 `scripts/fetch-linux-runtime.py`）。

1. 改 `runtime.lock.json` 的 `alpine.kernel`（`version`/`url`/`sha256`/`bytes`/`release`）、
   `alpine.version`、`releaseBase`、minirootfs 的 `sha256`/`bytes`，以及 `persist.packages` 里
   e2fsprogs 那一组版本号；
2. `python3 scripts/fetch-linux-runtime.py`（重新下载并按新 sha256 校验）；
3. 看脚本输出的 `cpio-lint` 结果和模块列表（`modules` 的路径要跟着内核版本走）；
4. `npm run build:plugins && npx cap sync android && npm run android:deploy`；
5. 真机跑一次 `autotest`，确认 `uname -r`、`apk`、`/mnt/host`、持久盘都正常。

构建产物落在 `plugins/capacitor-linux/runtime/`（gitignore，不入库）：
`runtime/android/assets/linux/`（`kernel`、`rootfs.cpio`、`rootfs.tar`、`manifest.json`）
和 `runtime/android/jniLibs/arm64-v8a/`（QEMU + 依赖库）。

> **内核与模块必须来自同一个包**：模块带 vermagic，跨内核版本 `insmod` 会失败，
> 表现是客户机**没有网卡**（`ip addr` 只有 `lo`）、`/mnt/host` 空、或持久盘挂不上。
> 所以内核不再用 netboot 的 `vmlinuz-virt`，而是和模块一起从 `linux-virt` apk 里取。
> 另外 Alpine 的 `main` 仓库只保留最新版本，锁里的 `sha256` 校验失败就是在提醒升级。

### 升级 QEMU

改 `runtime.lock.json` 的 `qemu.version`，重建。脚本会用 Termux 仓库 index 里的
`SHA256` 校验每个 `.deb`，再解析新二进制的 `DT_NEEDED` 闭包——**新版本如果多依赖了某个库，
闭包里会自动出现**，不用手工维护库列表。

### 换发行版

`initramfs` 的做法对任何"minirootfs + init 脚本"的发行版都成立，只要：

- 提供 arm64 内核（`-kernel` 需要能引导 `virt` 机器，通常要用各发行版的 `virt`/`generic` 内核）；
- 提供 tar 形式的 rootfs（Debian: `debootstrap` 产物；Ubuntu: cloud image 的 rootfs tar）；
- 客户机里要有 `insmod` 和 `sh`（或改 `scripts/vm/init.sh` 用别的方式加载模块/起 shell）。

Debian/Ubuntu 的 rootfs 会从 4MB 涨到 60~120MB，APK 相应变大，其余不变。

### 可能想加的东西（按性价比）

0. **（已做）整机持久化**：`start({ rootfsMode: 'disk' })` 让**整个 root 都在磁盘上**
   （`/dev/vda` 上的 ext4，`switch_root` 进去），所以 `apk add` 的包、改过的 `/etc`、
   自己编的程序**重启后都还在**——这一条以前写着"还没做"，现在已完成（见
   [4.7](#47-rootfs-落盘--持久化start-rootfsmode-disk)）。仍然是易失的只有
   `/tmp`、`/run`、`/dev`（tmpfs，按设计如此）和 9p 共享目录（它本来就是宿主目录）。
   下面第 1 条是旧的 overlay 方案，留着当"另一条路"的参考：
1. **整机持久化的另一种做法（overlay）**：`mount -t overlay overlay -o
   lowerdir=/,upperdir=<disk>/upper,workdir=<disk>/work` 再 `switch_root`。
   好处是首次不用解包、可以"重置"回出厂 rootfs（删掉 upper 即可）；坏处是每次读文件都要过 overlay。
   `ext4`/`jbd2` 模块已经在包里了；
2. **多控制台**：再开 `-chardev socket` + `-serial`，每个 socket 一个会话（现在的代码已经是按
   "socket = 一路流"写的，加一路就是多一个文件 + 一个 pump）；
3. **端口转发**：`-netdev user,hostfwd=tcp:127.0.0.1:8080-:8080`，让宿主直接访问客户机起的
   HTTP 服务（现在只能客户机出网）；
4. **减小体积**：现在的 QEMU 闭包 68.8MB，里面 audio/spice/curl/ssh 基本用不到；
   自己编一个 `--disable-*` 的 QEMU 能砍到 ~15MB（但需要 Linux 构建环境，且要重新验证）；
5. **恢复 job control**：需要上游 busybox/ash 在 Ctrl-C 之后正确 `tcsetpgrp` 回自己，
   或者在 `/init` 里用一个真正的 getty（`setsid` + `TIOCSCTTY` + `tcsetpgrp` 全做一遍）。

---

## 7. iOS 路线（iSH-ARM64）—— 第 1 步已落地

Apple 不允许 JIT，也不允许 `fork`/`exec` 子进程，所以 Android 那套"QEMU + 独立进程"在 iOS 上
不成立。iOS 的引擎选的是 **[OpenMinis/ish-arm64](https://github.com/OpenMinis/ish-arm64)**
（[ish-app/ish](https://github.com/ish-app/ish) 的 AArch64 guest 分支，OpenMinis App 生产在用）：
Asbestos 线程码解释器（不生成机器码）+ **AArch64
客户机后端**，所以客户机和 Android 一样是 **arm64 Alpine**；48 位地址空间、NEON、futex/epoll
都有，已经在 OpenMinis 里以"Agent Shell Sandbox"上线。

### 已经做好的部分

| 部分 | 状态 |
|---|---|
| 引擎桥 `ios/Sources/CapISHBridge/` | ✅ C 接口（`capish_exec` / `capish_kill` / `capish_available`），用 `__has_include("ISHShellExecutor.h")` **两路编译**：有引擎调 `ISHShellExecutor`，没有就编成桩 → **没引擎也能编译**，iOS CI 不会红 |
| `LinuxPlugin.swift` | ✅ `getCapabilities`（`engine: ish-arm64`、`isolation: none`）、`start/stop/restart`、`exec`（标记协议 + 退出码 + 超时）、`write/sendKey`（走 PTY 行规程）、`getShareDir`（暂时返回宿主 Documents） |
| `scripts/fetch-ish-ios-runtime.sh` | ✅ **只能在 macOS 上跑**：sparse clone 固定 commit → 用 **meson**（iSH 自己的构建方式，`default_library=static`）分别编 iphoneos / iphonesimulator 的 `libish.a`+`libish_emu.a`+`libfakefs.a` → 再单独编 `app/ISHShellExecutor.m` → `libtool` 合并 → `xcodebuild -create-xcframework` 产出 `ios/CapISH.xcframework`。失败会把关键行抛成 `::error::` annotation |
| `.github/workflows/ios-ish.yml` | ✅ **workflow_dispatch 手动触发**（90 分钟上限）：跑上面的脚本，把 xcframework 当 artifact 传上来 |

### 现在的状态（2026-12-02，Mac / iOS 26.5 模拟器实测）

- ✅ **引擎能编出来**（Apple Silicon + Xcode 26.6 + meson）：device/arm64 + simulator/arm64，
  各 93 个成员、~2.2 MB，含 `ISHShellExecutor` 类与 `do_execve` / `task_start` /
  `become_new_init_child` 符号。**没有 x86_64 模拟器切片**——iSH-ARM64 的 gadget 后端只有
  aarch64 宿主的汇编，所以宿主工程必须 `ARCHS=arm64 EXCLUDED_ARCHS=x86_64`（Intel Mac 不支持）。
- ✅ **boot 稳定**：`mount_root 0 → become_first_process 0 → tty driver → mount proc,devpts →
  boot DONE state=2`；rootfs 已解包时 `bootMs` ≈ **80–90 ms**。
- ✅ **常驻 shell（PTY）**：`create_stdio(/dev/pts/0) 0 → do_execve(/bin/sh -i) 0 →
  shell started, guest pid=2`。
- ✅ **`exec` / `write` / `sendKey` 全部打通**（模拟器 autotest `ok:true`）：
  `exec('uname -m; cat /etc/alpine-release; echo IOS-$((3+4))')` 返回
  `{"code":0,"stdout":"aarch64\r\n3.23.8\r\nIOS-7\r\n","timedOut":false,"durationMs":3}`；
  `write('echo WRITE-$((5+5))\n')` 后在 `consoleOutput` 里收到 `WRITE-10`；
  `sendKey('ctrl+l')` 返回 `{written:1}`。
- ✅ **一键脚本**：`scripts/dev-ios-local.sh`（Apple Silicon）完成 引擎 → web → `cap sync` →
  `xcodebuild` → 模拟器安装/启动 → 实时日志。`--skip-engine` 复用已编好的 xcframework；
  **默认构建正常包**（手动点按钮测试），要自动跑探针加 `--autotest`。
- ✅ **`stop()` 不崩、可重新 `start()`**：stop 只杀客户机 shell/进程（不再复位 boot 状态），
  再次 start 会重新拉起 shell（实测新 shell pid 变化、`exec` 正常）。
- ✅ **可见提示符**：shell 启动后输出 `root@alpine:/#`（`PS1=root@alpine:\w# `），作为“就绪”标志。
- ✅ **`ansiStrip`（与 Android 对齐）**：`consoleOutput` 与 `exec` 的 stdout/stderr 默认剥掉
  ANSI/控制字符（CSI、OSC、`\r`、退格、BEL、exec 标记的 `0x1f`），只留 `\n`/`\t`；
  `start({ ansiStrip:false })` 可关闭。
- ✅ **Ctrl-D / EOF**：修了 vendored iSH 的 `sendfile`（对 tty 返回 `EINVAL`，与 Linux 一致）。
  之前 busybox `cat` 的 sendfile 循环会把 Ctrl-D 的 EOF 吞在一次“有数据”的返回里，
  `cat` 永远不退出；补丁在 `scripts/patches/ish-sendfile-tty-einval.patch`，构建脚本自动 apply。
- ✅ **网络 + apk**：客户机 socket 走宿主；启动时自动补 `/etc/resolv.conf`。
  实测全新安装后 `apk add --no-cache python3` 成功（Python 3.12.16，REPL/`input()` 都正常），
  `apk add file` 也能用。
- ✅ **stdin 回显 + 换行/Tab**：`write()`/`sendKey()` 的输入会在终端里回显（busybox 行编辑器自带）；
  exec 的包装命令行不会回显（ShellSink 过滤）。输出里的 `\n`/`\t` 原样保留，
  UI 的 `<pre>` 用 `tab-size: 8` 固定制表位。

### 2026-12-01 打通的三个根因（都别再踩）

1. **init（pid 1）不能跑任何程序**：以前 `capish_boot_sync()` 里 `do_execve("/bin/sh -l")` +
   `task_start`，init shell 一旦退出（它的 stdin 是 simctl 的控制台，连接一断就 EOF），
   iSH 的 `do_exit` 会走 `halt_system()` → `_exit(0)`，**整个 App 直接退出**（SpringBoard
   日志里是 `Process exited ... voluntary`）。这正是“JS 拿到 start() 后 App 就没了”的根因。
   现在 init 只作为“父任务”存在：不 exec、不 `task_start`，stdio 接 `/dev/null`
   （`create_stdio` 会回退到 `dev_open` 的 mem 设备，不依赖 mknod）。
2. **host pipe 是全缓冲**：busybox ash 的 stdout 指向普通 pipe 时是全缓冲（4KB），
   `printf` 写的 exec 标记不会 flush，exec 永远等不到结束标记。现在改用
   `pty_open_fake()` + 自定义 `tty_driver`（和 iSH 自己 App 的 Terminal 同一条路）：
   stdout 是 tty → 行缓冲，`isatty()` 为真，ICANON/ISIG/ECHO 由行规程处理，
   `write()` / `sendKey()` 才有真实交互语义。标记行尾必须带 `
`。
3. **ExecCollector 的两处 Swift 坑**：旧的“流式 append + 保留尾部 12 字符”会把 begin 标记
   留在 buffer 里、导致输出被截断/混入标记；另外 `"\r\n"` 在 Swift 里是**一个** Character
   （字素簇），`removeFirst(2)` 会多删一个字符。现在改成“收到完整结束标记后一次性解析”，
   并且只用 `removeFirst()` 去掉 begin 行后的第一个换行。

### 客户机网络与 DNS（`apk add` 为什么一开始会失败）

iSH 客户机的 socket 是**直接走宿主**的（TCP/UDP/DNS/HTTPS 都通），但 musl 做 DNS 解析时只读
`/etc/resolv.conf`。**Alpine minirootfs 里这个文件是空文件**，所以第一次 `apk add` 会报：

```
WARNING: fetching ...: DNS: transient error (try again later)
ERROR: unable to select packages
```

插件现在的处理：`LinuxPlugin.ensureGuestResolvConf()` 在 rootfs 解包完成后检查
`<Documents>/linuxvm/ish-root/etc/resolv.conf`，**为空才写**默认值，用户自己改过就不覆盖：

```
nameserver 223.5.5.5
nameserver 119.29.29.29
nameserver 1.1.1.1
```

想换 DNS 就直接改这个文件（realfs，宿主上就是普通文件），下次 `start()` 不会覆盖它。
实测（模拟器、全新安装）：`apk add --no-cache python3` 成功，`python3` REPL、`input()`、
`apk add file` 都正常。

### iOS 与 Android 的能力差异（截至 2026-12-02）

方法/事件名两端都齐全，但 iOS 是**进程内 iSH 引擎**，不少语义与 Android 不同：

| 能力 | Android | iOS（当前） |
|---|---|---|
| 启动/停止/重启 | 真 VM 进程（QEMU），可关机/重启 | 只启停/重启**客户机 shell**；boot 是进程级一次性初始化，真正重建 VM 需杀 App |
| `consoleOutput` 的 stream | stdout/stderr 两条独立串口 | PTY 合并，`stream` 恒为 `stdout`；`exec().stderr` 恒空 |
| `vmState` / `vmExited` / `engineLog` | 有 | **不发**（监听器不会触发） |
| `exec` 超时 | 超时先发 Ctrl-C，必要时杀进程 | 超时先发 Ctrl-C，能继续用；`timedOut:true`、`code=-3`；`sendKey('ctrl+c')`/`break` 返回 `code:130,interrupted:true` |
| `write({ encoding:'base64' })` | 支持 | ✅ 支持 UTF-8 / base64 |
| `getShareDir()` | 9p 双向 `/mnt/host` | ✅ realfs 把 `<Documents>/linuxvm/share` 挂到 `/mnt/host`（双向实时；无 `hostEntries`） |
| `memoryMb` / `cpus` / `diskSizeMb` / `rootfsMode` / `forwardPorts` | 支持 | **忽略**（进程内模拟，固定 realfs） |
| rootfs 持久化 | ram/disk 可选，`disk.img` | `Documents/linuxvm/ish-root` 天然持久，但**重装 App 会重新解包**；没有 `disk.img` |
| `reset()` | 重建 VM | 只删文件 + 杀 shell；**已 boot 时 `deleteRootfs:true` 会被拒绝**（RESTART_APP_REQUIRED），需重启 App |
| `start({rootfsArchivePath})` | 可换 rootfs 重启 | 已 boot 后换路径/目录被删会拒绝（RESTART_APP_REQUIRED），避免破坏正在用的 mount/fd |
| 崩溃隔离 | QEMU 独立进程 | 客户机在 App 进程内（`isolation:none`）：**客户机用户态程序崩溃**通常只杀该 guest 任务（iSH 会模拟信号），App 还活着；但 **guest 内核级 panic / iSH 的 `die()`·assert / 解释器 bug** 等价于宿主 abort，App 会一起挂；guest 吃满内存则可能被 iOS jetsam 杀掉 |
| `exec` 并发 | 单 worker 串行排队 | 第二个 `exec()` 立即 `BUSY` reject（不会排队） |
| 设备节点 | init 创建 | **0/15**（iSH realfs + iOS 禁 mknod），`/dev/null` 等缺失 |

#### 「Linux 崩溃不连累 App」在 iOS 上到底指什么

| 崩溃类型 | iOS 结果 |
|---|---|
| **客户机用户态程序崩溃**（segfault / abort / 非法指令） | iSH 把信号投递给该 guest 任务，通常只杀这个任务，shell 和 App 继续 |
| **客户机内核级 panic / iSH 自身 `die()`·assert / 解释器 bug** | 宿主进程 abort，**App 一起退出** |
| **guest 吃满内存** | 用的是 App 的内存，可能被 iOS jetsam 杀掉 |

所以 iOS 的 `isolation:none` 只保证“普通程序崩溃不拖垮 App”，**不保证内核级崩溃或 OOM**。
Android 的 `isolation:process` 才是“整个 VM 崩了 App 还在”。

对照上面「1. 六个需求」：iOS 满足 **1 / 3 / 4 / 6**；**2 只有 stdout 流式（stderr 合并）**；
**5 崩溃隔离不满足**。两个追加能力：**共享目录已用 realfs 实现**（`/mnt/host`）；
**rootfs 持久化仍是 realfs 的副作用**（reinstall 会重新解包，`share/` 不受影响）。

### 还没做

1. **设备节点仍是 0/15**（realfs + iOS 沙盒禁止 mknod）：`/dev/null`、`/dev/tty`、`/dev/ptmx`
   等路径不存在。`uname` / `cat` / `echo` / 内建命令不受影响，但依赖这些节点的程序可能报错。
   要彻底解决必须走 fakefs（`meta.db` + `tools/fakefsify`），这是下一步最大的工程。
2. **进程内“重新 boot VM”仍不支持**：`stop()` 只杀客户机 shell/进程，`start()` 只重启 shell；
   真正的 VM 重建（重新 `mount_root` / `become_first_process`）需要杀掉 App 重开。
   `reset({deleteRootfs:true})` 之后同理，建议重启 App。
4. 真机（非模拟器）回归：代码签名、沙盒限制、看门狗行为都可能不同。
5. 低端机的解释器 CPU 占用 / 内存观察（iSH 是进程内解释执行，和 Android QEMU 的
   “独立进程 + 崩溃隔离”不同，客户机崩溃仍可能带走 App）。

## 8. 已知限制

| 限制 | 说明 / 影响 | 缓解 |
|---|---|---|
| **默认 rootfs 在内存里** | `rootfsMode:\\'ram\\'`（默认）重启还原；想连包一起持久化就用 **`rootfsMode:\\'disk\\'`**（整盘落盘，实测有效），代价是首次启动 ~61s、之后 ~40s、占 `diskSizeMb` 存储 | 见 [4.7](#47-rootfs-落盘--持久化start-rootfsmode-disk) |
| **没有 job control** | 客户机交互 shell 关了 `set +m`（否则 Ctrl-C 之后 tty 的前台进程组会指向已死的作业，shell 卡在读输入，控制台像死了） | 代价是**没有 Ctrl-Z / `fg` / `bg`**；`Ctrl-C`、`Ctrl-D`、`Ctrl-L` 都正常 |
| **速度** | QEMU TCG 纯模拟，CPU 约慢 3~5 倍（与 Linxr 论文报的 ~3× 一致）；`apk add python3` 约 2 分钟 | 交互式 shell/脚本够用；重 CPU 任务别放进来 |
| **内存** | 客户机默认 1GB，QEMU 自己的 RSS 也在这个量级；低端机可能被系统杀 | `memoryMb: 512`；真机建议 2GB 以上空闲内存 |
| **包体积** | QEMU 二进制 29.5MB + 依赖库 37.8MB + kernel 10.4MB + rootfs 6.3MB ≈ **85MB**（APK 压缩后增加约 60MB） | 见 [6.4](#可能想加的东西按性价比) 的裁剪方案 |
| **网络** | 客户机只有 SLIRP：能出网（NAT）、能 DNS；**外部不能直连客户机端口**（要 `hostfwd`，暂未暴露 API） | 需要就加 `-netdev user,hostfwd=...` 参数（在 `LinuxVm.start()` 里） |
| **没有 GPU / X11** | 只能跑命令行程序 | 要图形得加 virtio-gpu + 远端桌面，工作量大 |
| **iOS** | 模拟器已跑通 `start/exec/write/sendKey`；但设备节点仍是 0/15（realfs + 沙盒禁止 mknod），`restart()` 不可靠，真机未回归，客户机与 App 同进程（崩溃可能带走 App） | 见第 7 节；真机验证前先在模拟器回归 |
| **Android 本轮稳定性修复未编译** | `String.join`→手写、start 状态回滚、base64 异常、disk 只增、ExecCapture 4MB 上限等只做了静态修改，本机无 Android SDK | 需要在 Android 环境构建并跑回归；iOS 已模拟器验证 |
| **ANSI 过滤** | iOS 已改为有状态 `AnsiStreamFilter`（跨 chunk 的 CSI/OSC/0x1f 不再漏出）；**Android 仍有**：`onOutput()` 按 chunk 调无状态 `stripAnsi` | Android 修法见 [第 13 节](#13-android-稳定性审计2026-12-02) |
| **按键未在 Android 真机验证** | `ctrl+y` / `f1`–`f12` / `pause` / `break` / 编辑键的字节序列已与 iOS 对齐，但本机没有 Android 环境，未编译、未真机回归 | 有环境后跑一次 `sendKey` 用例（iOS 已用 `dd｜od` 逐字节验证） |
| **Web** | 不支持（返回明确原因） | 需要 wasm 版 QEMU/v86，不在本插件范围 |
| **API 24/25 未真机验证** | minSdk 是 24、相关 API 26+ 方法都换成了兼容实现，但手头只有 Android 10 的机器 | 需要一台 7.x 机器跑一次 autotest；CI 里没有 Android 设备 |
| **PID 1 不回收孤儿子进程** | `/init` 用 `wait` 只等直接子进程；客户机里 daemonize 出来的进程退出后会留僵尸 | 长期跑 daemon 的场景需要 `init` 换成 openrc/tini |
| **QEMU 的 `panic=1`** | 内核 panic 后由 QEMU 退出（`-no-reboot`），我们据此判定 `crashed`；如果客户机只是"卡住"（不 panic 也不退出），插件不会自动发现 | 需要的话加看门狗（定时执行 `echo alive` 探测） |

---

## 9. 实测记录（Redmi K30S / Android 10 / MIUI 12 / arm64，2026-11-28）

| 项 | 结果 |
|---|---|
| 引擎 | QEMU 11.1.3（Termux bionic 构建），从 `nativeLibraryDir` 直接 exec 成功 |
| 引导 | `start()` → `capinux: ready` **17.0~26.1 秒**（TCG，2 vCPU / 1GB；开持久盘时多几秒做 mkfs） |
| 发行版 | `cat /etc/alpine-release` → `3.23.8`；`uname -r` → `6.18.65-0-virt` |
| apk | `apk --version` → `apk-tools 3.0.9-r0`；`apk update` → 27445 个包；`apk add python3` → 33 包 / 50.2MiB；`python3 -c "print(2**10)"` → `1024` |
| exec | `exec()` 返回 `code:0`，stdout 有输出，stderr 独立（`echo X >&2` 只出现在 stderr 字段） |
| 交互 stdin | `exec({command:'read name; echo "HELLO-$name"'})` + 写入 → `HELLO-from-webview`，`code:0`，3.2 秒完成 |
| 特殊键 | `sleep 25` 运行中 `sendKey({key:'ctrl+c'})` → 立即回到 `capinux:/#`，`DONE-9` 未打印（SIGINT 生效） |
| 共享目录 | 宿主写 `from-host.txt` → 客户机 `cat /mnt/host/from-host.txt` 得到内容；客户机写 `/mnt/host/from-guest.txt` → 宿主 19 字节一致；`mount` 显示 `hostshare on /mnt/host type 9p` |
| 持久化 | `start({persistent:true, diskSizeMb:512})` → `/dev/vda on /root type ext4`（另含 /home /opt /usr/local）；写入 `/root/keep.txt` → **stop + start 后 `cat` 仍是 `PERSISTED-42`** |
| 崩溃隔离 | `echo c > /proc/sysrq-trigger` → 客户机 kernel panic → QEMU 退出（`vmExited {requested:false}`）→ 插件状态 `crashed`，**App 存活** |
| 恢复 | panic 后再 `start()` → 18.4 秒起来，`exec` 正常 |
| 文件系统 | `ls /` → `bin dev etc home init lib ...`（Alpine 目录结构，`/init` 是我们自己的） |
| 内核模块 | `virtio_mmio/net/blk`、`netfs + 9p*`、`crc16 + mbcache + jbd2 + ext4` 共 13 个，全部来自 `linux-virt` 同一个包（版本天然匹配） |

调试期踩过的坑（都写进代码注释了）：

1. 就绪标记 `capinux: ready` 可能被读成两块 → 必须用**滚动缓冲**匹配，不能只看当前 chunk；
2. `-serial stdio` 在管道下输入会被"攒到大下一次写入"，换成 **unix socket chardev**；
3. `write()` 和 `exec()` 原来共用一个**单线程** worker → exec 阻塞时 stdin 写不进去
   （表现像"read 收不到输入"），拆成 I/O 线程池后正常；
4. `exec` 的结束标记正则漏了 `:`（guest 输出 `\x1fE<id>:<code>`），导致永远匹配不上；
5. 客户机 PID 1 **忽略 SIGKILL**，测试崩溃要用 sysrq，不能用 `kill -9 1`；
6. `jniLibs` 丢版本号库、AAPT 去掉 `.gz`、cpio 里符号链接顺序 —— 见第 4 节；
7. **busybox ash 的 job control 在这个 tty 上会在 Ctrl-C 后把前台进程组留在死作业上**，
   shell 随后 `read` 触发 SIGTTIN 被挂起 → 关掉 `set +m` + `/init` 看门狗；
8. Windows 上 `.apk` 里的符号链接创建不了（`WinError 1314`）、POSIX 执行位丢失
   （`mkfs.ext4` 变成 0666 跑不了）→ 用 `.capinux-symlinks.json` / `.capinux-modes.json` 记录后
   在 cpio 里还原。

---

## 10. 许可证与来源

随 APK 分发的二进制：

| 组件 | 许可证 | 来源 |
|---|---|---|
| QEMU 11.1.3（含 `qemu-system-aarch64-headless` 及其依赖库） | **GPLv2** | Termux 官方仓库 `packages.termux.dev`（bionic/arm64 构建） |
| Alpine 内核 `linux-virt` 6.18.65 / minirootfs / 内核模块 | 各包自己的许可证（多为 MIT/Apache-2.0/GPL） | `dl-cdn.alpinelinux.org`，Alpine 官方签名 |
| `e2fsprogs` / `e2fsprogs-libs` / `libblkid` / `libuuid` / `libeconf` / `libcom_err` | GPL-2.0 / LGPL / BSD 等（见各包） | 同上，用于客户机里 `mkfs.ext4` |

**注意 GPLv2 义务**：分发包含 QEMU 的 APK 时，必须能提供对应源码（Termux 的
`qemu-system-*` 构建配方在 `termux/termux-packages`，QEMU 上游源码在 qemu.org）。
插件代码本身是 MIT，但**整个 APK 因为包含 QEMU 而受 GPLv2 约束**——这是选这个方案时必须知道的事。

---

## 11. 排错

| 现象 / 错误码 | 原因 | 处理 |
|---|---|---|
| `ENGINE_MISSING` | `nativeLibraryDir` 里没有 `libqemu-system-aarch64.so` | 宿主 App 没开 `useLegacyPackaging = true`，或没跑 `fetch-runtime` |
| `RUNTIME_MISSING` | APK 里没有 `assets/linux/manifest.json` | 同上：先 `python3 scripts/fetch-linux-runtime.py`，再 `build:plugins` |
| `BOOT_TIMEOUT` | 180 秒内没等到 `capinux: ready` | 看 `engineLog` / logcat（tag `CapacitorLinux`）；客户机内核与模块版本不匹配时也会这样 |
| `VM_NOT_RUNNING` | 没有 `start()` 就 `exec/write` | 先 `start()` |
| `CANNOT LINK EXECUTABLE: library "libX.so" not found`（logcat） | jniLibs 里缺库（版本号命名问题） | 重新跑 `fetch-runtime`（脚本会做 ELF 闭包 + 改名） |
| 客户机没网（`ip addr` 只有 `lo`） | 内核模块没加载（内核版本不匹配） | 见[升级 Alpine](#升级-alpine例如到-324x) |
| `apk add` 报 `DNS: transient error` | 客户机 DNS 不通 | `/init` 里已固定公共 DNS；检查宿主是否真的能出网 |
| 卡在 `starting` 很久 | 首次启动要解压 15MB，或 TCG 慢 | 看 `getStatus().uptimeMs` 与 `engineLog` |

---

## 12. FAQ：为什么不直接 chroot / 为什么启动要二三十秒

### 12.1 为什么不能把 rootfs 解到 App 目录里直接 `chroot`？

在**已经 root 的手机**上，这条路完全成立（你以前的做法）：`root` 有 `CAP_SYS_CHROOT`/`CAP_SYS_ADMIN`，
可以 `chroot`、可以 `mount --bind`、可以 `execve` 任意 ELF。

但本插件跑在**普通（未 root）App**里，三道锁同时挡着：

| 锁 | 具体表现 |
|---|---|
| **没有 `CAP_SYS_CHROOT`** | `chroot(2)` 直接返回 `EPERM`。App 的 uid 是 `u0_aNNN`，没有任何 capability |
| **没有 `CAP_SYS_ADMIN`** | `/proc`、`/dev`、`/sys` 挂不上，`mount --bind` 也不行（Android 10+ 对 app 还额外限制了 mount namespace） |
| **SELinux 的 `execve` 限制** | Android 10+ 起，`untrusted_app` 域**只允许执行 `apk_data_file`**（即 APK 里的 `nativeLibraryDir`）。自己解压到 `files/`、`cache/` 的 ELF 一律 `EACCES` —— 这正是 Termux 把 `targetSdk` 停在 28 的原因，也是 `proot` 需要 glibc loader 补丁的原因 |

注意一个容易误会的地方：**不是内核不兼容**。Alpine 是 musl + arm64，Android 的内核完全能跑；
卡住的只有"权限 + SELinux 策略"。所以：

- **已 root 的设备**：可以给插件加一个"native 模式"（检测 `su` → `chroot` + `mount --bind`，
  毫秒级启动、零虚拟化开销）。这是[可能想加的东西](#可能想加的东西按性价比)里性价比最高的一条，
  但依赖用户自己 root，所以不能作为默认路径；
- **未 root 的设备**：只有两条路 —— `proot`（ptrace 假 root，需要 `targetSdk ≤ 28` 或 loader 补丁，
  快但脆、且要维持旧 targetSdk）和 **QEMU 虚拟机**（本项目选的：零权限、真隔离、
  客户机里 `chroot`/`mount`/`apk` 全是真的，代价是 CPU 被模拟）。

### 12.2 为什么启动要 ~25s（内存模式）/ ~40s（磁盘模式）？

`chroot` 是"复用正在运行的内核，换一下根目录"，本质上是 **一次系统调用**，所以是毫秒级。
QEMU 模式则要**从零引导一台机器**：

| 阶段 | 耗时（真机实测） | 说明 |
|---|---|---|
| QEMU 进程启动 + 分配 guest RAM（1GB） | ~2–4s | 还要 mmap 内核、initramfs |
| 客户机内核引导（设备探测、解压 initramfs 15.7MB） | ~4–10s | 这一步**全是模拟执行**：TCG 把每条 guest 指令翻译成宿主指令，实测量级是原生的 1/10~1/20 |
| 加载内核模块（9~13 个 `insmod`） | ~10–15s | 模块加载要做 ELF 解析+重定位，TCG 下每个大模块（`netfs` 517KB）都要好几秒 |
| 跑 `/init`（挂 proc/dev、配网卡、起 shell） | ~2–5s | 已经优化成"网络/9p 放后台"，否则还要多 40s |
| 磁盘模式额外：ext4 挂载（+ 首次 `mkfs` + 解包 15.7MB） | +10–20s（首次 +60s） | `switch_root` 到 `/dev/vda` |

能压的部分（已经做了一部分）：
- **模块按需加载**：以前 13 个全同步 `insmod`，实测 73s；改成"磁盘栈同步、网络/9p 后台"后回到 **25s**；
- 再往下还能做：把常用模块编进内核（要自编内核，省 ~10s）、去掉 9p（省 ~8s）、
  用 `-cpu max` 之外的更省 TCG 选项、磁盘模式预建镜像（跳过首次 mkfs+解包）；
- **真正的数量级改善只有 chroot/native 模式**（已 root 设备）——那是毫秒级。

### 12.3 为什么安装包/占用看起来很大（~85MB + 2GB 镜像）？

| 项 | 大小 | 能不能砍 |
|---|---|---|
| QEMU 可执行文件 + 依赖库 | **68.8MB**（29.5 + 37.8 + 1.5） | 能：自编 `--disable-spice/audio/curl/ssh` 可到 ~15MB；或用更小的模拟器（如 `qemu-system-aarch64` 精简配置） |
| 内核 | 10.4MB | 能：`strip` + 去掉用不到的驱动 |
| initramfs rootfs | 6.3MB | 已很小（Alpine minirootfs + 13 模块 + e2fsprogs） |
| 磁盘模式 tar 载荷 | 6.3MB | 只在 `rootfsMode:'disk'` 时解压，但它得打进 APK |
| **`disk.img`（仅磁盘模式）** | 表观 2GB / **实占 ~30MB** | sparse 文件，写多少占多少；`diskSizeMb: 256` 也行 |
| 运行时内存 | 默认 1024MB guest RAM | `start({ memoryMb: 512 })`（客户机里跑 node/python 建议 ≥1GB） |

所以"2GB"是**镜像容量上限**而不是真实占用；真实占用 = APK ~85MB + 磁盘实占（几十 MB）+ 运行时的 guest RAM。

## 13. Android 稳定性审计（2026-12-02）

> 本节是 Android 的**静态审计**记录：本机没有 Android SDK/真机，下面所有 Android 修复都**未编译、未回归**。
> iOS 侧对应的 ANSI 跨 chunk 问题已修（见 13.1）。

### 13.1 ANSI 跨 chunk：iOS 已修，Android 确认仍有

原生输出是按 socket/PTY 的 chunk 到达的。无状态过滤器遇到 `ESC [ 3`（第一块）会直接丢掉，
下一块 `1mred` 就把 `1m` 当普通文本漏出来；OSC 标题、exec 的 `0x1f … 0x1f` 标记同理。

- **iOS（已修）**：新增 `ios/Sources/LinuxPlugin/AnsiStreamFilter.swift`，有状态暂存未完成的
  CSI / OSC / 0x1f / 单字符 ESC 序列；`emitConsole()` 的流式输出和 `capishStripAnsi()` 的整段
  输出共用它。单测覆盖：CSI 拆块、OSC 拆块、0x1f 拆块、退格（含 emoji）、lone ESC、
  `strip:false` 时 flush 暂存、CRLF/制表符——14 条全过。
- **Android（未修，已确认）**：`LinuxPlugin.onOutput()` 对每个 chunk 调用无状态的
  `stripAnsi(data)`（`LinuxPlugin.java:115`）。`[3` + `1mred` 会漏出 `1m`；`B<id>`
  跨 chunk 也会漏。修法同 iOS：每路输出持有一个 `AnsiFilter` 实例，保留末尾不完整序列到下一块。
  在修复前，Android 的 `consoleOutput` 只应视为“尽力过滤”，不能假设转义序列一定被剥干净。

### 13.2 本轮已修复的 Android 问题（静态修改，未编译）

| 问题 | 修复 |
|---|---|
| `getCapabilities()` 把 Java `String[]` 放进 `JSObject`，序列化成 `[Ljava.lang.String;@...` | `minimum.abis` / `reasons` 改用 `JSArray` |
| boot 失败/超时后 `waitForExit()` 把 `ERROR` 覆盖成 `CRASHED`（“没开机却 crashed”） | `prevState==ERROR` 时保持 `ERROR` |
| `String.join` 是 API 26，`minSdk 24` 上 `NoSuchMethodError` | 手写 `joinArgs()` |
| `ProcessBuilder.start()` 抛异常后 state 永远停在 `STARTING` | catch 后回滚 `ERROR` 并抛出 |
| QEMU 在启动中退出时 `readyLatch` 不释放，`start()` 等满 `bootTimeout` | `waitForExit()` 里 `countDown()` |
| ready 后无条件 `setState(RUNNING)`，覆盖 stop/崩溃 | 仅在 `state==STARTING` 且未 stop、进程存活时置 `RUNNING` |
| `write({encoding:'base64'})` 非法输入抛 `IllegalArgumentException`，可能崩进程 | catch 后 `reject INVALID_ARGUMENT` |
| `restart()` 不校验 `memoryMb/cpus/diskSizeMb` | 与 `start()` 相同校验 |
| `disk.img` 缩容直接 `setLength` 截断 ext4 | 只允许增长，缩容报错 |
| `ExecCapture` 无上限（大输出 OOM / 正则 O(n²)） | 4MB 上限，超出截断 `code=-2` |
| exec 临时脚本不清理 | 执行后 `rm -f` |
| shareDir 创建失败无感知，QEMU 起不来只报 boot timeout | 失败直接 `IOException` |
| 缺 `proguard-rules.pro` | 补空文件 |

### 13.3 仍存在的 Android 问题（优先级从高到低）

| # | 问题 | 影响 | 建议 |
|---|---|---|---|
| 1 | `start()` 的解包/准备阶段不在状态机里，期间 `stop()` 可能 no-op | 用户以为停了，VM 随后照常启动 | 入口置 `startRequested/cancelRequested`，各阶段检查点中止 |
| 2 | 每代 start 的 socket/pump/`readyLatch`/`ExecCapture` 是共享字段 | 旧 waiter 的 `closeQuietly()` 可能误伤新一代，导致新一代等不到 ready | 每代建不可变上下文，按 generation 更新共享字段 |
| 3 | exec 的“2.5s 没 BEGIN 就重发” | 控制台被长任务占用时同一条命令可能执行 2~3 次 | 幂等锁或先探测 shell 空闲/提示符 |
| 4 | `stop()` 的 `poweroff` 可能被前台 exec 程序读走 | 关不了机、污染程序 stdin、disk 模式未 sync | exec 进行中先 Ctrl-C/等待，或独立控制通道 |
| 5 | console socket 连不上时只打日志 | 仍等满 `bootTimeout` 才失败 | `null` 时立即 kill + 抛 `CONSOLE_UNAVAILABLE` |
| 6 | 每个 socket chunk 独立 `new String(..., UTF_8)` | 中文/emoji 跨 8KB 边界变 `�` | 增量 `CharsetDecoder` 或保留残尾 |
| 7 | `reset()` 尽力 kill 后立刻删 disk/rootfs，不确认 QEMU 已死 | 已删除 inode 仍被 QEMU 写，数据错乱 | 等 `state==STOPPED`，否则 `RESET_FAILED` |
| 8 | interrupt 判定有竞态；任何含 `0x03` 的 write 都算 Ctrl-C | 中断丢失或误判 `code=130` | capture 与 flag 同锁按 exec id 安装；write 不主动标记 |
| 9 | ANSI 过滤按 chunk | 半截转义漏到终端（见 13.1） | 有状态 filter |
| 10 | exec 命令行超过 guest tty 4KB 行缓冲会被截断 | 大脚本只执行半截，还可能触发重发 | 长度上限校验，或分块/写共享目录再执行 |
| 11 | `getInfo()/getStatus()/getShareDir()` 在 Capacitor 串行线程做磁盘 I/O | 轮询 status 时挡住其它插件调用 | 缓存 manifest/只读 volatile 字段 |
| 12 | stderr pump 退出后 `stderrAvailable` 不更新 | 之后每次 exec 等满 timeout，或 stderr 永远为空 | pump 退出时置 false，exec 以 stdout 标记为准 |
| 13 | exec 并发在 Android 是排队，iOS 是 `BUSY` | 跨平台行为不一致 | 统一为 BUSY 或都在文档说明 |

### 13.4 验证状态

- **iOS**：`xcodebuild` 通过；`AnsiStreamFilter` 单测 14/14；模拟器回归（并发 exec、超时 Ctrl-C、
  Ctrl-C 中断、base64 write、reset 拒绝、stop 中止 exec、重启后 exec）全部通过。
- **Android**：以上均为静态修改/静态审计，**没有编译过，也没有真机回归**。建议先在 Android 环境
  构建，再按 13.3 的 #1/#2/#3/#7 优先补真机测试（启动中 stop、崩溃后重启、长任务后 exec、
  reset 后数据完整性）。
