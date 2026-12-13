/*
 * capish-rootfs-ios.c —— 把离线的 `rootfs.tar`（gzip 的 Alpine aarch64 根文件树）解到
 * iSH 的 fakefs 根目录里，这样 `capish_boot()` 才有东西可引导。
 *
 * 为什么自己写：iOS 上没有 `tar` 命令，Foundation 也不解 tar。这里用 zlib 的
 * `gzopen/gzread`（iOS SDK 自带 libz）+ 一个最小 tar 解析器（512 字节头，支持 ustar prefix）。
 *
 * 设计要点（这些都是踩过的坑）：
 *  1. gzread 会**短读**，必须循环读满；
 *  2. 每一条 entry 的处理必须是统一流程：先读 size 字节，再读 padded-size 的填充字节。
 *     之前按类型分支里各自"消费数据"，一旦某分支漏掉，整个流就错位（表现是文件名变成乱码、
 *     只解出十几条就撞上"零块"）；
 *  3. 目录既可能是 type '5'，也可能是 REGTYPE + 名字结尾 '/'（我们自己打包的 tar 曾经这样）；
 *  4. 拒绝绝对路径和 '..'。
 */

#include <errno.h>
#include <fcntl.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>
#include <zlib.h>

#define CAPISH_PATH_MAX 4096
#define TAR_BLOCK 512
#define CAPISH_MAX_ENTRY (64u * 1024 * 1024)   /* 单文件上限，防坏包把内存吃光 */

static char g_capish_rootfs_error[512];
static int g_capish_rootfs_extracted = 0;

const char *capish_rootfs_error(void) {
    return g_capish_rootfs_error;
}

static void set_error(const char *fmt, ...) {
    va_list ap;
    va_start(ap, fmt);
    vsnprintf(g_capish_rootfs_error, sizeof(g_capish_rootfs_error), fmt, ap);
    va_end(ap);
}

/** 循环读满 len 字节（gzread 短读）。 */
static int read_full(gzFile gz, void *buf, size_t len) {
    size_t done = 0;
    while (done < len) {
        int got = gzread(gz, (char *) buf + done, (unsigned) (len - done));
        if (got <= 0) return -1;
        done += (size_t) got;
    }
    return 0;
}

/** 丢弃 len 字节。 */
static int skip_bytes(gzFile gz, unsigned long long len) {
    unsigned char scratch[16384];
    while (len > 0) {
        size_t want = len < sizeof(scratch) ? (size_t) len : sizeof(scratch);
        if (read_full(gz, scratch, want) != 0) return -1;
        len -= want;
    }
    return 0;
}

/** 递归建目录（已存在不算错）。 */
/**
 * 把 **绝对**符号链接目标改写成相对目标。
 *
 * realfs 模式下客户机的 "/" 就是宿主上的一个目录，而 rootfs 里大量链接写成绝对路径
 * （`/bin/sh -> /bin/busybox`）。绝对目标在 realfs 下会被解析到**宿主的** `/bin/busybox`
 * （不存在 / 跑出沙盒），实测表现是 iSH 内部 die() -> SIGABRT。
 * 改成相对目标后，链接在宿主上也能正确解析。
 *
 *   name="bin/sh",      target="/bin/busybox" -> "busybox"
 *   name="usr/bin/foo", target="/bin/busybox" -> "../../bin/busybox"
 */
static void make_link_relative(const char *name, const char *target, char *out, size_t outsz) {
    if (target == NULL) {
        out[0] = '\0';
        return;
    }
    if (target[0] != '/') {
        snprintf(out, outsz, "%s", target);
        return;
    }

    /* 链接所在目录（name 最后一段是链接名，不算目录层） */
    char dir[512];
    snprintf(dir, sizeof(dir), "%s", name);
    char *slash = strrchr(dir, '/');
    if (slash != NULL) {
        *slash = '\0';
    } else {
        dir[0] = '\0';
    }

    size_t pos = 0;
    out[0] = '\0';

    /* 目录有几层就退几级 */
    if (dir[0] != '\0') {
        const char *q = dir;
        for (;;) {
            if (pos + 3 < outsz) {
                memcpy(out + pos, "../", 3);
                pos += 3;
                out[pos] = '\0';
            }
            const char *next = strchr(q, '/');
            if (next == NULL) {
                break;
            }
            q = next + 1;
        }
    }

    /* 再拼目标（去掉开头所有 '/'） */
    const char *t = target;
    while (*t == '/') {
        t++;
    }
    snprintf(out + pos, outsz - pos, "%s", t);
}

static int mkdir_p(const char *path) {
    char tmp[CAPISH_PATH_MAX];
    size_t len = strlen(path);
    if (len == 0 || len >= sizeof(tmp)) return -1;
    memcpy(tmp, path, len + 1);
    for (size_t i = 1; i < len; i++) {
        if (tmp[i] != '/') continue;
        tmp[i] = '\0';
        if (mkdir(tmp, 0755) != 0 && errno != EEXIST) return -1;
        tmp[i] = '/';
    }
    if (mkdir(tmp, 0755) != 0 && errno != EEXIST) return -1;
    return 0;
}

/** 把 tar 里的相对路径接到 dest 后面；不合法（绝对路径 / ..）时返回 NULL。 */
static char *join_path(const char *dest, const char *rel) {
    if (rel[0] == '/') return NULL;
    if (strstr(rel, "../") != NULL || strcmp(rel, "..") == 0) return NULL;
    size_t need = strlen(dest) + strlen(rel) + 2;
    char *out = malloc(need);
    if (out == NULL) return NULL;
    snprintf(out, need, "%s/%s", dest, rel);
    return out;
}

static unsigned long long parse_octal(const unsigned char *field, size_t len) {
    unsigned long long value = 0;
    size_t i = 0;
    while (i < len && (field[i] == ' ' || field[i] == '\0')) i++;
    while (i < len && field[i] >= '0' && field[i] <= '7') {
        value = value * 8 + (unsigned long long) (field[i] - '0');
        i++;
    }
    return value;
}

int capish_extract_rootfs(const char *tar_gz_path, const char *dest_dir) {
    g_capish_rootfs_error[0] = '\0';
    if (tar_gz_path == NULL || dest_dir == NULL) {
        set_error("null argument%s", "");
        return -1;
    }
    if (mkdir_p(dest_dir) != 0) {
        set_error("mkdir_p(%s) failed", dest_dir);
        return -1;
    }

    gzFile gz = gzopen(tar_gz_path, "rb");
    if (gz == NULL) {
        set_error("gzopen(%s) failed", tar_gz_path);
        return -1;
    }

    unsigned char header[TAR_BLOCK];
    int rc = -1;
    int entries = 0;
    int skipped = 0;
    long long written_total = 0;
    unsigned char *buf = NULL;
    size_t buf_cap = 0;

    for (;;) {
        if (read_full(gz, header, TAR_BLOCK) != 0) {
            /* 正常结束就是读不到下一个 header；不是错误 */
            rc = 0;
            break;
        }
        int all_zero = 1;
        for (int i = 0; i < TAR_BLOCK; i++) {
            if (header[i] != 0) { all_zero = 0; break; }
        }
        if (all_zero) { rc = 0; break; }

        char name[256], prefix[256], linkname[256];
        memcpy(name, header, 100); name[100] = '\0';
        memcpy(prefix, header + 345, 155); prefix[155] = '\0';
        memcpy(linkname, header + 157, 100); linkname[100] = '\0';
        unsigned long long size = parse_octal(header + 124, 12);
        unsigned long long mode = parse_octal(header + 100, 8);
        char type = (char) header[156];

        char rel[CAPISH_PATH_MAX];
        if (prefix[0] != '\0') {
            snprintf(rel, sizeof(rel), "%s/%s", prefix, name);
        } else {
            snprintf(rel, sizeof(rel), "%s", name);
        }
        size_t rel_len = strlen(rel);
        int dir_hint = (rel_len > 0 && rel[rel_len - 1] == '/');
        while (rel_len > 0 && rel[rel_len - 1] == '/') rel[--rel_len] = '\0';

        /* ---- 统一读数据：先拿 size 字节（只有要写文件时才留着），再跳 padding ---- */
        unsigned long long padded = (size + TAR_BLOCK - 1) / TAR_BLOCK * TAR_BLOCK;
        int want_file = (type == '0' || type == '\0') && !dir_hint && rel_len > 0 && size > 0;
        int is_file = (type == '0' || type == '\0') && !dir_hint && rel_len > 0;
        if (is_file && size > CAPISH_MAX_ENTRY) {
            set_error("tar entry too large: %s (%llu bytes)", rel, size);
            rc = -1;
            goto out;
        }
        unsigned char *data = NULL;

        if (want_file && size <= CAPISH_MAX_ENTRY) {
            if (size > buf_cap) {
                unsigned char *nb = realloc(buf, (size_t) size);
                if (nb != NULL) { buf = nb; buf_cap = (size_t) size; }
            }
            if (buf != NULL && buf_cap >= size) {
                if (read_full(gz, buf, (size_t) size) != 0) {
                    set_error("short read in %s", rel);
                    goto out;
                }
                data = buf;
            }
        }
        if (data == NULL && size > 0) {
            if (skip_bytes(gz, size) != 0) {
                set_error("short skip in %s", rel);
                goto out;
            }
        }
        if (is_file && size > 0 && data == NULL) {
            set_error("out of memory reading %s (%llu bytes)", rel, size);
            rc = -1;
            goto out;
        }
        if (padded > size) {
            if (skip_bytes(gz, padded - size) != 0) {
                set_error("short padding in %s", rel);
                goto out;
            }
        }

        /* ---- 落盘 ---- */
        if (rel_len == 0) continue;

        char *path = join_path(dest_dir, rel);
        if (path == NULL) {
            set_error("unsafe tar path: %s", rel);
            rc = -1;
            goto out;
        }

        if (type == '5' || dir_hint) {
            if (mkdir_p(path) != 0) {
                set_error("mkdir(%s) failed", rel);
                free(path);
                rc = -1;
                goto out;
            }
            if (mode != 0) chmod(path, (mode_t) (mode & 07777));
        } else if (type == '2') {
            unlink(path);
            char rel_link[512];
            make_link_relative(rel, linkname, rel_link, sizeof(rel_link));
            if (symlink(rel_link, path) != 0) {
                set_error("symlink(%s) failed", rel);
                free(path);
                rc = -1;
                goto out;
            }
        } else if (is_file) {
            char parent[CAPISH_PATH_MAX];
            snprintf(parent, sizeof(parent), "%s", path);
            char *slash = strrchr(parent, '/');
            if (slash != NULL) {
                *slash = '\0';
                if (mkdir_p(parent) != 0) {
                    set_error("mkdir(%s) failed", parent);
                    free(path);
                    rc = -1;
                    goto out;
                }
            }

            int fd = open(path, O_WRONLY | O_CREAT | O_TRUNC, 0644);
            if (fd < 0) {
                set_error("open(%s) failed (errno=%d)", rel, errno);
                free(path);
                rc = -1;
                goto out;
            }
            if (data != NULL && write(fd, data, (size_t) size) != (ssize_t) size) {
                set_error("write(%s) failed (errno=%d)", rel, errno);
                close(fd);
                free(path);
                rc = -1;
                goto out;
            }
            close(fd);
            if (mode != 0) chmod(path, (mode_t) (mode & 07777));
            entries++;
            written_total += (long long) size;
        } else if (type != '5' && type != '2') {
            // 当前 extractor 只支持普通文件/目录/符号链接；遇到 hardlink/pax 等
            // 明确失败，避免静默得到不完整 rootfs。
            set_error("unsupported tar entry type '%c' for %s", type, rel);
            free(path);
            rc = -1;
            goto out;
        }
        free(path);
    }

out:
    free(buf);
    gzclose(gz);
    if (rc == 0) {
        g_capish_rootfs_extracted = 1;
        printf("capish: rootfs extracted, %d files, %d skipped, %.1f MB written\n",
               entries, skipped, (double) written_total / 1e6);
    }
    return rc;
}

/** 当前进程内是否成功解包过。 */
int capish_rootfs_extracted(void) {
    return g_capish_rootfs_extracted;
}
