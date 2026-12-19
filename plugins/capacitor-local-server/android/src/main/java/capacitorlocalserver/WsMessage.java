package capacitorlocalserver;

/**
 * 一条完整的 WebSocket 消息（已重组分片、已去掉帧头）。
 */
final class WsMessage {

    private final boolean binary;
    private final String text;
    private final byte[] body;
    private final long receivedAt;

    private WsMessage(boolean binary, String text, byte[] body, long receivedAt) {
        this.binary = binary;
        this.text = text;
        this.body = body == null ? new byte[0] : body;
        this.receivedAt = receivedAt;
    }

    static WsMessage text(String text, byte[] body, long receivedAt) {
        return new WsMessage(false, text, body, receivedAt);
    }

    static WsMessage binary(byte[] body, long receivedAt) {
        return new WsMessage(true, null, body, receivedAt);
    }

    /** 是否二进制帧（`opcode 0x2`）。 */
    boolean isBinary() {
        return binary;
    }

    boolean isText() {
        return !binary;
    }

    /** 文本帧的文本；二进制帧返回 `null`。 */
    String text() {
        return text;
    }

    /** 消息原始字节（文本帧是它的 UTF-8 字节；二进制帧是原始内容）。永远非 null。 */
    byte[] body() {
        return body;
    }

    int bytes() {
        return body.length;
    }

    long receivedAt() {
        return receivedAt;
    }
}
