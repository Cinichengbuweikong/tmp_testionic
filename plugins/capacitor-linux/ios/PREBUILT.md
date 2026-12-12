# 预编译 iOS 引擎产物（提交到仓库）

这些文件是 `ios/CapISH.xcframework` + iSH 头文件 + Alpine rootfs。提交它们是为了
**clone 下来就能直接 `npx cap sync ios` + Xcode 构建**，不再需要 macOS 上重新编译
几十万行 iSH。

## 文件

| 路径 | 大小 | 说明 |
|---|---:|---|
| `ios/CapISH.xcframework/` | ~2.2MB | iSH-ARM64 静态引擎（device arm64 + simulator arm64） |
| `ios/ish-headers/ISHShellExecutor.h` | ~3.8KB | iSH 门面头（源） |
| `ios/Sources/CapISHBridge/include/ISHShellExecutor.h` | ~3.8KB | 桥的 `__has_include` 副本 |
| `ios/Sources/LinuxPlugin/Resources/rootfs.tar` | ~5.5MB | Alpine 3.25.0 aarch64 rootfs（脚本生成，SPM 资源） |
| `ios/CAPISH-LICENSE.md` / `.IOS.md` | — | iSH 的 GPLv3 + 附加条款 |

## 构建来源

| 项 | 值 |
|---|---|
| 上游 | `OpenMinis/ish-arm64`（iSH AArch64 分支） |
| commit | `c5c264da19148512167aa493d7bd4e50aae1b74e` |
| 构建日期 | 2026-12-12（CI `ios-ish` artifact 刷新） |
| Xcode | 16.4（构建日志；旧产物为 2026-12-02） |
| iOS minimum | 15.0 |
| 架构 | `ios-arm64`、`ios-arm64-simulator`（**无 x86_64**） |
| 构建脚本 | `scripts/fetch-ish-ios-runtime.sh` |
| device lib sha256 | `fd08cb098d3c356f68b6c218f9b6941b22d41186e0e9cb0269b02ba368154d24` |
| simulator lib sha256 | `3c7f5665cf0215943dba5d3f138b9050a1ef56a8faae6906aea2cde383666851` |
| rootfs sha256 | `c13537cdf05b6ec5251ce67d7bb41f04e520ad786b0e22d13849007912ea8df8` |

rootfs 不是 raw minirootfs：它由 `scripts/fetch-linux-runtime.py` 从 Alpine
`alpine-minirootfs-3.25.0-aarch64.tar.gz` 生成，包含 `/init`、`/etc/capinux/*` 和 e2fsprogs；
`/etc/resolv.conf` 由插件首次启动时补。

> 2026-12-12：从最新一次 `ios-ish` CI artifact 刷新了 `CapISH.xcframework` 和头文件。
> iSH 源码 commit 仍是 `c5c264d`（上游 HEAD 未变），二进制变化来自重新构建/Xcode 16.4；
> 旧产物备份在构建机 `build/ish-engine-backup-20261212-214200`（不随仓库，git 历史也保留）。
> 本次升级 **没有修改 iSH 的 C 代码**；只更新了 Alpine rootfs 和引擎产物。

## 什么时候需要重建

- 升级 iSH / 换上游 commit；
- 修改 `scripts/vm/*.c` 或 `scripts/patches/*.patch`（它们会编进引擎）；
- 更换 Xcode/SDK 且需要重新链接。

**日常不需要重建**：仓库已带可直接用的 `CapISH.xcframework`，clone 后
`npx cap sync ios` + Xcode 直接构建即可；不要为了"干净"删掉它。

重建步骤（**先备份，不要直接删旧引擎**）：

```bash
cd plugins/capacitor-linux
# 旧引擎先备份；仓库历史里也有
cp -a ios/CapISH.xcframework ios/CapISH.xcframework.bak-$(date +%Y%m%d)
cp ios/ish-headers/ISHShellExecutor.h ios/ish-headers/ISHShellExecutor.h.bak-$(date +%Y%m%d)
rm -rf ios/ish-vendor ios/ish-build
ISH_COMMIT=<new-sha> bash scripts/fetch-ish-ios-runtime.sh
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
