<template>
  <div class="xp">
    <header class="bar">
      <h1>xterm.js 实验台</h1>
      <router-link class="navlink" to="/">← 首页</router-link>
      <router-link class="navlink" to="/terminal">Linux 终端</router-link>
      <router-link class="navlink" to="/python">Python</router-link>
      <span class="chip" :class="compat.ok ? 'ok' : 'error'">
        {{ compat.ok ? 'xterm ready' : 'xterm 不兼容' }}
      </span>
      <span class="meta">{{ platformText }}</span>
      <span class="spacer" />
      <select v-model="theme" class="sel" @change="applyTheme">
        <option value="dark">dark</option>
        <option value="light">light</option>
        <option value="solarized-dark">solarized</option>
        <option value="linux">linux</option>
      </select>
      <button class="btn" @click="demoAnsi">ANSI 演示</button>
      <button class="btn" @click="demoCjk">中文/长行</button>
      <button class="btn" @click="clear">清屏</button>
      <button class="btn" @click="resetTerm">重置</button>
      <button class="btn" @click="fit">Fit</button>
    </header>

    <main ref="host" class="host" @click="focusTerm" />

    <footer class="bar foot">
      <label class="toggle">
        <input v-model="localEcho" type="checkbox" />
        本地回显
      </label>
      <label class="toggle">
        <input v-model="keepAwake" type="checkbox" @change="toggleKeepAwake" />
        屏幕常亮
      </label>
      <button class="btn" :disabled="!hasSelection" @click="copySelection">复制选中</button>
      <button class="btn" @click="copyVisible">复制可见</button>
      <button class="btn" @click="copyAll">复制全部</button>
      <button class="btn" @click="paste">粘贴</button>
      <button class="btn" @click="haptic">触感</button>
      <button class="btn" @click="openLink">打开链接</button>
      <span class="spacer" />
      <span class="meta">id={{ termId || '—' }} · {{ cols }}×{{ rows }} · {{ platformText }}</span>
    </footer>

    <section v-if="showReport" class="report">
      <div class="report-head">
        <strong>{{ report.ok ? 'SELF-TEST PASS' : 'SELF-TEST FAIL' }}</strong>
        <span class="meta">{{ report.durationMs }} ms</span>
        <span class="spacer" />
        <button class="btn" @click="showReport = false">关闭</button>
      </div>
      <ul class="checks">
        <li v-for="item in report.checks" :key="item.name" :class="item.ok ? 'pass' : 'fail'">
          <span class="mark">{{ item.ok ? '✓' : '✗' }}</span>
          <span class="name">{{ item.name }}</span>
          <span class="detail">{{ item.detail }}</span>
        </li>
        <li v-for="item in report.skips" :key="'s' + item.name" class="skip">
          <span class="mark">–</span>
          <span class="name">{{ item.name }}</span>
          <span class="detail">{{ item.detail }}</span>
        </li>
      </ul>
    </section>
  </div>
</template>

<script>
import { Capacitor } from '@capacitor/core';
import { Xterm } from 'capacitor-xterm';

export default {
  name: 'XtermPlayground',
  data() {
    return {
      theme: 'dark',
      termId: '',
      cols: 0,
      rows: 0,
      localEcho: true,
      keepAwake: false,
      hasSelection: false,
      compat: { ok: false, missing: ['未初始化'] },
      report: { ok: false, checks: [], skips: [], durationMs: 0 },
      showReport: false,
    };
  },
  computed: {
    platformText() {
      return Capacitor.getPlatform();
    },
  },
  async mounted() {
    this.compat = Xterm.checkCompatibility();
    this.term = Xterm.createTerminal({
      container: this.$refs.host,
      theme: this.theme,
      focus: false,
      onData: (data) => this.onTermData(data),
    });
    this.termId = this.term.id;
    this.term.onResize(({ cols, rows }) => {
      this.cols = cols;
      this.rows = rows;
    });
    this.term.onSelectionChange(() => {
      this.hasSelection = this.term.hasSelection();
    });
    const size = this.term.getSize();
    this.cols = size.cols;
    this.rows = size.rows;

    this.term.writeln('\x1b[1;36mcapacitor-xterm\x1b[0m — xterm.js 在 WebView 里直接渲染。');
    this.term.writeln('点「ANSI 演示」看颜色/光标；测好之后可以把它接到 Linux/Python 输出。');
    this.term.writeln('在下面直接打字会走 xterm 的 onData（本地回显，仅演示）。');
    this.term.writeln('');

    // 等待布局稳定后再 fit（容器刚挂载时可能还没有尺寸）
    this.$nextTick(() => this.term && this.term.fit());

    if (this.$route.query.autotest === '1') {
      this.$nextTick(() => this.runSelfTest());
    }
  },
  beforeDestroy() {
    if (this.term) {
      Xterm.keepScreenOn({ enabled: false }).catch(() => {});
      this.term.dispose();
      this.term = null;
    }
  },
  methods: {
    onTermData(data) {
      if (this.localEcho && this.term) {
        this.term.write(data.replace(/\r\n/g, '\r\n').replace(/\r/g, '\r\n'));
      }
    },
    applyTheme() {
      if (this.term) this.term.setTheme(this.theme);
    },
    demoAnsi() {
      if (!this.term) return;
      const t = this.term;
      t.write('\r\n\x1b[1m粗体\x1b[0m  \x1b[31m红\x1b[32m绿\x1b[33m黄\x1b[34m蓝\x1b[35m紫\x1b[36m青\x1b[0m  \x1b[7m反显\x1b[0m\r\n');
      t.write('\x1b[41m 背景红 \x1b[0m \x1b[4m下划线\x1b[0m \x1b]0;xterm 演示\x07');
      t.write('\x1b[2J\x1b[H');
      t.writeln('\x1b[32m✔\x1b[0m 清屏 + 光标归位（ESC[2J ESC[H）已执行');
      t.writeln('光标移动：' + '→'.repeat(3) + '\x1b[4D← 用 ESC[4D 回退');
      t.writeln('256 色：\x1b[38;5;39m38;5;39\x1b[0m \x1b[38;5;208m38;5;208\x1b[0m \x1b[48;5;236m背景 236\x1b[0m');
      t.writeln('');
    },
    demoCjk() {
      if (!this.term) return;
      this.term.writeln('\r\n中文宽字符测试：你好，终端 🚀，次の行 also fine.');
      const long = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789'.repeat(4);
      this.term.writeln('长行自动换行：' + long);
      this.term.writeln('\x1b[38;2;255;135;0m真彩色（24-bit）\x1b[0m');
      this.term.writeln('');
    },
    clear() {
      if (this.term) this.term.clear();
      this.hasSelection = false;
    },
    resetTerm() {
      if (this.term) this.term.reset();
      this.hasSelection = false;
    },
    fit() {
      if (this.term) this.term.fit();
    },
    focusTerm() {
      if (this.term) this.term.focus();
    },
    async toggleKeepAwake() {
      const res = await Xterm.keepScreenOn({ enabled: this.keepAwake }).catch(() => null);
      if (res) this.keepAwake = !!res.enabled;
    },
    async copySelection() {
      const text = this.term ? await this.term.copySelection() : '';
      if (!text) this.flash('先选中一段文本');
      else this.flash(`已复制选中 ${text.length} 字符`);
    },
    async copyVisible() {
      if (!this.term) return;
      try {
        const r = await this.term.copyVisible();
        if (!r.length) this.flash('可见区域没有内容');
        else if (!r.copied) this.flash('复制失败：剪贴板不可用');
        else this.flash(`已复制可见区域 ${r.length} 字符`);
      } catch (err) {
        this.flash('复制失败：' + this.errText(err));
      }
    },
    async copyAll() {
      if (!this.term) return;
      try {
        const r = await this.term.copyAll();
        if (!r.length) this.flash('终端没有内容');
        else if (!r.copied) this.flash('复制失败：剪贴板不可用');
        else this.flash(`已复制全部 ${r.length} 字符`);
      } catch (err) {
        this.flash('复制失败：' + this.errText(err));
      }
    },
    async paste() {
      if (!this.term) return;
      try {
        await this.term.paste();
      } catch (err) {
        this.flash('粘贴失败：' + this.errText(err));
      }
    },
    async haptic() {
      await Xterm.hapticFeedback({ style: 'light' }).catch(() => {});
      this.flash('触感已触发（桌面浏览器可能没有）');
    },
    async openLink() {
      try {
        await Xterm.openExternal({ url: 'https://xtermjs.org/' });
      } catch (err) {
        this.flash('打开失败：' + this.errText(err));
      }
    },
    flash(text) {
      if (this.term) this.term.writeln('\x1b[90m[' + text + ']\x1b[0m');
    },
    errText(err) {
      return err && err.message ? err.message : String(err);
    },

    /** ---------------- 自检（?autotest=1；CI/真机都能跑，不需要 Linux VM） ---------------- */
    async runSelfTest() {
      const started = performance.now();
      const checks = [];
      const skips = [];
      const check = (name, ok, detail = '') => {
        checks.push({ name, ok: !!ok, detail: String(detail) });
        return !!ok;
      };
      const writeAndWait = (t, data) =>
        new Promise((resolve) => {
          t.term.write(data, resolve);
        });
      const lineText = (t, index) => {
        const line = t.term.buffer.active.getLine(index);
        return line ? line.translateToString(true) : '';
      };
      const wait = (ms) => new Promise((r) => setTimeout(r, ms));

      let testTerm = null;
      try {
        const compat = Xterm.checkCompatibility();
        check('compatibility', compat.ok, compat.ok ? 'xterm API OK' : compat.missing.join(', '));

        // 隐藏容器：要有尺寸，fit 才有效
        const host = document.createElement('div');
        host.style.cssText = 'position:fixed;left:-10000px;top:0;width:640px;height:320px;';
        document.body.appendChild(host);
        testTerm = Xterm.createTerminal({ container: host, theme: 'dark', fit: true });
        await wait(80);
        const size = testTerm.getSize();
        check('create+fit', size.cols > 10 && size.rows > 3, size.cols + 'x' + size.rows);
        check('registry', Xterm.getTerminal(testTerm.id) === testTerm, testTerm.id);

        await writeAndWait(testTerm, '\x1b[31mRED\x1b[0m 中文OK\r\n');
        const text0 = lineText(testTerm, 0);
        check('ansi+cjk', text0.includes('RED') && text0.includes('中文OK'), text0);

        // onData：input() 模拟用户输入
        let typed = '';
        const offData = testTerm.onData((d) => {
          typed += d;
        });
        testTerm.term.input('A');
        await wait(20);
        offData();
        check('onData', typed === 'A', JSON.stringify(typed));

        testTerm.resize(72, 20);
        check('resize', testTerm.getSize().cols === 72 && testTerm.getSize().rows === 20, JSON.stringify(testTerm.getSize()));

        // connect：通用双向接线（插件不认识 Linux/Python，只认 output/input 回调）
        let outWrite = null;
        let outputRemoved = false;
        let inputWritten = '';
        const conn = testTerm.connect({
          output: (write) => {
            outWrite = write;
            return () => {
              outputRemoved = true;
            };
          },
          input: (data) => {
            inputWritten += data;
          },
          transformInput: (data) => data.replace(/\r/g, '\n'),
        });
        await conn.ready;
        check('connect ready', typeof outWrite === 'function', typeof outWrite);
        outWrite('\x1b[32mGREEN\x1b[0m left\r\n');
        await wait(30);
        let connectBuffer = '';
        for (let i = 0; i < testTerm.term.buffer.active.length; i += 1) {
          connectBuffer += lineText(testTerm, i) + '\n';
        }
        check(
          'connect output',
          connectBuffer.includes('GREEN'),
          connectBuffer.replace(/\s+/g, ' ').slice(-80),
        );
        testTerm.term.input('B');
        testTerm.term.input('\r');
        await wait(20);
        check('connect input', inputWritten === 'B\n', JSON.stringify(inputWritten));
        await conn.detach();
        check('connect detach', outputRemoved === true, String(outputRemoved));

        // connect 单向 + convertEol：`\n` 应该真的换到行首（不再是阶梯状）
        let lineWriter = null;
        const conn2 = testTerm.connect({
          output: (write) => {
            lineWriter = write;
          },
          convertEol: true,
        });
        await conn2.ready;
        lineWriter('EOL-A\nEOL-B\n');
        await wait(30);
        const lines = [];
        for (let i = 0; i < testTerm.term.buffer.active.length; i += 1) {
          lines.push(lineText(testTerm, i));
        }
        const eolIndex = lines.lastIndexOf('EOL-A');
        check(
          'connect convertEol',
          eolIndex >= 0 && lines[eolIndex + 1] === 'EOL-B',
          JSON.stringify(lines.slice(-6)),
        );
        await conn2.detach();

        // 缓冲区文本 / 行选中：移动端一键复制的基础
        const bufferText = testTerm.getBufferText();
        check(
          'bufferText',
          bufferText.includes('RED') && bufferText.includes('EOL-A') && bufferText.includes('EOL-B'),
          bufferText.replace(/\s+/g, ' ').slice(-100),
        );
        const visibleText = testTerm.getBufferText({ includeScrollback: false });
        check('visibleText', visibleText.includes('EOL-A'), visibleText.length + ' chars');
        testTerm.selectLines(eolIndex, eolIndex);
        check(
          'selectLines',
          testTerm.hasSelection() && testTerm.getSelection().includes('EOL-A'),
          JSON.stringify(testTerm.getSelection()),
        );
        testTerm.clearSelection();

        // 原生小工具
        const caps = await Xterm.getCapabilities();
        check('capabilities', caps && typeof caps.platform === 'string', JSON.stringify(caps));
        const isWeb = Capacitor.getPlatform() === 'web';
        const copy = await Xterm.copyToClipboard({ text: 'xterm-selftest' });
        if (isWeb && !(copy && copy.copied)) {
          // 浏览器要求用户手势才允许写剪贴板；自检是页面加载后自动跑的，没有手势。
          skips.push({ name: 'clipboard write', detail: '浏览器需要用户手势（真实点击「复制选中」可用）' });
        } else {
          check('clipboard write', copy && copy.copied === true, JSON.stringify(copy));
        }
        try {
          const read = await Xterm.readClipboard();
          check('clipboard read', typeof read.text === 'string', JSON.stringify(read.text).slice(0, 40));
        } catch (err) {
          if (isWeb) {
            skips.push({ name: 'clipboard read', detail: this.errText(err) });
          } else {
            check('clipboard read', false, this.errText(err));
          }
        }

        // copyBuffer：不依赖选中，直接从缓冲区复制（移动端主路径）
        const bufferCopy = await testTerm.copyBuffer({ maxLines: 30 });
        if (isWeb && !bufferCopy.copied) {
          skips.push({ name: 'copyBuffer', detail: '浏览器需要用户手势（真实按钮可用）' });
        } else {
          let copiedText = '';
          try {
            copiedText = (await Xterm.readClipboard()).text;
          } catch (err) {
            copiedText = '';
          }
          check(
            'copyBuffer',
            bufferCopy.copied === true &&
              bufferCopy.length > 0 &&
              copiedText.includes('EOL-B'),
            JSON.stringify({ copied: bufferCopy.copied, length: bufferCopy.length }),
          );
        }
        const keep = await Xterm.keepScreenOn({ enabled: true });
        await Xterm.keepScreenOn({ enabled: false });
        check('keepScreenOn', keep && typeof keep.enabled === 'boolean', JSON.stringify(keep));
        await Xterm.hapticFeedback({ style: 'light' });
        check('haptic', true, 'resolved');
        let invalidRejected = false;
        try {
          await Xterm.openExternal({ url: 'javascript:alert(1)' });
        } catch (err) {
          const code = String((err && err.code) || '');
          const message = String(err && err.message ? err.message : err);
          invalidRejected = code === 'INVALID_URL' || /INVALID_URL/.test(message);
        }
        check('openExternal guard', invalidRejected, 'javascript: 被拒绝');

        testTerm.dispose();
        const disposedId = testTerm.id;
        testTerm = null;
        host.remove();
        check('dispose', Xterm.getTerminal(disposedId) === undefined, disposedId + ' removed');
      } catch (err) {
        check('unexpected error', false, this.errText(err));
        if (testTerm) {
          try {
            testTerm.dispose();
          } catch (e) {
            /* ignore */
          }
        }
      }

      const report = {
        ok: checks.every((c) => c.ok),
        platform: Capacitor.getPlatform(),
        durationMs: Math.round(performance.now() - started),
        checks,
        skips,
      };
      this.report = report;
      this.showReport = true;
      window.__XTERM_SELFTEST = report;
      console.log('XTERM_SELFTEST ' + JSON.stringify(report));
    },
  },
};
</script>

<style scoped>
.xp {
  display: flex;
  flex-direction: column;
  height: 100vh;
  min-height: 420px;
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
.chip.error {
  background: #3a1717;
  color: #f08a8a;
}
.meta {
  font-size: 11px;
  color: #77808d;
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}
.sel,
.btn {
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
.btn:hover {
  background: #27303b;
}
.host {
  flex: 1 1 auto;
  min-height: 0;
  overflow: hidden;
  padding: 8px 10px;
  cursor: text;
}
.foot {
  border-top: 1px solid #232a33;
  border-bottom: 0;
}
.toggle {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 12px;
  color: #aab3c0;
}
.report {
  flex: 0 0 auto;
  max-height: 40vh;
  overflow: auto;
  border-top: 1px solid #2f3743;
  background: #0f1319;
  padding: 8px 12px;
}
.report-head {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 6px;
}
.checks {
  list-style: none;
  margin: 0;
  padding: 0;
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 11.5px;
}
.checks li {
  display: flex;
  gap: 8px;
  padding: 2px 0;
  border-bottom: 1px dashed #1c222b;
}
.checks li .mark {
  width: 14px;
  color: #5b6472;
}
.checks li.pass .mark {
  color: #69d48f;
}
.checks li.fail .mark,
.checks li.fail .name {
  color: #f08a8a;
}
.checks li.skip .mark {
  color: #f0c164;
}
.checks li .name {
  flex: 0 0 180px;
  color: #cfd6df;
}
.checks li .detail {
  flex: 1 1 auto;
  color: #8b94a1;
  word-break: break-all;
}
</style>
