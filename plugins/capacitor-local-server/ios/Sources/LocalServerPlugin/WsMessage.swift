import Foundation

/// 一条完整的 WebSocket 消息（已重组分片、已去掉帧头）。
struct WsMessage {
    /// 是否二进制帧（opcode 0x2）。
    let isBinary: Bool
    /// 文本帧的文本；二进制帧为 `nil`。
    let text: String?
    /// 消息原始字节（文本帧是其 UTF-8 字节）。
    let body: Data
    let receivedAt: Int64

    var bytes: Int {
        return body.count
    }

    var isText: Bool {
        return !isBinary
    }

    static func makeText(_ text: String, body: Data, receivedAt: Int64) -> WsMessage {
        return WsMessage(isBinary: false, text: text, body: body, receivedAt: receivedAt)
    }

    static func makeBinary(_ body: Data, receivedAt: Int64) -> WsMessage {
        return WsMessage(isBinary: true, text: nil, body: body, receivedAt: receivedAt)
    }
}
