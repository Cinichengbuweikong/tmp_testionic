package capacitorautomation;

import android.app.Activity;
import android.content.pm.PackageManager;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import rikka.shizuku.Shizuku;
import rikka.shizuku.ShizukuRemoteProcess;

/** Shizuku 后端：Shizuku 以 root 启动时等价于受控 root shell。 */
public final class ShizukuShell {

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

        public String combined() {
            if (stderr == null || stderr.isEmpty()) return stdout;
            return stdout + stderr;
        }
    }

    private static final Set<Process> RUNNING = ConcurrentHashMap.newKeySet();
    private static final int REQUEST_CODE = 4107;

    private ShizukuShell() {}

    public static boolean isAvailable() {
        try {
            return Shizuku.pingBinder();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isAuthorized() {
        try {
            return Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void requestPermission(Activity activity) {
        try {
            if (!isAvailable() || isAuthorized()) {
                return;
            }
            Shizuku.requestPermission(REQUEST_CODE);
        } catch (Throwable ignored) {
            // 由调用方根据 isAuthorized() 判断结果
        }
    }

    public static Result exec(String command, long timeoutMs) {
        Process process = null;
        ShizukuRemoteProcess remote = null;
        try {
            if (!isAuthorized()) {
                throw new IllegalStateException("Shizuku 未授权");
            }
            remote = Shizuku.newProcess(
                new String[] { "sh", "-c", command }, null, null);
            process = remote;
            RUNNING.add(process);
            final InputStream stdout = process.getInputStream();
            final InputStream stderr = process.getErrorStream();
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            final ByteArrayOutputStream err = new ByteArrayOutputStream();
            Thread outReader = readerThread(stdout, out, "automation-shizuku-out");
            Thread errReader = readerThread(stderr, err, "automation-shizuku-err");
            boolean finished = remote.waitForTimeout(timeoutMs, TimeUnit.MILLISECONDS);
            if (!finished) {
                remote.destroy();
                join(outReader);
                join(errReader);
                return new Result(
                    -1,
                    new String(out.toByteArray(), StandardCharsets.UTF_8),
                    new String(err.toByteArray(), StandardCharsets.UTF_8),
                    true
                );
            }
            join(outReader);
            join(errReader);
            return new Result(
                remote.exitValue(),
                new String(out.toByteArray(), StandardCharsets.UTF_8),
                new String(err.toByteArray(), StandardCharsets.UTF_8),
                false
            );
        } catch (Throwable error) {
            if (remote != null) {
                try {
                    remote.destroy();
                } catch (Throwable ignored) {
                    // ignore
                }
            } else if (process != null) {
                process.destroyForcibly();
            }
            return new Result(-1, "", String.valueOf(error.getMessage()), false);
        } finally {
            if (process != null) {
                RUNNING.remove(process);
            }
        }
    }

    private static Thread readerThread(InputStream input, ByteArrayOutputStream out, String name) {
        Thread thread = new Thread(() -> {
            byte[] buf = new byte[4096];
            int n;
            try {
                while ((n = input.read(buf)) >= 0) {
                    out.write(buf, 0, n);
                }
            } catch (Throwable ignored) {
                // ignore
            }
        }, name);
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    private static void join(Thread thread) {
        try {
            thread.join(500);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    public static void killAll() {
        for (Process p : RUNNING) {
            try {
                p.destroyForcibly();
            } catch (Throwable ignored) {
                // ignore
            }
        }
        RUNNING.clear();
    }
}
