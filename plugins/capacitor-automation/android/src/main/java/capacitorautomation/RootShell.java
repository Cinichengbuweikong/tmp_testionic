package capacitorautomation;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/** 受控的 root shell：只接受插件内部生成的命令，不允许 JS 传任意命令。 */
public final class RootShell {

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
    private static final String[] SU_CANDIDATES = {
        "su", "/sbin/su", "/system/bin/su", "/system/xbin/su", "/debug_ramdisk/su"
    };
    private static volatile String suPath;

    private RootShell() {}

    public static boolean isAvailable() {
        return detectSu() != null;
    }

    private static synchronized String detectSu() {
        if (suPath != null) {
            return suPath;
        }
        for (String candidate : SU_CANDIDATES) {
            try {
                Process p = new ProcessBuilder(candidate, "-c", "id")
                    .redirectErrorStream(false)
                    .start();
                boolean finished = p.waitFor(3000, TimeUnit.MILLISECONDS);
                if (!finished) {
                    p.destroyForcibly();
                    continue;
                }
                String stdout = readAll(p.getInputStream());
                String stderr = readAll(p.getErrorStream());
                if (p.exitValue() == 0 && stdout.contains("uid=0")) {
                    suPath = candidate;
                    return suPath;
                }
                if (stderr != null && stderr.contains("uid=0")) {
                    suPath = candidate;
                    return suPath;
                }
            } catch (Throwable ignored) {
                // try next candidate
            }
        }
        return null;
    }

    public static Result exec(String command, long timeoutMs) {
        String su = detectSu();
        if (su == null) {
            return new Result(-1, "", "su not found", false);
        }
        Process process = null;
        try {
            process = new ProcessBuilder(su, "-c", command)
                .redirectErrorStream(false)
                .start();
            RUNNING.add(process);
            final InputStream stdout = process.getInputStream();
            final InputStream stderr = process.getErrorStream();
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            final ByteArrayOutputStream err = new ByteArrayOutputStream();
            Thread outReader = readerThread(stdout, out, "automation-root-out");
            Thread errReader = readerThread(stderr, err, "automation-root-err");
            boolean finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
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
                process.exitValue(),
                new String(out.toByteArray(), StandardCharsets.UTF_8),
                new String(err.toByteArray(), StandardCharsets.UTF_8),
                false
            );
        } catch (Throwable error) {
            if (process != null) {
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
                // 被急停杀掉是正常路径
            }
        }, name);
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    private static String readAll(InputStream input) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[1024];
        int n;
        try {
            while ((n = input.read(buf)) >= 0) {
                out.write(buf, 0, n);
            }
        } catch (Throwable ignored) {
            // probe only
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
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
