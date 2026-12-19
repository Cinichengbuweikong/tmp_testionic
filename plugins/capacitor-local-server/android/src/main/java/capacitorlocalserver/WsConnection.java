package capacitorlocalserver;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * 一个已升级的 WebSocket 连接（RFC 6455 子集，Android）。
 *
 * - **读**：{@link #receive()} 在工作线程里阻塞读下一条完整消息（自动处理分片、ping/pong、close）；
 * - **写**：{@link #sendText(String)} / {@link #sendBinary(byte[])} 线程安全（JS 的 `wsSend` 也会调用）；
 * - **转发 JS**：{@link #forwardToJs()} 阻塞把连接生命周期转成 `wsConnection` / `wsMessage` / `wsClose` 事件；
 * - 同一个连接只允许一个线程调用 `receive()`（通常是它自己的处理函数）。
 *
 * 协议细节：
 * - 客户端帧必须带 mask（RFC 要求，否则 1002）；服务端发出的帧不带 mask；
 * - 不允许保留位 / 未知 opcode / 控制帧分片 → 1002；
 * - 文本消息（含分片重组后）必须是合法 UTF-8，否则 1007；
 * - 消息超过 `maxMessageBytes` → 1009（一开始就拒绝，不会先分配大数组）。
 */
final class WsConnection {

    private final WebSocketServer server;
    private final Socket socket;
    private final InputStream in;
    private final OutputStream out;
    private final String id;
    private final WsRequest request;
    private final WsRoute route;

    private final Object writeLock = new Object();
    private final ByteArrayOutputStream assembled = new ByteArrayOutputStream();
    private int assembledOpcode = -1;

    private volatile boolean open = true;
    private volatile int closeCode = 1006;
    private volatile String closeReason = "";

    WsConnection(
        WebSocketServer server,
        Socket socket,
        InputStream in,
        OutputStream out,
        String id,
        WsRequest request,
        WsRoute route
    ) {
        this.server = server;
        this.socket = socket;
        this.in = in;
        this.out = out;
        this.id = id;
        this.request = request;
        this.route = route;
    }

    String id() {
        return id;
    }

    WsRequest request() {
        return request;
    }

    WsRoute route() {
        return route;
    }

    boolean isOpen() {
        return open;
    }

    /** 关闭时的 close code（正常关闭是 1000；异常断开是 1006；还没关闭时是 1006）。 */
    int closeCode() {
        return closeCode;
    }

    String closeReason() {
        return closeReason == null ? "" : closeReason;
    }

    // ---------------------------------------------------------------- 接收

    /**
     * 读下一条完整消息（阻塞）。
     *
     * @return 消息；连接关闭 / 协议错误 / 对端断开时返回 `null`（不会再抛出 IO 异常）
     */
    WsMessage receive() {
        try {
            return receiveLoop();
        } catch (IOException e) {
            synchronized (writeLock) {
                if (open) {
                    open = false;
                }
            }
            closeSocketQuietly();
            return null;
        }
    }

    private WsMessage receiveLoop() throws IOException {
        long limit = server.limitBytes();
        while (open) {
            int first = in.read();
            if (first < 0) {
                finishWithoutFrame();
                return null;
            }
            int second = in.read();
            if (second < 0) {
                finishWithoutFrame();
                return null;
            }
            boolean fin = (first & 0x80) != 0;
            int opcode = first & 0x0F;
            boolean masked = (second & 0x80) != 0;
            if ((first & 0x70) != 0) {
                failProtocol(1002, "reserved bits must be 0");
                return null;
            }
            if (!masked) {
                failProtocol(1002, "client frames must be masked");
                return null;
            }
            boolean control = (opcode & 0x08) != 0;
            if (opcode != 0x0 && opcode != 0x1 && opcode != 0x2 && opcode != 0x8 && opcode != 0x9 && opcode != 0xA) {
                failProtocol(1002, "unknown opcode " + opcode);
                return null;
            }
            long length = second & 0x7F;
            if (length == 126) {
                int hi = in.read();
                int lo = in.read();
                if (hi < 0 || lo < 0) {
                    finishWithoutFrame();
                    return null;
                }
                length = ((long) hi << 8) | lo;
            } else if (length == 127) {
                long value = 0;
                for (int i = 0; i < 8; i++) {
                    int b = in.read();
                    if (b < 0) {
                        finishWithoutFrame();
                        return null;
                    }
                    value = (value << 8) | (long) b;
                }
                if (value < 0) {
                    failProtocol(1002, "invalid frame length");
                    return null;
                }
                length = value;
            }
            if (control) {
                if (!fin) {
                    failProtocol(1002, "control frames must not be fragmented");
                    return null;
                }
                if (length > 125) {
                    failProtocol(1002, "control frame too large");
                    return null;
                }
            } else if (length > limit) {
                failProtocol(1009, "message too large");
                return null;
            }

            byte[] mask = new byte[4];
            readFully(mask);

            if (control) {
                byte[] payload = new byte[(int) length];
                readFully(payload);
                unmask(payload, mask);
                if (opcode == 0x9) {
                    // ping → pong（带同样的 payload）
                    synchronized (writeLock) {
                        if (!open) {
                            return null;
                        }
                        writeFrameLocked(0xA, payload);
                    }
                    continue;
                }
                if (opcode == 0xA) {
                    continue;
                }
                // close
                handleCloseFrame(payload);
                return null;
            }

            // ---- 数据帧 ----
            boolean startsMessage = opcode == 0x1 || opcode == 0x2;
            if (startsMessage) {
                if (assembledOpcode != -1) {
                    failProtocol(1002, "expected continuation frame");
                    return null;
                }
                if (!fin) {
                    assembledOpcode = opcode;
                    assembled.reset();
                }
            } else {
                if (assembledOpcode == -1) {
                    failProtocol(1002, "unexpected continuation frame");
                    return null;
                }
            }
            boolean singleComplete = startsMessage && fin;
            if (!singleComplete && (long) assembled.size() + length > limit) {
                failProtocol(1009, "message too large");
                return null;
            }
            byte[] payload = new byte[(int) length];
            readFully(payload);
            unmask(payload, mask);

            if (singleComplete) {
                return buildMessage(opcode, payload);
            }
            assembled.write(payload, 0, payload.length);
            if (!fin) {
                continue;
            }
            int messageOpcode = assembledOpcode;
            byte[] body = assembled.toByteArray();
            assembled.reset();
            assembledOpcode = -1;
            return buildMessage(messageOpcode, body);
        }
        return null;
    }

    private void readFully(byte[] buffer) throws IOException {
        int offset = 0;
        while (offset < buffer.length) {
            int n = in.read(buffer, offset, buffer.length - offset);
            if (n < 0) {
                throw new EOFException("unexpected EOF in WebSocket frame");
            }
            offset += n;
        }
    }

    private static void unmask(byte[] payload, byte[] mask) {
        for (int i = 0; i < payload.length; i++) {
            payload[i] ^= mask[i & 3];
        }
    }

    private WsMessage buildMessage(int opcode, byte[] body) {
        if (opcode == 0x1) {
            String text = decodeUtf8(body);
            if (text == null) {
                failProtocol(1007, "invalid UTF-8 in text message");
                return null;
            }
            server.recordMessageReceived(route);
            return WsMessage.text(text, body, System.currentTimeMillis());
        }
        server.recordMessageReceived(route);
        return WsMessage.binary(body, System.currentTimeMillis());
    }

    private static String decodeUtf8(byte[] bytes) {
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            return decoder.decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            return null;
        }
    }

    private void handleCloseFrame(byte[] payload) {
        if (payload.length == 1) {
            failProtocol(1002, "invalid close frame");
            return;
        }
        if (payload.length == 0) {
            synchronized (writeLock) {
                if (!open) {
                    return;
                }
                open = false;
                closeCode = 1005;
                closeReason = "";
                writeFrameLocked(0x8, new byte[0]);
            }
            closeSocketQuietly();
            return;
        }
        int code = ((payload[0] & 0xff) << 8) | (payload[1] & 0xff);
        if (!isValidCloseCode(code)) {
            failProtocol(1002, "invalid close code " + code);
            return;
        }
        String reason = decodeUtf8(Arrays.copyOfRange(payload, 2, payload.length));
        if (reason == null) {
            failProtocol(1007, "invalid UTF-8 in close reason");
            return;
        }
        synchronized (writeLock) {
            if (!open) {
                return;
            }
            open = false;
            closeCode = code;
            closeReason = reason;
            writeFrameLocked(0x8, payload);
        }
        closeSocketQuietly();
    }

    // ---------------------------------------------------------------- 发送 / 关闭

    /** 发一条文本消息。返回 `false` = 连接已关 / 超过 `maxMessageBytes` / 写失败。 */
    boolean sendText(String text) {
        String value = text == null ? "" : text;
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > server.limitBytes()) {
            return false;
        }
        synchronized (writeLock) {
            if (!open) {
                return false;
            }
            boolean ok = writeFrameLocked(0x1, bytes);
            if (ok) {
                server.recordMessageSent();
            }
            return ok;
        }
    }

    /** 发一条二进制消息。返回 `false` = 连接已关 / 超过 `maxMessageBytes` / 写失败。 */
    boolean sendBinary(byte[] data) {
        byte[] payload = data == null ? new byte[0] : data;
        if (payload.length > server.limitBytes()) {
            return false;
        }
        synchronized (writeLock) {
            if (!open) {
                return false;
            }
            boolean ok = writeFrameLocked(0x2, payload);
            if (ok) {
                server.recordMessageSent();
            }
            return ok;
        }
    }

    /**
     * 服务端主动关闭连接：发送 close 帧（带 code / reason）然后关闭 socket。
     *
     * 对端已经关闭 / 连接已关时什么都不做。reason 超过 123 字节会被安全地截断（不切断 UTF-8）。
     */
    void close(int code, String reason) {
        String safeReason = reason == null ? "" : reason;
        synchronized (writeLock) {
            if (!open) {
                return;
            }
            open = false;
            closeCode = code;
            closeReason = safeReason;
            try {
                writeFrameLocked(0x8, closePayload(code, safeReason));
            } catch (RuntimeException e) {
                // 例如主线程调用时的 NetworkOnMainThreadException：发送失败也必须把 socket 关掉
            }
        }
        closeSocketQuietly();
    }

    /** 不写 close 帧，直接标记关闭并关掉 socket（stop 的兜底路径用）。 */
    void forceCloseQuietly() {
        synchronized (writeLock) {
            open = false;
        }
        closeSocketQuietly();
    }

    private void failProtocol(int code, String reason) {
        close(code, reason);
    }

    private void finishWithoutFrame() {
        synchronized (writeLock) {
            if (open) {
                open = false;
            }
        }
        closeSocketQuietly();
    }

    /** 调用方必须在 `writeLock` 内调用。 */
    private boolean writeFrameLocked(int opcode, byte[] payload) {
        try {
            ByteArrayOutputStream frame = new ByteArrayOutputStream(payload.length + 10);
            frame.write(0x80 | (opcode & 0x0F)); // FIN + opcode（服务端帧不加 mask）
            int len = payload.length;
            if (len <= 125) {
                frame.write(len);
            } else if (len <= 65535) {
                frame.write(126);
                frame.write((len >> 8) & 0xFF);
                frame.write(len & 0xFF);
            } else {
                frame.write(127);
                for (int i = 7; i >= 0; i--) {
                    frame.write((int) ((long) len >> (8 * i)) & 0xFF);
                }
            }
            frame.write(payload, 0, payload.length);
            out.write(frame.toByteArray());
            out.flush();
            return true;
        } catch (IOException e) {
            open = false;
            return false;
        }
    }

    private void closeSocketQuietly() {
        // Linux（Android）上，另一个线程里的 read() 不会因为 socket.close() 就立刻返回；
        // 先 shutdownInput() 才能把阻塞在 receive() 的工作线程叫醒。
        try {
            socket.shutdownInput();
        } catch (IOException ignored) {
            // 已经关闭 / 没有连接时忽略
        }
        try {
            socket.close();
        } catch (IOException ignored) {
            // 忽略
        }
    }

    private static byte[] closePayload(int code, String reason) {
        byte[] reasonBytes = reason == null ? new byte[0] : reason.getBytes(StandardCharsets.UTF_8);
        if (reasonBytes.length > 123) {
            int len = 123;
            while (len > 0 && (reasonBytes[len] & 0xC0) == 0x80) {
                len--;
            }
            reasonBytes = Arrays.copyOf(reasonBytes, len);
        }
        byte[] payload = new byte[2 + reasonBytes.length];
        payload[0] = (byte) ((code >> 8) & 0xFF);
        payload[1] = (byte) (code & 0xFF);
        System.arraycopy(reasonBytes, 0, payload, 2, reasonBytes.length);
        return payload;
    }

    /** 合法的 close code：1000–1003、1007–1014、3000–4999（RFC 6455 + IANA 注册）。 */
    static boolean isValidCloseCode(int code) {
        return (code >= 1000 && code <= 1003)
            || (code >= 1007 && code <= 1014)
            || (code >= 3000 && code <= 4999);
    }

    // ---------------------------------------------------------------- 转发给 JS

    /**
     * 把这条连接的生命周期转交给 WebView 里的 JS：
     * `wsConnection` → 每条消息一个 `wsMessage` → 关闭时 `wsClose`（阻塞到连接关闭）。
     */
    void forwardToJs() {
        WebSocketServer.JsBridge bridge = server.bridge();
        if (bridge == null || !bridge.hasHandler()) {
            close(1011, "no wsConnection listener");
            return;
        }
        try {
            bridge.onOpen(this);
            WsMessage message;
            while ((message = receive()) != null) {
                bridge.onMessage(this, message);
            }
        } catch (Exception e) {
            server.recordFailure(route);
            close(1011, "forwarding error");
        } finally {
            try {
                bridge.onClose(this);
            } catch (Exception ignored) {
                // 观测 / 桥接回调不能影响连接清理
            }
        }
    }
}
