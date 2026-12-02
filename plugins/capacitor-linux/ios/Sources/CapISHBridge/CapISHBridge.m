/**
 * CapISHBridge 的实现：有 iSH-ARM64 就走真引擎，没有就编成桩。
 *
 * 真引擎路径只依赖 `ISHShellExecutor.h`（iSH-ARM64 的 ObjC 门面，提供
 * `+executeCommand:lineCallback:completion:` / `+killProcess:withSignal:`），
 * 不碰 iSH 内部的 C 代码，所以引擎升级不会影响这里。
 *
 * 注意：这里**直接引用类**（`[ISHShellExecutor class]`）而不是
 * `NSClassFromString`。静态库里的 ObjC 类如果没有任何静态引用，链接器会把它当死代码
 * 丢掉，运行时才会莫名其妙地"类不存在"；直接引用则会让链接器保留它（也就不必给宿主
 * App 加 `-ObjC`）。
 *
 * 头的可见性与库的一致性由构建脚本保证：`scripts/fetch-ish-ios-runtime.sh` 生成
 * xcframework 时会把 `ISHShellExecutor.h` 复制到 `ios/Sources/CapISHBridge/include/`，
 * 没生成 framework 就不会有这个头（于是这里编成桩）。
 */
#import "CapISHBridge.h"

#if __has_include("ISHShellExecutor.h")
#import "ISHShellExecutor.h"
#define CAPISH_HAS_ENGINE 1
#else
#define CAPISH_HAS_ENGINE 0
#endif

#include <string.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <stdatomic.h>

static const char *kNoEngine =
    "iOS 引擎未链接：需要把 OpenMinis/ish-arm64 构建成 "
    "xcframework 并链接进宿主 App；用 plugins/capacitor-linux/scripts/"
    "fetch-ish-ios-runtime.sh 生成，详见 README「iOS 路线」";


/**
 * 诊断日志：写 stderr **并且**追加到 `$CAPISH_LOG`（boot.log）。
 * 线程里的 stderr 有时抓不到（simctl --console-pty），文件通道更可靠。
 * 用 POSIX stdio（不抛异常），不能用 FileHandle。
 */
static void capish_trace(const char *fmt, ...) {
    char line[1024];
    va_list ap;
    va_start(ap, fmt);
    vsnprintf(line, sizeof(line), fmt, ap);
    va_end(ap);

    fprintf(stderr, "capish-exec: %s\n", line);
    fflush(stderr);

    const char *path = getenv("CAPISH_LOG");
    if (path != NULL && path[0] != '\0') {
        FILE *f = fopen(path, "a");
        if (f != NULL) {
            fprintf(f, "capish-exec: %s\n", line);
            fclose(f);
        }
    }
}

int capish_available(void) {
#if CAPISH_HAS_ENGINE
    return [ISHShellExecutor class] != Nil ? 1 : 0;
#else
    return 0;
#endif
}

const char *capish_unavailable_reason(void) {
    return kNoEngine;
}

int capish_exec(const char *utf8_command,
                capish_line_cb on_line,
                capish_done_cb on_done,
                void *user) {
    if (utf8_command == NULL) {
        if (on_done) {
            on_done(-1, 0, 0.0, user);
        }
        return -1;
    }

#if CAPISH_HAS_ENGINE
    // 客户机没 boot 时**绝对不能**进引擎：become_new_init_child 里是
    // `assert(init != NULL)`，会直接 abort 把整个 App 杀掉（实测 exit 56）。
    capish_trace("enter (boot=%d)", capish_boot_state());
    if (capish_boot_state() != 2) {
        if (on_done) {
            on_done(-1, 0, 0.0, user);
        }
        return -1;
    }
    NSString *command = [NSString stringWithUTF8String:utf8_command];
    if (command == nil) {
        if (on_done) {
            on_done(-1, 0, 0.0, user);
        }
        return -1;
    }

    ISHShellLineCallback line_cb = nil;
    if (on_line) {
        line_cb = ^(NSString *line, BOOL isStdErr) {
            static _Atomic(int) first = 1;
            if (atomic_exchange(&first, 0)) {
                capish_trace("first line from guest");
            }
            const char *utf8 = line.UTF8String;
            if (utf8 != NULL) {
                on_line(utf8, isStdErr ? 1 : 0, user);
            }
        };
    }
    ISHShellCompletionCallback done_cb = nil;
    if (on_done) {
        done_cb = ^(ISHShellExecutionResult *result) {
            capish_trace("done code=%d", result != nil ? result.exitCode : -999);
            int code = result != nil ? result.exitCode : -1;
            int pid = result != nil ? result.pid : 0;
            double duration = result != nil ? result.duration : 0.0;
            on_done(code, pid, duration, user);
        };
    }

    capish_trace("calling ISHShellExecutor");
    int pid = [ISHShellExecutor executeCommand:command
                                 lineCallback:line_cb
                                   completion:done_cb];
    capish_trace("pid=%d", pid);
    if (pid < 0 && on_done) {
        // 引擎拒绝创建进程：保证 done 回调一定发生（调用方靠它释放 box）。
        on_done(pid, 0, 0.0, user);
    }
    return pid;
#else
    // 桩：立即失败，调用方据此给出明确错误。
    if (on_done) {
        on_done(-1, 0, 0.0, user);
    }
    return -1;
#endif
}

int capish_kill(int pid, int signal_number) {
    if (pid <= 0) {
        return 0;
    }
#if CAPISH_HAS_ENGINE
    return [ISHShellExecutor killProcess:pid withSignal:signal_number] ? 1 : 0;
#else
    (void) signal_number;
    return 0;
#endif
}

// ---------------------------------------------------------------------------
// boot / rootfs 的**包装**：真引擎符号（capish_boot / capish_extract_rootfs）只在
// 链接了 libcapish.a 时存在，所以 Swift 侧一律走这几个包装，避免"没引擎时链接失败"。
// ---------------------------------------------------------------------------

int capish_start_state(void) {
#if CAPISH_HAS_ENGINE
    return capish_boot_state();
#else
    return 0;
#endif
}

const char *capish_start_error(void) {
#if CAPISH_HAS_ENGINE
    return capish_boot_error();
#else
    return kNoEngine;
#endif
}


int capish_rootfs_install(const char *tar_gz_path, const char *dest_dir) {
#if CAPISH_HAS_ENGINE
    return capish_extract_rootfs(tar_gz_path, dest_dir);
#else
    (void) tar_gz_path;
    (void) dest_dir;
    return -1;
#endif
}

const char *capish_rootfs_install_error(void) {
#if CAPISH_HAS_ENGINE
    return capish_rootfs_error();
#else
    return kNoEngine;
#endif
}
/** 同步、单线程 boot（推荐）：所有 iSH 调用都在调用者线程上顺序做完再返回。 */
int capish_start_sync(const char *rootfs_root) {
#if CAPISH_HAS_ENGINE
    return capish_boot_sync(rootfs_root);
#else
    (void) rootfs_root;
    return -1;
#endif
}

/** 库的构建标记（用来确认跑的是新代码，不是旧工件）。 */
const char *capish_build_id(void) {
#if CAPISH_HAS_ENGINE
    return capish_engine_build_id();
#else
    return "no-engine";
#endif
}

/** 复位 boot 状态（stop()/restart() 用）：之后可以重新 boot。 */
void capish_reset_state(void) {
#if CAPISH_HAS_ENGINE
    capish_reset();
#endif
}

/* ---- 常驻 shell 的包装（无引擎时全部安全失败） ---- */
int capish_shell_start_wrapper(void) {
#if CAPISH_HAS_ENGINE
    return capish_shell_start();
#else
    return -1;
#endif
}

void capish_shell_set_output_wrapper(capish_shell_out_cb cb) {
#if CAPISH_HAS_ENGINE
    capish_shell_set_output_cb(cb);
#else
    (void) cb;
#endif
}

int capish_shell_write_wrapper(const char *data, int len) {
#if CAPISH_HAS_ENGINE
    return capish_shell_write(data, len);
#else
    (void) data; (void) len;
    return -1;
#endif
}

int capish_shell_write_quiet_wrapper(const char *data, int len) {
#if CAPISH_HAS_ENGINE
    return capish_shell_write_quiet(data, len);
#else
    (void) data; (void) len;
    return -1;
#endif
}

int capish_shell_pid_wrapper(void) {
#if CAPISH_HAS_ENGINE
    return capish_shell_pid();
#else
    return -1;
#endif
}

int capish_share_mounted_wrapper(void) {
#if CAPISH_HAS_ENGINE
    return capish_share_mounted();
#else
    return 0;
#endif
}

int capish_shell_kill_wrapper(int sig) {
#if CAPISH_HAS_ENGINE
    return capish_shell_kill(sig);
#else
    (void) sig;
    return -1;
#endif
}
