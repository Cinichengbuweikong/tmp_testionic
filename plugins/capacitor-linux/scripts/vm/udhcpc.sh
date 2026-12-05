#!/bin/sh
# capinux 的 udhcpc 钩子：用 DHCP 租约配置 QEMU SLIRP 网卡。
#
# ## 什么时候会用到
#
# init.sh 默认**静态**配置 10.0.2.15/24 + 默认路由 10.0.2.2（SLIRP 永远是这套地址），
# 只有在静态地址没生效（`ip addr` 里看不到 10.0.2.x）时才回退到 `udhcpc`。
# 所以这个脚本是兜底，不是主路径。
#
# ## 参数
#
# busybox udhcpc 用环境变量传租约，`$1` 是事件：
#   deconfig | bound | renew | leasefail
# 这里只处理 bound/renew：配 IP、默认路由、DNS。
#
# ## 注意
#
# QEMU SLIRP 的 DNS 代理固定是 **10.0.2.3**；如果 DHCP 给的 DNS 不是它，
# init.sh 在启动后会用自己写的 resolv.conf 覆盖（10.0.2.3 必须排第一，
# 否则公网 DNS 走 SLIRP 的 UDP 53 会被丢，表现为"DNS 超时、apk 装不了包"）。

dotted_to_prefix() {
    p=0
    old_ifs=$IFS
    IFS=.
    for o in $1; do
        case "$o" in
        255) p=$((p + 8)) ;;
        254) p=$((p + 7)) ;;
        252) p=$((p + 6)) ;;
        248) p=$((p + 5)) ;;
        240) p=$((p + 4)) ;;
        224) p=$((p + 3)) ;;
        192) p=$((p + 2)) ;;
        128) p=$((p + 1)) ;;
        0) ;;
        esac
    done
    IFS=$old_ifs
    echo "$p"
}

case "$1" in
bound | renew)
    prefix="$mask"
    case "$mask" in
    *.*) prefix=$(dotted_to_prefix "$mask") ;;
    esac
    [ -n "$prefix" ] || prefix=24
    ip addr flush dev "$interface" 2>/dev/null
    ip addr add "$ip/$prefix" dev "$interface" 2>/dev/null
    [ -n "$router" ] && ip route add default via "$router" dev "$interface" 2>/dev/null
    if [ -n "$dns" ]; then
        : >/etc/resolv.conf
        for d in $dns; do echo "nameserver $d" >>/etc/resolv.conf; done
    fi
    ;;
esac
