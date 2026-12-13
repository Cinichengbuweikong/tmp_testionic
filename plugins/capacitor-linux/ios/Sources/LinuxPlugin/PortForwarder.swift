import Foundation
import Network

/// 一条宿主机 `127.0.0.1:hostPort` → 客户机 `127.0.0.1:guestPort` 的 TCP 代理。
///
/// ## 为什么 iOS 需要“代理”而不是直接改 iSH
///
/// iSH 的客户机 socket 最终是宿主 socket（`fs/sock.c` 直接调用 Darwin `socket/bind/listen`），
/// 所以客户机服务**本来**就能被宿主 `127.0.0.1:<guestPort>` 访问。但产品需要：
///
/// 1. 允许宿主端口和客户机端口不同（比如 guest :80 → host :28080）；
/// 2. 能显式 `enable/disable/remove`，而不是让每个 guest 服务永久暴露；
/// 3. 只绑 loopback，不把服务暴露到局域网；
/// 4. 在 guest 服务还没启动/已退出时，宿主连接能干净地失败，而不是被 iSH 内部状态影响。
///
/// 因此这里在宿主侧再起一个 TCP listener，把连接桥接到 guest 的 loopback 端口。
/// 它不是 iSH 的 port forward，也不修改 guest 网络栈——只是 App 进程内的一个代理。
///
/// ## 线程/生命周期约束
///
/// - 所有 listener/connection 状态都只在 `queue` 上读写；
/// - `start()` 会等 listener 真正 `.ready`（或失败）才返回，避免“API 说成功但端口没监听”；
/// - `stop()` 会取消 listener 和所有已建立的连接；
/// - 连接是双向字节流，任一方向 EOF/错误就关闭整对，避免半关闭连接泄漏；
/// - 只支持 TCP；UDP 需要另做数据报代理，当前 API 不支持；
/// - 只绑定 `127.0.0.1`，不要改成 `.any`，否则会把 guest 服务暴露到局域网。
final class PortForwarder {
    let hostPort: UInt16
    let guestPort: UInt16

    private let queue = DispatchQueue(label: "capacitorlinux.forward")
    private var listener: NWListener?
    private var pairs: [ObjectIdentifier: (NWConnection, NWConnection)] = [:]
    private var started = false
    /// `.cancelled` 状态回调：stop() 用它等端口真正释放后再返回，避免紧接 bind 同一端口。
    private var cancelledSignal: (() -> Void)?
    /// `isRunning` 用锁保护，**不能**用 queue.sync：如果从 queue 内部（状态回调）调用会死锁。
    private let stateLock = NSLock()
    private var runningFlag = false
    /// start() 的失败原因由监听回调写入、调用线程读取，需要加锁（否则是数据竞争）。
    private var startFailure: Error?

    /// 监听/连接失败时回调（在内部队列上）。
    var onError: ((String) -> Void)?

    init(hostPort: UInt16, guestPort: UInt16) {
        self.hostPort = hostPort
        self.guestPort = guestPort
    }

    var isRunning: Bool {
        stateLock.lock()
        defer { stateLock.unlock() }
        return runningFlag
    }

    /// 启动 listener，并等待它进入 `.ready`。失败/超时会清理 listener 后抛出。
    /// 这里不能只调用 `listener.start()` 就返回：端口被占用时失败是异步的，
    /// 如果立即 resolve，JS 会以为转发已生效。
    func start() throws {
        guard let localPort = NWEndpoint.Port(rawValue: hostPort),
              let remotePort = NWEndpoint.Port(rawValue: guestPort) else {
            throw NSError(domain: "LinuxPortForward", code: 1, userInfo: [
                NSLocalizedDescriptionKey: "INVALID_PORT: hostPort/guestPort 必须在 1..65535"
            ])
        }
        let ready = DispatchSemaphore(value: 0)
        try queue.sync {
            if started { ready.signal(); return }
            let parameters = NWParameters.tcp
            // 只监听 loopback，避免把 guest 服务暴露到局域网。
            parameters.requiredLocalEndpoint = .hostPort(host: "127.0.0.1", port: localPort)
            // 替换同 hostPort 规则时 listener.cancel() 是异步释放；允许 reuse 避免
            // 已建立连接处于 TIME_WAIT 时重新 bind 撞 EADDRINUSE。
            parameters.allowLocalEndpointReuse = true
            let listener = try NWListener(using: parameters)
            listener.stateUpdateHandler = { [weak self] state in
                guard let self else { return }
                switch state {
                case .ready:
                    ready.signal()
                case .failed(let error):
                    self.stateLock.lock()
                    self.startFailure = error
                    self.stateLock.unlock()
                    self.onError?("PORT_FORWARD_LISTEN_FAILED: \(error.localizedDescription)")
                    self.stopLocked()
                    ready.signal()
                case .cancelled:
                    self.started = false
                    self.cancelledSignal?()
                    self.cancelledSignal = nil
                default:
                    break
                }
            }
            listener.newConnectionHandler = { [weak self] connection in
                self?.accept(connection, localPort: localPort, remotePort: remotePort)
            }
            listener.start(queue: queue)
            self.listener = listener
            started = true
            stateLock.lock()
            runningFlag = true
            stateLock.unlock()
        }
        if ready.wait(timeout: .now() + 2) == .timedOut {
            stop()
            throw NSError(domain: "LinuxPortForward", code: 2, userInfo: [
                NSLocalizedDescriptionKey: "PORT_FORWARD_TIMEOUT: 端口 \(hostPort) 2s 内未就绪"
            ])
        }
        stateLock.lock()
        let failure = startFailure
        startFailure = nil
        stateLock.unlock()
        if let failure = failure {
            stop()
            throw failure
        }
    }

    /// 停止 listener 并关闭所有连接。可从主线程调用；内部用 queue.sync 串行化。
    /// QEMU 侧 stop 会直接杀 VM，iOS 侧必须显式 cancel，否则 listener 会一直占着端口。
    func stop() {
        // 不能只在 queue.sync 里 cancel 就返回：cancel 的 .cancelled 是异步派发的，
        // 调用方（替换同 hostPort 规则）紧接着 bind 会撞上 EADDRINUSE。
        // 这里等最多 1s，确保 listener 真正进入 cancelled。
        let released = DispatchSemaphore(value: 0)
        queue.async { [weak self] in
            guard let self else {
                released.signal()
                return
            }
            self.cancelledSignal = { released.signal() }
            let hadListener = self.listener != nil
            self.stopLocked()
            if !hadListener {
                self.cancelledSignal = nil
                released.signal()
            }
        }
        _ = released.wait(timeout: .now() + 1)
        queue.sync {
            self.cancelledSignal = nil
        }
    }

    private func stopLocked() {
        listener?.cancel()
        listener = nil
        for (client, server) in pairs.values {
            client.cancel()
            server.cancel()
        }
        pairs.removeAll()
        started = false
        stateLock.lock()
        runningFlag = false
        stateLock.unlock()
    }

    // MARK: - 连接转发

    /// 新宿主连接：为它建一条到 guest 的 NWConnection，然后双向 pump。
    /// `pairs` 以 client 的 ObjectIdentifier 为 key，便于任一端关闭时一起清理。
    private func accept(_ client: NWConnection, localPort: NWEndpoint.Port, remotePort: NWEndpoint.Port) {
        let server = NWConnection(host: "127.0.0.1", port: remotePort, using: .tcp)
        let key = ObjectIdentifier(client)
        pairs[key] = (client, server)

        client.stateUpdateHandler = { [weak self] state in
            if case .failed = state {
                self?.closePair(key)
            }
        }
        server.stateUpdateHandler = { [weak self] state in
            if case .failed = state {
                self?.closePair(key)
            }
        }
        client.start(queue: queue)
        server.start(queue: queue)
        pump(from: client, to: server, key: key)
        pump(from: server, to: client, key: key)
    }

    /// 单方向搬运：读到数据就写给对端；EOF/错误时关闭整对连接。
    ///
    /// **背压**：只有 `send` 完成之后才继续 `receive`。之前是收到就立刻再读，
    /// 生产者快、消费者慢时会不停把数据堆进 Network.framework 的内存里。
    private func pump(from: NWConnection, to: NWConnection, key: ObjectIdentifier) {
        from.receive(minimumIncompleteLength: 1, maximumLength: 64 * 1024) { [weak self] data, _, isComplete, error in
            guard let self else { return }
            let finished = isComplete || error != nil
            guard let data = data, !data.isEmpty else {
                if finished {
                    self.closePair(key)
                } else {
                    self.pump(from: from, to: to, key: key)
                }
                return
            }
            to.send(content: data, completion: .contentProcessed { [weak self] sendError in
                guard let self else { return }
                if sendError != nil || finished {
                    self.closePair(key)
                    return
                }
                self.pump(from: from, to: to, key: key)
            })
        }
    }

    private func closePair(_ key: ObjectIdentifier) {
        guard let (client, server) = pairs.removeValue(forKey: key) else { return }
        client.cancel()
        server.cancel()
    }
}
