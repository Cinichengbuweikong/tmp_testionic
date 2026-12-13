import Capacitor
import Foundation
import Network

/// **HTTP 服务内核**（iOS，`NWListener` + `NWConnection` 手写 HTTP 实现）。
///
/// 静态文件服务（`StaticFileServer`）和 API 服务（`ApiServer`）各自持有一个实例，
/// 只负责"解析请求 → 交给 Handler → 写出响应"：
///
/// - 只支持 `Content-Length` 请求体（`Transfer-Encoding: chunked` 返回 411）；
/// - 每个连接只处理一个请求，响应后立即关闭（`Connection: close`）；
/// - 请求头 / 请求体 / 连接数都有上限；
/// - 默认只监听 loopback（`host` 传 `0.0.0.0` 才对外）。
///
/// 线程模型：连接解析都在 `queue` 串行队列上；解析完成后把**处理函数丢到全局并发队列**
/// （因为处理函数可能会阻塞等 JS 回应，不能占用串行队列，否则并发请求会被卡死）。
final class HttpServerCore {

    typealias Handler = (HttpRequest, HttpResponse) -> Void

    protocol Observer: AnyObject {
        func onRequestCompleted(request: HttpRequest?, response: HttpResponse, bytesSent: Int64, durationMs: Int64)
        func onError(_ message: String, _ error: Error?)
    }

    enum ServerError: Error, LocalizedError {
        case invalidPort(UInt16)
        case listenFailed(String)
        case startTimeout

        var errorDescription: String? {
            switch self {
            case .invalidPort(let port):
                return "invalid port \(port)"
            case .listenFailed(let message):
                return "listen failed: \(message)"
            case .startTimeout:
                return "listener did not become ready in time"
            }
        }
    }

    struct ProtocolError: Error {
        let status: Int
        let code: String
        let message: String
    }

    enum Limits {
        static let maxHeaderBytes = 32 * 1024
        static let maxHeaderLines = 64
        static let maxHeaderLine = 8192
        static let receiveTimeout: TimeInterval = 20
        static let startTimeout: TimeInterval = 5
        static let chunkSize = 64 * 1024
        /// `maxBodyBytes = 0`（不限制）时的硬上限：1 GiB，避免 `Int(contentLength)` 溢出 / OOM。
        static let maxBodyHardLimit = 1024 * 1024 * 1024
    }

    let name: String
    let host: String
    let requestedPort: UInt16
    let maxConnections: Int
    let maxBodyBytes: Int64

    private let handler: Handler
    private weak var observer: Observer?

    private let queue = DispatchQueue(label: "capacitor.localserver.http")
    private let startLock = NSLock()
    private let stateLock = NSLock()
    private let statsLock = NSLock()
    private let handlersLock = NSLock()
    private let slots: DispatchSemaphore

    private var connections: [HttpConnection] = []
    private var listener: NWListener?
    private var boundPort: UInt16 = 0
    private var running = false
    private var activeCount = 0
    private var requestCount: Int64 = 0

    init(
        name: String,
        host: String,
        port: UInt16,
        maxConnections: Int,
        maxBodyBytes: Int64,
        handler: @escaping Handler,
        observer: Observer?
    ) {
        self.name = name
        self.host = host
        self.requestedPort = port
        self.maxConnections = max(1, maxConnections)
        self.maxBodyBytes = maxBodyBytes
        self.handler = handler
        self.observer = observer
        self.slots = DispatchSemaphore(value: self.maxConnections)
    }

    // MARK: - 生命周期

    func start() throws -> UInt16 {
        startLock.lock()
        defer { startLock.unlock() }

        stateLock.lock()
        let currentPort = running ? boundPort : 0
        stateLock.unlock()
        if currentPort != 0 {
            return currentPort
        }

        let parameters = NWParameters.tcp
        parameters.allowLocalEndpointReuse = true
        if Self.isLoopbackHost(host) {
            #if !targetEnvironment(simulator)
            parameters.requiredInterfaceType = .loopback
            #endif
        }

        let newListener: NWListener
        do {
            if requestedPort == 0 {
                newListener = try NWListener(using: parameters)
            } else {
                guard let endpointPort = NWEndpoint.Port(rawValue: requestedPort) else {
                    throw ServerError.invalidPort(requestedPort)
                }
                newListener = try NWListener(using: parameters, on: endpointPort)
            }
        } catch {
            throw ServerError.listenFailed(String(describing: error))
        }

        let semaphore = DispatchSemaphore(value: 0)
        var assignedPort: UInt16 = 0
        var failure: String?

        newListener.stateUpdateHandler = { [weak newListener] state in
            switch state {
            case .ready:
                assignedPort = newListener?.port?.rawValue ?? 0
                semaphore.signal()
            case .failed(let error):
                failure = "\(error)"
                semaphore.signal()
            default:
                break
            }
        }
        newListener.newConnectionHandler = { [weak self] connection in
            guard let self = self else {
                connection.cancel()
                return
            }
            self.accept(connection)
        }
        newListener.start(queue: queue)

        if semaphore.wait(timeout: .now() + Limits.startTimeout) == .timedOut {
            newListener.cancel()
            throw ServerError.startTimeout
        }
        if let failure = failure {
            newListener.cancel()
            throw ServerError.listenFailed(failure)
        }
        if assignedPort == 0 {
            assignedPort = newListener.port?.rawValue ?? 0
        }
        if assignedPort == 0 {
            newListener.cancel()
            throw ServerError.listenFailed("listener did not report an assigned port")
        }

        stateLock.lock()
        self.listener = newListener
        self.boundPort = assignedPort
        self.running = true
        stateLock.unlock()
        CAPLog.print("[LocalServer] \(name) listening on \(host):\(assignedPort)")
        return assignedPort
    }

    func stop() {
        startLock.lock()
        defer { startLock.unlock() }

        stateLock.lock()
        let current = listener
        listener = nil
        running = false
        boundPort = 0
        stateLock.unlock()

        current?.cancel()

        handlersLock.lock()
        let pending = connections
        connections.removeAll()
        handlersLock.unlock()
        for connection in pending {
            connection.shutdown()
        }
        CAPLog.print("[LocalServer] \(name) stopped")
    }

    var isRunning: Bool {
        stateLock.lock()
        defer { stateLock.unlock() }
        return running
    }

    var port: UInt16 {
        stateLock.lock()
        defer { stateLock.unlock() }
        return running ? boundPort : 0
    }

    var activeConnections: Int {
        statsLock.lock()
        defer { statsLock.unlock() }
        return activeCount
    }

    var totalRequests: Int64 {
        statsLock.lock()
        defer { statsLock.unlock() }
        return requestCount
    }

    // MARK: - 连接

    private func accept(_ connection: NWConnection) {
        if Self.isLoopbackHost(host) {
            #if !targetEnvironment(simulator)
            guard case let .hostPort(remoteHost, _) = connection.endpoint else {
                connection.cancel()
                return
            }
            let remote = "\(remoteHost)".lowercased()
            if remote != "127.0.0.1" && remote != "::1" && remote != "localhost" {
                CAPLog.print("[LocalServer] reject non-loopback connection from \(remote)")
                connection.cancel()
                return
            }
            #endif
        }

        if slots.wait(timeout: .now()) != .success {
            connection.cancel()
            return
        }

        stateLock.lock()
        let alive = running
        stateLock.unlock()
        guard alive else {
            slots.signal()
            connection.cancel()
            return
        }

        statsLock.lock()
        activeCount += 1
        statsLock.unlock()

        let connectionHandler = HttpConnection(connection: connection, core: self, queue: queue)
        handlersLock.lock()
        connections.append(connectionHandler)
        handlersLock.unlock()
        connectionHandler.start()
    }

    fileprivate func unregister(_ connection: HttpConnection) {
        handlersLock.lock()
        connections.removeAll { $0 === connection }
        handlersLock.unlock()

        statsLock.lock()
        activeCount = max(0, activeCount - 1)
        statsLock.unlock()
        slots.signal()
    }

    // MARK: - 交给处理函数

    func handle(_ request: HttpRequest, _ response: HttpResponse) {
        handler(request, response)
    }

    func countRequest() {
        statsLock.lock()
        requestCount += 1
        statsLock.unlock()
    }

    func report(request: HttpRequest?, response: HttpResponse, bytesSent: Int64, durationMs: Int64) {
        guard let observer = observer else {
            return
        }
        observer.onRequestCompleted(request: request, response: response, bytesSent: bytesSent, durationMs: durationMs)
    }

    func reportError(_ message: String, _ error: Error?) {
        CAPLog.print("[LocalServer] \(name) \(message): \(error.map { String(describing: $0) } ?? "unknown")")
        observer?.onError(message, error)
    }

    static func isLoopbackHost(_ host: String) -> Bool {
        return host == "127.0.0.1" || host == "::1" || host == "localhost"
    }
}

// MARK: - 单个连接

private final class HttpConnection {

    private enum Phase {
        case headers
        case body
        case handling
        case done
    }

    private let connection: NWConnection
    private weak var core: HttpServerCore?
    private let queue: DispatchQueue

    private var phase: Phase = .headers
    private var headerData = Data()
    private var bodyExpected = 0
    private var bodyData = Data()
    private var method = ""
    private var target = ""
    private var path = "/"
    private var rawQuery = ""
    private var query: [String: String] = [:]
    private var headers: [String: String] = [:]
    private var remoteAddress = ""
    private var startedAt = Date()
    private var timeoutWork: DispatchWorkItem?

    private let finishLock = NSLock()
    private var finished = false

    init(connection: NWConnection, core: HttpServerCore, queue: DispatchQueue) {
        self.connection = connection
        self.core = core
        self.queue = queue
        self.remoteAddress = HttpConnection.remoteHost(of: connection)
    }

    func start() {
        startedAt = Date()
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

    func shutdown() {
        finish()
    }

    private var isFinished: Bool {
        finishLock.lock()
        defer { finishLock.unlock() }
        return finished
    }

    private func finish() {
        finishLock.lock()
        if finished {
            finishLock.unlock()
            return
        }
        finished = true
        let work = timeoutWork
        timeoutWork = nil
        finishLock.unlock()
        work?.cancel()
        connection.cancel()
        core?.unregister(self)
    }

    // MARK: - 超时

    private func armTimeout() {
        finishLock.lock()
        timeoutWork?.cancel()
        let work = DispatchWorkItem { [weak self] in
            guard let self = self, !self.isFinished else { return }
            guard self.phase == .headers || self.phase == .body else { return }
            self.phase = .done
            let response = HttpResponse()
            response.sendError(408, "E_REQUEST_TIMEOUT", "request timed out")
            self.writeResponse(request: nil, response: response, headOnly: false)
        }
        timeoutWork = work
        finishLock.unlock()
        queue.asyncAfter(deadline: .now() + HttpServerCore.Limits.receiveTimeout, execute: work)
    }

    private func disarmTimeout() {
        finishLock.lock()
        let work = timeoutWork
        timeoutWork = nil
        finishLock.unlock()
        work?.cancel()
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
                self.armTimeout()
                self.consume(data)
            }
            if isComplete {
                // 对端半关闭：请求还没收完就回 400（与 Android 端一致）；
                // 已经交给处理函数（.handling）时**不要**取消连接，否则响应写不回去。
                switch self.phase {
                case .headers:
                    self.fail(400, "E_BAD_REQUEST", "unexpected EOF in request headers")
                case .body:
                    self.fail(400, "E_BAD_BODY", "unexpected EOF in request body: \(self.bodyData.count)/\(self.bodyExpected)")
                case .handling, .done:
                    break
                }
                return
            }
            // 逗号分隔的 if 条件是"并且"，所以这里是 !finished && (headers || body)
            if !self.isFinished, self.phase == .headers || self.phase == .body {
                self.receiveMore()
            }
        }
    }

    private func consume(_ data: Data) {
        switch phase {
        case .headers:
            headerData.append(data)
            guard let headerEnd = headerData.range(of: Data("\r\n\r\n".utf8)) else {
                if headerData.count > HttpServerCore.Limits.maxHeaderBytes {
                    fail(431, "E_HEADERS_TOO_LARGE", "request headers too large")
                }
                return
            }
            let headerBytes = headerData.distance(from: headerData.startIndex, to: headerEnd.lowerBound)
            if headerBytes > HttpServerCore.Limits.maxHeaderBytes {
                fail(431, "E_HEADERS_TOO_LARGE", "request headers too large")
                return
            }
            let headerPart = headerData[..<headerEnd.lowerBound]
            let bodyPrefix = Data(headerData[headerEnd.upperBound...])
            headerData = Data()
            do {
                try parseHeaders(headerPart)
            } catch let error as HttpServerCore.ProtocolError {
                fail(error.status, error.code, error.message)
                return
            } catch {
                fail(400, "E_BAD_REQUEST", "malformed request")
                return
            }
            // 和 curl 的大请求体兼容：客户端发 Expect: 100-continue 时先回 100，再等 body
            if bodyExpected > 0,
               let expect = headers["expect"],
               expect.lowercased().contains("100-continue") {
                connection.send(
                    content: Data("HTTP/1.1 100 Continue\r\n\r\n".utf8),
                    completion: .contentProcessed { _ in }
                )
            }
            if Int64(bodyPrefix.count) > Int64(bodyExpected) {
                bodyData = Data(bodyPrefix.prefix(bodyExpected))
            } else {
                bodyData = bodyPrefix
            }
            if bodyData.count >= bodyExpected {
                dispatchRequest()
            } else {
                phase = .body
            }
        case .body:
            bodyData.append(data)
            if bodyData.count >= bodyExpected {
                dispatchRequest()
            }
        case .handling, .done:
            break
        }
    }

    private func fail(_ status: Int, _ code: String, _ message: String) {
        phase = .done
        let response = HttpResponse()
        response.sendError(status, code, message)
        writeResponse(request: nil, response: response, headOnly: false)
    }

    // MARK: - 解析

    private func parseHeaders(_ data: Data) throws {
        guard let text = String(data: data, encoding: .isoLatin1) else {
            throw HttpServerCore.ProtocolError(status: 400, code: "E_BAD_REQUEST", message: "invalid header encoding")
        }
        let lines = text.components(separatedBy: "\r\n")
        guard lines.count <= HttpServerCore.Limits.maxHeaderLines else {
            throw HttpServerCore.ProtocolError(status: 431, code: "E_HEADERS_TOO_LARGE", message: "too many headers")
        }
        for line in lines where line.utf8.count > HttpServerCore.Limits.maxHeaderLine {
            throw HttpServerCore.ProtocolError(status: 431, code: "E_HEADERS_TOO_LARGE", message: "header line too long")
        }
        guard let requestLine = lines.first else {
            throw HttpServerCore.ProtocolError(status: 400, code: "E_BAD_REQUEST", message: "empty request")
        }
        let parts = requestLine.split(separator: " ")
        guard parts.count >= 2 else {
            throw HttpServerCore.ProtocolError(status: 400, code: "E_BAD_REQUEST", message: "malformed request line")
        }
        method = String(parts[0]).uppercased()
        guard HttpConnection.isValidMethod(method) else {
            throw HttpServerCore.ProtocolError(status: 400, code: "E_BAD_REQUEST", message: "invalid method")
        }
        target = String(parts[1])

        var pathPart = target
        var queryPart = ""
        if let queryAt = target.firstIndex(of: "?") {
            pathPart = String(target[..<queryAt])
            queryPart = String(target[target.index(after: queryAt)...])
        }
        if pathPart.hasPrefix("http://") || pathPart.hasPrefix("https://"),
           let schemeRange = pathPart.range(of: "://"),
           let slash = pathPart[schemeRange.upperBound...].firstIndex(of: "/") {
            pathPart = String(pathPart[slash...])
        } else if pathPart.hasPrefix("http://") || pathPart.hasPrefix("https://") {
            pathPart = "/"
        }
        guard let decodedPath = HttpUtil.percentDecode(pathPart, plusAsSpace: false) else {
            throw HttpServerCore.ProtocolError(status: 400, code: "E_BAD_PATH", message: "invalid percent-encoding in path")
        }
        if decodedPath.isEmpty {
            path = "/"
        } else if decodedPath.hasPrefix("/") {
            path = decodedPath
        } else {
            path = "/" + decodedPath
        }
        rawQuery = queryPart
        query = HttpUtil.parseQuery(queryPart)

        var parsedHeaders: [String: String] = [:]
        for line in lines.dropFirst() {
            guard let colon = line.firstIndex(of: ":") else { continue }
            let name = String(line[..<colon]).trimmingCharacters(in: .whitespaces).lowercased()
            let value = String(line[line.index(after: colon)...]).trimmingCharacters(in: .whitespaces)
            if !name.isEmpty {
                parsedHeaders[name] = value
            }
        }
        headers = parsedHeaders

        if let transferEncoding = headers["transfer-encoding"] {
            let normalized = transferEncoding.trimmingCharacters(in: .whitespaces).lowercased()
            if !normalized.isEmpty && normalized != "identity" {
                throw HttpServerCore.ProtocolError(
                    status: 411,
                    code: "E_LENGTH_REQUIRED",
                    message: "chunked transfer-encoding is not supported; send Content-Length"
                )
            }
        }

        let rawLength = headers["content-length"]?.trimmingCharacters(in: .whitespaces) ?? ""
        var contentLength: Int64 = 0
        if !rawLength.isEmpty {
            guard let parsedLength = Int64(rawLength), parsedLength >= 0 else {
                throw HttpServerCore.ProtocolError(status: 400, code: "E_BAD_REQUEST", message: "invalid Content-Length")
            }
            contentLength = parsedLength
        }
        if let core = core, core.maxBodyBytes > 0, contentLength > core.maxBodyBytes {
            throw HttpServerCore.ProtocolError(
                status: 413,
                code: "E_PAYLOAD_TOO_LARGE",
                message: "payload too large: \(contentLength) > \(core.maxBodyBytes)"
            )
        }
        if contentLength > Int64(HttpServerCore.Limits.maxBodyHardLimit) {
            throw HttpServerCore.ProtocolError(status: 413, code: "E_PAYLOAD_TOO_LARGE", message: "payload too large")
        }
        bodyExpected = Int(contentLength)
    }

    private static func isValidMethod(_ method: String) -> Bool {
        if method.isEmpty || method.count > 16 {
            return false
        }
        for scalar in method.unicodeScalars {
            let value = scalar.value
            let isUpper = value >= 0x41 && value <= 0x5A
            if !isUpper && value != 0x2D && value != 0x5F {
                return false
            }
        }
        return true
    }

    private static func remoteHost(of connection: NWConnection) -> String {
        if case let .hostPort(host, _) = connection.endpoint {
            return "\(host)"
        }
        return ""
    }

    // MARK: - 处理

    private func dispatchRequest() {
        phase = .handling
        disarmTimeout()
        // 只取 Content-Length 声明的那部分：客户端多发/粘包时不要把多余字节算进请求体
        let body: Data
        if bodyExpected > 0 {
            body = bodyData.count > bodyExpected ? Data(bodyData.prefix(bodyExpected)) : bodyData
        } else {
            body = Data()
        }
        let request = HttpRequest(
            method: method,
            target: target,
            path: path,
            rawQuery: rawQuery,
            query: query,
            headers: headers,
            body: body,
            remoteAddress: remoteAddress,
            receivedAt: HttpUtil.nowMillis()
        )
        bodyData = Data()
        core?.countRequest()
        DispatchQueue.global(qos: .userInitiated).async { [weak self] in
            guard let self = self, let core = self.core else { return }
            let response = HttpResponse()
            core.handle(request, response)
            if !response.isSent {
                response.sendError(500, "E_NO_RESPONSE", "handler produced no response")
            }
            self.writeResponse(request: request, response: response, headOnly: request.isHead)
        }
    }

    // MARK: - 写出

    private func writeResponse(request: HttpRequest?, response: HttpResponse, headOnly: Bool) {
        let bodyForbidden = response.status == 204 || response.status == 304 || response.status < 200
        let headData = buildHead(response: response)
        let headBytes = Int64(headData.count)
        connection.send(content: headData, completion: .contentProcessed { [weak self] error in
            guard let self = self else { return }
            if error != nil {
                self.finish()
                return
            }
            if headOnly || bodyForbidden || response.bodyLength <= 0 {
                self.reportAndFinish(request: request, response: response, bytesSent: headBytes)
                return
            }
            if response.isFileMode, let url = response.fileURL {
                self.streamFile(
                    url: url,
                    offset: response.fileStart,
                    remaining: response.bodyLength,
                    request: request,
                    response: response,
                    bytesSent: headBytes
                )
            } else {
                let content = response.body
                self.connection.send(content: content, completion: .contentProcessed { [weak self] error in
                    guard let self = self else { return }
                    if error != nil {
                        self.finish()
                        return
                    }
                    self.reportAndFinish(
                        request: request,
                        response: response,
                        bytesSent: headBytes + Int64(content.count)
                    )
                })
            }
        })
    }

    private func streamFile(
        url: URL,
        offset: Int64,
        remaining: Int64,
        request: HttpRequest?,
        response: HttpResponse,
        bytesSent: Int64
    ) {
        guard remaining > 0 else {
            reportAndFinish(request: request, response: response, bytesSent: bytesSent)
            return
        }
        guard let handle = try? FileHandle(forReadingFrom: url) else {
            finish()
            return
        }
        do {
            try handle.seek(toOffset: UInt64(offset))
        } catch {
            try? handle.close()
            finish()
            return
        }
        let toRead = Int(min(Int64(HttpServerCore.Limits.chunkSize), remaining))
        let chunk = handle.readData(ofLength: toRead)
        try? handle.close()
        if chunk.isEmpty {
            reportAndFinish(request: request, response: response, bytesSent: bytesSent)
            return
        }
        connection.send(content: chunk, completion: .contentProcessed { [weak self] error in
            guard let self = self else { return }
            if error != nil {
                self.finish()
                return
            }
            self.streamFile(
                url: url,
                offset: offset + Int64(chunk.count),
                remaining: remaining - Int64(chunk.count),
                request: request,
                response: response,
                bytesSent: bytesSent + Int64(chunk.count)
            )
        })
    }

    private func buildHead(response: HttpResponse) -> Data {
        let bodyForbidden = response.status == 204 || response.status == 304 || response.status < 200
        let length = bodyForbidden ? 0 : response.bodyLength
        var text = "HTTP/1.1 \(response.status) \(HttpUtil.statusText(response.status))\r\n"
        text += "Date: \(HttpUtil.httpDate(Date()))\r\n"
        text += "Server: capacitor-local-server\r\n"
        text += "Connection: close\r\n"
        text += "Content-Length: \(length)\r\n"
        for header in response.headers {
            let lower = header.name.lowercased()
            if lower == "connection" || lower == "content-length" || lower == "transfer-encoding" || lower == "date" {
                continue
            }
            text += "\(header.name): \(header.value)\r\n"
        }
        text += "\r\n"
        return Data(text.utf8)
    }

    private func reportAndFinish(request: HttpRequest?, response: HttpResponse, bytesSent: Int64) {
        let durationMs = Int64(Date().timeIntervalSince(startedAt) * 1000)
        core?.report(request: request, response: response, bytesSent: bytesSent, durationMs: durationMs)
        finish()
    }
}
