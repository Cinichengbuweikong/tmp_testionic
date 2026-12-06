<template>
  <div class="pg">
    <header class="bar">
      <div class="bar-main">
        <h1>Python 实验台</h1>
        <span class="chip" :class="stateClass">{{ stateText }}</span>
        <span class="meta">{{ engineText }}</span>
        <span class="spacer" />
        <router-link class="navlink" to="/">← 首页</router-link>
        <router-link class="navlink" to="/terminal">Linux 终端</router-link>
        <button class="btn primary" :disabled="running || !ready" @click="run">
          {{ running ? '运行中…' : '▶ 运行' }}
        </button>
      </div>
      <div class="bar-tools">
        <select v-model="preset" class="sel" @change="loadPreset">
          <option value="">示例…</option>
          <option v-for="(p, i) in presets" :key="i" :value="String(i)">{{ p.name }}</option>
        </select>
        <button class="btn" :disabled="busy" @click="newSession()">新会话</button>
        <button class="btn" :disabled="!sessionId" @click="terminate">终止</button>
        <span class="seg">
          <button class="btn segbtn" :class="{ on: viewMode === 'text' }" @click="setViewMode('text')">文本</button>
          <button class="btn segbtn" :class="{ on: viewMode === 'terminal' }" @click="setViewMode('terminal')">终端</button>
        </span>
        <button class="btn" @click="clearOutput">清空</button>
        <template v-if="viewMode === 'terminal'">
          <button class="btn" :disabled="!pyTerm" @click="pasteTerm">粘贴</button>
          <details class="menu">
            <summary class="btn">复制</summary>
            <div class="pop">
              <button class="btn" @click="copyPyVisible">复制可见</button>
              <button class="btn" @click="copyPyAll">复制全部</button>
            </div>
          </details>
          <button class="btn" title="减小字号" @click="fontDown">A−</button>
          <button class="btn" title="增大字号" @click="fontUp">A+</button>
          <button class="btn" @click="toggleFocusOut">{{ focusOut ? '显示编辑' : '全屏输出' }}</button>
        </template>
        <button v-else class="btn" @click="copyText">复制文本</button>
        <span class="spacer" />
        <span v-if="toast" class="toast">{{ toast }}</span>
      </div>
    </header>

    <main class="split" :class="{ 'focus-out': focusOut && viewMode === 'terminal' }">
      <section v-show="!(focusOut && viewMode === 'terminal')" class="editor-pane">
        <div id="py-editor" ref="editorHost" class="editor-host" />
      </section>

      <section ref="outPane" class="out-pane">
        <div ref="pyTermHost" v-show="viewMode === 'terminal'" class="py-term-host" />
        <div v-show="viewMode === 'text'" class="text-out">
          <div v-if="!chunks.length" class="empty">
            点「运行」执行代码；打印会实时出现在这里。<br />
            支持 <code>input()</code>：下方输入一行后发送。<br />
            切到「终端」可以让输出里的 ANSI 控制字符被 xterm.js 真正解析，
            并直接向 stdin 输入。
          </div>
          <template v-for="(c, i) in chunks">
            <div :key="'d' + i" v-if="c.kind === 'divider'" class="divider">{{ c.text }}</div>
            <pre :key="'c' + i" v-else class="chunk" :class="c.kind">{{ c.text }}</pre>
          </template>
          <div v-if="running" class="running">… 正在执行</div>
        </div>
      </section>
    </main>

    <footer v-if="viewMode === 'text'" class="bar foot">
      <span class="prompt-label">stdin</span>
      <input
        v-model="stdinText"
        class="input"
        :disabled="!sessionId"
        placeholder="给 input() 发送一行（回车发送）"
        @keydown.enter="sendStdin"
      />
      <button class="btn" :disabled="!sessionId" @click="sendStdin">发送 stdin</button>
      <span class="spacer" />
      <span class="meta">{{ statusLine }}</span>
    </footer>
    <footer v-else class="bar foot term-foot">
      <span class="meta">直接在终端里输入；Enter 提交，粘贴多行也可以。</span>
      <span class="spacer" />
      <button class="btn" :disabled="!pyTerm" @click="pasteTerm">粘贴</button>
      <button class="btn" @click="clearOutput">清屏</button>
      <button class="btn" :disabled="!pyTerm" @click="focusPyTerm">键盘</button>
    </footer>
  </div>
</template>

<script>
import { Capacitor } from '@capacitor/core';
import { Python } from 'capacitor-python';
import { initEditor } from 'capacitor-python/editor';
import { Xterm } from 'capacitor-xterm';

const DEFAULT_CODE = `# 欢迎！Ctrl/Cmd+Enter 运行
name = 'Capacitor Python'
print('hello,', name)

for i in range(3):
    print('tick', i)

1 + 1
`;

const PRESETS = [
  {
    name: '入门：print / 表达式',
    code: `print('hello from CPython')\n\nx = 6 * 7\nx\n`,
  },
  {
    name: '流式输出（for + sleep）',
    code: `import time\n\nfor i in range(5):\n    print('tick', i, flush=True)\n    time.sleep(0.4)\n\n'done'\n`,
  },
  {
    name: 'input() 交互（阻塞 stdin）',
    code: `name = input('你叫什么？ ')\nprint('你好，' + name)\n`,
  },
  {
    name: '捕获异常（traceback）',
    code: `def boom():\n    raise ValueError('演示异常')\n\nboom()\n`,
  },
  {
    name: '多行结果 + repr',
    code: `data = {'a': 1, 'b': [2, 3]}\ndata\n`,
  },
  {
    name: '标准库：json / math',
    code: `import json, math\n\nprint(json.dumps({'pi': math.pi}, ensure_ascii=False))\n[f for f in range(1, 6)]\n`,
  },
];

export default {
  name: 'PythonPlayground',
  data() {
    return {
      code: DEFAULT_CODE,
      preset: '',
      chunks: [],
      running: false,
      busy: false,
      ready: false,
      sessionId: '',
      sessionState: 'idle',
      pythonVersion: '',
      engineName: '',
      stdinText: '',
      lastDurationMs: 0,
      listeners: [],
      editor: null,
      tickTimer: null,
      /** 输出视图：文本（原样显示）/ 终端（xterm.js 解析 ANSI）。 */
      viewMode: 'text',
      pyTerm: null,
      pyConn: null,
      pyTermCols: 0,
      pyTermRows: 0,
      pyFontSize: 13,
      focusOut: false,
      /** 当前正在编辑的一行 stdin（writeStdin 按行，Enter 才提交）。 */
      stdinLine: '',
      toast: '',
      toastTimer: null,
      /** 终端视图切回来时用来重放的原始输出。 */
      rawLog: '',
    };
  },
  computed: {
    presets() {
      return PRESETS;
    },
    stateText() {
      if (!this.ready) return this.busy ? '初始化中' : '未初始化';
      return this.sessionState || 'idle';
    },
    stateClass() {
      const s = this.sessionState;
      if (s === 'running') return 'busy';
      if (s === 'error') return 'error';
      if (s === 'terminated') return 'off';
      return 'ok';
    },
    engineText() {
      const bits = [];
      if (this.engineName) bits.push(this.engineName);
      if (this.pythonVersion) bits.push('CPython ' + this.pythonVersion);
      if (!bits.length) bits.push(Capacitor.getPlatform());
      return bits.join(' · ');
    },
    statusLine() {
      if (this.running) return '执行中…';
      if (!this.sessionId) return '尚未创建会话';
      return (
        '会话 ' +
        this.sessionId +
        (this.lastDurationMs ? ` · 上次 ${this.lastDurationMs} ms` : '')
      );
    },
  },
  async mounted() {
    // 编辑器（CodeMirror 6，Python 高亮 + 自动缩进）
    this.editor = initEditor('#py-editor', {
      value: this.code,
      theme: 'dark',
      height: '100%',
      placeholder: '# 在这里写 Python…',
      onRun: () => this.run(),
      onChange: (v) => {
        this.code = v;
      },
    });

    await this.initSession();
  },
  beforeDestroy() {
    if (this.tickTimer) clearInterval(this.tickTimer);
    if (this.toastTimer) clearTimeout(this.toastTimer);
    this.detachListeners();
    if (this.pyConn) {
      this.pyConn.detach().catch(() => {});
      this.pyConn = null;
    }
    if (this.pyTerm) {
      this.pyTerm.dispose();
      this.pyTerm = null;
    }
    if (this.editor) {
      this.editor.destroy();
      this.editor = null;
    }
  },
  methods: {
    async initSession() {
      if (!Capacitor.isNativePlatform()) {
        this.push('chunk error', '当前平台没有原生 Python 引擎（Web 端会走 Pyodide，本页未启用）。');
        return;
      }
      this.busy = true;
      try {
        const info = await Python.initialize();
        this.engineName = info && info.engine ? info.engine : 'native';
        if (info && info.version) this.pythonVersion = info.version;
        const native = await Python.getInfo().catch(() => null);
        if (native && native.pythonVersion) this.pythonVersion = native.pythonVersion;
        await this.newSession(true);
        this.ready = true;
      } catch (err) {
        this.push('chunk error', '初始化失败：' + this.errText(err));
      } finally {
        this.busy = false;
      }
    },
    attachListeners() {
      this.detachListeners();
      const sid = () => this.sessionId;
      this.listeners.push(
        Python.addListener('sessionOutput', (e) => {
          if (e.sessionId !== sid()) return;
          this.push(e.stream === 'stderr' ? 'chunk stderr' : 'chunk stdout', e.data);
          this.rawLog += e.data;
          if (this.rawLog.length > 400 * 1024) {
            this.rawLog = this.rawLog.slice(this.rawLog.length - 400 * 1024);
          }
          // 终端视图的输出去 connectPyTerminal() 里接（通用 connect API），这里只维护文本。
        }),
        Python.addListener('sessionState', (e) => {
          if (e.sessionId !== sid()) return;
          this.sessionState = e.state;
        }),
        Python.addListener('sessionError', (e) => {
          if (e.sessionId !== sid()) return;
          const tb = e.traceback ? '\n' + e.traceback : '';
          const text = `${e.type}: ${e.message}${tb}`;
          this.push('chunk error', text);
          // 进 rawLog，终端视图后续重放也能看到异常
          this.rawLog += '\n' + text + '\n';
          if (this.pyTerm) this.pyTerm.write('\r\n\x1b[31m' + text.replace(/\n/g, '\r\n') + '\x1b[0m\r\n');
        })
      );
    },
    detachListeners() {
      for (const l of this.listeners) {
        try {
          l.remove();
        } catch (e) {
          /* ignore */
        }
      }
      this.listeners = [];
    },
    /** 创建 xterm（用户第一次切到「终端」时）。 */
    initPyTerminal() {
      if (this.pyTerm || !this.$refs.pyTermHost) return;
      this.pyTerm = Xterm.createTerminal({
        container: this.$refs.pyTermHost,
        theme: 'dark',
        fontSize: this.pyFontSize,
        // Python 的 print 是 `\n`，需要 convertEol 才能回到行首
        convertEol: true,
        fit: true,
      });
      this.pyTerm.onResize(({ cols, rows }) => {
        this.pyTermCols = cols;
        this.pyTermRows = rows;
      });
      this.pyTerm.write('\r\n\x1b[90m[终端视图] 输入按行缓冲，Enter 提交；ANSI 正常解析。\x1b[0m\r\n');
      if (this.rawLog) this.pyTerm.write(this.rawLog);
      const size = this.pyTerm.getSize();
      this.pyTermCols = size.cols;
      this.pyTermRows = size.rows;
      this.connectPyTerminal();
    },
    /**
     * 用 capacitor-xterm 的通用 `connect()` 把终端接到 Python 会话：
     * 输出订阅 `session.onOutput`，输入写 `session.writeStdin`。
     */
    async connectPyTerminal() {
      if (!this.pyTerm) return;
      if (this.pyConn) {
        await this.pyConn.detach().catch(() => {});
        this.pyConn = null;
      }
      const session = this.session;
      if (!session) return;
      const sid = session.sessionId;
      this.pyConn = this.pyTerm.connect({
        output: (write) => {
          const sub = session.onOutput((ev) => {
            if (!ev || typeof ev.data !== 'string') return;
            if (sid && ev.sessionId && ev.sessionId !== sid) return;
            write(ev.data);
          });
          return () => sub.remove();
        },
        input: (data) => {
          // capacitor-python 的 writeStdin 是**按行**的（原生每次自动补 \n），
          // 所以必须先在本地按 Enter 攒成一行，不能每个按键都调用 writeStdin。
          return this.handlePyTermInput(data, session);
        },
        convertEol: true,
        onInputError: (err) => this.push('chunk error', 'stdin 发送失败：' + this.errText(err)),
      });
      await this.pyConn.ready;
    },
    /**
     * xterm 的按键是逐字符/逐块的；capacitor-python 的 writeStdin 是**按行**的，
     * 所以这里做一层行编辑：字符先本地回显并攒进 stdinLine，Enter 才提交一行。
     */
    handlePyTermInput(data, session) {
      if (!this.pyTerm) return undefined;
      // 方向键/F 键等 escape 序列不进入 Python stdin
      const text = String(data ?? '')
        .replace(/\x1b\[[0-?]*[ -/]*[@-~]/g, '')
        .replace(/\x1bO./g, '')
        .replace(/\x1b/g, '');
      const chars = Array.from(text);
      const sends = [];
      for (let i = 0; i < chars.length; i += 1) {
        const ch = chars[i];
        if (ch === '\r' || ch === '\n') {
          if (ch === '\r' && chars[i + 1] === '\n') i += 1;
          this.pyTerm.write('\r\n');
          const line = this.stdinLine;
          this.stdinLine = '';
          sends.push(session.writeStdin(line));
          continue;
        }
        if (ch === '\x7f' || ch === '\b') {
          this.erasePyStdinChar();
          continue;
        }
        if (ch === '\x03') {
          // 行内 Ctrl-C：清掉正在编辑的行（native stdin 不是 TTY，无法真正中断 input）
          this.stdinLine = '';
          this.pyTerm.write('^C\r\n');
          continue;
        }
        if (ch === '\t') {
          this.stdinLine += '\t';
          this.pyTerm.write('\t');
          continue;
        }
        if (ch < ' ') continue;
        this.stdinLine += ch;
        this.pyTerm.write(ch);
      }
      return sends.length ? Promise.all(sends) : undefined;
    },
    erasePyStdinChar() {
      if (!this.pyTerm) return;
      const chars = Array.from(this.stdinLine);
      if (!chars.length) return;
      chars.pop();
      this.stdinLine = chars.join('');
      this.pyTerm.write('\b \b');
    },
    setViewMode(mode) {
      this.viewMode = mode;
      this.$nextTick(() => {
        if (mode === 'terminal') {
          // 手机屏幕小：切到终端时先收起编辑器，把空间让给 xterm；按钮可以再展开。
          if (window.matchMedia('(max-width: 760px)').matches) this.focusOut = true;
          if (!this.pyTerm) this.initPyTerminal();
          if (this.pyTerm) {
            this.pyTerm.fit();
            this.pyTerm.focus();
          }
        }
      });
    },
    toggleFocusOut() {
      this.focusOut = !this.focusOut;
      this.$nextTick(() => {
        if (this.pyTerm) this.pyTerm.fit();
      });
    },
    focusPyTerm() {
      if (this.pyTerm) this.pyTerm.focus();
    },
    fontDown() {
      this.setPyFontSize(this.pyFontSize - 1);
    },
    fontUp() {
      this.setPyFontSize(this.pyFontSize + 1);
    },
    setPyFontSize(size) {
      const next = Math.max(10, Math.min(22, Math.round(size)));
      if (next === this.pyFontSize || !this.pyTerm) return;
      this.pyFontSize = next;
      this.pyTerm.setFontSize(next);
      this.$nextTick(() => {
        if (this.pyTerm) this.pyTerm.fit();
      });
    },
    async pasteTerm() {
      if (!this.pyTerm) return;
      try {
        const text = await this.pyTerm.paste();
        this.showToast(text ? `已粘贴 ${text.length} 字符` : '剪贴板为空');
      } catch (err) {
        this.showToast('粘贴失败：' + this.errText(err));
      }
      this.focusPyTerm();
    },
    async copyText() {
      const text = this.chunks
        .map((c) => (c.kind === 'divider' ? `--- ${c.text} ---\n` : c.text))
        .join('');
      if (!text) {
        this.showToast('没有可复制的文本');
        return;
      }
      try {
        const r = await Xterm.copyToClipboard({ text });
        this.showToast(r.copied ? `已复制 ${text.length} 字符` : '复制失败：剪贴板不可用');
      } catch (err) {
        this.showToast('复制失败：' + this.errText(err));
      }
    },
    showToast(text) {
      this.toast = text;
      if (this.toastTimer) clearTimeout(this.toastTimer);
      this.toastTimer = setTimeout(() => {
        this.toast = '';
        this.toastTimer = null;
      }, 2000);
    },
    async newSession(force = false) {
      if (this.busy && !force) return;
      this.busy = true;
      try {
        if (this.session) {
          try {
            await this.session.terminate();
          } catch (e) {
            /* ignore */
          }
        }
        this.session = await Python.createSession({ name: 'playground' });
        this.sessionId = this.session.sessionId;
        this.sessionState = this.session.state || 'idle';
        this.pythonVersion = this.session.pythonVersion || this.pythonVersion;
        this.rawLog = '';
        this.stdinLine = '';
        if (this.pyTerm) this.pyTerm.reset();
        this.attachListeners();
        if (this.pyTerm) await this.connectPyTerminal();
        this.push('divider', `新会话 ${this.sessionId}（${this.session.pythonVersion || 'CPython'}）`);
      } catch (err) {
        this.push('chunk error', '创建会话失败：' + this.errText(err));
      } finally {
        this.busy = false;
      }
    },
    async terminate() {
      if (!this.session) return;
      try {
        await this.session.terminate();
        this.sessionState = 'terminated';
        this.stdinLine = '';
        this.push('divider', '会话已终止');
      } catch (err) {
        this.push('chunk error', '终止失败：' + this.errText(err));
      }
    },
    loadPreset() {
      const idx = Number(this.preset);
      if (Number.isNaN(idx) || !PRESETS[idx]) return;
      this.code = PRESETS[idx].code;
      if (this.editor) this.editor.setValue(this.code);
      this.preset = '';
      if (this.editor) this.editor.focus();
    },
    async run() {
      if (this.running) return;
      if (!this.session) {
        await this.newSession();
        if (!this.session) return;
      }
      const code = this.editor ? this.editor.getValue() : this.code;
      if (!code.trim()) {
        this.push('chunk error', '（没有代码可运行）');
        return;
      }
      this.running = true;
      const started = performance.now();
      const before = this.chunks.length;
      this.push('divider', '▶ 运行 ' + new Date().toLocaleTimeString());
      try {
        const res = await this.session.exec(code, 120000);
        // 某些平台（Web/降级）输出只在返回值里：监听器没产出时补上
        if (this.chunks.length === before + 1) {
          const out = [];
          if (res && res.stdout) out.push(res.stdout);
          if (res && res.stderr) out.push(res.stderr);
          if (out.length) this.push('chunk stdout', out.join(''));
        }
        if (res && res.result !== null && res.result !== undefined) {
          this.push('chunk result', '→ ' + res.result);
          const line = '\r\n\x1b[32m→ ' + String(res.result) + '\x1b[0m\r\n';
          this.rawLog += line;
          if (this.pyTerm) this.pyTerm.write(line);
        }
        this.sessionState = 'idle';
      } catch (err) {
        const msg = this.errText(err);
        // 原生会以 Python 异常类型作为 code 返回，错误信息里已含类型
        if (!this.chunks.slice(before).some((c) => c.kind === 'chunk error')) {
          this.push('chunk error', msg);
        }
      } finally {
        this.lastDurationMs = Math.round(performance.now() - started);
        this.running = false;
        this.scrollToEnd();
      }
    },
    sendStdin() {
      const text = this.stdinText;
      if (!this.session) {
        this.push('chunk error', '没有会话，无法发送 stdin');
        return;
      }
      const data = text === '' ? '\n' : text + '\n';
      this.session.writeStdin(data).catch((err) => {
        this.push('chunk error', 'stdin 发送失败：' + this.errText(err));
      });
      this.push('chunk stdin', '⏎ ' + (text === '' ? '（空行）' : text));
      if (this.pyTerm) {
        this.pyTerm.write('\r\n\x1b[90m⏎ ' + (text === '' ? '（空行）' : text) + '\x1b[0m\r\n');
      }
      this.stdinText = '';
      this.stdinLine = '';
      if (this.editor) this.editor.focus();
    },
    clearOutput() {
      this.chunks = [];
      this.rawLog = '';
      this.stdinLine = '';
      if (this.pyTerm) this.pyTerm.clear();
    },
    async copyPyVisible() {
      if (!this.pyTerm) return;
      try {
        const r = await this.pyTerm.copyVisible();
        if (!r.length) this.showToast('可见区域没有内容');
        else if (!r.copied) this.showToast('复制失败：剪贴板不可用');
        else this.showToast(`已复制可见区域 ${r.length} 字符`);
      } catch (err) {
        this.showToast('复制失败：' + this.errText(err));
      }
    },
    async copyPyAll() {
      if (!this.pyTerm) return;
      try {
        const r = await this.pyTerm.copyAll();
        if (!r.length) this.showToast('终端没有内容');
        else if (!r.copied) this.showToast('复制失败：剪贴板不可用');
        else this.showToast(`已复制全部 ${r.length} 字符`);
      } catch (err) {
        this.showToast('复制失败：' + this.errText(err));
      }
    },
    push(kind, text) {
      // divider 单独成块；其它输出按“流”合并，避免同一行的分块被拆成多行
      if (kind === 'divider') {
        this.chunks.push({ kind: 'divider', text });
      } else {
        const k = kind.replace('chunk ', '');
        const last = this.chunks[this.chunks.length - 1];
        if (last && last.kind === k) {
          last.text += text;
        } else {
          this.chunks.push({ kind: k, text });
        }
      }
      this.scrollToEnd();
    },
    scrollToEnd() {
      this.$nextTick(() => {
        const pane = this.$refs.outPane;
        if (pane) pane.scrollTop = pane.scrollHeight;
      });
    },
    errText(err) {
      if (!err) return 'unknown';
      return String(err.message || err);
    },
  },
};
</script>

<style scoped>
.pg {
  display: flex;
  flex-direction: column;
  height: calc(100vh - 0px);
  min-height: 480px;
  background: #0f1115;
  color: #d7dae0;
  font-size: 13px;
}
.bar {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 12px;
  background: #161a21;
  border-bottom: 1px solid #262b34;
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
  background: #28303c;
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
.toast {
  padding: 2px 8px;
  border-radius: 999px;
  background: #1f2d22;
  border: 1px solid #2c5c3a;
  color: #9fe0b3;
  font-size: 11px;
  white-space: nowrap;
}
.bar h1 {
  font-size: 14px;
  margin: 0 4px 0 0;
  font-weight: 600;
  color: #e8ebf0;
}
.foot {
  border-top: 1px solid #262b34;
  border-bottom: 0;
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
  text-transform: lowercase;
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
  color: #7f8896;
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}
.sel,
.btn,
.input {
  background: #1e242d;
  color: #d7dae0;
  border: 1px solid #303845;
  border-radius: 6px;
  padding: 4px 10px;
  font-size: 12px;
  font-family: inherit;
}
.btn {
  cursor: pointer;
}
.btn:hover:not(:disabled) {
  background: #28303c;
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
.input {
  flex: 1 1 auto;
  min-width: 120px;
}
.split {
  flex: 1 1 auto;
  display: flex;
  min-height: 0;
}
.split.focus-out .out-pane {
  flex: 1 1 100%;
}
.editor-pane {
  flex: 1 1 55%;
  min-width: 0;
  border-right: 1px solid #262b34;
  overflow: hidden;
}
.editor-host {
  height: 100%;
}
.out-pane {
  flex: 1 1 45%;
  min-width: 0;
  position: relative;
  overflow: hidden;
  background: #0b0d11;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12.5px;
  line-height: 1.5;
}
.text-out {
  position: absolute;
  inset: 0;
  overflow: auto;
  padding: 10px 12px;
}
.py-term-host {
  position: absolute;
  inset: 0;
}
.seg {
  display: inline-flex;
  gap: 0;
}
.segbtn {
  border-radius: 0;
}
.segbtn:first-child {
  border-radius: 6px 0 0 6px;
}
.segbtn:last-child {
  border-radius: 0 6px 6px 0;
  border-left: 0;
}
.segbtn.on {
  background: #2b5cff;
  border-color: #2b5cff;
  color: #fff;
}
.empty {
  color: #667080;
  white-space: pre-wrap;
  line-height: 1.7;
}
.chunk {
  margin: 0;
  white-space: pre-wrap;
  word-break: break-word;
  font-family: inherit;
}
.chunk.stdout {
  color: #d7dae0;
}
.chunk.stderr {
  color: #f0a35e;
}
.chunk.error {
  color: #ff7b7b;
}
.chunk.result {
  color: #69d48f;
}
.chunk.stdin {
  color: #6ea8fe;
}
.divider {
  color: #5b6472;
  margin: 10px 0 4px;
  border-top: 1px dashed #2a303a;
  padding-top: 6px;
  font-size: 11px;
}
.running {
  color: #f0c164;
  margin-top: 6px;
}
.prompt-label {
  font-family: ui-monospace, monospace;
  color: #7f8896;
  font-size: 11px;
}
code {
  color: #9ecbff;
}
.term-foot {
  gap: 6px;
}
@media (max-width: 760px) {
  .pg {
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
  .bar-main .navlink,
  .bar-main .meta {
    display: none;
  }
  .btn,
  .sel {
    padding: 4px 8px;
    font-size: 11px;
  }
  .split {
    flex-direction: column;
  }
  .editor-pane {
    flex: 0 0 38%;
    border-right: 0;
    border-bottom: 1px solid #262b34;
  }
  .out-pane {
    flex: 1 1 62%;
  }
  .foot {
    gap: 5px;
  }
  .foot .input {
    flex: 1 1 auto;
    min-width: 0;
  }
  .term-foot .meta {
    display: none;
  }
}
</style>
