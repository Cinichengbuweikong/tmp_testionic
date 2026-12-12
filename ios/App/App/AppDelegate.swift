import UIKit
import Capacitor

@UIApplicationMain
class AppDelegate: UIResponder, UIApplicationDelegate {

    var window: UIWindow?

    func application(_ application: UIApplication, didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        // 演示「Linux 客机 <-> App 原生层」双向通信（CI 用 simctl launch ... --ln-demo 触发）。
        // 普通启动不跑，避免影响正常使用。环境变量是给不支持 argv 的启动方式留的兜底。
        if CommandLine.arguments.contains("--ln-demo")
            || ProcessInfo.processInfo.environment["LN_DEMO"] == "1" {
            LinuxNativeBridgeDemo.shared.start()
        }
        return true
    }

    func applicationWillResignActive(_ application: UIApplication) {
        // Sent when the application is about to move from active to inactive state. This can occur for certain types of temporary interruptions (such as an incoming phone call or SMS message) or when the user quits the application and it begins the transition to the background state.
        // Use this method to pause ongoing tasks, disable timers, and invalidate graphics rendering callbacks. Games should use this method to pause the game.
    }

    func applicationDidEnterBackground(_ application: UIApplication) {
        // Use this method to release shared resources, save user data, invalidate timers, and store enough application state information to restore your application to its current state in case it is terminated later.
        // If your application supports background execution, this method is called instead of applicationWillTerminate: when the user quits.
    }

    func applicationWillEnterForeground(_ application: UIApplication) {
        // Called as part of the transition from the background to the active state; here you can undo many of the changes made on entering the background.
    }

    func applicationDidBecomeActive(_ application: UIApplication) {
        // Restart any tasks that were paused (or not yet started) while the application was inactive. If the application was previously in the background, optionally refresh the user interface.
    }

    func applicationWillTerminate(_ application: UIApplication) {
        // Called when the application is about to terminate. Save data if appropriate. See also applicationDidEnterBackground:.
    }

    func application(_ application: UIApplication,
                     configurationForConnecting connectingSceneSession: UISceneSession,
                     options: UIScene.ConnectionOptions) -> UISceneConfiguration {
        let config = UISceneConfiguration(name: "Default Configuration",
                                          sessionRole: connectingSceneSession.role)
        config.delegateClass = SceneDelegate.self
        return config
    }
}

/**
 Linux 客机 <-> App 原生层 的双向 TCP 示例（iOS 版）。

 与 Android 的 `LinuxNativeBridgeDemo.java` 协议完全一致：
   - 原生监听 127.0.0.1:29999，等客机连过来 -> 回 `NATIVE_ACK ...`
   - 原生连 127.0.0.1:28999（插件端口转发 -> 客机 19999）-> 发 `NATIVE_TO_GUEST ...` -> 收 `GUEST_ACK ...`

 触发：`xcrun simctl launch ... com.myapp.testionic --ln-demo`。
 结果：stdout 里的 `LN_DEMO_RESULT {"ok":...}` 一行。
 */
final class LinuxNativeBridgeDemo {

    static let shared = LinuxNativeBridgeDemo()

    private let group = DispatchGroup()
    private let lock = NSLock()
    private var guestReply: String?
    private var guestMessage: String?
    private var errorText: String?
    private var started = false

    private init() {}

    func start() {
        // 对端提前关连接时，send() 在 Darwin 上可能触发 SIGPIPE 把 App 杀掉。
        // 这个示例是“尽力回复 ACK”的语义，忽略 SIGPIPE 更稳（写失败会返回 -1）。
        _ = signal(SIGPIPE, SIG_IGN)
        lock.lock()
        if started {
            lock.unlock()
            return
        }
        started = true
        lock.unlock()

        group.enter()
        DispatchQueue.global(qos: .userInitiated).async { [weak self] in
            self?.runServer()
            self?.group.leave()
        }
        group.enter()
        DispatchQueue.global(qos: .userInitiated).async { [weak self] in
            self?.runClient()
            self?.group.leave()
        }
        DispatchQueue.global(qos: .userInitiated).async { [weak self] in
            guard let self = self else { return }
            _ = self.group.wait(timeout: .now() + 300)
            self.report()
        }
    }

    // MARK: - 客机 -> 原生

    private func runServer() {
        let fd = socket(AF_INET, SOCK_STREAM, 0)
        if fd < 0 {
            setError("server socket: \(errno)")
            return
        }
        defer { close(fd) }

        var yes: Int32 = 1
        setsockopt(fd, SOL_SOCKET, SO_REUSEADDR, &yes, socklen_t(MemoryLayout<Int32>.size))

        var addr = sockaddr_in()
        addr.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
        addr.sin_family = sa_family_t(AF_INET)
        addr.sin_port = in_port_t(29999).bigEndian
        addr.sin_addr.s_addr = inet_addr("127.0.0.1")

        let bound = withUnsafePointer(to: &addr) { ptr in
            ptr.withMemoryRebound(to: sockaddr.self, capacity: 1) {
                bind(fd, $0, socklen_t(MemoryLayout<sockaddr_in>.size))
            }
        }
        if bound != 0 {
            setError("server bind: \(errno)")
            return
        }
        if listen(fd, 8) != 0 {
            setError("server listen: \(errno)")
            return
        }
        print("LN_DEMO listening 127.0.0.1:29999")
        fflush(stdout)

        let deadline = Date().addingTimeInterval(300)
        while Date() < deadline {
            var caddr = sockaddr_in()
            var clen = socklen_t(MemoryLayout<sockaddr_in>.size)
            let client = withUnsafeMutablePointer(to: &caddr) { ptr in
                ptr.withMemoryRebound(to: sockaddr.self, capacity: 1) {
                    accept(fd, $0, &clen)
                }
            }
            if client < 0 {
                if errno == EINTR { continue }
                break
            }
            var timeout = timeval(tv_sec: 15, tv_usec: 0)
            setsockopt(client, SOL_SOCKET, SO_RCVTIMEO, &timeout,
                       socklen_t(MemoryLayout<timeval>.size))
            if let line = readLine(client) {
                setGuestMessage(line)
                let ack = "NATIVE_ACK " + line.replacingOccurrences(
                    of: "^GUEST_TO_NATIVE\\s*", with: "", options: .regularExpression)
                _ = writeAll(client, ack + "\n")
                print("LN_DEMO guest->native: \(line) => \(ack)")
                fflush(stdout)
                close(client)
                return
            }
            close(client)
        }
        setError("server: no GUEST_TO_NATIVE line")
    }

    // MARK: - 原生 -> 客机

    private func runClient() {
        for _ in 0..<600 {
            let fd = socket(AF_INET, SOCK_STREAM, 0)
            if fd < 0 {
                setError("client socket: \(errno)")
                return
            }
            var addr = sockaddr_in()
            addr.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
            addr.sin_family = sa_family_t(AF_INET)
            addr.sin_port = in_port_t(28999).bigEndian
            addr.sin_addr.s_addr = inet_addr("127.0.0.1")
            let rc = withUnsafePointer(to: &addr) { ptr in
                ptr.withMemoryRebound(to: sockaddr.self, capacity: 1) {
                    connect(fd, $0, socklen_t(MemoryLayout<sockaddr_in>.size))
                }
            }
            if rc == 0 {
                var timeout = timeval(tv_sec: 15, tv_usec: 0)
                setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &timeout,
                           socklen_t(MemoryLayout<timeval>.size))
                if writeAll(fd, "NATIVE_TO_GUEST hello-from-native\n"),
                   let reply = readLine(fd) {
                    close(fd)
                    setGuestReply(reply)
                    print("LN_DEMO native->guest: \(reply)")
                    fflush(stdout)
                    return
                }
            }
            close(fd)
            Thread.sleep(forTimeInterval: 0.5)
        }
        setError("forward 28999 / guest agent not ready")
    }

    // MARK: - helpers

    private func readLine(_ fd: Int32) -> String? {
        var bytes: [UInt8] = []
        var byte: UInt8 = 0
        while bytes.count < 8192 {
            let n = recv(fd, &byte, 1, 0)
            if n <= 0 { break }
            if byte == 0x0A { break }
            if byte != 0x0D { bytes.append(byte) }
        }
        if bytes.isEmpty { return nil }
        return String(bytes: bytes, encoding: .utf8)
    }

    private func writeAll(_ fd: Int32, _ text: String) -> Bool {
        let data = Array(text.utf8)
        var offset = 0
        while offset < data.count {
            let n = data.withUnsafeBytes { raw -> Int in
                guard let base = raw.baseAddress else { return -1 }
                return send(fd, base.advanced(by: offset), data.count - offset, 0)
            }
            if n <= 0 { return false }
            offset += n
        }
        return true
    }

    private func setError(_ text: String) {
        lock.lock()
        if errorText == nil { errorText = text }
        lock.unlock()
    }

    private func setGuestReply(_ text: String) {
        lock.lock()
        guestReply = text
        lock.unlock()
    }

    private func setGuestMessage(_ text: String) {
        lock.lock()
        guestMessage = text
        lock.unlock()
    }

    private func report() {
        lock.lock()
        let reply = guestReply
        let message = guestMessage
        let error = errorText
        lock.unlock()

        let ok = error == nil
            && reply == "GUEST_ACK hello-from-native"
            && (message?.hasPrefix("GUEST_TO_NATIVE ") ?? false)
        let payload: [String: Any] = [
            "ok": ok,
            "nativeToGuest": reply ?? "",
            "guestToNative": message ?? "",
            "error": error ?? ""
        ]
        if let data = try? JSONSerialization.data(withJSONObject: payload),
           let json = String(data: data, encoding: .utf8) {
            print("LN_DEMO_RESULT \(json)")
        } else {
            print("LN_DEMO_RESULT {\"ok\":false,\"error\":\"json\"}")
        }
        fflush(stdout)
    }
}
