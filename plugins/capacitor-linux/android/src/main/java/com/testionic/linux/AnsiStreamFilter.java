package com.testionic.linux;

/**
 * 有状态的 ANSI / 控制字符过滤器（对应 iOS 的 AnsiStreamFilter）。
 *
 * <p>为什么不能按 chunk 做：终端控制序列（CSI/OSC）经常被 socket 读取切成两半，
 * 例如一个 chunk 以 {@code ESC [ 3} 结尾、下一个 chunk 才是 {@code 1m}。
 * 按 chunk 过滤会把前半截当普通字符输出，用户就看到 {@code [31m} 这种残留。
 *
 * <p>本类跨 chunk 保留状态：不完整的序列会被吞掉（丢弃），直到序列结束；
 * 下一块数据继续按当前状态解析。
 *
 * <p>保留 {@code \n} 和 {@code \t}；丢弃 {@code \r}、退格、BEL 以及其它控制字符。
 *
 * <p>线程安全：{@link #feed} 在串口 pump 线程调用，{@link #reset} 在 bridge/worker
 * 线程调用（start/restart），两者必须互斥，否则跨 chunk 的状态会被打断。
 *
 * <h3>状态机</h3>
 * <pre>
 *   NORMAL ──ESC──&gt; ESC ──'['──&gt; CSI ──final(0x40..0x7e)──&gt; NORMAL
 *                    ├──']'──&gt; OSC ──BEL──&gt; NORMAL
 *                    │            └──ESC──&gt; OSC_ESC ──'\'──&gt; NORMAL（ST 结尾）
 *                    └──其它──&gt; NORMAL（两字符转义，整段丢弃）
 * </pre>
 * 未完成的序列会被"挂起"（不输出），下一块数据接着解析 —— 这正是它存在的理由：
 * 无状态过滤遇到 `ESC[3` + `1m` 会把 `1m` 当普通文本漏出来。
 *
 * <h3>其它规则</h3>
 * <ul>
 *   <li>保留 `\n` 和 `\t`；丢弃 `\r`、退格、BEL 以及其它控制字符；</li>
 *   <li>exec 协议标记（0x1f … 0x1f）整段丢弃（旧协议遗留，保留以防串口里出现）；</li>
 *   <li>规则必须与 iOS 的 {@code AnsiStreamFilter.swift} 保持一致（同一套 UI 两端跑）。</li>
 * </ul>
 */
final class AnsiStreamFilter {
    private static final int NORMAL = 0;
    private static final int ESC = 1;
    private static final int CSI = 2;
    private static final int OSC = 3;
    private static final int OSC_ESC = 4;

    private int state = NORMAL;

    /** 清空状态（VM 重启 / 换流时调用）。 */
    synchronized void reset() {
        state = NORMAL;
    }

    /** 喂一块数据，返回应该显示给用户的文本（可能为空串）。 */
    synchronized String feed(String chunk) {
        if (chunk == null || chunk.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder(chunk.length());
        int i = 0;
        while (i < chunk.length()) {
            char c = chunk.charAt(i++);
            switch (state) {
                case ESC:
                    if (c == '[') {
                        state = CSI;
                    } else if (c == ']') {
                        state = OSC;
                    } else if (c == 0x1b) {
                        state = ESC;          // 连续 ESC：继续等
                    } else {
                        state = NORMAL;       // 两字符转义（如 ESC ( B）：整段丢弃
                    }
                    break;
                case CSI:
                    // 参数字节 0x30-0x3F、中间字节 0x20-0x2F，终止字节 0x40-0x7E
                    if (c >= 0x40 && c <= 0x7e) {
                        state = NORMAL;
                    }
                    break;
                case OSC:
                    if (c == 0x07) {            // BEL 结束
                        state = NORMAL;
                    } else if (c == 0x1b) {
                        state = OSC_ESC;
                    }
                    break;
                case OSC_ESC:
                    if (c == '\\') {            // ESC \ 结束（ST）
                        state = NORMAL;
                    } else if (c != 0x1b) {
                        state = OSC;
                    }
                    break;
                case NORMAL:
                default:
                    if (c == 0x1b) {
                        state = ESC;
                    } else if (c == '\r' || c == 0x07 || c == 0x7f) {
                        // 丢掉：CR / BEL / DEL
                    } else if (c == '\b') {
                        if (out.length() > 0) {
                            out.setLength(out.length() - 1);
                        }
                    } else if (c < 0x20 && c != '\n' && c != '\t') {
                        // 其它控制字符（含 0x1f 标记）：丢掉
                    } else {
                        out.append(c);
                    }
                    break;
            }
        }
        return out.toString();
    }

    /**
     * 一次性过滤（用于 {@code exec()} 的完整输出：文本已经是完整的，
     * 不需要跨 chunk 状态，也不该污染 consoleOutput 的流状态）。
     */
    static String stripOnce(String input) {
        if (input == null || input.isEmpty()) {
            return input;
        }
        return new AnsiStreamFilter().feed(input);
    }
}
