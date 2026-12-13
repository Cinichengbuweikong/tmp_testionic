package capacitorlocalserver;

/** 一条请求日志（插件把它转成 `requestLog` 事件）。 */
final class ServerLog {

    /** `static` 或 `api`。 */
    final String server;
    final String method;
    final String path;
    final String routeId;
    final String remoteAddress;
    final int status;
    final long bytes;
    final long durationMs;
    final boolean forwardedToJs;
    final long timestamp;

    ServerLog(
        String server,
        String method,
        String path,
        String routeId,
        String remoteAddress,
        int status,
        long bytes,
        long durationMs,
        boolean forwardedToJs
    ) {
        this.server = server;
        this.method = method == null ? "" : method;
        this.path = path == null ? "" : path;
        this.routeId = routeId == null ? "" : routeId;
        this.remoteAddress = remoteAddress == null ? "" : remoteAddress;
        this.status = status;
        this.bytes = bytes;
        this.durationMs = durationMs;
        this.forwardedToJs = forwardedToJs;
        this.timestamp = System.currentTimeMillis();
    }
}
