#!/bin/sh
# capinux 的 **initramfs** /init —— 只用于 `start({ rootfsMode: 'disk' })`。
#
# ## 它为什么存在
#
# 磁盘模式要"整盘持久"：rootfs 在一块 raw ext4 镜像（`disk.img` ↔ /dev/vda）上，
# 客户机要能从这块盘上启动。内核只能从 initramfs 起，所以 initramfs 里的 /init
# 先做引导工作，最后 switch_root 到磁盘上的真正 /init（init.sh）。
#
# ## 流程
#
#   1. 只同步加载"挂盘"需要的模块（virtio_blk + ext4 栈）—— TCG 下 insmod 很慢，
#      其余（网络/9p）留到 switch_root 之后由 init.sh 在后台加载。
#   2. 等 /dev/vda 出现（virtio-blk 是异步 probe 的）。
#   3. 尝试 mount：成功且 /mnt/init 可执行 → 复用现有 rootfs；
#      失败或空盘 → mkfs.ext4 + 从只读的 /dev/vdb 解包（rootfs.tar，gzip）。
#   4. **版本戳检查**：比较 initramfs 里的 /etc/capinux/rootfs-version 与磁盘上的。
#      不一致（插件升级过）→ 只从 /dev/vdb 覆盖 `init` 和 `etc/capinux/*`，
#      不动用户 `apk add` 的包和数据 → 老用户不用重装/重置也能拿到新脚本。
#   5. switch_root 到磁盘，交给 init.sh。
#
# ## 调试
#
# 这个脚本的所有输出都走 /dev/ttyAMA0（客户机控制台），宿主侧看
# `adb logcat -s Capacitor/Console:*` 或 `consoleOutput` 事件。
# 任何一步失败都会 `exec sh`（留一个可用的 shell），不会静默卡住。
#
# 安装位置：scripts/build-initramfs.py 的 --bootstrap-init；改完重跑
# scripts/fetch-linux-runtime.py。

PATH=/sbin:/usr/sbin:/bin:/usr/bin
export PATH

CONSOLE=/dev/ttyAMA0
say() { printf '[capinux] %s\n' "$*" > "$CONSOLE" 2>/dev/null; }

# The host tells us which mode it configured (see LinuxVm.start()): with
# `capinux.rootfs=ram` there is no disk at all, so skip the /dev/vda wait.
case " $(cat /proc/cmdline 2>/dev/null) " in
*" capinux.rootfs=ram "*)
    exec /etc/capinux/init-root.sh
    ;;
esac

mount -t proc proc /proc 2>/dev/null
mount -t sysfs sysfs /sys 2>/dev/null
mount -t devtmpfs devtmpfs /dev 2>/dev/null
mkdir -p /dev/pts /dev/shm /run /tmp
mount -t devpts devpts /dev/pts 2>/dev/null

# RAM mode (`capinux.rootfs=ram`): no disk at all, and the shell needs no kernel
# module up front - the runtime init loads the network/9p stack in the background,
# so boot is not held up by slow insmods under TCG.
case " $(cat /proc/cmdline 2>/dev/null) " in
*" capinux.rootfs=ram "*)
    exec /etc/capinux/init-root.sh
    ;;
esac

# Disk mode: only the storage stack is needed synchronously (mount happens before
# switch_root); everything else is loaded in the background afterwards.
mkdir -p /run
mount -t tmpfs -o size=8m,mode=755 tmpfs /run 2>/dev/null
if [ -r /etc/capinux/modules-disk.list ]; then
    while IFS= read -r m; do
        [ -n "$m" ] || continue
        case "$m" in /*) p="$m" ;; *) p="/$m" ;; esac
        [ -f "$p" ] || continue
        insmod "$p" 2>/dev/null
    done < /etc/capinux/modules-disk.list
fi

# virtio-blk probes asynchronously: wait for the root disk to show up.
i=0
while [ ! -b /dev/vda ] && [ "$i" -lt 100 ]; do
    sleep 0.1 2>/dev/null || sleep 1
    i=$((i + 1))
done

if [ ! -b /dev/vda ]; then
    # No disk attached -> this is the RAM-boot mode (rootfsMode 'ram'): hand over to
    # the runtime init that lives inside this initramfs.
    say "no /dev/vda - booting the in-memory rootfs"
    exec /etc/capinux/init-root.sh
fi

mkdir -p /mnt
mounted=
if mount -t ext4 /dev/vda /mnt 2>/dev/null; then
    if [ -x /mnt/init ]; then
        say "rootfs: existing filesystem on /dev/vda"
        mounted=1
    else
        say "rootfs: /dev/vda mounted but empty - re-initialising"
        umount /mnt
    fi
fi

if [ -z "$mounted" ]; then
    say "rootfs: first boot - formatting /dev/vda (this takes ~1 minute)"
    if ! mkfs.ext4 -q -F -L capinux /dev/vda; then
        say "ERROR: mkfs.ext4 failed (e2fsprogs missing from the rootfs?)"
        exec sh
    fi
    if ! mount -t ext4 /dev/vda /mnt; then
        say "ERROR: mount /dev/vda failed"
        exec sh
    fi
    if [ ! -b /dev/vdb ]; then
        say "ERROR: /dev/vdb (rootfs payload) not found"
        exec sh
    fi
    say "rootfs: unpacking /dev/vdb into /dev/vda ..."
    # The payload is a gzipped tar (assets/linux/rootfs.tar.gz). gzip stops at the
    # end of the compressed stream, so reading the raw block device is fine.
    if ! gzip -dc /dev/vdb 2>/dev/null | tar -x -C /mnt -f - 2>/dev/null; then
        say "ERROR: unpacking the rootfs payload failed"
        exec sh
    fi
    # tar keeps no device nodes we care about (devtmpfs is mounted anyway).
    if [ ! -x /mnt/init ]; then
        say "ERROR: unpacked rootfs has no /init"
        exec sh
    fi
    say "rootfs: initialised ($(df -h /mnt 2>/dev/null | tail -1 | awk '{print $2}') on /dev/vda)"
fi

# --- 内核模块同步（initramfs -> 磁盘） --------------------------------------
# rootfs.tar 里的 opt/capinux/modules 在部分 BusyBox tar 上会解成 0 字节
# （Alpine 3.25 实测；模块必须和当前内核 vermagic 匹配，0 字节会 insmod 失败，
#  表现为磁盘模式下没有网卡 / /mnt/host 不挂载 / exec-agent 不启动）。
# initramfs 的 cpio 里带着同一套 .ko（构建时按 lock 校验过），直接从 initramfs
# 复制到磁盘；顺带让老 disk.img 在内核升级后自动换成本内核的模块。
if [ -d /opt/capinux/modules ] && [ -d /mnt ]; then
    mkdir -p /mnt/opt/capinux/modules
    cp -f /opt/capinux/modules/*.ko /mnt/opt/capinux/modules/ 2>/dev/null
fi

# --- 插件脚本版本检查 -------------------------------------------------------
# 磁盘上的 rootfs 只在首次启动时解包一次，所以插件更新（/init、/etc/capinux/*，
# 比如新增的 exec 代理）不会自动出现在老 disk.img 里。这里比较 initramfs（随 APK
# 更新）与磁盘上的版本戳，只覆盖插件自己的脚本，**不动**用户装的包和数据。
NEWSTAMP=$(cat /etc/capinux/rootfs-version 2>/dev/null)
OLDSTAMP=$(cat /mnt/etc/capinux/rootfs-version 2>/dev/null)
if [ -n "$NEWSTAMP" ] && [ "$NEWSTAMP" != "$OLDSTAMP" ]; then
    say "rootfs: plugin scripts changed ($OLDSTAMP -> $NEWSTAMP), updating /init + /etc/capinux"
    if tar -xz -C /mnt -f /dev/vdb init etc/capinux 2>/dev/null; then
        printf '%s\n' "$NEWSTAMP" > /mnt/etc/capinux/rootfs-version
        say "rootfs: plugin scripts updated"
    else
        say "WARNING: could not update plugin scripts on the disk"
    fi
fi

say "rootfs: switching root"
exec switch_root /mnt /init
