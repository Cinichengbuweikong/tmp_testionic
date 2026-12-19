package capacitorlocalserver;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 简单的访问控制（静态服务 / API 服务共用）。
 *
 * 判定顺序：
 * 1. **来源**：配了 `allowedOrigins` 就只放行这些 Origin；没有 `Origin` 头时看
 *    `allowMissingOrigin`（默认放行，方便 curl / 原生客户端）；
 * 2. **token**：`requireToken` 时必须带 `tokens` 里的某一个，从 `tokenHeader`
 *    （默认 `authorization`，支持 `Bearer x` / `Token x` / 裸值）或 `tokenQueryParam`
 *    （默认 `access_token`）读取。
 *
 * 目标是挡住"同设备上的其它 App / 局域网浏览器随手访问"，不是公网级鉴权。
 */
final class AccessControl {

    enum Decision {
        ALLOW,
        ORIGIN_DENIED,
        TOKEN_DENIED,
    }

    static final String DEFAULT_TOKEN_HEADER = "authorization";
    static final String DEFAULT_TOKEN_QUERY = "access_token";

    final List<String> allowedOrigins;
    final boolean requireToken;
    final Set<String> tokens;
    final String tokenHeader;
    final String tokenQueryParam;
    final boolean allowMissingOrigin;

    private AccessControl(
        List<String> allowedOrigins,
        boolean requireToken,
        Set<String> tokens,
        String tokenHeader,
        String tokenQueryParam,
        boolean allowMissingOrigin
    ) {
        this.allowedOrigins = allowedOrigins;
        this.requireToken = requireToken;
        this.tokens = tokens;
        this.tokenHeader = tokenHeader;
        this.tokenQueryParam = tokenQueryParam;
        this.allowMissingOrigin = allowMissingOrigin;
    }

    /** 允许一切来源（不传 `accessControl` 时的默认行为）。 */
    static AccessControl allowAll() {
        return new AccessControl(
            Collections.<String>emptyList(),
            false,
            Collections.<String>emptySet(),
            DEFAULT_TOKEN_HEADER,
            DEFAULT_TOKEN_QUERY,
            true
        );
    }

    /**
     * 构造。
     *
     * @throws IllegalArgumentException 配置矛盾（例如要求 token 但没给任何一个）
     */
    static AccessControl create(
        List<String> allowedOrigins,
        boolean requireToken,
        List<String> tokens,
        String tokenHeader,
        String tokenQueryParam,
        boolean allowMissingOrigin
    ) {
        List<String> origins = new ArrayList<>();
        if (allowedOrigins != null) {
            for (String origin : allowedOrigins) {
                String normalized = HttpUtil.normalizeOrigin(origin);
                if (!normalized.isEmpty() && isValidOrigin(normalized) && !origins.contains(normalized)) {
                    origins.add(normalized);
                }
            }
        }
        Set<String> tokenSet = new LinkedHashSet<>();
        if (tokens != null) {
            for (String token : tokens) {
                if (token != null && !token.isEmpty()) {
                    tokenSet.add(token);
                }
            }
        }
        if (requireToken && tokenSet.isEmpty()) {
            throw new IllegalArgumentException("E_INVALID_ACCESS_CONTROL: requireToken needs at least one token");
        }
        String header = tokenHeader == null || tokenHeader.trim().isEmpty()
            ? DEFAULT_TOKEN_HEADER
            : tokenHeader.trim().toLowerCase(Locale.ROOT);
        String queryParam = tokenQueryParam == null ? DEFAULT_TOKEN_QUERY : tokenQueryParam.trim();
        return new AccessControl(
            Collections.unmodifiableList(origins),
            requireToken,
            Collections.unmodifiableSet(tokenSet),
            header,
            queryParam,
            allowMissingOrigin
        );
    }

    private static boolean isValidOrigin(String origin) {
        if (origin.length() > 512) {
            return false;
        }
        return origin.indexOf('\r') < 0 && origin.indexOf('\n') < 0;
    }

    Decision check(HttpRequest request) {
        return check(request.headers, request.query);
    }

    /** WebSocket 握手等"没有 HttpRequest"的场景：headers 键必须小写，query 已解码。 */
    Decision check(java.util.Map<String, String> headers, java.util.Map<String, String> query) {
        String origin = headers.get("origin");
        if (origin != null && !origin.trim().isEmpty()) {
            if (!isOriginAllowed(origin)) {
                return Decision.ORIGIN_DENIED;
            }
        } else if (!allowMissingOrigin) {
            return Decision.ORIGIN_DENIED;
        }
        if (requireToken && !hasValidToken(headers, query)) {
            return Decision.TOKEN_DENIED;
        }
        return Decision.ALLOW;
    }

    boolean isOriginAllowed(String origin) {
        String normalized = HttpUtil.normalizeOrigin(origin);
        if (normalized.isEmpty()) {
            return false;
        }
        if (allowedOrigins.isEmpty()) {
            return true;
        }
        return allowedOrigins.contains(normalized);
    }

    /** 需要回显的 `Access-Control-Allow-Origin`（`null` = 不回）。 */
    String corsOrigin(String origin) {
        if (origin == null || origin.trim().isEmpty()) {
            return null;
        }
        return isOriginAllowed(origin) ? origin.trim() : null;
    }

    private boolean hasValidToken(java.util.Map<String, String> headers, java.util.Map<String, String> query) {
        String fromHeader = headers.get(tokenHeader);
        if (fromHeader != null && matchesToken(stripScheme(fromHeader))) {
            return true;
        }
        if (!tokenQueryParam.isEmpty()) {
            String fromQuery = query.get(tokenQueryParam);
            if (fromQuery != null && matchesToken(fromQuery.trim())) {
                return true;
            }
        }
        return false;
    }

    private boolean matchesToken(String candidate) {
        if (candidate == null || candidate.isEmpty()) {
            return false;
        }
        byte[] candidateBytes = candidate.getBytes(StandardCharsets.UTF_8);
        boolean matched = false;
        for (String token : tokens) {
            // 常量时间比较，避免按字节泄露；不能提前 return，否则又变成可变时间
            if (MessageDigest.isEqual(candidateBytes, token.getBytes(StandardCharsets.UTF_8))) {
                matched = true;
            }
        }
        return matched;
    }

    /** 去掉 `Bearer ` / `Token ` 前缀（大小写不敏感）。 */
    private static String stripScheme(String value) {
        String trimmed = value.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.startsWith("bearer ")) {
            return trimmed.substring(7).trim();
        }
        if (lower.startsWith("token ")) {
            return trimmed.substring(6).trim();
        }
        return trimmed;
    }
}
