#!/bin/sh
# 把宿主指定的 apk 源应用到 /etc/apk/repositories。
#
# 配置文件（9p 共享目录）：/mnt/host/.capinux-mirror
#   1) 一行 base URL（推荐）: https://mirrors.tuna.tsinghua.edu.cn/alpine
#      -> 自动展开成 <base>/v<major.minor>/main 和 <base>/v<major.minor>/community
#   2) 多行: 直接当作完整的 /etc/apk/repositories 内容
#   3) 文件不存在/为空: 不改动（保持当前源）
#
# 用法：
#   apply-mirror.sh          按配置文件应用
#   apply-mirror.sh --reset  恢复出厂默认源（/etc/capinux/repositories.default）
set -u

if [ "${1:-}" = "--reset" ]; then
    if [ -s /etc/capinux/repositories.default ]; then
        cat /etc/capinux/repositories.default > /etc/apk/repositories
    fi
    echo "apk repositories (default):"
    cat /etc/apk/repositories 2>/dev/null
    exit 0
fi

F=/mnt/host/.capinux-mirror

# lines 模式：内容是完整 repositories，原样写入；不能再按 single base URL 展开。
# （单行完整 URL 例如 .../v3.23/main 与单行 base URL 从内容上无法区分，所以用 mode 文件。）
if [ "${1:-}" = "--file" ] || [ -f /mnt/host/.capinux-mirror-lines ]; then
    [ -s "$F" ] || exit 0
    cat "$F" > /etc/apk/repositories
    echo "apk repositories (lines):"
    cat /etc/apk/repositories 2>/dev/null
    exit 0
fi

[ -s "$F" ] || exit 0

content=$(cat "$F" 2>/dev/null) || exit 0
[ -n "$content" ] || exit 0

lines=$(printf '%s\n' "$content" | wc -l)
if [ "$lines" -gt 1 ]; then
    # 多行：原样写入
    printf '%s\n' "$content" > /etc/apk/repositories
else
    # 单行 base：按 Alpine 主次版本展开
    v=$(cut -d. -f1,2 /etc/alpine-release 2>/dev/null)
    [ -n "$v" ] || v=3.23
    base=${content%/}
    printf '%s\n%s\n' "$base/v$v/main" "$base/v$v/community" > /etc/apk/repositories
fi

echo "apk repositories:"
cat /etc/apk/repositories 2>/dev/null
