# capacitor-linux · 插件概览

**一句话**：在 Capacitor App 里跑一个真正的 Linux 环境（Alpine + shell + `apk`），
Android 用独立 QEMU 进程，iOS 用进程内 iSH-ARM64，并提供命令执行、交互式终端和共享目录。

## 平台矩阵

| | Android | iOS | Web |
| --- | --- | --- | --- |
| 引擎 | QEMU TCG（独立进程） | iSH-ARM64（App 进程内） | ❌ 不支持 |
| 隔离 | `process`：VM 崩溃不拖垮 App | `none`：iSH 内核级崩溃会带走 App | — |
| rootfs | ram / disk（ext4） | realfs：`Documents/linuxvm/ish-root` | — |
| 共享目录 | 9p → `/mnt/host` | realfs → `/mnt/host` | — |
| 状态 | 真机实测 | 模拟器实测（真机待回归） | — |

最低：Android 7.0（API 24）+ arm64-v8a；iOS 15。

## 核心 API

```ts
import { Linux } from 'capacitor-linux';
import { ansiStrip } from 'capacitor-linux/utils';

const caps = await Linux.getCapabilities();
if (!caps.supported) return console.log(caps.reasons);

// consoleOutput 是**原始**控制序列：直接给 xterm；纯文本自己过滤
// term 是 capacitor-xterm 的终端实例
await Linux.addListener('consoleOutput', (e) => term.write(e.data));
await Linux.start();                         // iOS 首次解包 rootfs
await Linux.write({ data: 'ls\n' });         // 写 PTY stdin
await Linux.sendKey({ key: 'ctrl+c' });      // 特殊键
const r = await Linux.exec({ command: 'uname -a' });
ansiStrip(r.stdout);                         // 需要纯文本时显式过滤
const share = await Linux.getShareDir();     // hostPath <-> /mnt/host
await Linux.setPortForward({ hostPort: 28080, guestPort: 80 }); // 宿主 127.0.0.1:28080 -> guest :80
await Linux.stop();
```

## iOS 特别注意

- iOS 的 boot 是进程级一次性初始化：**已 boot 后不能换/重解 rootfs**，需要重启 App；
- 没有 `vmExited` / `engineLog` 事件；`vmState` 可用，也可以轮询 `getStatus()`；
- `exec` 同时只允许一个，第二个返回 `BUSY`；
- 没有 lib-dynload，`ssl/sqlite3/_struct` 等 C 扩展不可用；
- 左边缘侧滑/backButton 与 Linux 无关，别混淆。

## 构建

```bash
# Android
cd plugins/capacitor-linux && python3 scripts/fetch-linux-runtime.py
# iOS：仓库已提交预编译 ios/CapISH.xcframework + rootfs.tar，直接 sync 即可
npx cap sync ios
# 只有升级 iSH / 改 scripts/vm/*.c / 改补丁时才需要（macOS + Xcode）
# bash plugins/capacitor-linux/scripts/fetch-ish-ios-runtime.sh
```

详细 API、平台差异、Android 稳定性审计、维护地图见 [README.md](README.md)；
iSH 引擎的下载/修改/裁剪/补丁/升级见 [ISH-IOS.md](ISH-IOS.md)。

---

> **验证状态（2026-12-06）**：Android 真机（API 29）+ 模拟器（API 36）通过；iOS 由 GitHub CI
> 在模拟器上真实启动 iSH、执行 Linux 探针（15 项 xterm probe 也包含在内）；iOS 真机仍未回归。
