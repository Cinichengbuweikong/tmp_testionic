/*
 * capish-shell-ios.c —— 在 iSH-ARM64 客户机里跑一个**常驻交互式 shell**（PTY 版）。
 *
 * 为什么从「host pipe + 读线程」改成「guest PTY + 自定义 tty driver」：
 *
 *   1. **stdio 缓冲**：busybox ash 的 stdout 是普通 pipe 时是**全缓冲**（4KB），
 *      `printf` 之类内建命令的输出不会及时 flush，exec() 的结束标记永远等不到。
 *      换成 tty 后 stdout 是行缓冲：每行（带 \n）都会立刻写出来。
 *   2. **交互语义**：isatty(0) 为真，ash 进入交互模式，行编辑 / Ctrl-C(SIGINT 给前台进程组)
 *      / job control 都由 tty 的行规程（ICANON/ISIG/ECHO）处理，write()/sendKey() 才真的可用。
 *   3. **不需要设备节点**：用 `pty_open_fake()` 直接在 iSH 内部造一对“假” tty，
 *      输出经 driver->ops->write 回调给宿主，输入走 `tty_input()`。
 *      这和 iSH 自己 App 的 Terminal 完全同一条路（app/TerminalViewController.m），
 *      所以 realfs 下 mknod 失败（/dev/null、/dev/ptmx 建不出来）也不影响。
 *
 * 数据流：
 *   guest shell 写 stdout/stderr -> tty driver 的 write 回调 -> g_out_cb -> Swift ShellSink
 *   Swift write()/sendKey()      -> capish_shell_write() -> tty_input() -> 行规程 -> shell 读到
 *
 * 端口转发**不在本文件**：iOS 侧是 Swift 的 PortForwarder 在宿主 loopback 上监听并
 * 转发到 guest loopback。这里只负责 shell/PTY，别把网络逻辑塞进 tty driver。
 *
 * 注意：
 *   - 关掉了 ECHO：exec() 写进去的命令行不该回显到输出里；终端 UI 自己负责显示输入。
 *   - init（pid 1）不能 exec 任何程序：它一退出 iSH 的 halt_system() 会 _exit(0) 把 App 带走。
 *
 * 历史：早期版本用 pipe()x3 + 两个 reader 线程；保留这些注释是为了不再走回头路。
 */

#include <errno.h>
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

/*
 * 维护地图（自上而下）：
 *   capish_shell_set_output_cb  宿主注册 stdout 回调（Swift 的 ShellSink）
 *   capish_shell_pid/alive      查询常驻 shell；pid 会顺手校验任务表，死 pid 清 -1
 *   capish_tty_*                自定义 tty driver：guest 写 -> 宿主回调；无 mknod
 *   capish_shell_start          创建 PTY + /bin/sh -i；已存活则幂等返回
 *   capish_shell_write[_quiet]  宿主写 tty；循环写完，最多等 0.5s
 *   capish_shell_kill           向 shell 发信号；处理 current==NULL 的权限检查
 *
 * 生命周期：boot 成功后由 Swift 调 capish_shell_start；shell 退出时 tty cleanup
 * 把 g_shell_pid 清成 -1，下一次 start 会重建。g_tty 故意多持一个引用（不 release），
 * 保证 shell 退出后宿主仍可安全 write/kill；pty 槽位会缓慢增长，属于已知取舍。
 */

typedef void (*capish_shell_out_cb)(const char *data, int len, int is_stderr);

static capish_shell_out_cb g_out_cb = NULL;
static struct tty *g_tty = NULL;
/* boot 时那条线程上的 init 任务（pid 1）；Capacitor 的插件线程没有 current，
 * kill 时需要它来做权限检查（见 capish_shell_kill）。 */
static struct task *g_init_task = NULL;
static _Atomic int g_shell_pid = -1;
static _Atomic int g_shell_alive = 0;

void capish_shell_set_output_cb(capish_shell_out_cb cb) {
    g_out_cb = cb;
}

int capish_shell_pid(void) {
    int pid = atomic_load(&g_shell_pid);
    // shell 可能在客户机里被 kill -9；tty cleanup 不一定已经跑过。
    // 每次取 pid 都查一下任务表，死 pid 直接清成 -1，避免 Swift 侧误判 ALREADY_RUNNING。
    if (pid > 0 && pid_get_task((dword_t) pid) == NULL) {
        atomic_store(&g_shell_alive, 0);
        atomic_store(&g_shell_pid, -1);
        return -1;
    }
    return pid;
}

int capish_shell_alive(void) {
    return capish_shell_pid() > 0 && atomic_load(&g_shell_alive);
}

static void shell_log(const char *fmt, ...) {
    char line[512];
    va_list ap;
    va_start(ap, fmt);
    vsnprintf(line, sizeof(line), fmt, ap);
    va_end(ap);
    fprintf(stderr, "capish-shell: %s\n", line);
    fflush(stderr);
    const char *path = getenv("CAPISH_LOG");
    if (path != NULL && path[0] != '\0') {
        FILE *f = fopen(path, "a");
        if (f != NULL) {
            fprintf(f, "capish-shell: %s\n", line);
            fclose(f);
        }
    }
}

/* ---- 自定义 tty driver：guest 写 -> 宿主回调 ---- */

/* tty driver 的 init：iSH 在 pty_open_fake 时调用；这里不需要额外初始化。 */
static int capish_tty_init(struct tty *tty) {
    (void) tty;
    return 0;
}

/* guest 写 stdout/stderr 的出口：原样交给 Swift 的 g_out_cb（ShellSink 再做 ANSI/回显过滤）。 */
static int capish_tty_write(struct tty *tty, const void *buf, size_t len, bool blocking) {
    (void) tty;
    (void) blocking;
    if (len > 0 && g_out_cb != NULL) {
        g_out_cb((const char *) buf, (int) len, 0);
    }
    return (int) len;
}

/* tty 引用计数归零：shell 退出时把 g_tty/alive/pid 清掉，避免下一次 start 复用死 pid。 */
static void capish_tty_cleanup(struct tty *tty) {
    shell_log("tty cleanup (num=%d)", tty != NULL ? tty->num : -1);
    if (g_tty == tty) {
        g_tty = NULL;
        /* shell 退出后 tty 引用归零：把 alive/pid 清掉，
         * 否则下一次 capish_shell_start() 会把已死的 pid 当活的返回。 */
        atomic_store(&g_shell_alive, 0);
        atomic_store(&g_shell_pid, -1);
    }
}

static const struct tty_driver_ops capish_tty_ops = {
    .init = capish_tty_init,
    .write = capish_tty_write,
    .cleanup = capish_tty_cleanup,
};

static struct tty_driver capish_tty_driver = {
    .ops = &capish_tty_ops,
};

/** 在已 boot 的客户机里启动常驻 shell（幂等）。成功返回 guest pid，失败 -1。 */
int capish_shell_start(void) {
    int existing = atomic_load(&g_shell_pid);
    if (existing > 0 && atomic_load(&g_shell_alive)) {
        // 客户机里 kill -9 shell 时，tty cleanup 可能还没跑；直接查任务表，
        // 确认 pid 仍然活着，避免把死 pid 当常驻 shell 返回给 Swift。
        if (pid_get_task((dword_t) existing) != NULL) {
            return existing;
        }
        atomic_store(&g_shell_alive, 0);
        atomic_store(&g_shell_pid, -1);
    }

    struct task *saved_current = current;
    if (g_init_task == NULL) {
        g_init_task = saved_current;
    }
    int err = become_new_init_child();
    if (err < 0) {
        shell_log("become_new_init_child failed: %d", err);
        current = saved_current;
        return -1;
    }
    struct task *task = current;

    /* 造一个“假” tty：不需要 mknod，也不需要 devpts 里的节点真实存在；
     * pty_open_fake() 会在 pty_slave.ttys[num] 里占位，devpts 的路径查找就能找到它。 */
    struct tty *tty = pty_open_fake(&capish_tty_driver);
    if (IS_ERR(tty)) {
        shell_log("pty_open_fake failed: %ld", (long) PTR_ERR(tty));
        current = saved_current;
        return -1;
    }

    lock(&tty->lock);
    /* 列宽给大：busybox 的行编辑器会在输入超过 winsize.col 时**插入换行回显**，
     * 导致 exec 的包装命令行回显被截断、过滤不掉。4096 列对终端显示没有副作用
     * （WebView 里是 <pre> 自动换行），但能让回显保持一行。 */
    tty->winsize = (struct winsize_) {.col = 4096, .row = 24};
    /* 行缓冲 + 行编辑/信号处理 + **回显**：用户在 App 的 stdin 里敲的字要能看见。
     * exec() 包装命令行的回显由 Swift 的 ShellSink 过滤（busybox 行编辑器自己回显、
     * 不看 tty 的 ECHO 位，所以这里保留 ECHO 让普通输入能显示）。 */
    tty->termios.lflags |= ECHO_;
    unlock(&tty->lock);

    char stdio_path[32];
    snprintf(stdio_path, sizeof(stdio_path), "/dev/pts/%d", tty->num);
    err = create_stdio(stdio_path, TTY_PSEUDO_SLAVE_MAJOR, tty->num);
    shell_log("create_stdio(%s) -> %d", stdio_path, err);
    if (err < 0) {
        current = saved_current;
        return -1;
    }

    /* 不 tty_release()：g_tty 要留着做输入通道（宿主 write/sendKey）。
     * 多一个引用只会让 tty 在 shell 退出后仍存活，可接受。 */
    g_tty = tty;

    static const char sh_argv[] = "/bin/sh\0-i\0";
    static const char sh_envp[] =
        "HOME=/root\0"
        "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin\0"
        "TERM=xterm-256color\0"
        /* 给用户一个可见的 shell 提示符（之前是空的，App 里看不到“就绪”）。
         * literal "root@alpine:<cwd># "，ash 会展开 \w。 */
        "PS1=root@alpine:\\w# \0"
        "PS2=> \0";
    err = do_execve("/bin/sh", 2, sh_argv, sh_envp);
    shell_log("do_execve(/bin/sh -i) -> %d", err);
    if (err < 0) {
        current = saved_current;
        return -1;
    }

    int guest_pid = task->pid;
    atomic_store(&g_shell_pid, guest_pid);
    atomic_store(&g_shell_alive, 1);

    task_start(task);
    current = saved_current;

    shell_log("shell started, guest pid=%d, tty=%s", guest_pid, stdio_path);
    return guest_pid;
}

/** 写 tty 的公共实现；echo=false 时临时关掉 ECHO（只影响本次 tty_input）。 */
/*
 * 写 PTY 的公共实现。为什么循环写：tty_input() 在客户机没消费、输入缓冲区满时
 * 只写一部分；旧实现直接返回部分长度，大段粘贴会静默丢字符。最多等 ~0.5s，
 * 仍写不完就返回已写字节数，Swift 侧会报 WRITE_PARTIAL。
 */
static int capish_shell_write_impl(const char *data, int len, bool echo) {
    struct tty *tty = g_tty;
    if (tty == NULL || data == NULL || len <= 0) {
        return -1;
    }
    dword_t saved_lflags = 0;
    if (!echo) {
        lock(&tty->lock);
        saved_lflags = tty->termios.lflags;
        tty->termios.lflags &= ~ECHO_;
        unlock(&tty->lock);
    }

    /* tty_input() 在客户机还没消费、输入缓冲区满时会只写一部分（甚至返回 0）；
     * 以前直接把它当返回值，大段粘贴会静默丢字符。这里循环写完，最多等 ~0.5s。 */
    int total = 0;
    int idle = 0;
    while (total < len) {
        ssize_t n = tty_input(tty, data + total, (size_t) (len - total), false);
        if (n == -EAGAIN) {
            // 输入缓冲满时 iSH 返回 -EAGAIN（不是 0）。等它排空后重试；
            // 旧实现把任何负数当 fatal，大段粘贴 4ms 就截断。
            if (++idle > 500) {
                shell_log("tty_input blocked: wrote %d/%d bytes", total, len);
                break;
            }
            usleep(1000);
            continue;
        }
        if (n < 0) {
            if (total > 0) {
                break;
            }
            shell_log("tty_input failed: %ld errno=%d", (long) n, errno);
            total = -1;
            break;
        }
        if (n == 0) {
            if (++idle > 500) {
                shell_log("tty_input blocked: wrote %d/%d bytes", total, len);
                break;
            }
            usleep(1000);
            continue;
        }
        idle = 0;
        total += (int) n;
    }

    if (!echo) {
        lock(&tty->lock);
        tty->termios.lflags = saved_lflags;
        unlock(&tty->lock);
    }
    return total;
}

/** 往 shell 的 stdin 写（键盘输入 / 命令行），**回显**。返回写入字节数，失败 -1。 */
int capish_shell_write(const char *data, int len) {
    return capish_shell_write_impl(data, len, true);
}

/** 静默写入：临时关掉 tty 的 ECHO（注意 busybox 交互式 ash 自带行编辑器，
 * 它自己回显输入、不看 ECHO；真正的“不回显”由 Swift 的 ShellSink 过滤实现）。 */
int capish_shell_write_quiet(const char *data, int len) {
    return capish_shell_write_impl(data, len, false);
}

/** 给 shell 发信号（SIGINT=2、SIGKILL=9 等）。成功返回 0。 */
int capish_shell_kill(int signal_number) {
    int pid = atomic_load(&g_shell_pid);
    if (pid <= 0) {
        return -1;
    }
    if (signal_number == 9) {
        atomic_store(&g_shell_alive, 0);
    }

    /* ⚠️ iSH 的 sys_kill -> kill_task() 会解引用线程局部变量 `current->uid` 做权限检查。
     * Capacitor 的插件方法跑在 GCD 的 bridge 队列线程上，那里 `current` 是 NULL ——
     * 直接在 Swift 的 stop() 里调用会 SIGSEGV，表现就是“点关闭 App 闪退”。
     * 这里临时把 current 指向 init（pid 1，uid 0 = superuser），调用完立刻还原。
     * 只读 current 的权限字段，不跑任何 guest 代码，安全。 */
    struct task *saved_current = current;
    if (current == NULL) {
        current = g_init_task;
    }
    dword_t rc = _ENOSYS;
    if (current != NULL) {
        rc = sys_kill((pid_t_) pid, (dword_t) signal_number);
    } else {
        shell_log("kill(%d) skipped: no init task context", pid);
    }
    current = saved_current;

    if (signal_number == 9) {
        atomic_store(&g_shell_pid, -1);
    }
    return rc == 0 ? 0 : -1;
}
