/*
 * capish-boot-ios.c —— 在 iSH-ARM64 里**启动客户机内核**，之后 exec 通道才可用。
 *
 * 背景：`ISHShellExecutor`（exec 用的门面）只做
 * `become_new_init_child()` → `do_execve()` → `task_start()`，它假设"客户机已经 boot 过"
 * （`current` 这个 init 任务存在）。没有 boot 时会 assert / 永久阻塞。
 * iSH 的 boot 逻辑在 `ish-arm64/xX_main_Xx.h`（`static inline`，只被 CLI 的 main.c 用，
 * 且结尾会 `exit()`）——App 里不能那样，所以这里照搬并去掉 exit()。
 *
 * 设计约束（都是踩过的坑）：
 *  1. **单线程同步**：`current` 是 __thread（线程局部），`become_first_process()` 会在
 *     当前线程装崩溃处理器并设置 current。所以 mount_root → become_first_process →
 *     do_execve → create_piped_stdio → task_start 必须在**同一条线程**上顺序做完；
 *     不要在内部 pthread_create（实测会 SIGABRT / 静默停住）。
 *  2. **realfs 而不是 fakefs**：fakefs 需要 <root>/meta.db 这个 sqlite 库
 *     （fake_db_init 只用 SQLITE_OPEN_READWRITE 打开，文件不存在直接 EINVAL；
 *     预建空文件后又会 abort）。realfs 直接把宿主目录当 guest 根，正合
 *     "解包 tar 到一个目录然后 boot" 的用法。
 *  3. init 交给 `task_start(current)`：它内部开线程跑 guest 循环，本函数立即返回
 *     （返回即成功，不是失败）。
 *
 * 本文件不编进 SPM target（需要 iSH 内部头文件），由
 * scripts/fetch-ish-ios-runtime.sh 编成 .o 塞进 libcapish.a。
 */

#include <fcntl.h>
#include <pthread.h>
#include <stdarg.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include "kernel/init.h"
#include "kernel/fs.h"
#include "kernel/task.h"
#include "kernel/calls.h"
#include "fs/devices.h"
#include "fs/dev.h"
#include "fs/path.h"
#include "fs/real.h"
#include "fs/tty.h"

/* 0=idle 1=booting 2=ready 3=failed（跨线程读写，必须原子） */
static _Atomic int g_capish_boot_state = 0;
static char g_capish_boot_error[512];

/** 编译进库的构建标记：Swift 侧会打印，用来确认跑的是新代码而不是旧工件。 */
const char *capish_engine_build_id(void) {
    return "boot-sync-v2";
}

int capish_boot_state(void) {
    return atomic_load(&g_capish_boot_state);
}

const char *capish_boot_error(void) {
    return g_capish_boot_error;
}

static void capish_fail(const char *fmt, ...) {
    va_list ap;
    va_start(ap, fmt);
    vsnprintf(g_capish_boot_error, sizeof(g_capish_boot_error), fmt, ap);
    va_end(ap);
    atomic_store(&g_capish_boot_state, 3);
}

/** 复位到 idle：stop()/restart() 用，允许重新 boot。 */
void capish_reset(void) {
    g_capish_boot_error[0] = '\0';
    atomic_store(&g_capish_boot_state, 0);
}

/**
 * 打日志：stderr + `$CAPISH_LOG` 文件。
 * 线程里的 stderr 有时抓不到（simctl --console-pty 的限制），文件更可靠；
 * Swift 在 boot 结束后会把文件内容回放出来。
 */
static void capish_log(const char *fmt, ...) {
    char line[1024];
    va_list ap;
    va_start(ap, fmt);
    vsnprintf(line, sizeof(line), fmt, ap);
    va_end(ap);

    fprintf(stderr, "capish: %s\n", line);
    fflush(stderr);

    const char *path = getenv("CAPISH_LOG");
    if (path != NULL && path[0] != '\0') {
        FILE *f = fopen(path, "a");
        if (f != NULL) {
            fprintf(f, "%s\n", line);
            fclose(f);
        }
    }
}

static void capish_exit_hook(struct task *task, int code) {
    (void) task;
    capish_fail("guest init exited (code=%d)", code);
}

/**
 * **同步、单线程**启动客户机。成功返回 0（state=2，init 已在跑），失败返回 -1
 * （原因见 capish_boot_error()）。已 ready 时重复调用直接返回 0。
 */
int capish_boot_sync(const char *rootfs_root) {
    if (rootfs_root == NULL || rootfs_root[0] == '\0') {
        capish_fail("empty rootfs path");
        return -1;
    }
    capish_log("enter boot_sync (state=%d, root=%s)",
               atomic_load(&g_capish_boot_state), rootfs_root);
    if (atomic_load(&g_capish_boot_state) == 2) {
        capish_log("already ready, skip");
        return 0;
    }
    atomic_store(&g_capish_boot_state, 1);
    g_capish_boot_error[0] = '\0';

    int err;
    capish_log("boot start, realfs root=%s", rootfs_root);

    err = mount_root(&realfs, rootfs_root);
    capish_log("mount_root -> %d", err);
    if (err < 0) {
        capish_fail("mount_root failed: %d", err);
        return -1;
    }

    err = become_first_process();
    capish_log("become_first_process -> %d", err);
    if (err < 0) {
        capish_fail("become_first_process failed: %d", err);
        return -1;
    }
    if (current == NULL) {
        capish_fail("current is NULL after become_first_process");
        return -1;
    }
    current->thread = pthread_self();

    static const char init_argv[] = "/bin/sh\0-l\0";
    static const char init_envp[] =
        "HOME=/root\0"
        "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin\0"
        "TERM=xterm-256color\0";
    err = do_execve("/bin/sh", 2, init_argv, init_envp);
    capish_log("do_execve(/bin/sh) -> %d", err);
    if (err < 0) {
        capish_fail("do_execve failed: %d", err);
        return -1;
    }

    tty_drivers[TTY_CONSOLE_MAJOR] = &real_tty_driver;
    err = create_piped_stdio();
    capish_log("create_piped_stdio -> %d", err);
    if (err < 0) {
        capish_fail("create_piped_stdio failed: %d", err);
        return -1;
    }
    exit_hook = capish_exit_hook;

    err = do_mount(&procfs, "proc", "/proc", "", 0);
    capish_log("mount /proc -> %d", err);
    err = do_mount(&devptsfs, "devpts", "/dev/pts", "", 0);
    capish_log("mount /dev/pts -> %d", err);

    // init 交给 task_start：内部 pthread_create 一条线程跑 guest 循环，本函数立即返回。
    task_start(current);
    atomic_store(&g_capish_boot_state, 2);
    capish_log("boot DONE (init started, state=2)");
    return 0;
}
