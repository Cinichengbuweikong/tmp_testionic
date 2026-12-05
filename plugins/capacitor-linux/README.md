# capacitor-linux

在 Capacitor App 里跑一个**真正的 Linux 环境**，并提供命令执行、交互式终端、文件共享和
共享目录。Android 和 iOS 使用**不同引擎**，能力边界也不同；本文只写当前真实行为。

| 平台 | 引擎 | 隔离 | 状态 |
|---|---|---|---|
| Android | QEMU TCG（独立进程） | `process`：客户机崩溃不拖垮 App | ✅ 真机实测 |
| iOS | iSH-ARM64（App 进程内 是一个已用在生产环境的 有万级用户的 App (OpenMinis) 所使用的框架 - https://zhuanlan.zhihu.com/p/2045570157783807562） | `none`：iSH/内核级崩溃会带走 App | ✅ 模拟器实测（真机待回归） |
| Web | 无 | — | ❌ `UNSUPPORTED_PLATFORM` |

- Android：Alpine **3.23.8** / kernel **6.18.65** / QEMU **11.1.3**，只支持 `arm64-v8a`，
  最低 **Android 7.0（API 24）**。
- iOS：Alpine minirootfs **3.23.8**，最低 **iOS 15**；客户机文件系统用 **realfs**，
  客户机 `/` 直接映射宿主 `<App 容器>/Documents/linuxvm/ish-root`。
- 两个平台都**完全离线**启动（kernel/rootfs/引擎随 App 分发），不需要网络。

---

## 1. 安装与构建

### 1.0 从 0 开始配置（checklist）

下面假设你已经有一个 **Capacitor 8** 的 App（Vue/React/原生壳都行），并且要在里面加
Linux 能力。按顺序做，每一步都有验收标准。

#### 0. 环境

| 要做的事 | 需要的环境 |
|---|---|
| 只写 JS / 跑 Android | Node 22+、npm、Android Studio/SDK、JDK 21、arm64 真机或模拟器 |
| 跑 iOS | **macOS** + Xcode 26（或兼容版本）、iOS 15+ 模拟器/真机 |
| 构建 Android 运行时 | Python 3.10+、网络（下载 Alpine/QEMU，产物约 85MB） |
| iOS 引擎 | **仓库已带预编译引擎/rootfs**，clone 后直接 `npx cap sync ios`；只有升级/改引擎才需要 macOS 重建（见 [ISH-IOS.md](ISH-IOS.md)、[ios/PREBUILT.md](ios/PREBUILT.md)） |

> iOS 的引擎和 Android 的 QEMU 都是**构建期产物**，不入库；干净 clone 必须先跑运行时脚本，
> 否则插件能编译但 `getCapabilities().supported === false`。

#### 1. 把插件装进宿主 App

```bash
# 仓库内开发：根目录已经用 file: 依赖引用了插件
npm install
npm run build          # prebuild 会先 build:plugins（生成各插件 dist/）

# 如果你在自己的 App 里用：
npm install ./plugins/capacitor-linux
npx cap sync
```

验收：`npx cap sync` 的输出里出现 `capacitor-linux`；iOS 还会打印 21 个插件。

#### 2. 生成 Android 运行时

```bash
cd plugins/capacitor-linux
python3 scripts/fetch-linux-runtime.py
```

产物在 `plugins/capacitor-linux/runtime/android/`（gitignore）：

- `assets/linux/{kernel,rootfs.cpio.gz,rootfs.tar,manifest.json}`
- `jniLibs/arm64-v8a/libqemu-system-aarch64.so` + 依赖库

然后必须让宿主 App 允许 QEMU 原生库被解压执行（Capacitor 8 / AGP 默认可能不解压）：

```gradle
// android/app/build.gradle
android {
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}
```

同时确认 `minSdk >= 24`、`abiFilters` 包含 `arm64-v8a`。

验收：`npx cap sync android` 后 APK 里能看到 `lib/arm64-v8a/libqemu-system-aarch64.so`；
`Linux.getCapabilities()` 返回 `supported:true, engine:'qemu-tcg'`。

#### 3. 生成 iOS 运行时

```bash
# 1) 仓库已提交预编译 ios/CapISH.xcframework + ios/ish-headers + rootfs.tar；
#    clone 后不需要编译 iSH，直接生成 SPM 清单。
#    产物来源/校验和/重建方式：ios/PREBUILT.md、ISH-IOS.md
npx cap sync ios

# 2) 如果用了 capacitor-python，仍要生成 Python iOS 运行时
node plugins/capacitor-python/scripts/fetch-python-ios-runtime.mjs
```

宿主 App 的架构必须设 `ARCHS=arm64` 且 `EXCLUDED_ARCHS=x86_64`（iSH-ARM64 没有 x86_64 切片）：

```bash
xcodebuild -project ios/App/App.xcodeproj -scheme App \
  -destination 'platform=iOS Simulator,name=iPhone 17' \
  ARCHS=arm64 ONLY_ACTIVE_ARCH=NO EXCLUDED_ARCHS=x86_64 \
  -derivedDataPath build/ios CODE_SIGNING_ALLOWED=NO build
```

验收：App 启动后 `Linux.getCapabilities()` 返回 `supported:true, engine:'ish-arm64'`；
`start()` 成功，`getStatus().running === true`。

#### 4. 最小可用 JS

```ts
import { Linux } from 'capacitor-linux';

const caps = await Linux.getCapabilities();
if (!caps.supported) throw new Error(caps.reasons.join('; '));

const consoleOut = await Linux.addListener('consoleOutput', (e) => {
  console.log(e.stream, e.data);
});

await Linux.start({ bootTimeoutMs: 180000 });   // iOS 首次解包 rootfs
const r = await Linux.exec({ command: 'uname -a; cat /etc/alpine-release' });
console.log(r.code, r.stdout, r.stderr);

const share = await Linux.getShareDir();
console.log(share.hostPath, share.guestPath);   // 宿主目录 <-> /mnt/host

await Linux.stop();
await consoleOut.remove();
```

验收：`r.code === 0`，stdout 里有 `aarch64` 和 Alpine 版本；`share.hostPath` 存在。

#### 5. 按需继续

- 交互式终端：`write()` / `sendKey()` + `consoleOutput`；
- 文件交换：往 `share.hostPath` 写，客户机 `/mnt/host` 读；
- 持久化（仅 Android）：`start({ rootfsMode: 'disk' })`；
- 状态：`vmState` 事件（两端都支持）或轮询 `getStatus()`；
- 打包/签名：iOS 引擎是 GPLv3，商用前看 [ISH-IOS.md](ISH-IOS.md) 的许可证说明。

### 1.1 宿主 App

```bash
npm install
npm run build:plugins          # 构建 plugins/*/dist（不入库）
npx cap sync
```

`npm run build` 会通过 `prebuild` 自动跑 `build:plugins`；干净 clone 不需要额外步骤。

### 1.2 Android 运行时

```bash
cd plugins/capacitor-linux
python3 scripts/fetch-linux-runtime.py     # 下载 Alpine/QEMU，生成 runtime/（不入库）
```

构建 APK 时必须允许 native 库解压（QEMU 子进程要从 `nativeLibraryDir` 执行）：

```gradle
android.packaging.jniLibs.useLegacyPackaging = true
```

### 1.3 iOS 运行时

```bash
# 1) 仓库已带预编译引擎（ios/CapISH.xcframework）和 rootfs.tar，直接 sync：
npx cap sync ios

# 2) 如果用了 capacitor-python：
node plugins/capacitor-python/scripts/fetch-python-ios-runtime.mjs

# 3) 只有升级 iSH / 改 scripts/vm/*.c / 改补丁 / 换 rootfs 才重建：
#    bash plugins/capacitor-linux/scripts/fetch-ish-ios-runtime.sh
#    完整说明：ISH-IOS.md；产物来源/校验和：ios/PREBUILT.md
```

> `npx cap copy ios` 不会生成 `packageClassList`，会导致所有插件报
> `plugin is not implemented on ios`。改完插件/依赖后请用 `npx cap sync ios`。

---

## 2. 架构

### Android（QEMU）

```
WebView/JS ──Capacitor──> LinuxPlugin.java ──> LinuxVm.java
                                              ├─ QEMU 子进程（TCG，独立进程）
                                              │    ├─ virtio-blk  disk.img（disk 模式）
                                              │    ├─ virtio-9p    hostPath ↔ /mnt/host
                                              │    └─ chardev socket: ttyAMA0 / ttyAMA1
                                              └─ 提取 assets/linux/{kernel,rootfs} 到 files/linuxvm
```

- `rootfsMode:'ram'`：rootfs 解进内存，启动快、重启还原；
- `rootfsMode:'disk'`：整盘 ext4 落到 `disk.img`，`apk add` 和 `/root` 持久；
- kernel panic 只死 QEMU，App 收到 `vmExited` 后可以重新 `start()`。

### iOS（iSH-ARM64，进程内）

```
WebView/JS ──Capacitor──> LinuxPlugin.swift ──> CapISHBridge (C)
                                                ├─ capish-boot-ios.c   一次性 boot
                                                ├─ capish-shell-ios.c  PTY + /bin/sh -i
                                                └─ capish-rootfs-ios.c 解包 rootfs.tar
```

- **realfs**：客户机 `/` = `<Documents>/linuxvm/ish-root`，没有 `disk.img`；
- **PTY**：`pty_open_fake()` 造 `/dev/pts/N`，常驻 `/bin/sh -i`；`write()`/`sendKey()`
  就是往这个 PTY 写字节，`consoleOutput` 是它的输出；
- **exec**：在同一个 shell 里执行一条命令，用 `\x1fB<id>\x1f` / `\x1fE<id>:code\x1f`
  标记切出 stdout/exit code；
- **共享目录**：`<Documents>/linuxvm/share` 在 boot 时 `do_mount(&realfs, ...)` 到
  `/mnt/host`，双向实时；
- **boot 是一次性的**：`mount_root`/`become_first_process` 不能在同一个进程里做第二次。
  因此 stop/restart 只重启 shell；换 rootfs、`reset({deleteRootfs:true})` 需要重启 App。

---

## 3. API

所有方法返回 Promise。事件用 `addListener`。

### 3.1 `getCapabilities()`

```ts
const caps = await Linux.getCapabilities();
// Android: engine 'qemu-tcg', isolation 'process'
// iOS:     engine 'ish-arm64', isolation 'none'
```

关键字段：`supported`、`engine`、`architecture`、`nativeExecution`、`isolation`、
`apkAvailable`、`persistence`、`minimum`、`reasons`。

### 3.2 `start(options?)` → `LinuxStatus`

| 参数 | Android | iOS | 说明 |
|---|---|---|---|
| `bootTimeoutMs` | ✅ | ✅ | 默认 180000/120000；超时 reject |
| `rootfsArchivePath` | — | ✅ | iOS 首次解包来源；已 boot 后换路径会被拒 |
| `ansiStrip` | ✅ | ✅ | 默认 true；false 时 `consoleOutput` 原样输出 |
| `memoryMb`/`cpus`/`rootfsMode`/`diskSizeMb`/`forwardPorts` | ✅ | ❌ 忽略 | iSH 固定配置 |

iOS 首次启动会自动解包 rootfs；第二次启动复用 `ish-root`。已 boot 后**不要再换 rootfs**。

#### iOS 的 `rootfsMode`

iOS 是**进程内**模拟（iSH realfs）：客户机 `/` 就是 App `Documents/linuxvm/ish-root/` 这个宿主目录，
没有独立的磁盘镜像，所以：

- `start({ rootfsMode: 'ram' })` 与 `start({ rootfsMode: 'disk' })` **都能正常启动**，
  但 `status.rootfsMode` 恒为 `"disk"`、`persistence` 恒为 `"disk"`（数据本来就在宿主文件系统里，重启 App 也在）；
- 想要"每次全新"的效果用 `reset({ deleteRootfs: true })`（需在 App 重启后执行，见 3.8）；
- `diskSizeMb` / `memoryMb` / `cpus` 在 iOS 上被忽略。

> CI 会分别用 `ram` / `disk` 两种参数各启动一次并跑 `exec`，确认两种入参都不报错
> （`.github/workflows/ios.yml`，结果里 `linuxIos.modes`）。

### 3.3 `stop()` / `restart()`

- Android：`stop()` 先 `poweroff`，8 秒不退再杀；`restart()` 重启 VM 进程。
- iOS：只杀/重启客户机 shell，boot 状态保留；`stop()` 后可以再次 `start()` 拉新 shell。
- iOS 启动过程中调用 `stop()` 会返回 `BUSY_STARTING`（boot 是不可取消的进程级初始化）。

### 3.4 `write({ data, encoding? })`

往客户机 stdin 写字节。

- `encoding: 'utf8' | 'base64'`（默认 utf8）；
- 大段写入会循环写完（最多等 0.5s），失败返回 `WRITE_PARTIAL`；
- 这就是键盘输入：`write({data:'ls\n'})`、给 `read`/REPL 喂数据。
- **这是最快、也是最常用的执行方式**（真机实测 `echo` 往返 15–36ms、`ls` 225ms）；
  与 `exec()` 的延迟差异和原因见 [3.5 末尾](#延迟write终端vs-execapi--务必分清)。

#### 大段写入（粘贴脚本 / 灌数据）与 `WRITE_PARTIAL`

控制台 socket 写是**阻塞**的：客户机不消费时（前台跑着长命令、或一次贴了很大一段），
写会卡住。两端都做了有界处理：

| 平台 | 行为 |
|---|---|
| Android | 写入放到**专用写线程**，`write()` 最多等 **5s**、`sendKey()` 每次最多 **2s**；超时 reject `WRITE_PARTIAL`，**数据仍在后台继续写**（不丢） |
| iOS | C 层循环写，客户机不消费时最多等 **~0.5s**，返回已写字节数 → reject `WRITE_PARTIAL`；**剩余部分丢弃**（需要重发） |

实测（Android 真机，1 MiB 灌进不读控制台的客户机）：
`{"ok":false,"err":"WRITE_PARTIAL…","ms":5095}` —— 5.1s 返回，不再把 ioWorker 卡死；
随后 `stop()` 正常（3s 内 poweroff 写不出去就强杀 QEMU）。

> 建议：单次 `write()` 不要超过几十 KB；大段内容分块写，并在收到 `WRITE_PARTIAL`
> 时从"已写字节数"（Android 的 `written` 字段）/ 自行切分的位置继续。

#### `sendKey({ key, repeat? })`

| 分组 | 键 |
|---|---|
| 控制键 | `ctrl+a` … `ctrl+z` |
| 编辑 | `enter`、`tab`、`shift+tab`、`backspace`、`escape`、`space` |
| 光标/翻页 | `up/down/left/right/home/end/pageup/pagedown/insert/delete` |
| 功能键 | `f1` … `f12` |
| 特殊 | `pause`、`break` |

`repeat` 1..100；键名大小写不敏感，接受 `return`/`esc`/`pgup`/`pgdn`/`del`/`ins`。

### 3.5 `exec({ command, timeoutMs? })` → `LinuxExecResult`

```ts
interface LinuxExecResult {
  code: number;        // 退出码；超时 iOS=-3、Android=-1；中断=130
  stdout: string;
  stderr: string;      // iOS 目前与 stdout 合并，恒为空
  durationMs: number;
  timedOut: boolean;
  interrupted: boolean;
}
```

- 同一时刻只允许一个 `exec()`；iOS 第二个会立刻 `BUSY`，Android 会排队；
- 超时会 kill 掉命令（**Android 2026-12-04 起**：超时/中断都不会堵住后续 exec）；
- iOS 执行 `sendKey('ctrl+c')`/`break` 会立刻返回 `{code:130, interrupted:true}`；
- **Android 的 exec 不走终端**（见下），所以命令输出**不会**出现在 `consoleOutput`；
  用户终端的 `write()`/`sendKey()` 行为不受影响。

- **输出有上限**：单条命令的 stdout/stderr 各自最多 **8 MiB**，超出会被截断并带上
  `[capinux: output truncated…]` 标记（Android 读文件时截断；iOS 保留尾部 8 MiB）。
  这样 `cat` 一个大文件不会把 App 内存打爆。要处理更大的输出，请把结果写进
  `getShareDir()` 的共享目录、由宿主分块读取。

#### Android 的 exec 通道（2026-12-04 重做）

早期实现把命令写进用户终端（`/dev/ttyAMA0`），于是 Ctrl-C 会打乱 tty 的前台进程组，
把交互 shell 一起带走 —— 表现为"中断之后下一次 exec 永远等不到输出"（时序竞态，修不干净）。
现在改成**文件通道**，彻底和 tty 解耦：

```
宿主    → share/.capinux-exec/req-<id>          （文件内容就是命令）
客户机  → /run/exec-agent.sh（setsid 常驻，20ms 轮询）
             ( . req-<id>; rc=$?; rm -f req-<id>; exit $rc )
                 > out-<id> 2> err-<id> &
             轮询 kill-<id> → kill -9 -$child（整组，子进程不会残留）
             写 code-<id>.tmp 再 mv 成 code-<id>（原子）
宿主    → 轮询 code-<id>，读 out/err/code，清理
```

- 中断：`sendKey('ctrl+c')` 在 exec 期间只是**创建 `kill-<id>`**，不往 tty 写 0x03；
- 超时同样会 kill，并等代理收尾（最多 3s），所以超时后下一次 exec 立刻可用；
- 代理没起来（9p 没挂上等）会快速失败：`EXEC_AGENT_UNAVAILABLE`；
- 代价：单次 exec 约 **2.5s**（TCG 下起进程 + 9p 往返），比旧终端方式慢，
  但换来的是"中断/超时之后不会卡死"。

#### 延迟：`write()`（终端）vs `exec()`（API）—— 务必分清

**只有 `exec()` 慢；往终端里写命令（也就是用户手动输入的那条路径）是快的。**
真机（arm64，QEMU TCG）实测：

| 路径 | 命令 | 延迟 |
|---|---|---|
| `write({data:'echo X\n'})` → 等 `consoleOutput` 里出现 `X` | `echo` | **15–36 ms** |
| 同上 | `ls -al /etc \| head -3` | **225 ms** |
| `exec({command:'echo X'})` | `echo` | **1640–2495 ms** |

**为什么差这么多**

终端路径：命令跑在常驻的交互 shell 里 —— **零轮询、零额外 fork、零文件往返**，
`echo` 是 shell 内建；`ls` 只 fork 一次（TCG 下一次 fork ≈ 200–300ms）。

`exec()` 路径：走上面的 9p 文件通道，一条命令要付出：

| 开销 | 实测 |
|---|---|
| 代理轮询取件（`sleep 0.05` 每轮要 fork 一次 busybox） | ≈ 300 ms/轮 |
| 用子 shell 执行命令（为了能整组 kill） | ≈ 300 ms |
| 回写 `out` / `err` / `code` 三个 9p 文件 | ≈ 150 ms/个 |
| 等待循环里的 `sleep` 轮询 | ≈ 300–340 ms/轮 |

根因是 **QEMU TCG 纯软件模拟 ARM：fork/exec ≈ 300ms**（客户机内基准：本地文件创建 120ms、
9p 文件创建 146ms、子 shell 298ms、`sleep 0.02` 340ms、`/bin/true` 474ms）。
宿主侧可忽略（写请求 3–9ms、读结果 2–5ms）。

**为什么 exec 不直接用终端那条快路径**

早期实现就是那么做的（exec 写进 `ttyAMA0`），结果是最初那个 bug：
Ctrl-C 打乱 tty 的前台进程组，把交互 shell 一起带走，之后 exec 永久超时。
exec 走独立文件通道是**为正确性付的性能代价**，不是实现缺陷。

**建议（按用途选）**

| 用途 | 用哪个 | 延迟 |
|---|---|---|
| 终端 UI、交互式命令、需要流式输出 | `write()` + 监听 `consoleOutput` | 15–250 ms |
| 一次性取结果（要 `code`/`stdout`/`stderr`、要超时、要隔离） | `exec()` | ~2 s |
| 需要中断正在跑的命令 | `exec()` + `sendKey('ctrl+c')` | 立即返回 130 |

两者互不干扰：exec 的输出不会进 `consoleOutput`，终端里敲命令也不会被 exec 卡住。

> 还能把 exec 优化到 ~1s（合并结果文件、等待循环换 `wait` + 后台看门狗），
> 但**到不了 40ms 那一档** —— 那需要"在常驻 shell 里直接执行"，也就是回到写 tty 的老路，
> 会重新引入"中断后卡死"。当前版本（2026-12-04）选择保持稳定，接受 ~2s。

### 3.6 `getShareDir()`

```ts
const share = await Linux.getShareDir();
// Android: hostPath=<files>/linuxvm/share, guestPath=/mnt/host, available=true
// iOS:     hostPath=<Documents>/linuxvm/share, guestPath=/mnt/host,
//          mounted=true, available=true
```

- Android：9p over virtio；
- iOS：realfs 直接挂载，双向实时；`share/` 在 `ish-root` 外面，重装 App 不丢；
- 写入 `hostPath` 后客户机立刻能在 `/mnt/host` 读到；反过来客户机写 `/mnt/host`，
  宿主直接读 `hostPath`。

### 3.7 端口转发（`setPortForward` / `setPortForwardEnabled` / `removePortForward` / `listPortForwards`）

把客户机里的 TCP 服务暴露到**宿主 loopback**：

```
宿主 127.0.0.1:<hostPort>  ->  客户机 127.0.0.1:<guestPort>
```

> 只支持 TCP，只绑定 `127.0.0.1`，不会暴露到局域网；UDP 暂不支持。

#### API

```ts
await Linux.start();

// 设置/覆盖一条规则，enabled 默认 true
const rule = await Linux.setPortForward({ hostPort: 28080, guestPort: 80 });
// { hostPort: 28080, guestPort: 80, enabled: true, active: true }

// 单独开关（规则必须已存在）
await Linux.setPortForwardEnabled({ hostPort: 28080, enabled: false });
await Linux.setPortForwardEnabled({ hostPort: 28080, enabled: true });

// 查看/删除
const { forwards } = await Linux.listPortForwards();
await Linux.removePortForward({ hostPort: 28080 });
```

| 方法 | 参数 | 返回 |
|---|---|---|
| `setPortForward` | `{ hostPort, guestPort, enabled? }` | `{ hostPort, guestPort, enabled, active }` |
| `setPortForwardEnabled` | `{ hostPort, enabled }` | `{ hostPort, guestPort, enabled, active }` |
| `removePortForward` | `{ hostPort }` | `{ removed }` |
| `listPortForwards` | — | `{ forwards: [...] }` |

规则可以在 `start()` **之前**设置，start 成功后会自动启用；`stop()` 会停止监听但保留规则，
下次 `start()` 恢复；`reset()` 会清空所有规则。最多 **64** 条规则；`hostPort` 不能等于
`guestPort`；同一 `hostPort` 重复设置会覆盖旧规则。iOS 侧如果 host/guest 都没变，
重复 `setPortForward` 只更新 enabled、复用现有 listener，不会 stop/start（避免
`NWListener.cancel()` 异步释放端口导致紧接 bind 报 `EADDRINUSE`）；只有 guestPort
变化才重建，并等旧 listener 真正 cancelled 后再绑定。

`enabled` 是**期望状态**，`active` 是**当前是否真的在监听**：`stop()` 后规则仍在，
`enabled` 仍为 true，但 `active` 为 false。`getStatus().portForwards` 也带这两个字段。

#### 推荐调用顺序（最重要）

```ts
// 1. 先启动 VM（boot/shell 就绪）
await Linux.start();

// 2. 再在客户机里启动服务，确认它真的在 listen
await Linux.exec({ command: 'nc -l -p 18080' }); // 或 nginx/python -m http.server 等

// 3. 最后设置转发（默认 enabled=true）
await Linux.setPortForward({ hostPort: 28080, guestPort: 18080 });

// 4. 宿主访问
//    http://127.0.0.1:28080/

// 5. 用完关闭/删除
await Linux.setPortForwardEnabled({ hostPort: 28080, enabled: false });
await Linux.removePortForward({ hostPort: 28080 });
```

为什么这个顺序最好：

- `start()` 之前设置也能工作（规则会被保存，boot 后恢复监听），但此时宿主端口已经被
  代理占住，而 guest 服务还没起来，浏览器会“连上但没响应”；
- `setPortForward()` 默认 `enabled:true`，**不需要**再点一次“开启转发”；
  再点只是幂等更新，不会重新绑定；
- 先确认 guest 服务已启动，再设置转发，最容易定位“是转发问题还是服务没起来”。

#### 平台实现

| | Android | iOS |
|---|---|---|
| 实现 | QEMU user-net `hostfwd`，通过 QEMU HMP monitor 动态 `hostfwd_add/remove` | App 内 `Network.framework` TCP 代理，转发到 guest loopback |
| 启动时 | 已启用规则写进 `-netdev ...,hostfwd=...` | `start()` 成功后按规则启动监听 |
| 运行时 | monitor `hostfwd_add net0 tcp:127.0.0.1:<host>-:<guest>`；VM 启动/停止中返回 `BUSY_STARTING` | 新建/销毁 `NWListener`；启动失败会回滚/报错 |
| 前提 | QEMU 已启动；宿主端口未被占用 | 客户机 shell 已运行；宿主端口未被占用 |

#### 示例：访问客户机 HTTP

```ts
await Linux.start();
await Linux.exec({
  command: 'mkdir -p /tmp/www; echo hello > /tmp/www/index.html; ' +
           '(while true; do printf "HTTP/1.1 200 OK\r\nContent-Length: 3\r\n\r\nOK\n" | nc -l -p 18080; done) >/dev/null 2>&1 &',
});
await Linux.setPortForward({ hostPort: 28080, guestPort: 18080 });
// 宿主浏览器/curl: http://127.0.0.1:28080/
```

#### 已实测（iOS 26.5 模拟器）

- guest 用 `nc -l -p 18080` 起服务，`setPortForward({hostPort:28080,guestPort:18080})`；
- 宿主 `curl http://127.0.0.1:28080/` → `HTTP/1.1 200 OK` + `OK`；
- `setPortForwardEnabled(false)` → curl `Failed to connect`；
- 再 `enable` → curl 恢复；
- `removePortForward` 后 `listPortForwards().forwards === []`。

#### ⚠️ 测试注意事项：不要在 iOS 模拟器里打开 Safari

**正确做法（iOS 模拟器）：**

1. App 保持在 Linux 实验台前台；
2. 点“一键 HTTP 测试”，或先启动 guest 服务并设置转发；
3. 在 **Mac 的 Safari/终端** 访问：
   ```bash
   curl -i http://127.0.0.1:28080/
   # 或 open -a Safari http://127.0.0.1:28080/
   ```

**错误做法：**

- **不要切到 iOS 模拟器里的 Safari 打开 `http://127.0.0.1:28080/`**。
  一旦切到 Safari，App 进入后台，iOS 可能挂起 `NWListener`/App 进程，端口转发就会停，
  Safari 会一直转圈；这不是转发逻辑失败。
- 同理，测试期间不要把 App 切到后台，也不要锁屏。

**如果 Mac Safari 仍然一直加载：**

1. 先用 `curl -v http://127.0.0.1:28080/` 确认是否有响应；
2. 检查 guest 服务的 HTTP 头：`Content-Length` 必须和实际 body 一致，并加
   `Connection: close`，否则 HTTP/1.1 keep-alive 会让 Safari 等；
3. 页面旧版“一键 HTTP 测试”曾声明 `Content-Length: 10` 但 body 是 11 字节
   （`PORT-FWD-OK`），Safari 会一直等；现已改为 11，并加 `Connection: close` + `nc -w 1`；
4. 确认宿主 `127.0.0.1:28080` 没有被其它程序占用；
5. 用 `listPortForwards()` 看规则 `active` 是否为 true。

Android 的 monitor 路径已实现但本机没有 Android 环境，未编译/未真机验证。

页面里的 **Linux 实验台 → 端口转发** 区域也提供了 `设置/开启/关闭/列表/删除` 和
**一键 HTTP 测试** 按钮，方便手动验证。

### 3.8 `reset({ deleteDisk?, deleteRootfs? })`

- Android：重建 VM/删 `disk.img`；
- iOS：只删文件 + 杀 shell，**不会重新 boot**。boot 是进程级一次性初始化，所以
  `deleteRootfs:true` 在“已 boot”的进程里会被拒绝（`RESTART_APP_REQUIRED`）。

#### iOS 的状态与可执行的操作

| 当前 `capish_start_state()` | 含义 | `reset({deleteRootfs:true})` |
|---|---|---|
| 0 | idle：App 刚启动，还没 boot | ✅ 允许；下次 `start()` 会重新解包 |
| 1 | booting | ❌ `BUSY_STARTING`（等 start 完成） |
| 2 | ready：boot 过（即使已经 `stop()`） | ❌ `RESTART_APP_REQUIRED`，必须杀掉 App 重开 |
| 3 | failed：上次 boot 失败 | ⚠️ 代码会复位状态并删文件，但 iSH 可能只初始化了一半；建议重启 App |

**删除并重建 iOS rootfs 的完整流程：**

1. 从系统任务管理器**杀掉 App**（不是只 `stop()`）；
2. 重新打开 App，**不要先 `start()`**；
3. 调用：
   ```ts
   await Linux.reset({ deleteRootfs: true, deleteDisk: true });
   ```
   会删除：
   - `Documents/linuxvm/ish-root`（客户机 `/`）
   - `Documents/linuxvm/.rootfs-ok`（解包 marker）
   - `Documents/linuxvm/boot.log`
   - 不会删除 `Documents/linuxvm/share` 和 rootfs 源包；
4. 再调用 `start()`，插件会重新解包 rootfs、重新 boot：
   ```ts
   await Linux.start({ bootTimeoutMs: 180000 });
   await Linux.exec({ command: 'echo REBUILT-$((5+5))' }); // REBUILT-10
   ```
5. 如果 `reset()` 仍抛 `RESTART_APP_REQUIRED`，说明当前进程已经 boot 过，回到第 1 步。

**只清运行时、保留 rootfs：**

```ts
await Linux.reset({ deleteRootfs: false, deleteDisk: true });
```

这会杀 shell、删 `boot.log`，保留 `ish-root`；之后 `start()` 只重新拉 shell，不会重新解包。

**实测（iOS 26.5 模拟器）：**

- 未 boot 时 `reset({deleteRootfs:true, deleteDisk:true})` → 删除 3 个路径，释放约 8.6MB；
- 随后 `start()` → 重新解包 + boot，`shellPid:2`；
- `exec('echo REBUILT-$((5+5))')` → `REBUILT-10`；
- 已 boot 时再 `reset({deleteRootfs:true})` → `RESTART_APP_REQUIRED`。

**为什么不支持进程内重建：** iSH 的 `mount_root` / `become_first_process` 只能做一次；
同一进程二次 boot 未验证，可能直接崩 App。iOS 也不允许 App 自己终止/重启，所以只能由
用户手动杀 App 后再 reset。

### 3.9 `getInfo()` / `getStatus()`

- `getInfo()`：发行版/引擎/版本、运行时文件存在性、`runtimeExtracted`、`runtimeBundled`、
  `shareMounted`（iOS）、`state`。
- `getStatus()`：`state`、`running`、`shellPid`/`pid`、`startedAt`、`uptimeMs`、`memoryMb`、
  `cpus`、`persistence`、`lastError` 等。`vmState` 事件两端都有；`vmExited` 只有 Android（iOS 是进程内模拟，没有独立的 VM 进程退出；shell 意外退出会通过 `vmState` 回落 `stopped` 体现）。

### 3.10 apk 源（`setApkMirror` / `getApkMirror`）

客户机默认用官方 CDN（`dl-cdn.alpinelinux.org`）。国内网络下 `apk update` / `apk add`
会很慢，这里可以换成任意镜像：

```ts
// base 地址：客户机会自动补成 <base>/v<major.minor>/main 与 .../community
await Linux.setApkMirror({ url: 'https://mirrors.tuna.tsinghua.edu.cn/alpine' });

// 或者直接给完整的 repositories 内容（多行）
await Linux.setApkMirror({
  lines: [
    'https://mirrors.aliyun.com/alpine/v3.23/main',
    'https://mirrors.aliyun.com/alpine/v3.23/community',
  ],
});

// 恢复出厂默认源
await Linux.setApkMirror({});

const cur = await Linux.getApkMirror();
// { url: 'https://mirrors.tuna.tsinghua.edu.cn/alpine', lines: [...], configured: true }
```

- 返回值：`{ url, lines, configured, applied }`，`applied` 表示是否已在运行中的客户机里立即生效；
- 配置写在**9p 共享目录**的 `.capinux-mirror` 里，所以 **ram / disk 两种模式重启后都保留**，
  客户机开机时会自动应用（`/etc/capinux/apply-mirror.sh`）；
- 虚拟机没启动时也可以调用，只是存配置（`applied:false`）；
- 恢复默认源用 `setApkMirror({})`；
- 平台差异：Android 写到 9p 共享目录再由客户机开机应用；iOS 是 realfs（客户机 `/` 就是宿主
  `ish-root/`），直接写 `<root>/etc/apk/repositories`，同样在每次 `start()` 后自动重新应用。

#### 为什么 `apk add` 这么慢（实测数据，arm64 真机）

```
apk update                        54.6 s
apk add --no-cache python3       110.9 s   → OK: 50.2 MiB in 33 packages
apk add --no-cache file           72.5 s   → OK: 18.3 MiB in 18 packages
```

原因按影响从大到小：

| 原因 | 说明 |
|---|---|
| **客户机是纯软件模拟（QEMU TCG）** | 每条指令都要解释执行，解 gzip / 校验 sha256 / 写文件这些 CPU 活在 arm64 手机上慢 10–30 倍 |
| **APKINDEX 解析** | `apk update` 要解压并解析 main + community 两个索引（~1 万条包），这一步几乎全是 CPU，所以换镜像也快不了（镜像 58.7s vs 默认 50.1s） |
| **包体积** | `python3` 连依赖 33 个包 / 50 MiB，`file` 18 MiB；下载只占其中一小部分 |
| **`--no-cache` 每次都重新拉索引** | ram 模式下索引不落盘，每次 `apk add --no-cache` 都要重新 `update` |
| **首次启动解包 rootfs** | disk 模式第一次启动要 mkfs + 解包（~1 分钟），之后不再重复 |

**怎么变快**

1. 用 **disk 模式**（`start({ rootfsMode: 'disk' })`）：索引和包都在磁盘上，
   后续 `apk add` 不再重新 `apk update`，重启也保留；
2. 不需要最新索引时用 `apk add`（不带 `--no-cache`），命中缓存更快；
3. 网络慢/被墙时用 `setApkMirror()` 换国内镜像（对下载阶段有效，解析阶段无解）；
4. 大包（`python3`、`gcc` 等）预留 1–3 分钟，别当它卡死；
5. 真要频繁装包，建议在 disk 模式下一次性装好再日常使用。

### 3.10 事件

| 事件 | Android | iOS | 说明 |
|---|---|---|---|
| `consoleOutput` | ✅ stdout/stderr | ✅ 仅 stdout（stderr 合并） | 流式终端输出；iOS 跨 chunk 的 ANSI 序列由有状态过滤器处理 |
| `vmState` | ✅ | ❌ | 状态变化 |
| `vmExited` | ✅ | ❌ | VM/进程退出 |
| `engineLog` | ✅ | ❌ | QEMU/iSH 引擎日志 |

---

## 4. Android 细节

### 4.1 持久化模式

| 模式 | 启动 | 持久化 | 适用 |
|---|---|---|---|
| `rootfsMode:'ram'`（默认） | ~25s | 无（重启还原） | 临时命令、CI |
| `rootfsMode:'disk'` | 首次 ~60s，之后 ~40s | 整盘持久（`disk.img`，sparse） | 装包、长期环境 |

`diskSizeMb` 64..8192（默认 disk 模式 2048）；`disk.img` **只允许增大**，缩容会拒绝，
避免截断 ext4。`persistent:true` 是旧写法，等价 `rootfsMode:'disk'`。

### 4.2 共享目录

QEMU `-virtfs local,path=<files>/linuxvm/share,mount_tag=host0`，客户机 `/init` 加载
`9pnet_virtio`/`9p` 后挂到 `/mnt/host`。如果 `/mnt/host` 为空，先看
`dmesg | grep 9p` 和模块版本是否与内核匹配。

### 4.3 Android 稳定性审计（2026-12-02）

> 以下 Android 修复/结论是**静态审计**：本机没有 Android SDK/真机，未编译、未回归。

**已修复（静态）**

| 问题 | 修复 |
|---|---|
| `getCapabilities` 的 Java `String[]` 被序列化成 `[Ljava.lang.String;@...` | `minimum.abis`/`reasons` 改用 `JSArray` |
| boot 失败后 `waitForExit` 把 `ERROR` 覆盖成 `CRASHED` | `prevState==ERROR` 时保留 `ERROR` |
| `String.join` 是 API 26，minSdk 24 上 `NoSuchMethodError` | 手写 `joinArgs()` |
| `pb.start()` 异常后 state 卡在 `STARTING` | catch 后回滚 `ERROR` |
| QEMU 启动中退出时 `readyLatch` 不释放 | `waitForExit` 里 countDown |
| ready 后无条件 `RUNNING`，覆盖 stop/崩溃 | 只在 `STARTING` 且进程存活时置 RUNNING |
| base64 非法输入抛异常可能崩 App | catch 后 reject `INVALID_ARGUMENT` |
| `restart()` 不校验参数 | 与 `start()` 相同校验 |
| `disk.img` 缩容截断 ext4 | 只允许增长 |
| `ExecCapture` 无上限（OOM/正则 O(n²)） | 4MB 上限，超限截断 `code=-2` |
| exec 临时脚本不清理 | 执行后 `rm -f` |
| shareDir 创建失败无感知 | 直接 `IOException` |
| 缺 `proguard-rules.pro` | 补空文件 |

**已修复（2026-12-02 → 12-04）**

| 问题 | 修复方式 |
|---|---|
| 每个 socket chunk 独立 UTF-8 解码（中文/emoji 变 `�`） | 增量 `CharsetDecoder` |
| ANSI 过滤按 chunk（半截转义漏出） | 有状态 `AnsiStreamFilter` |
| Ctrl-C 之后下一次 exec 超时 | exec 改**文件通道**，与 tty 彻底解耦（见 3.5） |
| exec 重发导致命令可能执行多次 | 文件通道无 BEGIN 标记，不需要重发 |
| exec 命令行超过 guest 4KB 行缓冲 | 命令写成文件（`sh` 读文件，无行长限制） |
| `stop()` 的 poweroff 被前台 exec 读取 | exec 不再占用终端 |
| interrupt 判定竞态 | `execInFlightId` + `kill-<id>` 文件，同一把锁 |
| 超时后代理被堵死 | 超时也 kill 进程组，并等代理收尾 |

**仍存在（优先级从高到低）**

| 问题 | 影响 | 建议 |
|---|---|---|
| `start()` 准备阶段不可取消，期间 `stop()` 可能 no-op | 用户以为停了，VM 随后启动 | 加 startRequested/cancelRequested 检查点 |
| 每代 start 的 socket/pump/latch 共享字段 | 旧 waiter 可能误伤新一代 | 按 generation 隔离 |
| `stop()` 的 `poweroff` 仍写在 console 上 | 用户正在输入时可能被拼到半行 | 用 monitor 的 `system_powerdown` 或单独串口 |
| console socket 连不上仍等满 bootTimeout | 失败慢 | 立即 kill + `CONSOLE_UNAVAILABLE` |
| `reset()` 不确认 QEMU 死亡就删文件 | 数据错乱 | 等 STOPPED，否则 `RESET_FAILED` |
| `getInfo/getStatus/getShareDir` 磁盘 I/O 在 bridge 线程 | 轮询阻塞其它插件 | 缓存/异步 |
| exec 单次约 2.5s（TCG 起进程 + 9p 往返） | 频繁调用偏慢 | 热路径可考虑常驻 shell + 命名管道（需 9p 支持 FIFO） |
| exec 依赖 9p 共享目录挂载 | 挂载失败时 exec 不可用（有明确报错） | 启动时校验并提示 |
| stderr pump 退出后 `stderrAvailable` 不更新 | exec 等满 timeout | pump 退出置 false |
| exec 并发 Android 排队、iOS BUSY | 跨平台不一致 | 统一语义 |

### 4.4 测试范围与限制（重要：x86_64 模拟器跑不了 Linux）

插件的 Linux 运行时**只有 arm64 构建**：

- Android 侧打包的是 `qemu-system-aarch64`（arm64 原生二进制）；
- 客户机内核与 rootfs 同样是 **aarch64**（Alpine minirootfs）。

因此：

| 环境 | 能否跑 Linux | 能测什么 |
|---|---|---|
| **arm64 真机**（绝大多数手机） | ✅ 可以 | 全部功能（启动/exec/流式终端/9p/apk/端口转发…） |
| **x86_64 模拟器**（Pixel_6 / API 36 等，Intel/AMD 宿主） | ❌ 不行 | 插件加载、各 API 的**优雅降级**、端口转发规则管理、`reset()` 等 |
| arm64 宿主上的 arm64 AVD（如 Apple Silicon） | ✅ 理论可以 | 与真机相同（未在 CI 中启用） |

**在 x86_64 模拟器上的正确预期**（不是 bug）：

```ts
const caps = await Linux.getCapabilities();
// { supported: false,
//   minimum: { abis: ['arm64-v8a'] },
//   reasons: ['this device has no arm64-v8a ABI; the bundled QEMU emulator is arm64 only'] }

await Linux.start();   // ❌ reject: UNSUPPORTED_DEVICE: arm64-v8a is required
await Linux.restart(); // ❌ reject: UNSUPPORTED_DEVICE（同样有守卫）
await Linux.exec({ command: 'echo hi' }); // ❌ reject: VM_NOT_RUNNING
```

模拟器上仍然可用（且应当正常）的：

- `getCapabilities()` / `getStatus()` / `getInfo()` / `getShareDir()`；
- `setPortForward()` / `listPortForwards()` / `removePortForward()`（未启动时只存规则，`active:false`）；
- `stop()`（未启动时直接返回状态）与 `reset()`（清理文件、不崩溃）。

自检方法：用 `VITE_AUTOTEST_ONLY=emu` 构建，应用启动后会跑
`capacitor-linux` 的降级探针，控制台输出 `PLUGIN_EMU ...` 若干行；
真机功能验收用 `VITE_AUTOTEST_ONLY=final`，压力测试用 `VITE_AUTOTEST_ONLY=stress`。

> 结论：**功能验证必须在 arm64 真机上做**；x86_64 模拟器只用来验证
> "不支持时不崩溃、错误信息清楚"。不要因为模拟器起不来 Linux 就认为插件有问题。

---

### 4.6 已知限制（评估过，决定不修）

这些不是 bug，是刻意的取舍；列出来免得后来人重复排查：

| 项 | 平台 | 说明 / 为什么保留 |
|---|---|---|
| 没有 `vmExited` 事件 | iOS | iOS 是进程内模拟，没有"VM 进程"可退出；shell 意外退出通过 `vmState: stopped` 体现（`vmExited` 只有 Android 有） |
| `getCapabilities().persistence` 恒为 `"disk"` | Android | 它表达"这个平台**支持**磁盘持久化"；当前实际模式看 `getStatus().persistence` / `rootfsMode` |
| `getInfo()` 有少量文件 I/O 在 bridge 线程 | Android | 只是 stat/长度，几十毫秒；改成异步会破坏"同步返回信息"的 API 形态 |
| exec 的原始输出在客户机写 `/tmp` | Android | ram 模式下 `/tmp` 是 tmpfs；超大输出会先在客户机侧失败（ENOSPC），宿主侧另有 8 MiB 读取上限保护 App |
| `write()` 超时后的剩余字节 | 两端 | Android 在后台继续写完；iOS 丢弃剩余并报 `WRITE_PARTIAL`。两者都会 reject，调用方按需重发 |
| 端口转发只支持 TCP | 两端 | UDP 需要单独的数据报代理，不在当前 API 范围（`setPortForward` 语义就是 TCP） |

> 其余历史问题（ANSI 跨 chunk、UTF-8 跨 chunk、exec 中断后卡死、大段写入阻塞、
> 端口转发重复端口、iOS WebView 重载丢输出等）都已修复，见 4.3 的"已修复"表。

---

## 5. iOS 细节

### 5.1 当前能力

- boot：`capish_boot_sync()` 挂 realfs、/proc、/dev/pts、/mnt/host，然后
  `become_first_process()` + `task_start(init)`；
- shell：`capish_shell_start()` 创建 PTY + `/bin/sh -i`；`write/sendKey` 可用；
- exec：标记协议，命令结果从 shell 输出里切；
- share：realfs 挂载，双向；
- ANSI：`AnsiStreamFilter` 跨 chunk 暂存 CSI/OSC/0x1f/ESC。

### 5.2 限制（务必看）

- **隔离 `none`**：客户机用户态程序崩溃通常只死该任务；但 iSH `die()`/assert/
  内核级 panic 会 abort 宿主进程，App 一起挂；guest 吃满内存可能被 iOS jetsam 杀；
- **boot 一次性**：已 boot 后不能换/重解 rootfs；`reset({deleteRootfs:true})` 被拒，需杀 App 重开（流程见 3.7）；
- **无 `vmState/vmExited/engineLog`**：只能轮询 `getStatus()`；
- **stderr 合并**：`exec().stderr` 恒为空；
- **exec 并发 BUSY**；
- **没有 lib-dynload**：`ssl/sqlite3/_struct` 等 C 扩展不可用；`ios/requirements.txt`
  只适合纯 Python 包（当前是 `typing_extensions`）；
- **无设备节点 0/15**：`/dev/null` 等缺失（iSH realfs + iOS 禁 mknod）；
- **rootfs 重装会重新解包**（`share/` 不受影响）；
- **真机未回归**：目前只在 iOS 26.5 模拟器实测。

### 5.3 iOS 测试

```bash
npm run verify:ios            # 静态 wiring 检查
VITE_AUTOTEST=1 npm run build # 全量 autotest 构建
npx cap sync ios
xcodebuild ... -destination 'id=<UDID>' build
xcrun simctl install <UDID> App.app
xcrun simctl launch --console-pty <UDID> com.myapp.testionic
```

`PLUGIN_AUTOTEST_SUMMARY` / `PLUGIN_AUTOTEST_CHUNK` 输出完整结果；未签名模拟器没有
Keychain entitlement，secure-storage 会标记 `skipped`，真机/正常签名不受影响。

---

## 6. 客户机里有什么

- Alpine minirootfs（busybox、apk、musl）；
- `/bin/sh`、常见 busybox 工具；`apk add` 可装纯 Python/命令行包；
- Android：QEMU virt 内核 + 9p；iOS：iSH 内核 + realfs；
- 没有 systemd/ssh/图形；设备节点在 iOS 上不完整。

---

## 7. 测试与回归

| 命令 | 作用 |
|---|---|
| `npm run build:plugins` | 构建所有插件 `dist/` |
| `npm run verify:ios` | iOS 插件 wiring/方法/包检查 |
| `npm run audit:plugins` | 结构、jsName、方法数、陈旧引用 |
| `VITE_AUTOTEST=1 npm run build` | 构建全量 autotest（App 启动自动跑） |
| `VITE_AUTOTEST=1 VITE_AUTOTEST_ONLY=linux npm run build` | 只跑 Linux 探针 |

iOS 全量 autotest 当前结果：`ok:true`（secure-storage 在未签名模拟器上 skipped）。
Android 侧没有本机环境，改动均为静态修复；需要 Android SDK/真机回归。

---

## 7.x Android 网络（2026-12-02 修复，真机验证）

**症状**：客户机里 `apk add` 报 `DNS: transient error`，`nslookup` 报
`Network unreachable`；`listPortForwards()` 显示 `active:true` 但数据面不通。

**根因**（两层）：

1. QEMU 给的是 **virtio-mmio** 网卡，而 `virtio_mmio.ko` 原先只在
   `--disk-modules` 里（磁盘模式才加载）。**ram 模式**下没有驱动 → 客户机只有 `lo`，
   没有 `10.0.2.15`、没有默认路由 → DNS 与端口转发全部失效。
   修法：`fetch-linux-runtime.py` 的 `--background-modules` 过滤加上 `virtio_mmio`，
   任何模式启动都会 insmod。
2. `resolv.conf` 里把公网 DNS 放在前面。QEMU SLIRP 的 DNS 代理固定是 **10.0.2.3**，
   1.1.1.1 走 SLIRP 的 UDP 53 常被丢，busybox 解析器会逐个等超时。
   修法：`scripts/vm/init.sh` 写成
   `nameserver 10.0.2.3` → `1.1.1.1` → `8.8.8.8`，并加 `options timeout:1 attempts:1`。

**真机验证**（Pixel/Redmi 均适用）：

```sh
# 客户机网络
adb -s <serial> shell am start -n com.myapp.testionic/.MainActivity
# App 里跑一次 Linux 探针，或直接看客户机输出：
#   ip -o addr   -> 2: eth0 inet 10.0.2.15/24
#   ip route     -> default via 10.0.2.2 dev eth0
#   apk update   -> OK: 27450 distinct packages available

# 端口转发数据面（这条最关键：WebView 里 fetch 会被混合内容拦，必须从电脑侧验）
adb -s <serial> forward tcp:28080 tcp:28080
curl -s http://127.0.0.1:28080/      # -> PORT_FWD_OK
adb -s <serial> forward --remove tcp:28080
```

> **为什么 WebView 里 `fetch('http://127.0.0.1:28080')` 会失败**：Capacitor 页面在
> `https://localhost`，向 `http://` 发请求属于混合内容，会被 WebView 拦掉
> （`network_security_config` 只解决明文传输策略，不管混合内容）。
> 需要验证或使用端口转发时，用**电脑侧**（`adb forward` + `curl`）、
> 或宿主原生 HTTP，不要用页面里的 `fetch`。

## 8. 已知限制（跨平台）

| 限制 | 说明 |
|---|---|
| Web 不支持 | `UNSUPPORTED_PLATFORM` |
| Android 只支持 arm64-v8a / API 24+ | 32 位设备不可用 |
| iOS 真机未回归 | 模拟器 26.5 通过 |
| iOS 引擎是预编译二进制 | `ios/CapISH.xcframework` 已入库（GPLv3），升级/改 C 才需重建；见 `ios/PREBUILT.md` |
| iOS 端口转发只支持 TCP + loopback | 宿主 `127.0.0.1`；UDP 不支持；guest 服务需监听 `127.0.0.1`/`0.0.0.0` |
| iOS 端口转发会被后台挂起 | 切到后台/Safari 模拟器可能暂停 listener；用 Mac Safari/curl 测试 |
| Android 端口转发未真机验证 | monitor hostfwd 已实现但本机无 Android SDK |
| iOS 无独立进程隔离 | 内核级崩溃会带走 App |
| iOS 无 `lib-dynload` | C 扩展（ssl/sqlite3 等）不可用 |
| iOS 无事件 | 轮询 `getStatus()` |
| iOS 已 boot 后不能换 rootfs | 需重启 App |
| Android 仍有 13 个待修项 | 见 4.3 |
| ANSI 过滤 | iOS 已流式；Android 仍按 chunk |
| Python C 扩展 | Android 构建期可装；iOS 需宿主 Run Script |

---

## 9. 排错

### iOS 插件全部 `not implemented`

`npx cap copy ios` 不会生成 `packageClassList`；改用 `npx cap sync ios`。

### iOS `ROOTFS_MISSING`

`ios/Sources/LinuxPlugin/Resources/rootfs.tar` 不存在，或 SPM 没把它打进 bundle。
重新下载并 `npx cap sync ios`。

### iOS `BOOT_TIMEOUT` / `RESTART_APP_REQUIRED`

boot 是进程级一次性的；上次 boot 失败或已 boot 后换 rootfs，只能杀 App 重开。

### iOS `MISSING_ENTITLEMENT`（SecureStorage）

未签名模拟器没有 `keychain-access-groups`；真机/正常签名 App 不受影响。

### Android `/mnt/host` 为空

客户机里 `mount | grep 9p`；没有挂载就检查 9p 模块与内核版本是否匹配。

### Android 启动失败

看 `adb logcat -s CapacitorLinux`；`getInfo().runtimeError` 会提示是否跑过
`fetch-linux-runtime.py` / `extractNativeLibs`。

---

## 10. 维护地图

| 路径 | 作用 |
|---|---|
| `src/definitions.ts` | 公共 TypeScript API |
| `ios/Sources/LinuxPlugin/LinuxPlugin.swift` | iOS Capacitor 门面、生命周期、exec/write |
| `ios/Sources/LinuxPlugin/AnsiStreamFilter.swift` | 跨 chunk ANSI/控制字符过滤 |
| `ios/Sources/CapISHBridge/` | Swift ↔ C 边界；无引擎时是桩 |
| `scripts/vm/capish-boot-ios.c` | 一次性 boot（realfs/共享目录/init） |
| `scripts/vm/capish-shell-ios.c` | PTY + 常驻 shell + 输入/信号 |
| `scripts/vm/capish-rootfs-ios.c` | rootfs.tar 解包 |
| `android/.../LinuxPlugin.java` | Android Capacitor 门面 |
| `android/.../LinuxVm.java` | QEMU 进程、执行、9p、disk |
| `scripts/fetch-linux-runtime.py` | Android 运行时下载/校验 |
| `scripts/fetch-ish-ios-runtime.sh` | iSH 引擎构建 |
| `ISH-IOS.md` | iSH 下载/修改/裁剪/补丁/调试/升级完整说明 |

> iOS 的 Swift/C 代码已经按“文件头 + 维护地图 + 函数注释”整理；改动前先读
> `LinuxPlugin.swift` 顶部注释和两个 C 文件顶部的维护地图。

---

## 11. 升级 Linux / QEMU / iSH

升级不是“改一个版本号”这么简单：Android 的内核和模块必须来自同一个 Alpine 包，
QEMU 依赖 Termux 的库闭包，iOS 的 rootfs/引擎必须和 iSH 的 ABI 对得上。下面按顺序做。

### 11.1 当前锁定版本

| 组件 | 当前 | 锁定位置 |
|---|---|---|
| Alpine | 3.23.8 | `runtime.lock.json → alpine.version` |
| Linux kernel | 6.18.65-r0（release `6.18.65-0-virt`） | `runtime.lock.json → alpine.kernel` |
| Alpine minirootfs | 3.23.8 aarch64 | `runtime.lock.json → alpine.artifacts.minirootfs`；iOS 是单独下载的 `Resources/rootfs.tar` |
| Android QEMU | 1:11.1.3（Termux `qemu-system-aarch64-headless`） | `runtime.lock.json → qemu` |
| iOS 引擎 | `OpenMinis/ish-arm64` 当前 HEAD（本地 vendor 实测 c5c264d） | `scripts/fetch-ish-ios-runtime.sh` 的 `ISH_COMMIT` 默认 `HEAD` |

### 11.2 升级 Alpine / Linux kernel（Android + iOS rootfs）

Alpine 的 `linux-virt` 包一升级，旧版本包会从 main 仓库消失，所以 `sha256` 校验失败通常就是
在提醒你更新 lock。步骤：

1. 打开 `runtime.lock.json`，更新：
   - `alpine.version` / `alpine.releaseBase`（例如 `v3.23` → `v3.24`）；
   - `alpine.kernel.package/version/url/bytes/sha256/image/release`；
   - `alpine.artifacts.minirootfs.path/bytes/sha256`；
   - `alpine.persist.packages` 里 e2fsprogs 及其依赖的版本/sha（只有 Android disk 模式用）；
   - `alpine.modules` 的条目是相对 `lib/modules/<release>/` 的路径；只要新内核的模块布局不变就不用改，变了要同步。
2. 下载新包并算 sha256：
   ```bash
   curl -fLO https://dl-cdn.alpinelinux.org/alpine/v3.24/main/aarch64/linux-virt-<ver>.apk
   shasum -a 256 linux-virt-<ver>.apk
   ```
3. 重新生成 Android 运行时：
   ```bash
   python3 scripts/fetch-linux-runtime.py
   ```
   脚本会校验 kernel/modules 来自同一个包；不一致时客户机会表现为“没网卡 / `/mnt/host` 空”，
   所以不要只替换 kernel 不换 modules。
4. 更新 iOS 的 rootfs（独立于 lock）：
   ```bash
   curl -fL -o ios/Sources/LinuxPlugin/Resources/rootfs.tar \
     https://dl-cdn.alpinelinux.org/alpine/v3.24/releases/aarch64/alpine-minirootfs-3.24.x-aarch64.tar.gz
   npx cap sync ios
   ```
   iOS 不需要 Alpine 内核/模块（iSH 自己模拟内核），但 minirootfs 的 musl/ABI 要能跑在
   iSH 的 arm64 上；先小版本升级，别跨太多。
5. 构建 + 回归：
   - Android：`apk` 可用、`uname -r` 与 `manifest.kernelRelease` 一致、9p `/mnt/host`、
     `rootfsMode:'disk'` 首次 mkfs 成功；
   - iOS：`start()`、`exec('uname -a')`、`apk --version`、`/mnt/host`、autotest。

### 11.3 升级 Android QEMU

QEMU 来自 Termux 的 bionic 构建（不是官方 QEMU Android 包），版本号带 epoch（`1:`）。

1. 看 Termux 当前版本：
   ```bash
   curl -fsSL https://packages.termux.dev/apt/termux-main/dists/stable/main/binary-aarch64/Packages.gz \
     | gzip -dc | awk '/^Package: qemu-system-aarch64-headless$/{f=1} f&&/^Version:/{print;exit}'
   ```
2. 更新 `runtime.lock.json → qemu.version`（包含 `1:` 前缀）；
3. 重新跑：
   ```bash
   python3 scripts/fetch-linux-runtime.py
   ```
   脚本会重新解析 Termux index、解包 binary + `usr/lib/*.so*` 闭包，并写
   `runtime/android/assets/linux/manifest.json`。如果 Termux 的版本和 lock 不一致，脚本会警告，
   按提示更新 lock 后再跑，避免 manifest 里的版本和实际产物不一致。
4. 回归：
   - APK 的 `lib/arm64-v8a/` 里有 QEMU 和所有依赖库；
   - `start()` 能 boot（QEMU 版本变化可能影响 chardev/9p 参数）；
   - `exec`、`write`、`sendKey`、共享目录、disk 模式；
   - 如果 QEMU 新版需要新的 `.so`，`DT_NEEDED` 闭包会自动带上；缺库会在 logcat 里
     `CANNOT LINK EXECUTABLE`。

### 11.4 升级 iOS iSH 引擎

完整步骤、原理、补丁和裁剪见 **[ISH-IOS.md](ISH-IOS.md)**。最短流程：

```bash
cd plugins/capacitor-linux
rm -rf ios/ish-vendor ios/ish-build ios/CapISH.xcframework
ISH_COMMIT=<new-sha> bash scripts/fetch-ish-ios-runtime.sh
npx cap sync ios
# xcodebuild + 模拟器 autotest
```

注意：

- **必须删 `ios/ish-vendor`**：脚本对已有 vendor 只复用、不会自动 checkout 新 commit；
- 先看 `scripts/patches/*.patch` 是否还能 apply；不能 apply 就要按新源码重做补丁；
- iSH 是 **GPLv3**，升级/分发前确认许可证义务；
- 升级后如果 `ISHShellExecutor.h` 的接口变了，`CapISHBridge` 可能要跟着改；
- 回归：`getCapabilities()`、`start()`、`exec`、`write/sendKey`、`/mnt/host`、autotest。

### 11.5 升级后的统一验收

```bash
npm run build:plugins
npx cap sync            # 注意不是 copy
# Android
cd android && ./gradlew assembleDebug
# iOS
xcodebuild ... ARCHS=arm64 EXCLUDED_ARCHS=x86_64 build
```

- `npm run verify:ios` / `npm run audit:plugins` 通过；
- iOS 全量 autotest `ok:true`；
- Android 真机启动 + `apk add` + 共享目录 + disk 模式；
- 记录新版本到 README 的「当前锁定版本」和 `runtime.lock.json` 的注释。

### 11.6 回滚

- Android：`git checkout -- runtime.lock.json`，重新跑 `fetch-linux-runtime.py`，重装 APK；
- iOS：`git checkout -- runtime.lock.json` 不恢复引擎；重新用旧 `ISH_COMMIT` 构建
  （删 vendor/build/xcframework），rootfs 也要回到对应 Alpine 版本；
- 保留上一版 APK/IPA 或模拟器 App 容器，避免升级失败后无法对照。

## 12. 许可证

MIT。QEMU（GPLv2）、Alpine（MIT 等）、iSH（GPLv3）等第三方许可证见各上游仓库与
仓库根目录的许可证说明。
