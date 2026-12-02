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
 *
 * 宿主侧约束：start()/exec() 都不能阻塞主线程（闭包里的 main.async 会永远排不上队 / 被 watchdog 杀）。
 * building with OpenMinis engine (OpenMinis/ish-arm64) — 与 iSH 上游 main.c 的顺序保持一致。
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
#include "debug.h"
#include "kernel/fs.h"
#include "kernel/task.h"
#include "kernel/calls.h"
#include "fs/devices.h"
#include "fs/dev.h"
#include "fs/path.h"
#include "fs/real.h"
#include "fs/tty.h"

/*
 * 维护地图（自上而下）：
 *   capish_engine_build_id     构建标记（Swift 启动时打印，确认不是旧工件）
 *   capish_boot_state/error    跨线程 boot 状态（0 idle/1 booting/2 ready/3 failed）
 *   capish_share_mounted       /mnt/host 是否挂载成功
 *   capish_log/fail            写 boot.log（宿主 Documents/linuxvm/boot.log）
 *   capish_create_device_nodes 补 /dev/null、/dev/zero、tty 等（realfs + iOS 无 mknod 的兜底）
 *   capish_install_crash_handlers  iSH die()/信号 -> boot.log 堆栈
 *   capish_exit_hook           guest 任务退出日志（诊断用）
 *   capish_boot_sync           唯一入口：mount_root -> proc/devpts -> /mnt/host
 *                              -> become_first_process -> create_piped_stdio -> task_start
 */

/* 0=idle 1=booting 2=ready 3=failed（跨线程读写，必须原子） */
static _Atomic int g_capish_boot_state = 0;
static _Atomic int g_capish_share_mounted = 0;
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

int capish_share_mounted(void) {
    return atomic_load(&g_capish_share_mounted);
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
/**
 * 创建客户机的设备节点 —— 我们这份 ish-arm64 fork 里**没有**上游的
 * create_some_device_nodes()（那份函数是后来才加到 kernel/init.c 的），
 * 所以这里按上游同名函数的实现照抄一份。
 *
 * 为什么必须有：busybox 的 sh/ash 启动时会打开 /dev/null 等节点，缺了它们
 * 任务会**静默死掉**（实测：零输出、无退出码、管道立刻 EOF）。
 */
static void capish_create_device_nodes(void) {
    static const struct {
        const char *path;
        int major;
        int minor;
    } devs[] = {
        {"/dev/tty1", TTY_CONSOLE_MAJOR, 1},
        {"/dev/tty2", TTY_CONSOLE_MAJOR, 2},
        {"/dev/tty3", TTY_CONSOLE_MAJOR, 3},
        {"/dev/tty4", TTY_CONSOLE_MAJOR, 4},
        {"/dev/tty5", TTY_CONSOLE_MAJOR, 5},
        {"/dev/tty6", TTY_CONSOLE_MAJOR, 6},
        {"/dev/tty7", TTY_CONSOLE_MAJOR, 7},
        {"/dev/tty", TTY_ALTERNATE_MAJOR, DEV_TTY_MINOR},
        {"/dev/console", TTY_ALTERNATE_MAJOR, DEV_CONSOLE_MINOR},
        {"/dev/ptmx", TTY_ALTERNATE_MAJOR, DEV_PTMX_MINOR},
        {"/dev/null", MEM_MAJOR, DEV_NULL_MINOR},
        {"/dev/zero", MEM_MAJOR, DEV_ZERO_MINOR},
        {"/dev/full", MEM_MAJOR, DEV_FULL_MINOR},
        {"/dev/random", MEM_MAJOR, DEV_RANDOM_MINOR},
        {"/dev/urandom", MEM_MAJOR, DEV_URANDOM_MINOR},
    };
    int made = 0;
    for (size_t i = 0; i < sizeof(devs) / sizeof(devs[0]); i++) {
        int rc = generic_mknodat(AT_PWD, devs[i].path, S_IFCHR | 0666,
                                 dev_make(devs[i].major, devs[i].minor));
        if (rc == 0) {
            made++;
        }
    }
    generic_mkdirat(AT_PWD, "/dev/pts", 0755);
    capish_log("device nodes created: %d/%zu", made, sizeof(devs) / sizeof(devs[0]));
}

/**
 * iSH 的 `die()`（kernel/log.c）会先调 `die_handler(msg)` 再 `abort()`。
 * 默认 handler 走 printk -> os_log，我们在 stderr/文件里看不到。
 * 接管它，把消息写进 boot.log（然后仍然 abort，保持原有语义）。
 */
static void capish_die_handler(const char *msg) {
    capish_log("!!! iSH die(): %s", msg == NULL ? "(null)" : msg);
}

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
    atomic_store(&g_capish_share_mounted, 0);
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

    // ---- 上游 main.c / xX_main_Xx 的关键步骤，我们之前全漏了 ----
    // 1) 控制台 tty 驱动：不设这个，客户机里 /dev/tty*、/dev/console 全是坏的
    tty_drivers[TTY_CONSOLE_MAJOR] = &real_tty_driver;
    capish_log("tty driver registered");

    // 2) 设备节点：上游在 main() 里紧跟 xX_main_Xx 之后调用。
    //    没有 /dev/null、/dev/zero、/dev/ptmx…，busybox 的 sh 一启动就死（零输出），
    //    这正是我们之前看到的"静默消失"。
    capish_create_device_nodes();

    // 接管 iSH 的 die()：默认 handler 的消息走 os_log，我们完全看不到。
    die_handler = capish_die_handler;
    // 控制台设备（上游 AppDelegate 也这么做）
    set_console_device(TTY_CONSOLE_MAJOR, 1);
    // 根目录权限修正（上游注释：Permissions on / have been broken for a while）
    generic_setattrat(AT_PWD, "/", (struct attr) {.type = attr_mode, .mode = 0755}, false);
    capish_log("die_handler/console/permissions ready");

    // 3) cwd：上游会 fs_chdir 到 workdir；这里 chdir 到客户机根
    {
        struct fd *root_fd = generic_open("/", O_RDONLY_, 0);
        if (!IS_ERR(root_fd)) {
            fs_chdir(current->fs, root_fd);
            capish_log("chdir -> /");
        } else {
            capish_log("chdir -> / failed: %ld", (long) PTR_ERR(root_fd));
        }
    }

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

    // 共享目录：宿主 <Documents>/linuxvm/share ↔ 客户机 /mnt/host。
    // realfs 允许把任意宿主目录挂到客户机路径（来源是宿主绝对路径），
    // Swift 侧在 start() 前会创建好 share 目录和 /mnt/host 挂载点。
    const char *share = getenv("CAPISH_SHARE");
    if (share != NULL && share[0] != '\0') {
        err = do_mount(&realfs, share, "/mnt/host", "", 0);
        capish_log("mount share %s -> /mnt/host: %d", share, err);
        if (err == 0) {
            atomic_store(&g_capish_share_mounted, 1);
        }
    }

    // ⚠️ 关键：**init（pid 1）不 exec、也不 task_start**。
    //
    // 2026-12-01 本地实测：以前这里 exec `/bin/sh -l` + create_piped_stdio() + task_start，
    // 结果 init shell 一旦退出（stdin 是 simctl 的控制台，连接一断就 EOF），iSH 的
    // `do_exit` 会走 `halt_system()` -> `_exit(0)`，**整个 App 立刻退出**（SpringBoard 里
    // 看到的是 "Process exited ... voluntary"）。这正是“JS 刚拿到 start() 就没了”的根因之一。
    //
    // 我们真正要跑的交互 shell 由 capish_shell_start() 用 pty 单独启动（pid 2）；
    // init 只需要作为 `become_new_init_child()` 的父任务存在，永远不运行最安全。
    // 这里仍给它接上 /dev/null（走 dev_open 的 mem 设备，不依赖 mknod），
    // 防止任何路径误用 App 自己的 stdin/stdout。
    err = create_stdio("/dev/null", MEM_MAJOR, DEV_NULL_MINOR);
    capish_log("init stdio -> /dev/null: %d", err);
    exit_hook = capish_exit_hook;

    atomic_store(&g_capish_boot_state, 2);
    capish_log("boot DONE (init task ready, state=2, no init exec)");
    return 0;
}

