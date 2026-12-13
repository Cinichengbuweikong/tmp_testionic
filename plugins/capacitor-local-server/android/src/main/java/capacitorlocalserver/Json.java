package capacitorlocalserver;

import java.util.Map;

/**
 * 极简 JSON 构造器（只用于 HTTP 响应体，不解析）。
 *
 * 为什么不用 `org.json.JSONObject`：这里的响应体都是我们自己拼的固定结构，
 * 一个小工具能避免受检异常、也能稳定控制字段顺序（调试时更好读）。
 */
final class Json {

    private Json() {
    }

    /** 已经是 JSON 的片段（不转义）。 */
    static final class Raw {
        final String value;

        Raw(String value) {
            this.value = value;
        }
    }

    static Raw raw(String json) {
        return new Raw(json);
    }

    /** JSON 字符串字面量（含引号）。 */
    static String quote(String value) {
        if (value == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder(value.length() + 16);
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                case '\b':
                    sb.append("\\b");
                    break;
                case '\f':
                    sb.append("\\f");
                    break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format(java.util.Locale.US, "\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
        return sb.toString();
    }

    /**
     * 构造 JSON 对象：`Json.object("ok", true, "count", 3)`。
     *
     * 值支持 `null` / `String` / `Number` / `Boolean` / {@link Raw} / {@link Map} / {@link Iterable}。
     */
    static String object(Object... keyValues) {
        if (keyValues.length % 2 != 0) {
            throw new IllegalArgumentException("Json.object() needs an even number of arguments");
        }
        StringBuilder sb = new StringBuilder();
        sb.append('{');
        for (int i = 0; i < keyValues.length; i += 2) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(quote(String.valueOf(keyValues[i])));
            sb.append(':');
            sb.append(value(keyValues[i + 1]));
        }
        sb.append('}');
        return sb.toString();
    }

    static String array(Iterable<?> items) {
        StringBuilder sb = new StringBuilder();
        sb.append('[');
        boolean first = true;
        for (Object item : items) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            sb.append(value(item));
        }
        sb.append(']');
        return sb.toString();
    }

    private static String value(Object raw) {
        if (raw == null) {
            return "null";
        }
        if (raw instanceof Raw) {
            return ((Raw) raw).value;
        }
        if (raw instanceof String) {
            return quote((String) raw);
        }
        if (raw instanceof Boolean) {
            return Boolean.TRUE.equals(raw) ? "true" : "false";
        }
        if (raw instanceof Number) {
            double d = ((Number) raw).doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) {
                return "null";
            }
            if (raw instanceof Double || raw instanceof Float) {
                return String.format(java.util.Locale.US, "%s", raw);
            }
            return String.valueOf(raw);
        }
        if (raw instanceof Map) {
            StringBuilder sb = new StringBuilder();
            sb.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) raw).entrySet()) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                sb.append(quote(String.valueOf(entry.getKey())));
                sb.append(':');
                sb.append(value(entry.getValue()));
            }
            sb.append('}');
            return sb.toString();
        }
        if (raw instanceof Iterable) {
            return array((Iterable<?>) raw);
        }
        return quote(String.valueOf(raw));
    }
}
