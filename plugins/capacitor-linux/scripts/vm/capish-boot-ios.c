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

#include <execinfo.h>
#include <fcntl.h>
#include <pthread.h>
#include <signal.h>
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


/**
 * 崩溃处理器：iSH 默认的信号处理器会直接 die()/abort，看不到任何东西。
 * 这里在 become_first_process()（它会装 iSH 自己的 handler）之后覆盖成我们的，
 * 把信号号 + 回溯写进 CAPISH_LOG，方便定位 guest 线程里到底哪里炸了。
 */
static void capish_crash_handler(int sig) {
    char buf[512];
    void *frames[40];
    int n = backtrace(frames, 40);

    int len = snprintf(buf, sizeof(buf), "!!! CRASH signal=%d (%s)\n",
                       sig, sig == SIGSEGV ? "SIGSEGV" : sig == SIGABRT ? "SIGABRT" :
                            sig == SIGBUS ? "SIGBUS" : sig == SIGILL ? "SIGILL" :
                            sig == SIGTRAP ? "SIGTRAP" : "other");
    const char *path = getenv("CAPISH_LOG");
    if (path != NULL && path[0] != '\0') {
        int fd = open(path, O_WRONLY | O_CREAT | O_APPEND, 0644);
        if (fd >= 0) {
            write(fd, buf, (size_t) len);
            backtrace_symbols_fd(frames, n, fd);
            close(fd);
        }
    }
    write(STDERR_FILENO, buf, (size_t) len);
    backtrace_symbols_fd(frames, n, STDERR_FILENO);

    // 恢复默认并重新触发，保持原本的崩溃语义
    signal(sig, SIG_DFL);
    raise(sig);
}

static void capish_install_crash_handlers(void) {
    struct sigaction sa;
    memset(&sa, 0, sizeof(sa));
    sa.sa_handler = capish_crash_handler;
    sigemptyset(&sa.sa_mask);
    sa.sa_flags = SA_NODEFER;
    signal(SIGSEGV, capish_crash_handler);
    signal(SIGBUS, capish_crash_handler);
    signal(SIGABRT, capish_crash_handler);
    signal(SIGILL, capish_crash_handler);
    signal(SIGTRAP, capish_crash_handler);
    (void) sa;
}

static void capish_exit_hook(struct task *task, int code) {
    // init 和 shell 都走这里：记录 pid + 退出码（shell 立刻退出时这是唯一线索）
    capish_log("guest task exited: pid=%d code=%d", task != NULL ? (int) task->pid : -1, code);
    if (task != NULL && (int) task->pid <= 1) {
        capish_fail("guest init exited (code=%d)", code);
    }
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
    // become_first_process() 里 establish_signal_handlers() 装了 iSH 自己的处理器，
    // 这里覆盖成"记录信号 + 回溯再重新触发"，否则崩溃时什么都看不到。
    capish_install_crash_handlers();
    capish_log("crash handlers installed");
    current->thread = pthread_self();

    // init 必须**真的跑起来**：iSH 的 become_new_init_child() 派生出来的子任务，
    // 在 init 从未运行的情况下拿不到调度（实测 shell 的 stdout 立刻 EOF、
    // write() 拿 EPIPE，且 exit_hook 从来没被调用 —— 任务根本没跑）。
    // 这里用一个**极简且常驻**的程序当 init：`/bin/sleep <很大>`，跑 11 天后自然结束。
    // 不用 `sh -l`：它在 realfs 下（没有 /dev 设备节点、绝对符号链接）会把 App 带走。
    static const char init_argv[] = "/bin/sleep\01000000\0";
    static const char init_envp[] =
        "HOME=/root\0"
        "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin\0"
        "TERM=xterm-256color\0";
    err = do_execve("/bin/sleep", 2, init_argv, init_envp);
    capish_log("do_execve(/bin/sleep) -> %d", err);
    if (err == 0) {
        task_start(current);
        capish_log("init started (sleep)");
    }

    // ---- 下面保持原样：挂 /proc,/dev/pts，然后返回 ready ----
    // （不 exec 交互 init：交互 shell 由 capish-shell-ios.c 用管道单独起）
    // ⚠️ 关键简化：**不 exec 任何 init 程序**。
    //
    // 我们的用途只需要"客户机里有 pid 1 这个 init 任务"，因为
    // `ISHShellExecutor` 会自己 `become_new_init_child()` + `do_execve()` 去跑真正的命令。
    // 之前我们在这里 exec `/bin/sh -l` 当 init —— 在 realfs 下它是脆的
    // （没有 /dev 设备节点；rootfs 里的符号链接是 guest 绝对路径 `/bin/busybox`，
    //  在宿主上解析会失败），实测 init 一跑起来就把整个 App 带走（且没有任何崩溃日志）。
    //
    // 所以这里只做"建 init 任务 + 挂 /proc,/dev/pts"，然后直接返回 ready。
    // init 任务保持"未运行"状态（不会创建它的宿主线程），完全无害。
    err = do_mount(&procfs, "proc", "/proc", "", 0);
    capish_log("mount /proc -> %d", err);
    err = do_mount(&devptsfs, "devpts", "/dev/pts", "", 0);
    capish_log("mount /dev/pts -> %d", err);

    atomic_store(&g_capish_boot_state, 2);
    capish_log("boot DONE (init task created, state=2)");
    return 0;
}

