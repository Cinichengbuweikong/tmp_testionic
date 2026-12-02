# 预编译 iOS 引擎产物（提交到仓库）

这些文件是 `ios/CapISH.xcframework` + iSH 头文件 + Alpine rootfs。提交它们是为了
**clone 下来就能直接 `npx cap sync ios` + Xcode 构建**，不再需要 macOS 上重新编译
几十万行 iSH。

## 文件

| 路径 | 大小 | 说明 |
|---|---:|---|
| `ios/CapISH.xcframework/` | ~2.2MB | iSH-ARM64 静态引擎（device arm64 + simulator arm64） |
| `ios/ish-headers/ISHShellExecutor.h` | ~3.6KB | iSH 门面头（源） |
| `ios/Sources/CapISHBridge/include/ISHShellExecutor.h` | ~3.6KB | 桥的 `__has_include` 副本 |
| `ios/Sources/LinuxPlugin/Resources/rootfs.tar` | ~3.8MB | Alpine 3.23.8 aarch64 minirootfs（SPM 资源） |
| `ios/CAPISH-LICENSE.md` / `.IOS.md` | — | iSH 的 GPLv3 + 附加条款 |

## 构建来源

| 项 | 值 |
|---|---|
| 上游 | `OpenMinis/ish-arm64`（iSH AArch64 分支） |
| commit | `c5c264da19148512167aa493d7bd4e50aae1b74e` |
| 构建日期 | 2026-12-02 |
| Xcode | 26.6 |
| iOS minimum | 15.0 |
| 架构 | `ios-arm64`、`ios-arm64-simulator`（**无 x86_64**） |
| 构建脚本 | `scripts/fetch-ish-ios-runtime.sh` |
| device lib sha256 | `0b61d95217f63be0ae4f37d624518d173783d87b71ed047cc1aa76916e99c81f` |
| simulator lib sha256 | `c3e04ec85e86f8dc7ba15b3e53593ca92fd0c0b358b82dc80393225bd969ec43` |
| rootfs sha256 | `3f1bd6811370264cc363bb991ff15ac67621b239ea6e25ff2eb22af3d0641473` |

rootfs 是 Alpine 官方 `alpine-minirootfs-3.23.8-aarch64.tar.gz`，未修改；`/etc/resolv.conf`
由插件首次启动时补。

## 什么时候需要重建

- 升级 iSH / 换上游 commit；
- 修改 `scripts/vm/*.c` 或 `scripts/patches/*.patch`（它们会编进引擎）；
- 升级 Alpine rootfs；
- 更换 Xcode/SDK 且需要重新链接。

重建步骤：

```bash
cd plugins/capacitor-linux
rm -rf ios/ish-vendor ios/ish-build ios/CapISH.xcframework ios/ish-headers
bash scripts/fetch-ish-ios-runtime.sh
# 更新本文件里的 commit/sha/大小
npx cap sync ios
```

`ios/ish-vendor/` 和 `ios/ish-build/` **不入库**（体积大且可重现）；只提交最终
framework、头文件、rootfs 和本说明。

## 许可证

iSH 是 **GPLv3**（附加条款见 `CAPISH-LICENSE.IOS.md`）。把静态库链进 App 会触发
GPL 的分发义务；分发前请让法务确认，并保留本目录的许可证与上游源码获取方式。
QEMU（Android）是 GPLv2；Alpine 是各自许可证。

## 注意

- 仓库里的 framework 是 **静态库**，不是动态 framework；App 链接后会成为二进制一部分；
- 没有 x86_64 模拟器切片，宿主必须 `ARCHS=arm64 EXCLUDED_ARCHS=x86_64`；
- 不要用 `git lfs` 指针替换这些文件；当前仓库按普通二进制提交。
