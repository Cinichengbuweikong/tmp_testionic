<template>
  <div class="term-page">
    <header class="bar">
      <div class="bar-main">
        <h1>Linux 终端</h1>
        <span class="chip" :class="chipClass">{{ stateText }}</span>
        <span class="meta">{{ metaText }}</span>
        <span class="spacer" />
        <router-link class="navlink" to="/">← 首页</router-link>
        <router-link class="navlink" to="/python">Python 实验台</router-link>
        <router-link class="navlink" to="/xterm">xterm</router-link>
        <select v-model="rootfsMode" class="sel" :disabled="running || busy" title="rootfs 模式">
          <option value="ram">内存（快）</option>
          <option value="disk">磁盘（持久）</option>
        </select>
        <button class="btn primary" :disabled="busy" @click="togglePower">
          {{ busy ? '启动中…' : running ? '停止' : '启动' }}
        </button>
      </div>
      <div class="bar-tools">
        <button class="btn" :class="{ on: showExec }" :disabled="!running" @click="showExec = !showExec">
          exec
        </button>
        <button class="btn" @click="clearScreen">清屏</button>
        <button class="btn" :disabled="!running" @click="paste">粘贴</button>
        <details class="menu">
          <summary class="btn">复制</summary>
          <div class="pop">
            <button class="btn" :disabled="!hasSelection" @click="copySelection">复制选中</button>
            <button class="btn" @click="copyVisible">复制可见</button>
            <button class="btn" @click="copyAll">复制全部</button>
          </div>
        </details>
        <span class="tool-sep" />
        <button class="btn" title="减小字号" @click="fontDown">A−</button>
        <button class="btn" title="增大字号" @click="fontUp">A+</button>
        <button class="btn" :disabled="!running" @click="focusTerminal">键盘</button>
        <span class="spacer" />
        <span v-if="keepAwake" class="chip ok">常亮</span>
      </div>
    </header>

    <main ref="screen" class="screen" @click="focusTerminal">
      <div ref="termHost" class="term-host" />
    </main>

    <section v-if="showExec" class="exec-bar">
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
      <button class="btn" @click="execOut = ''">清空</button>
      <pre v-if="execOut" class="exec-out">{{ execOut }}</pre>
    </section>

    <footer class="bar input-row key-bar">
      <span class="meta">直接在终端里输入；方向键 / 控制键用下面按钮</span>
      <span class="spacer" />
      <span class="keys">
        <button class="btn key" :disabled="!running" @click="sendKey('ctrl+c')">Ctrl-C</button>
        <button class="btn key" :disabled="!running" @click="sendKey('ctrl+d')">Ctrl-D</button>
        <button class="btn key" :disabled="!running" @click="sendKey('ctrl+l')">Ctrl-L</button>
        <button class="btn key" :disabled="!running" @click="sendKey('ctrl+z')">Ctrl-Z</button>
        <button class="btn key" :disabled="!running" @click="sendKey('tab')">Tab</button>
        <button class="btn key" :disabled="!running" @click="sendKey('shift+tab')">⇧Tab</button>
        <button class="btn key" :disabled="!running" @click="sendKey('escape')">Esc</button>
        <button class="btn key" :disabled="!running" @click="sendKey('enter')">Enter</button>
        <button class="btn key" :disabled="!running" @click="sendKey('backspace')">⌫</button>
        <button class="btn key" :disabled="!running" @click="sendKey('delete')">Del</button>
      </span>
      <span class="keys">
        <button class="btn key" :disabled="!running" @click="sendKey('left')">←</button>
        <button class="btn key" :disabled="!running" @click="sendKey('up')">↑</button>
        <button class="btn key" :disabled="!running" @click="sendKey('down')">↓</button>
        <button class="btn key" :disabled="!running" @click="sendKey('right')">→</button>
        <button class="btn key" :disabled="!running" @click="sendKey('home')">Home</button>
        <button class="btn key" :disabled="!running" @click="sendKey('end')">End</button>
        <button class="btn key" :disabled="!running" @click="sendKey('pageup')">PgUp</button>
        <button class="btn key" :disabled="!running" @click="sendKey('pagedown')">PgDn</button>
        <button class="btn key" :disabled="!running" @click="paste">粘贴</button>
        <button class="btn key" :disabled="!running" @click="focusTerminal">键盘</button>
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
      showExec: false,
      fontSize: 13,
      noOutputHinted: false,
      stateHandle: null,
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
    await this.attachStateListener();
    this.tickTimer = setInterval(() => {
      this.refreshStatus().catch(() => {});
    }, 5000);
  },
  beforeDestroy() {
    if (this.tickTimer) clearInterval(this.tickTimer);
    if (this.stateHandle) {
      try {
        this.stateHandle.remove();
      } catch (e) {
        /* ignore */
      }
      this.stateHandle = null;
    }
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
        fontSize: this.fontSize,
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
      if (st.running && this.rawStats.chunks === 0 && !this.noOutputHinted) {
        // 页面是在 VM 已经跑起来之后才打开的：之前的输出不会重放。
        setTimeout(() => {
          if (this.running && this.rawStats.chunks === 0 && !this.noOutputHinted) {
            this.noOutputHinted = true;
            this.termHint('已连接到运行中的 VM；点终端后按 Enter 显示提示符');
          }
        }, 800);
      }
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
    /**
     * 订阅 vmState：后台/外部启动、崩溃时状态能立即反映，不用等 5s 轮询。
     * 轮询仍保留，作为事件丢失时的兜底。
     */
    async attachStateListener() {
      if (this.stateHandle) return;
      try {
        this.stateHandle = await Linux.addListener('vmState', (ev) => {
          if (!ev || !ev.state) return;
          this.state = ev.state;
          this.running = ev.state === 'running';
          if (this.running) {
            this.refreshStatus().catch(() => {});
          }
        });
      } catch (e) {
        /* 事件不可用时完全依赖 refreshStatus */
      }
    },
    async togglePower() {
      if (this.busy) return;
      if (this.running) return this.shutdown();
      return this.boot();
    },
    async paste() {
      if (!this.term) return;
      try {
        const text = await this.term.paste();
        if (!text) this.termHint('剪贴板为空');
      } catch (err) {
        this.termHint('粘贴失败：' + this.errText(err));
      }
      this.focusTerminal();
    },
    fontDown() {
      this.setFontSize(this.fontSize - 1);
    },
    fontUp() {
      this.setFontSize(this.fontSize + 1);
    },
    setFontSize(size) {
      const next = Math.max(10, Math.min(22, Math.round(size)));
      if (next === this.fontSize || !this.term) return;
      this.fontSize = next;
      this.term.setFontSize(next);
      this.$nextTick(() => {
        if (this.term) this.term.fit();
      });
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
    sendKey(key) {
      if (!this.running) return;
      Linux.sendKey({ key }).catch((err) => {
        this.termHint('按键失败：' + this.errText(err));
        return null;
      });
      this.focusTerminal();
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
      this.execOut = '';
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
.bar-main,
.bar-tools {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  flex: 1 1 100%;
  flex-wrap: wrap;
}
.bar-tools {
  gap: 6px;
}
.tool-sep {
  width: 1px;
  height: 18px;
  background: #2b333e;
  margin: 0 2px;
}
.menu {
  position: relative;
}
.menu > summary {
  list-style: none;
  cursor: pointer;
  user-select: none;
}
.menu > summary::-webkit-details-marker {
  display: none;
}
.menu[open] > summary {
  background: #27303b;
}
.pop {
  position: absolute;
  z-index: 20;
  top: calc(100% + 4px);
  left: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 6px;
  min-width: 120px;
  background: #1a2029;
  border: 1px solid #303845;
  border-radius: 8px;
  box-shadow: 0 10px 24px rgba(0, 0, 0, 0.45);
}
.pop .btn {
  text-align: left;
  white-space: nowrap;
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
.btn.on {
  background: #24345f;
  border-color: #2b5cff;
  color: #dce6ff;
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
  flex-direction: row;
  flex-wrap: wrap;
}
.key-bar {
  gap: 4px;
  padding: 5px 8px;
}
.key-bar .keys {
  flex: 1 1 100%;
  gap: 3px;
}
.keys {
  display: flex;
  gap: 4px;
  flex-wrap: wrap;
}
@media (max-width: 720px) {
  .term-page {
    height: 100dvh;
  }
  .bar {
    padding: 6px 8px;
    gap: 5px;
  }
  .bar-main,
  .bar-tools {
    gap: 5px;
  }
  .bar h1 {
    font-size: 13px;
  }
  .bar-main .navlink {
    display: none;
  }
  .bar-main .meta {
    display: none;
  }
  .btn,
  .sel {
    padding: 4px 8px;
    font-size: 11px;
  }
  .btn.key {
    padding: 3px 6px;
  }
  .exec-bar {
    padding: 6px 8px;
  }
  .exec-out {
    max-height: 18vh;
  }
  .input-row {
    padding: 6px 8px;
    gap: 5px;
  }
  .key-bar {
    padding: 4px 6px;
  }
  .key-bar .meta {
    display: none;
  }
  .key-bar .keys {
    flex-wrap: nowrap;
    overflow-x: auto;
    scrollbar-width: none;
  }
  .key-bar .keys::-webkit-scrollbar {
    display: none;
  }
  .keys {
    flex: 1 1 100%;
  }
}
</style>
