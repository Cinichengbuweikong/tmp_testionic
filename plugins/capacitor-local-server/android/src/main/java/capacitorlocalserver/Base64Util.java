package capacitorlocalserver;

import android.util.Base64;

/**
 * 严格 base64 解码（与 iOS 的 `Data(base64Encoded:)` 行为对齐）。
 *
 * 为什么不用 `Base64.decode(s, Base64.DEFAULT)` 直接解：Android 的解码器**很宽松**，
 * `"!!!"` 这种垃圾输入会被当成空内容而不是报错；iOS 的 `Data(base64Encoded:)` 会返回
 * `nil`。这会导致同一个非法请求在两端得到不同结果（Android `UNKNOWN_REQUEST` /
 * iOS `INVALID_BASE64`）。这里先做一遍格式校验，让两端语义一致。
 *
 * 规则：忽略空白；长度必须是 4 的倍数；只允许标准字母表 `A-Za-z0-9+/`；
 * `=` 只能出现在末尾且最多两个。
 */
final class Base64Util {

    private Base64Util() {
    }

    /**
     * @throws IllegalArgumentException 格式非法（调用方映射成 `INVALID_BASE64`）
     */
    static byte[] decodeStrict(String input) {
        if (input == null) {
            return new byte[0];
        }
        StringBuilder builder = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == ' ' || c == '\n' || c == '\r' || c == '\t') {
                continue;
            }
            builder.append(c);
        }
        String cleaned = builder.toString();
        if (cleaned.isEmpty()) {
            return new byte[0];
        }
        if (cleaned.length() % 4 != 0) {
            throw new IllegalArgumentException("INVALID_BASE64: length must be a multiple of 4");
        }
        int padding = 0;
        for (int i = 0; i < cleaned.length(); i++) {
            char c = cleaned.charAt(i);
            if (c == '=') {
                padding++;
                if (padding > 2 || i < cleaned.length() - 2) {
                    throw new IllegalArgumentException("INVALID_BASE64: bad padding");
                }
                continue;
            }
            boolean alphabet = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                || c == '+' || c == '/';
            if (!alphabet || padding > 0) {
                throw new IllegalArgumentException("INVALID_BASE64: bad character");
            }
        }
        return Base64.decode(cleaned, Base64.DEFAULT);
    }
}
