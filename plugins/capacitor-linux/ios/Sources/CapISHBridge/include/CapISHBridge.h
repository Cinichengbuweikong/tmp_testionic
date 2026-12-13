/**
 * CapISHBridge — 把 iOS 上的 Linux 引擎（iSH-ARM64）包成一个小 C 接口。
 *
 * 为什么是 C 接口 + `__has_include` 开关（而不是直接在 Swift 里 import）：
 * - iSH-ARM64 不在本仓库里（它是几十万行 C + ObjC，需要 macOS 构建，见
 *   `scripts/fetch-ish-ios-runtime.sh`），所以**引擎可能不存在**；
 * - 如果 Swift 侧直接 `import`/调用 `ISHShellExecutor`，没有引擎时整个插件都编译不过，
 *   本仓库的 iOS CI（只做编译 + autotest）会一直红；
 * - 这里用 `__has_include("ISHShellExecutor.h")` 两路编译：有头文件就走真引擎，
 *   没有就编成一个"引擎未链接"的桩，插件在 iOS 上仍然能编译、能明确报错。
 *
 * 约定：所有函数都只在 iOS 上被调用；Linux/Capacitor 的其它平台不参与编译。
 */
#ifndef CAPISH_BRIDGE_H
#define CAPISH_BRIDGE_H

#include <stddef.h>

#ifdef __cplusplus
extern "C" {
#endif

/** 逐行输出回调。is_stderr 非 0 表示来自 stderr。 */
typedef void (*capish_line_cb)(const char *utf8_line, int is_stderr, void *user);

/** 执行结束回调。 */
typedef void (*capish_done_cb)(int exit_code, int pid, double duration_seconds, void *user);

/**
 * 引擎是否已链接（= 宿主 App 里有没有 iSH-ARM64）。
 * 0 表示没有：`capish_exec` 会立即回调失败。
 */
int capish_available(void);

/**
 * 在客户机里执行一条 shell 命令（`/bin/sh -c`）。
 *
 * 回调都在主线程被调用；`capish_done_cb` 一定会被调用一次（包括失败）。
 * 返回值：客户机 pid（>0），或负的错误码（-1 = 引擎缺失/创建失败）。
 * 想取消就用 `capish_kill(pid)`。
 */
int capish_exec(const char *utf8_command,
                capish_line_cb on_line,
                capish_done_cb on_done,
                void *user);

/** 给客户机进程发信号（默认 SIGKILL 由调用方传 9）。返回 1 表示找到了进程。 */
int capish_kill(int pid, int signal_number);


/** 0=idle 1=booting 2=ready 3=failed。 */
int capish_boot_state(void);

/** boot 失败原因（静态缓冲，不要释放）。 */
const char *capish_boot_error(void);

/**
 * 把离线的 `rootfs.tar`（gzip 的 tar，Alpine aarch64）解到 `dest_dir`。
 * 实现在 scripts/vm/capish-rootfs-ios.c（zlib + 最小 tar 解析器，iOS 没有 tar 命令）。
 * 返回 0 成功；失败原因用 `capish_rootfs_error()`。
 *
 * 用 realfs 时客户机的 `/` 就是 `<root>` 目录本身：
 *   capish_extract_rootfs(tar, "<Documents>/linuxvm/ish-root");
 *   capish_start_sync("<Documents>/linuxvm/ish-root");
 */
int capish_extract_rootfs(const char *tar_gz_path, const char *dest_dir);

/** 最近一次解包失败的原因（静态缓冲，不要释放）。 */
const char *capish_rootfs_error(void);

/** 当前进程内是否成功解包过。 */
int capish_rootfs_extracted(void);

/**
 * 上面那些真引擎符号（`capish_boot*` / `capish_extract_rootfs`）只在链接了
 * `libcapish.a` 时存在，所以 Swift 侧**必须**走下面这些包装（bridge 里按
 * `__has_include` 编两路），否则"没引擎"时 App 会链接失败。
 */
/* 由 libcapish.a 提供（真引擎） */
const char *capish_engine_build_id(void);
int capish_boot_sync(const char *rootfs_root);
/** 复位 boot 状态（0=idle），之后可以重新 boot；stop()/restart() 用。 */
void capish_reset(void);


/* ---- 常驻交互 shell（libcapish.a 提供；实现在 scripts/vm/capish-shell-ios.c） ---- */
/** 输出回调：data/len 为一块输出（len=0 表示该流 EOF），is_stderr 区分流。 */
typedef void (*capish_shell_out_cb)(const char *data, int len, int is_stderr);
/** 启动常驻交互 shell（幂等）。返回 guest pid，失败 -1。 */
int capish_shell_start(void);
/** 注册输出回调（全局，只有一个）。 */
void capish_shell_set_output_cb(capish_shell_out_cb cb);
/** 往 shell 的 stdin 写（键盘输入/命令行），会回显。返回写入字节数。 */
int capish_shell_write(const char *data, int len);
/** 静默写入（不回显）：exec() 的内部命令行用。返回写入字节数。 */
int capish_shell_write_quiet(const char *data, int len);
/** 当前 shell 的 guest pid（无则 -1）。 */
int capish_shell_pid(void);
/** shell 是否还活着。 */
int capish_shell_alive(void);
/** 给 shell 发信号（2=SIGINT, 9=SIGKILL）。 */
int capish_shell_kill(int signal_number);

int capish_start_sync(const char *rootfs_root);
const char *capish_build_id(void);
void capish_reset_state(void);
int capish_start_state(void);          // 0 idle / 1 booting / 2 ready / 3 failed
/** 共享目录 /mnt/host 是否挂载成功（0/1）。 */
int capish_share_mounted(void);
const char *capish_start_error(void);
int capish_rootfs_install(const char *tar_gz_path, const char *dest_dir);
const char *capish_rootfs_install_error(void);
/** 引擎缺失时给调用方看的说明（静态字符串，不要释放）。 */
const char *capish_unavailable_reason(void);

/* ---- Swift 侧只看到这些包装（stub 安全） ---- */
int capish_shell_start_wrapper(void);
void capish_shell_set_output_wrapper(capish_shell_out_cb cb);
int capish_shell_write_wrapper(const char *data, int len);
int capish_shell_write_quiet_wrapper(const char *data, int len);
int capish_shell_pid_wrapper(void);
int capish_shell_kill_wrapper(int sig);
int capish_share_mounted_wrapper(void);

#ifdef __cplusplus
}
#endif

#endif /* CAPISH_BRIDGE_H */
