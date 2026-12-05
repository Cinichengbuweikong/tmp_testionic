import Foundation

/// 有状态的 ANSI / 控制字符过滤器。
///
/// 终端输出是**按 chunk** 到达的，颜色序列（`ESC [ 31m`）、OSC 标题（`ESC ] … BEL`）
/// 和 exec 协议标记（`0x1f … 0x1f`）都可能被拆到两个 chunk 里。无状态过滤器遇到
/// `ESC [ 3` 会直接丢掉，下一块 `1mred` 就会以普通文本漏出来。
///
/// 这里把“未完成的序列”暂存到 `pending`，下一次 `feed()` 接着解析；换行/普通文本
/// 立即输出，不额外增加延迟。线程安全（guest 读线程 feed，bridge reset）。
final class AnsiStreamFilter {
    private let lock = NSLock()
    private var pending = String()
    /// 防止客户机一直发不完整的 ESC 序列把 pending 撑爆。
    private let maxPending = 4096

    func reset() {
        lock.lock()
        pending.removeAll(keepingCapacity: true)
        lock.unlock()
    }

    /// strip=false 时原样返回（并把上次暂存的前缀一起吐出来，避免丢数据）。
    func feed(_ chunk: String, strip: Bool) -> String {
        lock.lock()
        defer { lock.unlock() }

        if !strip {
            let out = pending + chunk
            pending.removeAll(keepingCapacity: true)
            return out
        }

        var input = pending
        input += chunk
        pending.removeAll(keepingCapacity: true)

        var out = String()
        out.reserveCapacity(input.utf8.count)
        let chars = Array(input.unicodeScalars)
        var i = 0
        while i < chars.count {
            let c = chars[i]

            if c.value == 0x1b {
                let start = i
                guard i + 1 < chars.count else {
                    // 只有 ESC：留到下一块
                    pending = String(String.UnicodeScalarView(chars[start...]))
                    break
                }
                let next = chars[i + 1]

                if next == "[" { // CSI：ESC [ … final(0x40–0x7e)
                    var j = i + 2
                    var complete = false
                    while j < chars.count {
                        let v = chars[j].value
                        j += 1
                        if v >= 0x40 && v <= 0x7e {
                            complete = true
                            break
                        }
                    }
                    if !complete {
                        pending = String(String.UnicodeScalarView(chars[start...]))
                        break
                    }
                    i = j
                    continue
                }

                if next == "]" { // OSC：ESC ] … BEL 或 ST(ESC \)
                    var j = i + 2
                    var complete = false
                    while j < chars.count {
                        let ch = chars[j]
                        if ch.value == 0x07 {
                            j += 1
                            complete = true
                            break
                        }
                        if ch.value == 0x1b && j + 1 < chars.count && chars[j + 1] == "\\" {
                            j += 2
                            complete = true
                            break
                        }
                        j += 1
                    }
                    if !complete {
                        pending = String(String.UnicodeScalarView(chars[start...]))
                        break
                    }
                    i = j
                    continue
                }

                // ESC + 中间字节(0x20–0x2f) + 终止字节(0x30–0x7e)，例如 ESC ( B
                if next.value >= 0x20 && next.value <= 0x2f {
                    var j = i + 2
                    while j < chars.count, chars[j].value >= 0x20, chars[j].value <= 0x2f {
                        j += 1
                    }
                    guard j < chars.count else {
                        pending = String(String.UnicodeScalarView(chars[start...]))
                        break
                    }
                    // 终止字节不合法（不在 0x30–0x7e）：只吞掉 ESC，剩下的当普通文本
                    if chars[j].value < 0x30 || chars[j].value > 0x7e {
                        i += 1
                        continue
                    }
                    i = j + 1
                    continue
                }

                // ESC + 单个终止字符，例如 ESC = / ESC >
                i += 2
                continue
            }

            // exec 协议标记 0x1f … 0x1f，整段丢弃
            if c.value == 0x1f {
                let start = i
                var j = i + 1
                var complete = false
                while j < chars.count {
                    if chars[j].value == 0x1f {
                        j += 1
                        complete = true
                        break
                    }
                    j += 1
                }
                if !complete {
                    pending = String(String.UnicodeScalarView(chars[start...]))
                    break
                }
                i = j
                continue
            }

            if c.value == 0x0d || c.value == 0x07 { // CR / BEL
                i += 1
                continue
            }
            if c.value == 0x08 { // 退格：删掉前一个字符（按 Character，emoji 不会被切一半）
                // 不要吃掉换行：终端里 `xx\b` 只回退一个可打印字符，跨行回退会把行结构弄乱
                if let last = out.last, last != "\n" {
                    out.removeLast()
                }
                i += 1
                continue
            }
            // 只保留 \n 和 \t，其余控制字符不进展示
            if c.value < 0x20 && c.value != 0x0a && c.value != 0x09 {
                i += 1
                continue
            }
            out.unicodeScalars.append(c)
            i += 1
        }

        if pending.unicodeScalars.count > maxPending {
            pending.removeAll(keepingCapacity: true)
        }
        return out
    }
}
