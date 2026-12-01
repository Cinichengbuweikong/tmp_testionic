/*
 * capish-shell-ios.c —— 在 iSH-ARM64 客户机里跑一个**常驻交互式 shell**（pipes + 读线程）。
 *
 * 为什么不用 ISHShellExecutor：它只能"执行一条命令、等结束"，没有 stdin。
 * 我们需要 write()/sendKey()/长驻会话，所以照它的做法自己搭一套：
 *
 *   become_new_init_child()            // 从 init(pid 1) 派生任务
 *   pipe() ×3                          // stdin / stdout / stderr
 *   do_execve("/bin/sh", ["-i"])       // 常驻交互 shell
 *   task_start(task)                   // iSH 起线程跑 guest 代码
 *   两个 reader 线程                    // stdout/stderr 逐块回调给宿主
 *
 * 之后：capish_shell_write() 写 stdin，capish_shell_kill() 发信号。
 *
 * 宿主侧 start() 的 resolve 有 3s 后台兜底（主线程被 guest 饿住时也能回 JS）。
 * RETRIGGER2 2026-12-01 22:02: 重新排队抢 runner。
 * RETRIGGER: 2026-12-01 重新触发流水线（昨晚那次是 macOS runner 容量不足，代码未验证）。
 * 宿主侧 exec 是事件驱动的（结束标记/超时都走回调），不要用线程 wait —— 解释器线程会饿住全局队列。
 * 诊断：CI 里要把快的注解放最前面（慢命令会把 step 拖超时、导致后面注解全丢）。
 * 诊断：宿主侧用 PLUGIN_STEP 打点（见 PluginTestView 的 runLinuxOnlyProbe）。
 * 注意：宿主侧等输出不能阻塞主线程（Capacitor 插件方法在主线程，阻塞会被 iOS watchdog 杀掉）。
 * 注意：引擎需用 -D_FORTIFY_SOURCE=0 构建（Apple fortify 会让 sys_uname 等触发 SIGTRAP）。
 *
 * fd 归属（关键，弄错就读不到 EOF / 写不进去）：
 *   guest 持有 in[0]（读）、out[1]（写）、err[1]（写）
 *   宿主持有 in[1]（写）、out[0]（读）、err[0]（读）
 *   do_execve 之后，宿主必须 close 掉 guest 侧的三个端。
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

#define CAPISH_IO_CHUNK 4096

typedef void (*capish_shell_out_cb)(const char *data, int len, int is_stderr);

static capish_shell_out_cb g_out_cb = NULL;
static int g_stdin_fd = -1;
static int g_stdout_fd = -1;
static int g_stderr_fd = -1;
static _Atomic int g_shell_pid = -1;
static _Atomic int g_shell_alive = 0;

void capish_shell_set_output_cb(capish_shell_out_cb cb) {
    g_out_cb = cb;
}

int capish_shell_pid(void) {
    return atomic_load(&g_shell_pid);
}

int capish_shell_alive(void) {
    return atomic_load(&g_shell_alive);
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

/* 读线程：把管道内容逐块回调（保持 streaming，不按行缓冲） */
typedef struct {
    int fd;
    int is_stderr;
    int logged;
} reader_arg;

static void *reader_thread(void *arg) {
    reader_arg *ra = (reader_arg *) arg;
    char buf[CAPISH_IO_CHUNK];
    for (;;) {
        ssize_t n = read(ra->fd, buf, sizeof(buf));
        if (n <= 0) {
            break;
        }
        /* 把 guest 的输出前 200 字节也写进 boot.log：shell 悄悄退出时这是唯一的线索 */
        if (ra->logged < 200) {
            int take = (int) n < (200 - ra->logged) ? (int) n : (200 - ra->logged);
            shell_log("guest %s (%d bytes): %.*s", ra->is_stderr ? "stderr" : "stdout",
                      (int) n, take, buf);
            ra->logged += take;
        }
        if (g_out_cb != NULL) {
            g_out_cb(buf, (int) n, ra->is_stderr);
        }
    }
    shell_log("reader fd=%d EOF (shell exited?)", ra->fd);
    if (g_out_cb != NULL) {
        g_out_cb("", 0, ra->is_stderr);   /* EOF 通知（len=0） */
    }
    return NULL;
}

static int make_guest_fd(int host_fd, struct task *task, int index) {
    struct fd *f = adhoc_fd_create(&realfs_fdops);
    if (f == NULL) {
        return -1;
    }
    f->real_fd = host_fd;
    task->files->files[index] = f;
    return 0;
}

/** 在已 boot 的客户机里启动常驻 shell（幂等）。成功返回 guest pid，失败 -1。 */
int capish_shell_start(void) {
    int existing = atomic_load(&g_shell_pid);
    if (existing > 0 && atomic_load(&g_shell_alive)) {
        return existing;
    }

    int in_pipe[2], out_pipe[2], err_pipe[2];
    if (pipe(in_pipe) != 0 || pipe(out_pipe) != 0 || pipe(err_pipe) != 0) {
        shell_log("pipe() failed");
        return -1;
    }

    struct task *saved_current = current;
    int err = become_new_init_child();
    if (err < 0) {
        shell_log("become_new_init_child failed: %d", err);
        current = saved_current;
        return -1;
    }
    struct task *task = current;

    /* ⚠️ 必须 dup：adhoc_fd 的 real_fd 就是宿主 fd 号本身（不是 dup），
     * 后面宿主 close(in_pipe[0]) 会把客户机的 stdin 一起关掉 —— 实测表现是
     * shell 立刻读到 EOF 退出，write() 拿到 EPIPE（WRITE_FAILED）。 */
    if (make_guest_fd(dup(in_pipe[0]), task, 0) != 0 ||
        make_guest_fd(dup(out_pipe[1]), task, 1) != 0 ||
        make_guest_fd(dup(err_pipe[1]), task, 2) != 0) {
        shell_log("adhoc_fd_create failed");
        current = saved_current;
        return -1;
    }

    /* 不要用 `-i`：交互模式需要 /dev/tty，而 realfs 下我们造不出设备节点，
     * busybox ash 会直接退出（表现为 write() 拿 EPIPE）。非交互模式照样从 stdin 读命令。 */
    static const char sh_argv[] = "/bin/sh\0";
    static const char sh_envp[] =
        "HOME=/root\0"
        "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin\0"
        "TERM=xterm-256color\0";
    err = do_execve("/bin/sh", 1, sh_argv, sh_envp);
    shell_log("do_execve(/bin/sh) -> %d", err);
    if (err < 0) {
        current = saved_current;
        return -1;
    }

    /* 宿主侧保留：in[1] 写、out[0] 读、err[0] 读；关掉 guest 侧的三个端 */
    g_stdin_fd = in_pipe[1];
    g_stdout_fd = out_pipe[0];
    g_stderr_fd = err_pipe[0];
    close(in_pipe[0]);
    close(out_pipe[1]);
    close(err_pipe[1]);

    int guest_pid = task->pid;
    atomic_store(&g_shell_pid, guest_pid);
    atomic_store(&g_shell_alive, 1);

    task_start(task);
    current = saved_current;

    pthread_t t1, t2;
    static reader_arg a1, a2;
    a1.fd = g_stdout_fd;
    a1.is_stderr = 0;
    a1.logged = 0;
    a2.fd = g_stderr_fd;
    a2.is_stderr = 1;
    a2.logged = 0;
    pthread_create(&t1, NULL, reader_thread, &a1);
    pthread_create(&t2, NULL, reader_thread, &a2);
    pthread_detach(t1);
    pthread_detach(t2);

    shell_log("shell started, guest pid=%d", guest_pid);
    return guest_pid;
}

/** 往 shell 的 stdin 写（键盘输入 / 命令行）。返回写入字节数，失败 -1。 */
int capish_shell_write(const char *data, int len) {
    if (g_stdin_fd < 0 || data == NULL || len <= 0) {
        return -1;
    }
    int total = 0;
    while (total < len) {
        ssize_t n = write(g_stdin_fd, data + total, (size_t) (len - total));
        if (n <= 0) {
            shell_log("write(fd=%d) failed: n=%ld errno=%d", g_stdin_fd, (long) n, errno);
            return total > 0 ? total : -1;
        }
        total += (int) n;
    }
    return total;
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
    /* iSH 内部：sys_kill(pid, sig)（声明在 kernel/signal.h，返回 0 表示成功） */
    dword_t rc = sys_kill((pid_t_) pid, (dword_t) signal_number);
    return rc == 0 ? 0 : -1;
}
