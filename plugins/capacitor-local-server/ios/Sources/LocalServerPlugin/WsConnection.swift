import Foundation
import Network

/// 一个已升级的 WebSocket 连接（RFC 6455 子集，iOS / Network.framework）。
///
/// - 握手在本对象里完成（积累到 `\r\n\r\n` → `server.processHandshake`）；
/// - **读**：`receive()` 在调用线程上阻塞，等分片重组后的完整消息；
/// - **写**：`sendText` / `sendBinary` 线程安全（JS 的 `wsSend` 也会调用）；
/// - **转发 JS**：`forwardToJs()` 阻塞把连接生命周期转成 `wsConnection` / `wsMessage` / `wsClose` 事件。
///
/// 线程模型：NWConnection 的 receive 回调在 server 的串行 `queue` 上（解析帧、入队消息）；
/// 处理函数跑在全局队列（可能阻塞在 `receive()`）；`send()` 线程安全且按调用顺序排队。
final class WsConnection {

    private enum Phase {
        case handshake
        case frames
        case done
    }

    private let server: WebSocketServer
    private let connection: NWConnection
    private let queue: DispatchQueue
    let id: String

    private(set) var request: WsRequest?
    private(set) var route: WsRoute?
    /// 是否已经 101 成功并登记进 server 的连接表（server 的 handlersLock 保护）。
    var upgraded = false

    private var phase: Phase = .handshake
    private var handshakeBuffer = Data()
    private var frameBuffer = Data()
    private var assembled = Data()
    private var assembledOpcode: Int = -1

    private let stateLock = NSLock()
    private var closed = false
    private var finished = false
    private var closeCodeValue: Int = 1006
    private var closeReasonValue: String = ""
    private var messages: [WsMessage] = []
    private var timeoutWork: DispatchWorkItem?
    private let messageSemaphore = DispatchSemaphore(value: 0)

    private let sendLock = NSLock()

    init(server: WebSocketServer, connection: NWConnection, queue: DispatchQueue) {
        self.server = server
        self.connection = connection
        self.queue = queue
        self.id = "ws-" + UUID().uuidString
    }

    // MARK: - 状态

    var isOpen: Bool {
        stateLock.lock()
        defer { stateLock.unlock() }
        return !closed
    }

    var closeCode: Int {
        stateLock.lock()
        defer { stateLock.unlock() }
        return closeCodeValue
    }

    var closeReason: String {
        stateLock.lock()
        defer { stateLock.unlock() }
        return closeReasonValue
    }

    private func setClosed(code: Int, reason: String) {
        stateLock.lock()
        closed = true
        closeCodeValue = code
        closeReasonValue = reason
        stateLock.unlock()
    }

    // MARK: - 启动 / 超时

    func start() {
        connection.stateUpdateHandler = { [weak self] state in
            guard let self = self else { return }
            switch state {
            case .ready:
                self.armTimeout()
                self.receiveMore()
            case .failed, .cancelled:
                self.finish()
            default:
                break
            }
        }
        connection.start(queue: queue)
    }

    private func armTimeout() {
        let work = DispatchWorkItem { [weak self] in
            guard let self = self else { return }
            if self.phase == .handshake {
                self.rejectHandshake(408, "E_REQUEST_TIMEOUT", "websocket handshake timed out", [:])
            }
        }
        stateLock.lock()
        timeoutWork?.cancel()
        timeoutWork = work
        stateLock.unlock()
        queue.asyncAfter(deadline: .now() + 20, execute: work)
    }

    private func disarmTimeout() {
        stateLock.lock()
        let work = timeoutWork
        timeoutWork = nil
        stateLock.unlock()
        work?.cancel()
    }

    private func finish() {
        stateLock.lock()
        if finished {
            stateLock.unlock()
            return
        }
        finished = true
        closed = true
        let work = timeoutWork
        timeoutWork = nil
        stateLock.unlock()
        work?.cancel()
        connection.cancel()
        messageSemaphore.signal()
        // 握手被拒 / 处理函数返回 / 对端关闭 都从这里统一释放连接表与信号量（幂等）。
        server.unregister(self)
    }

    // MARK: - 接收

    private func receiveMore() {
        connection.receive(minimumIncompleteLength: 1, maximumLength: 256 * 1024) { [weak self] data, _, isComplete, error in
            guard let self = self else { return }
            if error != nil {
                self.finish()
                return
            }
            if let data = data, !data.isEmpty {
                switch self.phase {
                case .handshake:
                    self.handshakeBuffer.append(data)
                    self.processHandshakeBuffer()
                case .frames:
                    self.frameBuffer.append(data)
                    self.processFrames()
                case .done:
                    return
                }
            }
            if isComplete {
                self.finish()
                return
            }
            if self.phase != .done && self.isOpen {
                self.receiveMore()
            }
        }
    }

    // MARK: - 握手

    private func processHandshakeBuffer() {
        guard let end = handshakeBuffer.range(of: Data("\r\n\r\n".utf8)) else {
            if handshakeBuffer.count > WebSocketServer.maxHandshakeBytes {
                rejectHandshake(431, "E_HEADERS_TOO_LARGE", "headers too large", [:])
            }
            return
        }
        if handshakeBuffer.distance(from: handshakeBuffer.startIndex, to: end.lowerBound) > WebSocketServer.maxHandshakeBytes {
            rejectHandshake(431, "E_HEADERS_TOO_LARGE", "headers too large", [:])
            return
        }
        let headData = handshakeBuffer.subdata(in: handshakeBuffer.startIndex..<end.lowerBound)
        let rest = handshakeBuffer.subdata(in: end.upperBound..<handshakeBuffer.endIndex)
        handshakeBuffer = Data()

        guard let text = String(data: headData, encoding: .isoLatin1) else {
            rejectHandshake(400, "E_BAD_REQUEST", "invalid header encoding", [:])
            return
        }
        let lines = text.components(separatedBy: "\r\n")
        if lines.count > WebSocketServer.maxHeaderLines + 1 {
            rejectHandshake(431, "E_HEADERS_TOO_LARGE", "too many headers", [:])
            return
        }
        for line in lines where line.utf8.count > WebSocketServer.maxHeaderLine {
            rejectHandshake(431, "E_HEADERS_TOO_LARGE", "header line too long", [:])
            return
        }
        guard let requestLine = lines.first else {
            rejectHandshake(400, "E_BAD_REQUEST", "empty request line", [:])
            return
        }
        let parts = requestLine.split(separator: " ", omittingEmptySubsequences: true)
        guard parts.count >= 2 else {
            rejectHandshake(400, "E_BAD_REQUEST", "malformed request line", [:])
            return
        }
        let method = String(parts[0]).uppercased()
        let target = String(parts[1])
        let version = parts.count >= 3 ? String(parts[2]) : ""
        var headers: [String: String] = [:]
        for line in lines.dropFirst() {
            guard let colon = line.firstIndex(of: ":") else { continue }
            let name = String(line[..<colon]).trimmingCharacters(in: .whitespaces).lowercased()
            let value = String(line[line.index(after: colon)...]).trimmingCharacters(in: .whitespaces)
            if !name.isEmpty {
                headers[name] = value
            }
        }

        disarmTimeout()
        let outcome = server.processHandshake(
            method: method,
            target: target,
            version: version,
            headers: headers,
            remoteAddress: WsConnection.remoteHost(of: connection)
        )
        switch outcome {
        case .reject(let status, let code, let message, let extra):
            rejectHandshake(status, code, message, extra)
        case .accept(let route, let request, let key):
            self.route = route
            self.request = request
            phase = .frames
            if !rest.isEmpty {
                frameBuffer.append(rest)
            }
            let accept = WebSocketServer.wsAcceptKey(key) ?? ""
            let response = "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: \(accept)\r\n\r\n"
            connection.send(content: Data(response.utf8), completion: .contentProcessed { [weak self] error in
                guard let self = self else { return }
                if error != nil {
                    self.finish()
                    return
                }
                self.server.register(self)
                self.dispatchHandler()
            })
            processFrames()
        }
    }

    private func rejectHandshake(_ status: Int, _ code: String, _ message: String, _ extra: [String: String]) {
        guard phase == .handshake else { return }
        phase = .done
        disarmTimeout()
        let body = Json.object(["error": message, "code": code])
        var text = "HTTP/1.1 \(status) \(HttpUtil.statusText(status))\r\n"
        text += "Content-Type: application/json; charset=utf-8\r\n"
        text += "Content-Length: \(body.utf8.count)\r\n"
        text += "Connection: close\r\n"
        for (name, value) in extra {
            text += "\(name): \(value)\r\n"
        }
        text += "\r\n"
        text += body
        connection.send(content: Data(text.utf8), completion: .contentProcessed { [weak self] _ in self?.finish() })
        messageSemaphore.signal()
    }

    private func dispatchHandler() {
        guard let route = route, let request = request else { return }
        DispatchQueue.global(qos: .userInitiated).async { [weak self] in
            guard let self = self else { return }
            if route.isJsOnly {
                self.forwardToJs()
            } else {
                route.nativeHandler?(request, self)
            }
            if self.isOpen {
                self.close(code: 1000, reason: "handler returned")
            }
            self.server.unregister(self)
        }
    }

    private static func remoteHost(of connection: NWConnection) -> String {
        if case let .hostPort(host, _) = connection.endpoint {
            return "\(host)"
        }
        return ""
    }

    // MARK: - 帧解析

    private func processFrames() {
        let limit = server.effectiveMaxMessageBytes
        while phase == .frames && isOpen {
            let b = frameBuffer
            let count = b.count
            if count < 2 {
                return
            }
            let first = b[b.startIndex]
            let second = b[b.startIndex + 1]
            let fin = (first & 0x80) != 0
            let opcode = Int(first & 0x0F)
            let masked = (second & 0x80) != 0
            var length64: Int64 = Int64(second & 0x7F)
            var offset = 2
            if length64 == 126 {
                if count < 4 { return }
                length64 = Int64((Int(b[b.startIndex + 2]) << 8) | Int(b[b.startIndex + 3]))
                offset = 4
            } else if length64 == 127 {
                if count < 10 { return }
                var value: UInt64 = 0
                for i in 0..<8 {
                    value = (value << 8) | UInt64(b[b.startIndex + 2 + i])
                }
                if value > UInt64(Int64.max) {
                    close(code: 1002, reason: "invalid frame length")
                    return
                }
                length64 = Int64(value)
                offset = 10
            }
            if (first & 0x70) != 0 {
                close(code: 1002, reason: "reserved bits must be 0")
                return
            }
            if !masked {
                close(code: 1002, reason: "client frames must be masked")
                return
            }
            if opcode != 0 && opcode != 1 && opcode != 2 && opcode != 8 && opcode != 9 && opcode != 10 {
                close(code: 1002, reason: "unknown opcode")
                return
            }
            let control = (opcode & 0x08) != 0
            if control {
                if !fin {
                    close(code: 1002, reason: "control frames must not be fragmented")
                    return
                }
                if length64 > 125 {
                    close(code: 1002, reason: "control frame too large")
                    return
                }
            } else if length64 > limit {
                close(code: 1009, reason: "message too large")
                return
            }
            if count < offset + 4 {
                return
            }
            if length64 > Int64(count) {
                return
            }
            let length = Int(length64)
            if count < offset + 4 + length {
                return
            }
            let mask = [UInt8](b[(b.startIndex + offset)..<(b.startIndex + offset + 4)])
            var payload = [UInt8](b[(b.startIndex + offset + 4)..<(b.startIndex + offset + 4 + length)])
            for i in 0..<payload.count {
                payload[i] ^= mask[i & 3]
            }
            let consumed = offset + 4 + length
            frameBuffer = b.subdata(in: (b.startIndex + consumed)..<b.endIndex)
            let data = Data(payload)

            if control {
                if opcode == 9 {
                    // ping → pong（带同样的 payload）
                    _ = sendRaw(opcode: 0xA, payload: data)
                    continue
                }
                if opcode == 10 {
                    continue
                }
                handleCloseFrame(data)
                return
            }

            let startsMessage = opcode == 1 || opcode == 2
            if startsMessage {
                if assembledOpcode != -1 {
                    close(code: 1002, reason: "expected continuation frame")
                    return
                }
                if !fin {
                    assembledOpcode = opcode
                    assembled = Data()
                }
            } else {
                if assembledOpcode == -1 {
                    close(code: 1002, reason: "unexpected continuation frame")
                    return
                }
            }
            let singleComplete = startsMessage && fin
            if !singleComplete && Int64(assembled.count) + length64 > limit {
                close(code: 1009, reason: "message too large")
                return
            }
            if singleComplete {
                if !handleCompleteMessage(opcode: opcode, body: data) {
                    return
                }
                continue
            }
            assembled.append(data)
            if !fin {
                continue
            }
            let messageOpcode = assembledOpcode
            let body = assembled
            assembled = Data()
            assembledOpcode = -1
            if !handleCompleteMessage(opcode: messageOpcode, body: body) {
                return
            }
        }
    }

    /// 得到一条完整消息；返回 `false` 表示连接已关（不要继续处理）。
    private func handleCompleteMessage(opcode: Int, body: Data) -> Bool {
        if opcode == 1 {
            guard let text = String(data: body, encoding: .utf8) else {
                close(code: 1007, reason: "invalid UTF-8 in text message")
                return false
            }
            server.recordMessageReceived(route)
            enqueue(WsMessage.makeText(text, body: body, receivedAt: HttpUtil.nowMillis()))
            return true
        }
        server.recordMessageReceived(route)
        enqueue(WsMessage.makeBinary(body, receivedAt: HttpUtil.nowMillis()))
        return true
    }

    private func enqueue(_ message: WsMessage) {
        stateLock.lock()
        messages.append(message)
        stateLock.unlock()
        messageSemaphore.signal()
    }

    private func handleCloseFrame(_ payload: Data) {
        if payload.count == 1 {
            close(code: 1002, reason: "invalid close frame")
            return
        }
        if payload.isEmpty {
            setClosed(code: 1005, reason: "")
            sendCloseAndFinish(payload: Data())
            return
        }
        let bytes = [UInt8](payload)
        let code = (Int(bytes[0]) << 8) | Int(bytes[1])
        if !WsConnection.isValidCloseCode(code) {
            close(code: 1002, reason: "invalid close code")
            return
        }
        guard let reason = String(data: payload.subdata(in: 2..<payload.count), encoding: .utf8) else {
            close(code: 1007, reason: "invalid UTF-8 in close reason")
            return
        }
        setClosed(code: code, reason: reason)
        sendCloseAndFinish(payload: payload)
    }

    // MARK: - 发送

    @discardableResult
    func receive() -> WsMessage? {
        while true {
            stateLock.lock()
            if !messages.isEmpty {
                let message = messages.removeFirst()
                stateLock.unlock()
                return message
            }
            let isClosed = closed
            stateLock.unlock()
            if isClosed {
                return nil
            }
            messageSemaphore.wait()
        }
    }

    @discardableResult
    private func sendRaw(opcode: Int, payload: Data) -> Bool {
        sendLock.lock()
        defer { sendLock.unlock() }
        if !isOpen {
            return false
        }
        let frame = WsConnection.buildFrame(opcode: opcode, payload: payload)
        connection.send(content: frame, completion: .contentProcessed { _ in })
        return true
    }

    /// 发一条文本消息。返回 `false` = 连接已关 / 超过 `maxMessageBytes`。
    func sendText(_ text: String) -> Bool {
        let data = Data(text.utf8)
        if Int64(data.count) > server.effectiveMaxMessageBytes {
            return false
        }
        let ok = sendRaw(opcode: 0x1, payload: data)
        if ok {
            server.recordMessageSent()
        }
        return ok
    }

    /// 发一条二进制消息。返回 `false` = 连接已关 / 超过 `maxMessageBytes`。
    func sendBinary(_ data: Data) -> Bool {
        if Int64(data.count) > server.effectiveMaxMessageBytes {
            return false
        }
        let ok = sendRaw(opcode: 0x2, payload: data)
        if ok {
            server.recordMessageSent()
        }
        return ok
    }

    /// 服务端主动关闭连接：发送 close 帧（带 code / reason）然后取消连接。
    func close(code: Int, reason: String) {
        sendLock.lock()
        if !isOpen {
            sendLock.unlock()
            return
        }
        setClosed(code: code, reason: reason)
        let frame = WsConnection.buildFrame(opcode: 0x8, payload: WsConnection.closePayload(code: code, reason: reason))
        // 强引用 self：处理器线程在收到关闭信号后可能立刻 unregister 并释放本对象，
        // 如果 completion 只捕获 weak self，finish()/connection.cancel() 就永远不执行，连接会泄漏。
        connection.send(content: frame, completion: .contentProcessed { _ in self.finish() })
        sendLock.unlock()
        messageSemaphore.signal()
    }

    /// 不写 close 帧，直接标记关闭并取消连接（stop 时还在握手的连接用）。
    func abort() {
        stateLock.lock()
        closed = true
        stateLock.unlock()
        finish()
    }

    private func sendCloseAndFinish(payload: Data) {
        sendLock.lock()
        let frame = WsConnection.buildFrame(opcode: 0x8, payload: payload)
        connection.send(content: frame, completion: .contentProcessed { _ in self.finish() })
        sendLock.unlock()
        messageSemaphore.signal()
    }

    // MARK: - 帧编码 / close 工具

    static func buildFrame(opcode: Int, payload: Data) -> Data {
        var frame = Data()
        frame.append(0x80 | UInt8(opcode & 0x0F))
        let len = payload.count
        if len <= 125 {
            frame.append(UInt8(len))
        } else if len <= 65535 {
            frame.append(126)
            frame.append(UInt8((len >> 8) & 0xFF))
            frame.append(UInt8(len & 0xFF))
        } else {
            frame.append(127)
            var value = UInt64(len)
            for _ in 0..<8 {
                frame.append(UInt8((value >> 56) & 0xFF))
                value <<= 8
            }
        }
        frame.append(payload)
        return frame
    }

    static func closePayload(code: Int, reason: String) -> Data {
        var reasonBytes = Array(reason.utf8)
        if reasonBytes.count > 123 {
            var len = 123
            while len > 0 && (reasonBytes[len] & 0xC0) == 0x80 {
                len -= 1
            }
            reasonBytes = Array(reasonBytes.prefix(len))
        }
        var payload = Data()
        payload.append(UInt8((code >> 8) & 0xFF))
        payload.append(UInt8(code & 0xFF))
        payload.append(contentsOf: reasonBytes)
        return payload
    }

    /// 合法的 close code：1000–1003、1007–1014、3000–4999（RFC 6455 + IANA 注册）。
    static func isValidCloseCode(_ code: Int) -> Bool {
        return (code >= 1000 && code <= 1003)
            || (code >= 1007 && code <= 1014)
            || (code >= 3000 && code <= 4999)
    }

    // MARK: - 转发给 JS

    /// 把这条连接的生命周期转交给 WebView 里的 JS（阻塞到连接关闭）。
    func forwardToJs() {
        guard let bridge = server.bridge, bridge.hasHandler() else {
            close(code: 1011, reason: "no wsConnection listener")
            return
        }
        bridge.onOpen(self)
        defer { bridge.onClose(self) }
        while let message = receive() {
            bridge.onMessage(self, message)
        }
    }
}
