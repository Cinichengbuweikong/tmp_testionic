#!/usr/bin/env bash
#
# 把 **OpenMinis/ish-arm64**（iSH 的 AArch64 guest 分支，OpenMinis 生产在用）构建成能链进 iOS App 的
# `CapISH.xcframework`（静态库 + 头文件）。
#
# 只能在 macOS 上跑（需要 Xcode / meson / ninja）。非 macOS 直接退出。
#
# 为什么用 meson：iSH 的 emulator 主体（kernel/fs/emu/asbestos）是 meson 构建的
# （meson.build，default_library=static，产出 libish.a / libish_emu.a /
# libfakefs.a）。xcodeproj 里的 libish 之类 target 是 0 源文件的壳，真正的编译由
# app/xcode-meson.sh + app/xcode-ninja.sh 在 Build Phase 里跑，所以这里复刻那条路。
#
# 切片（xcframework 必须覆盖 App 会构建的所有架构）：
#   ios-arm64      iphoneos/arm64
#   iossim-arm64   iphonesimulator/arm64      ┐ lipo 成同一个 iossim 库
#   iossim-x86_64  iphonesimulator/x86_64     ┘
# 少了 x86_64 那片，在 Intel Mac / generic simulator 构建时链接会报
# "_OBJC_CLASS_$_ISHShellExecutor, referenced from ... symbol(s) not found for architecture x86_64"。
#
# 产物（都 git-ignore）：
#   ios/ish-vendor/         iSH-ARM64 源码
#   ios/ish-build/          meson 构建目录 + 合并后的 .a + build.log
#   ios/CapISH.xcframework  最终 framework
#   ios/ish-headers/        ISHShellExecutor.h
#   ios/Sources/CapISHBridge/include/ISHShellExecutor.h（桥靠 __has_include 判断引擎）
#
# 用法：
#   bash scripts/fetch-ish-ios-runtime.sh
#   ISH_COMMIT=<sha> bash scripts/fetch-ish-ios-runtime.sh

set -euo pipefail

ISH_REPO="${ISH_REPO:-https://github.com/OpenMinis/ish-arm64.git}"
ISH_COMMIT="${ISH_COMMIT:-HEAD}"
IOS_MIN="${IOS_MIN:-15.0}"

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PLUGIN_DIR="$(cd "$HERE/.." && pwd)"
VENDOR="$PLUGIN_DIR/ios/ish-vendor"
BUILD="$PLUGIN_DIR/ios/ish-build"
HEADERS="$PLUGIN_DIR/ios/ish-headers"
OUT="$PLUGIN_DIR/ios/CapISH.xcframework"
LOG="$BUILD/build.log"

mkdir -p "$BUILD"
: > "$LOG"

log() { printf '[ish] %s\n' "$*"; }
die() { printf '[ish] ERROR: %s\n' "$*" >&2; echo "::error::[ish] $*" >&2; exit 1; }

on_err() {
  local rc=$1 line=$2 cmd=$3
  echo "::error::[ish] 失败 rc=$rc @ line $line: $cmd" >&2
  tail -n 30 "$LOG" >&2 || true
}
trap 'on_err "$?" "$LINENO" "$BASH_COMMAND"' ERR

# 把日志里的错误行抛成 annotation：公开 API（check-runs/<jobId>/annotations）就能看到，
# 不需要 token 下载 job 日志。GitHub 每个 step 最多保留 10 条左右，所以只挑关键的。
dump_log_annotations() {
  local label="$1" n=0 line
  {
    grep -E 'ERROR:|error:|fatal error|FAILED|Traceback|not found|^ld: |Undefined symbols|referenced from|duplicate symbol' "$LOG" 2>/dev/null | head -n 10
    tail -n 6 "$LOG" 2>/dev/null
  } | while IFS= read -r line; do
    [ -n "$line" ] || continue
    echo "::error::[${label}] ${line}" >&2
  done
  n=$(grep -cE 'ERROR:|error:|fatal error|FAILED' "$LOG" 2>/dev/null || true)
  log "日志里像错误的行：${n:-0}；完整日志见 artifact / 本机 ${LOG}"
}

if [[ "$(uname -s)" != "Darwin" ]]; then
  die "只能在 macOS 上运行（当前 $(uname -s)）；iOS 静态库没有跨平台构建的办法"
fi
command -v xcodebuild >/dev/null 2>&1 || die "找不到 xcodebuild"
command -v git >/dev/null 2>&1 || die "找不到 git"
command -v xcrun >/dev/null 2>&1 || die "找不到 xcrun"
command -v python3 >/dev/null 2>&1 || die "找不到 python3（装 meson 用）"

log "xcodebuild: $(xcodebuild -version 2>/dev/null | head -n 1)"

# meson + ninja。macOS runner 的 Homebrew python 是 PEP 668（externally-managed），
# `pip install --user` 会被拒绝，所以统一装进一个 venv 再把它的 bin 放到 PATH 前面。

# iSH 的 vdso/arm64 目标要用 `clang -target aarch64-linux-gnu -fuse-ld=lld` 编一个
# **客户机 ELF**（不是 iOS 的 mach-o），所以必须有 lld。Xcode 自带 clang 找的是 PATH 里的
# `ld.lld`；用 Homebrew 的 lld 提供一个 shim，不动 PATH 里的 clang 本身。
find_ldlld() {
  local prefix
  for prefix in "$(brew --prefix lld 2>/dev/null || true)" \
                "$(brew --prefix llvm 2>/dev/null || true)" \
                "/opt/homebrew/opt/lld" "/usr/local/opt/lld" \
                "/opt/homebrew/opt/llvm" "/usr/local/opt/llvm"; do
    if [[ -n "$prefix" && -x "$prefix/bin/ld.lld" ]]; then
      printf '%s' "$prefix/bin/ld.lld"
      return 0
    fi
  done
  command -v ld.lld 2>/dev/null || true
}

ensure_lld() {
  local lld
  lld="$(find_ldlld)"
  if [[ -z "$lld" ]]; then
    command -v brew >/dev/null 2>&1 || die "没有 brew，装不了 lld（vdso 目标需要它）"
    log "安装 lld（Homebrew formula: lld）"
    HOMEBREW_NO_AUTO_UPDATE=1 HOMEBREW_NO_INSTALL_CLEANUP=1 \
      brew install lld >>"$LOG" 2>&1 || log "brew install lld 失败，继续找其它来源"
    lld="$(find_ldlld)"
  fi
  [[ -n "$lld" ]] || die "找不到 ld.lld（vdso/arm64 目标必须要它）"
  mkdir -p "$BUILD/lld-shim"
  ln -sf "$lld" "$BUILD/lld-shim/ld.lld"
  local lld64
  lld64="$(dirname "$lld")/ld64.lld"
  if [[ -x "$lld64" ]]; then
    ln -sf "$lld64" "$BUILD/lld-shim/ld64.lld"
  fi
  export PATH="$BUILD/lld-shim:$PATH"
  log "lld shim: $BUILD/lld-shim/ld.lld -> $lld"
}
ensure_lld

ensure_build_tools() {
  local venv="$BUILD/venv"
  local missing=0 t
  for t in meson ninja; do
    command -v "$t" >/dev/null 2>&1 || missing=1
  done
  if [ "$missing" -eq 0 ]; then
    log "meson: $(meson --version 2>&1 | head -n 1) / ninja: $(ninja --version 2>&1 | head -n 1)"
    return 0
  fi
  log "安装 meson + ninja（venv: ${venv}）"
  if [ ! -x "$venv/bin/python3" ]; then
    python3 -m venv "$venv" >>"$LOG" 2>&1 || { tail -n 8 "$LOG" >&2; die "创建 venv 失败（${LOG}）"; }
  fi
  "$venv/bin/python3" -m pip install --quiet --disable-pip-version-check \
    --upgrade pip meson ninja >>"$LOG" 2>&1 || {
    tail -n 12 "$LOG" >&2
    die "venv 里装不上 meson/ninja（${LOG}）"
  }
  export PATH="$venv/bin:$PATH"
  command -v meson >/dev/null 2>&1 || die "装完还是找不到 meson（PATH=${PATH}）"
  command -v ninja >/dev/null 2>&1 || die "装完还是找不到 ninja（PATH=${PATH}）"
  log "meson: $(meson --version 2>&1 | head -n 1) / ninja: $(ninja --version 2>&1 | head -n 1)"
}
ensure_build_tools

if [[ ! -f "$VENDOR/meson.build" ]]; then
  log "clone $ISH_REPO @ ${ISH_COMMIT}（OpenMinis/ish-arm64：仓库根就是 guest 树）"
  rm -rf "$VENDOR"
  mkdir -p "$VENDOR"
  git clone --depth 1 "$ISH_REPO" "$VENDOR" >>"$LOG" 2>&1 \
    || die "git clone 失败（${LOG}）"
  if [[ "$ISH_COMMIT" != "HEAD" ]]; then
    git -C "$VENDOR" fetch --depth 1 origin "$ISH_COMMIT" >>"$LOG" 2>&1 || die "fetch $ISH_COMMIT 失败"
    git -C "$VENDOR" checkout -q FETCH_HEAD >>"$LOG" 2>&1 || die "checkout $ISH_COMMIT 失败"
  fi
else
  # 复用已有源码时必须校验版本：否则 `ISH_COMMIT=<new>` 会静默地继续构建旧引擎
  # （以前只在 README 里提醒"记得 rm -rf ios/ish-vendor"，很容易忘）。
  if [[ "$ISH_COMMIT" != "HEAD" ]]; then
    have="$(git -C "$VENDOR" rev-parse HEAD 2>/dev/null || true)"
    if [[ -z "$have" ]]; then
      log "⚠️ 已有源码不是 git 仓库，无法校验 ISH_COMMIT（继续使用现有源码）"
    elif [[ "$have" == "$ISH_COMMIT"* || "$ISH_COMMIT" == "$have"* ]]; then
      log "复用已有源码 $VENDOR @ ${have:0:12}"
    else
      die "已有源码停在 ${have:0:12}，但 ISH_COMMIT=${ISH_COMMIT}；脚本不会自动切版本。请 rm -rf \"$VENDOR\" 后重跑"
    fi
  else
    log "复用已有源码 $VENDOR（ISH_COMMIT=HEAD，按现有源码构建）"
  fi
fi

ISH_SRC="$VENDOR"
[[ -f "$ISH_SRC/meson.build" ]] || die "源码里没有 meson.build"
[[ -f "$ISH_SRC/app/ISHShellExecutor.h" ]] || die "源码里没有 app/ISHShellExecutor.h"

# ---- 本地补丁（vendored iSH 的 bug 修复）----
# 目前只有一条：sendfile 对 tty 返回 EINVAL（Linux 行为），修 busybox cat 的 Ctrl-D EOF。
PATCH_DIR="$HERE/patches"
if [ -d "$PATCH_DIR" ]; then
  for p in "$PATCH_DIR"/*.patch; do
    [ -f "$p" ] || continue
    if git -C "$VENDOR" apply --check "$p" >>"$LOG" 2>&1; then
      git -C "$VENDOR" apply "$p" >>"$LOG" 2>&1 || die "apply 补丁失败：$(basename "$p")"
      log "已应用补丁：$(basename "$p")"
    else
      log "补丁已应用或不可用（跳过）：$(basename "$p")"
    fi
  done
fi

mkdir -p "$HEADERS"
cp "$ISH_SRC/app/ISHShellExecutor.h" "$HEADERS/" || die "复制 ISHShellExecutor.h 失败"
BRIDGE_INCLUDE="$PLUGIN_DIR/ios/Sources/CapISHBridge/include"
mkdir -p "$BRIDGE_INCLUDE"
cp "$HEADERS/ISHShellExecutor.h" "$BRIDGE_INCLUDE/" || die "复制头到 CapISHBridge/include 失败"

# build_slice <sdk> <arch> <triple> -> 打印合并后的 .a 路径
build_slice() {
  local sdk="$1" arch="$2" triple="$3"
  local sdkpath build_dir cross merged exec_obj libs=() a
  local cpu_family="$arch"
  [ "$arch" = "arm64" ] && cpu_family="aarch64"

  sdkpath="$(xcrun --sdk "$sdk" --show-sdk-path)" || die "找不到 $sdk SDK"
  build_dir="$BUILD/meson-$sdk-$arch"
  cross="$BUILD/cross-$sdk-$arch.txt"

  {
    echo '[binaries]'
    echo "c = 'clang'"
    echo "ar = 'ar'"
    echo ''
    echo '[host_machine]'
    echo "system = 'darwin'"
    echo "cpu_family = '${cpu_family}'"
    echo "cpu = '${cpu_family}'"
    echo "endian = 'little'"
    echo ''
    echo '[built-in options]'
    # -U_FORTIFY_SOURCE：iSH 的 do_uname() 等代码在 Apple 的 fortify 下会触发
    # __memccpy_chk -> __chk_fail_overflow（实测 SIGTRAP，栈在 sys_uname 里），
    # 这是 vendored 代码 + -O3 + _FORTIFY_SOURCE 的经典问题，关掉即可。
    echo "c_args = ['-target', '$triple', '-isysroot', '$sdkpath', '-O2', '-U_FORTIFY_SOURCE', '-D_FORTIFY_SOURCE=0']"
    echo "c_link_args = ['-target', '$triple', '-isysroot', '$sdkpath']"
    echo ''
    echo '[properties]'
    echo 'needs_exe_wrapper = true'
  } > "$cross"

  rm -rf "$build_dir"
  log "meson setup [$sdk/$arch]"
  (
    unset SDKROOT IPHONEOS_DEPLOYMENT_TARGET
    export CC_FOR_BUILD="clang"
    meson setup "$build_dir" "$ISH_SRC" \
      --cross-file "$cross" \
      -Dguest_arch=arm64 \
      --buildtype=release
  ) >>"$LOG" 2>&1 || { dump_log_annotations "meson-setup"; die "meson setup 失败 [$sdk/$arch]（${LOG}）"; }


  log "ninja [$sdk/$arch]"
  # 只构建我们需要的静态库，不构建 OpenMinis 仓库里的可执行文件目标
  # （tools/fakefsify、benchmark/* 等在 iOS 上链接会失败，我们并不需要它们）。
  lib_targets=()
  while IFS= read -r t; do
    lib_targets+=("$t")
  done < <(grep -oE '^build [^:]+\.a:' "$build_dir/build.ninja" 2>/dev/null | sed 's/^build //; s/:$//' | tr ' ' '\n' | grep '\.a$' | sort -u)
  if [[ ${#lib_targets[@]} -gt 0 ]]; then
    log "ninja 目标（只用库）: ${lib_targets[*]}"
    ninja -C "$build_dir" "${lib_targets[@]}" >>"$LOG" 2>&1 || {
      dump_log_annotations "ninja"
      die "ninja 失败 [$sdk/$arch]（${LOG}）"
    }
  else
    ninja -C "$build_dir" >>"$LOG" 2>&1 || {
      dump_log_annotations "ninja"
      die "ninja 失败 [$sdk/$arch]（${LOG}）"
    }
  fi

  while IFS= read -r a; do
    libs+=("$a")
  done < <(find "$build_dir" -name '*.a' -type f | sort)
  [[ ${#libs[@]} -gt 0 ]] || die "ninja 成功但没有 .a 产物 [$sdk/$arch]"
  log "静态库 [$sdk/$arch]: ${#libs[@]} 个"

  exec_obj="$BUILD/ISHShellExecutor-$sdk-$arch.o"
  log "编译 ISHShellExecutor.m [$sdk/$arch]"
  xcrun --sdk "$sdk" clang \
    -target "$triple" -isysroot "$sdkpath" \
    -fobjc-arc -fblocks -O2 -DGUEST_ARM64=1 -U_FORTIFY_SOURCE -D_FORTIFY_SOURCE=0 \
    -I"$ISH_SRC" -I"$ISH_SRC/app" -I"$ISH_SRC/deps/libarchive/libarchive" \
    -c "$ISH_SRC/app/ISHShellExecutor.m" -o "$exec_obj" >>"$LOG" 2>&1 \
    || { tail -n 30 "$LOG" >&2; die "ISHShellExecutor.m 编译失败 [$sdk/$arch]"; }

  merged="$BUILD/libcapish-$sdk-$arch.a"
  rm -f "$merged"

  # 客户机内核的 boot 序列（照 iSH 的 xX_main_Xx 搬过来、去掉 exit()）。
  # 它要 include iSH 的内部头文件，所以只能在这里编，不能放进 SPM target。
  boot_obj="$BUILD/capish-boot-$sdk-$arch.o"
  log "编译 capish-boot-ios.c [$sdk/$arch]"
  xcrun --sdk "$sdk" clang \
    -target "$triple" -isysroot "$sdkpath" \
    -std=gnu11 -O2 -DGUEST_ARM64=1 -U_FORTIFY_SOURCE -D_FORTIFY_SOURCE=0 \
    -I"$ISH_SRC" -I"$ISH_SRC/app" -I"$ISH_SRC/deps/libarchive/libarchive" \
    -c "$HERE/vm/capish-boot-ios.c" -o "$boot_obj" >>"$LOG" 2>&1 \
    || { grep -m 6 -E 'error:' "$LOG" | while IFS= read -r line; do echo "::error::[ish] $line" >&2; done; die "capish-boot-ios.c 编译失败 [$sdk/$arch]"; }

  # rootfs 解包（zlib + 最小 tar 解析器）：把离线 rootfs.tar 铺到 iSH 的 fakefs 根目录
  rootfs_obj="$BUILD/capish-rootfs-$sdk-$arch.o"
  log "编译 capish-rootfs-ios.c [$sdk/$arch]"
  xcrun --sdk "$sdk" clang \
    -target "$triple" -isysroot "$sdkpath" \
    -std=gnu11 -O2 \
    -c "$HERE/vm/capish-rootfs-ios.c" -o "$rootfs_obj" >>"$LOG" 2>&1 \
    || { grep -m 6 -E 'error:' "$LOG" | while IFS= read -r line; do echo "::error::[ish] $line" >&2; done; die "capish-rootfs-ios.c 编译失败 [$sdk/$arch]"; }

  # 常驻交互 shell（pipes + 读线程）：让 write()/sendKey()/exec 都能用
  shell_obj="$BUILD/capish-shell-$sdk-$arch.o"
  log "编译 capish-shell-ios.c [$sdk/$arch]"
  xcrun --sdk "$sdk" clang \
    -target "$triple" -isysroot "$sdkpath" \
    -std=gnu11 -O2 -DGUEST_ARM64=1 -U_FORTIFY_SOURCE -D_FORTIFY_SOURCE=0 \
    -I"$ISH_SRC" -I"$ISH_SRC/app" \
    -c "$HERE/vm/capish-shell-ios.c" -o "$shell_obj" >>"$LOG" 2>&1 \
    || { grep -m 6 -E 'error:' "$LOG" | while IFS= read -r line; do echo "::error::[ish] $line" >&2; done; die "capish-shell-ios.c 编译失败 [$sdk/$arch]"; }

  log "libtool 合并 [$sdk/$arch]"
  xcrun --sdk "$sdk" libtool -static -o "$merged" "${libs[@]}" "$exec_obj" "$boot_obj" "$rootfs_obj" "$shell_obj" >>"$LOG" 2>&1 \
    || { tail -n 30 "$LOG" >&2; die "libtool 合并失败 [$sdk/$arch]"; }
  printf '%s\n' "$merged"
}

# 只有两个切片：device/arm64 与 simulator/arm64。
# 为什么没有 x86_64 模拟器切片：iSH-ARM64 的 gadget 后端只有 aarch64 宿主的汇编
# （meson.build 要求 asbestos/guest-arm64/gadgets-x86_64/entry.S，上游没有这个目录），
# 所以 Intel Mac 的 x86_64 模拟器**不支持**；宿主工程请设 ARCHS=arm64 或
# EXCLUDED_ARCHS=x86_64（真机 arm64 不受影响）。
DEVICE_LIB="$(build_slice iphoneos arm64 "arm64-apple-ios${IOS_MIN}" | tail -n 1)"
SIM_LIB="$(build_slice iphonesimulator arm64 "arm64-apple-ios${IOS_MIN}-simulator" | tail -n 1)"
for f in "$DEVICE_LIB" "$SIM_LIB"; do
  [[ -f "$f" ]] || die "缺少切片产物：$f"
done

log "组装 xcframework"
rm -rf "$OUT"
mkdir -p "$BUILD/xcf/ios-arm64/Headers" "$BUILD/xcf/iossim/Headers"
cp "$DEVICE_LIB" "$BUILD/xcf/ios-arm64/libcapish.a"
cp "$SIM_LIB" "$BUILD/xcf/iossim/libcapish.a"
cp "$HEADERS/ISHShellExecutor.h" "$BUILD/xcf/ios-arm64/Headers/"
cp "$HEADERS/ISHShellExecutor.h" "$BUILD/xcf/iossim/Headers/"

xcrun xcodebuild -create-xcframework \
  -library "$BUILD/xcf/ios-arm64/libcapish.a" -headers "$BUILD/xcf/ios-arm64/Headers" \
  -library "$BUILD/xcf/iossim/libcapish.a" -headers "$BUILD/xcf/iossim/Headers" \
  -output "$OUT" >>"$LOG" 2>&1 || { tail -n 20 "$LOG" >&2; die "xcodebuild -create-xcframework 失败"; }

log "完成：${OUT}（$(du -sh "$OUT" | cut -f1)）"

# 校验产物：.a 里必须同时有 ISHShellExecutor 类和 iSH 内核符号，且架构覆盖正确。
verify_archive() {
  local lib="$1" tag="$2" bytes members cls ishs archs
  bytes=$(wc -c < "$lib" | tr -d ' ')
  members=$(ar t "$lib" 2>/dev/null | wc -l | tr -d ' ')
  archs=$(xcrun lipo -archs "$lib" 2>/dev/null || echo '?')
  nm -g "$lib" > "$BUILD/syms-$tag.txt" 2>/dev/null || true
  cls=$(grep -c 'OBJC_CLASS_\$_ISHShellExecutor' "$BUILD/syms-$tag.txt" 2>/dev/null || true)
  ishs=$(grep -c ' T _do_execve\| T _task_start\| T _become_new_init_child' "$BUILD/syms-$tag.txt" 2>/dev/null || true)
  log "校验 [$tag]: ${bytes} bytes, ${members} members, archs=${archs}, 类=${cls}, 内核符号=${ishs}"
  printf '::notice::[ish] %s: %s bytes / %s members / archs=%s / class=%s / kernel=%s\n' \
    "$tag" "$bytes" "$members" "$archs" "${cls:-0}" "${ishs:-0}"
}
verify_archive "$DEVICE_LIB" device
verify_archive "$SIM_LIB" sim

printf '\n下一步（一次性，改宿主 App 工程）：\n'
printf '  1) 把 %s 链接进 App target（SPM: binaryTarget 指向该 xcframework）\n' "$OUT"
printf '  2) 头文件 %s 需要能被桥看到（本脚本已复制一份到 CapISHBridge/include/）\n' "$HEADERS"
printf '  3) 桥直接引用 ISHShellExecutor 类，所以不需要 -ObjC\n'
printf '  4) npx cap sync ios 后正常构建\n'
