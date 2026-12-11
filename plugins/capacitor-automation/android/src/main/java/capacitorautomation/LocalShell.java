package capacitorautomation;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 无 root / 无 Shizuku 的 app 本地 shell。
 *
 * 直接以 App 的 UID 启动 /system/bin/sh，权限完全受 Android 沙箱限制：
 * 能执行 sh 内建命令和 App 有权访问的文件/命令，但不能执行需要 root、shell UID
 * 或 INJECT_EVENTS 等系统权限的操作。
 */
public final class LocalShell {

    private static final List<Process> PROCESSES = new CopyOnWriteArrayList<>();
    private static final int MAX_OUTPUT_BYTES = 1024 * 1024;

    private LocalShell() {}

    public static final class Result {
        public final int code;
        public final String stdout;
        public final String stderr;
        public final boolean timedOut;

        Result(int code, String stdout, String stderr, boolean timedOut) {
            this.code = code;
            this.stdout = stdout;
            this.stderr = stderr;
            this.timedOut = timedOut;
        }
    }

    public static Result exec(String command, long timeoutMs) throws Exception {
        Process process = new ProcessBuilder("/system/bin/sh", "-c", command)
            .redirectErrorStream(false)
            .start();
        PROCESSES.add(process);

        ByteArrayOutputStream stdout = new ByteArrayOutputStream();
        ByteArrayOutputStream stderr = new ByteArrayOutputStream();
        Thread outThread = copyThread(process.getInputStream(), stdout);
        Thread errThread = copyThread(process.getErrorStream(), stderr);
        outThread.start();
        errThread.start();

        boolean timedOut = false;
        int code = -1;
        long deadline = System.currentTimeMillis() + Math.max(500, timeoutMs);
        try {
            while (true) {
                try {
                    code = process.exitValue();
                    break;
                } catch (IllegalThreadStateException running) {
                    if (System.currentTimeMillis() >= deadline) {
                        timedOut = true;
                        process.destroy();
                        Thread.sleep(200);
                        process.destroy();
                        break;
                    }
                    Thread.sleep(20);
                }
            }
        } finally {
            PROCESSES.remove(process);
            try {
                outThread.join(1000);
                errThread.join(1000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        return new Result(
            code,
            stdout.toString("UTF-8"),
            stderr.toString("UTF-8"),
            timedOut
        );
    }

    public static void killAll() {
        for (Process process : PROCESSES) {
            try {
                process.destroy();
            } catch (Throwable ignored) {
                // 急停路径不抛出
            }
        }
        PROCESSES.clear();
    }

    private static Thread copyThread(InputStream input, OutputStream output) {
        Thread thread = new Thread(() -> {
            byte[] buffer = new byte[4096];
            try (InputStream in = input) {
                int read;
                while ((read = in.read(buffer)) != -1) {
                    if (output instanceof ByteArrayOutputStream
                        && ((ByteArrayOutputStream) output).size() >= MAX_OUTPUT_BYTES) {
                        continue;
                    }
                    output.write(buffer, 0, read);
                }
            } catch (Throwable ignored) {
                // 进程被杀死时流会关闭
            }
        }, "automation-local-shell-io");
        thread.setDaemon(true);
        return thread;
    }
}
