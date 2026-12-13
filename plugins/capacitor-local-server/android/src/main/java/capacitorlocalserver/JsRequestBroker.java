package capacitorlocalserver;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * "原生等 JS 回应"的同步点。
 *
 * 每个转交给 JS 的请求在这里登记一个 {@link Pending}，工作线程阻塞在
 * {@link #await(String, long)}；`respondToRequest` 在插件线程调用 {@link #complete}。
 *
 * 超时 / 停服务的处理：
 * - 超时：从表里移除并记入"已过期"小表（记住原因），JS 之后再回应会得到
 *   `TIMED_OUT`（而不是含糊的 `UNKNOWN_REQUEST`）；
 * - 停服务：{@link #failAll(String)} 用失败结果唤醒所有等待者，让它们回 503。
 */
final class JsRequestBroker {

    /** JS 的回应（或失败原因）。 */
    static final class JsResponse {
        final int status;
        final Map<String, String> headers;
        final byte[] body;
        /** 非 null 表示这不是正常回应（`SERVER_STOPPED` / `CANCELLED`）。 */
        final String failure;

        private JsResponse(int status, Map<String, String> headers, byte[] body, String failure) {
            this.status = status;
            this.headers = headers == null ? Collections.<String, String>emptyMap() : headers;
            this.body = body == null ? new byte[0] : body;
            this.failure = failure;
        }

        static JsResponse ok(int status, Map<String, String> headers, byte[] body) {
            return new JsResponse(status, headers, body, null);
        }

        static JsResponse failure(String reason) {
            return new JsResponse(0, null, null, reason);
        }
    }

    private static final class Pending {
        final long createdAt = System.currentTimeMillis();
        final CountDownLatch latch = new CountDownLatch(1);
        JsResponse response;
        boolean done;

        void signal(JsResponse value) {
            this.response = value;
            this.done = true;
            latch.countDown();
        }
    }

    /** 记住最近一批"已经过期"的 requestId → 原因（容量有限，避免无限增长）。 */
    private static final int EXPIRED_MEMORY = 64;

    private final ConcurrentHashMap<String, Pending> pending = new ConcurrentHashMap<>();
    private final Object expiredLock = new Object();
    private final LinkedHashMap<String, String> expired = new LinkedHashMap<>();

    String newRequestId() {
        return "req-" + UUID.randomUUID().toString();
    }

    void register(String requestId) {
        pending.put(requestId, new Pending());
    }

    /**
     * 交付 JS 的回应。
     *
     * **注意：成功后不能立刻从 `pending` 删除**——等待方可能还没执行到 `await()`
     * （JS 在主线程回得很快时完全可能先发生），删早了会让 `await()` 误判成 `UNKNOWN_REQUEST`
     * 并回 503。这里只标记 done，由 `await()` 取走后再删。
     *
     * @return `null` = 成功；否则是失败原因（`UNKNOWN_REQUEST` / `TIMED_OUT` / `ALREADY_RESPONDED`）
     */
    String complete(String requestId, JsResponse response) {
        if (requestId == null || requestId.isEmpty()) {
            return "UNKNOWN_REQUEST";
        }
        Pending entry = pending.get(requestId);
        if (entry == null) {
            synchronized (expiredLock) {
                String reason = expired.get(requestId);
                return reason == null ? "UNKNOWN_REQUEST" : reason;
            }
        }
        synchronized (entry) {
            if (entry.done) {
                return "ALREADY_RESPONDED";
            }
            entry.signal(response);
        }
        return null;
    }

    /**
     * 等待 JS 回应。
     *
     * @return JS 的回应；`null` = 超时
     */
    JsResponse await(String requestId, long timeoutMs) throws InterruptedException {
        Pending entry = pending.get(requestId);
        if (entry == null) {
            return JsResponse.failure("UNKNOWN_REQUEST");
        }
        long waitMs = timeoutMs <= 0 ? 30_000L : timeoutMs;
        boolean signaled = entry.latch.await(waitMs, TimeUnit.MILLISECONDS);
        JsResponse result;
        synchronized (entry) {
            if (entry.done) {
                result = entry.response;
            } else if (!signaled) {
                entry.done = true;
                pending.remove(requestId);
                rememberExpired(requestId, "TIMED_OUT");
                return null;
            } else {
                // latch 已被 countDown，但 response 还在写：理论上不会发生（signal 在锁内）
                result = entry.response == null ? JsResponse.failure("UNKNOWN_REQUEST") : entry.response;
            }
        }
        pending.remove(requestId);
        // 让"拿到响应之后又重复 respond"能返回 ALREADY_RESPONDED 而不是 UNKNOWN_REQUEST
        rememberExpired(requestId, "ALREADY_RESPONDED");
        return result;
    }

    /** 丢弃一个不会被 `await()` 取走的 pending 项（交付失败 / 线程中断时用，避免泄漏）。 */
    void discard(String requestId) {
        if (requestId != null) {
            pending.remove(requestId);
        }
    }

    /** 让所有正在等待的请求立即拿到失败结果（停服务时调用）。 */
    void failAll(String reason) {
        for (Map.Entry<String, Pending> item : pending.entrySet()) {
            Pending entry = item.getValue();
            synchronized (entry) {
                if (!entry.done) {
                    entry.signal(JsResponse.failure(reason));
                }
            }
            pending.remove(item.getKey());
        }
    }

    int pendingCount() {
        return pending.size();
    }

    private void rememberExpired(String requestId, String reason) {
        synchronized (expiredLock) {
            expired.put(requestId, reason);
            while (expired.size() > EXPIRED_MEMORY) {
                String oldest = expired.keySet().iterator().next();
                expired.remove(oldest);
            }
        }
    }
}
