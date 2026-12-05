<template>
  <div class="term-page">
    <header class="bar">
      <h1>Linux 终端</h1>
      <router-link class="navlink" to="/">← 首页</router-link>
      <router-link class="navlink" to="/python">Python 实验台 →</router-link>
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
      <span class="spacer" />
      <span class="meta">{{ metaText }}</span>
    </header>

    <main ref="screen" class="screen" @click="focusInput">
      <pre class="console">{{ output }}</pre>
      <div v-if="!output" class="hint">
        点「启动」拉起一台离线 Alpine Linux（QEMU / 独立进程）。<br />
        启动完成后这里会出现 shell 提示符，下面的输入框就是键盘。
      </div>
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

const MAX_BUFFER = 400 * 1024;

export default {
  name: 'TerminalPlayground',
  data() {
    return {
      rootfsMode: 'ram',
      state: 'stopped',
      running: false,
      busy: false,
      bootMs: 0,
      startedAt: 0,
      uptimeText: '',
      sharePath: '',
      output: '',
      command: '',
      history: [],
      historyIndex: -1,
      consoleHandle: null,
      tickTimer: null,
      execCmd: '',
      execBusy: false,
      execOut: '',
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
      if (!bits.length) bits.push(Capacitor.getPlatform());
      return bits.join(' · ');
    },
  },
  async mounted() {
    if (!Capacitor.isNativePlatform()) {
      this.append('\n[提示] 当前不是原生平台，Linux 插件在 Web 上不可用。\n');
      return;
    }
    try {
      const caps = await Linux.getCapabilities();
      if (!caps.supported) {
        this.append('\n[不支持] ' + (caps.reasons || []).join('; ') + '\n');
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
    if (this.consoleHandle) {
      this.consoleHandle.remove().catch(() => {});
      this.consoleHandle = null;
    }
  },
  methods: {
    async refreshStatus() {
      const st = await Linux.getStatus();
      this.state = st.state;
      this.running = st.state === 'running';
      if (st.running && !this.consoleHandle) await this.attachConsole();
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
    async attachConsole() {
      if (this.consoleHandle) return;
      this.consoleHandle = await Linux.addListener('consoleOutput', (ev) => {
        if (ev && ev.data) this.append(ev.data);
      });
    },
    async boot() {
      if (this.busy || this.running) return;
      this.busy = true;
      this.state = 'starting';
      const t0 = performance.now();
      try {
        await this.attachConsole();
        this.append('\n[启动] rootfsMode=' + this.rootfsMode + '，等待客户机就绪…\n');
        const st = await Linux.start({ rootfsMode: this.rootfsMode, bootTimeoutMs: 180000 });
        this.bootMs = Math.round(performance.now() - t0);
        this.state = st.state;
        this.running = st.state === 'running';
        this.append('\n[就绪] 启动耗时 ' + this.bootMs + ' ms\n');
        await this.refreshStatus();
        this.focusInput();
      } catch (err) {
        this.state = 'error';
        this.append('\n[启动失败] ' + this.errText(err) + '\n');
      } finally {
        this.busy = false;
      }
    },
    async shutdown() {
      if (!this.running) return;
      try {
        await Linux.stop();
        this.append('\n[已停止]\n');
      } catch (err) {
        this.append('\n[停止失败] ' + this.errText(err) + '\n');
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
            this.append('\n[提示] 只写入了 ' + r.written + '/' + data.length + ' 字节\n');
          }
        })
        .catch((err) => this.append('\n[写入失败] ' + this.errText(err) + '\n'));
      this.focusInput();
    },
    sendKey(key) {
      if (!this.running) return;
      Linux.sendKey({ key }).catch((err) => {
        this.append('\n[按键失败] ' + this.errText(err) + '\n');
        return null;
      });
      this.focusInput();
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
        // 输入框里的 Ctrl-C 当作终端中断，而不是复制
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
      this.output = '';
    },
    append(text) {
      this.output += text;
      if (this.output.length > MAX_BUFFER) {
        this.output = this.output.slice(this.output.length - MAX_BUFFER);
      }
      this.scrollToEnd();
    },
    scrollToEnd() {
      this.$nextTick(() => {
        const el = this.$refs.screen;
        if (el) el.scrollTop = el.scrollHeight;
      });
    },
    focusInput() {
      this.$nextTick(() => {
        if (this.$refs.cmdInput && this.running) this.$refs.cmdInput.focus();
      });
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
  overflow: auto;
  padding: 10px 12px;
  cursor: text;
}
.console {
  margin: 0;
  white-space: pre-wrap;
  word-break: break-word;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12.5px;
  line-height: 1.45;
  color: #cfd6df;
}
.hint {
  color: #667080;
  line-height: 1.8;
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
