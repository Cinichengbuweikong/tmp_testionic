import Foundation
import Network

/// 一条宿主机 `127.0.0.1:hostPort` → 客户机 `127.0.0.1:guestPort` 的 TCP 代理。
///
/// 为什么 iOS 需要代理：iSH 的客户机 socket 直接落在宿主 socket 上，但用户往往希望
/// 用**另一个宿主端口**暴露服务（避免和宿主/其它 App 冲突），并且需要显式启停。
/// 这里用 `Network.framework` 在 loopback 上监听，再把连接转发到 guest 的 loopback 端口。
///
/// 只监听 127.0.0.1，不暴露到局域网；生命周期由 LinuxPlugin 管理。
final class PortForwarder {
    let hostPort: UInt16
    let guestPort: UInt16

    private let queue = DispatchQueue(label: "com.testionic.capinux.forward")
    private var listener: NWListener?
    private var pairs: [ObjectIdentifier: (NWConnection, NWConnection)] = [:]
    private var started = false

    /// 监听/连接失败时回调（在内部队列上）。
    var onError: ((String) -> Void)?

    init(hostPort: UInt16, guestPort: UInt16) {
        self.hostPort = hostPort
        self.guestPort = guestPort
    }

    var isRunning: Bool {
        queue.sync { started && listener != nil }
    }

    func start() throws {
        guard let localPort = NWEndpoint.Port(rawValue: hostPort),
              let remotePort = NWEndpoint.Port(rawValue: guestPort) else {
            throw NSError(domain: "LinuxPortForward", code: 1, userInfo: [
                NSLocalizedDescriptionKey: "INVALID_PORT: hostPort/guestPort 必须在 1..65535"
            ])
        }
        let ready = DispatchSemaphore(value: 0)
        var startError: Error?
        try queue.sync {
            if started { ready.signal(); return }
            let parameters = NWParameters.tcp
            // 只监听 loopback，避免把 guest 服务暴露到局域网。
            parameters.requiredLocalEndpoint = .hostPort(host: "127.0.0.1", port: localPort)
            let listener = try NWListener(using: parameters)
            listener.stateUpdateHandler = { [weak self] state in
                guard let self else { return }
                switch state {
                case .ready:
                    ready.signal()
                case .failed(let error):
                    startError = error
                    self.onError?("PORT_FORWARD_LISTEN_FAILED: \(error.localizedDescription)")
                    self.stopLocked()
                    ready.signal()
                case .cancelled:
                    self.started = false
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
        }
        if ready.wait(timeout: .now() + 2) == .timedOut {
            stop()
            throw NSError(domain: "LinuxPortForward", code: 2, userInfo: [
                NSLocalizedDescriptionKey: "PORT_FORWARD_TIMEOUT: 端口 \(hostPort) 2s 内未就绪"
            ])
        }
        if let startError = startError {
            stop()
            throw startError
        }
    }

    func stop() {
        queue.sync {
            stopLocked()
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
    }

    // MARK: - 连接转发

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

    private func pump(from: NWConnection, to: NWConnection, key: ObjectIdentifier) {
        from.receive(minimumIncompleteLength: 1, maximumLength: 64 * 1024) { [weak self] data, _, isComplete, error in
            guard let self else { return }
            if let data = data, !data.isEmpty {
                to.send(content: data, completion: .contentProcessed { _ in })
            }
            if isComplete || error != nil {
                self.closePair(key)
                return
            }
            self.pump(from: from, to: to, key: key)
        }
    }

    private func closePair(_ key: ObjectIdentifier) {
        guard let (client, server) = pairs.removeValue(forKey: key) else { return }
        client.cancel()
        server.cancel()
    }
}
