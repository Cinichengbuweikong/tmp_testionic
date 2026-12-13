#!/bin/sh
# capinux 的运行时 /init —— 客户机里的 PID 1。
#
# ## 它在整个启动流程里的位置
#
#   ram 模式：  内核 → initramfs 的 /init（init-bootstrap.sh）
#                 └ 命令行里有 capinux.rootfs=ram → 直接 exec 本脚本
#
#   disk 模式： 内核 → initramfs 的 /init（init-bootstrap.sh）
#                 ├ 加载 virtio_blk/ext4，等 /dev/vda
#                 ├ 空盘则 mkfs.ext4 + 解包 /dev/vdb（rootfs.tar）
#                 ├ 比对 /etc/capinux/rootfs-version（插件升级热修）
#                 └ switch_root 到磁盘 → 本脚本（磁盘里的 /init）
#
# ## 本脚本做的事（按顺序）
#
#   1. 挂 /proc /sys /dev /dev/pts /tmp /run，设置 hostname
#   2. 后台（不阻塞启动）：insmod 网络/9p 模块 → 拉起 SLIRP 网卡（10.0.2.15）
#      → 写 /etc/resolv.conf（10.0.2.3 必须第一位）→ 挂 9p 到 /mnt/host
#      → 应用宿主指定的 apk 源（/mnt/host/.capinux-mirror）→ 起 exec 代理
#   3. 前台：在 /dev/ttyAMA0 上跑一个交互 shell（setsid -c），并用看门狗保证它
#      永远活着；打印 "capinux: ready"（宿主靠它判断 boot 完成）
#
# ## 串口布局（对应 LinuxVm.java）
#
#   /dev/ttyAMA0  控制台：交互 shell 的 stdin/stdout/stderr，也就是 `write()`/`sendKey()`
#                 和 `consoleOutput` 的那条 tty。
#   /dev/ttyAMA1  第二条串口。历史上用来承载 exec 的 stderr；2026-12-04 起 exec 改成
#                 9p 文件通道（见下），这条串口目前只是保留（QEMU 侧仍然连着）。
#
# ## 为什么 exec 不用 tty（重要，别改回去）
#
# 早期 exec 把命令写进 ttyAMA0，Ctrl-C 会打乱 tty 的前台进程组，把交互 shell 一起
# 带走 —— 表现为"中断之后下一次 exec 永远等不到输出"。现在 exec 走 9p 文件通道：
#
#   宿主写 /mnt/host/.capinux-exec/req-<id>（命令原文）
#   ↓ 下面的 exec-agent（常驻、独立会话）轮询
#   ( . req; rc=$?; echo $rc > code-<id> ) > out-<id> 2> err-<id> &
#   轮询 kill-<id> → kill -9 -$child（整组，sleep 之类的子进程不会残留）
#   宿主轮询 code-<id>，读 out/err/code，清理
#
# 这样 Ctrl-C / 超时只影响那条命令，交互 shell 与后续 exec 都不受影响。
#
# ## TCG 的约束（写脚本时必须考虑）
#
# - 每次 fork/exec 约 300ms，主循环里尽量只用内建命令；`sleep 0.02` 本身就要 fork。
# - insmod 很慢（netfs 517KB），所以模块加载、网络、9p 全部放后台。
# - 交互 shell 必须 `set +m`（关作业控制），否则 Ctrl-C 后 tty 的前台进程组会指向
#   已死的作业，shell 会卡在 SIGTTIN 上，看起来像"终端死了"。
#
# 安装位置：由 scripts/build-initramfs.py 打进 initramfs；改完必须重跑
# scripts/fetch-linux-runtime.py，否则 APK 里还是旧脚本。

PATH=/sbin:/usr/sbin:/bin:/usr/bin:/usr/local/sbin:/usr/local/bin
export PATH
export HOME=/root
export TERM=xterm-256color

CONSOLE=/dev/ttyAMA0

mount -t proc proc /proc
mount -t sysfs sysfs /sys 2>/dev/null
mount -t devtmpfs devtmpfs /dev 2>/dev/null
mkdir -p /dev/pts /dev/shm /run /tmp /var/log /var/tmp
mount -t devpts devpts /dev/pts 2>/dev/null
mount -t tmpfs -o size=64m,mode=1777 tmpfs /tmp 2>/dev/null
mount -t tmpfs -o size=32m,mode=755 tmpfs /run 2>/dev/null

echo capinux > /proc/sys/kernel/hostname 2>/dev/null || hostname capinux
echo capinux > /etc/hostname

# --- kernel modules + network + host share (background) ---------------------
# Loading kernel modules under TCG is expensive (netfs alone is 517KB) and the
# shell does not need any of them to be usable. So everything that is not needed
# to reach the console happens here, off the boot path: insmod the network/9p
# stack, bring the SLIRP NIC up, then mount the 9p share.
(
    if [ -r /etc/capinux/modules-bg.list ]; then
        while IFS= read -r m; do
            [ -n "$m" ] || continue
            case "$m" in /*) p="$m" ;; *) p="/$m" ;; esac
            [ -f "$p" ] || continue
            insmod "$p" 2>/dev/null
        done < /etc/capinux/modules-bg.list
    fi

    # networking: QEMU user-mode (SLIRP) NIC, guest 10.0.2.15/24
    i=0
    iface=
    while [ $i -lt 60 ]; do
        for n in /sys/class/net/*; do
            [ -e "$n" ] || continue
            b=${n##*/}
            [ "$b" = "lo" ] && continue
            iface=$b
            break
        done
        [ -n "$iface" ] && break
        sleep 0.1 2>/dev/null || sleep 1
        i=$((i + 1))
    done
    ip link set lo up 2>/dev/null
    if [ -n "$iface" ]; then
        ip link set "$iface" up 2>/dev/null
        ip addr add 10.0.2.15/24 dev "$iface" 2>/dev/null
        ip route add default via 10.0.2.2 dev "$iface" 2>/dev/null
        # QEMU SLIRP 的内建 DNS 代理固定是 10.0.2.3，必须放第一位：
        # 1.1.1.1/8.8.8.8 走 SLIRP 的 UDP 53 经常被丢，放在前面会让 apk 每个域名
        # 都要等超时，表现就是"DNS 不通、装不了包"。
        printf 'nameserver 10.0.2.3\nnameserver 1.1.1.1\nnameserver 8.8.8.8\noptions timeout:1 attempts:1\n' > /etc/resolv.conf
        if ! ip addr show dev "$iface" 2>/dev/null | grep -q 'inet 10\.0\.2\.'; then
            udhcpc -q -n -t 6 -T 2 -i "$iface" -s /etc/capinux/udhcpc.sh >/dev/null 2>&1
        fi
    fi

    # host <-> guest file share (9p over virtio, mounted at /mnt/host)
    SHARE=/mnt/host
    mkdir -p "$SHARE"
    if mount -t 9p -o trans=virtio,version=9p2000.L,msize=1048576,access=any \
        hostshare "$SHARE" 2>/dev/null; then
        mkdir -p /run/capinux
        : > /run/capinux/hostshare-mounted
        # 宿主可以用 setApkMirror() 在共享目录里放一个 .capinux-mirror，
        # 这里在 9p 挂好后应用它（ram / disk 两种模式都生效）。
        [ -x /etc/capinux/apply-mirror.sh ] && /etc/capinux/apply-mirror.sh >/dev/null 2>&1
    fi
) >/dev/null 2>&1 &

# Fallback resolver so DNS resolves before the background setup finishes.
[ -s /etc/resolv.conf ] || printf 'nameserver 10.0.2.3\nnameserver 1.1.1.1\nnameserver 8.8.8.8\noptions timeout:1 attempts:1\n' > /etc/resolv.conf

# --- optional persistent data disk -----------------------------------------
# Two persistence modes exist (see LinuxVm.java):
#   rootfsMode 'disk' (推荐): 整个 root 就在 /dev/vda 上，这个 /init 是从磁盘
#       启动的（init-bootstrap.sh 已经 mkfs + 解包 + switch_root），所以这里
#       什么都不用挂 —— /usr、/lib、/root 全都是持久的，`apk add` 也会留下。
#   rootfsMode 'ram' + persistent:true（旧模式）: root 在内存里，只把
#       /root /home /opt /usr/local bind 到数据盘上；包仍然不持久。
PERSIST=/mnt/persist
ROOT_ON_DISK=
[ "$(cat /etc/capinux/rootfs-mode 2>/dev/null)" = "disk" ] && ROOT_ON_DISK=1
if [ -b /dev/vda ] && [ -z "$ROOT_ON_DISK" ]; then
    mkdir -p "$PERSIST"
    mount -t ext4 /dev/vda "$PERSIST" 2>/dev/null || {
        mkfs.ext4 -q -F -L capinux /dev/vda >/dev/null 2>&1 &&
            mount -t ext4 /dev/vda "$PERSIST" 2>/dev/null
    }
    if mountpoint -q "$PERSIST" 2>/dev/null; then
        for d in root home opt usr-local; do mkdir -p "$PERSIST/$d"; done
        mount -o bind "$PERSIST/root" /root 2>/dev/null
        mkdir -p /home && mount -o bind "$PERSIST/home" /home 2>/dev/null
        mkdir -p /opt && mount -o bind "$PERSIST/opt" /opt 2>/dev/null
        mkdir -p /usr/local && mount -o bind "$PERSIST/usr-local" /usr/local 2>/dev/null
        mkdir -p /run/capinux
        : > /run/capinux/persist-mounted
    fi
fi

# --- networking -------------------------------------------------------------
# Already handled by the background block above (modules + NIC + 9p), so nothing
# to do here: it keeps the boot path short.

. /etc/capinux/release 2>/dev/null

{
    printf '\n'
    printf '  \033[1;36mcapinux\033[0m - %s %s (offline rootfs, runs in RAM)\n' \
        "${DISTRO:-alpine}" "${VERSION:-unknown}"
    printf '  kernel %s   arch %s   rootfs initramfs\n' "$(uname -r)" "$(uname -m)"
    printf '  try `apk version`, `apk update`, `apk add <pkg>`, `poweroff -f` to stop\n'
    # Machine-readable readiness marker: LinuxVm waits for this exact line
    # before resolving start(). Keep it in sync with LinuxVm.READY_MARKER.
    printf 'capinux: ready\n\n'
} > $CONSOLE 2>&1

# --- exec 代理：完全绕开 tty 的命令执行通道 --------------------------------
# 为什么不用交互 shell 跑 exec：Ctrl-C 会打乱 tty 的前台进程组，实测会让
# "中断之后的下一句 exec 永远等不到 BEGIN 标记"（时序竞态、修不干净）。
# 这里改成文件通道：宿主在 9p 共享目录写 req-<id>（base64 命令），
# 本代理执行后把 out-/err-/code-<id> 写回去。全程不碰任何 tty 与信号。
cat > /run/exec-agent.sh <<'EOS'
#!/bin/sh
DIR=/mnt/host/.capinux-exec
# 等共享目录挂好（9p 是后台挂载的）
i=0
while [ $i -lt 200 ]; do
    grep -q ' /mnt/host ' /proc/mounts 2>/dev/null && break
    sleep 0.1
    i=$((i + 1))
done
mkdir -p "$DIR" 2>/dev/null
while :; do
    # 心跳：宿主据此判断"代理活着"，代理没起来时 exec 可以快速失败而不是干等超时
    : > "$DIR"/.alive 2>/dev/null
    for req in "$DIR"/req-*; do
        [ -f "$req" ] || continue
        id=${req##*/req-}
        # 每个请求用独立 session/进程组：setsid 后子 shell 是 group leader，
        # 超时/中断时 kill -9 -$child 才能真正带走 sleep/nc/apk 等孙进程。
        # 不能依赖 set -m：exec-agent 本身没有控制终端，job control 会静默失效。
        # trap 负责 source 正常返回/exit 时清理 req；父进程 wait 后再 rm 一次，
        # 覆盖命令调用 exec（trap 不执行）的情况。
        setsid sh -c 'req=$1; trap "rm -f \"$req\"" EXIT; . "$req"' sh "$req" \
            > "$DIR"/out-"$id" 2> "$DIR"/err-"$id" &
        child=$!
        while kill -0 "$child" 2>/dev/null; do
            if [ -f "$DIR"/kill-"$id" ]; then
                kill -9 -"$child" 2>/dev/null
                kill -9 "$child" 2>/dev/null
                rm -f "$DIR"/kill-"$id"
            fi
            sleep 0.05
        done
        wait "$child" 2>/dev/null
        # 原子写：先写 .tmp 再 mv，宿主不会读到"存在但还没写完"的空文件
        rc=$?
        rm -f "$req" 2>/dev/null
        echo $rc > "$DIR"/code-"$id".tmp
        mv "$DIR"/code-"$id".tmp "$DIR"/code-"$id"
    done
    sleep 0.02
done
EOS
chmod +x /run/exec-agent.sh
setsid sh /run/exec-agent.sh </dev/null >/dev/null 2>&1 &

# --- keep a root shell on the console forever -------------------------------
# Job control is switched OFF for the console shell (/etc/profile.d below). With
# `set -m` the shell gives each job its own process group and hands it the
# terminal; in this guest that leaves the tty's foreground group pointing at the
# dead job after a Ctrl-C, and the shell then blocks on read (SIGTTIN) - the
# console would look dead. Without job control every command stays in the shell's
# process group: the tty still sends SIGINT to the foreground program (so
# `sleep`/`node`/`cat` are interrupted), while the shell ignores SIGINT and keeps
# reading. Trade-off: no Ctrl-Z / fg / bg.
printf 'set +m\n' > /etc/profile.d/00-capinux-nojc.sh
export ENV=/etc/profile.d/00-capinux-nojc.sh
while :; do
    setsid -c sh -l < $CONSOLE > $CONSOLE 2>&1 &
    child=$!
    # Watchdog: if the shell ever ends up stopped (SIGTTIN after an interrupt) or
    # exits, replace it so the console always comes back within ~1s.
    while kill -0 $child 2>/dev/null; do
        state=$(awk '{print $3}' /proc/$child/stat 2>/dev/null)
        if [ "$state" = "T" ] || [ "$state" = "t" ]; then
            kill -9 $child 2>/dev/null
            break
        fi
        sleep 0.3
    done
    wait $child 2>/dev/null
    printf '\n[capinux] shell exited - respawning in 1s (VM stops on `poweroff -f`)\n' > $CONSOLE
    sleep 1
done
