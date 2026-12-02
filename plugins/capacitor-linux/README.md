# capacitor-linux

在 Capacitor App 里跑一个**真正的 Linux 环境**，并提供命令执行、交互式终端、文件共享和
共享目录。Android 和 iOS 使用**不同引擎**，能力边界也不同；本文只写当前真实行为。

| 平台 | 引擎 | 隔离 | 状态 |
|---|---|---|---|
| Android | QEMU TCG（独立进程） | `process`：客户机崩溃不拖垮 App | ✅ 真机实测 |
| iOS | iSH-ARM64（App 进程内） | `none`：iSH/内核级崩溃会带走 App | ✅ 模拟器实测（真机待回归） |
| Web | 无 | — | ❌ `UNSUPPORTED_PLATFORM` |

- Android：Alpine **3.23.8** / kernel **6.18.65** / QEMU **11.1.3**，只支持 `arm64-v8a`，
  最低 **Android 7.0（API 24）**。
- iOS：Alpine minirootfs **3.23.8**，最低 **iOS 15**；客户机文件系统用 **realfs**，
  客户机 `/` 直接映射宿主 `<App 容器>/Documents/linuxvm/ish-root`。
- 两个平台都**完全离线**启动（kernel/rootfs/引擎随 App 分发），不需要网络。

---

## 1. 安装与构建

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
# 1) 编译 iSH-ARM64 引擎 -> ios/CapISH.xcframework（macOS + Xcode）
bash plugins/capacitor-linux/scripts/fetch-ish-ios-runtime.sh

# 2) Alpine rootfs（SPM 资源，~4MB gzip）
curl -fL -o plugins/capacitor-linux/ios/Sources/LinuxPlugin/Resources/rootfs.tar \
  https://dl-cdn.alpinelinux.org/alpine/v3.23/releases/aarch64/alpine-minirootfs-3.23.8-aarch64.tar.gz

# 3) Python 插件 iOS 运行时（如果用了 capacitor-python）
node plugins/capacitor-python/scripts/fetch-python-ios-runtime.mjs

# 4) 重新生成 SPM 插件清单（必须用 sync，不是 copy）
npx cap sync ios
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

### 3.3 `stop()` / `restart()`

- Android：`stop()` 先 `poweroff`，8 秒不退再杀；`restart()` 重启 VM 进程。
- iOS：只杀/重启客户机 shell，boot 状态保留；`stop()` 后可以再次 `start()` 拉新 shell。
- iOS 启动过程中调用 `stop()` 会返回 `BUSY_STARTING`（boot 是不可取消的进程级初始化）。

### 3.4 `write({ data, encoding? })`

往客户机 stdin 写字节。

- `encoding: 'utf8' | 'base64'`（默认 utf8）；
- 大段写入会循环写完（最多等 0.5s），失败返回 `WRITE_PARTIAL`；
- 这就是键盘输入：`write({data:'ls\n'})`、给 `read`/REPL 喂数据。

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
- 超时会先发 Ctrl-C；
- iOS 执行 `sendKey('ctrl+c')`/`break` 会立刻返回 `{code:130, interrupted:true}`；
- 命令输出同时也出现在 `consoleOutput`。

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

### 3.7 `reset({ deleteDisk?, deleteRootfs? })`

- Android：重建 VM/删 `disk.img`；
- iOS：只删文件 + 杀 shell；**已 boot 时 `deleteRootfs:true` 会被拒绝**
  （`RESTART_APP_REQUIRED`），需要重启 App 后再删。

### 3.8 `getInfo()` / `getStatus()`

- `getInfo()`：发行版/引擎/版本、运行时文件存在性、`runtimeExtracted`、`runtimeBundled`、
  `shareMounted`（iOS）、`state`。
- `getStatus()`：`state`、`running`、`shellPid`/`pid`、`startedAt`、`uptimeMs`、`memoryMb`、
  `cpus`、`persistence`、`lastError` 等；iOS 没有 `vmState` 事件，需要轮询。

### 3.9 事件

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

**仍存在（优先级从高到低）**

| 问题 | 影响 | 建议 |
|---|---|---|
| `start()` 准备阶段不可取消，期间 `stop()` 可能 no-op | 用户以为停了，VM 随后启动 | 加 startRequested/cancelRequested 检查点 |
| 每代 start 的 socket/pump/latch/ExecCapture 共享字段 | 旧 waiter 可能误伤新一代 | 按 generation 隔离 |
| exec “2.5s 没 BEGIN 就重发” | 长任务占用控制台时命令可能执行多次 | 幂等锁/空闲探测 |
| `stop()` 的 `poweroff` 可能被前台 exec 读取 | 关不了机、污染 stdin、disk 未 sync | 先 Ctrl-C/独立控制通道 |
| console socket 连不上仍等满 bootTimeout | 失败慢 | 立即 kill + `CONSOLE_UNAVAILABLE` |
| 每个 socket chunk 独立 UTF-8 解码 | 中文/emoji 跨边界变 `�` | 增量 decoder |
| `reset()` 不确认 QEMU 死亡就删文件 | 数据错乱 | 等 STOPPED，否则 `RESET_FAILED` |
| interrupt 判定有竞态 | 中断丢失/误判 | capture 与 flag 同锁 |
| ANSI 过滤按 chunk（Android） | 半截转义漏出 | 有状态 filter（iOS 已有） |
| exec 命令行超过 guest 4KB 行缓冲 | 大脚本只执行半截 | 长度校验/分块 |
| `getInfo/getStatus/getShareDir` 磁盘 I/O 在 bridge 线程 | 轮询阻塞其它插件 | 缓存/异步 |
| stderr pump 退出后 `stderrAvailable` 不更新 | exec 等满 timeout | pump 退出置 false |
| exec 并发 Android 排队、iOS BUSY | 跨平台不一致 | 统一语义 |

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
- **boot 一次性**：已 boot 后不能换/重解 rootfs；`reset({deleteRootfs:true})` 被拒；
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

## 8. 已知限制（跨平台）

| 限制 | 说明 |
|---|---|
| Web 不支持 | `UNSUPPORTED_PLATFORM` |
| Android 只支持 arm64-v8a / API 24+ | 32 位设备不可用 |
| iOS 真机未回归 | 模拟器 26.5 通过 |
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

> iOS 的 Swift/C 代码已经按“文件头 + 维护地图 + 函数注释”整理；改动前先读
> `LinuxPlugin.swift` 顶部注释和两个 C 文件顶部的维护地图。

---

## 11. 许可证

MIT。QEMU（GPLv2）、Alpine（MIT 等）、iSH（GPLv3）等第三方许可证见各上游仓库与
仓库根目录的许可证说明。
