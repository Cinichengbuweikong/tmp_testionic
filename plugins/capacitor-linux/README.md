# capacitor-linux

在 Capacitor App 里跑一个**真正的 Linux 环境**（离线、随 App 分发），并提供：

- **流式终端**：`write()` / `sendKey()` + `consoleOutput` 事件，可以交互跑 `vi`、`node`、REPL；
- **命令执行**：`exec({command})` 拿到退出码 / stdout / stderr（Android 走 9p 文件通道，与 tty 解耦）；
- **文件共享**：宿主目录 ↔ 客户机 `/mnt/host`（双向实时）；
- **端口转发**：把客户机里的 TCP 服务映射到宿主 `127.0.0.1`；
- **和原生互通**：客机 ↔ App 原生代码的双向 TCP（普通 Socket，**不需要新插件 API**，见 [12](#12-与原生代码互相通信)）；
- **包管理**：客户机自带 Alpine 的 `apk`，可换国内镜像（`setApkMirror`）；
- **持久化**：Android `rootfsMode:'disk'` 整盘持久（`apk add` 保留）；iOS realfs 天然持久。

| 平台 | 引擎 | 隔离 | 状态 |
|---|---|---|---|
| Android | QEMU TCG（**独立进程**） | `process`：客户机崩溃/panic 不拖垮 App | ✅ arm64 真机实测（Pixel/Redmi） |
| iOS | iSH-ARM64（**App 进程内**，来自 [OpenMinis/ish-arm64](https://github.com/OpenMinis/ish-arm64)，OpenMinis 是一个已上线的 已有万级用户的 Agent 软件 其内部就使用这个引擎以在 iOS 上启动 Linux https://zhuanlan.zhihu.com/p/2045570157783807562） | `none`：iSH/内核级崩溃会带走 App | ✅ 模拟器实测（CI 每次跑）；真机未回归 |
| Web | 无 | — | ❌ `UNSUPPORTED_PLATFORM` |

- Android：Alpine **3.25.0**（apk-tools 3.0.11 / BusyBox 1.38）/ kernel **7.3.8-0-virt** /
  QEMU **1:11.1.4**，只支持 `arm64-v8a`，最低 **Android 7.0（API 24）**；
  运行时（kernel/rootfs/QEMU）**构建期生成、不入库**。
- iOS：Alpine minirootfs **3.25.0**（脚本生成的 rootfs，含 `/init`/`/etc/capinux`），最低
  **iOS 15**；客户机 `/` = 宿主 `<App 容器>/Documents/linuxvm/ish-root`（realfs）；
  引擎与 rootfs **已入库**（`ios/CapISH.xcframework`，GPLv3，见 `ios/PREBUILT.md`）。
- **iOS 无需编译 iSH**：仓库已带 2026-12-13 CI 构建的 `CapISH.xcframework` + 头文件
  （OpenMinis/ish-arm64 HEAD，Xcode 16.4；`ios/PREBUILT.md` 有 sha256）；clone 后
  `npx cap sync ios` + Xcode 直接构建。CI 也直接使用这份入库产物，不再下载/重建引擎。
- **完全离线**：kernel / rootfs / 引擎都随 App 分发，首次启动不需要网络。

### 2026-12 变更：原生只发原始字节，过滤交给 `capacitor-linux/utils`

以前 Android/iOS 原生侧会直接把 `ESC[31m`、`ESC[2J` 之类的控制字符剥掉再发给 JS。问题是：

- 过滤后**信息就没了**，`vi` / `top` 这类全屏程序无法使用，布局也会错乱；
- "是否过滤"本该由调用方决定（纯文本面板要过滤，终端要原始），插件不该替用户做决定。

现在：

- 原生**只原样搬运字节**：`consoleOutput` 事件和 `exec()` 的 stdout/stderr 都保留控制序列；
- 没有任何 `ansiStrip:true` / `consoleOutputRaw` / `setAnsiStrip` 之类的**开关**——
  **默认就是原始输出**；
- 要纯文本时，从独立子路径引入工具函数自己过滤（不依赖 Capacitor、不触发原生）：

  ```ts
  import { Linux } from 'capacitor-linux';
  import { ansiStrip, AnsiStreamFilter } from 'capacitor-linux/utils';

  // 一次性：适合 exec() 的完整输出
  const r = await Linux.exec({ command: 'printf "\033[31mred\033[0m\n"' });
  console.log(r.stdout);            // "\u001b[31mred\u001b[0m\n"
  console.log(ansiStrip(r.stdout)); // "red\n"

  // 流式：适合 consoleOutput（跨 chunk 的 ESC 序列不会漏半截）
  const filter = new AnsiStreamFilter();
  await Linux.addListener('consoleOutput', (ev) => {
    appendPlainText(filter.feed(ev.data));
  });
  ```

- 终端渲染直接用原始输出；配套插件 [`capacitor-xterm`](../capacitor-xterm/README.md)
  的 `term.connect({ output })` 可以直接接 `consoleOutput`，`vi`/颜色/清屏都能正确渲染。

> 本仓库示例：`TerminalPlayground.vue` 用**原始输出 + xterm**（不调用 ansiStrip）；
> `PluginTestView.vue` 的 Linux 探针用 `ansiStrip` 把输出转成纯文本做断言。

### 本文导航

| 想知道什么 | 看哪里 |
|---|---|
| 从 0 接入（装插件 → 生成运行时 → 最小示例） | [1.0 checklist](#10-从-0-开始配置checklist) |
| 架构与数据流（QEMU / iSH / 通道 / 线程模型） | [2. 架构](#2-架构) |
| 每个 API 的真实行为、限制、平台差异 | [3. API](#3-api) |
| Android 内部实现细节（exec 通道、磁盘、网络、审计记录） | [4. Android 细节](#4-android-细节) |
| iOS 内部实现细节 | [5. iOS 细节](#5-ios-细节) |
| 测试 / 回归 / 探针 | [7. 测试与回归](#7-测试与回归) |
| 排错 | [9. 排错](#9-排错) |
| **代码导读（文件职责、改哪里）** | [10. 维护地图](#10-维护地图) |
| **升级 Alpine / QEMU / iSH** | [11. 升级 Linux / QEMU / iSH](#11-升级-linux--qemu--ish) |
| **和原生代码双向通信（TCP，无需新 API）** | [12. 与原生代码互相通信](#12-与原生代码互相通信) |

---

## 1. 安装与构建

### 1.0 从 0 开始配置（checklist）

下面假设你已经有一个 **Capacitor 8** 的 App（Vue/React/原生壳都行），并且要在里面加
Linux 能力。按顺序做，每一步都有验收标准。

#### 步骤 0：环境

| 要做的事 | 需要的环境 |
|---|---|
| 只写 JS / 跑 Android | Node 22+、npm、Android Studio/SDK、JDK 21、arm64 真机或 arm64 模拟器；x86_64 模拟器只能验证 `UNSUPPORTED_DEVICE` 降级 |
| 跑 iOS | **macOS** + Xcode 26（或兼容版本）、iOS 15+ 模拟器/真机 |
| 构建 Android 运行时 | Python 3.10+、网络（下载 Alpine/QEMU；下载约 85MB，落盘约 150MB） |
| iOS 引擎 | **仓库已带预编译引擎/rootfs**，clone 后直接 `npx cap sync ios`；只有升级/改引擎才需要 macOS 重建（见 [ISH-IOS.md](ISH-IOS.md)、[ios/PREBUILT.md](ios/PREBUILT.md)） |

> 入库情况不同：**iOS 引擎与 rootfs 已入库**（`ios/CapISH.xcframework`、
> `ios/Sources/LinuxPlugin/Resources/rootfs.tar`），clone 后 `npx cap sync ios` 即可用；
> **Android 运行时（kernel/rootfs/QEMU）不入库**，干净 clone 必须先跑
> `python3 scripts/fetch-linux-runtime.py`，否则插件能编译但
> `getCapabilities().supported === false`（错误信息会提示 `ENGINE_MISSING`）。

#### 步骤 1：把插件装进宿主 App

```bash
# 仓库内开发：根目录已经用 file: 依赖引用了插件
npm install
npm run build          # prebuild 会先 build:plugins（生成各插件 dist/）

# 如果你在自己的 App 里用：
npm install ./plugins/capacitor-linux
npx cap sync
```

验收：`npx cap sync` 的输出里出现 `capacitor-linux`。（本仓库根目录引用了 21 个本地插件，
你的 App 数量可能不同；`npx cap sync ios` 会打印识别到的插件数。）

#### 步骤 2：生成 Android 运行时

```bash
cd plugins/capacitor-linux
python3 scripts/fetch-linux-runtime.py
```

产物在 `plugins/capacitor-linux/runtime/android/`（gitignore）：

- `assets/linux/{kernel,rootfs.cpio,rootfs.tar,manifest.json}`
  （**注意文件名没有 `.gz`**：AGP/AAPT 会把 assets 里以 `.gz` 结尾的文件改名，所以构建脚本
  直接叫 `rootfs.cpio`，内容仍是 gzip，内核按 magic 字节识别）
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

#### 步骤 3：生成 iOS 运行时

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

#### 步骤 4：最小可用 JS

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

#### 步骤 5：按需继续

- 交互式终端：`write()` / `sendKey()` + `consoleOutput`；
- 文件交换：往 `share.hostPath` 写，客户机 `/mnt/host` 读；
- 持久化：Android 用 `start({ rootfsMode: 'disk' })`（整盘 ext4）；iOS 天然持久（realfs）；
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
| `kernelCmdline` | ✅ | ❌ 忽略 | 追加内核命令行（调试用） |
| `rootfsArchivePath` | — | ✅ | iOS 首次解包来源；已 boot 后换路径会被拒 |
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

- **输出有上限**：Android 的 stdout/stderr 各自读取上限 **8 MiB**（合计超过 16 MiB
  时客户机整组被杀，结果 `truncated:true, code:-2`）；iOS 缓冲超过 8 MiB 后只保留
  尾部 4 MiB 并追加 `[capinux: output truncated at 8 MiB]`。这样可以避免
  `cat` 大文件把 App 内存打爆。要处理更大输出，请把结果写进 `getShareDir()` 的
  共享目录、由宿主分块读取。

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

- **Android（QEMU hostfwd）**：宿主 `127.0.0.1:<hostPort>` → 客机 **`10.0.2.15:<guestPort>`**（客机 eth0 的 IP）。
  所以客机里的服务必须监听 **`0.0.0.0`（IPv4）** 或 `10.0.2.15`。
  **只监听 `127.0.0.1` 会连不上**；另外 busybox `nc -l -p PORT` 默认可能只监听 IPv6 `::`，
  QEMU SLIRP 的 hostfwd 走 IPv4 时会连不上——实测要写 `nc -l -p PORT -s 0.0.0.0`。
- **iOS（宿主侧 TCP 代理）**：宿主 `127.0.0.1:<hostPort>` → 客机 `127.0.0.1:<guestPort>`。
  iOS 的客机 socket 就是宿主 socket，所以客机服务监听 `127.0.0.1` 或 **IPv4 `0.0.0.0`** 都可以；
  同样不建议只监听 IPv6 `::`（代理连的是 IPv4 loopback）。

> 只支持 TCP，只绑定**宿主** `127.0.0.1`，不会暴露到局域网；UDP 暂不支持。
> 每条规则的方向都是「宿主 → 客机」；多条规则可以同时存在（见下）。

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
| `removePortForward` | `{ hostPort }` | `{ removed: 1 \| 0 }`（1=删掉了，0=本来没有） |
| `listPortForwards` | — | `{ forwards: [...] }` |

规则可以在 `start()` **之前**设置，start 成功后会自动启用；`stop()` 会停止监听但保留规则，
下次 `start()` 恢复；`reset()` 会清空所有规则。`hostPort` 不能等于 `guestPort`；同一
`hostPort` 重复设置会覆盖旧规则。iOS 侧如果 host/guest 都没变，重复 `setPortForward`
只更新 enabled、复用现有 listener，不会 stop/start（避免 `NWListener.cancel()` 异步释放
端口导致紧接 bind 报 `EADDRINUSE`）；只有 guestPort 变化才重建，并等旧 listener 真正
cancelled 后再绑定。

#### 多个端口

```ts
// Android：启动时用逗号分隔的字符串一次配置多条（规则进入同一张表，可 list/remove）
await Linux.start({ forwardPorts: '28991:19991,28992:19992' });

// 双端：运行时逐条加（可以一直加）
await Linux.setPortForward({ hostPort: 28993, guestPort: 19993 });
await Linux.setPortForward({ hostPort: 28994, guestPort: 19994 });

const { forwards } = await Linux.listPortForwards(); // 包含启动参数和运行时规则
```

- 上限：iOS 硬性 **64** 条；Android 没有显式条数上限（按 64 条设计即可）。
- `forwardPorts` 只支持 **Android**（iOS 忽略它，请用 `setPortForward`）。
- 启动参数里的规则也会出现在 `listPortForwards()` / `getStatus().portForwards` 里，
  可以用 `setPortForwardEnabled()` 开关、`removePortForward()` 删除（返回 `removed: 1`；
  本来不存在则返回 `removed: 0`，不会“假成功”）。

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

Android 的 monitor 路径已实现，并在 arm64 真机上验证（见 `7.1` 的 `hostfwd_add` 与端口转发数据面测试）。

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
- `getStatus()`：`state`、`running`、`shellPid`（iOS）、`startedAt`、`uptimeMs`、`memoryMb`、
  `cpus`、`persistence`、`lastError` 等。Android 当前不返回 `pid`（字段仅保留兼容）；
  `vmState` 事件两端都有；`vmExited` 只有 Android（iOS 是进程内模拟，没有独立的 VM 进程退出；shell 意外退出会通过 `vmState` 回落 `stopped` 体现）。

### 3.10 apk 源（`setApkMirror` / `getApkMirror`）

客户机默认用官方 CDN（`dl-cdn.alpinelinux.org`）。国内网络下 `apk update` / `apk add`
会很慢，这里可以换成任意镜像：

```ts
// base 地址：客户机会自动补成 <base>/v<major.minor>/main 与 .../community
await Linux.setApkMirror({ url: 'https://mirrors.tuna.tsinghua.edu.cn/alpine' });

// 或者直接给完整的 repositories 内容（多行）
await Linux.setApkMirror({
  lines: [
    'https://mirrors.aliyun.com/alpine/v3.25/main',
    'https://mirrors.aliyun.com/alpine/v3.25/community',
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
| **首次启动解包 rootfs** | disk 模式第一次启动要 mkfs + RAM 暂存 + 拷盘（约 50–60 秒），之后不再重复 |

**怎么变快**

1. 用 **disk 模式**（`start({ rootfsMode: 'disk' })`）：索引和包都在磁盘上，
   后续 `apk add` 不再重新 `apk update`，重启也保留；
2. 不需要最新索引时用 `apk add`（不带 `--no-cache`），命中缓存更快；
3. 网络慢/被墙时用 `setApkMirror()` 换国内镜像（对下载阶段有效，解析阶段无解）；
4. 大包（`python3`、`gcc` 等）预留 1–3 分钟，别当它卡死；
5. 真要频繁装包，建议在 disk 模式下一次性装好再日常使用。

### 3.11 事件

| 事件 | Android | iOS | 说明 |
|---|---|---|---|
| `consoleOutput` | ✅ stdout/stderr | ✅ 仅 stdout（stderr 合并） | 流式终端输出，**原始控制序列**（不过滤）；纯文本请用 `capacitor-linux/utils` 的 `ansiStrip` / `AnsiStreamFilter` |
| `vmState` | ✅ | ✅ | 状态变化（两端都发；iOS 由锁保护的 `state` 属性在 setter 里发） |
| `vmExited` | ✅ | ❌ | VM/进程退出 |
| `engineLog` | ✅ | ❌ | QEMU/iSH 引擎日志 |

### 使用例

下面是一个完整可运行的 Vue 组件片段（取自测试页的「Linux 实验台」），覆盖启动/停止/重启、状态与运行时信息、共享目录、端口转发、命令执行与流式终端。可以直接参考或裁剪后使用。

```vue
<section class="card">
  <h2>Linux 实验台（QEMU + 离线 Alpine Linux）</h2>
  <div class="actions">
    <button @click="linStart">启动 VM</button>
    <button @click="linStop">停止</button>
    <button @click="linRestart">重启</button>
    <button @click="linShowStatus">状态</button>
    <button @click="linShowInfo">运行时信息</button>
    <button @click="linShareDir">共享目录</button>
    <label class="hint">
      rootfs：
      <select v-model="linRootfsMode">
        <option value="ram">内存（快，重启还原）</option>
        <option value="disk">磁盘 2GB（整盘持久化，首次启动约 50–60 秒）</option>
      </select>
    </label>
    <button @click="linClearOutput">清空输出</button>
    <span class="hint">状态：{{ linState }}</span>
  </div>

  <div class="actions">
    <span class="hint">端口转发（宿主 127.0.0.1 → 客户机）：</span>
    <input
      v-model.number="linForwardHost"
      type="number"
      min="1"
      max="65535"
      placeholder="hostPort"
      style="width: 110px"
    />
    <span class="hint">→</span>
    <input
      v-model.number="linForwardGuest"
      type="number"
      min="1"
      max="65535"
      placeholder="guestPort"
      style="width: 110px"
    />
    <button @click="linSetPortForward">设置转发</button>
    <button @click="linSetPortForwardEnabled(true)">开启转发</button>
    <button @click="linSetPortForwardEnabled(false)">关闭转发</button>
    <button @click="linListPortForwards">转发列表</button>
    <button @click="linRemovePortForward">删除转发</button>
    <button @click="linTestPortForward">一键 HTTP 测试</button>
  </div>
  <p class="hint">
    一键测试会在客户机里用 busybox `nc` 起一个 HTTP 服务，设置 {{ linForwardHost }} →
    {{ linForwardGuest }}，并让 WebView 请求 `http://127.0.0.1:{{ linForwardHost }}/`。
    iOS 会走宿主侧 TCP 代理；Android 走 QEMU hostfwd。若 WebView 被 ATS/CORS 拦住，
    直接在宿主浏览器打开同样的地址即可。
  </p>
  <div class="py-stdin">
    <input
      v-model="linCommand"
      @keyup.enter="linExec"
      placeholder="在 Linux 里执行的命令（exec：stdout/stderr 分开返回）"
    />
    <button @click="linExec">执行</button>
  </div>
  <div class="py-stdin">
    <input
      v-model="linStdinText"
      @keyup.enter="linSendStdin"
      placeholder="stdin：写进客户机控制台（相当于在终端里敲键盘）"
    />
    <button @click="linSendStdin">发送</button>
  </div>
  <div
    v-for="group in linKeyGroups"
    :key="group.label"
    class="actions key-group"
  >
    <span class="hint key-group-label">{{ group.label }}</span>
    <button v-for="key in group.keys" :key="key" @click="linSendKey(key)">{{ key }}</button>
  </div>
  <pre class="py-output">{{ linOutput }}</pre>
  <p class="hint">
    Alpine Linux 3.25 + 内核 7.3.8（QEMU TCG 模拟，arm64），kernel/rootfs/QEMU 全部随 APK
    离线分发，启动不需要网络。客户机是独立进程：Linux 崩溃（kernel panic / OOM）只杀
    QEMU，App 不受影响。`apk add &lt;pkg&gt;` 需要 VM 网络（QEMU SLIRP，走宿主网络）。
  </p>
</section>

<script>
import { Linux } from 'capacitor-linux';
import { ansiStrip, AnsiStreamFilter } from 'capacitor-linux/utils';

export default {
  data() {
    return {
      linState: '未启动',
      linOutput: '',
      // 纯文本视图专用：必须跨 chunk 保持状态，不能每次 new
      linFilter: new AnsiStreamFilter(),
      linStdinText: '',
      linCommand: 'uname -a',
      linHandles: [],
      linListenersPromise: null,
      linRootfsMode: 'ram',
      linForwardHost: 28080,
      linForwardGuest: 18080,
      linInfo: null,
      linKeyGroups: [
        { label: '常用', keys: ['ctrl+c', 'tab', 'enter', 'escape', 'up', 'down'] },
      ],
    };
  },
  methods: {
async linEnsureListeners() {
  if (this.linHandles.length) return;
  // 用 in-flight Promise 防重入：快速双击启动时只注册一套监听器。
  if (this.linListenersPromise) return this.linListenersPromise;
  this.linListenersPromise = (async () => {
    const handles = [];
    try {
      handles.push(
        await Linux.addListener('consoleOutput', (ev) => {
          // 这个 <pre> 是纯文本视图：用有状态过滤器跨 chunk 剥掉 CSI/OSC/CR。
          this.linAppend(this.linFilter.feed(ev.data));
        }),
      );
      handles.push(
        await Linux.addListener('vmState', (ev) => {
          this.linState = ev.detail ? `${ev.state} (${ev.detail})` : ev.state;
        }),
      );
      handles.push(
        await Linux.addListener('vmExited', (ev) => {
          this.linAppend(
            `\n[VM 退出] code=${ev.code} uptime=${ev.uptimeMs}ms requested=${ev.requested} reason=${ev.reason}\n`,
          );
        }),
      );
      handles.push(
        await Linux.addListener('engineLog', (ev) => {
          this.linAppend(`[qemu] ${ev.line}\n`);
        }),
      );
      this.linHandles = handles;
    } catch (error) {
      // 注册失败时把已经注册的摘掉，避免留下半套监听器
      for (const h of handles) {
        try { void h.remove(); } catch (e) { /* ignore */ }
      }
      throw error;
    }
  })().finally(() => {
    this.linListenersPromise = null;
  });
  return this.linListenersPromise;
},

/** 所有 Linux 输出都走这里，保证统一的滚动缓冲上限。 */
linAppend(text) {
  this.linOutput += text;
  this.linTrimOutput();
},

linTrimOutput() {
  // 控制台会一直涨：超过 60KB 就只留最后 50KB（终端语义本来也是滚动缓冲）
  if (this.linOutput.length > 60000) this.linOutput = this.linOutput.slice(-50000);
},

async linShowInfo() {
  try {
    this.linInfo = await Linux.getInfo();
    this.print('Linux 运行时信息', this.linInfo);
  } catch (error) {
    this.error('Linux.getInfo', error);
  }
},

async linShowStatus() {
  try {
    const [status, caps] = await Promise.all([Linux.getStatus(), Linux.getCapabilities()]);
    this.linState = status.running ? `${status.state} (running)` : status.state;
    this.print('Linux 状态', { status, caps });
  } catch (error) {
    this.error('Linux.getStatus', error);
  }
},

async linStart() {
  try {
    await this.linEnsureListeners();
    const caps = await Linux.getCapabilities();
    if (!caps.supported) {
      this.linAppend(`\n[不支持] ${(caps.reasons || []).join('; ')}\n`);
      return;
    }
    this.linState = '启动中…';
    this.linFilter.reset();
    this.linAppend(
      '\n[启动 VM] 首次启动会先把 kernel/rootfs 解压到 App 私有目录（约 18MB），' +
      '然后 QEMU 用 TCG 引导 Alpine，真机约 10–20 秒…\n',
    );
    const status = await Linux.start({
      memoryMb: 1024,
      cpus: 2,
      rootfsMode: this.linRootfsMode,
      diskSizeMb: 2048,
    });
    this.linState = status.state;
    this.linAppend('[VM 就绪] 可以直接敲命令（at bottom）或点「执行」\n');
  } catch (error) {
    this.linState = '失败';
    this.linAppend(`\n[启动失败] ${String((error && error.message) || error)}\n`);
  }
},

async linStop() {
  try {
    const status = await Linux.stop({ force: false });
    this.linState = status.state;
    this.linFilter.reset();
    this.linAppend('\n[已停止]\n');
  } catch (error) {
    this.linAppend(`\n[停止失败] ${String((error && error.message) || error)}\n`);
  }
},

async linRestart() {
  try {
    await this.linEnsureListeners();
    this.linState = '重启中…';
    this.linFilter.reset();
    const status = await Linux.restart({
      memoryMb: 1024,
      cpus: 2,
      rootfsMode: this.linRootfsMode,
      diskSizeMb: 2048,
    });
    this.linState = status.state;
    this.linAppend('\n[VM 已重启]\n');
  } catch (error) {
    this.linAppend(`\n[重启失败] ${String((error && error.message) || error)}\n`);
  }
},

async linSendStdin() {
  const text = this.linStdinText;
  if (!text) return;
  this.linStdinText = '';
  try {
    await Linux.write({ data: `${text}\n` });
  } catch (error) {
    this.linAppend(`\n[stdin 失败] ${String((error && error.message) || error)}\n`);
  }
},

async linShareDir() {
  try {
    const share = await Linux.getShareDir();
    this.linInfo = share;
    this.print('Linux 共享目录', share);
    this.linAppend(`\n[共享目录] 宿主 ${share.hostPath}  <->  客户机 ${share.guestPath}\n`);
  } catch (error) {
    this.error('Linux.getShareDir', error);
  }
},

async linSetPortForward() {
  const host = Number(this.linForwardHost);
  const guest = Number(this.linForwardGuest);
  try {
    const rule = await Linux.setPortForward({ hostPort: host, guestPort: guest });
    this.linAppend(`\n[端口转发] ${JSON.stringify(rule)}\n`);
    await this.linListPortForwards();
  } catch (error) {
    this.linAppend(`\n[端口转发失败] ${String((error && error.message) || error)}\n`);
  }
},

async linSetPortForwardEnabled(enabled) {
  const host = Number(this.linForwardHost);
  try {
    const rule = await Linux.setPortForwardEnabled({ hostPort: host, enabled });
    this.linAppend(`\n[端口转发 ${enabled ? '开启' : '关闭'}] ${JSON.stringify(rule)}\n`);
  } catch (error) {
    this.linAppend(`\n[端口转发开关失败] ${String((error && error.message) || error)}\n`);
  }
},

async linListPortForwards() {
  try {
    const list = await Linux.listPortForwards();
    this.linAppend(`\n[端口转发列表] ${JSON.stringify(list.forwards)}\n`);
  } catch (error) {
    this.linAppend(`\n[端口转发列表失败] ${String((error && error.message) || error)}\n`);
  }
},

async linRemovePortForward() {
  const host = Number(this.linForwardHost);
  try {
    await Linux.removePortForward({ hostPort: host });
    this.linAppend(`\n[端口转发] 已删除 hostPort=${host}\n`);
    await this.linListPortForwards();
  } catch (error) {
    this.linAppend(`\n[删除端口转发失败] ${String((error && error.message) || error)}\n`);
  }
},

async linTestPortForward() {
  const host = Number(this.linForwardHost);
  const guest = Number(this.linForwardGuest);
  if (!Number.isInteger(host) || host < 1 || host > 65535 ||
      !Number.isInteger(guest) || guest < 1 || guest > 65535) {
    this.linAppend('\n[端口转发测试] hostPort/guestPort 必须是 1..65535\n');
    return;
  }
  if (host === guest) {
    this.linAppend('\n[端口转发测试] hostPort 不能等于 guestPort\n');
    return;
  }
  try {
    const status = await Linux.getStatus();
    if (!status.running) {
      this.linAppend('\n[端口转发测试] 请先启动 VM\n');
      return;
    }
    // 客户机里的最小 HTTP 服务：每接受一次连接就回一次 200，然后继续监听。
    // 用 CORS 头让 WebView 的 fetch 能读到响应；用 nc 而不是 httpd，因为
    // 精简 rootfs 的 busybox 没有 httpd applet。
    // Content-Length 必须和 body 完全一致；加 Connection: close 并让 nc 在
    // 1s 空闲后退出，否则 Safari 会按 HTTP/1.1 keep-alive 一直转圈。
    const command =
      `(while true; do printf 'HTTP/1.1 200 OK\\r\\n` +
      `Content-Type: text/plain; charset=utf-8\\r\\n` +
      `Access-Control-Allow-Origin: *\\r\\nConnection: close\\r\\n` +
      `Content-Length: 11\\r\\n\\r\\nPORT-FWD-OK' ` +
      `| nc -l -p ${guest} -w 1; done) >/dev/null 2>&1 & echo PORT_FORWARD_SERVER_STARTED`;
    const server = await Linux.exec({ command, timeoutMs: 30000 });
    this.linAppend(`\n[端口转发测试] 客户机服务：${server.stdout.trim()}\n`);
    const rule = await Linux.setPortForward({ hostPort: host, guestPort: guest });
    this.linAppend(`[端口转发测试] 规则：${JSON.stringify(rule)}\n`);
    await new Promise((resolve) => setTimeout(resolve, 800));
    try {
      const response = await fetch(`http://127.0.0.1:${host}/`, { cache: 'no-store' });
      const text = await response.text();
      this.linAppend(`[端口转发测试] 宿主访问成功：HTTP ${response.status} ${text}\n`);
    } catch (error) {
      this.linAppend(
        `[端口转发测试] WebView fetch 失败（可能被 ATS/CORS 拦）：` +
        `${String((error && error.message) || error)}\n` +
        `  请在宿主浏览器/终端访问 http://127.0.0.1:${host}/\n`,
      );
    }
  } catch (error) {
    this.linAppend(`\n[端口转发测试失败] ${String((error && error.message) || error)}\n`);
  }
},

async linSendKey(key) {
  try {
    await Linux.sendKey({ key });
  } catch (error) {
    this.linAppend(`\n[sendKey ${key} 失败] ${String((error && error.message) || error)}\n`);
  }
},

async linExec() {
  const command = this.linCommand;
  if (!command) return;
  try {
    await this.linEnsureListeners();
    const result = await Linux.exec({ command, timeoutMs: 180000 });
    let summary = `\n[exec code=${result.code} ${result.durationMs}ms${result.timedOut ? ' TIMEOUT' : ''}]`;
    if (result.stdout) summary += `\n${ansiStrip(result.stdout)}`;
    if (result.stderr) summary += `\n[exec stderr]\n${ansiStrip(result.stderr)}`;
    this.linAppend(`${summary}\n`);
  } catch (error) {
    this.linAppend(`\n[exec 失败] ${String((error && error.message) || error)}\n`);
  }
},

linClearOutput() {
  this.linOutput = '';
  this.linFilter.reset();
},
  },
};
</script>
```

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

QEMU `-virtfs local,path=<files>/linuxvm/share,mount_tag=hostshare`，客户机 `/init`
加载 `9pnet_virtio`/`9p` 后挂到 `/mnt/host`（见 `LinuxVm.buildCommand()` 与 `init.sh`）。如果 `/mnt/host` 为空，先看
`dmesg | grep 9p` 和模块版本是否与内核匹配。

### 4.3 Android 稳定性审计（截至 2026-12-05）

历史问题按"已修复 → 仍存在"记录。**改动这一节时请同时更新**，它是后来人避免重复踩坑的第一手资料。

#### 已修复

**早期（静态审计阶段）**

| 问题 | 修复 |
|---|---|
| `getCapabilities` 的 Java `String[]` 被序列化成 `[Ljava.lang.String;@...` | `minimum.abis`/`reasons` 改用 `JSArray` |
| boot 失败后 `waitForExit` 把 `ERROR` 覆盖成 `CRASHED` | `prevState==ERROR` 时保留 `ERROR` |
| `String.join` 是 API 26，minSdk 24 上 `NoSuchMethodError` | 手写 `joinArgs()` |
| `pb.start()` 异常后 state 卡在 `STARTING` | catch 后回滚 `ERROR` |
| QEMU 启动中退出时 `readyLatch` 不释放 | `waitForExit` 里 `countDown()` |
| ready 后无条件 `RUNNING`，覆盖 stop/崩溃 | 只在 `STARTING` 且进程存活时置 `RUNNING` |
| base64 非法输入抛异常可能崩 App | catch 后 reject `INVALID_ARGUMENT` |
| `restart()` 不校验参数 | 与 `start()` 相同校验 |
| `disk.img` 缩容截断 ext4 | 只允许增长 |
| exec 临时脚本不清理 | 执行后 `rm -f` |
| shareDir 创建失败无感知 | 直接 `IOException` |
| 缺 `proguard-rules.pro` | 补空文件 |

**2026-12-02 → 12-05（真机驱动）**

| 问题 | 修复方式 |
|---|---|
| 每个 socket chunk 独立 UTF-8 解码（中文/emoji 变 `�`） | 增量 `CharsetDecoder` |
| ANSI 过滤按 chunk（半截转义漏出） | 有状态 `AnsiStreamFilter`（**JS 侧**，跨 chunk；原生不再过滤） |
| **Ctrl-C 之后下一次 exec 永久超时** | exec 改 9p 文件通道（`req-<id>`/`out`/`err`/`code` + `/run/exec-agent.sh`），与 tty 彻底解耦 |
| exec 重发导致命令可能执行多次 | 文件通道无 BEGIN 标记，不需要重发 |
| exec 命令行超过 guest 4KB 行缓冲 | 命令写成文件（`sh` 读文件，无行长限制） |
| `stop()` 的 poweroff 被前台 exec 读取 | exec 不再占用终端 |
| interrupt 判定竞态 | `execInFlightId` + `kill-<id>` 文件 + 同一把锁 |
| 超时后代理被堵死 | 超时也 kill 进程组，并等代理收尾 |
| 客户机没网卡（ram 模式） | `virtio_mmio.ko` 加入 `--background-modules` |
| DNS 解析超时（公网 DNS 排在前面） | `resolv.conf` 把 `10.0.2.3` 放第一位 |
| exec 输出无上限（大输出 OOM） | Android 每流读取 8 MiB、合计 16 MiB 上限 + 客户机整组 kill；iOS 8 MiB 缓冲后保留尾部 4 MiB |
| 大段 `write()` 永久阻塞 ioWorker（1 MiB 实测 >12s） | 专用写线程 + 超时（write 5s / sendKey 2s / stop poweroff 3s），超时返回 `WRITE_PARTIAL`；stop 超时直接强杀 QEMU |
| `stop()` 后 exec 要干等满 30s 超时 | 等待循环判 `state != RUNNING`，立即返回 `aborted:true` |
| `forwardPorts` 里重复宿主端口没去重 | 保留第一条并记日志（QEMU 第二条 hostfwd 会绑不上） |
| `write()` 不返回写入字节数 | 两端都返回 `{written}` |
| 客户机 rootfs 脚本更新后，老 `disk.img` 不会更新 | 构建时写 `etc/capinux/rootfs-version`，bootstrap 比对后**只覆盖** `/init` + `/etc/capinux/*`（不动用户装的包） |
| `sendKey({repeat})` 的 sleep 占住 ioWorker | 独立 `keyWorker` 线程 |
| 控制台 socket 连不上时仍干等满 `bootTimeout`（180s） | `startPumps` 直接抛 `CONSOLE_UNAVAILABLE`，`start()` 收尾（ERROR + 杀进程），秒级报错 |

#### 仍存在（已评估，影响可接受）

| 问题 | 影响 | 备注 |
|---|---|---|
| `start()` 准备阶段不可取消，期间 `stop()` 可能当作 no-op | 用户以为停了，VM 随后启动 | 加 startRequested 检查点是后续优化方向 |
| 每代 start 的 socket/pump/latch 是共享字段 | 旧 waiter 可能误伤新一代 | 需要"generation"隔离，属重构级改动 |
| `stop()` 的 `poweroff` 仍写在 console 上 | 用户正在输入时可能被拼到半行 | 超时后会强杀，功能不受影响 |
| `reset()` 不等 QEMU 完全退出就删文件 | 理论上可能数据错乱 | `stop(true)` 内部已等进程退出，实际风险低 |
| exec 单次约 2.5s（TCG 起进程 + 9p 往返） | 频繁调用偏慢 | 见 3.5 的延迟分析；不建议为它回到"写 tty"的老路 |
| exec 依赖 9p 挂载 | 挂载失败时 exec 不可用 | 有明确报错 `EXEC_AGENT_UNAVAILABLE` |
| exec 并发语义：Android 排队、iOS `BUSY` | 跨平台不一致 | 见 3.5；保持现状 |
| `getCapabilities().persistence` 恒为 `"disk"` | 语义是"平台支持磁盘持久化" | 实际模式看 `getStatus()`（见 4.5） |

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

### 4.5 已知限制（评估过，决定不修）

这些不是 bug，是刻意的取舍；列出来免得后来人重复排查：

| 项 | 平台 | 说明 / 为什么保留 |
|---|---|---|
| 没有 `vmExited` 事件 | iOS | iOS 是进程内模拟，没有"VM 进程"可退出；shell 意外退出通过 `vmState: stopped` 体现（`vmExited` 只有 Android 有） |
| `getCapabilities().persistence` 恒为 `"disk"` | Android | 它表达"这个平台**支持**磁盘持久化"；当前实际模式看 `getStatus().persistence` / `rootfsMode` |
| `getInfo()` 有少量文件 I/O 在 bridge 线程 | Android | 只是 stat/长度，几十毫秒；改成异步会破坏"同步返回信息"的 API 形态 |
| exec 的原始输出在客户机写 `/tmp` | Android | ram 模式下 `/tmp` 是 tmpfs；超大输出会先在客户机侧失败（ENOSPC），宿主侧另有每流 8 MiB / 合计 16 MiB 限制保护 App |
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
- ANSI：`src/utils.ts` 的 `AnsiStreamFilter` 跨 chunk 暂存 CSI/OSC/0x1f/ESC（JS 单线程，无需锁）。

### 5.2 限制（务必看）

- **隔离 `none`**：客户机用户态程序崩溃通常只死该任务；但 iSH `die()`/assert/
  内核级 panic 会 abort 宿主进程，App 一起挂；guest 吃满内存可能被 iOS jetsam 杀；
- **boot 一次性**：已 boot 后不能换/重解 rootfs；`reset({deleteRootfs:true})` 被拒，需杀 App 重开（流程见 3.8）；
- **无 `vmExited` / `engineLog`**：iOS 有 `vmState`（也可轮询 `getStatus()`），但没有独立 VM 进程退出/引擎日志事件；
- **stderr 合并**：`exec().stderr` 恒为空；
- **exec 并发 BUSY**；
- **没有 lib-dynload**：`ssl/sqlite3/_struct` 等 C 扩展不可用；`ios/requirements.txt`
  只适合纯 Python 包（当前是 `typing_extensions`）；
- **无设备节点 0/15**：`/dev/null` 等缺失（iSH realfs + iOS 禁 mknod）；
- **rootfs 重装会重新解包**（`share/` 不受影响）；
- **iOS 真机未回归**：目前只在 iOS 模拟器（CI 每次跑）实测；Android 侧已在 arm64 真机全量验证。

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
| `npm run audit:errors` | 同名方法两端的错误码是否对齐（防止 Android/iOS 漂移） |
| `VITE_AUTOTEST=1 npm run build` | 构建全量 autotest（App 启动自动跑） |
| `VITE_AUTOTEST=1 VITE_AUTOTEST_ONLY=linux npm run build` | 只跑 Linux 探针 |

iOS 全量 autotest 当前结果：`ok:true`（secure-storage 在未签名模拟器上 skipped）。
Android 侧现在有真机回归：`VITE_AUTOTEST_ONLY=final`（综合验收）、`=stress`（压力）、
`=disk`（持久盘）、`=modes`（ram/disk 对照）、`=emu`（x86_64 降级）几种探针，
结果看 `adb logcat -s Capacitor/Console:* | grep PLUGIN_FINAL`。

**归档前最终回归（2026-12-05）**

| 端 | 跑的项 | 结果 |
|---|---|---|
| Android 真机（Redmi K30S / API 29 / arm64） | `final`、全量 autotest、`stress`、`disk`、`verify:android` smoke | 全绿（`fileUrl` 先经 `requestAllFilesAccess()` 授予 legacy 存储权限后通过） |
| Android 模拟器（Pixel 6 / API 36 / x86_64） | 全量 autotest、`verify:android` smoke、边界探针 | 全绿（Linux 相关按设计 `UNSUPPORTED_DEVICE` 降级） |
| CI（iOS 模拟器） | 编译 + `linux` 探针 + 端口转发数据面 | `PLUGIN_CHECKS` 全 true、`ok:true`、`port forward data plane OK` |

> 边界探针覆盖：非法参数、重复 start/stop、缺失文件（`NOT_FOUND`/`IS_A_DIRECTORY`）、
> Python 会话不存在（`SESSION_NOT_FOUND`）、超大值、超时恢复、C++ 原生内存、存储权限申请。

---

### 7.1 Android 网络（2026-12-02 修复，真机验证）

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
| Android 只支持 arm64-v8a / API 24+ | 32 位设备、x86_64 模拟器都用不了（见 4.4） |
| iOS 真机未回归 | CI 每次在模拟器上跑完整探针；真机需要 macOS + 设备 |
| iOS 引擎是预编译二进制 | `ios/CapISH.xcframework` 已入库（GPLv3）；升级/改 C 才需重建，见 `ios/PREBUILT.md` |
| iOS 端口转发只支持 TCP + loopback | 宿主 `127.0.0.1`；guest 服务要监听 `127.0.0.1`/`0.0.0.0` |
| iOS 端口转发可能被后台挂起 | 切后台/Safari 模拟器会暂停 listener；用 mac 的 curl/Safari 测 |
| iOS 无独立进程隔离 | 内核级崩溃会带走 App |
| iOS 已 boot 后不能换 rootfs | 需要重启 App（`RESTART_APP_REQUIRED`） |
| iOS 无 `lib-dynload` | C 扩展（ssl/sqlite3 等）在 iOS 上不可用 |
| Android 有少量已评估的遗留项 | 见 4.3 的"仍存在"表 |
| Python C 扩展 | Android 构建期可装；iOS 需宿主 Run Script |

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

> 这一节是给**后来的人和 AI** 看的：先讲每个文件负责什么，再讲几条"改代码时不能破坏的
> 不变量"，最后给"想改 X 就改哪里"的索引。读完这一节再动代码，能省掉大量试错。

### 10.1 目录结构

```
plugins/capacitor-linux/
├─ src/                     # TypeScript 公共 API（definitions.ts 是唯一契约）
│  ├─ definitions.ts        # 所有类型 + 方法签名 + 事件签名（改 API 从这里开始）
│  ├─ index.ts              # 只做 registerPlugin；事件/方法都直接走 Capacitor 桥
│  ├─ utils.ts              # 独立子路径（capacitor-linux/utils）：ansiStrip + AnsiStreamFilter
│  ├─ web.ts                # 浏览器兜底：getCapabilities/getStatus 返回结构，其余抛错
│  └─ keys.ts               # 键名清单（给 UI 用；真实映射在原生 keyBytes()）
├─ android/                 # Android 原生（Java，无 NDK 代码）
│  └─ src/main/java/capacitorlinux/{LinuxPlugin,LinuxVm}.java
├─ ios/                     # iOS 原生（Swift）+ 预编译 iSH 引擎
│  ├─ Sources/LinuxPlugin/{LinuxPlugin,PortForwarder}.swift
│  ├─ Sources/CapISHBridge/ # Swift ↔ C 的桥（无引擎时是桩）
│  ├─ CapISH.xcframework    # 预编译 iSH-ARM64（已入库，GPLv3）
│  └─ ish-headers/          # 编译桥接层用的头文件
├─ scripts/
│  ├─ fetch-linux-runtime.py   # Android 运行时：下载 Alpine/QEMU、生成 runtime/
│  ├─ build-initramfs.py       # 把 minirootfs + 客户机脚本打成 cpio.gz / tar.gz
│  ├─ cpio-lint.py             # 校验 initramfs 条目（内核会静默丢坏条目）
│  ├─ fetch-ish-ios-runtime.sh # 重建 iOS 引擎（仅在升级/改 C 时需要）
│  ├─ dev-ios-local.sh         # macOS 本机一键构建 + 模拟器跑 autotest
│  ├─ patches/                 # iSH 补丁（升级 iSH 时可能要重做）
│  └─ vm/                      # ★ 客户机里真正跑的脚本（见 10.4）
├─ runtime/                  # Android 运行时产物（gitignore，fetch 生成）
├─ runtime.lock.json         # 上游版本 + sha256 的唯一来源（升级只改这里）
├─ README.md（本文）/ HANDOFF.md（历史决策与坑）/ ISH-IOS.md（iSH 细节）
```

### 10.2 Android 代码

| 文件 | 职责 | 规模 |
|---|---|---|
| `LinuxPlugin.java` | Capacitor 门面：参数校验、线程调度、事件转发（`consoleOutput` 原样、`vmState`/`vmExited`/`engineLog`）、`sendKey` 键表 | ~540 行 |
| `LinuxVm.java` | 核心：QEMU 进程与参数、串口 pump、状态机、exec 文件通道、9p、端口转发、磁盘/ram 模式、运行时解包 | ~1950 行 |

#### 线程模型（**改动前必读**）

| 线程 | 谁创建 | 干什么 | 注意 |
|---|---|---|---|
| `worker`（单线程） | `LinuxVm` | `start` / `restart` / `reset` / `exec` / `setApkMirror` 这些"重"操作 | 同一时刻只有一个，天然避免并发 start |
| `ioWorker`（单线程） | `LinuxVm` | `stop`、`write`、端口转发相关 | 不能在里面做长阻塞（历史上大段写入把它卡死过） |
| `keyWorker`（单线程） | `LinuxPlugin` | `sendKey` 的 repeat 循环（中间有 sleep） | 独立出来避免拖慢 ioWorker |
| `consoleWriter`（单线程，有界队列 4） | `LinuxVm` | 真正往控制台 socket 写字节 | 写是阻塞的，超时后返回 false（调用方报 `WRITE_PARTIAL`） |
| `caphinux-console` / `caphinux-ttyS1` | `LinuxVm` | pump 串口 socket → 解码 → 事件/exec 缓冲 | UTF-8 增量解码，跨 chunk 保留半个字符 |
| `caphinux-wait` | `LinuxVm` | `Process.waitFor()` 收尾：状态、`readyLatch`、`vmExited` | 必须保证一定 countDown，否则 start 会等满超时 |
| QEMU 子进程 | 系统 | 客户机 | 崩溃只影响它自己（App 隔离） |

#### 关键不变量

1. **QEMU 参数只在 `LinuxVm.buildCommand()` 里拼**。加参数时同时看 `runtime.lock.json` 的
   `alpine.modules`：内核与模块必须来自同一个 Alpine 包。
2. **控制台 = `/dev/ttyAMA0`**（用户终端）；`exec()` **不走 tty**，走 9p 文件通道
   （`shareDir/.capinux-exec/req-<id>` → 客户机 `/run/exec-agent.sh` → `out/err/code-<id>`）。
   这就是"Ctrl-C 之后下一次 exec 不再卡死"的根因修复，不要退回到写 tty。
3. **状态机**：`STOPPED → STARTING → RUNNING → STOPPING → STOPPED`（异常时 `ERROR`/`CRASHED`）。
   `setState()` 里发 `vmState`；`waitForExit()` 负责 `readyLatch.countDown()`。
4. **端口转发**：启动时把规则拼进 `netDevSpec()` 的 `hostfwd`；运行中增删走 QEMU monitor
   （`monitorForwardAdd/Remove`）。所有 `portForwards` 访问都在 `portForwardLock` 内。
5. **磁盘模式**：`disk.img` 只允许变大；rootfs 脚本版本戳 `etc/capinux/rootfs-version`
   用来给老磁盘做"只更新插件脚本"的热修（见 `init-bootstrap.sh`）。
6. **ANSI 过滤不在插件里**：原生只上报原始字节；`src/utils.ts` 提供可选的 `ansiStrip` /
   `AnsiStreamFilter`，由调用方决定是否使用。不要在原生或事件层加回过滤——否则 xterm.js
   拿不到颜色/光标/全屏程序输出。

#### 想改 X → 改哪里

| 想做的事 | 改哪里 |
|---|---|
| 加一个 API | `definitions.ts`（签名）→ `LinuxPlugin.java`（实现）→ `web.ts`（兜底）→ `verify:ios` 会检查 iOS 是否也实现 |
| 改 QEMU 参数/加新设备 | `LinuxVm.buildCommand()`；同步更新 `runtime.lock.json` 的模块列表 |
| 改 exec 协议/性能 | `LinuxVm.exec()` + `scripts/vm/init.sh` 里的 `exec-agent` + `README 3.5` |
| 改终端行为（回显/信号） | `LinuxVm.write()/keyBytes()`、`scripts/vm/init.sh` 的 shell 循环 |
| 改端口转发 | `LinuxVm` 的 `netDevSpec/monitorForward*` + `setPortForward*` |
| 改磁盘/持久化 | `LinuxVm.ensureDisk()`、`scripts/vm/init-bootstrap.sh`、`init.sh` 的 persist 段 |
| 改 apk 源 | `scripts/vm/apply-mirror.sh` + `LinuxVm.setApkMirror()` |
| 改 ANSI 规则 | `src/utils.ts`（`ansiStrip` / `AnsiStreamFilter`；只影响主动使用它的调用方） |

### 10.3 iOS 代码

| 文件 | 职责 |
|---|---|
| `LinuxPlugin.swift` | 门面 + 生命周期 + `write/sendKey` + `exec` 标记协议 + `ShellSink`/`ExecCollector` + 端口转发调度 + apk 源；`consoleOutput` 原样上报（不过滤） |
| `PortForwarder.swift` | 单个 TCP 代理（`NWListener` + 双向 pump，带背压） |
| `Sources/CapISHBridge` | Swift ↔ C 的边界（`capish_*` 函数）；无引擎时是桩，保证能编译 |

关键不变量：

1. **boot 是进程级一次性的**：`mount_root`/`become_first_process` 不能做第二次。
   `stop()/restart()` 只重启常驻 shell；换 rootfs / `reset({deleteRootfs:true})` 需要重启 App。
2. **`state` 是锁保护的计算属性**：setter 里发 `vmState`；`getStatus()` 发现 shell pid<=0 会置
   `stopped`（因此 UI 能收到死亡通知）。不要在别处直接改 `stateValue`。
3. **端口转发全在 `forwardQueue`（串行）上**：`NWListener.start()`（等 `.ready`）和
   `stop()`（等 `.cancelled`）会阻塞，不能留在主线程；`forwardRules/forwarders` 由
   `forwardLock` 保护，`statusPayload()` 读快照。回结果统一 `resolveOnMain/rejectOnMain`。
4. **`exec` 跑在子 shell**：`( command )` 而不是 `{ command }`，否则 `exec('exit')` 会杀掉常驻 shell。
5. **共享目录是 realfs 挂载**：`<Documents>/linuxvm/share` ↔ `/mnt/host`，双向实时。

### 10.4 客户机脚本（`scripts/vm/`）执行流程

Android 的 initramfs 里 `/init` 有两个角色：

```
ram  模式：  /init (init-bootstrap.sh)
               └─ cmdline 里 capinux.rootfs=ram → 直接 exec /etc/capinux/init-root.sh
                  （init.sh：加载后台模块 → 前台 shell + exec-agent + 网络 + 9p）

disk 模式：  /init (init-bootstrap.sh)
               ├─ 加载 disk 模块（virtio_blk/ext4）
               ├─ 挂 /dev/vda；空盘则 mkfs.ext4 + 解包 /dev/vdb（rootfs.tar）
               ├─ 比对 etc/capinux/rootfs-version → 不一致只覆盖 /init + /etc/capinux/*
               └─ switch_root /mnt → 磁盘里的 /init (init.sh)
```

| 脚本 | 作用 | 注意 |
|---|---|---|
| `init.sh` | 运行时 init：前台交互 shell（`setsid -c sh -l`）+ 看门狗、后台加载模块、网络/DNS、9p、exec-agent、apk 源 | shell 必须 `set +m`（无作业控制），否则 Ctrl-C 会留下坏的前台进程组 |
| `init-bootstrap.sh` | 仅磁盘模式：等 `/dev/vda`、mkfs、解包、版本戳、`switch_root` | 解包/版本戳失败要打日志并 `exec sh`（别静默） |
| `apply-mirror.sh` | 把宿主 `.capinux-mirror` 应用成 `/etc/apk/repositories`（支持 base URL 或完整多行） | 9p 挂载后才调用 |
| `udhcpc.sh` | DHCP 客户端钩子：写 IP/路由/DNS | 只在没拿到 10.0.2.x 时才会跑 |
| `capish-boot-ios.c` / `capish-shell-ios.c` / `capish-rootfs-ios.c` | iOS 的 boot / PTY shell / rootfs 解包 | 改动要重建 xcframework（见 11.4） |

### 10.5 构建期脚本

| 脚本 | 作用 | 何时跑 |
|---|---|---|
| `fetch-linux-runtime.py` | 下载 Alpine minirootfs/kernel/模块 + Termux QEMU，解包、裁剪、生成 `runtime/` 与 `manifest.json` | clone 后 / 升级版本后 |
| `build-initramfs.py` | 把 minirootfs + `scripts/vm/*` 打成 `rootfs.cpio` 与 `rootfs.tar`（含版本戳、默认 apk 源） | 由 fetch 脚本调用；改客户机脚本后必须重跑 |
| `cpio-lint.py` | 检查 cpio 条目（内核会静默丢弃不合规条目） | 由 fetch 脚本调用 |
| `fetch-ish-ios-runtime.sh` | 拉 iSH 源码、打补丁、编译、生成 `CapISH.xcframework` | 升级 iSH / 改 C 时 |
| `dev-ios-local.sh` | macOS 一键构建 + 模拟器跑 autotest | 本机 iOS 调试 |

### 10.6 Android 测试探针（`src/views/PluginTestView.vue`）

| `VITE_AUTOTEST_ONLY=` | 内容 |
|---|---|
| `final` | 综合验收：状态/能力、启动、UTF-8、ANSI 跨 chunk、按键字节、apk add、端口转发、中断、stop-during-exec、大输出截断 |
| `stress` | 压力：20 连发 exec、退出码、stderr/pty 语义、108KB/20k 行输出、5 连中断、并发/单 exec、超时恢复（Android/iOS 都支持） |
| `disk` | 持久盘模式全量（含老磁盘脚本热修验证） |
| `modes` | ram / disk 两种模式对照 |
| `emu` | x86_64 模拟器降级路径 |
| `linux` | iOS CI 用的精简探针（含 mirror/persist/modes/vmState/bulkWrite/interrupt） |

> 探针模式优先取环境变量 `VITE_AUTOTEST_ONLY`；没设时才读 `assets/autotest-mode.txt`
> （方便不重编 web 就切模式）。

### 10.7 改动检查清单

1. 改 API：`definitions.ts` + 两端原生 + `web.ts`，然后 `npm run verify:ios`、`npx tsc --noEmit`；
2. 改客户机脚本（`scripts/vm/*`）：必须重跑 `fetch-linux-runtime.py`（会重新打 initramfs），
   否则 APK 里还是旧脚本；
3. 真机回归：`VITE_AUTOTEST_ONLY=final`（约 5 分钟，含 9MB 大输出那一步）；
4. 持久盘回归：`=disk`（会验证"老磁盘热修"）；
5. 压力回归：`=stress`；
6. iOS：push 触发 CI（`.github/workflows/ios.yml`），看 `PLUGIN_CHECKS` 全 true；
   压力测试在 Actions 里手动 Run workflow，`probe` 选 `stress`，看 `PLUGIN_STRESS SUMMARY`/`AUTOTEST_RESULT.ok:true`。

---

## 11. 升级 Linux / QEMU / iSH

升级不是“改一个版本号”这么简单：Android 的内核和模块必须来自同一个 Alpine 包，
QEMU 依赖 Termux 的库闭包，iOS 的 rootfs/引擎必须和 iSH 的 ABI 对得上。下面按顺序做。

### 11.1 当前锁定版本

| 组件 | 当前 | 锁定位置 |
|---|---|---|
| Alpine | 3.25.0 | `runtime.lock.json → alpine.version` |
| Linux kernel | 7.3.8-r0（release `7.3.8-0-virt`） | `runtime.lock.json → alpine.kernel` |
| Alpine minirootfs | 3.25.0 aarch64 | `runtime.lock.json → alpine.artifacts.minirootfs`；iOS 用的是脚本生成的 `Resources/rootfs.tar` |
| Android QEMU | 1:11.1.4（Termux `qemu-system-aarch64-headless`） | `runtime.lock.json → qemu` |
| iOS 引擎 | 预编译 CI 构建 `OpenMinis/ish-arm64` HEAD（2026-12-13，Xcode 16.4；**已入库**） | `ios/CapISH.xcframework` + `ios/ish-headers`；sha256 见 `ios/PREBUILT.md`；重建脚本 `scripts/fetch-ish-ios-runtime.sh` |

### 11.2 升级 Alpine / Linux kernel（Android + iOS rootfs）

Alpine 的 `linux-virt` 包一升级，旧版本包会从 main 仓库消失，所以 `sha256` 校验失败通常就是
在提醒你更新 lock。**内核模块被嵌在 initramfs 里**，所以 kernel 和 rootfs 必须一起重建，
这也是 `--components alpine` 同时包含两者的原因。

**组件化更新（2026-12 起）**：

```bash
python3 scripts/fetch-linux-runtime.py                    # 默认 all：Alpine + QEMU
python3 scripts/fetch-linux-runtime.py --components alpine # 只更新 Alpine（kernel+rootfs+iOS rootfs）
python3 scripts/fetch-linux-runtime.py --components qemu   # 只更新 Android QEMU（不碰 Alpine）
```

- 第一次生成必须跑 `all`；之后只更新某个组件时，未选中的产物（assets / jniLibs / manifest 段）
  原样保留；
- `--components alpine` 会重新生成 `rootfs.cpio`/`rootfs.tar`、更新 iOS `Resources/rootfs.tar`、
  更新 manifest 的 Alpine/kernel/rootfs 段；不会动 `jniLibs/`；
- `--components qemu` 只重写 `jniLibs/` 和 manifest 的 `qemu` 段；不会下载 Alpine 产物。

步骤：

1. 打开 `runtime.lock.json`，更新：
   - `alpine.version` / `alpine.releaseBase`（例如 `v3.24` → `v3.25`）；
   - `alpine.kernel.package/version/url/bytes/sha256/image/release`；
   - `alpine.artifacts.minirootfs.path/bytes/sha256`；
   - `alpine.persist.packages` 里 e2fsprogs 及其依赖的版本/sha（只有 Android disk 模式用；
     仓库分支由脚本从 `releaseBase` 推导，**不要**在脚本里写死分支）；
   - `alpine.modules` 的条目是相对 `lib/modules/<release>/` 的路径；只要新内核的模块布局不变就
     不用改，变了要同步（脚本会逐个校验，缺一个直接失败）。
2. 下载新包并算 sha256（版本从 APKINDEX/目录页取）：
   ```bash
   curl -fLO https://dl-cdn.alpinelinux.org/alpine/v3.25/main/aarch64/linux-virt-<ver>.apk
   shasum -a 256 linux-virt-<ver>.apk
   ```
3. 重新生成运行时：
   ```bash
   python3 scripts/fetch-linux-runtime.py --components alpine
   ```
   脚本会校验 kernel/modules 来自同一个包；不一致时客户机会表现为“没网卡 / `/mnt/host` 空”，
   所以不要只替换 kernel 不换 modules。
4. iOS 的 rootfs **由脚本生成并自动拷贝**，不是单独下载 raw minirootfs：
   - `fetch-linux-runtime.py --components alpine` 会把同一份生成的
     `runtime/android/assets/linux/rootfs.tar` 拷到
     `ios/Sources/LinuxPlugin/Resources/rootfs.tar`；这份 tar 里包含 `/init`、`/etc/capinux/*`、
     e2fsprogs 等，**不要用 raw `alpine-minirootfs-*.tar.gz` 覆盖**（会丢这些文件）；
   - 该文件要提交；CI 只校验仓库里的这份（见 `.github/workflows/ios.yml`），不再按固定版本下载；
   - 只更新 iOS rootfs：跑 `--components alpine` 即可；`npx cap sync ios` 只在
     Package.swift/插件接线变化时才需要，单纯换 rootfs 文件不需要；
   - iOS 不需要 Alpine 内核/模块（iSH 自己模拟内核），但 minirootfs 的 musl/ABI 要能跑在 iSH 的
     arm64 上；先小版本升级，别跨太多。

   > **rootfs 变了怎么让老用户也生效？**
   > 构建脚本会把 `scripts/vm/*` 的内容哈希写成客户机里的 `/etc/capinux/rootfs-version`。
   > 磁盘模式启动时 `init-bootstrap.sh` 会拿它和磁盘上的比对：不一致就**只覆盖**
   > `/init` 和 `/etc/capinux/*`（用户 `apk add` 的包和数据不动），然后 `switch_root`。
   > 所以升级插件**不需要**让用户重装或 `reset()`；ram 模式本来就每次全新。

   > **disk 模式注意（2026-12 更新）**：
   > - 首次启动/修复时，rootfs 的 tar（5.5MB gz / 12.8MB 解压）先解到 initramfs 的 RAM
   >   暂存，校验 `/usr/lib/libapk.so.3.0.0` 完整后再拷到 ext4，最后 `rm -rf`；峰值约
   >   **13MB**，不是把 1–2GB 的磁盘镜像读进内存。这样做是因为 QEMU 11.1.4 + TCG 下
   >   直接 `gzip | tar` 到 ext4 实测会偶发只解一半（apk 的 libapk 变 0 字节）。
   > - 旧版留下的半成品盘（`/init` 存在但 libapk 0 字节）启动时会被检测到并自动修复：
   >   不 mkfs、保留用户数据，用 RAM 暂存完整覆盖一遍。
   > - 内核模块由 `init-bootstrap.sh` 在 `switch_root` 前从 **initramfs** 同步到磁盘的
   >   `opt/capinux/modules`，不再依赖 `rootfs.tar` 解包（某些 BusyBox tar 会把模块解成
   >   0 字节，且会连带后面的 `/sbin`、`/usr` 缺失；实测 Alpine 3.25）。所以
   >   `rootfs.tar` 里**不再带** `.ko`，模块只有 initramfs 这一份。
   > - `stop()` 是优雅停机，会 flush；`stop({force:true})` 是硬杀，可能丢未 flush 的写入。
   >   持久化验证/生产请用 `stop()`，或先 `exec('sync')` 再 force。
   > - 跨**大版本**（如 3.23 → 3.25）的旧 `disk.img` 的 **userland 不会自动升级**：
   >   热修只覆盖 `/init`、`/etc/capinux` 和内核模块。要新 userland 请
   >   `reset({deleteDisk:true})`（会清数据）或先在客机里 `apk upgrade`。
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
3. 只重新生成 QEMU 组件（不会下载/重建 Alpine）：
   ```bash
   python3 scripts/fetch-linux-runtime.py --components qemu
   ```
   脚本会重新解析 Termux index、解包 binary + `usr/lib/*.so*` 闭包，重写 `jniLibs/` 并只更新
   `manifest.json` 的 `qemu` 段。如果 Termux 的版本和 lock 不一致，脚本会警告，
   按提示更新 lock 后再跑，避免 manifest 里的版本和实际产物不一致。
4. 回归：
   - APK 的 `lib/arm64-v8a/` 里有 QEMU 和所有依赖库；
   - `start()` 能 boot（QEMU 版本变化可能影响 chardev/9p 参数）；
   - `exec`、`write`、`sendKey`、共享目录、disk 模式；
   - 如果 QEMU 新版需要新的 `.so`，`DT_NEEDED` 闭包会自动带上；缺库会在 logcat 里
     `CANNOT LINK EXECUTABLE`。

### 11.4 升级 iOS iSH 引擎（维护用；日常不需要）

> **仓库已带预编译引擎**：`ios/CapISH.xcframework` + `ios/ish-headers`（2026-12-13 构建，
> Xcode 16.4）已经入库；clone 后 `npx cap sync ios` + Xcode 直接构建，
> **不需要编译 iSH**。CI 也直接使用这份入库产物，不再等待/下载 `ios-ish` artifact。
> 下面只在升级 iSH/改 C 代码时执行；**先备份旧引擎，不要直接删**。

完整步骤、原理、补丁和裁剪见 **[ISH-IOS.md](ISH-IOS.md)**。最短流程：

```bash
cd plugins/capacitor-linux
# 先备份（不要删掉可用的旧引擎；脚本会覆盖）
cp -a ios/CapISH.xcframework ios/CapISH.xcframework.bak-$(date +%Y%m%d)
rm -rf ios/ish-vendor ios/ish-build
ISH_COMMIT=<new-sha> bash scripts/fetch-ish-ios-runtime.sh
npx cap sync ios
# xcodebuild + 模拟器 autotest
```

注意：

- **指定了新 commit 时脚本会校验 vendor**：如果 `ios/ish-vendor` 停在别的 commit，脚本直接报错
  并提示 `rm -rf ios/ish-vendor`（以前只"复用"不校验，`ISH_COMMIT=<new>` 会静默构建旧引擎）；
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

- `npm run verify:ios` / `npm run audit:plugins` 通过；`npx tsc --noEmit`（插件目录）通过；
- **iOS**：push 触发 CI，`.github/workflows/ios.yml` 里 `PLUGIN_CHECKS` 必须全 `true`
  （`exec/bulkWrite/vmState/interrupt/mirror/persistence/modes/network/share/writeWritten/nativeBridge`），
  端口转发还要过"宿主侧 curl"那一步；`LN_DEMO_RESULT`/`PLUGIN_LN` 校验原生↔客机双向示例；
- **Android 真机**（约 5 分钟）：
  ```bash
  VITE_AUTOTEST=1 VITE_AUTOTEST_ONLY=final npm run build
  npx cap sync android
  (cd android && ./gradlew assembleDebug)
  adb -s <serial> install -r android/app/build/outputs/apk/debug/app-debug.apk
  adb -s <serial> shell am start -n com.myapp.testionic/.MainActivity
  adb -s <serial> logcat -d -s Capacitor/Console:* | grep PLUGIN_FINAL
  ```
  期望：`2.start` running、`3.utf8_exec` 无 `�`、`4.ansi_*` 无 ESC、`5.keys` 全对、
  `6.apk_add` code 0、`7.port_forward` active、`8.after_interrupt` code 0、
  `10.stop_during_exec` aborted、`11.big_output` truncated；
- **持久盘**：`VITE_AUTOTEST_ONLY=disk`（会顺带验证"老磁盘脚本热修"）；
- **压力**：`VITE_AUTOTEST_ONLY=stress`；
- 记录新版本到 README 的「当前锁定版本」和 `runtime.lock.json` 的注释。

### 11.6 回滚


- Android：`git checkout -- runtime.lock.json`，重新跑 `fetch-linux-runtime.py`，重装 APK；
- iOS：`git checkout -- runtime.lock.json` 不恢复引擎；重新用旧 `ISH_COMMIT` 构建
  （删 vendor/build/xcframework），rootfs 也要回到对应 Alpine 版本；
- 保留上一版 APK/IPA 或模拟器 App 容器，避免升级失败后无法对照。

### 11.7 升级后需要重新生成 / 提交的产物

| 产物 | 谁生成 | 要不要入库 |
|---|---|---|
| `runtime/android/assets/linux/{kernel,rootfs.cpio,rootfs.tar,manifest.json}` | `fetch-linux-runtime.py` | ❌ 不入库（clean clone 重新生成） |
| `runtime/android/jniLibs/arm64-v8a/*.so`（QEMU + 闭包） | 同上 | ❌ 不入库 |
| `ios/Sources/LinuxPlugin/Resources/rootfs.tar` | 同上（脚本会同步拷一份） | ✅ **要提交**（iOS 从 SPM 资源读） |
| `ios/CapISH.xcframework` | `fetch-ish-ios-runtime.sh` | ✅ **要提交**（预编译引擎，GPLv3） |
| `runtime.lock.json` | 手工维护 | ✅ 要提交（版本 + sha256 的唯一来源） |

> 只改 `scripts/vm/*`（客户机脚本）时：重跑 `fetch-linux-runtime.py` 即可，`runtime.lock.json`
> 不用动；版本戳会自动变，老磁盘用户下次启动时被热修。
>
> **组件化产物**：`--components alpine` 负责 kernel / rootfs / iOS rootfs；
> `--components qemu` 负责 `jniLibs/`。iOS rootfs 是脚本生成的 tar（含 `/init`、`/etc/capinux`、
> e2fsprogs），**不要用 raw minirootfs 覆盖**；CI 只校验提交的这份（不再按固定版本下载）。

### 11.8 本次升级实测（2026-12-12）

从 **3.23.8 / 6.18.65 / QEMU 1:11.1.3** 升到 **3.25.0 / 7.3.8 / QEMU 1:11.1.4**，按本文方法完整走过一遍：

| 项 | 结果 |
|---|---|
| 版本发现 | `latest-stable` = 3.25.0；`linux-virt` = 7.3.8-r0（release 7.3.8-0-virt）；minirootfs 3.25.0；Termux QEMU 1:11.1.4 |
| `--components qemu` | ✅ 只重写 `jniLibs/` + manifest 的 qemu 段；kernel/rootfs/iOS rootfs 字节不变 |
| `--components alpine` | ✅ 只重建 kernel/rootfs/iOS rootfs；jniLibs/QEMU 字节不变 |
| `--components all`（默认） | ✅ 全量重新生成；runtime 91.8 MB |
| Android 真机 ram | ✅ `getInfo` = 3.25.0 / 7.3.8-0-virt / 1:11.1.4；启动 15.3s；`apk-tools 3.0.11`、DNS、`/mnt/host` 正常 |
| Android 真机 disk（新盘） | ✅ 首次 mkfs + RAM 暂存 + 拷盘 52.5s；`/dev/vda` 973.4M/16.4M used；eth0 10.0.2.15；9p；exec-agent；`apk add`/`httpd` 正常 |
| disk 旧半成品盘修复 | ✅ 56.4s；检测到 libapk 0 字节后自动 RAM 暂存覆盖；`apk`/`httpd` 恢复；用户数据保留 |
| disk 热修（改 stamp 重启） | ✅ 30–35s；模块/网络/9p 正常 |
| disk 持久化 | ✅ 优雅 `stop()` + `sync` 后文件保留；`force:true` 硬杀可能丢未 flush 写（见 11.2 注意） |
| `VITE_AUTOTEST_ONLY=final`（真机） | ✅ 17 条全过；start/UTF-8/ANSI/keys/apk add/port forward/ctrl-c/big output(8MiB 截断)/stop during exec |
| `VITE_AUTOTEST_ONLY=stress`（真机） | ✅ A–H 全过；20 次 exec、exit 0/1/42、stdout/stderr 分离、108KB/20001 行、5/5 中断、并发、timeout 后恢复 |
| `VITE_AUTOTEST_ONLY=disk`（真机） | ✅ 全过；含 `httpd=/usr/sbin/httpd`、`wget=PORT_FWD_OK`、mirror set/reset、重启后 stamp/状态 |
| `VITE_AUTOTEST_ONLY=linux`（真机） | ✅ `PLUGIN_CHECKS` 12 项全 true；`PLUGIN_AUTOTEST_RESULT.ok:true`；nativeBridge、CI 转发 28090 宿主 curl `PORT_FWD_OK` |
| x86_64 模拟器 | ✅ `supported:false`（reasons: 无 arm64-v8a）；`start/restart` → `UNSUPPORTED_DEVICE`；`exec/write/sendKey` → `VM_NOT_RUNNING`；端口转发可建但 `active:false` |
| iOS CI | ✅ run `48981985241` 全绿；`PLUGIN_CHECKS` 12 项全 true（`exec/bulkWrite/vmState/interrupt/mirror/persistence/modes/network/share/writeWritten/xterm/nativeBridge`）；使用提交的生成 rootfs |

**这次更新方法本身发现并修复的问题**：

1. `fetch-linux-runtime.py` 里 persist 包的仓库分支写死 `v3.23`，只改 lock 会 404 → 改为从
   `releaseBase` 推导；
2. `rootfs.tar` 里的内核模块在 Alpine 3.25 的 BusyBox tar 下被解成 0 字节，且会连带后面的
   `/sbin`、`/usr` 缺失 → 磁盘 tar 不再带模块，`init-bootstrap.sh` 从 initramfs 同步
   （单一数据源）；
3. QEMU 11.1.4 + TCG 下把 tar 直接解到 ext4 会偶发只解一半（libapk 0 字节）→ 先解到 RAM
   暂存、校验哨兵、再拷盘；已坏盘自动修复（11.2 注意）；
4. iOS CI 写死下载 3.23.8 的 raw minirootfs 覆盖提交的 rootfs → 改为校验提交的生成 rootfs；
5. README 原步骤让人手动 `curl` raw minirootfs 到 iOS → 已改为“脚本自动生成/拷贝，
   不要用 raw 覆盖”；
6. 组件化：`--components alpine|qemu|all`，未选中的产物原样保留；第一次必须 all；
7. Linux 探针在 Android 上的 3 个假失败（ram 持久化、Ctrl-C 在 256KB 写之后、apk 90s
   超时）→ 探针改为 Android 持久化先切 disk、Ctrl-C/mirror 放到 bulk 之前、apk 超时
   240s；iOS CI 同步覆盖。

### 11.9 2026-12-13 稳健性回归 + 压力测试

| 项 | 结果 |
|---|---|
| Android 真机（arm64，Android 10）`VITE_AUTOTEST_ONLY=linux` | ✅ `PLUGIN_CHECKS` 13 项全 true（exec/bulkWrite/vmState/interrupt/mirror/persistence/modes/network/share/writeWritten/xterm/pythonNative/pythonHttp）；`PLUGIN_AUTOTEST_RESULT.ok:true`；netdiag 首次 exec 不再 `EXEC_AGENT_UNAVAILABLE` |
| Android 真机 `VITE_AUTOTEST_ONLY=stress` | ✅ A 连续 20/20 exec（60.2s）；B 退出码 0/1/42 全对；C stdout/stderr 分离；D `seq 1 20000` = 108,894 字节 / 20,001 行、code 0；E 连续 5/5 次 Ctrl-C 后立即 exec 成功；F 并发两个 exec 都成功；G 3s 超时 `timedOut:true, code:-1`；H 超时后 `RECOVER-6` 恢复；`DONE` |
| Android 端口转发数据面 | ✅ `start({forwardPorts:'28090:28081'})` 与运行时 `setPortForward` 两种路径都通：客户机 `nc -l -p 28081 -s 0.0.0.0`，宿主 `adb forward` + `curl http://127.0.0.1:28090/` 得到 `PORT_FWD_OK` |
| Android x86_64 模拟器（Pixel_6，API 36） | ✅ 按设计**不支持**：`getCapabilities.supported:false`、`reasons` 指明无 arm64-v8a；`start()` → `UNSUPPORTED_DEVICE`，不崩溃；autotest `skipped:true` |
| iOS CI（模拟器，Alpine 3.25） | ✅ 最新 normal run [`49075729264`](https://github.com/Cinichengbuweikong/tmp_testionic/actions/runs/49075729264) 全绿；`CHECKS` 14 项全 true（含 nativeBridge）；宿主侧 curl 端口转发 `PORT_FWD_OK`；使用同 commit 重建的 CapISH 引擎（ios-ish [`49075751874`](https://github.com/Cinichengbuweikong/tmp_testionic/actions/runs/49075751874)）和提交的 rootfs |
| iOS CI `probe=stress` | ✅ run [`49076991592`](https://github.com/Cinichengbuweikong/tmp_testionic/actions/runs/49076991592) 全绿；A 20/20 exec（709ms）；B 0/1/42；C pty 合并模式 `merged:true, sep:true`；D 128,894 字节 / 20,001 行、code 0（iSH pty 较慢，超时给 120s）；E 5/5 中断；F iOS 单 exec：第二个正确 `BUSY` 拒绝，随后 `CONC-A`/`CONC-B` 都成功；G `code:-3, timedOut:true` 3.0s；H `RECOVER-6`；`PLUGIN_AUTOTEST_RESULT.ok:true` |

**本轮修复中直接由这些测试暴露/回归的问题**：

1. 客户机 exec-agent 的请求文件在 `exit`/`exec` 后可能被下一条请求重新 source；旧 `set -m`
   在没有控制终端的 `setsid` 代理里也拿不到独立进程组 → 改为每个请求
   `setsid sh -c ...` + `trap` 清理 + 父进程兜底 `rm`，超时/中断按进程组 kill；
2. 启动后立刻 `exec` 偶发 `EXEC_AGENT_UNAVAILABLE`：9p 上上一轮的 `.alive` 还“新鲜”，
   新客户机 agent 其实没起来 → `start()` 清理 `.alive`，最多等 30s；
3. iOS `status` 里 `portForwards` 直接放 Swift struct → Capacitor JSON 序列化返回 `{}`；
   改为 `forwardRuleDict`；
4. iOS `.rootfs-ok` 记录的是 App 沙盒绝对路径，App 升级后路径变化 → 重新解包并清空
   Documents rootfs；改为 rootfs.tar 内容 SHA256 指纹（旧绝对路径标记自动迁移）；
5. iOS `exec` 在 END 标记早于 `onFinish` 安装时 Promise 永久不 resolve → pending result
   补发；8MiB 截断按字节；UTF-8 跨 chunk carry；pty `-EAGAIN` 重试而不是截断；
6. 端口转发测试脚本的 `nc -l -p` 默认只监听 IPv6，QEMU hostfwd/宿主代理走 IPv4 会
   “建规则成功但数据面不通” → 测试和文档改为 `0.0.0.0`（客户机服务也应按此写）；
7. Android 干净 `poweroff -f` 曾报 `crashed`；`WRITE_DROPPED` 误报 `WRITE_PARTIAL`；
   stop 在解包阶段是 no-op；旧 waiter 影响新 VM；QEMU stdout 不排空；exec 输出无上限；
   `setApkMirror` 单行 lines 被当成 URL；端口转发回滚失败仍报 active——均已修复。
8. iOS stress 首跑暴露的是测试脚本语义问题，不是插件回归：`--ln-demo` 的 native demo
   会和压力 exec 抢单 exec collector（F/G/H 全 `BUSY`）；F 用 Android 的“并发的两个
   都成功”去要求 iOS 的“单 exec/BUSY 拒绝”；D 的 60s 对 iSH pty 偏紧。探针已按
   iOS 真实语义修好并重跑全绿；这也是本轮新增 `probe=stress` CI 入口的价值。

> 说明：`stress` 探针已按平台适配：Android 的 stdout/stderr 是独立文件通道，
> 断言必须分离；iOS 的 pty 合并两路输出，断言按 `merged:true` 验证。iOS 的 F
> 用例按“单 exec、第二个 BUSY 拒绝、之后恢复”的真实语义测试，不再强行要求并发
> 两个都成功；iOS stress 也不启动 `--ln-demo`，避免 native demo 与压力用例抢
> 同一个 exec collector。CI 触发方式：`workflow_dispatch` 选择 `probe=stress`。

## 12. 与原生代码互相通信

> 目标：App 原生层（Android Java/Kotlin、iOS Swift/ObjC）和 Linux 客机**双向**收发数据，
> 两边都能拿到对方的回复。**不需要给插件新增任何 API**：插件只负责启动客机、
> 端口转发、`exec`；数据面就是普通 TCP。
>
> 本仓库里有一个**可运行**的完整示例：
> JS 装配 [`src/lib/linux-native-demo.js`](../../src/lib/linux-native-demo.js)、
> Android [`LinuxNativeBridgeDemo.java`](../../android/app/src/main/java/com/myapp/testionic/LinuxNativeBridgeDemo.java)、
> iOS [`AppDelegate.swift`](../../ios/App/App/AppDelegate.swift)（`LinuxNativeBridgeDemo`）。
> iOS CI 用 `--ln-demo` 启动它并断言两个方向都成功。

### 12.1 原理

```
        App 进程（WebView + 原生代码）
        ┌──────────────────────────────────────────────┐
        │ 原生监听 127.0.0.1:29999      (客机 → 原生)    │
        │ 原生连   127.0.0.1:28999      (原生 → 客机)    │
        └────────▲───────────────────────────┬─────────┘
                 │ 客机连 10.0.2.2 / 127.0.0.1 │ setPortForward(28999 → 19999)
                 │                             ▼
        ┌────────┴──────────────────────────────────────┐
        │ Linux 客机（QEMU / iSH）                       │
        │ 小服务：监听 19999；主动连宿主 29999            │
        └───────────────────────────────────────────────┘
```

- 客机是**独立的一台 Linux**，有自己的 `127.0.0.1` 和 eth0 `10.0.2.15`；
- **原生 → 客机**：客机里起 TCP 服务；`setPortForward({ hostPort, guestPort })` 把宿主
  `127.0.0.1:hostPort` 映射到客机；原生用普通 `Socket` 连。
- **客机 → 原生**：原生在 `127.0.0.1:port` 监听；客机连 `10.0.2.2:port`
  （Android：QEMU/SLIRP 会把它翻译成宿主 `127.0.0.1`）或 `127.0.0.1:port`
  （iOS：客机 socket 就是宿主 socket）。
- **一条 TCP 连接天然全双工**：只要宿主先发起（经端口转发），客机可以随时在同一条连接上回写，
  不需要依赖“客机主动连宿主”那条路径。

地址速查：

| 地址 | 是谁 | 谁可以连 |
|---|---|---|
| 客机 `127.0.0.1` | 客机自己的 loopback | 只有客机内部；**Android 端口转发连不到**（hostfwd 连的是 `10.0.2.15`）；iOS 可以（客机 socket 就是宿主 socket） |
| 客机 `10.0.2.15` | 客机 eth0（QEMU 静态分配） | 客机内部；Android `hostfwd` 实际连的就是它 |
| 客机 `10.0.2.2` | SLIRP 网关 = 宿主 | 客机（Android）→ 宿主 `127.0.0.1` |
| 宿主 `127.0.0.1` | 手机 / 模拟器 loopback | App 原生代码、WebView、同一台设备的其它 App |

### 12.2 客机里的「小服务」（agent）

> 这里的 **agent 是“常驻小助手程序”**，不是 AI/LLM：它只是收一行请求、做一件事、回一行。
> 插件内部的 `/run/exec-agent.sh` 就是同类东西（文件版）；这里是 TCP 版。

```sh
#!/bin/sh
# ln-agent.sh <host> <native-port> <guest-port>
# Android: host=10.0.2.2   iOS: host=127.0.0.1
HOST=${1:-10.0.2.2}
NATIVE_PORT=${2:-29999}
GUEST_PORT=${3:-19999}
ACK_FILE=/tmp/ln-guest-ack.txt

cat > /tmp/ln-handler.sh <<'H'
#!/bin/sh
read -r line
case "$line" in
  NATIVE_TO_GUEST*) echo "GUEST_ACK ${line#NATIVE_TO_GUEST }" ;;
  *) echo "GUEST_UNKNOWN $line" ;;
esac
H
chmod +x /tmp/ln-handler.sh

# 1) 原生 -> 客机：监听所有地址（Alpine 的 busybox nc 默认 :: 双栈）
nc -lk -p "$GUEST_PORT" -e /tmp/ln-handler.sh &

# 2) 客机 -> 原生：主动连宿主，把原生 ACK 记到文件里，供测试/调用方读取
i=0
while [ $i -lt 240 ]; do
  ack=$(printf 'GUEST_TO_NATIVE hello-from-guest\n' | nc -w 2 "$HOST" "$NATIVE_PORT")
  if [ -n "$ack" ]; then
    printf '%s\n' "$ack" > "$ACK_FILE"
    echo "GUEST_GOT [$ack]"
    break
  fi
  i=$((i+1))
  sleep 0.5
done
wait
```

说明：

- `nc -lk` 是 BusyBox 1.37 的“持续监听 + 每个连接跑 `-e` 程序”；
- 客机服务必须监听 `10.0.2.15` 或所有地址（`0.0.0.0` / `::`），**不能只监听 `127.0.0.1`**（Android）；
- iOS 上 `HOST` 用 `127.0.0.1`；Android 用 `10.0.2.2`。

### 12.3 JS 侧装配（现有插件 API）

```js
import { Linux } from 'capacitor-linux';
import { Capacitor } from '@capacitor/core';

const host = Capacitor.getPlatform() === 'ios' ? '127.0.0.1' : '10.0.2.2';

await Linux.start();

// 把 12.2 的脚本写进客机并启动（实际项目里可以直接放 rootfs，或由原生写 /mnt/host）
const script = `
cat > /tmp/ln-handler.sh <<'H'
#!/bin/sh
read -r line
case "$line" in
  NATIVE_TO_GUEST*) echo "GUEST_ACK \${line#NATIVE_TO_GUEST }" ;;
  *) echo "GUEST_UNKNOWN $line" ;;
esac
H
cat > /tmp/ln-agent.sh <<'A'
#!/bin/sh
nc -lk -p 19999 -e /tmp/ln-handler.sh &
i=0
while [ $i -lt 240 ]; do
  ack=$(printf 'GUEST_TO_NATIVE hello-from-guest\\n' | nc -w 2 ${host} 29999)
  if [ -n "$ack" ]; then
    printf '%s\\n' "$ack" > /tmp/ln-guest-ack.txt
    break
  fi
  i=$((i+1))
  sleep 0.5
done
wait
A
chmod +x /tmp/ln-handler.sh /tmp/ln-agent.sh
sh /tmp/ln-agent.sh >/tmp/ln-agent.log 2>&1 &
echo AGENT_STARTED
`;
await Linux.exec({ command: script, timeoutMs: 30000 });

// 原生 -> 客机：宿主 127.0.0.1:28999 转发到客机 19999
await Linux.setPortForward({ hostPort: 28999, guestPort: 19999 });
```

> 完整可运行版就是 [`src/lib/linux-native-demo.js`](../../src/lib/linux-native-demo.js)
> （`setupLinuxNativeDemo()` / `readLinuxNativeGuestAck()`），上面的脚本与它一致。

### 12.4 Android 原生侧

```java
// 1) 客机 -> 原生：监听 loopback（客机连 10.0.2.2:29999 会到这里）
try (ServerSocket server = new ServerSocket(29999, 8, InetAddress.getByName("127.0.0.1"))) {
    try (Socket inbound = server.accept()) {
        BufferedReader r = new BufferedReader(
                new InputStreamReader(inbound.getInputStream(), StandardCharsets.UTF_8));
        String guestMsg = r.readLine();                  // GUEST_TO_NATIVE hello-from-guest
        BufferedWriter w = new BufferedWriter(
                new OutputStreamWriter(inbound.getOutputStream(), StandardCharsets.UTF_8));
        w.write("NATIVE_ACK " + guestMsg.replaceFirst("^GUEST_TO_NATIVE\\s*", "") + "\n");
        w.flush();
    }
}

// 2) 原生 -> 客机：连端口转发的宿主端口（28999 -> 客机 19999）
try (Socket outbound = new Socket("127.0.0.1", 28999)) {
    BufferedWriter w = new BufferedWriter(
            new OutputStreamWriter(outbound.getOutputStream(), StandardCharsets.UTF_8));
    BufferedReader r = new BufferedReader(
            new InputStreamReader(outbound.getInputStream(), StandardCharsets.UTF_8));
    w.write("NATIVE_TO_GUEST hello-from-native\n");
    w.flush();
    String reply = r.readLine();                         // GUEST_ACK hello-from-native
}
```

- 生产代码要放到**后台线程**，并且两个方向都加**重试**（VM 启动/客机 agent 启动存在时序）；
- 完整带重试、两个线程、`LN_DEMO_RESULT` 日志的版本：
  [`LinuxNativeBridgeDemo.java`](../../android/app/src/main/java/com/myapp/testionic/LinuxNativeBridgeDemo.java)。

### 12.5 iOS 原生侧

```swift
// 1) 客机 -> 原生：监听 127.0.0.1:29999（客机连 127.0.0.1:29999 会到这里）
var addr = sockaddr_in()
addr.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
addr.sin_family = sa_family_t(AF_INET)
addr.sin_port = in_port_t(29999).bigEndian
addr.sin_addr.s_addr = inet_addr("127.0.0.1")

let fd = socket(AF_INET, SOCK_STREAM, 0)
// bind(fd, ...); listen(fd, 8); let client = accept(fd, nil, nil)
// readLine(client) -> "GUEST_TO_NATIVE ..."; writeAll(client, "NATIVE_ACK ...\n")

// 2) 原生 -> 客机：连 127.0.0.1:28999（插件 PortForwarder -> 客机 19999）
// connect(fd2, ...); writeAll(fd2, "NATIVE_TO_GUEST hello-from-native\n")
// readLine(fd2) -> "GUEST_ACK hello-from-native"
```

- 完整 BSD socket 版本（含 `readLine`/`writeAll`/重试/`SIGPIPE` 处理）：
  [`AppDelegate.swift`](../../ios/App/App/AppDelegate.swift) 的 `LinuxNativeBridgeDemo`；
- iOS 上对端提前关连接时 `send()` 可能触发 `SIGPIPE`，示例里 `signal(SIGPIPE, SIG_IGN)`；
- iOS 客机 socket 就是宿主 socket，所以客机侧监听的 `19999` 与宿主端口是同一套命名空间。

### 12.6 预期结果

```
客机日志：GUEST_GOT [NATIVE_ACK hello-from-guest]
客机文件：/tmp/ln-guest-ack.txt 内容 NATIVE_ACK hello-from-guest
原生日志：guest->native: GUEST_TO_NATIVE hello-from-guest  =>  NATIVE_ACK hello-from-guest
原生日志：native->guest: GUEST_ACK hello-from-native
原生结果：LN_DEMO_RESULT {"ok":true,"nativeToGuest":"GUEST_ACK hello-from-native",
                          "guestToNative":"GUEST_TO_NATIVE hello-from-guest"}
```

两边都拿到了对方返回的内容：原生拿到 `GUEST_ACK hello-from-native`，客机拿到
`NATIVE_ACK hello-from-guest`。

### 12.7 局限与注意事项

1. **只支持 TCP**；端口转发只绑宿主 `127.0.0.1`，不会暴露到局域网；UDP 不支持。
2. **Android 客机服务必须监听 `10.0.2.15` 或所有地址**（`0.0.0.0` / 双栈 `::`；
   BusyBox `nc -l` 默认就是 `::`）。只监听 `127.0.0.1` 时 QEMU hostfwd 连不上
   （2026-12-12 真机实测）。iOS 两者皆可。
3. VM 必须已经 `start()`；端口转发规则可以在 `start()` 前设置，`stop()` 保留、
   `start()` 恢复，`reset()` 清空。最多 64 条（iOS 硬性），`hostPort ≠ guestPort`。
4. **客机小服务的生命周期**跟着客机走：VM 重启后要重新启动；可以在 `start()` 后用
   `exec()` 启动（示例做法），或把它放进 rootfs 的 init 脚本。
5. **不要用 `exec()` 当高频 RPC**：Android 约 2s/次且串行；数据面用 TCP。`exec()` 适合
   “一次性启动服务/查询”，TCP 适合持续通信。
6. **安全**：宿主的 `127.0.0.1:hostPort` 和原生监听端口对**同一台设备上的其它 App** 可见；
   原生看到的对端地址也是 `127.0.0.1`，无法区分是客机还是别的 App。
   - 用**随机端口 + 协议里带 token**；
   - 不要把 `nc -e /bin/sh` 长期挂在固定端口上（示例里的 `-e` 只是测试用，真实服务应只认固定协议）。
7. **性能**：同一连接内是 ms 级；每起一个 `nc` 约 300ms（Android TCG fork）。
   大文件/大流量优先用共享目录 `/mnt/host` 或分块。
8. **iOS 的 PortForwarder 只有 host→guest**；guest→host 直接连宿主 loopback；
   注意客机监听的端口和宿主端口是同一套命名空间，避免冲突。
9. **`forwardPorts` 仅 Android**（iOS 忽略它，用 `setPortForward`）；
   `start({ forwardPorts: '28991:19991,28992:19992' })` 的规则现在也会进入规则表，
   `listPortForwards()` / `removePortForward()` 都能看到/管理（2026-12-12 修复）。
10. **不需要新增插件 API**；也不涉及 LLM。“agent”就是客机里的小助手进程。

### 12.8 实测记录（2026-12-12）

| 项 | 结果 |
|---|---|
| Android 真机（Redmi K30S / Android 10 / arm64） | ✅ 原生→客机收到 `GUEST_ACK hello-from-native`；客机→原生收到 `NATIVE_ACK hello-from-guest`；`LN_DEMO_RESULT {"ok":true,...}` |
| 多端口（Android 真机） | ✅ `start({forwardPorts:'28991:19991,28992:19992'})` 两条都在 `listPortForwards()`；删 28991 返回 `{removed:1}` 且真的断开；再删返回 `{removed:0}` |
| 客机只监听 `10.0.2.15` | ✅ hostfwd 能连；客机本机连 `127.0.0.1:19990` 被拒（只服务 eth0） |
| 客机只监听 `127.0.0.1` | ❌ hostfwd 连上后收不到数据（QEMU 连的是 `10.0.2.15`） |
| 宿主 Wi-Fi IP 连转发端口 | ❌ Connection refused（只绑 `127.0.0.1`，未暴露到局域网） |
| Android x86_64 模拟器 | ❌ 不适用：QEMU 引擎只有 arm64；插件按设计报 `UNSUPPORTED_DEVICE` |
| iOS CI（模拟器，Alpine 3.25，GitHub Actions run `48981985241`） | ✅ 步骤 `Run app in simulator...` 全绿；`CHECKS` 12 项全 true（含 `nativeBridge`）；`LN_DEMO_RESULT` 断言 `ok:true`（两个方向都拿到对方回复） |

## 13. 许可证

MIT。QEMU（GPLv2）、Alpine（MIT 等）、iSH（GPLv3）等第三方许可证见各上游仓库与
仓库根目录的许可证说明。
