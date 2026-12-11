<template>
  <div class="auto-page">
    <header class="bar">
      <h1>Android 自动化</h1>
      <span class="chip" :class="stopped ? 'bad' : caps.accessibilityEnabled ? 'ok' : 'warn'">
        {{ stopped ? '急停中' : caps.accessibilityEnabled ? '无障碍已开启' : '无障碍未开启' }}
      </span>
      <span class="meta">{{ caps.platform }} · API {{ caps.sdkInt || '-' }}</span>
      <span class="spacer" />
      <router-link class="navlink" to="/">← 首页</router-link>
      <router-link class="navlink" to="/plugin-test">插件测试</router-link>
    </header>

    <main class="content">
      <section class="card">
        <h2>能力与权限</h2>
        <div class="caps">
          <span :class="caps.accessibilityEnabled ? 'yes' : 'no'">无障碍</span>
          <span :class="caps.gestures ? 'yes' : 'no'">手势</span>
          <span :class="caps.root ? 'yes' : 'no'">root</span>
          <span :class="caps.shizukuAuthorized ? 'yes' : 'no'">Shizuku</span>
          <span :class="caps.screenshot ? 'yes' : 'no'">截屏</span>
          <span :class="caps.ocr ? 'yes' : 'no'">OCR</span>
          <span :class="caps.overlay ? 'yes' : 'no'">悬浮窗</span>
          <span :class="caps.emergencyStop ? 'yes' : 'no'">急停</span>
        </div>
        <div class="actions">
          <button class="btn" @click="refresh">刷新能力</button>
          <button class="btn" @click="openAccessibility">无障碍设置</button>
          <button class="btn" @click="openOverlay">悬浮窗设置</button>
          <button class="btn" :disabled="!caps.shizuku || caps.shizukuAuthorized" @click="requestShizuku">
            申请 Shizuku
          </button>
          <button class="btn" @click="checkRoot">检测 root</button>
          <button class="btn" @click="toggleKeepalive">{{ keepalive ? '停止后台保活' : '后台保活' }}</button>
          <button class="btn" @click="resetStop">清除急停标志</button>
        </div>
        <p class="hint">急停：同时按住 <b>音量上 + 音量下</b> 1.5 秒；急停后所有 API 返回 EMERGENCY_STOPPED。</p>
      </section>

      <section class="card">
        <h2>控件树 / 点击</h2>
        <div class="row">
          <input v-model="selectorText" class="input" placeholder="按 text 查找，例如 设置 / Python" />
          <input v-model="selectorId" class="input small" placeholder="或 view id" />
          <button class="btn" @click="dumpTree">dumpTree</button>
          <button class="btn" @click="findNodes">find</button>
          <button class="btn primary" :disabled="!selectorText && !selectorId" @click="tapOn">点击匹配节点</button>
        </div>
        <div class="row">
          <span class="meta">节点数：{{ treeCount }}</span>
          <span class="meta">{{ treeSummary }}</span>
          <span class="spacer" />
          <button class="btn" @click="tapCenter">点击空白处</button>
          <button class="btn" @click="swipeUp">上滑</button>
          <button class="btn" @click="swipeDown">下滑</button>
        </div>
        <pre v-if="treeText" class="output">{{ treeText }}</pre>
      </section>

      <section class="card">
        <h2>按键 / 截屏 / OCR</h2>
        <div class="actions">
          <button class="btn" @click="press('home')">Home</button>
          <button class="btn" @click="press('back')">Back</button>
          <button class="btn" @click="press('recents')">Recents</button>
          <button class="btn" @click="press('enter')">Enter</button>
          <button class="btn" @click="press('tab')">Tab</button>
          <button class="btn primary" @click="takeScreenshot">截屏</button>
          <button class="btn" @click="runOcr">OCR 当前屏幕</button>
        </div>
        <div v-if="screenshotUrl" class="shot-wrap">
          <img :src="screenshotUrl" class="shot" alt="screenshot" />
        </div>
        <pre v-if="ocrText" class="output ocr">{{ ocrText }}</pre>
      </section>

      <section class="card">
        <h2>Shell（root / Shizuku / app）</h2>
        <div class="row">
          <select v-model="shellBackend" class="input small">
            <option value="auto">auto</option>
            <option value="root">root</option>
            <option value="shizuku">shizuku</option>
            <option value="app">app（本地受限）</option>
          </select>
          <input v-model="shellCmd" class="input" placeholder="例如 id; getprop ro.product.model" @keyup.enter="runShell" />
          <button class="btn primary" :disabled="!shellCmd" @click="runShell">执行</button>
        </div>
        <pre v-if="shellOut" class="output">{{ shellOut }}</pre>
      </section>

      <section class="card">
    <h2>原生场景（WebView 后台也继续）</h2>
        <div class="actions">
          <button class="btn primary" @click="runNativeScenario">运行示例场景</button>
          <button class="btn primary" @click="runAcfunScenario">ACFun 完整示例</button>
          <button class="btn" @click="stopNativeScenario">停止场景</button>
          <span class="meta">状态：{{ scenarioStatus }}</span>
        </div>
        <p class="hint">示例：等待 2s → 点击页面左上空白 → 再等待 3s。运行中按音量上+下 1.5s 会立即中止。</p>
        <p class="hint">ACFun 示例：启动 ACFun → 搜索「美食」→ 视频 tab → 第二页第三个视频 → 播放 5s → 发弹幕「赞」→ 暂停 → 最近任务删除。需要已安装 ACFun。</p>
    <pre v-if="scenarioLog" class="output">{{ scenarioLog }}</pre>
  </section>

  <section class="card danger">
        <h2>急停</h2>
        <div class="actions">
          <button class="btn danger" @click="stopAll">立即急停</button>
          <button class="btn" @click="resetStop">解除急停</button>
          <span class="meta">状态：{{ stopped ? '已急停' : '正常' }}</span>
        </div>
        <p class="hint">也可以用实体键：音量上 + 音量下同时按住 1.5 秒。</p>
      </section>

      <p v-if="message" class="toast">{{ message }}</p>
    </main>
  </div>
</template>

<script>
import { Automation } from 'capacitor-automation';
import { BackgroundKeepalive } from 'capacitor-background-keepalive';

export default {
  name: 'AutomationPlayground',
  data() {
    return {
      caps: {
        platform: 'android',
        accessibilityEnabled: false,
        gestures: false,
        root: false,
        shizuku: false,
        shizukuAuthorized: false,
        screenshot: false,
        ocr: false,
        overlay: false,
        emergencyStop: false,
        sdkInt: 0,
      },
      stopped: false,
      keepalive: false,
      selectorText: '',
      selectorId: '',
      treeCount: 0,
      treeSummary: '',
      treeText: '',
      screenshotUrl: '',
      ocrText: '',
      shellBackend: 'auto',
      shellCmd: 'id; getprop ro.product.model',
      shellOut: '',
      message: '',
      listener: null,
      scenarioListener: null,
      scenarioFinishListener: null,
      scenarioStatus: 'idle',
      scenarioLog: '',
      visibilityHandler: null,
    };
  },
  async mounted() {
    await this.refresh();
    this.stopped = (await Automation.isEmergencyStopped()).stopped;
    this.listener = await Automation.addListener('emergencyStop', () => {
      this.stopped = true;
      this.toast('已急停（实体键或 API）');
    });
    this.scenarioListener = await Automation.addListener('scenarioProgress', (event) => {
      this.scenarioStatus = `${event.status || ''} ${event.index ?? ''}/${event.total ?? ''} ${event.type || ''}`.trim();
      if (event.message) this.scenarioLog = `${this.scenarioLog}\n${event.message}`.trim();
    });
    this.scenarioFinishListener = await Automation.addListener('scenarioFinished', (event) => {
      this.scenarioStatus = event.status || 'finished';
      this.scenarioLog = `${this.scenarioLog}\n${event.message || ''}`.trim();
      this.toast(event.status === 'completed' ? '原生场景完成' : `原生场景：${event.status || ''}`);
    });
    this.visibilityHandler = () => {
      if (!document.hidden) this.refreshScenarioStatus();
    };
    document.addEventListener('visibilitychange', this.visibilityHandler);
    await this.refreshScenarioStatus();
  },
  beforeDestroy() {
    if (this.visibilityHandler) {
      document.removeEventListener('visibilitychange', this.visibilityHandler);
      this.visibilityHandler = null;
    }
    if (this.listener) {
      this.listener.remove();
      this.listener = null;
    }
    if (this.scenarioListener) {
      this.scenarioListener.remove();
      this.scenarioListener = null;
    }
    if (this.scenarioFinishListener) {
      this.scenarioFinishListener.remove();
      this.scenarioFinishListener = null;
    }
  },
  methods: {
    async refresh() {
      try {
        this.caps = await Automation.getCapabilities();
        this.stopped = (await Automation.isEmergencyStopped()).stopped;
      } catch (err) {
        this.toast('能力探测失败：' + this.errText(err));
      }
    },
    async openAccessibility() {
      await Automation.openAccessibilitySettings().catch((e) => this.toast(this.errText(e)));
    },
    async openOverlay() {
      await Automation.openOverlaySettings().catch((e) => this.toast(this.errText(e)));
    },
    async requestShizuku() {
      await Automation.requestShizukuPermission().catch((e) => this.toast(this.errText(e)));
      await this.refresh();
      if (!this.caps.shizukuAuthorized) this.toast('请在 Shizuku 弹窗里点「始终允许」');
    },
    async checkRoot() {
      const r = await Automation.isRootAvailable().catch((e) => ({ available: false, error: this.errText(e) }));
      this.toast(r.available ? 'root 可用' : 'root 不可用：' + (r.error || ''));
      await this.refresh();
    },
    async toggleKeepalive() {
      try {
        if (this.keepalive) {
          await BackgroundKeepalive.stop();
          this.keepalive = false;
          this.toast('已停止后台保活');
        } else {
          const st = await BackgroundKeepalive.start({
            mode: 'auto',
            keepScreenOn: true,
            notification: {
              title: 'Android 自动化',
              text: '保持脚本运行',
              subText: 'capacitor-automation',
            },
          });
          this.keepalive = !!st.running;
          this.toast(this.keepalive ? '后台保活已启动（前台服务）' : '后台保活启动失败');
        }
      } catch (err) {
        this.toast('后台保活失败：' + this.errText(err));
      }
    },
    async runNativeScenario() {
      try {
        this.scenarioLog = '';
        const r = await Automation.runScenario({
          name: 'demo',
          steps: [
            { type: 'log', text: '原生场景开始' },
            { type: 'wait', ms: 2000 },
            // 不能点页面中心：中心可能正好是“点击空白处”按钮，按钮再调用 tap 会递归自点。
            { type: 'tap', x: 24, y: 600 },
            { type: 'wait', ms: 3000 },
            { type: 'log', text: '原生场景结束' },
          ],
        });
        this.scenarioStatus = `running ${r.name}`;
        this.toast('原生场景已启动');
      } catch (err) {
        this.toast('场景启动失败：' + this.errText(err));
      }
    },
    async runAcfunScenario() {
      try {
        this.scenarioLog = '';
        const r = await Automation.runScenario({
          name: 'acfun-demo',
          steps: [
            { type: 'log', text: '检查 ACFun 是否安装' },
            { type: 'shell', command: 'pm list packages | grep -q tv.acfundanmaku.video', backend: 'auto' },
            { type: 'log', text: '启动 ACFun' },
            {
              type: 'shell',
              command: 'monkey -p tv.acfundanmaku.video -c android.intent.category.LAUNCHER 1',
              timeoutMs: 15000,
            },
            { type: 'wait', ms: 4000 },

            // 如果出现版本升级弹窗，尽量关闭；没有弹窗时 optional 跳过。
            { type: 'ocrTap', text: '(X)', match: 'exact', timeoutMs: 1200, optional: true },
            { type: 'wait', ms: 500 },

            { type: 'log', text: '打开搜索' },
            { type: 'tap', x: 543, y: 157 },
            { type: 'wait', ms: 1500 },
            { type: 'text', text: '美食' },
            { type: 'wait', ms: 500 },
            { type: 'tap', x: 997, y: 2156 },
            { type: 'wait', ms: 2500 },

            { type: 'log', text: '切到视频并滚动' },
            { type: 'tap', x: 317, y: 267 },
            { type: 'wait', ms: 1800 },
            { type: 'swipe', fromX: 540, fromY: 1900, toX: 540, toY: 600, durationMs: 350 },
            { type: 'wait', ms: 1500 },

            { type: 'log', text: '进入第三个视频' },
            { type: 'ocrTap', text: '比烧烤', match: 'contains', index: 0, timeoutMs: 3000 },
            { type: 'wait', ms: 3500 },

            { type: 'log', text: '播放 5 秒' },
            { type: 'tap', x: 388, y: 940 },
            { type: 'wait', ms: 5000 },

            { type: 'log', text: '发送弹幕 赞' },
            { type: 'ocrTap', text: '戳我发弹幕', match: 'contains', timeoutMs: 2500 },
            { type: 'wait', ms: 800 },
            { type: 'text', text: '赞' },
            { type: 'wait', ms: 500 },
            { type: 'tap', x: 1001, y: 1411 },
            { type: 'wait', ms: 1500 },

            { type: 'log', text: '暂停视频' },
            { type: 'tap', x: 540, y: 700 },
            { type: 'wait', ms: 1000 },
            { type: 'tap', x: 70, y: 1440 },
            { type: 'wait', ms: 1500 },

            { type: 'log', text: '退出并删除最近任务' },
            { type: 'key', name: 'home' },
            { type: 'wait', ms: 1000 },
            { type: 'key', name: 'recents' },
            { type: 'wait', ms: 2500 },
            // MIUI 需要足够长的横向滑动；从卡片内一直滑到屏幕右侧。
            { type: 'shell', command: 'input swipe 100 1100 1000 1100 400', backend: 'auto', optional: true },
            { type: 'wait', ms: 1500 },
            // 双保险：滑动后仍残留时强制结束 ACFun，避免 demo 留下任务。
            { type: 'shell', command: 'am force-stop tv.acfundanmaku.video', backend: 'auto', optional: true },
            { type: 'wait', ms: 1500 },
            { type: 'log', text: 'ACFun 示例完成' },
          ],
        });
        this.scenarioStatus = `running ${r.name}`;
        this.toast('ACFun 示例已启动');
      } catch (err) {
        this.toast('ACFun 场景启动失败：' + this.errText(err));
      }
    },
    async refreshScenarioStatus() {
      try {
        const e = await Automation.isEmergencyStopped();
        this.stopped = !!e.stopped;
        const s = await Automation.getScenarioStatus();
        if (s.status && s.status !== 'idle') {
          this.scenarioStatus = `${s.status} ${s.index ?? ''}/${s.total ?? ''}`.trim();
          if (s.message) this.scenarioLog = `${this.scenarioLog}\n${s.message}`.trim();
        }
      } catch (err) {
        // 页面恢复时状态探测失败不打扰用户
      }
    },
    async stopNativeScenario() {
      await Automation.stopScenario().catch((e) => this.toast(this.errText(e)));
      this.toast('已请求停止场景');
    },
    async dumpTree() {
      try {
        const t = await Automation.dumpTree({ maxNodes: 300, visibleOnly: true });
        this.treeCount = this.countNodes(t.nodes);
        this.treeSummary = t.packageName ? 'package: ' + t.packageName : '';
        this.treeText = JSON.stringify(t.nodes.slice(0, 20), null, 2);
        this.toast('dumpTree 完成');
      } catch (err) {
        this.toast('dumpTree 失败：' + this.errText(err));
      }
    },
    countNodes(nodes) {
      if (!nodes) return 0;
      return nodes.reduce((sum, n) => sum + 1 + this.countNodes(n.children), 0);
    },
    async findNodes() {
      try {
        const r = await Automation.find({
          text: this.selectorText || undefined,
          id: this.selectorId || undefined,
        });
        this.treeCount = r.nodes.length;
        this.treeText = JSON.stringify(r.nodes, null, 2);
        this.toast('找到 ' + r.nodes.length + ' 个节点');
      } catch (err) {
        this.toast('find 失败：' + this.errText(err));
      }
    },
    async tapOn() {
      try {
        const r = await Automation.tapOn({
          text: this.selectorText || undefined,
          id: this.selectorId || undefined,
        });
        this.toast(r.tapped ? '已点击匹配节点' : '没有找到可点击节点');
        await this.dumpTree();
      } catch (err) {
        this.toast('点击失败：' + this.errText(err));
      }
    },
    async tapCenter() {
      const s = await Automation.getScreenInfo();
      // 固定点屏幕中心会点中这个按钮自身，按钮再调用 tap 会形成无限递归；
      // 改为点击上方空白区域，仍能验证点击 API。
      const x = Math.round(s.width / 2);
      const y = Math.round(s.height * 0.25);
      await Automation.tap({ x, y }).catch((e) =>
        this.toast(this.errText(e)),
      );
      this.toast('已点击屏幕上方空白处');
    },
    async swipeUp() {
      const s = await Automation.getScreenInfo();
      await Automation.swipe({
        fromX: Math.round(s.width * 0.5),
        fromY: Math.round(s.height * 0.75),
        toX: Math.round(s.width * 0.5),
        toY: Math.round(s.height * 0.3),
        durationMs: 300,
      }).catch((e) => this.toast(this.errText(e)));
      this.toast('已上滑');
    },
    async swipeDown() {
      const s = await Automation.getScreenInfo();
      await Automation.swipe({
        fromX: Math.round(s.width * 0.5),
        fromY: Math.round(s.height * 0.3),
        toX: Math.round(s.width * 0.5),
        toY: Math.round(s.height * 0.75),
        durationMs: 300,
      }).catch((e) => this.toast(this.errText(e)));
      this.toast('已下滑');
    },
    async press(name) {
      try {
        const r = await Automation.key({ name });
        this.toast(name + ' → ' + r.backend);
      } catch (err) {
        this.toast(name + ' 失败：' + this.errText(err));
      }
    },
    async takeScreenshot() {
      try {
        const s = await Automation.screenshot();
        this.screenshotUrl = 'data:image/png;base64,' + s.base64;
        this.toast(`截屏 ${s.width}×${s.height}`);
      } catch (err) {
        this.toast('截屏失败：' + this.errText(err));
      }
    },
    async runOcr() {
      try {
        const r = await Automation.ocr();
        this.ocrText = r.text;
        this.toast(`OCR 完成：${r.blocks.length} 块`);
      } catch (err) {
        this.toast('OCR 失败：' + this.errText(err));
      }
    },
    async runShell() {
      if (!this.shellCmd) return;
      this.shellOut = '… 执行中';
      try {
        const r = await Automation.shell({
          command: this.shellCmd,
          backend: this.shellBackend,
          timeoutMs: 20000,
        });
        this.shellOut =
          `[${r.backend}] code=${r.code}${r.timedOut ? ' timeout' : ''}\n` +
          (r.stdout || '') +
          (r.stderr ? '\n--- stderr ---\n' + r.stderr : '');
      } catch (err) {
        this.shellOut = '失败：' + this.errText(err);
      }
    },
    async stopAll() {
      await Automation.emergencyStop();
      this.stopped = true;
      this.toast('已急停');
    },
    async resetStop() {
      await Automation.resetEmergencyStop();
      this.stopped = false;
      this.toast('已解除急停');
    },
    toast(text) {
      this.message = text;
      setTimeout(() => {
        if (this.message === text) this.message = '';
      }, 2500);
    },
    errText(err) {
      return String((err && err.message) || err);
    },
  },
};
</script>

<style scoped>
.auto-page {
  min-height: 100vh;
  height: 100vh;
  overflow-y: auto;
  overflow-x: hidden;
  -webkit-overflow-scrolling: touch;
  background: #0f1115;
  color: #d7dae0;
  font-size: 13px;
}
.bar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  padding: 8px 12px;
  background: #161a21;
  border-bottom: 1px solid #262b34;
  position: sticky;
  top: 0;
  z-index: 5;
}
.bar h1 {
  font-size: 14px;
  margin: 0;
  color: #e8ebf0;
}
.navlink {
  font-size: 11px;
  color: #7fa6ff;
  text-decoration: none;
}
.spacer {
  flex: 1 1 auto;
}
.chip {
  border-radius: 999px;
  padding: 1px 8px;
  font-size: 11px;
  background: #232a34;
  color: #9aa4b2;
}
.chip.ok {
  background: #14301f;
  color: #69d48f;
}
.chip.warn {
  background: #33280f;
  color: #f0c164;
}
.chip.bad {
  background: #3a1717;
  color: #f08a8a;
}
.meta {
  font-size: 11px;
  color: #7f8896;
  font-family: ui-monospace, Menlo, monospace;
}
.content {
  padding: 10px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.card {
  background: #161a21;
  border: 1px solid #262b34;
  border-radius: 10px;
  padding: 10px 12px;
}
.card.danger {
  border-color: #4a2424;
}
.card h2 {
  margin: 0 0 8px;
  font-size: 13px;
  color: #e8ebf0;
  font-weight: 600;
}
.caps {
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
  margin-bottom: 8px;
}
.caps span {
  font-size: 11px;
  padding: 2px 8px;
  border-radius: 999px;
  background: #232a34;
  color: #8b94a1;
}
.caps .yes {
  background: #14301f;
  color: #69d48f;
}
.caps .no {
  background: #3a1717;
  color: #f08a8a;
}
.actions,
.row {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}
.row {
  margin-bottom: 6px;
}
.btn,
.input,
select.input {
  background: #1e242d;
  color: #d7dae0;
  border: 1px solid #303845;
  border-radius: 6px;
  padding: 4px 9px;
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
}
.btn.primary {
  background: #2b5cff;
  border-color: #2b5cff;
  color: #fff;
}
.btn.danger {
  background: #c0392b;
  border-color: #c0392b;
  color: #fff;
}
.input {
  flex: 1 1 180px;
  min-width: 100px;
}
.input.small {
  flex: 0 1 130px;
}
.output {
  margin: 6px 0 0;
  max-height: 260px;
  overflow: auto;
  padding: 8px;
  background: #0b0d11;
  border: 1px solid #202631;
  border-radius: 6px;
  font-family: ui-monospace, Menlo, monospace;
  font-size: 11px;
  white-space: pre-wrap;
  word-break: break-word;
}
.output.ocr {
  color: #b9d7b9;
}
.shot-wrap {
  margin-top: 8px;
  max-height: 300px;
  overflow: auto;
  border: 1px solid #202631;
  border-radius: 6px;
}
.shot {
  display: block;
  width: 100%;
  height: auto;
}
.hint {
  margin: 8px 0 0;
  color: #6f7987;
  font-size: 11px;
  line-height: 1.6;
}
.toast {
  position: fixed;
  left: 50%;
  bottom: 18px;
  transform: translateX(-50%);
  background: #1f2d22;
  border: 1px solid #2c5c3a;
  color: #9fe0b3;
  border-radius: 999px;
  padding: 6px 14px;
  font-size: 12px;
  z-index: 20;
}
@media (max-width: 600px) {
  .bar .navlink {
    display: none;
  }
  .content {
    padding: 8px;
  }
  .bar {
    padding: 6px 8px;
  }
  .input {
    flex: 1 1 100%;
  }
}
</style>
