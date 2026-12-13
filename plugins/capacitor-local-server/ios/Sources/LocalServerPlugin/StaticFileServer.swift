import Capacitor
import Foundation

/// **静态文件服务**（iOS）。
///
/// 把一个**绝对路径目录**通过 HTTP 暴露出去：`GET` / `HEAD`、index 文件、可选目录列表、
/// 可选 SPA 回退、单段 `Range`（206）、可选访问控制。所有路径都会做标准化 + 软链解析校验，
/// 解析到根目录之外（含 `..`、指向外面的软链）一律 404。
final class StaticFileServer: HttpServerCore.Observer {

    /// 日志 / 错误回调。
    protocol Observer: AnyObject {
        func onRequestLog(_ entry: ServerLog)
        func onError(_ server: String, _ message: String, _ error: Error?)
    }

    /// 启动参数（由插件从 `CAPPluginCall` 解析后传入）。
    struct Options {
        var host = "127.0.0.1"
        var port: UInt16 = 0
        var maxConnections = 16
        var indexFiles = ["index.html"]
        var directoryListing = false
        var spaFallback = false
        var enableRange = true
        var showHidden = false
        var cacheControl = "no-store"
        var headers: [String: String] = [:]
        var accessControl = AccessControl.allowAll()
    }

    private let root: URL
    private let options: Options
    private weak var observer: Observer?
    private var core: HttpServerCore?
    private let bytesLock = NSLock()
    private var _bytesServed: Int64 = 0

    private(set) var startedAt: Int64 = 0

    init(root: URL, options: Options, observer: Observer?) {
        self.root = root
        self.options = options
        self.observer = observer
    }

    // MARK: - 生命周期

    func start() throws -> UInt16 {
        if let existing = core, existing.isRunning {
            return existing.port
        }
        let newCore = HttpServerCore(
            name: "local-server-static",
            host: options.host,
            port: options.port,
            maxConnections: options.maxConnections,
            maxBodyBytes: 1024 * 1024,
            handler: { [weak self] request, response in
                self?.handle(request, response)
            },
            observer: self
        )
        self.core = newCore
        let bound = try newCore.start()
        startedAt = HttpUtil.nowMillis()
        CAPLog.print("[LocalServer] static server started on \(options.host):\(bound) root=\(root.path)")
        return bound
    }

    func stop() {
        core?.stop()
        core = nil
        startedAt = 0
    }

    var isRunning: Bool {
        return core?.isRunning ?? false
    }

    var port: UInt16 {
        return core?.port ?? 0
    }

    var requests: Int64 {
        return core?.totalRequests ?? 0
    }

    var activeConnections: Int {
        return core?.activeConnections ?? 0
    }

    var bytesServed: Int64 {
        bytesLock.lock()
        defer { bytesLock.unlock() }
        return _bytesServed
    }

    var rootPath: String {
        return root.path
    }

    var currentOptions: Options {
        return options
    }

    // MARK: - 请求处理

    private func handle(_ request: HttpRequest, _ response: HttpResponse) {
        handleInternal(request, response)
        Cors.apply(
            response,
            options.accessControl,
            origin: request.header("origin"),
            allowMethods: "GET, HEAD, OPTIONS",
            requestedHeaders: request.header("access-control-request-headers")
        )
        for (name, value) in options.headers {
            response.setHeaderIfAbsent(name, value)
        }
    }

    private func handleInternal(_ request: HttpRequest, _ response: HttpResponse) {
        let origin = request.header("origin")

        if request.method == "OPTIONS" {
            if let origin = origin, !options.accessControl.isOriginAllowed(origin) {
                response.sendError(403, "E_ORIGIN_DENIED", "origin not allowed: \(origin)")
                return
            }
            response.empty(204)
            return
        }

        switch options.accessControl.check(request) {
        case .originDenied:
            response.sendError(403, "E_ORIGIN_DENIED", "origin not allowed: \(origin ?? "")")
            return
        case .tokenDenied:
            response.setHeader("WWW-Authenticate", "Bearer realm=\"capacitor-local-server\"")
            response.sendError(401, "E_UNAUTHORIZED", "missing or invalid token")
            return
        case .allow:
            break
        }

        let head = request.method == "HEAD"
        if !head && request.method != "GET" {
            response.setHeader("Allow", "GET, HEAD")
            response.sendError(405, "E_METHOD_NOT_ALLOWED", "static file server only supports GET / HEAD")
            return
        }

        let path = request.path
        if path.contains("\0") {
            response.sendError(400, "E_BAD_PATH", "invalid path")
            return
        }
        let segments = HttpUtil.segments(path)
        for segment in segments where segment == ".." {
            response.sendError(400, "E_BAD_PATH", "path traversal is not allowed")
            return
        }
        if !options.showHidden {
            for segment in segments where segment.hasPrefix(".") {
                response.sendError(404, "E_NOT_FOUND", "not found")
                return
            }
        }

        guard let target = resolve(segments) else {
            response.sendError(404, "E_NOT_FOUND", "not found")
            return
        }

        if isDirectory(target) {
            if !path.hasSuffix("/") {
                var location = HttpUtil.encodePath(path) + "/"
                if !request.rawQuery.isEmpty {
                    location += "?" + request.rawQuery
                }
                response.setStatus(302)
                response.setHeader("Location", location)
                response.empty(302)
                return
            }
            if let index = findIndex(target) {
                serveFile(index, request: request, response: response)
                return
            }
            if options.directoryListing {
                serveListing(target, path: path, response: response)
                return
            }
            response.sendError(404, "E_NOT_FOUND", "directory has no index file")
            return
        }

        if FileManager.default.fileExists(atPath: target.path) {
            serveFile(target, request: request, response: response)
            return
        }

        if options.spaFallback {
            let index = root.appendingPathComponent("index.html")
            if FileManager.default.fileExists(atPath: index.path) && isInsideRoot(index) {
                serveFile(index, request: request, response: response)
                return
            }
        }

        response.sendError(404, "E_NOT_FOUND", "file not found: \(path)")
    }

    // MARK: - 路径解析

    /// 把 URL 段解析成根目录下的 URL（标准化 + 软链解析后必须仍在根目录内）。
    private func resolve(_ segments: [String]) -> URL? {
        var candidate = root
        for segment in segments {
            candidate.appendPathComponent(segment)
        }
        let resolved = candidate.standardizedFileURL.resolvingSymlinksInPath()
        let rootResolved = root.standardizedFileURL.resolvingSymlinksInPath()
        if resolved.path == rootResolved.path || resolved.path.hasPrefix(rootResolved.path + "/") {
            return resolved
        }
        CAPLog.print("[LocalServer] rejected path outside root: \(resolved.path)")
        return nil
    }

    private func isDirectory(_ url: URL) -> Bool {
        var isDirectory: ObjCBool = false
        let exists = FileManager.default.fileExists(atPath: url.path, isDirectory: &isDirectory)
        return exists && isDirectory.boolValue
    }

    /// 判断文件解析软链后是否仍在根目录内（index / SPA 回退也要过这一关，防止根目录里的软链逃逸）。
    private func isInsideRoot(_ url: URL) -> Bool {
        let resolved = url.standardizedFileURL.resolvingSymlinksInPath()
        let rootResolved = root.standardizedFileURL.resolvingSymlinksInPath()
        return resolved.path == rootResolved.path || resolved.path.hasPrefix(rootResolved.path + "/")
    }

    private func findIndex(_ directory: URL) -> URL? {
        for name in options.indexFiles {
            let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
            // 只接受根目录下的纯文件名：不允许分隔符 / .. / NUL（避免通过 indexFiles 逃出根目录）
            if trimmed.isEmpty || trimmed == "." || trimmed == ".." || trimmed.contains("/")
                || trimmed.contains("\\") || trimmed.contains("\0") {
                continue
            }
            let candidate = directory.appendingPathComponent(trimmed)
            if FileManager.default.fileExists(atPath: candidate.path) && !isDirectory(candidate)
                && isInsideRoot(candidate) {
                return candidate
            }
        }
        return nil
    }

    // MARK: - 文件响应

    private func serveFile(_ file: URL, request: HttpRequest, response: HttpResponse) {
        // 不可读的文件按 404 处理（否则会在已经发出 200 头之后才发现打不开，客户端拿到空响应）
        guard FileManager.default.isReadableFile(atPath: file.path) else {
            response.sendError(404, "E_NOT_FOUND", "file is not readable")
            return
        }
        let size = HttpUtil.fileSize(file)
        var start: Int64 = 0
        var end: Int64 = size - 1
        var partial = false

        if options.enableRange && size > 0 {
            let range = HttpUtil.parseRange(request.header("range"), size: size)
            if range.requested {
                guard let parsed = range.range else {
                    response.setHeader("Content-Range", "bytes */\(size)")
                    response.sendError(416, "E_RANGE_NOT_SATISFIABLE", "invalid range")
                    return
                }
                start = parsed.start
                end = parsed.end
                partial = true
            }
        }

        response.setHeader("Content-Type", HttpUtil.mimeType(file.lastPathComponent))
        response.setHeader("Cache-Control", options.cacheControl)
        response.setHeader("Accept-Ranges", options.enableRange ? "bytes" : "none")
        if let attributes = try? FileManager.default.attributesOfItem(atPath: file.path),
           let modified = attributes[.modificationDate] as? Date {
            response.setHeader("Last-Modified", HttpUtil.httpDate(modified))
        }

        if partial {
            response.setStatus(206)
            response.setHeader("Content-Range", "bytes \(start)-\(end)/\(size)")
        }

        if size <= 0 {
            response.setStatus(partial ? 206 : 200)
            response.send(Data())
            return
        }
        response.sendFile(file, start: start, end: end)
    }

    // MARK: - 目录列表

    private func serveListing(_ directory: URL, path: String, response: HttpResponse) {
        let base = path.hasSuffix("/") ? path : path + "/"
        let fileManager = FileManager.default
        var entries: [URL] = []
        if let contents = try? fileManager.contentsOfDirectory(
            at: directory,
            includingPropertiesForKeys: [.isDirectoryKey],
            // 不要用 .skipsHiddenFiles：那会让 showHidden: true 在 iOS 上失效（Java 端由下面的过滤控制）
            options: []
        ) {
            entries = contents
        }
        entries.sort { lhs, rhs in
            let lhsDir = isDirectory(lhs)
            let rhsDir = isDirectory(rhs)
            if lhsDir != rhsDir {
                return lhsDir
            }
            return lhs.lastPathComponent.localizedCaseInsensitiveCompare(rhs.lastPathComponent) == .orderedAscending
        }

        var html = "<!doctype html><html><head><meta charset=\"utf-8\">"
        html += "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
        html += "<title>Index of \(HttpUtil.htmlEscape(path))</title>"
        html += "<style>body{font:15px/1.5 -apple-system,system-ui,sans-serif;margin:24px;color:#222}"
        html += "h1{font-size:16px;font-weight:600;word-break:break-all}ul{list-style:none;padding:0}"
        html += "li{padding:4px 0;border-bottom:1px solid #eee}a{color:#0b62d0;text-decoration:none}"
        html += "a:hover{text-decoration:underline}.size{color:#888;font-size:13px;margin-left:8px}"
        html += ".hint{margin-top:24px;color:#aaa;font-size:12px}</style></head><body>"
        html += "<h1>Index of \(HttpUtil.htmlEscape(path))</h1><ul>"
        if base != "/" {
            html += "<li><a href=\"../\">../</a></li>"
        }
        for entry in entries {
            if !options.showHidden && entry.lastPathComponent.hasPrefix(".") {
                continue
            }
            let isDir = isDirectory(entry)
            let name = entry.lastPathComponent + (isDir ? "/" : "")
            let href = HttpUtil.encodePath(base + name)
            html += "<li><a href=\"\(HttpUtil.htmlEscape(href))\">\(HttpUtil.htmlEscape(name))</a>"
            if !isDir {
                html += "<span class=\"size\">\(HttpUtil.humanSize(HttpUtil.fileSize(entry)))</span>"
            }
            html += "</li>"
        }
        html += "</ul><p class=\"hint\">capacitor-local-server</p></body></html>"
        response.setHeader("Cache-Control", "no-store")
        response.sendHtml(html)
    }

    // MARK: - 观测

    func onRequestCompleted(request: HttpRequest?, response: HttpResponse, bytesSent: Int64, durationMs: Int64) {
        // HEAD / 204 / 304 不发送 body，不要把这些响应里"声明长度"算进已服务字节数
        let bodySent = (request?.isHead == false)
            && response.status != 204 && response.status != 304 && response.status >= 200
        if bodySent && response.status < 400 {
            bytesLock.lock()
            _bytesServed += response.bodyLength
            bytesLock.unlock()
        }
        observer?.onRequestLog(
            ServerLog(
                server: "static",
                method: request?.method ?? "",
                path: request?.path ?? "",
                routeId: "",
                remoteAddress: request?.remoteAddress ?? "",
                status: response.status,
                bytes: bytesSent,
                durationMs: durationMs,
                forwardedToJs: false
            )
        )
    }

    func onError(_ message: String, _ error: Error?) {
        CAPLog.print("[LocalServer] static \(message): \(error.map { String(describing: $0) } ?? "unknown")")
        observer?.onError("static", message, error)
    }
}
