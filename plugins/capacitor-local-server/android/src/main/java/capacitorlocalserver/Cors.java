package capacitorlocalserver;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** CORS 响应头（两个服务共用，避免两端漂移）。 */
final class Cors {

    /** 没带 `Access-Control-Request-Headers` 时的默认允许列表。 */
    private static final String DEFAULT_ALLOW_HEADERS = "Authorization, Content-Type, Range, X-Requested-With";

    private Cors() {
    }

    /**
     * 按访问控制回显 CORS 头（`allowedOrigins` 为空时回显任何来源）。
     *
     * @param allowMethods      该服务支持的方法列表
     * @param requestedHeaders  浏览器预检带来的 `Access-Control-Request-Headers`（可为 null）；
     *                          会与默认列表合并 —— 否则浏览器带自定义头（例如 `X-Client-Tag`）
     *                          的真实请求会被预检挡掉
     */
    static void apply(
        HttpResponse response,
        AccessControl accessControl,
        String origin,
        String allowMethods,
        String requestedHeaders
    ) {
        if (accessControl == null) {
            return;
        }
        String allowed = accessControl.corsOrigin(origin);
        if (allowed == null) {
            return;
        }
        response.setHeaderIfAbsent("Access-Control-Allow-Origin", allowed);
        response.setHeaderIfAbsent("Vary", "Origin");
        response.setHeaderIfAbsent("Access-Control-Allow-Methods", allowMethods);
        response.setHeaderIfAbsent("Access-Control-Allow-Headers", mergeHeaders(DEFAULT_ALLOW_HEADERS, requestedHeaders));
        response.setHeaderIfAbsent("Access-Control-Max-Age", "600");
    }

    /**
     * 合并"默认允许头"和浏览器请求的头（大小写不敏感去重，保留原始写法的第一次出现）。
     */
    static String mergeHeaders(String defaults, String requested) {
        Map<String, String> ordered = new LinkedHashMap<>();
        collect(ordered, defaults);
        collect(ordered, requested);
        StringBuilder sb = new StringBuilder();
        for (String value : ordered.values()) {
            if (value.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(value);
        }
        return sb.toString();
    }

    private static void collect(Map<String, String> ordered, String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return;
        }
        for (String item : raw.split(",")) {
            String name = item.trim();
            if (name.isEmpty()) {
                continue;
            }
            // 头名不合法（含 CR/LF 等）时直接丢弃，避免把垃圾回显给客户端
            boolean valid = true;
            for (int i = 0; i < name.length(); i++) {
                char c = name.charAt(i);
                boolean ok = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '-' || c == '_';
                if (!ok) {
                    valid = false;
                    break;
                }
            }
            if (!valid) {
                continue;
            }
            String key = name.toLowerCase(Locale.ROOT);
            if (!ordered.containsKey(key)) {
                ordered.put(key, name);
            }
        }
    }
}
