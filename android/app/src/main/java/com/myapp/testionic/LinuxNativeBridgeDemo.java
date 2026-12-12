package com.myapp.testionic;

import android.util.Log;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Linux 客机 &lt;-&gt; App 原生层 的双向 TCP 示例（Android 版）。
 *
 * <p>它不是插件 API：客机侧只是一个普通 TCP 服务/客户端，原生侧只是普通
 * {@link ServerSocket}/{@link Socket}。插件只负责把客机跑起来、设置端口转发
 * （见 README「与原生代码互相通信」一节的配套说明）。
 *
 * <p>协议（换行分隔的文本，方便用 {@code nc} 验证）：
 *
 * <pre>
 *   原生 -&gt; 客机（经端口转发 host 28999 -&gt; guest 19999）:
 *       NATIVE_TO_GUEST hello-from-native
 *       &lt;- GUEST_ACK hello-from-native
 *   客机 -&gt; 原生（原生监听 127.0.0.1:29999）:
 *       GUEST_TO_NATIVE hello-from-guest
 *       &lt;- NATIVE_ACK hello-from-guest
 * </pre>
 *
 * <p>触发（App 侧）：{@code adb shell am start -n com.myapp.testionic/.MainActivity --es lnDemo 1}
 * （Activity 是 singleTask，会走 onNewIntent，不会重建 WebView/VM）。
 *
 * <p>结果：logcat tag {@code LN_DEMO}，最后一行是机器可读的
 * {@code LN_DEMO_RESULT {"ok":...}}。
 */
public final class LinuxNativeBridgeDemo {

    public static final String TAG = "LN_DEMO";
    public static final int NATIVE_PORT = 29999;
    public static final int FORWARD_PORT = 28999;
    private static final String REQUEST = "NATIVE_TO_GUEST hello-from-native";
    private static final String EXPECTED_REPLY = "GUEST_ACK hello-from-native";
    private static final long WAIT_SECONDS = 300;

    private static volatile boolean started;

    private LinuxNativeBridgeDemo() {
    }

    /** 幂等：重复触发只跑一次。 */
    public static synchronized void start() {
        if (started) {
            Log.i(TAG, "demo already started");
            return;
        }
        started = true;
        Thread thread = new Thread(LinuxNativeBridgeDemo::run, "ln-native-demo");
        thread.setDaemon(true);
        thread.start();
    }

    private static void run() {
        CountDownLatch done = new CountDownLatch(2);
        AtomicReference<String> guestReply = new AtomicReference<>();
        AtomicReference<String> guestMessage = new AtomicReference<>();
        AtomicReference<String> error = new AtomicReference<>();

        Thread server = new Thread(
                () -> runServer(guestMessage, error, done), "ln-native-server");
        Thread client = new Thread(
                () -> runClient(guestReply, error, done), "ln-native-client");
        server.start();
        client.start();

        try {
            if (!done.await(WAIT_SECONDS + 30, TimeUnit.SECONDS)) {
                error.compareAndSet(null, "TIMEOUT waiting for both directions");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            error.compareAndSet(null, "INTERRUPTED");
        }

        boolean ok = error.get() == null
                && EXPECTED_REPLY.equals(guestReply.get())
                && guestMessage.get() != null
                && guestMessage.get().startsWith("GUEST_TO_NATIVE ");
        String json = ok
                ? "{\"ok\":true,\"nativeToGuest\":\"" + escape(guestReply.get())
                    + "\",\"guestToNative\":\"" + escape(guestMessage.get()) + "\"}"
                : "{\"ok\":false,\"error\":\"" + escape(String.valueOf(error.get()))
                    + "\",\"nativeToGuest\":\"" + escape(String.valueOf(guestReply.get()))
                    + "\",\"guestToNative\":\"" + escape(String.valueOf(guestMessage.get())) + "\"}";
        Log.i(TAG, "LN_DEMO_RESULT " + json);
    }

    /** 客机 -&gt; 原生：监听 loopback，等客机连过来。 */
    private static void runServer(AtomicReference<String> guestMessage,
                                  AtomicReference<String> error,
                                  CountDownLatch done) {
        ServerSocket server = null;
        try {
            server = new ServerSocket(NATIVE_PORT, 8, InetAddress.getByName("127.0.0.1"));
            server.setSoTimeout(1000);
            Log.i(TAG, "listening 127.0.0.1:" + NATIVE_PORT);
            long deadline = System.currentTimeMillis() + WAIT_SECONDS * 1000;
            while (System.currentTimeMillis() < deadline) {
                Socket socket;
                try {
                    socket = server.accept();
                } catch (SocketTimeoutException timeout) {
                    continue;
                }
                try (Socket client = socket) {
                    client.setSoTimeout(15000);
                    BufferedReader reader = new BufferedReader(
                            new InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8));
                    String line = reader.readLine();
                    if (line == null || !line.startsWith("GUEST_TO_NATIVE ")) {
                        // 可能是探活连接；继续等真正的客机消息。
                        continue;
                    }
                    guestMessage.set(line);
                    String ack = "NATIVE_ACK "
                            + line.replaceFirst("^GUEST_TO_NATIVE\\s*", "");
                    BufferedWriter writer = new BufferedWriter(
                            new OutputStreamWriter(client.getOutputStream(), StandardCharsets.UTF_8));
                    writer.write(ack + "\n");
                    writer.flush();
                    Log.i(TAG, "guest->native: " + line + "  =>  " + ack);
                    return;
                }
            }
            error.compareAndSet(null, "no GUEST_TO_NATIVE line within " + WAIT_SECONDS + "s");
        } catch (Exception e) {
            error.compareAndSet(null, "server: " + e);
        } finally {
            if (server != null) {
                try {
                    server.close();
                } catch (IOException ignored) {
                }
            }
            done.countDown();
        }
    }

    /** 原生 -&gt; 客机：连端口转发的宿主端口，重试到客机 agent 起来为止。 */
    private static void runClient(AtomicReference<String> guestReply,
                                  AtomicReference<String> error,
                                  CountDownLatch done) {
        long deadline = System.currentTimeMillis() + WAIT_SECONDS * 1000;
        while (System.currentTimeMillis() < deadline) {
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress("127.0.0.1", FORWARD_PORT), 1000);
                socket.setSoTimeout(15000);
                BufferedWriter writer = new BufferedWriter(
                        new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
                writer.write(REQUEST + "\n");
                writer.flush();
                BufferedReader reader = new BufferedReader(
                        new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                String reply = reader.readLine();
                if (EXPECTED_REPLY.equals(reply)) {
                    guestReply.set(reply);
                    Log.i(TAG, "native->guest: " + reply);
                    done.countDown();
                    return;
                }
                Log.i(TAG, "native->guest got no/other reply: " + reply);
            } catch (Exception e) {
                // 转发/客机 agent 还没起来：等 500ms 重试。
                try {
                    Thread.sleep(500);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        error.compareAndSet(null, "forward " + FORWARD_PORT
                + " / guest agent not ready within " + WAIT_SECONDS + "s");
        done.countDown();
    }

    private static String escape(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
