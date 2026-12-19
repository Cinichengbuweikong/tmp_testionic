package capacitorlocalserver;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 一次 WebSocket 握手请求（连接建立后传给原生处理函数 / JS 的 {@code wsConnection} 事件）。
 *
 * 只有握手时的信息；之后的每条消息见 {@link WsMessage}。
 */
final class WsRequest {

    final String method;
    final String path;
    /** 握手请求的原始 target（含查询串）。 */
    final String target;
    final Map<String, String> query;
    /** 请求头（名字全部小写，同名只保留最后一个）。 */
    final Map<String, String> headers;
    final String routeId;
    final String routePath;
    final Map<String, String> params;
    final String remoteAddress;
    final long connectedAt;

    WsRequest(
        String method,
        String path,
        String target,
        Map<String, String> query,
        Map<String, String> headers,
        String routeId,
        String routePath,
        Map<String, String> params,
        String remoteAddress,
        long connectedAt
    ) {
        this.method = method;
        this.path = path;
        this.target = target;
        this.query = query == null ? Collections.<String, String>emptyMap() : query;
        this.headers = headers == null ? Collections.<String, String>emptyMap() : headers;
        this.routeId = routeId;
        this.routePath = routePath;
        this.params = params == null ? Collections.<String, String>emptyMap() : params;
        this.remoteAddress = remoteAddress;
        this.connectedAt = connectedAt;
    }

    /** 握手用的 HTTP 方法（永远是 `GET`）。 */
    String method() {
        return method;
    }

    /** 实际请求路径（已解码）。 */
    String path() {
        return path;
    }

    /** 原始 target（含查询串）。 */
    String url() {
        return target;
    }

    /** 全部查询参数（重复键取第一个）。 */
    Map<String, String> query() {
        return query;
    }

    String query(String name) {
        return query.get(name);
    }

    /** 全部请求头（名字小写）。 */
    Map<String, String> headers() {
        return headers;
    }

    /** 大小写不敏感地读一个请求头；不存在返回 `null`。 */
    String header(String name) {
        if (name == null) {
            return null;
        }
        return headers.get(name.toLowerCase(Locale.ROOT));
    }

    /** 路径参数（`:param` 命中的部分）。 */
    Map<String, String> params() {
        return params;
    }

    String param(String name) {
        return params.get(name);
    }

    String routeId() {
        return routeId;
    }

    /** 命中的路由路径模式（例如 `/ws/chat/:room`）。 */
    String routePath() {
        return routePath;
    }

    String remoteAddress() {
        return remoteAddress;
    }

    /** 连接建立时间（epoch ms）。 */
    long connectedAt() {
        return connectedAt;
    }
}
