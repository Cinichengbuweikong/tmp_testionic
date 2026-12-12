# iSH-ARM64：下载、修改、裁剪与接入

本文只讲 **iOS 引擎**。Android 用 QEMU，完全不同的构建链路，见 README「升级 Linux / QEMU」。

## 0. 它是什么

iOS 侧引擎是 **OpenMinis/ish-arm64**：iSH 的 AArch64 客户机分支（Asbestos 线程码解释器），
跑在 App 进程内。它提供：

- 客户机 Linux 内核/文件系统模拟（`mount_root`、`become_first_process`、`do_execve`…）；
- `ISHShellExecutor`（Objective-C 门面，App 可直接调用）；
- 静态库形式的 kernel/fs/emu 代码。

我们**不**使用 iSH 的 App UI、xterm.js 前端或 xcode 工程壳；只把它编成
`ios/CapISH.xcframework`，再通过 `CapISHBridge` 的 C 接口接进 Capacitor 插件。

> ⚠️ iSH 是 **GPLv3**。把静态库链进 App 会触发 GPL 的分发义务；商用/上架前请让法务确认，
> 并保留 iSH 的 LICENSE 与对应源码。本仓库只做技术集成，不提供法律意见。

---

## 0.5 架构与源码地图

```
WebView/JS
  │  Capacitor bridge
  ▼
LinuxPlugin.swift            // 生命周期、rootfs 解包、exec/write/sendKey、share
  │  CapISHBridge.h (C)
  ▼
CapISHBridge.m               // __has_include：有引擎走真实现，没有就编桩
  │
  ├─ capish-boot-ios.c       // 一次性 boot：mount_root(realfs)、/proc、/dev/pts、/mnt/host
  ├─ capish-shell-ios.c      // pty_open_fake + /bin/sh -i；宿主写 stdin、guest 写 stdout
  └─ capish-rootfs-ios.c     // zlib + 最小 tar 解析，把 rootfs.tar 铺到 realfs 根
        │
        ▼
   libcapish.a（由 iSH 的 .a + 上面 3 个 .o + ISHShellExecutor.m 合并）
        │
        ▼
   iSH-ARM64 (kernel/fs/emu/asbestos) —— 客户机 Linux
```

三层职责：

| 层 | 负责 | 不该做 |
|---|---|---|
| `LinuxPlugin.swift` | 参数校验、状态机、JS 回调、PTY 输出过滤、share 路径 | 不能直接调 iSH 内部 C 结构 |
| `CapISHBridge` | 稳定 C ABI、把 iSH 的 ObjC 门面包成普通函数、无引擎时给桩 | 不实现业务逻辑 |
| iSH 静态库 | 客户机内核/文件系统/CPU 模拟、`ISHShellExecutor` | 不感知 Capacitor/App 生命周期 |

### 源码地图（重点文件）

| 路径 | 作用 |
|---|---|
| `ios/ish-vendor/app/ISHShellExecutor.{h,m}` | iSH 对外 ObjC 门面：`executeCommand`、`killProcess`、行回调 |
| `ios/ish-vendor/kernel/` | 客户机内核：task/fs/signal/exit/init |
| `ios/ish-vendor/fs/` | realfs/fakefs、tty、9p、procfs、devpts |
| `ios/ish-vendor/emu/`、`asbestos/` | AArch64 指令解释器/线程码 |
| `ios/ish-vendor/meson.build` | 静态库 target 定义 |
| `scripts/vm/capish-boot-ios.c` | 本插件对 iSH 的 boot 适配（最容易被上游改动影响） |
| `scripts/vm/capish-shell-ios.c` | PTY shell + tty driver + 输入循环 |
| `scripts/vm/capish-rootfs-ios.c` | rootfs.tar 解包器（不依赖系统 tar） |
| `ios/Sources/CapISHBridge/include/CapISHBridge.h` | Swift 看到的 C ABI |
| `ios/Sources/CapISHBridge/CapISHBridge.m` | 有/无引擎两路编译 |
| `Package.swift` | 检测 `ios/CapISH.xcframework`，决定是否加 `binaryTarget` |
| `ios/Sources/LinuxPlugin/Resources/rootfs.tar` | SPM 资源（**已入库**，脚本生成） |
| `scripts/fetch-ish-ios-runtime.sh` | 构建/合并/裁剪/校验 xcframework |

### 运行时生命周期

1. **解包**：Swift 检查 `.rootfs-ok` marker；需要时调用
   `capish_rootfs_install(tar, <Documents>/linuxvm/ish-root)`。
2. **boot**：`capish_boot_sync(rootfs)` → `mount_root(&realfs, root)` →
   `become_first_process()` → 设备节点 → `/proc`、`/dev/pts` → `do_mount(&realfs, share, "/mnt/host")`。
   **init（pid 1）不 exec、不 task_start**，只作为 `become_new_init_child()` 的父任务存在。
3. **shell**：`capish_shell_start()` 用 `pty_open_fake()` 造 `/dev/pts/N`，
   `become_new_init_child()` + `do_execve("/bin/sh", "-i")` + `task_start`。
   guest 写 stdout → tty driver → C 回调 → Swift `ShellSink` → `consoleOutput`。
4. **exec**：Swift 往 PTY 写
   `\x1fB<id>\x1f` + `{ command ; }` + `\x1fE<id>:<code>\x1f`；
   `ShellSink` 从输出里切标记，`ExecCollector` 返回 stdout/code。
5. **stop**：只杀客户机 shell/进程；boot 状态保留。再次 `start()` 走“已 ready”分支，
   只重拉 shell。
6. **reset**：删文件 + 杀 shell；已 boot 时禁止 `deleteRootfs`（需要重启 App）。

### 为什么 init 不 exec

iSH 的 `do_exit` 对 pid 1 会 `halt_system()` → `_exit(0)`，整个 App 会“正常退出”。
早期实现把 `/bin/sh -l` 当 init，stdin 一断就触发；现在 init 永远休眠，真正的交互 shell
是单独的 pid 2+，它退出只影响 shell，不会杀 App。这是 iOS 侧最重要的设计约束之一。

## 1. 环境要求

| 项 | 要求 |
|---|---|
| 系统 | **macOS**（iOS 静态库无法在 Windows/Linux 交叉构建） |
| Xcode | Xcode 16.4（CI 构建实测；16+ 可用） |
| 架构 | Apple Silicon 推荐；**不支持 x86_64 模拟器切片**（见下） |
| 工具 | `git`、`python3`、`brew`（脚本会自动装 lld、meson、ninja） |
| 网络 | 首次 clone + 下载依赖；构建后完全离线 |
| 磁盘/时间 | 源码 + 构建目录约 1–2GB；首次 5–10 分钟 |

x86_64 模拟器不支持的根因：iSH-ARM64 的 gadget 后端只有 aarch64 宿主汇编，
上游没有 `asbestos/guest-arm64/gadgets-x86_64/entry.S`。宿主工程请设
`ARCHS=arm64 EXCLUDED_ARCHS=x86_64`（真机 arm64 不受影响）。

---

## 2. 下载并构建（可选：仓库已带预编译产物）

> **普通 clone 不需要跑这一节。** `ios/CapISH.xcframework`、`ios/ish-headers/` 和
> `ios/Sources/LinuxPlugin/Resources/rootfs.tar` 已提交到仓库；`npx cap sync ios` 后即可构建。
> 只有升级 iSH、修改 `scripts/vm/*.c` / 补丁、或换 rootfs 时才需要重建。产物来源、
> commit、sha256 见 [ios/PREBUILT.md](ios/PREBUILT.md)。

### 2.1 最短命令

> **日常不要跑**：仓库已带可直接用的 `CapISH.xcframework`。只有升级 iSH/改 C 代码才重建；
> 下面脚本会覆盖 `ios/CapISH.xcframework`，**先备份旧引擎，不要直接删**。

```bash
cd plugins/capacitor-linux
cp -a ios/CapISH.xcframework ios/CapISH.xcframework.bak-$(date +%Y%m%d)
bash scripts/fetch-ish-ios-runtime.sh
```

脚本会：

1. clone `OpenMinis/ish-arm64` 到 `ios/ish-vendor/`；
2. 用 venv 装 `meson`/`ninja`，用 Homebrew 的 `lld` 提供 `ld.lld` shim；
3. 分别构建 **iphoneos/arm64** 和 **iphonesimulator/arm64** 两个切片；
4. 把 iSH 的 `.a` + 本插件的 `capish-boot-ios.c`、`capish-shell-ios.c`、
   `capish-rootfs-ios.c`、`ISHShellExecutor.m` 合并成 `libcapish.a`；
5. 生成 `ios/CapISH.xcframework`，并把 `ISHShellExecutor.h` 复制到
   `ios/ish-headers/` 和 `ios/Sources/CapISHBridge/include/`。

### 2.2 可选环境变量

| 变量 | 默认 | 作用 |
|---|---|---|
| `ISH_REPO` | `https://github.com/OpenMinis/ish-arm64.git` | 换 fork/镜像 |
| `ISH_COMMIT` | `HEAD` | 指定 commit/tag（脚本对已有 vendor **不会自动切**，见 4.1） |
| `IOS_MIN` | `15.0` | 最低 iOS 版本（写进 target triple） |

```bash
ISH_COMMIT=<sha> IOS_MIN=15.0 bash scripts/fetch-ish-ios-runtime.sh
```

### 2.3 产物

| 路径 | 说明 |
|---|---|
| `ios/ish-vendor/` | iSH 源码（gitignore，不提交） |
| `ios/ish-build/` | meson 目录、交叉文件、合并后的 `.a`、`build.log` |
| `ios/CapISH.xcframework` | 最终静态库 framework（**已入库**；脚本会覆盖，先备份） |
| `ios/ish-headers/ISHShellExecutor.h` | 头文件副本（**已入库**） |
| `ios/Sources/CapISHBridge/include/ISHShellExecutor.h` | 桥的 `__has_include` 检查用（**已入库**） |
| `ios/Sources/LinuxPlugin/Resources/rootfs.tar` | Alpine 3.25 rootfs（**已入库**，脚本生成） |

### 2.4 校验

```bash
ls -lh ios/CapISH.xcframework
xcrun lipo -archs ios/CapISH.xcframework/ios-arm64/libcapish.a
xcrun lipo -archs ios/CapISH.xcframework/ios-arm64-simulator/libcapish.a
nm -g ios/CapISH.xcframework/ios-arm64/libcapish.a | grep ISHShellExecutor
```

脚本末尾还会打印每个切片的 `.a` 大小、成员数、架构、`ISHShellExecutor` 类符号和
`do_execve/task_start/become_new_init_child` 内核符号数量；这些为 0 就不要接进 App。

---

## 3. 修改 iSH：推荐与不推荐的方式

### 3.1 推荐：插件自己的 C 文件

`scripts/vm/` 下的文件由脚本编译并合并进 `libcapish.a`：

| 文件 | 作用 |
|---|---|
| `capish-boot-ios.c` | 一次性 boot：realfs、/proc、/dev/pts、/mnt/host、init |
| `capish-shell-ios.c` | PTY + 常驻 `/bin/sh -i`、输入/信号、shell pid |
| `capish-rootfs-ios.c` | 解包 `rootfs.tar` 到 realfs 根目录 |

改这些文件不需要动 iSH 源码；重新跑脚本即可。

### 3.2 推荐：`scripts/patches/*.patch`

脚本会按文件名顺序尝试 `git apply` 每个补丁；已应用/不适用的补丁会跳过，因此可重复运行。

新增补丁：

```bash
cd ios/ish-vendor
# 改代码后生成相对仓库根的标准 diff
git diff > ../../scripts/patches/0002-你的修复.patch
```

补丁要求：

- 用 `git diff` 生成（不要包含二进制/构建产物）；
- 能对当前 `ISH_COMMIT` 干净应用；
- 文件名以数字前缀排序（`0001-...`、`0002-...`）。

当前只有一个补丁：`ish-sendfile-tty-einval.patch`，修 busybox `cat` 在 tty 上
`sendfile` 返回 0 导致 Ctrl-D 不退出。

### 3.3 不推荐：直接改 `ios/ish-vendor`

vendor 是 gitignore 的临时树；直接修改只在**当前**构建有效，清理/换机器就丢。
确定要长期保留的改动，请落成 `scripts/patches/*.patch`。

### 3.4 构建参数（脚本里已固定）

- `-Dguest_arch=arm64`、`--buildtype=release`；
- `-target <triple> -isysroot <SDK>`；
- `-O2 -U_FORTIFY_SOURCE -D_FORTIFY_SOURCE=0`（避免 Apple fortify 触发
  `__memccpy_chk` / SIGTRAP）；
- 只构建 `.a` 库目标，不构建 `tools/`、`benchmark/` 等 iOS 上链不过的可执行文件。

不要随意改这些参数；改完先跑通 `capish-boot`/shell，再动优化级别。

---

## 4. 裁剪：现在裁掉了什么

`fetch-ish-ios-runtime.sh` 已经在做“能用且尽量小”的裁剪：

- **不编 iSH 的 App/UI**：没有 xterm.js、TerminalViewController、Storyboard；
- **不编可执行工具**：只 `ninja` 生成 `*.a` 的 target，跳过 fakefsify、benchmark；
- **只保留 `ISHShellExecutor` 门面**，不引入 iSH 的完整 App 生命周期；
- **两个 arm64 切片**（device + simulator），不生成无用的 x86_64 切片；
- 通过 SPM `binaryTarget` 链接，宿主开 `-dead_strip` 后未引用的 iSH 代码会被裁掉；
- 不启用 `-ObjC`（桥直接引用 `ISHShellExecutor` 类，不需要全量加载 ObjC 类）。

可以进一步裁（需要自测）：

1. 修改 meson 选项/源码，去掉不用的文件系统、网络协议、设备驱动；
2. 在宿主 target 加 `-dead_strip` / `-Oz`（注意 iSH 依赖部分符号，先跑通）；
3. rootfs 侧：iOS 的 `rootfs.tar` 只需要 Alpine minirootfs + `/etc/resolv.conf`；
   不要塞 Android 的 e2fsprogs/9p 模块（iOS 用 realfs，不需要磁盘模式）。

> 注意：iSH 的 fakefs 走 sqlite3；即使我们用 realfs，部分代码仍会引用 sqlite3/z/bz2/lzma，
> 所以 `Package.swift` 里保留了这些系统库。删 `fakefs` 要同步改 iSH 源码和链接参数。

---

## 5. 接进 Capacitor App

1. 构建脚本产出 `ios/CapISH.xcframework` 后，重新生成 SPM 清单：

   ```bash
   npx cap sync ios
   ```

   `Package.swift` 的 `linuxTargets()` 会检测 framework 是否存在：
   存在 → 加 `binaryTarget(name: "CapISH")`；不存在 → 只编桥桩，`getCapabilities().supported=false`。

2. 宿主 App 的架构设置：

   ```
   ARCHS=arm64
   ONLY_ACTIVE_ARCH=NO
   EXCLUDED_ARCHS=x86_64
   ```

3. 编译并在模拟器运行：

   ```bash
   xcodebuild -project ios/App/App.xcodeproj -scheme App \
     -destination 'platform=iOS Simulator,name=iPhone 17' \
     ARCHS=arm64 ONLY_ACTIVE_ARCH=NO EXCLUDED_ARCHS=x86_64 \
     -derivedDataPath build/ios CODE_SIGNING_ALLOWED=NO build
   ```

4. 启动后 `Linux.getCapabilities()` 应为 `{supported:true, engine:"ish-arm64"}`；
   `start()` 会解包 rootfs 并 boot。日志在 App 容器的
   `Documents/linuxvm/{swift.log,boot.log}`。

---

## 6. 清理与重建

彻底重建：

```bash
cd plugins/capacitor-linux
rm -rf ios/ish-vendor ios/ish-build ios/CapISH.xcframework ios/ish-headers
rm -f ios/Sources/CapISHBridge/include/ISHShellExecutor.h
bash scripts/fetch-ish-ios-runtime.sh
npx cap sync ios
```

只重编插件 C 文件（不动 iSH 源码）也建议删 `ios/ish-build`，避免旧对象残留。

---

## 7. 常见错误

| 现象 | 原因/处理 |
|---|---|
| `找不到 ld.lld` | `brew install lld`，或把 lld/llvm 的 bin 加进 PATH |
| meson/ninja 装不上 | 删 `ios/ish-build/venv` 重跑；确认 `python3 -m venv` 可用 |
| `-U_FORTIFY_SOURCE` 相关 SIGTRAP | 脚本已固定关 fortify，别手动去掉 |
| 链接报 `_OBJC_CLASS_$_ISHShellExecutor` 找不到 | framework/头文件没接进 target，或 `npx cap sync ios` 没跑 |
| 模拟器构建报 x86_64 符号缺失 | 宿主排除 x86_64；iSH-ARM64 没有 x86_64 切片 |
| 重新构建后行为没变 | vendor/构建目录复用旧树；按第 6 节彻底清理 |
| `ISH_COMMIT` 指定了但代码没变 | 已有 vendor 不会被自动切换，见 4.1/8.2 |
| App 启动即崩 | 看 `base` 的 crash log / `boot.log`；先只 boot 不 exec，确认 `capish_start_state()==2` |

---

## 8. 升级 iSH

### 8.1 选新版本

```bash
git ls-remote https://github.com/OpenMinis/ish-arm64.git HEAD
# 或看上游 release/commit
```

### 8.2 切换并重建

```bash
cd plugins/capacitor-linux
rm -rf ios/ish-vendor ios/ish-build ios/CapISH.xcframework
ISH_COMMIT=<new-sha> bash scripts/fetch-ish-ios-runtime.sh
npx cap sync ios
```

务必删 vendor：脚本对已存在的 `ios/ish-vendor` 只复用、不 checkout 新 commit。

### 8.3 回归

1. `xcodebuild` 通过；
2. 模拟器启动 App，`getCapabilities().supported == true`；
3. `start()`、`exec('uname -a')`、`write`/`sendKey`、`/mnt/host` 双向；
4. 全量 iOS autotest `ok:true`；
5. 若 iSH 升级涉及 ABI/头文件变化，检查 `scripts/vm/capish-*.c` 是否还能编译。

### 8.4 许可证

iSH 升级可能改变 GPL 义务/第三方声明；同步更新仓库的许可证说明。

---

## 9. 构建阶段逐段拆解

这一节解释 `scripts/fetch-ish-ios-runtime.sh` 内部到底做了什么，方便修改/排错时定位。

### 9.1 阶段 0：环境检查

脚本先检查 `uname`、`xcodebuild`、`git`、`xcrun`、`python3`。任何一项缺失会直接
`die`，不会留下半成品。构建日志从这一刻开始写入 `ios/ish-build/build.log`。

### 9.2 阶段 1：工具链

- `find_ldlld`：依次找 Homebrew 的 `lld`/`llvm`、`/opt/homebrew/opt/lld` 等；
  找不到就 `brew install lld`。
- 在 `ios/ish-build/lld-shim/` 建 `ld.lld`（以及可能的 `ld64.lld`）软链，把这个目录
  放到 `PATH` 最前。为什么需要：iSH 的 vdso/arm64 目标用
  `clang -target aarch64-linux-gnu -fuse-ld=lld` 编**客户机 ELF**，Xcode 自带 clang
  会从 PATH 找 `ld.lld`。
- `ensure_build_tools`：如果 `meson`/`ninja` 不在 PATH，就在
  `ios/ish-build/venv` 建 venv 并 `pip install meson ninja`。脚本不污染系统 Python。

### 9.3 阶段 2：源码 + 补丁

```bash
# 只有 ios/ish-vendor/meson.build 不存在时才 clone
git clone --depth 1 "$ISH_REPO" ios/ish-vendor
# 若 ISH_COMMIT != HEAD 且是本次新 clone：
git -C ios/ish-vendor fetch --depth 1 origin "$ISH_COMMIT"
git -C ios/ish-vendor checkout -q FETCH_HEAD
```

然后按文件名顺序遍历 `scripts/patches/*.patch`：

- `git apply --check` 成功 → `git apply`；
- 失败 → 视为“已应用/不适用”，跳过。

这意味着：**已有 vendor 不会自动切 commit**；要换版本必须先删 vendor（见 8.2）。

### 9.4 阶段 3：交叉编译文件

每个切片生成 `ios/ish-build/cross-<sdk>-<arch>.txt`，核心内容：

```ini
[binaries]
c = 'clang'
ar = 'ar'

[host_machine]
system = 'darwin'
cpu_family = 'aarch64'
cpu = 'aarch64'
endian = 'little'

[built-in options]
c_args = ['-target', 'arm64-apple-ios15.0-simulator',
          '-isysroot', '<iPhoneSimulator.sdk>',
          '-O2', '-U_FORTIFY_SOURCE', '-D_FORTIFY_SOURCE=0']
c_link_args = ['-target', ...]

[properties]
needs_exe_wrapper = true
```

关键点：

- `-target` 决定产出的是 iOS 模拟器/真机 Mach-O，不是 macOS；
- `-isysroot` 指向对应 SDK；
- `-U_FORTIFY_SOURCE` + `-D_FORTIFY_SOURCE=0` 是**必须**的：iSH 的 `do_uname()` 在
  Apple fortify 下会走 `__memccpy_chk` → `__chk_fail_overflow`，实测 SIGTRAP；
- `needs_exe_wrapper` 让 meson 知道不能直接跑目标架构的测试程序。

### 9.5 阶段 4：meson + ninja

```bash
meson setup ios/ish-build/meson-<sdk>-<arch> ios/ish-vendor \
  --cross-file <cross> -Dguest_arch=arm64 --buildtype=release
```

然后**不直接 `ninja` 整个项目**，而是从 `build.ninja` 里提取所有 `.a` 目标：

```bash
grep -oE '^build [^:]+\.a:' build.ninja | sed 's/^build //; s/:$//' | ...
ninja -C <build_dir> <那些 .a 目标>
```

原因：OpenMinis 仓库里还有 `tools/fakefsify`、`benchmark/*` 等可执行目标，它们在 iOS 上
链接会失败，而我们只需要静态库。ninja 完成后 `find <build_dir> -name '*.a'` 收集所有库。

### 9.6 阶段 5：编译本插件对象

每个切片额外编译 4 个对象，然后和 iSH 的 `.a` 合并：

| 对象 | 编译命令要点 | 作用 |
|---|---|---|
| `ISHShellExecutor-<sdk>-<arch>.o` | `-fobjc-arc -fblocks -DGUEST_ARM64=1` | iSH 的 ObjC 门面 |
| `capish-boot-<sdk>-<arch>.o` | `-std=gnu11 -DGUEST_ARM64=1 -I vendor -I vendor/app` | boot 适配 |
| `capish-rootfs-<sdk>-<arch>.o` | `-std=gnu11` | tar 解包 |
| `capish-shell-<sdk>-<arch>.o` | `-std=gnu11 -DGUEST_ARM64=1` | PTY shell |

`capish-boot-ios.c` / `capish-shell-ios.c` 必须 include iSH 内部头文件
（`kernel/init.h`、`fs/tty.h` 等），所以它们**不能**放进 SPM target，只能在这里编。

### 9.7 阶段 6：合并静态库

```bash
xcrun --sdk <sdk> libtool -static -o libcapish-<sdk>-<arch>.a \
  <所有 iSH .a> <4 个插件 .o>
```

注意：`libtool -static` 是把成员合并进一个 archive，**不是** `lipo`。每个切片单独合并。
最终 xcframework 里每个 slice 各有一个 `libcapish.a`。

### 9.8 阶段 7：组装 xcframework

```bash
xcrun xcodebuild -create-xcframework \
  -library .../ios-arm64/libcapish.a -headers .../Headers \
  -library .../iossim/libcapish.a  -headers .../Headers \
  -output ios/CapISH.xcframework
```

只有两个切片：

- `ios-arm64`：真机；
- `ios-arm64-simulator`：模拟器 arm64。

**没有 x86_64 切片**；`lipo -archs` 只有 `arm64`。宿主必须
`EXCLUDED_ARCHS=x86_64`，否则 Intel 模拟器/通用模拟器构建会报缺少 x86_64 符号。

### 9.9 阶段 8：校验

脚本对每个切片执行：

```bash
nm -g lib.a | grep OBJC_CLASS_\$_ISHShellExecutor
nm -g lib.a | grep -E ' T _(do_execve|task_start|become_new_init_child)'
lipo -archs lib.a
```

输出示例（数值随版本变化）：

```
校验 [device]: 12345678 bytes, 123 members, archs=arm64, 类=1, 内核符号=3
```

必须满足：`类>=1`、`内核符号>=3`、`archs` 含 `arm64`。缺任何一个，App 会在
`capish_available()` 或 `start()` 处失败。

### 9.10 阶段 9：接入

脚本最后把 `ISHShellExecutor.h` 复制到：

- `ios/ish-headers/`（备份）；
- `ios/Sources/CapISHBridge/include/`（`__has_include` 用）。

`npx cap sync ios` 后，`Package.swift` 的 `linuxTargets()` 检测
`ios/CapISH.xcframework` 是否存在，决定是否加 `binaryTarget`。没有 framework 时
`CapISHBridge.m` 编桩，插件仍可编译，`supported:false`。

---

## 10. 补丁实战（以 sendfile 为例）

### 10.1 现有补丁解决什么

`scripts/patches/ish-sendfile-tty-einval.patch`：

- 在 `fs/tty.c` 增加 `fd_is_tty()`；
- 在 `kernel/fs.c` 的 `sys_sendfile64` 里，如果 `in_fd` 是 tty，返回 `EINVAL`
  （Linux 行为）；
- 修 busybox `cat` 从 tty 读时用 sendfile 循环、把 Ctrl-D EOF 吞掉、永远不退出的问题。

### 10.2 新增一个补丁的完整流程

```bash
cd plugins/capacitor-linux/ios/ish-vendor

# 1) 确认干净（不要在脏树上生成 patch）
git status --short

# 2) 改代码（示例：在 fs/tty.c 里加一行日志）
$EDITOR fs/tty.c

# 3) 生成相对仓库根的标准 diff
git diff > ../../scripts/patches/0002-tty-debug-log.patch

# 4) 检查 patch 内容
cat ../../scripts/patches/0002-tty-debug-log.patch

# 5) 回滚 vendor 的临时改动，让脚本用 patch 重新应用
git checkout -- .
```

重新构建：

```bash
cd plugins/capacitor-linux
rm -rf ios/ish-build ios/CapISH.xcframework
bash scripts/fetch-ish-ios-runtime.sh
```

如果补丁 apply 失败，会打印“补丁已应用或不可用（跳过）”；此时要看补丁是否基于旧源码。
上游改动后，正确做法是重新生成补丁，不要修改 `git apply --check` 的跳过逻辑。

### 10.3 补丁命名/顺序

- 以 `0001-`、`0002-` 排序；
- 一个补丁只做一件事，便于上游升级时单独取舍；
- 不要包含构建产物/二进制；
- 如果补丁之间有依赖，按依赖顺序编号。

### 10.4 什么时候不该打补丁

- 只是改插件行为：改 `scripts/vm/*.c` 或 Swift，不要动 iSH；
- 需要上游新功能：升级 iSH commit，而不是在 vendor 里长期分叉；
- 补丁只对某个 iSH 版本有效：在补丁说明里写清 `ISH_COMMIT` 范围。

---

## 11. 日志、符号与调试

### 11.1 构建日志

| 文件 | 内容 |
|---|---|
| `ios/ish-build/build.log` | meson/ninja/clang/libtool 的完整输出；脚本失败时会 tail 30 行 |
| `ios/ish-build/meson-<sdk>-<arch>/` | 每个切片的 meson 对象/库 |
| `ios/ish-build/syms-<tag>.txt` | `nm -g` 的符号表（校验用） |

构建失败时先看：

```bash
grep -nE 'error:|FAILED|Undefined symbols|ld: ' ios/ish-build/build.log | head -30
```

### 11.2 App 运行日志

App 容器（模拟器）：

```
<data container>/Documents/linuxvm/swift.log   # Swift 侧状态机
<data container>/Documents/linuxvm/boot.log    # C 侧 boot/shell/崩溃堆栈
```

取容器路径：

```bash
xcrun simctl get_app_container booted com.myapp.testionic data
```

用 `simctl launch --console-pty` 还能看到 stdout/stderr（Capacitor 的 `console.log`
也会被转发）。

### 11.3 关键状态

| 函数 | 期望 |
|---|---|
| `capish_available()` | 1（framework 已链接） |
| `capish_start_state()` | 0 idle / 1 booting / 2 ready / 3 failed |
| `capish_shell_pid()` | >0（shell 活着） |
| `capish_share_mounted()` | 1（`/mnt/host` 挂载成功） |
| `capish_rootfs_extracted()` | 1（解包成功） |

Swift 的 `getStatus()` 会把这些映射成 `state/running/shellPid` 等字段。

### 11.4 崩溃

`capish_install_crash_handlers()` 会接管 SIGSEGV/SIGBUS/SIGABRT/SIGILL/SIGTRAP，
把回溯写进 `boot.log`。如果 App 直接消失且没有日志：

1. 看 `~/Library/Logs/DiagnosticReports/*.ips`；
2. 用 `simctl launch --console-pty` 看 stderr；
3. 把问题缩小到“只 boot、不 shell、不 exec”，逐步加回；
4. 重点怀疑：init exec、tty cleanup 悬空、realfs 路径不存在、fortify、x86_64 切片。

### 11.5 单独验证库

```bash
lipo -info ios/CapISH.xcframework/ios-arm64/libcapish.a
nm -gU ios/CapISH.xcframework/ios-arm64/libcapish.a | grep ISHShellExecutor
otool -L ios/CapISH.xcframework/ios-arm64/libcapish.a 2>/dev/null | head
```

`otool -L` 对静态库可能没有意义；链接后的 App 用：

```bash
otool -L build/ios/Build/Products/Debug-iphonesimulator/App.app/App | grep -E 'sqlite|bz2|lzma|z'
```

---

## 12. AI / 后来人接手检查清单

### 改之前

- [ ] 先读本文件 + `LinuxPlugin.swift` 顶部注释 + 两个 C 文件顶部维护地图；
- [ ] 明确要改的是 **插件层**、**bridge** 还是 **iSH 内核**；
- [ ] iSH 改动是否能用 `scripts/patches/*.patch` 表达；
- [ ] 是否影响 boot 一次性约束（不能重复 mount_root）。

### 改之后

- [ ] `bash scripts/fetch-ish-ios-runtime.sh` 成功，校验输出 `类>=1, 内核符号>=3`；
- [ ] `npx cap sync ios`；
- [ ] `xcodebuild` 通过（ARCHS=arm64, EXCLUDED_ARCHS=x86_64）；
- [ ] 模拟器：`getCapabilities`、`start`、`exec`、`write/sendKey`、`/mnt/host`；
- [ ] 全量 autotest `ok:true`；
- [ ] 更新本文件/README 的版本、命令、限制；
- [ ] 新增补丁写清适用 commit。

### 不能破坏的不变量

1. **boot 只做一次**：`mount_root`/`become_first_process` 不能在同一进程重复；
2. **init 不 exec**：否则 `halt_system()` 会 `_exit(0)` 带走 App；
3. **不能在主线程阻塞** boot/exec；
4. **exec 的标记协议**必须成对：`\x1fB<id>\x1f` … `\x1fE<id>:<code>\x1f`；
5. **共享目录**必须在 boot 时挂载（已 boot 后不再重挂）；
6. **iSH 是 GPLv3**，分发前处理许可证。

---

## 13. 术语表

| 术语 | 含义 |
|---|---|
| realfs | iSH 的文件系统后端：客户机路径直接映射宿主目录 |
| fakefs | iSH 另一后端：用 sqlite3 存 inode，需要 meta.db；本插件不用 |
| guest | 客户机（Alpine/Linux），不是宿主 iOS |
| slice | xcframework 里的一个架构/SDK 组合 |
| pty | 伪终端；`pty_open_fake` 在没有 devpts 节点时造一个 |
| `ISHShellExecutor` | iSH 提供的 ObjC 门面，执行单条命令/杀进程 |
| boot state | 0 idle / 1 booting / 2 ready / 3 failed |
| `CAPISH_SHARE` | Swift 在 boot 前设置的环境变量，指向 `<Documents>/linuxvm/share` |
| 9p | Android 的共享目录方案；iOS 用 realfs 挂载，不是 9p |

---

## 14. 版本与许可

- iSH 上游：`OpenMinis/ish-arm64`（iSH 的 AArch64 分支）；
- 当前本地 vendor 实测 commit：`c5c264d`（默认 `ISH_COMMIT=HEAD`，不是硬锁定）；
- 构建标记：`capish_engine_build_id()` 返回 `boot-sync-v2`，启动日志会打印；
- 许可证：iSH **GPLv3**；QEMU GPLv2；Alpine 各自许可证。详见 README 第 11/12 节。
