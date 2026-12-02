#!/usr/bin/env bash
#
# dev-ios-local.sh —— 在 Apple Silicon macOS 上本地构建、安装并运行 iOS 版插件，
# 并把关键日志实时打出来（不再依赖 GitHub CI 的 macOS runner）。
#
# 为什么要它：CI 的 macOS runner 容量不稳（排队 20+ 分钟 / 抢不到机器），
# 而本地跑完全套只要 5–8 分钟。
#
# 用法：
#   bash plugins/capacitor-linux/scripts/dev-ios-local.sh              # 全流程
#   bash plugins/capacitor-linux/scripts/dev-ios-local.sh --skip-engine  # 复用已有 xcframework
#   SIM_NAME="iPhone 16" bash plugins/capacitor-linux/scripts/dev-ios-local.sh
#
# 前置：Xcode（含 CLT）、Node 20+、Homebrew、`brew install lld`

set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PLUGIN_DIR="$(cd "$HERE/.." && pwd)"
ROOT="$(cd "$PLUGIN_DIR/../.." && pwd)"
SIM_NAME="${SIM_NAME:-iPhone 16}"
BUNDLE_ID="com.myapp.testionic"
SKIP_ENGINE=0
AUTOTEST=0
# 用法：--skip-engine 复用已编好的 xcframework；--autotest 构建 CI 式自动探针
# （默认不自动跑：App 启动后停在插件测试页，由人点“启动/关闭”验证 UI）
for arg in "$@"; do
  case "$arg" in
    --skip-engine) SKIP_ENGINE=1 ;;
    --autotest) AUTOTEST=1 ;;
    *) echo "未知参数：$arg（可用：--skip-engine / --autotest）" >&2; exit 2 ;;
  esac
done

log() { printf '\n\033[1;36m==> %s\033[0m\n' "$*"; }
die() { printf '\033[1;31mERROR: %s\033[0m\n' "$*" >&2; exit 1; }

# ---- 0) 环境检查（Intel Mac 编不出模拟器切片，直接拦）----
[[ "$(uname -s)" == "Darwin" ]] || die "只能在 macOS 上跑"
[[ "$(uname -m)" == "arm64" ]] || die "必须是 Apple Silicon（Intel Mac 没有 x86_64 模拟器切片）"
command -v xcodebuild >/dev/null || die "缺 Xcode"
command -v node >/dev/null || die "缺 node"

# 干净 clone 上缺这两个产物时，直接说清楚该跑什么，而不是在 SPM/build 阶段报天书。
[ -f "$PLUGIN_DIR/ios/Sources/LinuxPlugin/Resources/rootfs.tar" ] \
  || die "缺 rootfs.tar：先跑 bash $PLUGIN_DIR/scripts/fetch-ish-ios-runtime.sh 或按 README 下载 Alpine minirootfs"
[ -d "$PLUGIN_DIR/../capacitor-python/ios/Python.xcframework" ] \
  || die "缺 capacitor-python 的 Python.xcframework：先跑 node plugins/capacitor-python/scripts/fetch-python-ios-runtime.mjs"

# 不写死机型：优先 SIM_NAME（按名字找），否则选第一台可用的 iPhone。
if [ -n "${SIM_NAME:-}" ]; then
  UDID="$(xcrun simctl list devices available | grep -E "^ +${SIM_NAME} \\(" | head -1 | sed -E 's/.*\\(([0-9A-Fa-f-]{36})\\).*/\\1/')"
else
  UDID="$(xcrun simctl list devices available | grep -E '^ +iPhone' | head -1 | sed -E 's/.*\\(([0-9A-Fa-f-]{36})\\).*/\\1/')"
fi
[ -n "$UDID" ] || die "找不到可用的 iPhone 模拟器（用 xcrun simctl list devices available 看看）"
log "模拟器 UDID: $UDID"
# lld：iSH 的 vdso/arm64 目标要用 `clang -fuse-ld=lld` 链接客户机 ELF。
# Homebrew 的 lld 不是唯一来源：任何能在 PATH 里提供 `ld.lld` 的都行
# （例如 Zig 自带 LLD：`zig ld.lld` 包一层 shim 即可，见 HANDOFF）。
if ! command -v ld.lld >/dev/null 2>&1; then
  command -v brew >/dev/null || die "缺 ld.lld：装 Homebrew 后 brew install lld，或把 Zig 的 ld.lld shim 进 PATH"
  brew list lld >/dev/null 2>&1 || die "缺 lld：brew install lld（iSH 的 vdso/arm64 目标需要）"
fi

cd "$ROOT"

# ---- 1) iSH 引擎 ----
if [ "$SKIP_ENGINE" -eq 0 ]; then
  log "1/5 构建 iSH-ARM64 引擎（OpenMinis/ish-arm64）"
  bash "$HERE/fetch-ish-ios-runtime.sh"
else
  log "1/5 跳过引擎构建（--skip-engine）"
  [ -d "$PLUGIN_DIR/ios/CapISH.xcframework" ] || die "没有现成的 CapISH.xcframework，去掉 --skip-engine"
fi

# ---- 2) web 资产 ----
if [ "$AUTOTEST" -eq 1 ]; then
  log "2/5 构建 web 资产（autotest：启动后自动跑 Linux 探针）"
  VITE_AUTOTEST=1 VITE_AUTOTEST_ONLY=linux npm run build
else
  log "2/5 构建 web 资产（正常构建，手动点按钮测试）"
  npm run build
fi

# ---- 3) 同步原生工程 ----
log "3/5 cap sync ios"
npx cap sync ios

# ---- 4) 构建 ----
log "4/5 xcodebuild（arm64 only）"
xcodebuild -project ios/App/App.xcodeproj -scheme App -configuration Debug \
  -destination "id=$UDID" \
  ARCHS=arm64 ONLY_ACTIVE_ARCH=NO EXCLUDED_ARCHS=x86_64 \
  -derivedDataPath build/ios CODE_SIGNING_ALLOWED=NO build

APP="build/ios/Build/Products/Debug-iphonesimulator/App.app"
[ -d "$APP" ] || die "没找到 $APP"

# ---- 5) 装到模拟器并跑 ----
log "5/5 启动模拟器并安装"
xcrun simctl boot "$UDID" 2>/dev/null || true
xcrun simctl bootstatus "$UDID" -b >/dev/null 2>&1 || true
open -a Simulator || true
xcrun simctl install "$UDID" "$APP"

log "启动 App（日志会实时打出来；Ctrl-C 结束查看）"
DATA="$(xcrun simctl get_app_container "$UDID" "$BUNDLE_ID" data 2>/dev/null || true)"
[ -n "$DATA" ] || die "拿不到 App 数据容器（App 没装上？）"
mkdir -p "$DATA/Documents/linuxvm" 2>/dev/null || true
mkdir -p "$ROOT/build/ios" 2>/dev/null || true
SIM_LOG="$ROOT/build/ios/sim-console.log"

xcrun simctl launch --console-pty "$UDID" "$BUNDLE_ID" > "$SIM_LOG" 2>&1 &
LAUNCH_PID=$!
sleep 3

echo
echo "--- 关键日志位置（先看这两个）---"
echo "  $DATA/Documents/linuxvm/boot.log    (C 侧：boot 全程 / CRASHSTACK / guest 输出前 200 字节)"
echo "  $DATA/Documents/linuxvm/swift.log   (Swift 侧：start/exec/STATE 汇总)"
echo
echo "--- 正在跟踪 swift.log（Ctrl-C 退出）---"
touch "$DATA/Documents/linuxvm/swift.log" 2>/dev/null || true
tail -n +1 -f "$DATA/Documents/linuxvm/swift.log" &
TAIL_PID=$!

trap 'kill "$LAUNCH_PID" "$TAIL_PID" 2>/dev/null || true; echo; echo "已停止。完整 sim 日志：$SIM_LOG"' INT TERM
wait "$TAIL_PID" 2>/dev/null || true
