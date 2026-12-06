/**
 * capacitor-linux/utils — 纯 JS 的终端文本工具（不依赖 Capacitor，不触发原生）。
 *
 * 插件的 `consoleOutput` 事件和 `exec()` 输出都是**原始控制序列**（`ESC[31m`、
 * `ESC[2J`、`\r`、退格……），因为原生只负责搬运字节。是否把它们变成纯文本，
 * 完全由调用方决定：
 *
 * ```ts
 * import { Linux } from 'capacitor-linux';
 * import { ansiStrip, AnsiStreamFilter } from 'capacitor-linux/utils';
 *
 * Linux.addListener('consoleOutput', (ev) => {
 *   // 给 <pre> 看：
 *   appendText(ansiStrip(ev.data));
 * });
 * ```
 *
 * 注意：`consoleOutput` 是按 chunk 到达的，`ESC[3` + `1m` 这种跨 chunk 的序列
 * 用一次性 `ansiStrip()` 每块调用会漏出半截。需要流式过滤时用 `AnsiStreamFilter`：
 *
 * ```ts
 * const filter = new AnsiStreamFilter();
 * Linux.addListener('consoleOutput', (ev) => appendText(filter.feed(ev.data)));
 * // 换 VM / 换流时 filter.reset()
 * ```
 */
const ESC = 0x1b;
const BEL = 0x07;
const BACKSPACE = 0x08;
const CR = 0x0d;
const DEL = 0x7f;

/**
 * 有状态的 ANSI / 控制字符过滤器。
 *
 * 为什么需要状态：终端输出按 chunk 到达，颜色序列（`ESC [ 31m`）、OSC 标题
 * （`ESC ] … BEL`）以及旧的 exec 协议标记（`0x1f … 0x1f`）都可能被切成两半。
 * 无状态过滤遇到 `ESC [ 3` 会整段丢掉，下一块 `1mred` 就以普通文本漏出来。
 * 这里把未完成的序列暂存到 `pending`，下一块接着解析。
 *
 * 规则：
 * - CSI（`ESC [ … final`）、OSC（`ESC ] … BEL / ESC \`）、其它 ESC 序列整段丢弃；
 * - 保留 `\n` 和 `\t`；丢弃 `\r`、BEL、DEL 以及其它控制字符（含 `0x1f` 标记）；
 * - 退格删掉前一个字符（按 code point，不会把 emoji 切一半），但不删换行。
 */
export class AnsiStreamFilter {
  /** 上一块末尾未完成的转义序列。 */
  private pending = '';

  /** 防止一直收到不完整的序列把 pending 撑爆。 */
  private readonly maxPending = 4096;

  /** 清空状态（换 VM / 换流时调用）。 */
  reset(): void {
    this.pending = '';
  }

  /**
   * 喂一块数据，返回应该显示给用户的文本（可能为空串）。
   *
   * @param strip false 时原样返回（并把上次暂存的半截序列一起吐出来，避免丢数据）。
   */
  feed(chunk: string, strip = true): string {
    if (!chunk) {
      return '';
    }
    if (!strip) {
      const out = this.pending + chunk;
      this.pending = '';
      return out;
    }

    const input = this.pending + chunk;
    this.pending = '';
    const n = input.length;
    let out = '';
    let i = 0;

    while (i < n) {
      const code = input.charCodeAt(i);

      if (code === ESC) {
        const start = i;
        if (i + 1 >= n) {
          // 只有 ESC：留到下一块
          this.pending = input.slice(start);
          break;
        }
        const next = input.charCodeAt(i + 1);

        if (next === 0x5b) {
          // CSI：ESC [ … final(0x40–0x7e)
          let j = i + 2;
          let complete = false;
          while (j < n) {
            const v = input.charCodeAt(j);
            j += 1;
            if (v >= 0x40 && v <= 0x7e) {
              complete = true;
              break;
            }
          }
          if (!complete) {
            this.pending = input.slice(start);
            break;
          }
          i = j;
          continue;
        }

        if (next === 0x5d) {
          // OSC：ESC ] … BEL 或 ST(ESC \)
          let j = i + 2;
          let complete = false;
          while (j < n) {
            const v = input.charCodeAt(j);
            if (v === BEL) {
              j += 1;
              complete = true;
              break;
            }
            if (v === ESC && j + 1 < n && input.charCodeAt(j + 1) === 0x5c) {
              j += 2;
              complete = true;
              break;
            }
            j += 1;
          }
          if (!complete) {
            this.pending = input.slice(start);
            break;
          }
          i = j;
          continue;
        }

        // ESC + 中间字节(0x20–0x2f) + 终止字节(0x30–0x7e)，例如 ESC ( B
        if (next >= 0x20 && next <= 0x2f) {
          let j = i + 2;
          while (j < n && input.charCodeAt(j) >= 0x20 && input.charCodeAt(j) <= 0x2f) {
            j += 1;
          }
          if (j >= n) {
            this.pending = input.slice(start);
            break;
          }
          // 终止字节不合法（不在 0x30–0x7e）：只吞掉 ESC，剩下的当普通文本
          if (input.charCodeAt(j) < 0x30 || input.charCodeAt(j) > 0x7e) {
            i += 1;
            continue;
          }
          i = j + 1;
          continue;
        }

        // ESC + 单个终止字符，例如 ESC = / ESC >
        i += 2;
        continue;
      }

      // 旧的 exec 协议标记 0x1f … 0x1f，整段丢弃
      if (code === 0x1f) {
        const start = i;
        let j = i + 1;
        let complete = false;
        while (j < n) {
          if (input.charCodeAt(j) === 0x1f) {
            j += 1;
            complete = true;
            break;
          }
          j += 1;
        }
        if (!complete) {
          this.pending = input.slice(start);
          break;
        }
        i = j;
        continue;
      }

      if (code === CR || code === BEL || code === DEL) {
        i += 1;
        continue;
      }

      if (code === BACKSPACE) {
        // 不要吃掉换行：终端里 `xx\b` 只回退一个可打印字符，跨行回退会把行结构弄乱。
        if (out.length > 0 && out.charCodeAt(out.length - 1) !== 0x0a) {
          out = removeLastCodePoint(out);
        }
        i += 1;
        continue;
      }

      // 只保留 \n 和 \t，其余控制字符不进展示
      if (code < 0x20 && code !== 0x0a && code !== 0x09) {
        i += 1;
        continue;
      }

      out += input[i];
      i += 1;
    }

    if (this.pending.length > this.maxPending) {
      this.pending = '';
    }
    return out;
  }
}

/** 删掉字符串最后一个 code point（避免把 emoji 的代理对切一半）。 */
function removeLastCodePoint(text: string): string {
  const last = text.charCodeAt(text.length - 1);
  if (last >= 0xdc00 && last <= 0xdfff && text.length >= 2) {
    const prev = text.charCodeAt(text.length - 2);
    if (prev >= 0xd800 && prev <= 0xdbff) {
      return text.slice(0, -2);
    }
  }
  return text.slice(0, -1);
}

/**
 * 一次性把一段文本里的控制字符剥掉。
 *
 * 适合 `exec()` 的完整 stdout/stderr，或已经收集好的整段输出；
 * **不适合**逐 chunk 处理 `consoleOutput`（跨 chunk 的序列会漏半截），
 * 那种场景用 `new AnsiStreamFilter().feed(chunk)`。
 *
 * ```ts
 * import { ansiStrip } from 'capacitor-linux/utils';
 *
 * const clean = ansiStrip('\u001b[31mRED\u001b[0m done');
 * // 'RED done'
 * ```
 */
export function ansiStrip(input: string): string {
  if (!input) {
    return input;
  }
  return new AnsiStreamFilter().feed(input, true);
}
