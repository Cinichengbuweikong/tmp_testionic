<template>
  <div class="term-page">
    <header class="bar">
      <h1>Linux 终端</h1>
      <router-link class="navlink" to="/">← 首页</router-link>
      <router-link class="navlink" to="/python">Python 实验台 →</router-link>
      <router-link class="navlink" to="/xterm">xterm 实验台</router-link>
      <span class="chip" :class="chipClass">{{ stateText }}</span>
      <select v-model="rootfsMode" class="sel" :disabled="running || busy">
        <option value="ram">rootfs: 内存（快）</option>
        <option value="disk">rootfs: 磁盘（持久）</option>
      </select>
      <button class="btn primary" :disabled="busy || running" @click="boot">
        {{ busy ? '启动中…' : '启动' }}
      </button>
      <button class="btn" :disabled="!running" @click="shutdown">停止</button>
      <button class="btn" @click="clearScreen">清屏</button>
      <button class="btn" :disabled="!hasSelection" @click="copySelection">复制选中</button>
      <button class="btn" @click="copyVisible">复制可见</button>
      <button class="btn" @click="copyAll">复制全部</button>
      <span class="spacer" />
      <span class="meta">{{ metaText }}</span>
    </header>

    <main ref="screen" class="screen" @click="focusTerminal">
      <div ref="termHost" class="term-host" />
    </main>

    <section class="exec-bar">
      <span class="label">exec</span>
      <input
        v-model="execCmd"
        class="input"
        :disabled="!running || execBusy"
        placeholder="非交互执行一条命令（拿退出码/stdout），例如 uname -a && cat /etc/alpine-release"
        @keydown.enter="runExec"
      />
      <button class="btn" :disabled="!running || execBusy" @click="runExec">
        {{ execBusy ? '…' : '执行' }}
      </button>
      <pre v-if="execOut" class="exec-out">{{ execOut }}</pre>
    </section>

    <footer class="bar input-row">
      <span class="prompt">$</span>
      <input
        ref="cmdInput"
        v-model="command"
        class="input cmd"
        :disabled="!running"
        :placeholder="running ? '输入命令，回车发送（↑↓ 历史 / Ctrl-C 中断 / Ctrl-L 清屏）' : '先启动 Linux'"
        @keydown="onCmdKeydown"
      />
      <button class="btn" :disabled="!running" @click="sendCommand">发送</button>
      <span class="keys">
        <button class="btn key" :disabled="!running" @click="sendKey('ctrl+c')">Ctrl-C</button>
        <button class="btn key" :disabled="!running" @click="sendKey('tab')">Tab</button>
        <button class="btn key" :disabled="!running" @click="sendKey('up')">↑</button>
        <button class="btn key" :disabled="!running" @click="sendKey('down')">↓</button>
        <button class="btn key" :disabled="!running" @click="sendKey('ctrl+d')">Ctrl-D</button>
      </span>
    </footer>
  </div>
</template>

<script>
import { Capacitor } from '@capacitor/core';
import { Linux } from 'capacitor-linux';
import { Xterm, crlfToLf } from 'capacitor-xterm';

/**
 * Linux 终端页：**原始输出 + xterm**，不在这条链路上做任何过滤。
 *
 * - `consoleOutput` → `term.connect({ output })` → xterm.write（颜色 / 清屏 / vi 都可用）；
 * - 键盘输入 → `term.connect({ input })` → Linux.write（CRLF 归一成 LF）；
 * - 需要纯文本时，用 `capacitor-linux/utils` 的 ansiStrip（PluginTestView 的探针就是这么做的）。
 */
export default {
  name: 'TerminalPlayground',
  data() {
    return {
      rootfsMode: 'ram',
      state: 'stopped',
      running: false,
      busy: false,
      bootMs: 0,
      uptimeText: '',
      sharePath: '',
      command: '',
      history: [],
      historyIndex: -1,
      termConn: null,
      tickTimer: null,
      execCmd: '',
      execBusy: false,
      execOut: '',
      term: null,
      termCols: 0,
      termRows: 0,
      hasSelection: false,
      keepAwake: false,
      /** 原始流统计（调试/自动化用：确认拿到的确实是未过滤字节）。 */
      rawStats: { chunks: 0, escaped: 0, bytes: 0 },
    };
  },
  computed: {
    stateText() {
      if (this.busy) return 'starting';
      return this.state;
    },
    chipClass() {
      if (this.busy || this.state === 'starting') return 'busy';
      if (this.state === 'running') return 'ok';
      if (this.state === 'error' || this.state === 'crashed') return 'error';
      return 'off';
    },
    metaText() {
      const bits = [];
      if (this.uptimeText) bits.push('uptime ' + this.uptimeText);
      if (this.sharePath) bits.push('share ' + this.sharePath);
      if (this.termCols) bits.push(`${this.termCols}×${this.termRows}`);
      if (!bits.length) bits.push(Capacitor.getPlatform());
      return bits.join(' · ');
    },
  },
  async mounted() {
    this.$nextTick(() => this.initTerminal());
    if (!Capacitor.isNativePlatform()) {
      this.termHint('提示：当前不是原生平台，Linux 插件在 Web 上不可用。');
      return;
    }
    try {
      const caps = await Linux.getCapabilities();
      if (!caps.supported) {
        this.termHint('不支持：' + (caps.reasons || []).join('; '));
        return;
      }
    } catch (e) {
      /* ignore */
    }
    await this.refreshStatus();
    this.tickTimer = setInterval(() => {
      this.refreshStatus().catch(() => {});
    }, 5000);
  },
  beforeDestroy() {
    if (this.tickTimer) clearInterval(this.tickTimer);
    if (this.termConn) {
      this.termConn.detach().catch(() => {});
      this.termConn = null;
    }
    if (this.keepAwake) {
      Xterm.keepScreenOn({ enabled: false }).catch(() => {});
      this.keepAwake = false;
    }
    if (this.term) {
      this.term.dispose();
      this.term = null;
    }
    if (window.__linuxPlayground) {
      delete window.__linuxPlayground;
    }
  },
  methods: {
    /** 创建 xterm 终端（只创建一次）。 */
    initTerminal() {
      if (this.term || !this.$refs.termHost) return;
      this.term = Xterm.createTerminal({
        container: this.$refs.termHost,
        theme: 'dark',
        fit: true,
      });
      this.term.onResize(({ cols, rows }) => {
        this.termCols = cols;
        this.termRows = rows;
      });
      this.term.onSelectionChange(() => {
        this.hasSelection = this.term.hasSelection();
      });
      const size = this.term.getSize();
      this.termCols = size.cols;
      this.termRows = size.rows;
      this.term.writeln('\x1b[1;36mLinux 终端\x1b[0m · xterm.js 直接渲染客户机的原始 ANSI 输出');
      this.term.writeln('\x1b[90m点「启动」拉起 Alpine；启动后可以直接在这里打字（输出不做过滤）。\x1b[0m');
      this.exposeDebugApi();
    },
    /**
     * 调试 / 自动化钩子（只在演示页用）：
     * CDP 里可以直接驱动启动、读终端缓冲、检查原始输出统计。
     */
    exposeDebugApi() {
      const self = this;
      window.__linuxPlayground = {
        get running() {
          return self.running;
        },
        get rawStats() {
          return { ...self.rawStats };
        },
        getTermLines() {
          if (!self.term) return [];
          const buffer = self.term.term.buffer.active;
          const lines = [];
          for (let i = 0; i < buffer.length; i += 1) {
            const line = buffer.getLine(i);
            lines.push(line ? line.translateToString(true) : '');
          }
          return lines;
        },
        async boot() {
          await self.boot();
          return { state: self.state, running: self.running, bootMs: self.bootMs };
        },
        async stop() {
          await self.shutdown();
          return { state: self.state, running: self.running };
        },
        write(data) {
          return Linux.write({ data });
        },
        sendKey(key) {
          return Linux.sendKey({ key });
        },
        exec(command, timeoutMs = 30000) {
          return Linux.exec({ command, timeoutMs });
        },
        getStatus() {
          return Linux.getStatus();
        },
      };
    },
    /** 往终端写一条灰色提示。 */
    termHint(text) {
      if (!this.term) return;
      this.term.writeln('\x1b[90m[' + text + ']\x1b[0m');
    },
    focusTerminal() {
      if (this.term) this.term.focus();
    },
    async refreshStatus() {
      const st = await Linux.getStatus();
      this.state = st.state;
      this.running = st.state === 'running';
      if (st.running && !this.termConn) await this.attachConsole();
      if (st.uptimeMs > 0) this.uptimeText = this.fmtDuration(st.uptimeMs);
      if (this.running && !this.sharePath) {
        try {
          const s = await Linux.getShareDir();
          this.sharePath = s.guestPath || '';
        } catch (e) {
          /* ignore */
        }
      }
      return st;
    },
    /** 用 xterm 的通用 connect() 接线：输出 → 终端，终端输入 → Linux.write。 */
    async attachConsole() {
      if (this.termConn) return;
      if (!this.term) this.initTerminal();
      if (!this.term) return;
      this.termConn = this.term.connect({
        output: async (write) => {
          const handle = await Linux.addListener('consoleOutput', (ev) => {
            if (!ev || !ev.data) return;
            this.rawStats.chunks += 1;
            this.rawStats.bytes += ev.data.length;
            if (ev.data.indexOf('\u001b') >= 0) this.rawStats.escaped += 1;
            write(ev.data);
          });
          return () => handle.remove();
        },
        input: (data) => {
          if (!this.running) return;
          return Linux.write({ data: crlfToLf(data) });
        },
        onInputError: (err) => this.termHint('写入失败：' + this.errText(err)),
      });
      await this.termConn.ready;
    },
    async boot() {
      if (this.busy || this.running) return;
      this.busy = true;
      this.state = 'starting';
      const t0 = performance.now();
      try {
        await this.attachConsole();
        this.termHint('启动中：rootfsMode=' + this.rootfsMode + '，等待客户机就绪…');
        const st = await Linux.start({ rootfsMode: this.rootfsMode, bootTimeoutMs: 180000 });
        this.bootMs = Math.round(performance.now() - t0);
        this.state = st.state;
        this.running = st.state === 'running';
        this.termHint('就绪：启动耗时 ' + this.bootMs + ' ms');
        // 长任务时别锁屏（原生能力；Web 上可能返回 enabled:false）
        const keep = await Xterm.keepScreenOn({ enabled: true }).catch(() => null);
        this.keepAwake = !!(keep && keep.enabled);
        await this.refreshStatus();
        // 不自动 focus：启动后弹软键盘会挡住半个终端，用户点一下终端再输入即可。
        this.$nextTick(() => {
          if (this.term) this.term.fit();
        });
      } catch (err) {
        this.state = 'error';
        this.termHint('启动失败：' + this.errText(err));
      } finally {
        this.busy = false;
      }
    },
    async shutdown() {
      if (!this.running) return;
      try {
        await Linux.stop();
        this.termHint('已停止');
      } catch (err) {
        this.termHint('停止失败：' + this.errText(err));
      }
      if (this.keepAwake) {
        Xterm.keepScreenOn({ enabled: false }).catch(() => {});
        this.keepAwake = false;
      }
      await this.refreshStatus().catch(() => {});
    },
    sendCommand() {
      if (!this.running) return;
      const cmd = this.command;
      this.command = '';
      if (cmd.trim()) {
        this.history.push(cmd);
        if (this.history.length > 100) this.history.shift();
      }
      this.historyIndex = -1;
      const data = cmd + '\n';
      Linux.write({ data })
        .then((r) => {
          if (r && typeof r.written === 'number' && r.written < data.length) {
            this.termHint('只写入了 ' + r.written + '/' + data.length + ' 字节');
          }
        })
        .catch((err) => this.termHint('写入失败：' + this.errText(err)));
      this.focusAfterSend();
    },
    sendKey(key) {
      if (!this.running) return;
      Linux.sendKey({ key }).catch((err) => {
        this.termHint('按键失败：' + this.errText(err));
        return null;
      });
      this.focusAfterSend();
    },
    onCmdKeydown(ev) {
      if (ev.key === 'Enter') {
        ev.preventDefault();
        this.sendCommand();
        return;
      }
      if (ev.key === 'ArrowUp') {
        ev.preventDefault();
        if (!this.history.length) return;
        this.historyIndex =
          this.historyIndex < 0 ? this.history.length - 1 : Math.max(0, this.historyIndex - 1);
        this.command = this.history[this.historyIndex] || '';
        return;
      }
      if (ev.key === 'ArrowDown') {
        ev.preventDefault();
        if (this.historyIndex < 0) return;
        this.historyIndex += 1;
        if (this.historyIndex >= this.history.length) {
          this.historyIndex = -1;
          this.command = '';
        } else {
          this.command = this.history[this.historyIndex] || '';
        }
        return;
      }
      if (ev.ctrlKey && (ev.key === 'c' || ev.key === 'C')) {
        ev.preventDefault();
        this.sendKey('ctrl+c');
        return;
      }
      if (ev.ctrlKey && (ev.key === 'l' || ev.key === 'L')) {
        ev.preventDefault();
        this.clearScreen();
      }
    },
    async runExec() {
      if (this.execBusy) return;
      const cmd = this.execCmd.trim();
      if (!cmd) return;
      this.execBusy = true;
      this.execOut = '… 执行中';
      const t0 = performance.now();
      try {
        const r = await Linux.exec({ command: cmd, timeoutMs: 120000 });
        const ms = Math.round(performance.now() - t0);
        // 本页演示"不过滤"：stdout/stderr 原样显示。
        this.execOut =
          `code=${r.code}  ${ms}ms` +
          (r.timedOut ? '  (timeout)' : '') +
          (r.interrupted ? '  (interrupted)' : '') +
          (r.stdout ? '\n--- stdout ---\n' + r.stdout.trimEnd() : '') +
          (r.stderr ? '\n--- stderr ---\n' + r.stderr.trimEnd() : '');
      } catch (err) {
        this.execOut = '失败：' + this.errText(err);
      } finally {
        this.execBusy = false;
      }
    },
    clearScreen() {
      if (this.term) this.term.clear();
      this.hasSelection = false;
    },
    async copySelection() {
      if (!this.term) return;
      try {
        const text = await this.term.copySelection();
        this.termHint(text ? `已复制选中 ${text.length} 字符` : '没有选中内容');
      } catch (err) {
        this.termHint('复制失败：' + this.errText(err));
      }
    },
    async copyVisible() {
      if (!this.term) return;
      try {
        const r = await this.term.copyVisible();
        if (!r.length) this.termHint('可见区域没有内容');
        else if (!r.copied) this.termHint('复制失败：剪贴板不可用');
        else this.termHint(`已复制可见区域 ${r.length} 字符`);
      } catch (err) {
        this.termHint('复制失败：' + this.errText(err));
      }
    },
    async copyAll() {
      if (!this.term) return;
      try {
        const r = await this.term.copyAll();
        if (!r.length) this.termHint('终端没有内容');
        else if (!r.copied) this.termHint('复制失败：剪贴板不可用');
        else this.termHint(`已复制全部 ${r.length} 字符`);
      } catch (err) {
        this.termHint('复制失败：' + this.errText(err));
      }
    },
    /** 发送命令/按键后，焦点回到终端。 */
    focusAfterSend() {
      this.focusTerminal();
    },
    fmtDuration(ms) {
      const s = Math.floor(ms / 1000);
      const m = Math.floor(s / 60);
      const h = Math.floor(m / 60);
      if (h) return h + 'h' + (m % 60) + 'm';
      if (m) return m + 'm' + (s % 60) + 's';
      return s + 's';
    },
    errText(err) {
      if (!err) return 'unknown';
      return String(err.message || err);
    },
  },
};
</script>

<style scoped>
.term-page {
  display: flex;
  flex-direction: column;
  height: 100vh;
  min-height: 480px;
  background: #0b0d11;
  color: #cfd6df;
  font-size: 13px;
}
.bar {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 12px;
  background: #14181e;
  border-bottom: 1px solid #232a33;
  flex: 0 0 auto;
  flex-wrap: wrap;
}
.bar h1 {
  font-size: 14px;
  margin: 0 4px 0 0;
  font-weight: 600;
  color: #e8ebf0;
}
.navlink {
  font-size: 11px;
  color: #7fa6ff;
  text-decoration: none;
}
.navlink:hover {
  text-decoration: underline;
}
.spacer {
  flex: 1 1 auto;
}
.chip {
  padding: 1px 8px;
  border-radius: 999px;
  font-size: 11px;
  background: #232a34;
  color: #9aa4b2;
}
.chip.ok {
  background: #14301f;
  color: #69d48f;
}
.chip.busy {
  background: #33280f;
  color: #f0c164;
}
.chip.error {
  background: #3a1717;
  color: #f08a8a;
}
.chip.off {
  background: #232a34;
  color: #8b94a1;
}
.meta {
  font-size: 11px;
  color: #77808d;
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}
.sel,
.btn,
.input {
  background: #1d232c;
  color: #cfd6df;
  border: 1px solid #2f3743;
  border-radius: 6px;
  padding: 4px 10px;
  font-size: 12px;
  font-family: inherit;
}
.btn {
  cursor: pointer;
}
.btn:hover:not(:disabled) {
  background: #27303b;
}
.btn:disabled {
  opacity: 0.45;
  cursor: default;
}
.btn.primary {
  background: #2b5cff;
  border-color: #2b5cff;
  color: #fff;
}
.btn.primary:hover:not(:disabled) {
  background: #3d6bff;
}
.btn.key {
  padding: 3px 7px;
  font-family: ui-monospace, monospace;
  font-size: 11px;
}
.input {
  flex: 1 1 auto;
  min-width: 120px;
}
.screen {
  flex: 1 1 auto;
  min-height: 0;
  position: relative;
  overflow: hidden;
  cursor: text;
  background: #0b0d11;
}
.term-host {
  position: absolute;
  inset: 0;
}
.exec-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 12px;
  border-top: 1px solid #232a33;
  background: #10141a;
  flex-wrap: wrap;
  flex: 0 0 auto;
}
.exec-bar .label {
  font-family: ui-monospace, monospace;
  font-size: 11px;
  color: #8b94a1;
}
.exec-out {
  flex: 1 1 100%;
  margin: 0;
  max-height: 22vh;
  overflow: auto;
  background: #0c0f14;
  border: 1px solid #232a33;
  border-radius: 6px;
  padding: 8px;
  font-family: ui-monospace, monospace;
  font-size: 12px;
  color: #a9d3a9;
  white-space: pre-wrap;
}
.input-row {
  border-top: 1px solid #232a33;
  border-bottom: 0;
  flex: 0 0 auto;
}
.prompt {
  color: #69d48f;
  font-family: ui-monospace, monospace;
}
.input.cmd {
  font-family: ui-monospace, monospace;
}
.keys {
  display: flex;
  gap: 4px;
  flex-wrap: wrap;
}
</style>
