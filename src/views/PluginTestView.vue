<template>
  <div class="plugin-test">
    <h1>插件自检</h1>
    <p class="hint">当前平台：{{ platform }} · 原生可用：{{ isNative }}</p>

    <section class="card">
      <h2>NativeBasics</h2>
      <div class="actions">
        <button @click="runEcho">echo</button>
        <button @click="runToast">showToast</button>
        <button @click="loadDeviceInfo">getDeviceInfo</button>
      </div>
    </section>

    <section class="card">
      <h2>NativeStatusBar</h2>
      <div class="actions">
        <button v-for="item in colors" :key="item.value" @click="applyColor(item.value)">
          {{ item.label }}
        </button>
      </div>
      <div class="actions">
        <button @click="applyStyle('light')">亮色图标</button>
        <button @click="applyStyle('dark')">暗色图标</button>
        <button @click="applyStyle('default')">默认</button>
        <button @click="loadStatusBarInfo">getInfo</button>
      </div>
    </section>

    <section class="card">
      <h2>SetForceDark</h2>
      <div class="actions">
        <button @click="applyTheme('system')">跟随系统</button>
        <button @click="applyTheme('light')">强制亮色</button>
        <button @click="applyTheme('dark')">强制暗色</button>
        <button @click="loadDarkInfo">主题信息</button>
      </div>
      <div class="actions">
        <button @click="toggleForceDark(true)">forceDark ON</button>
        <button @click="toggleForceDark(false)">forceDark OFF</button>
      </div>
    </section>

    <section class="card">
      <h2>SystemInfo</h2>
      <div class="actions">
        <button @click="loadSystemInfo">读取系统信息</button>
      </div>
      <p class="hint">
        屏幕/视口/安全区/系统栏/系统/WebView 等综合信息；viewport.css 就是 CSS 里 100% 的大小。
      </p>
    </section>

    <section class="card">
      <h2>Rotation</h2>
      <div class="actions">
        <button @click="loadRotation">读取旋转状态</button>
        <button @click="startRotationListen">开始监听</button>
        <button @click="stopRotationListen">停止监听</button>
      </div>
      <div class="actions">
        <button @click="lockLandscape">锁定横屏</button>
        <button @click="lockPortrait">锁定竖屏</button>
        <button @click="unlockRotation">解锁（自动旋转）</button>
        <button @click="loadRotationLock">读取锁定状态</button>
      </div>
      <p class="hint">
        开始监听后旋转设备（模拟器可用 adb emu rotate），output 会打印 rotationChanged 事件；
        停止监听即解除。「锁定横屏」可用于视频全屏播放场景。
      </p>
    </section>

    <section class="card">
      <h2>Fullscreen</h2>
      <div class="actions">
        <button @click="fullscreenEnter">进入全屏</button>
        <button @click="fullscreenExit">退出全屏</button>
        <button @click="fullscreenToggle">切换全屏</button>
        <button @click="loadFullscreenState">读取全屏状态</button>
      </div>
      <div class="actions">
        <button @click="startFullscreenListen">监听全屏变化</button>
        <button @click="stopFullscreenListen">取消全屏监听</button>
      </div>
      <p class="hint">
        进入全屏会隐藏状态栏和导航栏，内容完整铺满屏幕；退出后恢复。
      </p>
    </section>

    <section class="card">
      <h2>KeyboardAvoiding</h2>
      <div class="actions">
        <button @click="enableKeyboardAvoid">开启避让</button>
        <button @click="disableKeyboardAvoid">关闭避让</button>
        <button @click="loadKeyboardState">读取键盘状态</button>
      </div>
      <div class="actions">
        <button @click="startKeyboardListen">监听键盘</button>
        <button @click="stopKeyboardListen">停止键盘监听</button>
      </div>
      <input
        class="kb-input"
        type="text"
        placeholder="点这里弹出软键盘测试"
      />
      <p class="hint">
        点输入框弹出键盘后，output 会打印 keyboardChanged 事件（含键盘高度）；开启避让时
        WebView 会自动缩到键盘上方。
      </p>
    </section>

    <section class="card">
      <h2>NativeFiles</h2>
      <div class="actions">
        <button @click="pickFiles">选择文件</button>
        <button @click="pickFolders">选择文件夹</button>
        <button @click="probeNativeFiles">文件 API 自检</button>
      </div>
      <div class="actions">
        <button @click="loadAppDirectories">应用目录</button>
        <button @click="checkAllFilesAccess">检查全文件权限</button>
        <button @click="requestAllFilesAccess">申请全文件权限</button>
      </div>
      <p class="hint">
        全部 API 使用<strong>真实绝对路径</strong>（可直接拼路径）；选择器需要手动操作。
        「应用目录」会逐个调用 23 个单条路径 API（某个取不到不影响其它）。
        读写公共目录（如 /storage/emulated/0/Documents）在 Android 11+ 需要「所有文件访问权限」，
        App 私有目录（getAppExternalFilesDir 等）任何版本都免权限。
      </p>
    </section>

    <section class="card">
      <h2>CppBridge（C/C++ 模板）</h2>
      <div class="actions">
        <button @click="cppCoreInfo">核心信息</button>
        <button @click="cppAdd">add（C++）</button>
        <button @click="cppCAdd">cAdd（C）</button>
        <button @click="cppCStrlen">strlen（C）</button>
      </div>
      <div class="actions">
        <button @click="cppBufferSelfTest">内存块自检（4MB）</button>
        <button @click="cppBufferBigTest">64MB 计时</button>
        <button @click="cppBufferStats">缓冲统计</button>
      </div>
      <p class="hint">
        <code>add</code> 由 C++ 编译单元实现，<code>cAdd</code>/<code>strlen</code> 由<b>纯 C</b> 编译单元实现；
        内存块 API 用 native 指针句柄在 C/C++ 与 native 之间零拷贝操作，<b>数据不过 JS 桥</b>。
        ⚠️ 句柄是 danger API：必须 free，进程重启失效，不要并发写同一 handle。
      </p>
    </section>

    <section class="card">
      <h2>文件 URL（Capacitor 内置 convertFileSrc）</h2>
      <div class="actions">
        <button @click="urlSchemeFetch">fetch 读取</button>
        <button @click="urlSchemeRange">fetch Range</button>
        <button @click="urlSchemeImage">图片加载</button>
        <button @click="urlSchemeScript">动态 script</button>
      </div>
      <div class="actions">
        <button @click="urlSchemeAll">一键自检</button>
        <button @click="urlSchemeCleanup">清理测试文件</button>
      </div>
      <img v-if="urlPreview" :src="urlPreview" class="url-preview" alt="scheme preview" />
      <p class="hint">
        Capacitor 内置把<strong>文件路径</strong>转成 WebView 可访问的 URL：
        Android 是 <code>https://localhost/_capacitor_file_/&lt;绝对路径&gt;</code>，
        iOS 是 <code>capacitor://localhost/_capacitor_file_/&lt;绝对路径&gt;</code>。
        不需要任何第三方插件；底层已支持 Range（视频拖动进度条）。
      </p>
    </section>

    <section class="card">
      <h2>ForegroundState</h2>
      <div class="actions">
        <button @click="loadForegroundState">读取应用状态</button>
        <button @click="startForegroundStateListen">监听状态变化</button>
        <button @click="stopForegroundStateListen">停止状态监听</button>
      </div>
      <p class="hint">
        切到后台再回到前台，output 会打印 stateChanged 事件（含 backgroundDuration 后台时长）。
      </p>
    </section>

    <section class="card">
      <h2>DataChannel</h2>
      <div class="actions">
        <button @click="startHttpServer">启动 HTTP</button>
        <button @click="stopHttpServer">停止 HTTP</button>
        <button @click="startWsServer">启动 WS</button>
        <button @click="stopWsServer">停止 WS</button>
      </div>
      <div class="actions">
        <button @click="dataChannelUpload">上传 10MB</button>
        <button @click="dataChannelUploadChunked">分块上传 100MB</button>
        <button @click="dataChannelDownload">下载测试文件</button>
        <button @click="dataChannelWebSocket">WS 回显 1MB</button>
      </div>
      <div class="actions">
        <input ref="dcFileInput" class="kb-input" type="file" style="flex: 1" />
        <button @click="dataChannelUploadFile">上传所选文件</button>
        <button @click="loadDataChannelInfo">读取信息</button>
        <button @click="startWithCustomRoot">自定义目录启动</button>
        <button @click="revokeAllDataOtps">撤销所有 OTP</button>
      </div>
      <p class="hint">
        HTTP / WS 独立启停；OTP 通过桥下发（抓包看不到），一次性 OTP 用完即废；
        媒体 reusable OTP 用完必须 revoke。
      </p>
    </section>

    <section class="card">
      <h2>BackButton（返回键拦截）</h2>
      <div class="actions">
        <button @click="backButtonEnable">开启拦截</button>
        <button @click="backButtonDisable">关闭拦截</button>
        <button @click="backButtonState">读取状态</button>
        <button @click="backButtonCanGoBack">canGoBack</button>
        <button @click="backButtonGoBack">goBack</button>
        <button @click="backButtonMinimize">最小化</button>
      </div>
      <p class="hint">
        开启后按 Android 返回键不会退出，而是触发 backButton 事件（已触发 {{ backButtonEvents }} 次）；
        关闭后恢复系统行为。iOS 无硬件返回键，但开启后支持左边缘侧滑返回（SPA 走 history.back）。
      </p>
    </section>

    <section class="card">
      <h2>WebViewToEdge</h2>
      <div class="actions">
        <button @click="setToEdge(true)">铺满整屏</button>
        <button @click="setToEdge(false)">恢复默认</button>
        <button @click="loadToEdgeInfo">安全区信息</button>
      </div>
      <p class="hint">
        开启后页面会铺到状态栏下面；给这个卡片加个
        <code>padding-top: var(--safe-area-inset-top)</code> 就能看到效果。
      </p>
    </section>

    <section class="card">
      <h2>SecureStorage（Keychain / Keystore）</h2>
      <div class="actions">
        <button @click="secureSet">写入 token</button>
        <button @click="secureGet">读取 token</button>
        <button @click="secureList">列出键名</button>
        <button @click="secureRemove">删除 token</button>
        <button @click="secureClear">清空</button>
      </div>
      <div class="actions">
        <button @click="secureBiometry">生物识别探测</button>
        <button @click="secureSetBiometric">写入（需生物识别）</button>
        <button @click="secureAuthenticate">主动验证身份</button>
      </div>
      <p class="hint">
        Android：AndroidKeyStore AES-256-GCM + SharedPreferences；iOS：Keychain；
        Web：WebCrypto 不可导出密钥。requireBiometric 的条目在读取时会弹系统认证框。
      </p>
    </section>

    <section class="card">
      <h2>Permissions（权限检查 / 申请）</h2>
      <div class="actions">
        <button @click="permissionsCheck">检查常用权限</button>
        <button @click="permissionsRequest">申请通知权限</button>
        <button @click="permissionsRequestCamera">申请相机权限</button>
        <button @click="permissionsSupported">支持列表</button>
        <button @click="permissionsOpenSettings">打开应用设置</button>
      </div>
      <p class="hint">
        check() 只读状态、不弹窗；request() 会弹系统授权框（iOS 一次只能弹一个，串行执行）。
        iOS 记得在 Info.plist 里写好 usage description，否则系统会直接崩溃。
      </p>
    </section>

    <section class="card">
      <h2>BackgroundKeepalive（后台保活）</h2>
      <div class="actions">
        <button @click="keepaliveStart">启动保活</button>
        <button @click="keepaliveStop">停止保活</button>
        <button @click="keepaliveStatus">读取状态</button>
        <button @click="keepaliveCapabilities">能力矩阵</button>
        <button @click="keepaliveBattery">电池优化豁免</button>
        <button @click="keepaliveWatchExpired">监听到期事件</button>
      </div>
      <p class="hint">
        Android 用前台服务 + 常驻通知（唯一被系统承认的方式）；iOS 默认 backgroundTask
        （安全、无商店风险），audio / location 需显式指定并自担审核风险，详见能力矩阵。
        iOS 后台时间用完会触发 keepaliveExpired（挂起期间产生的会在回到前台时补发）。
      </p>
    </section>

    <section class="card">
      <h2>LiveUpdate（热更新）</h2>
      <div class="actions">
        <button @click="liveUpdateState">读取状态</button>
        <button @click="liveUpdateVerify">离线自检（zip + 签名）</button>
        <button @click="liveUpdateCheck">检查更新</button>
        <button @click="liveUpdateConfigure">配置后端</button>
      </div>
      <div class="actions">
        <button @click="liveUpdateRollback">回滚</button>
        <button @click="liveUpdateReset">清空 OTA 包</button>
        <button @click="liveUpdateReload">重载 WebView</button>
      </div>
      <p class="hint">
        离线自检不需要服务器：用内置的已签名 zip 验证「解压 + SHA-256 + ECDSA P-256 验签」。
        真正安装请先配置 serverUrl（后端需提供 /latest.json 与 zip）。
      </p>
    </section>

    <section class="card">
      <h2>Python 实验台（原生 CPython 3.11）</h2>
      <div id="python-editor" class="python-editor"></div>
      <div id="python-editor-autotest" style="display: none"></div>
      <div class="actions">
        <button @click="pyRun">运行（Ctrl/Cmd+Enter）</button>
        <button @click="pyNativeHttp">原生 HTTP（iOS 测试）</button>
        <button @click="pyClear">清空输出</button>
        <button @click="pyStop">停止</button>
        <button @click="pyRestart">重启会话</button>
        <button @click="pythonSessions">会话列表</button>
        <button @click="pythonEditorTest">编辑器自检</button>
        <span class="hint">状态：{{ pyState }}</span>
      </div>
      <div class="py-stdin">
        <input v-model="pyStdinText" @keyup.enter="pySendStdin" placeholder="stdin：input() 会读到这里（Android/iOS 真阻塞）" />
        <button @click="pySendStdin">发送</button>
      </div>
      <pre class="py-output">{{ pyOutput }}</pre>
      <p class="hint">
        Android = Chaquopy、iOS = Python-Apple-support（都是原生 CPython 3.11，不依赖 WebView）；
        Web = Pyodide。stdout/stderr 实时追加，stdin 用下面的输入框。
      </p>
    </section>

    <section class="card">
      <h2>Linux 实验台（QEMU + 离线 Alpine Linux）</h2>
      <div class="actions">
        <button @click="linStart">启动 VM</button>
        <button @click="linStop">停止</button>
        <button @click="linRestart">重启</button>
        <button @click="linShowStatus">状态</button>
        <button @click="linShowInfo">运行时信息</button>
        <button @click="linShareDir">共享目录</button>
        <label class="hint">
          rootfs：
          <select v-model="linRootfsMode">
            <option value="ram">内存（快，重启还原）</option>
            <option value="disk">磁盘 2GB（整盘持久化，首次启动约 1 分钟）</option>
          </select>
        </label>
        <button @click="linClearOutput">清空输出</button>
        <span class="hint">状态：{{ linState }}</span>
      </div>

      <div class="actions">
        <span class="hint">端口转发（宿主 127.0.0.1 → 客户机）：</span>
        <input
          v-model.number="linForwardHost"
          type="number"
          min="1"
          max="65535"
          placeholder="hostPort"
          style="width: 110px"
        />
        <span class="hint">→</span>
        <input
          v-model.number="linForwardGuest"
          type="number"
          min="1"
          max="65535"
          placeholder="guestPort"
          style="width: 110px"
        />
        <button @click="linSetPortForward">设置转发</button>
        <button @click="linSetPortForwardEnabled(true)">开启转发</button>
        <button @click="linSetPortForwardEnabled(false)">关闭转发</button>
        <button @click="linListPortForwards">转发列表</button>
        <button @click="linRemovePortForward">删除转发</button>
        <button @click="linTestPortForward">一键 HTTP 测试</button>
      </div>
      <p class="hint">
        一键测试会在客户机里用 busybox `nc` 起一个 HTTP 服务，设置 {{ linForwardHost }} →
        {{ linForwardGuest }}，并让 WebView 请求 `http://127.0.0.1:{{ linForwardHost }}/`。
        iOS 会走宿主侧 TCP 代理；Android 走 QEMU hostfwd。若 WebView 被 ATS/CORS 拦住，
        直接在宿主浏览器打开同样的地址即可。
      </p>
      <div class="py-stdin">
        <input
          v-model="linCommand"
          @keyup.enter="linExec"
          placeholder="在 Linux 里执行的命令（exec：stdout/stderr 分开返回）"
        />
        <button @click="linExec">执行</button>
      </div>
      <div class="py-stdin">
        <input
          v-model="linStdinText"
          @keyup.enter="linSendStdin"
          placeholder="stdin：写进客户机控制台（相当于在终端里敲键盘）"
        />
        <button @click="linSendStdin">发送</button>
      </div>
      <div
        v-for="group in linKeyGroups"
        :key="group.label"
        class="actions key-group"
      >
        <span class="hint key-group-label">{{ group.label }}</span>
        <button v-for="key in group.keys" :key="key" @click="linSendKey(key)">{{ key }}</button>
      </div>
      <pre class="py-output">{{ linOutput }}</pre>
      <p class="hint">
        Alpine Linux 3.23 + 内核 6.18（QEMU TCG 模拟，arm64），kernel/rootfs/QEMU 全部随 APK
        离线分发，启动不需要网络。客户机是独立进程：Linux 崩溃（kernel panic / OOM）只杀
        QEMU，App 不受影响。`apk add &lt;pkg&gt;` 需要 VM 网络（QEMU SLIRP，走宿主网络）。
      </p>
    </section>

    <section class="card">
      <h2>配色样例（用来看 forceDark 是否把颜色搞坏）</h2>
      <div class="swatches">
        <div class="swatch" style="background: #f44336">#F44336</div>
        <div class="swatch" style="background: #4caf50">#4CAF50</div>
        <div class="swatch" style="background: #ffeb3b; color: #333">#FFEB3B</div>
        <div class="swatch" style="background: #2196f3">#2196F3</div>
        <div class="swatch" style="background: #ffffff; color: #333">#FFFFFF</div>
        <div class="swatch" style="background: #212121">#212121</div>
      </div>
    </section>

    <pre class="output">{{ output }}</pre>
  </div>
</template>

<script>
import { Capacitor } from '@capacitor/core';
import { BackButton } from 'capacitor-back-button';
import { ForegroundState } from 'capacitor-foreground-state';
import {
  DataChannel,
  encodeWsMessage,
  encodeWsMessageWithOtp,
  decodeWsMessage,
  decodeWsMessagesBatch,
  createWsOtpPool,
  WsOtpPool,
} from 'capacitor-data-channel';
import { NativeFiles } from 'capacitor-native-files';
import { CppBridge } from 'capacitor-cpp-bridge';
import { Fullscreen } from 'capacitor-fullscreen';
import { KeyboardAvoiding } from 'capacitor-keyboard-avoiding';
import { NativeBasics } from 'capacitor-native-basics';
import { NativeStatusBar } from 'capacitor-native-statusbar';
import { Rotation } from 'capacitor-native-rotation';
import { MyPlugin } from 'capacitor-my-plugin';
import { SetForceDark } from 'capacitor-set-force-dark';
import { SystemInfo } from 'capacitor-system-info';
import { WebViewToEdge } from 'capacitor-webview-to-edge';
import { SecureStorage } from 'capacitor-secure-storage';
import { Permissions } from 'capacitor-permissions';
import { BackgroundKeepalive } from 'capacitor-background-keepalive';
import { LiveUpdate } from 'capacitor-live-update';
import { Python, PythonNative, checkPythonSupport } from 'capacitor-python';
import { destroyEditor, getEditorValue, initEditor } from 'capacitor-python/editor';
import { Linux } from 'capacitor-linux';
import { ansiStrip, AnsiStreamFilter } from 'capacitor-linux/utils';
import { Xterm } from 'capacitor-xterm';
import { LocalServer } from 'capacitor-local-server';
import { setupLinuxNativeDemo, readLinuxNativeGuestAck } from '../lib/linux-native-demo';
import { runLocalServerProbe, stopLocalServerProbe } from '../lib/local-server-selftest';
import { LIVE_UPDATE_FIXTURE } from '../plugin-test-fixtures';

/**
 * 给异步步骤加超时，避免 autotest 在某个 await 上永久挂住
 * （CI 的 job 有 45 分钟上限，挂住会白跑一轮）。
 */
function withTimeout(promiseFn, ms) {
  return Promise.race([
    Promise.resolve().then(promiseFn),
    new Promise((_, reject) => setTimeout(() => reject(new Error(`AUTOTEST_TIMEOUT: ${ms}ms`)), ms)),
  ]);
}


/**
 * capacitor-xterm 探针：终端渲染 + 通用 connect 接线 + 原生小工具。
 *
 * 不依赖客户机（用假 output/input 回调），所以可以在 Android/iOS/Web 上单独跑：
 * `VITE_AUTOTEST_ONLY=xterm`。Linux 探针也会调用它，让 CI 一并覆盖。
 */
async function runXtermProbe() {
  const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
  try {
    const compat = Xterm.checkCompatibility();
    const host = document.createElement('div');
    host.style.cssText = 'position:fixed;left:-10000px;top:0;width:640px;height:320px;';
    document.body.appendChild(host);
    const term = Xterm.createTerminal({ container: host, theme: 'dark', fit: true });
    await sleep(120);
    const size = term.getSize();

    let typed = '';
    const off = term.onData((d) => {
      typed += d;
    });
    term.term.input('A');
    await sleep(20);
    off();

    await new Promise((resolve) =>
      term.term.write('\x1b[31mXT-RED\x1b[0m 中文\r\n', resolve),
    );
    const line = term.term.buffer.active.getLine(0)?.translateToString(true) || '';
    term.selectLine(0);
    const selected = term.getSelection();
    term.clearSelection();

    // 滚回历史时，copyVisible/getBufferText({includeScrollback:false}) 不能包含视口下方的行。
    const manyLines =
      Array.from({ length: 40 }, (_, i) => `VIS-${i}`).join('\r\n') + '\r\n';
    await new Promise((resolve) => term.term.write(manyLines, resolve));
    term.term.scrollLines(-5);
    const scrolledVisible = term.getBufferText({ includeScrollback: false });
    const visibleViewport =
      scrolledVisible.includes('VIS-') && !scrolledVisible.includes('VIS-39');
    term.term.scrollToBottom();

    let outputWrite = null;
    let outputRemoved = false;
    let written = '';
    const conn = term.connect({
      output: (write) => {
        outputWrite = write;
        return () => {
          outputRemoved = true;
        };
      },
      input: (data) => {
        written += data;
      },
      transformInput: (data) => data.replace(/\r/g, '\n'),
    });
    await conn.ready;
    outputWrite('\x1b[32mGREEN-OK\x1b[0m\r\n');
    await sleep(30);
    term.term.input('B');
    term.term.input('\r');
    await sleep(20);
    await conn.detach();
    const bufferText = term.getBufferText();

    const caps = await Xterm.getCapabilities();
    const clip = await Xterm.copyToClipboard({ text: 'xterm-ci' });
    let readText = '';
    try {
      readText = (await Xterm.readClipboard()).text;
    } catch (e) {
      readText = 'ERR ' + String((e && e.message) || e).slice(0, 60);
    }
    const keep = await Xterm.keepScreenOn({ enabled: true });
    await Xterm.keepScreenOn({ enabled: false });
    await Xterm.hapticFeedback({ style: 'light' });
    const bufferCopy = await term.copyBuffer();
    let copiedText = '';
    try {
      copiedText = (await Xterm.readClipboard()).text;
    } catch (e) {
      copiedText = '';
    }
    let blocked = false;
    try {
      await Xterm.openExternal({ url: 'javascript:alert(1)' });
    } catch (e) {
      blocked = /INVALID_URL/.test(String((e && e.message) || e)) || e.code === 'INVALID_URL';
    }

    term.dispose();
    host.remove();

    const checks = {
      compat: compat.ok === true,
      size: size.cols > 10 && size.rows > 3,
      ansiCjk: line.includes('XT-RED') && line.includes('中文'),
      input: typed === 'A',
      bufferText: bufferText.includes('XT-RED') && bufferText.includes('GREEN-OK'),
      visibleViewport,
      selectLine: selected.includes('XT-RED'),
      connect: typeof outputWrite === 'function',
      connectInput: written === 'B\n',
      connectDetach: outputRemoved === true,
      nativeBridge: caps.nativeBridge === (Capacitor.getPlatform() !== 'web'),
      // Web 的剪贴板/常亮需要用户手势或权限，不能作为浏览器环境的失败项；
      // Android/iOS 必须真实可用（CI 主要是原生）。
      clipboardWrite: Capacitor.getPlatform() === 'web' ? true : clip.copied === true,
      copyBuffer:
        Capacitor.getPlatform() === 'web' ? true : bufferCopy.copied === true && copiedText.includes('XT-RED'),
      keepScreenOn: Capacitor.getPlatform() === 'web' ? true : keep.enabled === true,
      invalidUrlBlocked: blocked === true,
    };
    const skips = [];
    if (Capacitor.getPlatform() === 'web' && clip.copied !== true) {
      skips.push('clipboard write 需要用户手势（浏览器限制）');
    }
    if (Capacitor.getPlatform() === 'web' && bufferCopy.copied !== true) {
      skips.push('copyBuffer 需要用户手势（浏览器限制）');
    }
    if (Capacitor.getPlatform() === 'web' && keep.enabled !== true) {
      skips.push('keepScreenOn 在浏览器里不可用（Wake Lock 受限）');
    }
    const result = {
      ok: Object.keys(checks).every((k) => checks[k] === true),
      checks,
      platform: Capacitor.getPlatform(),
      size,
      line,
      bufferText: bufferText.slice(-120),
      typed,
      written,
      readText,
      caps,
      skips,
    };
    console.log('PLUGIN_XTERM ' + JSON.stringify(result).slice(0, 900));
    return result;
  } catch (err) {
    const result = { ok: false, error: String((err && err.message) || err).slice(0, 200) };
    console.log('PLUGIN_XTERM ' + JSON.stringify(result).slice(0, 900));
    return result;
  }
}

/**
 * 只跑 Linux 插件的最小探针（CI 用，VITE_AUTOTEST_ONLY=linux）。
 * 不塞进 methods 里，避免动到组件结构；由 mounted 调用。
 */
async function runLinuxOnlyProbe() {
  const out = { caps: null, start: null, exec: null, write: null, sendKey: null };
  out.caps = await Linux.getCapabilities();
  if (!out.caps.supported) {
    return { skipped: true, reason: (out.caps.reasons || []).join('; ') };
  }
  const step = (n) => console.log('PLUGIN_STEP ' + n);
  step('begin');
  // 监听 vmState（两端都应有；iOS 之前完全没有这个事件）
  out.vmEvents = [];
  let vmStateHandle = null;
  try {
    vmStateHandle = await Linux.addListener('vmState', (ev) => {
      if (ev && ev.state) out.vmEvents.push(ev.state);
    });
  } catch (e) {
    // ignore
  }
  const t0 = Date.now();
  out.start = await Linux.start({ bootTimeoutMs: 180000 });
  // 客户机网络/模块诊断（DNS 排查用；放到最前面，避免后面慢步骤把它挤掉）
  try {
    const nd = await Linux.exec({
      command:
        'echo "=== net ==="; ls /sys/class/net 2>&1; echo "=== addr ==="; ip -o addr 2>&1; ' +
        'echo "=== route ==="; ip route 2>&1; echo "=== modules-bg ==="; ' +
        'head -20 /etc/capinux/modules-bg.list 2>&1; echo "=== lsmod ==="; ' +
        'grep -E "virtio|9p" /proc/modules 2>&1 | head -10; echo "=== resolv ==="; ' +
        'cat /etc/resolv.conf 2>&1; echo "=== dmesg ==="; ' +
        'dmesg 2>/dev/null | grep -iE "virtio|eth|net_" | tail -15; echo "=== lspci-ish ==="; ' +
        'ls /sys/bus/virtio/devices 2>&1',
      timeoutMs: 60000,
    });
    out.netdiag = nd.stdout;
    // logcat 单行有长度上限（~4KB），结果 JSON 会被截断 -> 单独打一行
    console.log('PLUGIN_NETDIAG ' + (nd.stdout || '').replace(/\s+/g, ' ').slice(0, 1500));
    // DNS / 出网验证：nslookup + apk update（超时放宽，单独打一行避免被截断）
    try {
      const dns = await Linux.exec({
        command: 'echo "--- resolv ---"; head -2 /etc/resolv.conf; ' +
                 'echo "--- nslookup ---"; nslookup dl-cdn.alpinelinux.org 2>&1 | head -4; ' +
                 'echo "--- apk update ---"; apk update 2>&1 | tail -3',
        timeoutMs: 240000,
      });
      console.log('PLUGIN_DNS ' + JSON.stringify({ code: dns.code, out: (dns.stdout || '').replace(/\s+/g, ' ').slice(0, 600) }));
    } catch (err) {
      console.log('PLUGIN_DNS ERR ' + String((err && err.message) || err).slice(0, 200));
    }
    console.log('PLUGIN_NET_ADDR ' + ((nd.stdout || '').match(/=== addr ===([\s\S]*?)=== route ===/) || ['',''])[1].trim().replace(/\s+/g, ' ').slice(0, 400));
  } catch (err) {
    out.netdiag = 'ERR ' + String((err && err.message) || err);
  }
  step('start-done');
  out.bootMs = Date.now() - t0;

  // ---- Linux <-> 原生 双向通信示例 ----
  // 只有 VITE_LN_NATIVE_DEMO=1（iOS CI）才跑：原生侧由启动参数 --ln-demo 拉起，
  // 这里负责在客机里启动小服务并设置端口转发；两边用同一个协议（见 src/lib/linux-native-demo.js）。
  // 普通 Android autotest 不设置这个环境变量，避免多花 30s。
  if (import.meta.env.VITE_LN_NATIVE_DEMO === '1') {
    step('native-bridge-begin');
    try {
      await setupLinuxNativeDemo();
      const guestAck = await readLinuxNativeGuestAck(30000);
      out.nativeBridge = { guestAck };
      console.log('PLUGIN_LN ' + JSON.stringify(out.nativeBridge));
    } catch (err) {
      out.nativeBridge = { error: String((err && err.message) || err).slice(0, 200) };
      console.log('PLUGIN_LN ' + JSON.stringify(out.nativeBridge));
    }
    step('native-bridge-done');
  }

  const chunks = [];
  step('listener-begin');
  const handle = await Linux.addListener('consoleOutput', (ev) => {
    if (chunks.length < 400) chunks.push(ev.data);
  });
  step('listener-done');
  try {
    out.exec = await Linux.exec({
      command: 'uname -m; cat /etc/alpine-release 2>/dev/null; echo IOS-$((3+4))',
      timeoutMs: 120000,
    });

    // ---- 端口转发 e2e：客户机起 HTTP 服务 -> 宿主 setPortForward -> 从 JS fetch ----
    out.portForward = { steps: [] };
    try {
      const hostPort = 28080;
      const guestPort = 28081;
      const server = await Linux.exec({
        command:
          // ⚠️ nc 的 stdin 要撑住（sleep），否则它发完就关连接，客户端会看到
          // "connection closed" —— 这是测试脚本的坑，不是端口转发的问题。
          `(while true; do { printf 'HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\n` +
          `Connection: close\r\nContent-Length: 11\r\n\r\nPORT_FWD_OK'; sleep 3; } ` +
          `| nc -l -p ${guestPort} -s 0.0.0.0; done) >/dev/null 2>&1 & ` +
          `echo PORT_FORWARD_SERVER_STARTED`,
        timeoutMs: 30000,
      });
      out.portForward.server = (server.stdout || '').trim();

      const rule = await Linux.setPortForward({ hostPort, guestPort });
      out.portForward.rule = rule;
      await new Promise((r) => setTimeout(r, 1200));

      try {
        const resp = await fetch(`http://127.0.0.1:${hostPort}/`, { cache: 'no-store' });
        out.portForward.httpStatus = resp.status;
        out.portForward.body = (await resp.text()).slice(0, 64);
        out.portForward.ok = resp.status === 200 && (out.portForward.body || '').indexOf('PORT_FWD_OK') >= 0;
      } catch (err) {
        out.portForward.fetchError = String((err && err.message) || err);
        out.portForward.ok = false;
      }

      out.portForward.list = (await Linux.listPortForwards()).forwards;

      // ---- DNS / apk 联网验证（resolv.conf 顺序 + 镜像可达）----
      out.apkDns = {};
      try {
        const dns = await Linux.exec({
          command: 'cat /etc/resolv.conf; echo "--- nslookup ---"; ' +
                   'nslookup dl-cdn.alpinelinux.org 2>&1 | head -6',
          timeoutMs: 60000,
        });
        out.apkDns.resolv = (dns.stdout || '').slice(0, 400);
      } catch (err) {
        out.apkDns.dnsError = String((err && err.message) || err);
      }
      try {
        const upd = await Linux.exec({
          command: 'apk update 2>&1 | tail -4',
          // TCG 下 apk update 可能接近/超过 90s（Alpine 3.25 + apk-tools 3.0），
          // 之前 90s 会误判成 network:false；给足余量。
          timeoutMs: 240000,
        });
        out.apkDns.update = (upd.stdout || '').slice(-400);
        out.apkDns.updateCode = upd.code;
      } catch (err) {
        out.apkDns.updateError = String((err && err.message) || err);
      }
      try {
        const inst = await Linux.exec({
          command: 'apk add --no-cache file 2>&1 | tail -4; echo "=== file -v ==="; file --version 2>&1 | head -2',
          // final 探针里同一条 apk add 在 TCG 上实测 ~92s，90s 会偶发超时。
          timeoutMs: 240000,
        });
        out.apkDns.install = (inst.stdout || '').slice(-400);
        out.apkDns.installCode = inst.code;
        console.log('PLUGIN_APK ' + JSON.stringify({
          updateCode: out.apkDns.updateCode,
          update: (out.apkDns.update || '').slice(0, 160),
          installCode: out.apkDns.installCode,
          install: (out.apkDns.install || '').slice(0, 220),
        }));
      } catch (err) {
        out.apkDns.installError = String((err && err.message) || err);
      }

      out.portForward.disabled = await Linux.setPortForwardEnabled({ hostPort, enabled: false });
      await new Promise((r) => setTimeout(r, 300));
      try {
        await fetch(`http://127.0.0.1:${hostPort}/`, { cache: 'no-store' });
        out.portForward.afterDisable = 'STILL_REACHABLE';
      } catch (err) {
        out.portForward.afterDisable = 'blocked';
      }
      out.portForward.removed = await Linux.removePortForward({ hostPort });
    console.log('PLUGIN_PF ' + JSON.stringify({
      httpStatus: out.portForward.httpStatus, body: out.portForward.body,
      fetchError: out.portForward.fetchError,
      afterDisable: out.portForward.afterDisable,
      afterRemove: out.portForward.afterRemove,
      rule: out.portForward.rule,
    }));
      out.portForward.afterRemove = (await Linux.listPortForwards()).forwards.length;
      await Linux.exec({ command: `pkill -f 'nc -l -p ${guestPort}' 2>/dev/null; true`, timeoutMs: 15000 });
    } catch (err) {
      out.portForward.error = String((err && err.message) || err);
    }
    step('exec-done');
    out.write = await Linux.write({ data: 'echo WRITE-$((5+5))\n' });
  out.writeResult = { written: out.write && out.write.written };
    step('write-done');
    await new Promise((r) => setTimeout(r, 1500));
    out.sendKey = await Linux.sendKey({ key: 'ctrl+l' });
    out.share = await Linux.getShareDir();
    await new Promise((r) => setTimeout(r, 500));
  } catch (err) {
    out.error = String((err && err.message) || err);
  } finally {
    try { await handle.remove(); } catch (e) { /* ignore */ }
  }
  // iOS 的 iSH 控制台在 mirror/interrupt 之后写 256KB 会超过 8s 上限，
  // 所以 iOS 保持原来的顺序（bulk 先跑）；Android 需要 mirror/interrupt 先跑，
  // 避免 256KB 写留下的 tty backlog 影响 Ctrl-C / apk 源切换。
  const probePlatform = (window.Capacitor && window.Capacitor.getPlatform)
    ? window.Capacitor.getPlatform() : '';
  if (probePlatform !== 'android') {
    // ---- 大段写入必须有界（不能像 Android 旧实现那样把调用线程卡死） ----
    step('bulk-begin');
    try {
      const big = 'y'.repeat(256 * 1024);
      const t0 = Date.now();
      let res;
      try {
        res = await Promise.race([
          Linux.write({ data: big }).then(() => ({ ok: true })),
          new Promise((r) => setTimeout(() => r({ timedOut: true }), 8000)),
        ]);
      } catch (err) {
        res = { partial: String((err && err.message) || err).slice(0, 120) };
      }
      out.bulkWrite = { ...res, ms: Date.now() - t0 };
      console.log('PLUGIN_BULK_WRITE ' + JSON.stringify(out.bulkWrite));
    } catch (err) {
      out.bulkWrite = { error: String((err && err.message) || err).slice(0, 160) };
    }
    step('bulk-done');
  }

  // ---- 中断后立刻 exec（回归保护：Android 修过的同类问题，iOS 也要稳） ----
  // 必须放在 256KB bulkWrite 之前：bulkWrite 会灌满 tty 输入队列，之后
  // sendKey('ctrl+c') 可能排在大量数据后面，慢设备上无法及时打断 exec。
  step('interrupt-begin');
  try {
    // 慢设备上 exec 可能还没真正开始就收到 ^C（那次 ^C 落在提示符上，命令照跑 30s）。
    // 所以：等 2.5s，若没被打断就再试一次（等 3.5s），最多两轮。
    const attempt = async (waitMs) => {
      try {
        const p = Linux.exec({ command: 'sleep 30', timeoutMs: 90000 });
        await new Promise((r) => setTimeout(r, waitMs));
        await Linux.sendKey({ key: 'ctrl+c' });
        const r = await p;
        const after = await Linux.exec({ command: 'echo AFTER-$((4+4))', timeoutMs: 30000 });
        return {
          code: r.code,
          interrupted: r.interrupted,
          afterCode: after.code,
          afterOut: (after.stdout || '').trim(),
          waitMs,
        };
      } catch (err) {
        // exec 可能因为上一次还没清干净而 BUSY —— 记下来让调用方决定是否重试
        return { interrupted: false, error: String((err && err.message) || err).slice(0, 140), waitMs };
      }
    };
    out.interrupt = await attempt(2500);
    if (out.interrupt.interrupted !== true) {
      const second = await attempt(3500);
      second.retried = true;
      out.interrupt = second;
    }
    console.log('PLUGIN_INTERRUPT ' + JSON.stringify(out.interrupt));
  } catch (err) {
    out.interrupt = { error: String((err && err.message) || err).slice(0, 200) };
  }
  step('interrupt-done');

  // ---- apk 源 API（两个平台语义一致） ----
  // 必须放在 256KB bulkWrite 之前：bulkWrite 只保证“有界”，会留下后台 tty 写入；
  // 之后 setApkMirror/exec 可能被 backlog 影响，出现 mirror:false 的假失败。
  step('mirror-begin');
  try {
    out.mirror = {};
    out.mirror.before = await Linux.getApkMirror();
    out.mirror.set = await Linux.setApkMirror({ url: 'https://mirrors.tuna.tsinghua.edu.cn/alpine' });
    const repos = await Linux.exec({ command: 'cat /etc/apk/repositories 2>/dev/null', timeoutMs: 30000 });
    out.mirror.repos = (repos.stdout || '').replace(/\n/g, ' | ').trim().slice(0, 200);
    out.mirror.reset = await Linux.setApkMirror({});
    const repos2 = await Linux.exec({ command: 'cat /etc/apk/repositories 2>/dev/null', timeoutMs: 30000 });
    out.mirror.reposAfterReset = (repos2.stdout || '').replace(/\n/g, ' | ').trim().slice(0, 200);
    console.log('PLUGIN_MIRROR_E2E ' + JSON.stringify(out.mirror).slice(0, 700));
  } catch (err) {
    out.mirror = { error: String((err && err.message) || err).slice(0, 200) };
    console.log('PLUGIN_MIRROR_ERR ' + out.mirror.error);
  }
  step('mirror-done');

  if (probePlatform === 'android') {
    // ---- 大段写入必须有界（不能像 Android 旧实现那样把调用线程卡死） ----
    step('bulk-begin');
    try {
      const big = 'y'.repeat(256 * 1024);
      const t0 = Date.now();
      let res;
      try {
        res = await Promise.race([
          Linux.write({ data: big }).then(() => ({ ok: true })),
          new Promise((r) => setTimeout(() => r({ timedOut: true }), 8000)),
        ]);
      } catch (err) {
        res = { partial: String((err && err.message) || err).slice(0, 120) };
      }
      out.bulkWrite = { ...res, ms: Date.now() - t0 };
      console.log('PLUGIN_BULK_WRITE ' + JSON.stringify(out.bulkWrite));
    } catch (err) {
      out.bulkWrite = { error: String((err && err.message) || err).slice(0, 160) };
    }
    step('bulk-done');
  }

  // ---- 重启后持久化（iOS 只有 disk/realfs，Android 由 rootfsMode 决定） ----
  step('persist-begin');
  try {
    out.persistence = {};
    // Android 的默认启动是 ram，/root 在内存里；持久化测试必须先切到 disk。
    // iOS 是 realfs，rootfsMode 被忽略；保持原语义（不额外 start）。
    const persistPlatform = (window.Capacitor && window.Capacitor.getPlatform)
      ? window.Capacitor.getPlatform() : '';
    if (persistPlatform === 'android') {
      await Linux.stop();
      await Linux.start({ rootfsMode: 'disk', bootTimeoutMs: 180000 });
    }
    const write = await Linux.exec({
      command: 'mkdir -p /root/capinux-test && echo PERSIST-$((7+7)) > /root/capinux-test/marker && cat /root/capinux-test/marker',
      timeoutMs: 30000,
    });
    out.persistence.before = (write.stdout || '').trim();
    const restartOpts = { bootTimeoutMs: 180000 };
    if (persistPlatform === 'android') restartOpts.rootfsMode = 'disk';
    await Linux.restart(restartOpts);
    const read = await Linux.exec({ command: 'cat /root/capinux-test/marker 2>/dev/null', timeoutMs: 60000 });
    out.persistence.afterRestart = (read.stdout || '').trim();
    out.persistence.ok = out.persistence.afterRestart.indexOf('PERSIST-14') >= 0;
    console.log('PLUGIN_PERSIST ' + JSON.stringify(out.persistence));
  } catch (err) {
    out.persistence = { error: String((err && err.message) || err).slice(0, 200) };
  }
  step('persist-done');

  // ---- ram / disk 两种启动参数（iOS 忽略 rootfsMode，但必须都能正常启动） ----
  step('modes-begin');
  try {
    out.modes = {};
    for (const mode of ['ram', 'disk']) {
      await Linux.stop();
      const st = await Linux.start({ rootfsMode: mode, bootTimeoutMs: 180000 });
      const ping = await Linux.exec({ command: `echo MODE-${mode}-$((1+1))`, timeoutMs: 60000 });
      out.modes[mode] = {
        running: st.running,
        state: st.state,
        reportedMode: st.rootfsMode,
        exec: (ping.stdout || '').trim(),
      };
    }
    console.log('PLUGIN_MODES_IOS ' + JSON.stringify(out.modes).slice(0, 600));
  } catch (err) {
    out.modes = { error: String((err && err.message) || err).slice(0, 200) };
  }
  step('modes-done');

  // ---- 给 CI 的宿主侧 curl 留一条真正可用的转发（WebView 里的 fetch 可能被
  //      混合内容策略拦，不能代表插件；宿主 curl 才是数据面的可靠验证） ----
  step('ci-forward-begin');
  try {
    await Linux.exec({
      command:
        `pkill -f 'nc -l -p 28081' 2>/dev/null; ` +
        `(while true; do { printf 'HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\n` +
        `Connection: close\r\nContent-Length: 11\r\n\r\nPORT_FWD_OK'; sleep 3; } ` +
        `| nc -l -p 28081 -s 0.0.0.0; done) >/dev/null 2>&1 & echo SERVER_UP`,
      timeoutMs: 30000,
    });
    out.ciPortForward = await Linux.setPortForward({ hostPort: 28090, guestPort: 28081 });
    out.ciPortForwardRule = (await Linux.listPortForwards()).forwards;
    console.log('PLUGIN_CI_FORWARD ' + JSON.stringify({
      rule: out.ciPortForwardRule,
      hint: 'host: curl -sS http://127.0.0.1:28090/',
    }).slice(0, 300));
  } catch (err) {
    out.ciPortForward = { error: String((err && err.message) || err).slice(0, 160) };
  }
  step('ci-forward-done');

  // ---- capacitor-xterm：终端渲染 + 通用 connect 接线 + 原生小工具 ----
  // Linux 探针里顺带跑，让现有 CI（VITE_AUTOTEST_ONLY=linux）也覆盖 iOS 的 xterm 原生方法；
  // 不依赖客户机，用假 source 即可。
  step('xterm-begin');
  out.xterm = await runXtermProbe();
  step('xterm-done');

  try {
    vmStateHandle && vmStateHandle.remove && (await vmStateHandle.remove());
  } catch (e) {
    // ignore
  }
  console.log('PLUGIN_VM_EVENTS ' + JSON.stringify(out.vmEvents));

  // ---- iOS Python 网络：没有 socket，通过 native http.request 走 URLSession ----
  // 放在 nativeDemo 之前，专门验证 PythonPlugin.load 安装 C 回调后，
  // 纯 JS 的 Python.initialize + native.call 也能直接工作。
  step('python-http-begin');
  try {
    const P = window.Capacitor.Plugins.Python;
    const session = await P.createSession({ name: 'py-http-probe' });
    let stdout = '';
    const listener = await P.addListener('sessionOutput', (ev) => {
      if (ev.sessionId === session.sessionId) stdout += ev.data;
    });
    try {
      const httpUrl = window.Capacitor.getPlatform() === 'ios'
        ? 'http://127.0.0.1:18080/'
        : 'https://example.com/';
      const code = [
        'import json',
        'import capython.native as native',
        'r = native.call("http.request", {"url": ' + JSON.stringify(httpUrl) + ', "method": "GET"}, timeout=30)',
        'print("PYHTTP:" + json.dumps({"status": r.get("status"), "url": r.get("url")}))',
      ].join('\n');
      await P.exec({ sessionId: session.sessionId, code, timeoutMs: 60000 });
      await new Promise((r) => setTimeout(r, 300));
    } finally {
      try { await listener.remove(); } catch (e) { /* ignore */ }
      try { await P.terminateSession({ sessionId: session.sessionId }); } catch (e) { /* ignore */ }
    }
    const match = stdout.match(/PYHTTP:(\{.*\})/);
    out.pythonHttp = match
      ? JSON.parse(match[1])
      : { error: 'no PYHTTP output', stdout: stdout.slice(-500) };
    console.log('PLUGIN_PY_HTTP ' + JSON.stringify(out.pythonHttp));
  } catch (err) {
    out.pythonHttp = { error: String((err && err.message) || err).slice(0, 200) };
    console.log('PLUGIN_PY_HTTP ' + JSON.stringify(out.pythonHttp));
  }
  step('python-http-done');

  // ---- Python <-> 原生双向调用（插件 nativeDemo 自测） ----
  step('python-native-begin');
  try {
    const Python = window.Capacitor.Plugins.Python;
    if (Python && typeof Python.nativeDemo === 'function') {
      out.pythonNative = await Python.nativeDemo();
      console.log('PLUGIN_PY_NATIVE ' + JSON.stringify(out.pythonNative));
    } else {
      out.pythonNative = { skipped: true, reason: 'Python.nativeDemo unavailable' };
      console.log('PLUGIN_PY_NATIVE ' + JSON.stringify(out.pythonNative));
    }
  } catch (err) {
    out.pythonNative = { error: String((err && err.message) || err).slice(0, 200) };
    console.log('PLUGIN_PY_NATIVE ' + JSON.stringify(out.pythonNative));
  }
  step('python-native-done');

  // ---- 汇总：CI 用 out.ok 判定通过与否 ----
  try {
    const checks = {
      exec: !!out.exec && out.exec.code === 0,
      bulkWrite: !!(out.bulkWrite && out.bulkWrite.timedOut !== true),
      vmState: !!(out.vmEvents && out.vmEvents.indexOf('running') >= 0),
      interrupt: !!(out.interrupt && out.interrupt.interrupted === true
        && out.interrupt.afterCode === 0
        && (out.interrupt.afterOut || '').indexOf('AFTER-8') >= 0),
      mirror: !!(out.mirror && out.mirror.set && out.mirror.set.applied === true
        && out.mirror.reset && out.mirror.reset.configured === false),
      persistence: !!(out.persistence && out.persistence.ok === true),
      modes: !!(out.modes && out.modes.ram && out.modes.disk
        && out.modes.ram.running === true && out.modes.disk.running === true
        && out.modes.ram.exec && out.modes.disk.exec),
      network: !!(out.apkDns && out.apkDns.installCode === 0),
      share: !!(out.share && out.share.available === true),
      writeWritten: !!(out.writeResult && typeof out.writeResult.written === 'number'
        && out.writeResult.written > 0),
      xterm: !!(out.xterm && out.xterm.ok === true),
      pythonNative: !!(out.pythonNative && out.pythonNative.ok === true
        && out.pythonNative.result && out.pythonNative.result.ok === true),
      pythonHttp: !!(out.pythonHttp && out.pythonHttp.status === 200),
    };
    if (import.meta.env.VITE_LN_NATIVE_DEMO === '1') {
      // 客机收到了原生回的 ACK 才算双向都拿到结果
      checks.nativeBridge = !!(out.nativeBridge
        && out.nativeBridge.guestAck
        && out.nativeBridge.guestAck.indexOf('NATIVE_ACK hello-from-guest') >= 0);
    }
    out.checks = checks;
    out.ok = Object.keys(checks).every((k) => checks[k] === true);
    console.log('PLUGIN_CHECKS ' + JSON.stringify(checks));
  } catch (err) {
    out.ok = false;
    out.checksError = String((err && err.message) || err);
  }

  step('all-done');
  out.console = ansiStrip(chunks.join('')).slice(-3000);
  return out;
}


/**
 * 综合验收探针（VITE_AUTOTEST_ONLY=final）。
 * 覆盖：未开机状态字段 / 端口转发 / UTF-8 乱码 / 特殊键 / ANSI 跨 chunk / apk add。
 * 每条结果单独 console.log 一行（logcat 单行有长度上限，不能拼大 JSON）。
 */
async function runFinalProbe() {
  const t0 = Date.now();
  const log = (k, v) => {
    const body = typeof v === 'string' ? v : JSON.stringify(v);
    console.log('PLUGIN_FINAL ' + k + ' ' + String(body).replace(/\s+/g, ' ').slice(0, 800));
  };

  // ---------- 1) 未开机状态：status.state / caps.minimum.abis / caps.reasons ----------
  try {
    const st = await Linux.getStatus();
    log('1.status_before_start', { state: st.state, running: st.running });
  } catch (e) {
    log('1.status_before_start_ERROR', String((e && e.message) || e));
  }
  try {
    const caps = await Linux.getCapabilities();
    log('1.caps', {
      supported: caps.supported,
      state: caps.state,
      abis: caps.minimum && caps.minimum.abis,
      abisIsArray: Array.isArray(caps.minimum && caps.minimum.abis),
      reasons: caps.reasons,
      reasonsIsArray: Array.isArray(caps.reasons),
      reasonsJoined: (caps.reasons || []).join('; '),
    });
  } catch (e) {
    log('1.caps_ERROR', String((e && e.message) || e));
  }

  // ---------- 启动 ----------
  const startBegin = Date.now();
  try {
    const st = await Linux.start({ bootTimeoutMs: 180000 });
    log('2.start', { ms: Date.now() - startBegin, state: st.state, running: st.running });
  } catch (e) {
    log('2.start_ERROR', String((e && e.message) || e));
    return { fatal: 'start failed' };
  }

  // 收集 consoleOutput（用于 ANSI / 回显观察）
  const chunks = [];
  try {
    await Linux.addListener('consoleOutput', (ev) => {
      if (chunks.length < 2000) chunks.push(ev.data);
    });
  } catch (e) {
    log('2.listener_ERROR', String((e && e.message) || e));
  }

  // ---------- 2) 乱码：UTF-8 往返 ----------
  try {
    const r = await Linux.exec({ command: `printf '中文测试 A\\346\\226\\207 B 🚀\\n'`, timeoutMs: 30000 });
    log('3.utf8_exec', { code: r.code, stdout: r.stdout, hasReplacement: r.stdout.indexOf('\uFFFD') >= 0 });
  } catch (e) {
    log('3.utf8_exec_ERROR', String((e && e.message) || e));
  }
  // 用 write 走终端回显，验证 consoleOutput 侧解码
  try {
    await Linux.write({ data: 'echo "中文-WRITE-测试 🚀"\n' });
    await new Promise((r) => setTimeout(r, 3500));
    const joined = chunks.join('');
    const idx = joined.indexOf('中文-WRITE-测试');
    log('3.utf8_console', {
      found: idx >= 0,
      window: idx >= 0 ? joined.slice(idx, idx + 30) : joined.slice(-60),
      hasReplacement: joined.indexOf('\uFFFD') >= 0,
    });
  } catch (e) {
    log('3.utf8_console_ERROR', String((e && e.message) || e));
  }

  // ---------- 2.5) write() 返回实际写入字节数（两端契约一致） ----------
  try {
    const w = await Linux.write({ data: 'echo WRITTEN-$((6+6))\n' });
    log('2_5.write_result', { written: w && w.written, isNumber: typeof (w && w.written) === 'number' });
  } catch (e) {
    log('2_5.write_result_ERROR', String((e && e.message) || e));
  }

  // ---------- 3) ANSI 跨 chunk：把 CSI 序列刻意拆成两次输出 ----------
  try {
    const r = await Linux.exec({
      command: `printf '\\033[3'; sleep 0.05; printf '1mRED\\033[0m done\\n'`,
      timeoutMs: 30000,
    });
    const clean = ansiStrip(r.stdout);
    log('4.ansi_exec', {
      rawStdout: JSON.stringify(r.stdout),
      rawHasEsc: r.stdout.indexOf('\u001b') >= 0,
      stripped: JSON.stringify(clean),
      strippedHasEsc: clean.indexOf('\u001b') >= 0,
      hasBracket31: clean.indexOf('[31m') >= 0,
      hasRED: clean.indexOf('RED') >= 0,
    });
  } catch (e) {
    log('4.ansi_exec_ERROR', String((e && e.message) || e));
  }
  try {
    // 直接往控制台打带颜色的输出，看 consoleOutput 有没有漏半截
    await Linux.write({ data: `printf '\\033[4'; sleep 0.05; printf '1mUNDERLINE\\033[0m ok\\n'\n` });
    await new Promise((r) => setTimeout(r, 1500));
    const joined = chunks.join('');
    const clean = ansiStrip(joined);
    log('4.ansi_console', {
      rawHasEsc: joined.indexOf('\u001b') >= 0,
      strippedHasEsc: clean.indexOf('\u001b') >= 0,
      hasBracket41: clean.indexOf('[41m') >= 0,
      hasUnderline: clean.indexOf('UNDERLINE') >= 0,
    });
  } catch (e) {
    log('4.ansi_console_ERROR', String((e && e.message) || e));
  }

  // ---------- 5) apk add（网络 + DNS 的最终验证）----------
  try {
    const r = await Linux.exec({
      command: 'apk add --no-cache file 2>&1 | tail -3; echo "=== version ==="; file --version 2>&1 | head -2',
      timeoutMs: 300000,
    });
    log('6.apk_add', { code: r.code, out: (r.stdout || '').slice(-400) });
  } catch (e) {
    log('6.apk_add_ERROR', String((e && e.message) || e));
  }

  // ---------- 6) 端口转发：保留规则，供电脑侧 adb forward + curl 验证 ----------
  try {
    const hostPort = 28080;
    const guestPort = 28081;
    const srv = await Linux.exec({
      command:
        `(while true; do printf 'HTTP/1.1 200 OK\\r\\nContent-Type: text/plain\\r\\n` +
        `Connection: close\\r\\nContent-Length: 11\\r\\n\\r\\nPORT_FWD_OK' ` +
        `| nc -l -p ${guestPort} -w 1; done) >/dev/null 2>&1 & echo SERVER_UP`,
      timeoutMs: 30000,
    });
    const rule = await Linux.setPortForward({ hostPort, guestPort });
    log('7.port_forward', { server: (srv.stdout || '').trim(), rule, hint: 'PC: adb forward tcp:28080 tcp:28080 && curl http://127.0.0.1:28080/' });
  } catch (e) {
    log('7.port_forward_ERROR', String((e && e.message) || e));
  }

  // ---------- 4) 特殊键：逐个 sendKey，记录写入字节数 ----------
  // keys are tested LAST：ctrl+d 会退出 shell、ctrl+z 会挂起它、ctrl+c 会打断前台，
  // 所以这些"有破坏性"的键不放进通配测试（ctrl+c 有单独的语义测试）。
  const keys = [
    'f1', 'f2', 'f3', 'f4', 'f5', 'f6', 'f7', 'f8', 'f9', 'f10', 'f11', 'f12',
    'pause', 'break', 'insert', 'delete', 'home', 'end', 'pageup', 'pagedown',
    'up', 'down', 'left', 'right', 'tab', 'shift+tab', 'backspace', 'escape', 'space',
    'ctrl+a', 'ctrl+l', 'ctrl+u', 'ctrl+@',
  ];
  const keyResult = {};
  for (const k of keys) {
    try {
      const r = await Linux.sendKey({ key: k });
      keyResult[k] = r && typeof r.written === 'number' ? r.written : 'no-written';
    } catch (e) {
      keyResult[k] = 'ERR:' + String((e && e.message) || e).slice(0, 40);
    }
  }
  log('5.keys', keyResult);

  // ---------- 7) Ctrl-C 语义：中断正在跑的 exec（正确用法）----------
  try {
    const p = Linux.exec({ command: 'sleep 25', timeoutMs: 60000 });
    await new Promise((r) => setTimeout(r, 2000));
    await Linux.sendKey({ key: 'ctrl+c' });
    const r = await p;
    log('8.ctrl_c_exec', {
      code: r.code, interrupted: r.interrupted, timedOut: r.timedOut,
      durationMs: r.durationMs, stdout: (r.stdout || '').slice(0, 40),
    });
    const after = await Linux.exec({ command: 'echo ALIVE-$((4+4))', timeoutMs: 20000 });
    log('8.after_interrupt', { code: after.code, stdout: after.stdout, timedOut: after.timedOut });
  } catch (e) {
    log('8.ctrl_c_exec_ERROR', String((e && e.message) || e));
  }

  // ---------- 11) exec 大输出截断（防止把 App 内存打爆） ----------
  try {
    const t0 = Date.now();
    const r = await Linux.exec({
      command: "head -c 9000000 /dev/zero | tr '\\0' 'a'",
      timeoutMs: 300000,
    });
    const out = r.stdout || '';
    log('11.big_output', {
      code: r.code,
      len: out.length,
      truncated: out.indexOf('output truncated') >= 0,
      ms: Date.now() - t0,
    });
  } catch (e) {
    log('11.big_output_ERROR', String((e && e.message) || e));
  }

  // ---------- 10) stop() 期间 exec 应立即返回（不是干等 timeout） ----------
  try {
    const p = Linux.exec({ command: 'sleep 60', timeoutMs: 120000 });
    await new Promise((r) => setTimeout(r, 900));
    const t0 = Date.now();
    await Linux.stop();
    const r = await p;
    log('10.stop_during_exec', {
      ms: Date.now() - t0,
      code: r.code,
      timedOut: r.timedOut,
      aborted: r.aborted === true,
    });
  } catch (e) {
    log('10.stop_during_exec_ERROR', String((e && e.message) || e));
  }

  log('9.total_ms', Date.now() - t0);
  return { done: true, totalMs: Date.now() - t0 };
}


/**
 * Ctrl-C 之后控制台失效的诊断探针（VITE_AUTOTEST_ONLY=diag）。
 * 目标：判断是"shell 死了"还是"exec 的标记通道坏了"，并找出哪种恢复动作有效。
 */
async function runInterruptDiag() {
  const log = (k, v) => {
    const body = typeof v === 'string' ? v : JSON.stringify(v);
    console.log('PLUGIN_DIAG ' + k + ' ' + String(body).replace(/\s+/g, ' ').slice(0, 600));
  };
  const chunks = [];
  const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

  try {
    await Linux.start({ bootTimeoutMs: 180000 });
  } catch (e) {
    log('start_ERROR', String((e && e.message) || e));
    return { fatal: true };
  }
  try {
    await Linux.addListener('consoleOutput', (ev) => {
      if (chunks.length < 4000) chunks.push(ev.data);
    });
  } catch (e) {
    log('listener_ERROR', String((e && e.message) || e));
  }
  const mark = () => chunks.length;
  const since = (n) => chunks.slice(n).join('').slice(-400);

  // 0) 基线：一次正常 exec
  try {
    const r = await Linux.exec({ command: 'echo BASE-$((1+1))', timeoutMs: 20000 });
    log('0.baseline_exec', { code: r.code, out: r.stdout });
  } catch (e) {
    log('0.baseline_exec_ERROR', String((e && e.message) || e));
  }

  // 1) 跑一个长命令，2 秒后 Ctrl-C
  let ctrlc = null;
  try {
    const p = Linux.exec({ command: 'sleep 25', timeoutMs: 60000 });
    await sleep(2000);
    const m = mark();
    await Linux.sendKey({ key: 'ctrl+c' });
    const r = await p;
    ctrlc = { code: r.code, interrupted: r.interrupted, durationMs: r.durationMs };
    await sleep(600);
    log('1.after_ctrlc_exec', ctrlc);
    log('1.console_after_ctrlc', since(m));
  } catch (e) {
    log('1.ctrlc_ERROR', String((e && e.message) || e));
  }

  // 2) shell 是否还活着：直接 write 一条普通命令，看 console 有没有回显/输出
  try {
    const m = mark();
    await Linux.write({ data: 'echo ALIVE-$((2+2))\n' });
    await sleep(2500);
    const out = since(m);
    log('2.write_liveness', { sawAlive: out.indexOf('ALIVE-4') >= 0, window: out });
  } catch (e) {
    log('2.write_liveness_ERROR', String((e && e.message) || e));
  }

  // 3) 中断之后直接 exec
  try {
    const r = await Linux.exec({ command: 'echo EXEC1-$((3+3))', timeoutMs: 20000 });
    log('3.exec_after_interrupt', { code: r.code, out: r.stdout, timedOut: r.timedOut });
  } catch (e) {
    log('3.exec_after_interrupt_ERROR', String((e && e.message) || e));
  }

  // 4) 恢复尝试 A：先 write 一个换行再 exec
  try {
    await Linux.write({ data: '\n' });
    await sleep(500);
    const r = await Linux.exec({ command: 'echo EXEC2-$((4+4))', timeoutMs: 20000 });
    log('4.recover_newline', { code: r.code, out: r.stdout, timedOut: r.timedOut });
  } catch (e) {
    log('4.recover_newline_ERROR', String((e && e.message) || e));
  }

  // 5) 恢复尝试 B：再发一次 Ctrl-C + 换行再 exec
  try {
    await Linux.sendKey({ key: 'ctrl+c' });
    await sleep(300);
    await Linux.write({ data: '\n' });
    await sleep(500);
    const r = await Linux.exec({ command: 'echo EXEC3-$((5+5))', timeoutMs: 20000 });
    log('5.recover_ctrlc', { code: r.code, out: r.stdout, timedOut: r.timedOut });
  } catch (e) {
    log('5.recover_ctrlc_ERROR', String((e && e.message) || e));
  }

  // 6) 恢复尝试 C：restart()（会重新拉起 shell）
  try {
    await Linux.restart({ bootTimeoutMs: 120000 });
    await sleep(1500);
    const r = await Linux.exec({ command: 'echo EXEC4-$((6+6))', timeoutMs: 25000 });
    log('6.recover_restart', { code: r.code, out: r.stdout, timedOut: r.timedOut });
  } catch (e) {
    log('6.recover_restart_ERROR', String((e && e.message) || e));
  }

  log('7.status', await Linux.getStatus().then((x) => ({ state: x.state, running: x.running })).catch((e) => 'ERR ' + e));
  return { done: true };
}


/** 中断恢复原语的隔离实验（VITE_AUTOTEST_ONLY=diag2）。 */
async function runInterruptDiag2() {
  const log = (k, v) => {
    const body = typeof v === 'string' ? v : JSON.stringify(v);
    console.log('PLUGIN_DIAG2 ' + k + ' ' + String(body).replace(/\s+/g, ' ').slice(0, 400));
  };
  const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

  try {
    await Linux.start({ bootTimeoutMs: 180000 });
  } catch (e) {
    log('start_ERROR', String((e && e.message) || e));
    return { fatal: true };
  }

  // 触发一次"中断"：跑 sleep，2 秒后 Ctrl-C
  async function interruptOnce() {
    const p = Linux.exec({ command: 'sleep 25', timeoutMs: 60000 });
    await sleep(2000);
    await Linux.sendKey({ key: 'ctrl+c' });
    const r = await p;
    return { code: r.code, interrupted: r.interrupted, ms: r.durationMs };
  }

  async function tryExec(tag, timeoutMs) {
    const t = Date.now();
    try {
      const r = await Linux.exec({ command: `echo OK-${tag}-$((8+1))`, timeoutMs: timeoutMs || 15000 });
      log('exec.' + tag, { code: r.code, out: r.stdout, timedOut: r.timedOut, ms: Date.now() - t });
      return !r.timedOut;
    } catch (e) {
      log('exec.' + tag + '_ERROR', String((e && e.message) || e).slice(0, 120));
      return false;
    }
  }

  // A: 中断后什么都不做，直接 exec
  log('A.interrupt', await interruptOnce());
  await tryExec('A_plain');

  // 如果 A 已经成功，说明前一次的状态是特例；继续测其余
  // B: 中断后只发裸换行 + 600ms
  log('B.interrupt', await interruptOnce());
  await Linux.write({ data: '\n' });
  await sleep(600);
  await tryExec('B_newline');

  // C: 中断后只再发一次 Ctrl-C + 300ms
  log('C.interrupt', await interruptOnce());
  await Linux.sendKey({ key: 'ctrl+c' });
  await sleep(300);
  await tryExec('C_ctrlc');

  // D: 中断后 Ctrl-C + 换行 + 600ms
  log('D.interrupt', await interruptOnce());
  await Linux.sendKey({ key: 'ctrl+c' });
  await sleep(200);
  await Linux.write({ data: '\n' });
  await sleep(600);
  await tryExec('D_both');

  // E: 中断后等 3 秒什么都不做
  log('E.interrupt', await interruptOnce());
  await sleep(3000);
  await tryExec('E_wait3s');

  return { done: true };
}


/** 中断恢复：Ctrl-D 重开 shell（VITE_AUTOTEST_ONLY=diag3）。 */
async function runInterruptDiag3() {
  const log = (k, v) => {
    const body = typeof v === 'string' ? v : JSON.stringify(v);
    console.log('PLUGIN_DIAG3 ' + k + ' ' + String(body).replace(/\s+/g, ' ').slice(0, 320));
  };
  const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

  try {
    await Linux.start({ bootTimeoutMs: 180000 });
  } catch (e) {
    log('start_ERROR', String((e && e.message) || e));
    return { fatal: true };
  }

  async function interruptOnce() {
    const p = Linux.exec({ command: 'sleep 25', timeoutMs: 60000 });
    await sleep(2000);
    await Linux.sendKey({ key: 'ctrl+c' });
    const r = await p;
    return { code: r.code, interrupted: r.interrupted, ms: r.durationMs };
  }

  async function tryExec(tag, timeoutMs) {
    const t = Date.now();
    try {
      const r = await Linux.exec({ command: `echo OK-${tag}-$((8+1))`, timeoutMs: timeoutMs || 12000 });
      const ok = !r.timedOut && String(r.stdout || '').indexOf('OK-' + tag + '-9') >= 0;
      log('exec.' + tag, { ok, code: r.code, out: (r.stdout || '').slice(0, 60), timedOut: r.timedOut, ms: Date.now() - t });
      return ok;
    } catch (e) {
      log('exec.' + tag + '_ERROR', String((e && e.message) || e).slice(0, 120));
      return false;
    }
  }

  // F: 中断后发 Ctrl-D（EOF）-> 看门狗重开 shell -> 等 2s -> exec
  log('F.interrupt', await interruptOnce());
  await Linux.sendKey({ key: 'ctrl+d' });
  await sleep(2000);
  await tryExec('F_ctrld_2s');

  // G: 同上，但只等 1.2s
  log('G.interrupt', await interruptOnce());
  await Linux.sendKey({ key: 'ctrl+d' });
  await sleep(1200);
  await tryExec('G_ctrld_1_2s');

  // H: 连续两次 Ctrl-D（第一次可能被吃掉）
  log('H.interrupt', await interruptOnce());
  await Linux.sendKey({ key: 'ctrl+d' });
  await sleep(400);
  await Linux.sendKey({ key: 'ctrl+d' });
  await sleep(1800);
  await tryExec('H_ctrld_twice');

  return { done: true };
}


/** exec 通道压力测试（VITE_AUTOTEST_ONLY=stress）。 */
async function runStressProbe() {
  const log = (k, v) => {
    const body = typeof v === 'string' ? v : JSON.stringify(v);
    console.log('PLUGIN_STRESS ' + k + ' ' + String(body).replace(/\s+/g, ' ').slice(0, 400));
  };
  const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
  const platform = (window.Capacitor && window.Capacitor.getPlatform)
    ? window.Capacitor.getPlatform() : 'unknown';
  const emitResult = (ok, checks, extra) =>
    console.log('PLUGIN_AUTOTEST_RESULT ' + JSON.stringify({
      ok, platform, only: 'stress', checks, ...(extra || {}),
    }));

  try {
    await Linux.start({ bootTimeoutMs: 180000 });
  } catch (e) {
    log('start_ERROR', String((e && e.message) || e));
    emitResult(false, { start: false }, { fatal: String((e && e.message) || e).slice(0, 160) });
    return { fatal: true };
  }

  // A) 连续 20 次 exec
  let okA = 0;
  const tA = Date.now();
  for (let i = 0; i < 20; i++) {
    try {
      const r = await Linux.exec({ command: `echo N${i}-$((1+${i}))`, timeoutMs: 20000 });
      if (r.code === 0 && (r.stdout || '').indexOf(`N${i}-${i + 1}`) >= 0) okA++;
      else log('A_fail', { i, code: r.code, out: (r.stdout || '').slice(0, 40) });
    } catch (e) {
      log('A_error', { i, msg: String((e && e.message) || e).slice(0, 80) });
    }
  }
  log('A_sequential', { ok: okA, total: 20, ms: Date.now() - tA });

  // B) 退出码
  let okB = true;
  for (const [cmd, want] of [['true', 0], ['false', 1], ['sh -c "exit 42"', 42]]) {
    try {
      const r = await Linux.exec({ command: cmd, timeoutMs: 15000 });
      const good = r.code === want;
      if (!good) okB = false;
      log('B_exit_' + want, { code: r.code, ok: good });
    } catch (e) {
      okB = false;
      log('B_error_' + want, String((e && e.message) || e).slice(0, 100));
    }
  }

  // C) stderr 分离（iOS 的 pty 合并 stdout/stderr，按合并语义验证）
  const rc = await Linux.exec({ command: 'echo OUT; echo ERR >&2', timeoutMs: 15000 });
  const cOut = rc.stdout || '';
  const cErr = rc.stderr || '';
  const mergedStreams = platform === 'ios';
  const okC = mergedStreams
    ? cOut.indexOf('OUT') >= 0 && cOut.indexOf('ERR') >= 0
    : cOut.indexOf('ERR') < 0 && cErr.indexOf('ERR') >= 0;
  log('C_streams', { out: cOut, err: cErr, sep: okC, merged: mergedStreams });

  // D) 大输出（~200KB）；iSH 的 pty 吞吐明显低于 Android，给 iOS 更长超时
  const dTimeoutMs = platform === 'ios' ? 120000 : 60000;
  const rd = await Linux.exec({ command: 'seq 1 20000', timeoutMs: dTimeoutMs });
  const dOut = rd.stdout || '';
  const dLines = dOut.split('\n').length;
  const okD = rd.code === 0 && dLines >= 20001;
  log('D_large', { len: dOut.length, lines: dLines, code: rd.code, ok: okD, timeoutMs: dTimeoutMs });

  // E) 连续中断 5 次：每次 sleep + ctrl-C，然后立刻 exec
  let okE = 0;
  for (let i = 0; i < 5; i++) {
    try {
      const p = Linux.exec({ command: 'sleep 30', timeoutMs: 60000 });
      await sleep(800);
      await Linux.sendKey({ key: 'ctrl+c' });
      const r = await p;
      const after = await Linux.exec({ command: `echo AFTER${i}-$((2+2))`, timeoutMs: 20000 });
      const ok = r.interrupted === true && after.code === 0 && (after.stdout || '').indexOf(`AFTER${i}-4`) >= 0;
      if (ok) okE++;
      else log('E_fail', { i, interrupted: r.interrupted, afterCode: after.code, out: (after.stdout || '').slice(0, 40) });
    } catch (e) {
      log('E_error', { i, msg: String((e && e.message) || e).slice(0, 80) });
    }
  }
  log('E_interrupts', { ok: okE, total: 5 });

  // F) 并发调用：Android 串行化两个都成功；iOS 设计上是单 exec，
  //    第二个应明确 BUSY 而不是排队，随后必须恢复。
  let okF = false;
  try {
    if (platform === 'ios') {
      const f1p = Linux.exec({ command: 'sleep 2; echo CONC-A', timeoutMs: 20000 });
      await sleep(250);
      let busy = false;
      try {
        await Linux.exec({ command: 'echo CONC-B', timeoutMs: 20000 });
      } catch (e) {
        busy = String((e && e.message) || e).indexOf('BUSY') >= 0;
      }
      const f1 = await f1p;
      const f2 = await Linux.exec({ command: 'echo CONC-B', timeoutMs: 20000 });
      okF = busy
        && (f1.stdout || '').indexOf('CONC-A') >= 0
        && (f2.stdout || '').indexOf('CONC-B') >= 0;
      log('F_concurrent', {
        mode: 'ios-single-exec',
        busyRejected: busy,
        a: (f1.stdout || '').trim(),
        b: (f2.stdout || '').trim(),
        ok: okF,
      });
    } else {
      const [f1, f2] = await Promise.all([
        Linux.exec({ command: 'echo CONC-A', timeoutMs: 20000 }),
        Linux.exec({ command: 'echo CONC-B', timeoutMs: 20000 }),
      ]);
      okF = (f1.stdout || '').indexOf('CONC-A') >= 0 && (f2.stdout || '').indexOf('CONC-B') >= 0;
      log('F_concurrent', {
        a: (f1.stdout || '').trim(), b: (f2.stdout || '').trim(),
        ok: okF,
      });
    }
  } catch (e) {
    log('F_concurrent_ERROR', String((e && e.message) || e).slice(0, 120));
  }

  // G) 超时（不中断）
  let okG = false;
  try {
    const rs = await Linux.exec({ command: 'sleep 20', timeoutMs: 3000 });
    okG = rs.timedOut === true;
    log('G_timeout', { code: rs.code, timedOut: rs.timedOut, ms: rs.durationMs, ok: okG });
  } catch (e) {
    log('G_timeout_ERROR', String((e && e.message) || e).slice(0, 80));
  }

  // H) 超时之后的 exec 是否还能用
  let okH = false;
  try {
    const rh = await Linux.exec({ command: 'echo RECOVER-$((3+3))', timeoutMs: 20000 });
    okH = rh.code === 0 && (rh.stdout || '').indexOf('RECOVER-6') >= 0;
    log('H_after_timeout', { code: rh.code, out: (rh.stdout || '').trim(), ok: okH });
  } catch (e) {
    log('H_after_timeout_ERROR', String((e && e.message) || e).slice(0, 80));
  }

  const checks = {
    A: okA === 20,
    B: okB,
    C: okC,
    D: okD,
    E: okE === 5,
    F: okF,
    G: okG,
    H: okH,
  };
  const ok = Object.values(checks).every(Boolean);
  log('SUMMARY', { ok, checks });
  log('DONE', { ok });
  emitResult(ok, checks, {
    values: { sequentialOk: okA, interruptsOk: okE, largeLines: dLines },
  });
  return { done: true, ok, checks };
}


/** 模拟器（x86_64）上的降级路径检查：所有 API 都应优雅报错、不崩溃。 */
async function runEmuProbe() {
  const log = (k, v) => {
    const body = typeof v === 'string' ? v : JSON.stringify(v);
    console.log('PLUGIN_EMU ' + k + ' ' + String(body).replace(/\s+/g, ' ').slice(0, 400));
  };
  const call = async (name, fn) => {
    try {
      const r = await fn();
      log(name + '.ok', r);
    } catch (e) {
      log(name + '.err', String((e && e.message) || e).slice(0, 160));
    }
  };

  await call('caps', async () => {
    const c = await Linux.getCapabilities();
    return {
      supported: c.supported,
      engine: c.engine,
      persistence: c.persistence,
      minAbis: c.minimum && c.minimum.abis,
      minAbisIsArray: Array.isArray(c.minimum && c.minimum.abis),
      reasons: c.reasons,
      reasonsIsArray: Array.isArray(c.reasons),
    };
  });

  await call('status', () => Linux.getStatus());
  await call('info', async () => {
    const i = await Linux.getInfo();
    return { supported: i.supported, state: i.state, hasEngine: !!i.enginePath };
  });

  await call('start', () => Linux.start({ bootTimeoutMs: 5000 }));
  await call('restart', () => Linux.restart({ bootTimeoutMs: 5000 }));
  await call('exec', () => Linux.exec({ command: 'echo hi', timeoutMs: 2000 }));
  await call('write', () => Linux.write({ data: 'x' }));
  await call('sendKey', () => Linux.sendKey({ key: 'enter' }));

  await call('shareDir', async () => {
    const d = await Linux.getShareDir();
    return { hostPath: d.hostPath, guestPath: d.guestPath };
  });

  await call('portForwardSet', async () => {
    const r = await Linux.setPortForward({ hostPort: 28090, guestPort: 28091 });
    return r;
  });
  await call('portForwardList', async () => {
    const r = await Linux.listPortForwards();
    return r;
  });
  await call('portForwardRemove', async () => {
    const r = await Linux.removePortForward({ hostPort: 28090 });
    return r;
  });

  await call('stop', () => Linux.stop());
  await call('reset', () => Linux.reset({ deleteDisk: false, deleteRootfs: false }));

  log('DONE', {});
  return { done: true };
}


/** exec 延迟归因（VITE_AUTOTEST_ONLY=perf）：在客户机内部计时各个动作。 */
async function runPerfProbe() {
  const log = (k, v) => {
    const body = typeof v === 'string' ? v : JSON.stringify(v);
    console.log('PLUGIN_PERF ' + k + ' ' + String(body).replace(/\s+/g, ' ').slice(0, 500));
  };
  try {
    await Linux.start({ bootTimeoutMs: 180000 });
  } catch (e) {
    log('start_ERROR', String((e && e.message) || e));
    return { fatal: true };
  }

  const bench = [
    'up() { cut -d" " -f1 /proc/uptime; }',
    'A=$(up)',
    'for i in 1 2 3 4 5; do : > /tmp/bpf-$i; done',
    'B=$(up)',
    'for i in 1 2 3 4 5; do : > /mnt/host/.capinux-exec/bpf-$i; done',
    'C=$(up)',
    'for i in 1 2 3 4 5; do ( : ); done',
    'D=$(up)',
    'for i in 1 2 3 4 5; do sleep 0.02; done',
    'E=$(up)',
    'for i in 1 2 3 4 5; do /bin/true; done',
    'F=$(up)',
    'echo "local5=$A|$B shared5=$B|$C sub5=$C|$D sleep5=$D|$E true5=$E|$F"',
    'rm -f /mnt/host/.capinux-exec/bpf-* /tmp/bpf-*',
  ].join('\n');

  const r = await Linux.exec({ command: bench, timeoutMs: 60000 });
  log('bench', { code: r.code, out: (r.stdout || '').trim(), err: (r.stderr || '').trim().slice(0, 120) });

  // 连续 5 次 echo，看单次稳定值
  const times = [];
  for (let i = 0; i < 5; i++) {
    const t = await Linux.exec({ command: `echo P${i}`, timeoutMs: 20000 });
    times.push(t.durationMs);
  }
  log('echo5', times);
  return { done: true };
}


/** 对比两条路径的延迟：交互终端(write→consoleOutput) vs exec() API。 */
async function runLatencyProbe() {
  const log = (k, v) => {
    const body = typeof v === 'string' ? v : JSON.stringify(v);
    console.log('PLUGIN_LAT ' + k + ' ' + String(body).replace(/\s+/g, ' ').slice(0, 400));
  };
  try {
    await Linux.start({ bootTimeoutMs: 180000 });
  } catch (e) {
    log('start_ERROR', String((e && e.message) || e));
    return { fatal: true };
  }

  // 收集 consoleOutput
  let consoleBuf = '';
  const handle = await Linux.addListener('consoleOutput', (ev) => {
    consoleBuf += (ev && ev.data) || '';
  });

  // A) 交互终端路径：write('echo ...') → 在 consoleOutput 里看到结果
  const termTimes = [];
  for (let i = 0; i < 5; i++) {
    const marker = 'CT' + i + 'X' + i;
    consoleBuf = '';
    const t0 = performance.now();
    await Linux.write({ data: `echo ${marker}\n` });
    const deadline = t0 + 15000;
    while (performance.now() < deadline) {
      if (consoleBuf.indexOf(marker) >= 0 && consoleBuf.split(marker).length > 1) break;
      await new Promise((r) => setTimeout(r, 10));
    }
    termTimes.push(Math.round(performance.now() - t0));
  }
  log('terminal_write_roundtrip_ms', termTimes);

  // B) exec() 路径：同一条命令
  const execTimes = [];
  for (let i = 0; i < 5; i++) {
    const t = await Linux.exec({ command: `echo ET${i}X${i}`, timeoutMs: 20000 });
    execTimes.push(t.durationMs);
  }
  log('exec_api_ms', execTimes);

  // C) 交互终端跑一个稍重的命令（ls -al）
  consoleBuf = '';
  const t0 = performance.now();
  await Linux.write({ data: 'ls -al /etc | head -3; echo LSDONE\n' });
  const deadline = t0 + 20000;
  while (performance.now() < deadline) {
    if (consoleBuf.indexOf('LSDONE') >= 0) break;
    await new Promise((r) => setTimeout(r, 10));
  }
  log('terminal_ls_ms', Math.round(performance.now() - t0));

  try {
    handle && handle.remove && (await handle.remove());
  } catch (e) {
    // ignore
  }
  log('DONE', {});
  return { done: true };
}


/**
 * 三个问题的可靠端到端验证（VITE_AUTOTEST_ONLY=verify）。
 * 宁可慢：端口转发优先用 busybox-extras 的 httpd（真 HTTP 服务），装不上才退回 nc。
 */
async function runVerifyProbe() {
  const log = (k, v) => {
    const body = typeof v === 'string' ? v : JSON.stringify(v);
    console.log('PLUGIN_VERIFY ' + k + ' ' + String(body).replace(/\s+/g, ' ').slice(0, 460));
  };
  const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

  try {
    await Linux.start({ bootTimeoutMs: 180000 });
  } catch (e) {
    log('start_ERROR', String((e && e.message) || e));
    return { fatal: true };
  }

  // ---- 0) 工具面：确认客户机里有什么 ----
  try {
    const t = await Linux.exec({
      command: 'for c in dd nc wget httpd netstat apk od stty; do printf "%s=" "$c"; command -v "$c" 2>/dev/null || echo MISSING; done',
      timeoutMs: 30000,
    });
    log('0.tools', { out: (t.stdout || '').replace(/\n/g, ' ') });
  } catch (e) {
    log('0.tools_ERROR', String((e && e.message) || e));
  }

  // ---- 1) 按键端到端：raw 模式 + dd 精确读 55 字节 ----
  const EXPECT = {
    f1: '1b4f50', f5: '1b5b31357e', f12: '1b5b32347e', pause: '13', break: '03',
    insert: '1b5b327e', delete: '1b5b337e', home: '1b5b48', end: '1b5b46',
    pageup: '1b5b357e', pagedown: '1b5b367e', up: '1b5b41', down: '1b5b42',
    left: '1b5b44', right: '1b5b43', tab: '09', 'shift+tab': '1b5b5a', escape: '1b', backspace: '7f',
  };
  const keys = Object.keys(EXPECT);
  const want = keys.map((k) => EXPECT[k]).join('');
  const totalBytes = want.length / 2;
  try {
    await Linux.write({
      data: `stty -echo raw -isig; rm -f /tmp/kt.txt; dd if=/dev/ttyAMA0 of=/tmp/kt.txt bs=1 count=${totalBytes} 2>/dev/null; stty sane\n`,
    });
    await sleep(700);
    for (const k of keys) {
      await Linux.sendKey({ key: k });
      await sleep(60);
    }
    await sleep(1200);
    const r = await Linux.exec({
      command: 'od -An -tx1 -v /tmp/kt.txt | tr -s " " | tr -d "\\n"',
      timeoutMs: 20000,
    });
    const got = (r.stdout || '').replace(/\s+/g, '');
    log('1.keys_e2e', {
      match: got === want,
      gotLen: got.length / 2,
      wantLen: totalBytes,
      got: got.slice(0, 140),
      want: want.slice(0, 140),
    });
  } catch (e) {
    log('1.keys_ERROR', String((e && e.message) || e));
  }

  let consoleBuf = '';
  const handler = await Linux.addListener('consoleOutput', (ev) => {
    consoleBuf += (ev && ev.data) || '';
  });

  // ---- 2) ANSI：CSI 跨 chunk（命令文本里不含字面 "[31m"，避免回显干扰） ----
  try {
    consoleBuf = '';
    await Linux.write({ data: "s=$(printf '\\033'); printf '%s[3' \"$s\"; sleep 0.3; printf '1mREDX%s[0m\\n' \"$s\"\n" });
    await sleep(1500);
    const b = consoleBuf;
    const clean = ansiStrip(b);
    log('2.split_csi', {
      rawHasEsc: b.indexOf('\u001b') >= 0,
      strippedHasEsc: clean.indexOf('\u001b') >= 0,
      has31m: clean.indexOf('[31m') >= 0,
      hasREDX: clean.indexOf('REDX') >= 0,
      tail: clean.slice(-70),
    });
  } catch (e) {
    log('2.split_csi_ERROR', String((e && e.message) || e));
  }

  // ---- 3) ANSI：OSC 跨 chunk ----
  try {
    consoleBuf = '';
    await Linux.write({ data: "s=$(printf '\\033'); printf '%s]0;TI' \"$s\"; sleep 0.3; printf 'TLE%s\\\\' \"$s\"; echo OSCDONE\n" });
    await sleep(1500);
    const c = consoleBuf;
    const clean = ansiStrip(c);
    log('3.split_osc', {
      rawHasEsc: c.indexOf('\u001b') >= 0,
      strippedHasEsc: clean.indexOf('\u001b') >= 0,
      hasBell: clean.indexOf('\u0007') >= 0,
      hasOscDone: clean.indexOf('OSCDONE') >= 0,
    });
  } catch (e) {
    log('3.split_osc_ERROR', String((e && e.message) || e));
  }

  try {
    handler && handler.remove && (await handler.remove());
  } catch (e) {
    // ignore
  }

  // ---- 4) 端口转发：优先 httpd（busybox-extras），退回 nc ----
  const hostPort = 28080;
  const guestPort = 28081;
  try {
    const setup = await Linux.exec({
      command:
        `pkill httpd 2>/dev/null; pkill -f 'nc -l' 2>/dev/null; mkdir -p /tmp/www; ` +
        `printf 'PORT_FWD_OK\\n' > /tmp/www/index.html; ` +
        `command -v httpd >/dev/null 2>&1 || apk add --no-cache busybox-extras 2>&1 | tail -2; ` +
        `echo "httpd=$(command -v httpd || echo MISSING)"; ` +
        `httpd -p ${guestPort} -h /tmp/www 2>&1; sleep 1; ` +
        `echo "wget=$(wget -qO- http://127.0.0.1:${guestPort}/ 2>&1 || echo FAIL)"; ` +
        `echo "listen=$(netstat -tln 2>/dev/null | grep ${guestPort} || echo NONE)"`,
      timeoutMs: 240000,
    });
    log('4.guest_setup', {
      code: setup.code,
      out: (setup.stdout || '').replace(/\n/g, ' | ').slice(0, 300),
      err: (setup.stderr || '').replace(/\n/g, ' | ').slice(0, 120),
    });

    const rule = await Linux.setPortForward({ hostPort, guestPort });
    log('4.rule', { rule, hint: 'PC: adb forward tcp:28080 tcp:28080 && curl -s http://127.0.0.1:28080/' });
  } catch (e) {
    log('4.port_forward_ERROR', String((e && e.message) || e));
  }

  log('DONE', {});
  return { done: true };
}


/** apk 源 / 联网诊断（VITE_AUTOTEST_ONLY=apk）。 */
async function runApkProbe() {
  const log = (k, v) => {
    const body = typeof v === 'string' ? v : JSON.stringify(v);
    console.log('PLUGIN_APK ' + k + ' ' + String(body).replace(/\s+/g, ' ').slice(0, 460));
  };
  try {
    await Linux.start({ bootTimeoutMs: 180000 });
  } catch (e) {
    log('start_ERROR', String((e && e.message) || e));
    return { fatal: true };
  }

  // 0) 源与网络
  try {
    const r = await Linux.exec({
      command: 'echo "repos:"; cat /etc/apk/repositories; echo "dns:"; cat /etc/resolv.conf; '
        + 'echo "route:"; ip route 2>/dev/null | head -3; '
        + 'echo "ping:"; (ping -c1 -W2 10.0.2.3 >/dev/null 2>&1 && echo GW_OK || echo GW_FAIL)',
      timeoutMs: 30000,
    });
    log('0.env', { out: (r.stdout || '').replace(/\n/g, ' | ').slice(0, 400) });
  } catch (e) {
    log('0.env_ERROR', String((e && e.message) || e));
  }

  // 1) apk update 计时
  try {
    const t0 = Date.now();
    const r = await Linux.exec({ command: 'apk update 2>&1 | tail -3', timeoutMs: 180000 });
    log('1.apk_update', { ms: Date.now() - t0, code: r.code, out: (r.stdout || '').replace(/\n/g, ' | ').slice(0, 200) });
  } catch (e) {
    log('1.apk_update_ERROR', String((e && e.message) || e).slice(0, 120));
  }

  // 2) apk add python3 计时（默认源）
  try {
    const t0 = Date.now();
    const r = await Linux.exec({ command: 'apk add --no-cache python3 2>&1 | tail -4', timeoutMs: 300000 });
    log('2.apk_add_python3', { ms: Date.now() - t0, code: r.code, out: (r.stdout || '').replace(/\n/g, ' | ').slice(0, 300) });
  } catch (e) {
    log('2.apk_add_python3_ERROR', String((e && e.message) || e).slice(0, 120));
  }

  // 3) python3 是否可用
  try {
    const r = await Linux.exec({ command: 'python3 -c "print(1+1)" 2>&1', timeoutMs: 60000 });
    log('3.python3', { code: r.code, out: (r.stdout || '').trim().slice(0, 60) });
  } catch (e) {
    log('3.python3_ERROR', String((e && e.message) || e).slice(0, 120));
  }

  log('DONE', {});
  return { done: true };
}


/** apk 源切换验证（VITE_AUTOTEST_ONLY=mirror）：默认源 vs 国内镜像的 apk update 耗时。 */
async function runMirrorProbe() {
  const log = (k, v) => {
    const body = typeof v === 'string' ? v : JSON.stringify(v);
    console.log('PLUGIN_MIRROR ' + k + ' ' + String(body).replace(/\s+/g, ' ').slice(0, 460));
  };
  try {
    await Linux.start({ bootTimeoutMs: 180000 });
  } catch (e) {
    log('start_ERROR', String((e && e.message) || e));
    return { fatal: true };
  }

  try {
    const before = await Linux.getApkMirror();
    log('0.before', before);
    const repos = await Linux.exec({ command: 'cat /etc/apk/repositories', timeoutMs: 20000 });
    log('0.repos', (repos.stdout || '').replace(/\n/g, ' | '));
  } catch (e) {
    log('0.before_ERROR', String((e && e.message) || e));
  }

  // 默认源计时
  try {
    const t0 = Date.now();
    const r = await Linux.exec({ command: 'apk update 2>&1 | tail -2', timeoutMs: 180000 });
    log('1.update_default', { ms: Date.now() - t0, code: r.code, out: (r.stdout || '').replace(/\n/g, ' | ').slice(0, 160) });
  } catch (e) {
    log('1.update_default_ERROR', String((e && e.message) || e).slice(0, 120));
  }

  // 切到清华镜像
  try {
    const set = await Linux.setApkMirror({ url: 'https://mirrors.tuna.tsinghua.edu.cn/alpine' });
    log('2.set_mirror', set);
    const repos = await Linux.exec({ command: 'cat /etc/apk/repositories', timeoutMs: 20000 });
    log('2.repos', (repos.stdout || '').replace(/\n/g, ' | '));
  } catch (e) {
    log('2.set_mirror_ERROR', String((e && e.message) || e).slice(0, 160));
  }

  // 镜像源计时
  try {
    const t0 = Date.now();
    const r = await Linux.exec({ command: 'apk update 2>&1 | tail -2', timeoutMs: 180000 });
    log('3.update_mirror', { ms: Date.now() - t0, code: r.code, out: (r.stdout || '').replace(/\n/g, ' | ').slice(0, 160) });
  } catch (e) {
    log('3.update_mirror_ERROR', String((e && e.message) || e).slice(0, 120));
  }

  // 小包安装验证镜像可用
  try {
    const t0 = Date.now();
    const r = await Linux.exec({ command: 'apk add --no-cache file 2>&1 | tail -2', timeoutMs: 180000 });
    log('4.add_file', { ms: Date.now() - t0, code: r.code, out: (r.stdout || '').replace(/\n/g, ' | ').slice(0, 160) });
  } catch (e) {
    log('4.add_file_ERROR', String((e && e.message) || e).slice(0, 120));
  }

  // 复位为默认源
  try {
    const reset = await Linux.setApkMirror({});
    log('5.reset', reset);
    const repos = await Linux.exec({ command: 'cat /etc/apk/repositories', timeoutMs: 20000 });
    log('5.repos', (repos.stdout || '').replace(/\n/g, ' | '));
  } catch (e) {
    log('5.reset_ERROR', String((e && e.message) || e).slice(0, 160));
  }

  log('DONE', {});
  return { done: true };
}


/** ram / disk 两种启动方式的功能对照（VITE_AUTOTEST_ONLY=modes）。 */
async function runModesProbe() {
  const log = (k, v) => {
    const body = typeof v === 'string' ? v : JSON.stringify(v);
    console.log('PLUGIN_MODES ' + k + ' ' + String(body).replace(/\s+/g, ' ').slice(0, 460));
  };
  const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

  let consoleBuf = '';
  let handler = null;

  async function startWatch() {
    try {
      handler = await Linux.addListener('consoleOutput', (ev) => {
        consoleBuf += (ev && ev.data) || '';
      });
    } catch (e) {
      // ignore
    }
  }
  async function stopWatch() {
    try {
      handler && handler.remove && (await handler.remove());
    } catch (e) {
      // ignore
    }
    handler = null;
  }

  // 一组通用检查（两种模式都跑）
  async function checks(mode) {
    const out = { mode };

    // 1) exec
    try {
      const r = await Linux.exec({ command: `echo EXEC-${mode}-$((3+4))`, timeoutMs: 30000 });
      out.exec = { code: r.code, out: (r.stdout || '').trim() };
    } catch (e) {
      out.exec = { error: String((e && e.message) || e).slice(0, 100) };
    }

    // 2) 终端 write + consoleOutput（流式路径）
    try {
      consoleBuf = '';
      await Linux.write({ data: `echo TERM-${mode}-$((5+5))\n` });
      const deadline = Date.now() + 15000;
      let seen = false;
      while (Date.now() < deadline) {
        if (consoleBuf.indexOf(`TERM-${mode}-10`) >= 0) {
          seen = true;
          break;
        }
        await sleep(50);
      }
      out.terminal = { seen };
    } catch (e) {
      out.terminal = { error: String((e && e.message) || e).slice(0, 100) };
    }

    // 3) sendKey
    try {
      const r = await Linux.sendKey({ key: 'f5' });
      out.sendKey = { written: r && r.written };
    } catch (e) {
      out.sendKey = { error: String((e && e.message) || e).slice(0, 100) };
    }

    // 4) 共享目录（9p）
    try {
      const r = await Linux.exec({ command: 'echo SHARE_OK > /mnt/host/.capinux-share-test && cat /mnt/host/.capinux-share-test', timeoutMs: 30000 });
      out.share = { code: r.code, out: (r.stdout || '').trim() };
    } catch (e) {
      out.share = { error: String((e && e.message) || e).slice(0, 100) };
    }

    // 5) 端口转发（控制面；数据面在 PC 侧 curl）
    try {
      const rule = await Linux.setPortForward({ hostPort: 28080, guestPort: 28081 });
      const list = await Linux.listPortForwards();
      out.portForward = { rule, count: (list.forwards || []).length };
      await Linux.removePortForward({ hostPort: 28080 });
    } catch (e) {
      out.portForward = { error: String((e && e.message) || e).slice(0, 100) };
    }

    // 6) 状态
    try {
      const st = await Linux.getStatus();
      out.status = { state: st.state, rootfsMode: st.rootfsMode, persistence: st.persistence };
    } catch (e) {
      out.status = { error: String((e && e.message) || e).slice(0, 100) };
    }
    return out;
  }

  await startWatch();

  // ---------- RAM 模式 ----------
  try {
    await Linux.start({ rootfsMode: 'ram', bootTimeoutMs: 180000 });
    log('1.ram', await checks('RAM'));
  } catch (e) {
    log('1.ram_ERROR', String((e && e.message) || e).slice(0, 160));
  }
  try {
    await Linux.stop();
  } catch (e) {
    log('1.ram_stop_ERROR', String((e && e.message) || e).slice(0, 120));
  }

  // ---------- DISK 模式（持久化） ----------
  try {
    const t0 = Date.now();
    await Linux.start({ rootfsMode: 'disk', diskSizeMb: 2048, bootTimeoutMs: 300000 });
    log('2.disk_boot', { ms: Date.now() - t0 });
    log('2.disk', await checks('DISK'));
  } catch (e) {
    log('2.disk_ERROR', String((e && e.message) || e).slice(0, 200));
  }

  // 装一个小包，验证"能装"
  try {
    const t0 = Date.now();
    const r = await Linux.exec({ command: 'apk add --no-cache file 2>&1 | tail -2', timeoutMs: 240000 });
    log('3.disk_apk_add', { ms: Date.now() - t0, code: r.code, out: (r.stdout || '').replace(/\n/g, ' | ').slice(0, 160) });
  } catch (e) {
    log('3.disk_apk_add_ERROR', String((e && e.message) || e).slice(0, 120));
  }

  // 重启（disk 模式），验证持久化 + exec 仍可用
  try {
    const t0 = Date.now();
    await Linux.restart({ rootfsMode: 'disk', diskSizeMb: 2048, bootTimeoutMs: 300000 });
    log('4.disk_restart', { ms: Date.now() - t0 });
    const r = await Linux.exec({ command: 'command -v file; echo AFTER-REBOOT-$((6+6))', timeoutMs: 30000 });
    log('4.after_reboot', { code: r.code, out: (r.stdout || '').replace(/\n/g, ' | ').slice(0, 160) });
  } catch (e) {
    log('4.disk_restart_ERROR', String((e && e.message) || e).slice(0, 160));
  }

  await stopWatch();
  log('DONE', {});
  return { done: true };
}


/** 持久化磁盘模式（rootfsMode:'disk'）的完整验收（VITE_AUTOTEST_ONLY=disk）。 */
async function runDiskProbe() {
  const log = (k, v) => {
    const body = typeof v === 'string' ? v : JSON.stringify(v);
    console.log('PLUGIN_DISK ' + k + ' ' + String(body).replace(/\s+/g, ' ').slice(0, 460));
  };
  const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

  let consoleBuf = '';
  let handler = null;
  try {
    handler = await Linux.addListener('consoleOutput', (ev) => {
      consoleBuf += (ev && ev.data) || '';
    });
  } catch (e) {
    // ignore
  }

  try {
    await Linux.start({ rootfsMode: 'disk', diskSizeMb: 2048, bootTimeoutMs: 300000 });
  } catch (e) {
    log('start_ERROR', String((e && e.message) || e).slice(0, 160));
    return { fatal: true };
  }

  // 1) 身份：版本戳 + /init 是否是带 exec 代理的那版
  try {
    const r = await Linux.exec({
      command: 'echo "stamp=$(cat /etc/capinux/rootfs-version 2>/dev/null)"; '
        + 'echo "mode=$(cat /etc/capinux/rootfs-mode 2>/dev/null)"; '
        + 'echo "agent=$(grep -c capinux-exec /run/exec-agent.sh 2>/dev/null || echo 0)"; '
        + 'echo "mirror_script=$(test -x /etc/capinux/apply-mirror.sh && echo yes || echo no)"',
      timeoutMs: 30000,
    });
    log('1.identity', (r.stdout || '').replace(/\n/g, ' | '));
  } catch (e) {
    log('1.identity_ERROR', String((e && e.message) || e).slice(0, 120));
  }

  // 2) 老磁盘升级路径：伪造一个旧版本戳 -> 重启 -> 应被 bootstrap 更新
  try {
    await Linux.exec({ command: 'echo FAKEOLD > /etc/capinux/rootfs-version', timeoutMs: 20000 });
    const t0 = Date.now();
    await Linux.restart({ rootfsMode: 'disk', diskSizeMb: 2048, bootTimeoutMs: 300000 });
    log('2.restart_for_upgrade', { ms: Date.now() - t0 });
    const r = await Linux.exec({ command: 'cat /etc/capinux/rootfs-version', timeoutMs: 20000 });
    log('2.stamp_after', { stamp: (r.stdout || '').trim(), upgraded: (r.stdout || '').trim() !== 'FAKEOLD' });
  } catch (e) {
    log('2.upgrade_ERROR', String((e && e.message) || e).slice(0, 160));
  }

  // 3) 基础功能（重启后）
  try {
    const r = await Linux.exec({ command: 'echo DISK-UTF8-中文-🚀-$((2+9))', timeoutMs: 30000 });
    log('3.exec_utf8', { code: r.code, out: (r.stdout || '').trim() });
  } catch (e) {
    log('3.exec_utf8_ERROR', String((e && e.message) || e).slice(0, 120));
  }

  try {
    consoleBuf = '';
    await Linux.write({ data: 'echo TERM-DISK-$((4+4))\n' });
    const deadline = Date.now() + 15000;
    let seen = false;
    while (Date.now() < deadline) {
      if (consoleBuf.indexOf('TERM-DISK-8') >= 0) { seen = true; break; }
      await sleep(50);
    }
    log('4.terminal', { seen });
  } catch (e) {
    log('4.terminal_ERROR', String((e && e.message) || e).slice(0, 120));
  }

  try {
    consoleBuf = '';
    await Linux.write({ data: "s=$(printf '\\033'); printf '%s[3' \"$s\"; sleep 0.3; printf '1mREDX%s[0m\\n' \"$s\"\n" });
    await sleep(1500);
    const clean = ansiStrip(consoleBuf);
    log('5.ansi_split_csi', {
      rawHasEsc: consoleBuf.indexOf('\u001b') >= 0,
      strippedHasEsc: clean.indexOf('\u001b') >= 0,
      has31m: clean.indexOf('[31m') >= 0,
      hasREDX: clean.indexOf('REDX') >= 0,
    });
  } catch (e) {
    log('5.ansi_ERROR', String((e && e.message) || e).slice(0, 120));
  }

  // 4) 按键（复用 raw+dd 的方法）
  const EXPECT = {
    f1: '1b4f50', f5: '1b5b31357e', f12: '1b5b32347e', pause: '13', break: '03',
    insert: '1b5b327e', delete: '1b5b337e', home: '1b5b48', end: '1b5b46',
    pageup: '1b5b357e', pagedown: '1b5b367e', up: '1b5b41', down: '1b5b42',
    left: '1b5b44', right: '1b5b43', tab: '09', 'shift+tab': '1b5b5a', escape: '1b', backspace: '7f',
  };
  try {
    const keys = Object.keys(EXPECT);
    const want = keys.map((k) => EXPECT[k]).join('');
    const total = want.length / 2;
    await Linux.write({ data: `stty -echo raw -isig; rm -f /tmp/kt2.txt; dd if=/dev/ttyAMA0 of=/tmp/kt2.txt bs=1 count=${total} 2>/dev/null; stty sane\n` });
    await sleep(700);
    for (const k of keys) {
      await Linux.sendKey({ key: k });
      await sleep(60);
    }
    await sleep(1200);
    const r = await Linux.exec({ command: 'od -An -tx1 -v /tmp/kt2.txt | tr -s " " | tr -d "\\n"', timeoutMs: 20000 });
    const got = (r.stdout || '').replace(/\s+/g, '');
    log('6.keys_e2e', { match: got === want, gotLen: got.length / 2, wantLen: total });
  } catch (e) {
    log('6.keys_ERROR', String((e && e.message) || e).slice(0, 120));
  }

  // 5) 端口转发：dpkg 里的 httpd（disk 模式下装过就持久）
  try {
    const setup = await Linux.exec({
      command:
        `pkill httpd 2>/dev/null; mkdir -p /tmp/www; printf 'PORT_FWD_OK\\n' > /tmp/www/index.html; ` +
        `command -v httpd >/dev/null 2>&1 || apk add --no-cache busybox-extras >/dev/null 2>&1; ` +
        `httpd -p 28081 -h /tmp/www; sleep 0.8; ` +
        `echo "httpd=$(command -v httpd || echo MISSING)"; ` +
        `echo "wget=$(wget -qO- http://127.0.0.1:28081/ 2>&1 || echo FAIL)"`,
      timeoutMs: 240000,
    });
    const rule = await Linux.setPortForward({ hostPort: 28080, guestPort: 28081 });
    log('7.port_forward', {
      setup: (setup.stdout || '').replace(/\n/g, ' | ').slice(0, 240),
      rule,
      hint: 'PC: adb forward tcp:28080 tcp:28080 && curl -s http://127.0.0.1:28080/',
    });
  } catch (e) {
    log('7.port_forward_ERROR', String((e && e.message) || e).slice(0, 160));
  }

  // 6) apk 源切换（disk 模式下同样应生效）
  try {
    const set = await Linux.setApkMirror({ url: 'https://mirrors.tuna.tsinghua.edu.cn/alpine' });
    const r = await Linux.exec({ command: 'cat /etc/apk/repositories', timeoutMs: 20000 });
    log('8.mirror_set', { set, repos: (r.stdout || '').replace(/\n/g, ' | ').slice(0, 200) });
    await Linux.setApkMirror({});
    const r2 = await Linux.exec({ command: 'cat /etc/apk/repositories', timeoutMs: 20000 });
    log('8.mirror_reset', (r2.stdout || '').replace(/\n/g, ' | ').slice(0, 200));
  } catch (e) {
    log('8.mirror_ERROR', String((e && e.message) || e).slice(0, 160));
  }

  // 7) 状态
  try {
    const st = await Linux.getStatus();
    log('9.status', { state: st.state, rootfsMode: st.rootfsMode, persistence: st.persistence });
  } catch (e) {
    log('9.status_ERROR', String((e && e.message) || e).slice(0, 120));
  }

  try {
    handler && handler.remove && (await handler.remove());
  } catch (e) {
    // ignore
  }
  log('DONE', {});
  return { done: true };
}


/** disk 模式下排查 busybox-extras/httpd（VITE_AUTOTEST_ONLY=disk2）。 */
async function runDisk2Probe() {
  const log = (k, v) => {
    const body = typeof v === 'string' ? v : JSON.stringify(v);
    console.log('PLUGIN_DISK2 ' + k + ' ' + String(body).replace(/\s+/g, ' ').slice(0, 460));
  };
  try {
    await Linux.start({ rootfsMode: 'disk', diskSizeMb: 2048, bootTimeoutMs: 300000 });
  } catch (e) {
    log('start_ERROR', String((e && e.message) || e).slice(0, 160));
    return { fatal: true };
  }

  try {
    const r = await Linux.exec({ command: 'df -h / | tail -1; cat /etc/apk/repositories', timeoutMs: 30000 });
    log('0.disk', (r.stdout || '').replace(/\n/g, ' | ').slice(0, 200));
  } catch (e) {
    log('0.disk_ERROR', String((e && e.message) || e).slice(0, 120));
  }

  try {
    const t0 = Date.now();
    const r = await Linux.exec({
      command: 'apk add --no-cache busybox-extras 2>&1 | tail -6',
      timeoutMs: 300000,
    });
    log('1.apk_add_extras', { ms: Date.now() - t0, code: r.code, out: (r.stdout || '').replace(/\n/g, ' | ').slice(0, 300) });
  } catch (e) {
    log('1.apk_add_extras_ERROR', String((e && e.message) || e).slice(0, 160));
  }

  try {
    const r = await Linux.exec({
      command: 'echo "httpd=$(command -v httpd || echo MISSING)"; ls -l /usr/sbin/httpd 2>&1 | head -2',
      timeoutMs: 30000,
    });
    log('2.httpd_path', (r.stdout || '').replace(/\n/g, ' | ').slice(0, 200));
  } catch (e) {
    log('2.httpd_path_ERROR', String((e && e.message) || e).slice(0, 120));
  }

  try {
    const r = await Linux.exec({
      command:
        'pkill httpd 2>/dev/null; mkdir -p /tmp/www; printf "PORT_FWD_OK\\n" > /tmp/www/index.html; '
        + 'httpd -p 28081 -h /tmp/www 2>&1; sleep 1; '
        + 'echo "wget=$(wget -qO- http://127.0.0.1:28081/ 2>&1 || echo FAIL)"; '
        + 'echo "listen=$(netstat -tln 2>/dev/null | grep 28081 || echo NONE)"',
      timeoutMs: 60000,
    });
    log('3.httpd_serve', (r.stdout || '').replace(/\n/g, ' | ').slice(0, 300));
  } catch (e) {
    log('3.httpd_serve_ERROR', String((e && e.message) || e).slice(0, 160));
  }

  try {
    const rule = await Linux.setPortForward({ hostPort: 28080, guestPort: 28081 });
    log('4.rule', { rule, hint: 'PC: adb forward tcp:28080 tcp:28080 && curl -s http://127.0.0.1:28080/' });
  } catch (e) {
    log('4.rule_ERROR', String((e && e.message) || e).slice(0, 120));
  }

  log('DONE', {});
  return { done: true };
}


/** 大段写入的健壮性（VITE_AUTOTEST_ONLY=bulk）：write() 会不会阻塞 ioWorker / 卡住 stop()。 */
async function runBulkProbe() {
  const log = (k, v) => {
    const body = typeof v === 'string' ? v : JSON.stringify(v);
    console.log('PLUGIN_BULK ' + k + ' ' + String(body).replace(/\s+/g, ' ').slice(0, 460));
  };
  const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
  const race = (p, ms, tag) =>
    Promise.race([
      p.then((v) => ({ tag, ok: true, v })).catch((e) => ({ tag, ok: false, err: String((e && e.message) || e).slice(0, 100) })),
      sleep(ms).then(() => ({ tag, timedOut: true })),
    ]);

  try {
    await Linux.start({ bootTimeoutMs: 180000 });
  } catch (e) {
    log('start_ERROR', String((e && e.message) || e));
    return { fatal: true };
  }

  // 让客户机不去读控制台（sleep 期间没有进程读 tty），再把 1MB 灌进控制台：
  // 如果 QEMU chardev 不缓冲，宿主 socket 写会阻塞 -> ioWorker 卡死 -> stop() 也卡。
  try {
    await Linux.exec({ command: 'sleep 120', timeoutMs: 10000 });
  } catch (e) {
    // exec 会等到超时（10s）——这里故意不等它，用 fire-and-forget
  }
  await sleep(500);

  const big = 'x'.repeat(1024 * 1024);   // 1 MiB
  const t0 = Date.now();
  const w = await race(Linux.write({ data: big }), 12000, 'write-1mb');
  log('1.write_1mb', { ...w, ms: Date.now() - t0 });

  await sleep(300);
  const t1 = Date.now();
  const st = await race(Linux.stop(), 15000, 'stop-graceful');
  log('2.stop_after_big_write', { ...st, ms: Date.now() - t1 });

  // 再启动一次，确认还能用
  try {
    const t2 = Date.now();
    await Linux.start({ bootTimeoutMs: 180000 });
    const r = await Linux.exec({ command: 'echo BULK-RECOVER-$((2+3))', timeoutMs: 30000 });
    log('3.recover', { code: r.code, out: (r.stdout || '').trim(), ms: Date.now() - t2 });
  } catch (e) {
    log('3.recover_ERROR', String((e && e.message) || e).slice(0, 160));
  }

  log('DONE', {});
  return { done: true };
}

export default {
  data() {
    return {
      platform: Capacitor.getPlatform(),
      isNative: Capacitor.isNativePlatform(),
      output: '',
      rotationHandle: null,
      fullscreenHandle: null,
      keyboardHandle: null,
      dataChannelInfo: null,
      foregroundStateHandle: null,
      backButtonHandle: null,
      keepaliveExpiredHandle: null,
      backButtonEvents: 0,
      backButtonEnabled: false,
      pythonSession: null,
      pythonCode: 'import sys\n\nprint("hello from", sys.version.split()[0])\nfor i in range(3):\n    print("count", i)\n\n1 + 2',
      // Python 实验台
      pySession: null,
      pyEditor: null,
      pyOutput: '',
      pyStdinText: '',
      pyState: '未启动',
      // Linux 实验台（QEMU + Alpine）
      linState: '未启动',
      linOutput: '',
    /** Linux 实验台的纯文本视图：有状态过滤（consoleOutput 是原始 chunk）。 */
    linFilter: new AnsiStreamFilter(),
      linStdinText: '',
      linCommand: 'uname -a; cat /etc/alpine-release; apk --version',
      linInfo: null,
      linHandles: [],
      linListenersPromise: null,
      linKeyGroups: [
        {
          label: '常用',
          keys: ['ctrl+c', 'ctrl+d', 'ctrl+y', 'ctrl+z', 'ctrl+l', 'enter', 'tab', 'shift+tab', 'backspace', 'escape', 'space'],
        },
        {
          label: '其余 Ctrl',
          keys: ['ctrl+a', 'ctrl+b', 'ctrl+e', 'ctrl+f', 'ctrl+g', 'ctrl+h', 'ctrl+i', 'ctrl+j', 'ctrl+k', 'ctrl+m', 'ctrl+n', 'ctrl+o', 'ctrl+p', 'ctrl+q', 'ctrl+r', 'ctrl+s', 'ctrl+t', 'ctrl+u', 'ctrl+v', 'ctrl+w', 'ctrl+x'],
        },
        {
          label: '方向/编辑',
          keys: ['up', 'down', 'left', 'right', 'home', 'end', 'pageup', 'pagedown', 'insert', 'delete'],
        },
        {
          label: '功能键',
          keys: ['f1', 'f2', 'f3', 'f4', 'f5', 'f6', 'f7', 'f8', 'f9', 'f10', 'f11', 'f12'],
        },
        {
          label: '特殊',
          keys: ['pause', 'break'],
        },
      ],
      linRootfsMode: 'ram',
      linForwardHost: 28080,
      linForwardGuest: 18080,
      pySample: [
        'import sys',
        '',
        'print("Python", sys.version.split()[0], "on", sys.platform)',
        '',
        'name = input("你叫什么？ ")',
        'for i in range(3):',
        '    print(i, "hello,", name)',
        '',
        '1 + 2',
      ].join('\n'),
      urlPreview: '',
      colors: [
        { label: '橙 #FF5722', value: '#FF5722' },
        { label: '绿 #4CAF50', value: '#4CAF50' },
        { label: '蓝 #2196F3', value: '#2196F3' },
        { label: '白 #FFFFFF', value: '#FFFFFF' },
        { label: '黑 #000000', value: '#000000' },
        { label: '透明', value: 'transparent' },
      ],
    };
  },

  beforeDestroy() {
    try {
      if (this.pySession) {
        // 先终止 Python 会话，避免下次进页面还留着上一次的输出/阻塞线程
        void this.pySession.terminate();
        this.pySession.dispose();
      }
    } catch (error) {
      /* ignore */
    }
    try {
      if (this.pyEditor) this.pyEditor.destroy();
    } catch (error) {
      /* ignore */
    }
    this.pySession = null;
    this.pyEditor = null;

    // Linux：只摘掉监听器，VM 继续在后台跑（下次进页面用「状态」看它还活着）
    for (const handle of this.linHandles) {
      try {
        void handle.remove();
      } catch (error) {
        /* ignore */
      }
    }
    this.linHandles = [];
  },

  async mounted() {
    await this.loadDeviceInfo();

    // 调试/自动化入口：CDP 里可以直接驱动 Python 运行时与编辑器
    window.__py = { Python, PythonNative, initEditor, getEditorValue, destroyEditor };
    // 调试/自动化入口：CDP 里直接操作 Linux VM（boot / exec / write / stop）
    window.__linux = { Linux };
    // 调试/自动化入口：CDP 里直接操作本地服务（启停 / 路由 / 自检）
    window.__localServer = { LocalServer, runLocalServerProbe, stopLocalServerProbe };

    // Python 实验台：编辑器先建好（会话懒创建，避免每次进页面都启动解释器）
    try {
      this.pyEnsureEditor();
    } catch (error) {
      this.pyOutput = `[编辑器初始化失败] ${String((error && error.message) || error)}\n`;
    }

    // 运行时探针模式：优先读 assets/autotest-mode.txt
    // （构建期 VITE_AUTOTEST_ONLY 在本地偶发不生效，运行时文件更可靠、也免去重编 web）
    // 构建期变量优先（VITE_AUTOTEST_ONLY=xxx），没设置时才读 assets 里的文件。
    // 反过来会让仓库里带的默认文件覆盖掉环境变量，测什么模式都不生效。
    let probeMode = (import.meta.env.VITE_AUTOTEST_ONLY || '');
    console.log('PLUGIN_MODE_PRE ' + JSON.stringify(probeMode));
    if (probeMode) { /* 环境变量已指定，跳过文件 */ } else try {
      // 带超时：Capacitor 的本地服务器对不存在的路径可能不响应，直接 await 会把
      // 整个 mounted() 挂住（实测连日志都不打）。
      const withTimeout = (p, ms) =>
        Promise.race([p, new Promise((_, rej) => setTimeout(() => rej(new Error('timeout')), ms))]);
      const resp = await withTimeout(fetch('/autotest-mode.txt?t=' + Date.now(), { cache: 'no-store' }), 1200);
      if (resp.ok) {
        const text = (await withTimeout(resp.text(), 800)).trim();
        if (text) probeMode = text;
      }
    } catch (e) {
      console.log('PLUGIN_MODE_FETCH_ERR ' + String((e && e.message) || e));
    }
    console.log('PLUGIN_MODE ' + JSON.stringify(probeMode));

    // Ctrl-D 重开 shell 实验：diag3
    if (probeMode === 'diag3') {
      try {
        const r = await runInterruptDiag3();
        console.log('PLUGIN_DIAG3 done ' + JSON.stringify(r));
      } catch (err) {
        console.log('PLUGIN_DIAG3 fatal ' + String((err && err.message) || err));
      }
      return;
    }

    // 中断恢复原语隔离实验：VITE_AUTOTEST_ONLY=diag2
    if (probeMode === 'diag2') {
      try {
        const r = await runInterruptDiag2();
        console.log('PLUGIN_DIAG2 done ' + JSON.stringify(r));
      } catch (err) {
        console.log('PLUGIN_DIAG2 fatal ' + String((err && err.message) || err));
      }
      return;
    }

    // 大段写入健壮性：VITE_AUTOTEST_ONLY=bulk
    if (probeMode === 'bulk') {
      try {
        const r = await runBulkProbe();
        console.log('PLUGIN_BULK done ' + JSON.stringify(r));
      } catch (err) {
        console.log('PLUGIN_BULK fatal ' + String((err && err.message) || err));
      }
      return;
    }

    // disk 模式端口转发排查：VITE_AUTOTEST_ONLY=disk2
    if (probeMode === 'disk2') {
      try {
        const r = await runDisk2Probe();
        console.log('PLUGIN_DISK2 done ' + JSON.stringify(r));
      } catch (err) {
        console.log('PLUGIN_DISK2 fatal ' + String((err && err.message) || err));
      }
      return;
    }

    // 持久化磁盘模式完整验收：VITE_AUTOTEST_ONLY=disk
    if (probeMode === 'disk') {
      try {
        const r = await runDiskProbe();
        console.log('PLUGIN_DISK done ' + JSON.stringify(r));
      } catch (err) {
        console.log('PLUGIN_DISK fatal ' + String((err && err.message) || err));
      }
      return;
    }

    // ram / disk 模式对照：VITE_AUTOTEST_ONLY=modes
    if (probeMode === 'modes') {
      try {
        const r = await runModesProbe();
        console.log('PLUGIN_MODES done ' + JSON.stringify(r));
      } catch (err) {
        console.log('PLUGIN_MODES fatal ' + String((err && err.message) || err));
      }
      return;
    }

    // apk 源切换验证：VITE_AUTOTEST_ONLY=mirror
    if (probeMode === 'mirror') {
      try {
        const r = await runMirrorProbe();
        console.log('PLUGIN_MIRROR done ' + JSON.stringify(r));
      } catch (err) {
        console.log('PLUGIN_MIRROR fatal ' + String((err && err.message) || err));
      }
      return;
    }

    // apk 源/联网诊断：VITE_AUTOTEST_ONLY=apk
    if (probeMode === 'apk') {
      try {
        const r = await runApkProbe();
        console.log('PLUGIN_APK done ' + JSON.stringify(r));
      } catch (err) {
        console.log('PLUGIN_APK fatal ' + String((err && err.message) || err));
      }
      return;
    }

    // 三个问题端到端验证：VITE_AUTOTEST_ONLY=verify
    if (probeMode === 'verify') {
      try {
        const r = await runVerifyProbe();
        console.log('PLUGIN_VERIFY done ' + JSON.stringify(r));
      } catch (err) {
        console.log('PLUGIN_VERIFY fatal ' + String((err && err.message) || err));
      }
      return;
    }

    // 两条路径延迟对比：VITE_AUTOTEST_ONLY=lat
    if (probeMode === 'lat') {
      try {
        const r = await runLatencyProbe();
        console.log('PLUGIN_LAT done ' + JSON.stringify(r));
      } catch (err) {
        console.log('PLUGIN_LAT fatal ' + String((err && err.message) || err));
      }
      return;
    }

    // exec 延迟归因：VITE_AUTOTEST_ONLY=perf
    if (probeMode === 'perf') {
      try {
        const r = await runPerfProbe();
        console.log('PLUGIN_PERF done ' + JSON.stringify(r));
      } catch (err) {
        console.log('PLUGIN_PERF fatal ' + String((err && err.message) || err));
      }
      return;
    }

    // 模拟器降级路径检查：VITE_AUTOTEST_ONLY=emu
    if (probeMode === 'emu') {
      try {
        const r = await runEmuProbe();
        console.log('PLUGIN_EMU done ' + JSON.stringify(r));
      } catch (err) {
        console.log('PLUGIN_EMU fatal ' + String((err && err.message) || err));
      }
      return;
    }

    // exec 压力测试：VITE_AUTOTEST_ONLY=stress
    if (probeMode === 'stress') {
      try {
        const r = await runStressProbe();
        console.log('PLUGIN_STRESS done ' + JSON.stringify(r));
      } catch (err) {
        console.log('PLUGIN_STRESS fatal ' + String((err && err.message) || err));
      }
      return;
    }

    // 中断诊断探针：VITE_AUTOTEST_ONLY=diag
    if (probeMode === 'diag') {
      try {
        const r = await runInterruptDiag();
        console.log('PLUGIN_DIAG done ' + JSON.stringify(r));
      } catch (err) {
        console.log('PLUGIN_DIAG fatal ' + String((err && err.message) || err));
      }
      return;
    }

    // xterm 单插件探针：VITE_AUTOTEST_ONLY=xterm（无需 Linux 客户机，三端都能跑）
    if (probeMode === 'xterm') {
      const xterm = await runXtermProbe();
      const result = { ok: xterm.ok === true, platform: Capacitor.getPlatform(), only: 'xterm', xterm };
      window.__pluginTestResult = result;
      console.log('PLUGIN_AUTOTEST_RESULT ' + JSON.stringify(result));
      return;
    }

    // capacitor-local-server 探针：VITE_AUTOTEST_ONLY=localserver
    //
    // 探针只做桥能证明的检查；HTTP 行为由宿主脚本（scripts/e2e-http.mjs）在
    // 服务保持运行时验证（Android 走 adb forward，iOS 模拟器共享 loopback）。
    if (probeMode === 'localserver') {
      const probe = await runLocalServerProbe();
      const result = {
        ok: probe.ok === true,
        platform: Capacitor.getPlatform(),
        only: 'localserver',
        failed: probe.failed || [],
        fatal: probe.fatal || null,
        staticBase: probe.staticBase,
        apiBase: probe.apiBase,
        checks: probe.checks,
      };
      window.__localServerProbe = probe;
      window.__pluginTestResult = result;
      console.log('PLUGIN_AUTOTEST_RESULT ' + JSON.stringify(result).slice(0, 3800));
      return;
    }

    // 综合验收探针：VITE_AUTOTEST_ONLY=final
    if (probeMode === 'final') {
      try {
        const r = await runFinalProbe();
        console.log('PLUGIN_FINAL done ' + JSON.stringify(r));
      } catch (err) {
        console.log('PLUGIN_FINAL fatal ' + String((err && err.message) || err));
      }
      return;
    }

    // CI 提速：VITE_AUTOTEST_ONLY=linux 时只跑 Linux 探针，跳过其它插件的用例
    if (probeMode === 'linux') {
      const onlyResults = { ok: true, platform: Capacitor.getPlatform(), only: 'linux' };
      // 先跑 capacitor-local-server 探针：它会把两个 HTTP 服务留在 18090/18091 上，
      // CI 的宿主步骤随后用 curl / node 脚本直连验证真实 HTTP 行为。
      // 这里只放少量字段：iOS 模拟器会把过长的 PLUGIN_AUTOTEST_RESULT 截断，
      // 详细结果看独立的 PLUGIN_LOCALSERVER 行。
      try {
        const localServer = await runLocalServerProbe();
        onlyResults.localServer = {
          ok: localServer.ok === true,
          failed: localServer.failed || [],
          staticBase: localServer.staticBase,
          apiBase: localServer.apiBase,
        };
        if (localServer.ok !== true) {
          onlyResults.ok = false;
        }
      } catch (err) {
        onlyResults.ok = false;
        onlyResults.localServer = { ok: false, fatal: String((err && err.message) || err).slice(0, 160) };
      }
      try {
        const probe = await runLinuxOnlyProbe();
        onlyResults.linuxIos = probe;
        if (probe && probe.ok === false) {
          onlyResults.ok = false;
          onlyResults.failedChecks = probe.checks || null;
        }
      } catch (err) {
        onlyResults.ok = false;
        onlyResults.linuxIos = { fatal: String((err && err.message) || err) };
      }
      window.__pluginTestResult = onlyResults;
      console.log('PLUGIN_AUTOTEST_RESULT ' + JSON.stringify(onlyResults));
      return;
    }

    if (this.$route.query.autotest) {
      await this.runAutotest();
    }
  },

  methods: {
    print(label, data) {
      this.output = `${label}\n${JSON.stringify(data, null, 2)}`;
    },

    error(label, err) {
      this.print(`${label} 失败`, { message: String((err && err.message) || err) });
    },

    // ---------- Linux VM（QEMU + 离线 Alpine rootfs）----------

    async linEnsureListeners() {
      if (this.linHandles.length) return;
      // 用 in-flight Promise 防重入：快速双击启动时只注册一套监听器。
      if (this.linListenersPromise) return this.linListenersPromise;
      this.linListenersPromise = (async () => {
        const handles = [];
        try {
          handles.push(
            await Linux.addListener('consoleOutput', (ev) => {
              // 这个 <pre> 是纯文本视图：用有状态过滤器跨 chunk 剥掉 CSI/OSC/CR。
              this.linAppend(this.linFilter.feed(ev.data));
            }),
          );
          handles.push(
            await Linux.addListener('vmState', (ev) => {
              this.linState = ev.detail ? `${ev.state} (${ev.detail})` : ev.state;
            }),
          );
          handles.push(
            await Linux.addListener('vmExited', (ev) => {
              this.linAppend(
                `\n[VM 退出] code=${ev.code} uptime=${ev.uptimeMs}ms requested=${ev.requested} reason=${ev.reason}\n`,
              );
            }),
          );
          handles.push(
            await Linux.addListener('engineLog', (ev) => {
              this.linAppend(`[qemu] ${ev.line}\n`);
            }),
          );
          this.linHandles = handles;
        } catch (error) {
          // 注册失败时把已经注册的摘掉，避免留下半套监听器
          for (const h of handles) {
            try { void h.remove(); } catch (e) { /* ignore */ }
          }
          throw error;
        }
      })().finally(() => {
        this.linListenersPromise = null;
      });
      return this.linListenersPromise;
    },

    /** 所有 Linux 输出都走这里，保证统一的滚动缓冲上限。 */
    linAppend(text) {
      this.linOutput += text;
      this.linTrimOutput();
    },

    linTrimOutput() {
      // 控制台会一直涨：超过 60KB 就只留最后 50KB（终端语义本来也是滚动缓冲）
      if (this.linOutput.length > 60000) this.linOutput = this.linOutput.slice(-50000);
    },

    async linShowInfo() {
      try {
        this.linInfo = await Linux.getInfo();
        this.print('Linux 运行时信息', this.linInfo);
      } catch (error) {
        this.error('Linux.getInfo', error);
      }
    },

    async linShowStatus() {
      try {
        const [status, caps] = await Promise.all([Linux.getStatus(), Linux.getCapabilities()]);
        this.linState = status.running ? `${status.state} (running)` : status.state;
        this.print('Linux 状态', { status, caps });
      } catch (error) {
        this.error('Linux.getStatus', error);
      }
    },

    async linStart() {
      try {
        await this.linEnsureListeners();
        const caps = await Linux.getCapabilities();
        if (!caps.supported) {
          this.linAppend(`\n[不支持] ${(caps.reasons || []).join('; ')}\n`);
          return;
        }
        this.linState = '启动中…';
        this.linFilter.reset();
        this.linAppend(
          '\n[启动 VM] 首次启动会先把 kernel/rootfs 解压到 App 私有目录（约 15MB），' +
          '然后 QEMU 用 TCG 引导 Alpine，真机约 10–20 秒…\n',
        );
        const status = await Linux.start({
          memoryMb: 1024,
          cpus: 2,
          rootfsMode: this.linRootfsMode,
          diskSizeMb: 2048,
        });
        this.linState = status.state;
        this.linAppend('[VM 就绪] 可以直接敲命令（at bottom）或点「执行」\n');
      } catch (error) {
        this.linState = '失败';
        this.linAppend(`\n[启动失败] ${String((error && error.message) || error)}\n`);
      }
    },

    async linStop() {
      try {
        const status = await Linux.stop({ force: false });
        this.linState = status.state;
        this.linFilter.reset();
        this.linAppend('\n[已停止]\n');
      } catch (error) {
        this.linAppend(`\n[停止失败] ${String((error && error.message) || error)}\n`);
      }
    },

    async linRestart() {
      try {
        await this.linEnsureListeners();
        this.linState = '重启中…';
        this.linFilter.reset();
        const status = await Linux.restart({
          memoryMb: 1024,
          cpus: 2,
          rootfsMode: this.linRootfsMode,
          diskSizeMb: 2048,
        });
        this.linState = status.state;
        this.linAppend('\n[VM 已重启]\n');
      } catch (error) {
        this.linAppend(`\n[重启失败] ${String((error && error.message) || error)}\n`);
      }
    },

    async linSendStdin() {
      const text = this.linStdinText;
      if (!text) return;
      this.linStdinText = '';
      try {
        await Linux.write({ data: `${text}\n` });
      } catch (error) {
        this.linAppend(`\n[stdin 失败] ${String((error && error.message) || error)}\n`);
      }
    },

    async linShareDir() {
      try {
        const share = await Linux.getShareDir();
        this.linInfo = share;
        this.print('Linux 共享目录', share);
        this.linAppend(`\n[共享目录] 宿主 ${share.hostPath}  <->  客户机 ${share.guestPath}\n`);
      } catch (error) {
        this.error('Linux.getShareDir', error);
      }
    },

    async linSetPortForward() {
      const host = Number(this.linForwardHost);
      const guest = Number(this.linForwardGuest);
      try {
        const rule = await Linux.setPortForward({ hostPort: host, guestPort: guest });
        this.linAppend(`\n[端口转发] ${JSON.stringify(rule)}\n`);
        await this.linListPortForwards();
      } catch (error) {
        this.linAppend(`\n[端口转发失败] ${String((error && error.message) || error)}\n`);
      }
    },

    async linSetPortForwardEnabled(enabled) {
      const host = Number(this.linForwardHost);
      try {
        const rule = await Linux.setPortForwardEnabled({ hostPort: host, enabled });
        this.linAppend(`\n[端口转发 ${enabled ? '开启' : '关闭'}] ${JSON.stringify(rule)}\n`);
      } catch (error) {
        this.linAppend(`\n[端口转发开关失败] ${String((error && error.message) || error)}\n`);
      }
    },

    async linListPortForwards() {
      try {
        const list = await Linux.listPortForwards();
        this.linAppend(`\n[端口转发列表] ${JSON.stringify(list.forwards)}\n`);
      } catch (error) {
        this.linAppend(`\n[端口转发列表失败] ${String((error && error.message) || error)}\n`);
      }
    },

    async linRemovePortForward() {
      const host = Number(this.linForwardHost);
      try {
        await Linux.removePortForward({ hostPort: host });
        this.linAppend(`\n[端口转发] 已删除 hostPort=${host}\n`);
        await this.linListPortForwards();
      } catch (error) {
        this.linAppend(`\n[删除端口转发失败] ${String((error && error.message) || error)}\n`);
      }
    },

    async linTestPortForward() {
      const host = Number(this.linForwardHost);
      const guest = Number(this.linForwardGuest);
      if (!Number.isInteger(host) || host < 1 || host > 65535 ||
          !Number.isInteger(guest) || guest < 1 || guest > 65535) {
        this.linAppend('\n[端口转发测试] hostPort/guestPort 必须是 1..65535\n');
        return;
      }
      if (host === guest) {
        this.linAppend('\n[端口转发测试] hostPort 不能等于 guestPort\n');
        return;
      }
      try {
        const status = await Linux.getStatus();
        if (!status.running) {
          this.linAppend('\n[端口转发测试] 请先启动 VM\n');
          return;
        }
        // 客户机里的最小 HTTP 服务：每接受一次连接就回一次 200，然后继续监听。
        // 用 CORS 头让 WebView 的 fetch 能读到响应；用 nc 而不是 httpd，因为
        // 精简 rootfs 的 busybox 没有 httpd applet。
        // Content-Length 必须和 body 完全一致；加 Connection: close 并让 nc 在
        // 1s 空闲后退出，否则 Safari 会按 HTTP/1.1 keep-alive 一直转圈。
        const command =
          `(while true; do printf 'HTTP/1.1 200 OK\\r\\n` +
          `Content-Type: text/plain; charset=utf-8\\r\\n` +
          `Access-Control-Allow-Origin: *\\r\\nConnection: close\\r\\n` +
          `Content-Length: 11\\r\\n\\r\\nPORT-FWD-OK' ` +
          `| nc -l -p ${guest} -w 1; done) >/dev/null 2>&1 & echo PORT_FORWARD_SERVER_STARTED`;
        const server = await Linux.exec({ command, timeoutMs: 30000 });
        this.linAppend(`\n[端口转发测试] 客户机服务：${server.stdout.trim()}\n`);
        const rule = await Linux.setPortForward({ hostPort: host, guestPort: guest });
        this.linAppend(`[端口转发测试] 规则：${JSON.stringify(rule)}\n`);
        await new Promise((resolve) => setTimeout(resolve, 800));
        try {
          const response = await fetch(`http://127.0.0.1:${host}/`, { cache: 'no-store' });
          const text = await response.text();
          this.linAppend(`[端口转发测试] 宿主访问成功：HTTP ${response.status} ${text}\n`);
        } catch (error) {
          this.linAppend(
            `[端口转发测试] WebView fetch 失败（可能被 ATS/CORS 拦）：` +
            `${String((error && error.message) || error)}\n` +
            `  请在宿主浏览器/终端访问 http://127.0.0.1:${host}/\n`,
          );
        }
      } catch (error) {
        this.linAppend(`\n[端口转发测试失败] ${String((error && error.message) || error)}\n`);
      }
    },

    async linSendKey(key) {
      try {
        await Linux.sendKey({ key });
      } catch (error) {
        this.linAppend(`\n[sendKey ${key} 失败] ${String((error && error.message) || error)}\n`);
      }
    },

    async linExec() {
      const command = this.linCommand;
      if (!command) return;
      try {
        await this.linEnsureListeners();
        const result = await Linux.exec({ command, timeoutMs: 180000 });
        let summary = `\n[exec code=${result.code} ${result.durationMs}ms${result.timedOut ? ' TIMEOUT' : ''}]`;
        if (result.stdout) summary += `\n${ansiStrip(result.stdout)}`;
        if (result.stderr) summary += `\n[exec stderr]\n${ansiStrip(result.stderr)}`;
        this.linAppend(`${summary}\n`);
      } catch (error) {
        this.linAppend(`\n[exec 失败] ${String((error && error.message) || error)}\n`);
      }
    },

    linClearOutput() {
      this.linOutput = '';
      this.linFilter.reset();
    },

    // ---------- Python 实验台：编辑器 + 流式 stdout/stderr + 阻塞 stdin ----------

    pyEnsureEditor() {
      if (this.pyEditor) return this.pyEditor;
      this.pyEditor = initEditor('#python-editor', {
        value: this.pySample,
        height: '220px',
        theme: 'light',
        onRun: () => this.pyRun(),
      });
      return this.pyEditor;
    },

    /** 懒创建会话；句柄自带流式输出与 stdin。 */
    async pyEnsureSession() {
      if (this.pySession) return this.pySession;
      this.pyState = '启动中…';
      const session = await Python.createSession({ name: 'playground' });
      session.onStdout((text) => {
        this.pyOutput += text;
      });
      session.onStderr((text) => {
        this.pyOutput += `[stderr] ${text}`;
      });
      session.onState((event) => {
        this.pyState = event.state;
      });
      this.pySession = session;
      this.pyState = session.state;
      return session;
    },

    pyClear() {
      this.pyOutput = '';
    },

    async pyRun() {
      try {
        const session = await this.pyEnsureSession();
        const code = this.pyEnsureEditor().getValue();
        this.pyOutput += `\n>>> 运行（${session.state}）\n`;
        try {
          const result = await session.exec(code);
          if (result.result !== null) this.pyOutput += `\n[结果] ${result.result}\n`;
        } catch (error) {
          this.pyOutput += `\n[异常] ${error.message}\n`;
        }
      } catch (error) {
        this.pyOutput += `\n[启动失败] ${String((error && error.message) || error)}\n`;
      }
    },

    async pySendStdin() {
      if (!this.pyStdinText && this.pyStdinText !== '0') return;
      const text = this.pyStdinText;
      this.pyStdinText = '';
      try {
        const session = await this.pyEnsureSession();
        this.pyOutput += `${text}\n`; // 回显，像终端一样
        await session.writeStdin(text);
      } catch (error) {
        this.pyOutput += `\n[stdin 失败] ${String((error && error.message) || error)}\n`;
      }
    },

    /** iOS/Android 原生 CPython 没有 socket：通过 Python<->原生桥调 URLSession/HttpURLConnection。 */
    async pyNativeHttp() {
      const code = [
        'import json',
        'import capython.native as native',
        'r = native.call("http.request", {"url": "https://example.com", "method": "GET"}, timeout=30)',
        'print("PYHTTP:" + json.dumps({"status": r.get("status"), "url": r.get("url")}))',
      ].join('\n');
      this.pyEnsureEditor().setValue(code);
      await this.pyRun();
    },

    async pyStop() {
      try {
        if (this.pySession) {
          await this.pySession.terminate();
          this.pySession = null;
        }
        this.pyState = '已停止';
      } catch (error) {
        this.pyOutput += `\n[停止失败] ${String((error && error.message) || error)}\n`;
      }
    },

    async pyRestart() {
      try {
        if (this.pySession) {
          const session = await this.pySession.restart();
          session.onStdout((text) => {
            this.pyOutput += text;
          });
          session.onStderr((text) => {
            this.pyOutput += `[stderr] ${text}`;
          });
          session.onState((event) => {
            this.pyState = event.state;
          });
          this.pySession = session;
        } else {
          await this.pyEnsureSession();
        }
        this.pyOutput += '\n[会话已重启]\n';
      } catch (error) {
        this.pyOutput += `\n[重启失败] ${String((error && error.message) || error)}\n`;
      }
    },
    // ---------- Python（CPython/WASM） ----------

    async pythonInit() {
      try {
        const info = await Python.initialize();
        this.print('Python 运行时', info);
      } catch (err) {
        this.error('Python 初始化', err);
      }
    },

    async pythonRun() {
      try {
        if (!Python.info) await Python.initialize();
        if (!this.pythonSession) {
          this.pythonSession = await Python.createSession({ name: 'demo' });
        }
        const out = await Python.exec(this.pythonSession.sessionId, this.pythonCode);
        this.print('Python 执行结果', out);
      } catch (err) {
        this.error('Python 执行', err);
      }
    },

    async pythonSessions() {
      try {
        const info = await Python.getInfo();
        this.print('Python 会话', { native: info, sessions: await Python.listSessions() });
      } catch (err) {
        this.error('Python 会话列表', err);
      }
    },

    async pythonEditorTest() {
      try {
        const handle = initEditor('#python-editor-autotest', { value: this.pythonCode, theme: 'light', height: '180px' });
        const value = handle.getValue();
        handle.insert('\n# inserted by test');
        const after = getEditorValue('#python-editor-autotest');
        destroyEditor('#python-editor-autotest');
        this.print('编辑器自检', { length: value.length, inserted: after.includes('inserted by test'), destroyed: true });
      } catch (err) {
        this.error('编辑器自检', err);
      }
    },

    /**
     * 自动化验证：CI（iOS 模拟器 / Android）里跑，把结果同时写到页面和 console。
     * console 那一行会被 Capacitor 转发到原生日志，CI 直接 grep。
     */
    async runAutotest() {
      const results = { platform: this.platform };
      window.__autotestStage = 'start';
      window.__autotestResults = results;

      // 清掉上一次运行/手工操作留下的状态，保证测试可复现（不影响断言，只是为了干净起点）
      try {
        await Python.terminateAll();
      } catch (error) {
        /* ignore */
      }
      try {
        await BackgroundKeepalive.stop();
      } catch (error) {
        /* ignore */
      }
      try {
        await SecureStorage.clear();
      } catch (error) {
        /* ignore */
      }
      try {
        results.echo = await NativeBasics.echo({ value: 'autotest' });
        await NativeBasics.showToast({ text: 'autotest toast', duration: 'short' });
        results.toast = 'ok';
        results.deviceInfo = await NativeBasics.getDeviceInfo();

        results.statusBar = {
          set: await NativeStatusBar.setBackgroundColor({ color: '#FF5722' }),
          info: null,
        };
        await NativeStatusBar.setStyle({ style: 'dark' });
        results.statusBar.info = await NativeStatusBar.getInfo();

        const info = results.statusBar.info;
        results.ok = info.color === '#FFFF5722' && info.style === 'dark' && info.height > 0;
        if (!results.ok) {
          results.reason = `unexpected status bar info: ${JSON.stringify(info)}`;
        }

        // SetForceDark：注入 data-theme + 关掉 forceDark
        await SetForceDark.setTheme({ theme: 'dark' });
        await new Promise((resolve) => setTimeout(resolve, 300));
        results.setForceDark = {
          info: await SetForceDark.getInfo(),
          dataTheme: document.documentElement.getAttribute('data-theme'),
        };
        if (results.setForceDark.dataTheme !== 'dark') {
          results.ok = false;
          results.reason = `setForceDark injection failed: ${JSON.stringify(results.setForceDark)}`;
        }

        // SystemInfo：13 个独立 API 的结构与数值自洽性检查（物理 px = css × density）
        try {
          const [screen, viewport, safeArea, statusBar, navigationBar, cutout, system, webView, memory, storage, battery, network, app] = await Promise.all([
            SystemInfo.getScreenInfo(),
            SystemInfo.getViewport(),
            SystemInfo.getSafeAreaInsets(),
            SystemInfo.getStatusBarInfo(),
            SystemInfo.getNavigationBarInfo(),
            SystemInfo.getCutoutInfo(),
            SystemInfo.getSystemInfo(),
            SystemInfo.getWebViewInfo(),
            SystemInfo.getMemoryInfo(),
            SystemInfo.getStorageInfo(),
            SystemInfo.getBatteryInfo(),
            SystemInfo.getNetworkInfo(),
            SystemInfo.getAppInfo(),
          ]);
          results.systemInfo = {
            screen, viewport, safeArea, statusBar, navigationBar, cutout,
            system, webView, memory, storage, battery, network, app,
          };
          const checks = [
            ['screen', !!screen && screen.px.width > 0 && screen.density > 0 && Math.abs(screen.css.width * screen.density - screen.px.width) < 1],
            ['viewport', !!viewport && viewport.css.width > 0 && viewport.css.width <= screen.css.width + 1],
            ['safeArea', !!safeArea && typeof safeArea.css.top === 'number' && typeof safeArea.px.top === 'number'],
            ['statusBar', !!statusBar && typeof statusBar.px.height === 'number' && typeof statusBar.css.height === 'number'],
            ['navigationBar', !!navigationBar && typeof navigationBar.px.height === 'number' && typeof navigationBar.css.height === 'number'],
            ['cutout', typeof cutout.exists === 'boolean'],
            ['system', !!system && system.platform === this.platform && system.osVersion.length > 0],
            ['webView', !!webView && typeof webView.userAgent === 'string'],
            ['memory', typeof memory.totalBytes === 'number'],
            ['storage', typeof storage.totalBytes === 'number'],
            ['battery', typeof battery.level === 'number'],
            ['network', ['wifi', 'cellular', 'ethernet', 'vpn', 'none', 'unknown'].includes(network.type)],
            ['app', typeof app.version === 'string'],
          ];
          const failed = checks.filter(([, ok]) => !ok).map(([name]) => name);
          if (failed.length) {
            results.ok = false;
            // 数据本体已在 results.systemInfo 里，reason 只放失败项，避免日志超长被截断
            results.reason = `system-info check failed: ${failed.join(', ')}`;
          }
        } catch (err) {
          results.ok = false;
          results.systemInfoError = String((err && err.message) || err);
        }

        // Rotation：读取状态 + 监听/解除监听冒烟
        try {
          const rot = await Rotation.getRotation();
          const handle = await Rotation.addListener('rotationChanged', () => {});
          const hasHandle = !!handle && typeof handle.remove === 'function';
          await handle.remove();
          results.rotation = { state: rot, hasHandle, removed: true };
          const rotOk = !!rot
            && ['portrait', 'landscape', 'unknown'].includes(rot.orientation)
            && [0, 90, 180, 270].includes(rot.rotationDegrees)
            && typeof rot.isPortrait === 'boolean'
            && typeof rot.isLandscape === 'boolean'
            && hasHandle;
          if (!rotOk) {
            results.ok = false;
            results.reason = `rotation check failed: ${JSON.stringify(rot)}`;
          }

          // 方向锁定：锁横屏 → 读状态/当前方向 → 解锁（无论成败都要解锁）
          const lockOn = await Rotation.lock({ orientation: 'landscape' });
          await new Promise((resolve) => setTimeout(resolve, 700));
          const lockState = await Rotation.getLock();
          const rotAfterLock = await Rotation.getRotation();
          const unlockState = await Rotation.unlock();
          await new Promise((resolve) => setTimeout(resolve, 500));
          results.rotationLock = { lockOn, lockState, rotAfterLock, unlockState };
          const lockOk = !!lockOn && lockOn.locked === true && lockOn.orientation === 'landscape'
            && !!lockState && lockState.locked === true && lockState.orientation === 'landscape'
            && !!unlockState && unlockState.locked === false && unlockState.orientation === 'auto';
          if (!lockOk) {
            results.ok = false;
            results.reason = `rotation lock check failed: ${JSON.stringify(results.rotationLock)}`;
          }
        } catch (err) {
          results.ok = false;
          results.rotationError = String((err && err.message) || err);
          try {
            await Rotation.unlock();
          } catch (ignored) {
            // 尽力恢复自动旋转
          }
        }

        // KeyboardAvoiding：状态结构 + 开关 + 监听/解除（不依赖真实键盘）
        try {
          const kbInitial = await KeyboardAvoiding.getState();
          const kbOn = await KeyboardAvoiding.enable();
          const kbState = await KeyboardAvoiding.getState();
          const kbHandle = await KeyboardAvoiding.addListener('keyboardChanged', () => {});
          const kbHasHandle = !!kbHandle && typeof kbHandle.remove === 'function';
          await kbHandle.remove();
          const kbOff = await KeyboardAvoiding.disable();
          results.keyboardAvoiding = { initial: kbInitial, on: kbOn, state: kbState, off: kbOff, hasHandle: kbHasHandle };
          const kbOk = !!kbInitial
            && typeof kbInitial.visible === 'boolean'
            && typeof kbInitial.height === 'number'
            && typeof kbInitial.viewportHeight === 'number'
            && kbInitial.viewportHeight > 0
            && !!kbOn && kbOn.autoAvoid === true
            && !!kbState && kbState.autoAvoid === true
            && !!kbOff && kbOff.autoAvoid === false
            && kbHasHandle;
          if (!kbOk) {
            results.ok = false;
            results.reason = `keyboard-avoiding check failed: ${JSON.stringify(results.keyboardAvoiding)}`;
          }
        } catch (err) {
          results.ok = false;
          results.keyboardAvoidingError = String((err && err.message) || err);
        }

        // DataChannel：HTTP / WebSocket 独立 + OTP 全链路 + 安全断言
        try {
          // 所有请求带超时，避免某个请求挂起导致整个自检卡死（CI 会因此看不到结果）
          const fetchT = async (url, options = {}, timeoutMs = 8000) => {
            const controller = new AbortController();
            const timer = setTimeout(() => controller.abort(), timeoutMs);
            try {
              return await fetch(url, { ...options, signal: controller.signal });
            } finally {
              clearTimeout(timer);
            }
          };
          const http = await DataChannel.startHttp();
          const health = await (await fetchT(`${http.baseUrl}/health`)).json();

          // 1MB 上传（写：一次性 OTP）
          const payload = new Uint8Array(1024 * 1024);
          for (let i = 0; i < payload.length; i += 4096) {
            payload[i] = i & 0xff;
          }
          const writeOtp = await DataChannel.createHttpOtp({ scope: 'write', path: 'selftest/test.bin' });
          const uploadRes = await fetchT(`${http.baseUrl}/upload?path=selftest/test.bin`, {
            method: 'PUT',
            headers: { Authorization: `OTP ${writeOtp.otp}` },
            body: payload,
          });
          const upload = await uploadRes.json();
          // 重放同一个写 OTP → 404（一次性）
          const replayWriteRes = await fetchT(`${http.baseUrl}/upload?path=selftest/test.bin`, {
            method: 'PUT',
            headers: { Authorization: `OTP ${writeOtp.otp}` },
            body: new Uint8Array([1, 2, 3]),
          });

          // 下载并校验（读：一次性 OTP）
          const readOtp = await DataChannel.createHttpOtp({ scope: 'read', path: 'selftest/test.bin' });
          const downloadRes = await fetchT(`${http.baseUrl}/download?path=selftest/test.bin&otp=${readOtp.otp}`);
          const downloaded = await downloadRes.arrayBuffer();
          const downloadedBytes = new Uint8Array(downloaded);
          const same =
            downloadedBytes.byteLength === payload.byteLength &&
            downloadedBytes[0] === payload[0] &&
            downloadedBytes[4096] === payload[4096] &&
            downloadedBytes[downloadedBytes.length - 1] === payload[payload.length - 1];
          // 重放同一个读 OTP → 404
          const replayReadRes = await fetchT(`${http.baseUrl}/download?path=selftest/test.bin&otp=${readOtp.otp}`);

          // OTP 绑定路径：绑 A 请求 B → 404
          const pathOtp = await DataChannel.createHttpOtp({ scope: 'read', path: 'selftest/other.bin' });
          const wrongPathRes = await fetchT(`${http.baseUrl}/download?path=selftest/test.bin&otp=${pathOtp.otp}`);

          // scope：read OTP 不能写 → 404
          const readForWriteOtp = await DataChannel.createHttpOtp({ scope: 'read', path: 'selftest/test.bin' });
          const writeWithReadRes = await fetchT(`${http.baseUrl}/upload?path=selftest/test.bin`, {
            method: 'PUT',
            headers: { Authorization: `OTP ${readForWriteOtp.otp}` },
            body: new Uint8Array([9]),
          });

          // 写 + reusable → 必须被拒绝
          let reusableWriteRejected = false;
          try {
            await DataChannel.createHttpOtp({ scope: 'write', path: 'selftest/test.bin', reusable: true });
          } catch (err) {
            reusableWriteRejected = true;
          }

          // 创建"路径穿越"OTP → 必须被拒绝
          let traversalRejected = false;
          try {
            await DataChannel.createHttpOtp({ scope: 'read', path: '../escape.txt' });
          } catch (err) {
            traversalRejected = true;
          }

          // 媒体 reusable OTP：两次读都成功，revoke 后失败
          const mediaOtp = await DataChannel.createHttpOtp({ scope: 'read', path: 'selftest/test.bin', reusable: true });
          const mediaFirst = await fetchT(`${http.baseUrl}/download?path=selftest/test.bin&otp=${mediaOtp.otp}`);
          const mediaSecond = await fetchT(`${http.baseUrl}/download?path=selftest/test.bin&otp=${mediaOtp.otp}`);
          await DataChannel.revokeOtp({ otp: mediaOtp.otp });
          const mediaAfterRevoke = await fetchT(`${http.baseUrl}/download?path=selftest/test.bin&otp=${mediaOtp.otp}`);

          // 安全：无 OTP / 未知路由 / 已移除路由 / 预检
          const noOtpRes = await fetchT(`${http.baseUrl}/download?path=selftest/test.bin`);
          const unknownRes = await fetchT(`${http.baseUrl}/nope?otp=nope`);
          const removedInfoRes = await fetchT(`${http.baseUrl}/info?path=selftest/test.bin&otp=nope`);
          const removedListRes = await fetchT(`${http.baseUrl}/list?path=selftest&otp=nope`);
          const removedFileRes = await fetchT(`${http.baseUrl}/file?path=selftest&otp=nope`);
          const preflightRes = await fetchT(`${http.baseUrl}/upload?path=selftest/test.bin`, {
            method: 'OPTIONS',
            headers: { 'Access-Control-Request-Method': 'PUT' },
          });

          // ---- 断点续传协议：offset / status / finalize / sha256 ----
          // 路径带随机后缀：保证测试幂等（上一轮留下的最终文件不会影响本轮断言）
          const rsTag = Math.random().toString(36).slice(2, 8);
          const rsPath = `selftest/resumable-${rsTag}.bin`;
          const rsChunk = 100 * 1024;
          const rsTotal = rsChunk * 3;
          const rs1 = new Uint8Array(rsChunk).fill(7);
          const rs2 = new Uint8Array(rsChunk).fill(8);
          const rs3 = new Uint8Array(rsChunk).fill(9);
          const putChunk = async (offset, body) => {
            const otp = await DataChannel.createHttpOtp({ scope: 'write', path: rsPath });
            return fetchT(`${http.baseUrl}/upload?path=${rsPath}&offset=${offset}&total=${rsTotal}`, {
              method: 'PUT',
              headers: { Authorization: `OTP ${otp.otp}` },
              body,
            });
          };
          const rsC1 = await putChunk(0, rs1);
          const rsC2 = await putChunk(rsChunk, rs2);
          // offset 不匹配 → 409 + 实际 size
          const rsBadOffset = await putChunk(12345, rs3);
          const rsBadOffsetJson = await rsBadOffset.json();
          // status → partSize
          const rsStatusOtp = await DataChannel.createHttpOtp({ scope: 'write', path: rsPath });
          const rsStatus = await (
            await fetchT(`${http.baseUrl}/upload?path=${rsPath}&status=1&otp=${rsStatusOtp.otp}`)
          ).json();
          // finalize 总长不对 → 409，且最终文件不存在
          const rsFinBadOtp = await DataChannel.createHttpOtp({ scope: 'write', path: rsPath });
          const rsFinBad = await fetchT(`${http.baseUrl}/upload?path=${rsPath}&finalize=1&total=999999`, {
            method: 'POST',
            headers: { Authorization: `OTP ${rsFinBadOtp.otp}` },
          });
          const rsFinBadJson = await rsFinBad.json();
          const rsBeforeFinalOtp = await DataChannel.createHttpOtp({ scope: 'read', path: rsPath });
          const rsBeforeFinal = await fetchT(`${http.baseUrl}/download?path=${rsPath}&otp=${rsBeforeFinalOtp.otp}`);
          // 补齐第三块 → 正确 finalize（带 sha256）
          const rsC3 = await putChunk(rsChunk * 2, rs3);
          const rsFull = new Uint8Array(rsTotal);
          rsFull.set(rs1, 0);
          rsFull.set(rs2, rsChunk);
          rsFull.set(rs3, rsChunk * 2);
          const rsDigest = await crypto.subtle.digest('SHA-256', rsFull);
          const rsSha = Array.from(new Uint8Array(rsDigest))
            .map((b) => b.toString(16).padStart(2, '0'))
            .join('');
          const rsFinOtp = await DataChannel.createHttpOtp({ scope: 'write', path: rsPath });
          const rsFin = await fetchT(
            `${http.baseUrl}/upload?path=${rsPath}&finalize=1&total=${rsTotal}&sha256=${rsSha}`,
            { method: 'POST', headers: { Authorization: `OTP ${rsFinOtp.otp}` } },
          );
          const rsFinJson = await rsFin.json();
          // 内容校验：8 + 8 + 9 三段
          const rsVerifyOtp = await DataChannel.createHttpOtp({ scope: 'read', path: rsPath });
          const rsVerify = new Uint8Array(
            await (await fetchT(`${http.baseUrl}/download?path=${rsPath}&otp=${rsVerifyOtp.otp}`)).arrayBuffer(),
          );
          const rsContentOk =
            rsVerify.length === rsTotal &&
            rsVerify[0] === 7 &&
            rsVerify[rsChunk] === 8 &&
            rsVerify[rsChunk * 2] === 9;
          // sha256 错误 → 409
          const rsHashPath = `selftest/hash-${rsTag}.bin`;
          const rsHashOtp = await DataChannel.createHttpOtp({ scope: 'write', path: rsHashPath });
          await fetchT(`${http.baseUrl}/upload?path=${rsHashPath}&offset=0&total=4`, {
            method: 'PUT',
            headers: { Authorization: `OTP ${rsHashOtp.otp}` },
            body: new Uint8Array([1, 2, 3, 4]),
          });
          const rsHashFinOtp = await DataChannel.createHttpOtp({ scope: 'write', path: rsHashPath });
          const rsHash = await fetchT(
            `${http.baseUrl}/upload?path=${rsHashPath}&finalize=1&total=4&sha256=${'0'.repeat(64)}`,
            { method: 'POST', headers: { Authorization: `OTP ${rsHashFinOtp.otp}` } },
          );
          const rsHashJson = await rsHash.json();
          // append=1 已废弃 → 400
          const rsAppendOtp = await DataChannel.createHttpOtp({ scope: 'write', path: rsPath });
          const rsAppend = await fetchT(`${http.baseUrl}/upload?path=${rsPath}&append=1`, {
            method: 'PUT',
            headers: { Authorization: `OTP ${rsAppendOtp.otp}` },
            body: new Uint8Array([1]),
          });
          const rsAppendJson = await rsAppend.json();
          // 中断上传：目标文件不应出现（.part 可能残留部分数据，可用 status 续传）
          const rsAbortPath = `selftest/aborted-${rsTag}.bin`;
          const rsAbortBody = new Uint8Array(200 * 1024).fill(1);
          const rsAbortOtp = await DataChannel.createHttpOtp({ scope: 'write', path: rsAbortPath });
          const rsAbort = await new Promise((resolve) => {
            let settled = false;
            const done = (value) => {
              if (settled) {
                return;
              }
              settled = true;
              resolve(value);
            };
            const xhr = new XMLHttpRequest();
            xhr.open('PUT', `${http.baseUrl}/upload?path=${rsAbortPath}&offset=0&total=${rsAbortBody.length}`);
            xhr.setRequestHeader('Authorization', `OTP ${rsAbortOtp.otp}`);
            xhr.onload = () => done({ status: xhr.status, aborted: false });
            xhr.onerror = () => done({ status: 0, aborted: true });
            xhr.onabort = () => done({ status: 0, aborted: true });
            xhr.send(rsAbortBody);
            setTimeout(() => {
              try {
                xhr.abort();
              } catch (ignored) {
                // 忽略
              }
            }, 20);
            // 兜底：某些平台 abort 后可能不回调，避免整个 autotest 卡死
            setTimeout(() => done({ status: 0, aborted: true, timeout: true }), 3000);
          });
          await new Promise((resolve) => setTimeout(resolve, 400));
          const rsAbortStatusOtp = await DataChannel.createHttpOtp({ scope: 'write', path: rsAbortPath });
          const rsAbortStatus = await (
            await fetchT(`${http.baseUrl}/upload?path=${rsAbortPath}&status=1&otp=${rsAbortStatusOtp.otp}`)
          ).json();
          const rsAbortDownloadOtp = await DataChannel.createHttpOtp({ scope: 'read', path: rsAbortPath });
          const rsAbortDownload = await fetchT(
            `${http.baseUrl}/download?path=${rsAbortPath}&otp=${rsAbortDownloadOtp.otp}`,
          );

          // WebSocket：握手一次性 OTP + 每条消息一次性 OTP（协议 [otp][0x00][payload]）
          const wsInfo = await DataChannel.startWebSocket();
          const wsHandshakeOtp = await DataChannel.createWsOtp();
          const wsStartedAt = performance.now();
          const wsResult = await new Promise((resolve) => {
            let settled = false;
            const done = (value) => {
              if (!settled) {
                settled = true;
                resolve(value);
              }
            };
            const wsPayload = new Uint8Array(256 * 1024);
            wsPayload[0] = 0x11;
            wsPayload[wsPayload.length - 1] = 0x22;
            let ws;
            try {
              ws = new WebSocket(wsInfo.wsUrl, [`otp.${wsHandshakeOtp.otp}`]);
            } catch (err) {
              done({ error: 'construct: ' + ((err && err.message) || err) });
              return;
            }
            ws.binaryType = 'arraybuffer';
            const timer = setTimeout(() => {
              try {
                ws.close();
              } catch (ignored) {
                // 忽略
              }
              done({ error: 'timeout' });
            }, 8000);
            ws.onopen = async () => {
              try {
                // 每条消息：encodeWsMessage 内部 createWsOtp + 拼 [otp][0x00][payload]
                ws.send(await encodeWsMessage(wsPayload));
              } catch (err) {
                clearTimeout(timer);
                done({ error: 'encode: ' + ((err && err.message) || err) });
              }
            };
            ws.onmessage = async (event) => {
              clearTimeout(timer);
              try {
                // 每条消息：decodeWsMessage 内部 validateAndConsumeOTP
                const decoded = await decodeWsMessage(event.data);
                try {
                  ws.close();
                } catch (ignored) {
                  // 忽略
                }
                if (!decoded.ok) {
                  done({ error: 'decode: ' + decoded.error });
                  return;
                }
                const received = new Uint8Array(decoded.payload);
                done({
                  bytes: received.byteLength,
                  sameLength: received.byteLength === wsPayload.byteLength,
                  sameHead: received[0] === wsPayload[0],
                  sameTail: received[received.length - 1] === wsPayload[wsPayload.length - 1],
                  ms: Math.round(performance.now() - wsStartedAt),
                });
              } catch (err) {
                done({ error: 'decode: ' + ((err && err.message) || err) });
              }
            };
            ws.onerror = () => {
              clearTimeout(timer);
              try {
                ws.close();
              } catch (ignored) {
                // 忽略
              }
              done({ error: 'ws error' });
            };
          });

          // 重放同一个握手 OTP → 连接必须被拒绝
          const wsReplay = await new Promise((resolve) => {
            try {
              const socket = new WebSocket(wsInfo.wsUrl, [`otp.${wsHandshakeOtp.otp}`]);
              const timer = setTimeout(() => {
                try {
                  socket.close();
                } catch (ignored) {
                  // 忽略
                }
                resolve({ rejected: false, timeout: true });
              }, 5000);
              socket.onopen = () => {
                clearTimeout(timer);
                try {
                  socket.close();
                } catch (ignored) {
                  // 忽略
                }
                resolve({ rejected: false });
              };
              socket.onerror = () => {
                clearTimeout(timer);
                resolve({ rejected: true });
              };
            } catch (err) {
              resolve({ rejected: true });
            }
          });

          // 消息级：无 OTP 的消息 → Server 回错误消息（消息被丢弃）
          const wsNoOtp = await (async () => {
            const handshake = await DataChannel.createWsOtp();
            const ws = new WebSocket(wsInfo.wsUrl, [`otp.${handshake.otp}`]);
            ws.binaryType = 'arraybuffer';
            return await new Promise((resolve) => {
              const timer = setTimeout(() => {
                try {
                  ws.close();
                } catch (ignored) {
                  // 忽略
                }
                resolve({ ok: null, error: 'timeout' });
              }, 5000);
              ws.onopen = () => {
                ws.send(new Uint8Array([1, 2, 3])); // 不带 OTP
              };
              ws.onmessage = async (event) => {
                clearTimeout(timer);
                const decoded = await decodeWsMessage(event.data);
                try {
                  ws.close();
                } catch (ignored) {
                  // 忽略
                }
                resolve({ ok: decoded.ok, error: decoded.error });
              };
              ws.onerror = () => {
                clearTimeout(timer);
                resolve({ ok: null, error: 'ws error' });
              };
            });
          })();

          // 消息级：同一 OTP 重放 → 第二次必须被拒
          const wsMessageReplay = await (async () => {
            const handshake = await DataChannel.createWsOtp();
            const msgOtp = await DataChannel.createWsOtp();
            const payload = new Uint8Array([0xab, 0xcd]);
            const otpBytes = new TextEncoder().encode(msgOtp.otp);
            const frame = new Uint8Array(otpBytes.length + 1 + payload.length);
            frame.set(otpBytes, 0);
            frame[otpBytes.length] = 0;
            frame.set(payload, otpBytes.length + 1);

            const ws = new WebSocket(wsInfo.wsUrl, [`otp.${handshake.otp}`]);
            ws.binaryType = 'arraybuffer';
            const responses = [];
            return await new Promise((resolve) => {
              const timer = setTimeout(() => {
                try {
                  ws.close();
                } catch (ignored) {
                  // 忽略
                }
                resolve({ firstOk: null, secondOk: null, error: 'timeout' });
              }, 6000);
              ws.onopen = () => {
                ws.send(frame); // 第 1 次：合法
              };
              ws.onmessage = async (event) => {
                const decoded = await decodeWsMessage(event.data);
                responses.push(decoded.ok);
                if (responses.length === 1) {
                  ws.send(frame); // 第 2 次：同一 OTP 重放
                } else {
                  clearTimeout(timer);
                  try {
                    ws.close();
                  } catch (ignored) {
                    // 忽略
                  }
                  resolve({ firstOk: responses[0], secondOk: responses[1] });
                }
              };
              ws.onerror = () => {
                clearTimeout(timer);
                resolve({ firstOk: null, secondOk: null, error: 'ws error' });
              };
            });
          })();

          // validateAndConsumeOTP：有效 → true，再消费 → false
          const validateOtp = await DataChannel.createWsOtp();
          const validateFirst = await DataChannel.validateAndConsumeOTP({ otp: validateOtp.otp });
          const validateAgain = await DataChannel.validateAndConsumeOTP({ otp: validateOtp.otp });

          // 批量 OTP：一次桥调用生成 8 个，且互不重复
          const batchWs = await DataChannel.createWsOtps({ count: 8 });
          const batchUnique = batchWs.count === 8 && new Set(batchWs.otps).size === 8;

          // 用其中 2 个发消息（同步拼包）→ 批量解码（先验证、后交付）
          const batchPool = new WsOtpPool(batchWs.otps.slice(0, 2));
          const batchHandshake = await DataChannel.createWsOtp();
          const batchResponses = await (async () => {
            const socket = new WebSocket(wsInfo.wsUrl, [`otp.${batchHandshake.otp}`]);
            socket.binaryType = 'arraybuffer';
            const payloads = [new Uint8Array([1, 2, 3]), new Uint8Array([4, 5, 6])];
            const received = [];
            return await new Promise((resolve) => {
              const timer = setTimeout(() => {
                try {
                  socket.close();
                } catch (ignored) {
                  // 忽略
                }
                resolve({ received });
              }, 6000);
              socket.onopen = () => {
                for (const item of payloads) {
                  socket.send(encodeWsMessageWithOtp(batchPool.take(), item));
                }
              };
              socket.onmessage = (event) => {
                received.push(event.data);
                if (received.length === payloads.length) {
                  clearTimeout(timer);
                  try {
                    socket.close();
                  } catch (ignored) {
                    // 忽略
                  }
                  resolve({ received });
                }
              };
              socket.onerror = () => {
                clearTimeout(timer);
                resolve({ received });
              };
            });
          })();
          const batchDecoded = batchResponses.received.length
            ? await decodeWsMessagesBatch(batchResponses.received)
            : [];
          const batchAllOk = batchDecoded.length === 2 && batchDecoded.every((item) => item.ok === true);
          // 服务端 nonce 已被批量解码消费 → 再次批量验证应全部 false
          const extractOtp = (buf) => {
            const bytes = new Uint8Array(buf);
            const separator = bytes.indexOf(0);
            return separator > 0 ? new TextDecoder().decode(bytes.subarray(0, separator)) : null;
          };
          const batchNonces = batchResponses.received.map(extractOtp).filter(Boolean);
          const batchReplay = await DataChannel.validateAndConsumeOtps({ otps: batchNonces });
          const batchReplayAllFalse = batchReplay.results.length > 0 && batchReplay.results.every((v) => v === false);

          // HTTP 批量 OTP：生成 3 个，第一个可用
          const batchHttp = await DataChannel.createHttpOtps({ count: 3, scope: 'read', path: 'selftest/test.bin' });
          const batchHttpUse = await fetchT(
            `${http.baseUrl}/download?path=selftest/test.bin&otp=${batchHttp.otps[0]}`,
          );

          const revoked = await DataChannel.revokeAllOtps();
          const stopHttp = await DataChannel.stopHttp();
          const stopWs = await DataChannel.stopWebSocket();

          results.dataChannel = {
            httpRunning: http.running,
            httpPort: http.port,
            wsRunning: wsInfo.running,
            wsPort: wsInfo.port,
            healthOk: health.ok === true,
            uploadBytes: upload.bytes,
            downloadedBytes: downloadedBytes.byteLength,
            same,
            replayWriteStatus: replayWriteRes.status,
            replayReadStatus: replayReadRes.status,
            wrongPathStatus: wrongPathRes.status,
            writeWithReadStatus: writeWithReadRes.status,
            reusableWriteRejected,
            traversalRejected,
            mediaFirstStatus: mediaFirst.status,
            mediaSecondStatus: mediaSecond.status,
            mediaAfterRevokeStatus: mediaAfterRevoke.status,
            noOtpStatus: noOtpRes.status,
            unknownStatus: unknownRes.status,
            removedInfoStatus: removedInfoRes.status,
            removedListStatus: removedListRes.status,
            removedFileStatus: removedFileRes.status,
            preflightStatus: preflightRes.status,
            rsC1Status: rsC1.status,
            rsC2Status: rsC2.status,
            rsBadOffsetStatus: rsBadOffset.status,
            rsBadOffsetCode: rsBadOffsetJson.code,
            rsBadOffsetSize: rsBadOffsetJson.size,
            rsStatusPartSize: rsStatus.partSize,
            rsFinBadStatus: rsFinBad.status,
            rsFinBadCode: rsFinBadJson.code,
            rsBeforeFinalStatus: rsBeforeFinal.status,
            rsC3Status: rsC3.status,
            rsFinStatus: rsFin.status,
            rsFinSize: rsFinJson.size,
            rsContentOk,
            rsHashStatus: rsHash.status,
            rsHashCode: rsHashJson.code,
            rsAppendStatus: rsAppend.status,
            rsAppendCode: rsAppendJson.code,
            rsAbortAborted: rsAbort.aborted,
            rsAbortExists: rsAbortStatus.exists,
            rsAbortDownloadStatus: rsAbortDownload.status,
            wsReplayRejected: wsReplay.rejected,
            wsNoOtpOk: wsNoOtp.ok,
            wsMessageReplayFirstOk: wsMessageReplay.firstOk,
            wsMessageReplaySecondOk: wsMessageReplay.secondOk,
            validateFirstValid: validateFirst.valid,
            validateAgainValid: validateAgain.valid,
            batchWsCount: batchWs.count,
            batchUnique,
            batchAllOk,
            batchReplayAllFalse,
            batchHttpCount: batchHttp.otps.length,
            batchHttpUseStatus: batchHttpUse.status,
            revokedCount: revoked.revoked,
            httpStopped: stopHttp.running === false,
            wsStopped: stopWs.running === false,
          };
          const dcOk = http.running === true && http.port > 0
            && wsInfo.running === true && wsInfo.port > 0
            && health.ok === true
            && upload.bytes === payload.byteLength
            && same
            && replayWriteRes.status === 404
            && replayReadRes.status === 404
            && wrongPathRes.status === 404
            && writeWithReadRes.status === 404
            && reusableWriteRejected === true
            && traversalRejected === true
            && mediaFirst.status === 200
            && mediaSecond.status === 200
            && mediaAfterRevoke.status === 404
            && noOtpRes.status === 404
            && unknownRes.status === 404
            && removedInfoRes.status === 404
            && removedListRes.status === 404
            && removedFileRes.status === 404
            && preflightRes.status === 204
            && rsC1.status === 200
            && rsC2.status === 200
            && rsBadOffset.status === 409
            && rsBadOffsetJson.code === 'E_OFFSET_MISMATCH'
            && rsBadOffsetJson.size === rsChunk * 2
            && rsStatus.partSize === rsChunk * 2
            && rsFinBad.status === 409
            && rsFinBadJson.code === 'E_SIZE_MISMATCH'
            && rsBeforeFinal.status === 404
            && rsC3.status === 200
            && rsFin.status === 200
            && rsFinJson.size === rsTotal
            && rsContentOk === true
            && rsHash.status === 409
            && rsHashJson.code === 'E_HASH_MISMATCH'
            && rsAppend.status === 400
            && rsAppendJson.code === 'E_APPEND_DEPRECATED'
            && rsAbortStatus.exists === false
            && rsAbortDownload.status === 404
            && wsResult.sameLength === true
            && wsResult.sameHead === true
            && wsResult.sameTail === true
            && wsReplay.rejected === true
            && wsNoOtp.ok === false
            && wsMessageReplay.firstOk === true
            && wsMessageReplay.secondOk === false
            && validateFirst.valid === true
            && validateAgain.valid === false
            && batchUnique === true
            && batchAllOk === true
            && batchReplayAllFalse === true
            && batchHttp.otps.length === 3
            && batchHttpUse.status === 200
            && stopHttp.running === false
            && stopWs.running === false;
          if (!dcOk) {
            results.ok = false;
            results.reason = `data-channel check failed: ${JSON.stringify(results.dataChannel)}`;
          }
        } catch (err) {
          results.ok = false;
          results.dataChannelError = String((err && err.message) || err);
          try {
            await DataChannel.stopHttp();
          } catch (ignored) {
            // 尽力停止
          }
          try {
            await DataChannel.stopWebSocket();
          } catch (ignored) {
            // 尽力停止
          }
        }

        // ForegroundState：状态结构 + 监听/解除
        try {
          const foregroundInitial = await ForegroundState.getState();
          const foregroundHandle = await ForegroundState.addListener('stateChanged', () => {});
          const foregroundHasHandle = !!foregroundHandle && typeof foregroundHandle.remove === 'function';
          await foregroundHandle.remove();
          results.foregroundState = { initial: foregroundInitial, hasHandle: foregroundHasHandle };
          const foregroundOk = !!foregroundInitial
            && typeof foregroundInitial.isActive === 'boolean'
            && typeof foregroundInitial.state === 'string'
            && typeof foregroundInitial.changedAt === 'number'
            && typeof foregroundInitial.backgroundDuration === 'number'
            && foregroundHasHandle;
          if (!foregroundOk) {
            results.ok = false;
            results.reason = `foreground-state check failed: ${JSON.stringify(results.foregroundState)}`;
          }
        } catch (err) {
          results.ok = false;
          results.foregroundStateError = String((err && err.message) || err);
        }

        // NativeFiles：path-based 全链路（选择器需要用户操作，不放进自检）
        try {
          const { dir } = await this.nativeFilesSelfTest();
          results.nativeFiles = dir;
          const nfOk = dir.writeBytes > 0
            && dir.contentOk === true
            && dir.infoSize > 0
            && dir.listCount >= 1
            && dir.infoAfterRenameExists === true
            && dir.infoAfterDeleteExists === false;
          if (!nfOk) {
            results.ok = false;
            results.reason = `native-files check failed: ${JSON.stringify(results.nativeFiles)}`;
          }
        } catch (err) {
          results.ok = false;
          results.nativeFilesError = String((err && err.message) || err);
        }

        // 文件 URL（Capacitor 内置 convertFileSrc）：fetch / Range / img / script
        try {
          const url = await this.urlSchemeSelfTest();
          results.fileUrl = url;
          // 注意：Range 不参与判定——Capacitor 8.6.0 内置实现忽略 end（见 rangeEndIgnored），
          // 需要精确 Range 时应该用 data-channel 的 HTTP 或自己实现 scheme handler。
          const urlOk = url.fetchOk === true
            && url.imageOk === true
            && url.scriptOk === true;
          if (!urlOk) {
            results.ok = false;
            results.reason = `file-url check failed: ${JSON.stringify(results.fileUrl)}`;
          }
        } catch (err) {
          const message = String((err && err.message) || err);
          if (/EACCES|Permission denied|MANAGE_EXTERNAL_STORAGE/i.test(message)) {
            // 写公共目录需要"所有文件访问"权限；没授权时跳过（用户可在 native-files 卡片里授予）
            results.fileUrl = 'skipped: 需要 MANAGE_EXTERNAL_STORAGE';
          } else {
            results.ok = false;
            results.fileUrlError = message;
          }
        }

        // CppBridge：C/C++ 链路（C++ 函数、纯 C 函数、native 内存句柄）
        try {
          const core = await CppBridge.getCoreInfo();
          const add = await CppBridge.add({ a: 7, b: 35 });
          const cAdd = await CppBridge.cAdd({ a: 7, b: 35 });
          const strlen = await CppBridge.cStrlen({ text: 'hello 中文' });
          const buffer = await this.cppBufferRun(4 * 1024 * 1024, 3);
          results.cppBridge = { core, add: add.result, cAdd: cAdd.result, strlen: strlen.length, buffer };
          const cppOk = core.loaded === true
            && add.result === 42
            && cAdd.result === 42
            && strlen.length === 12
            && buffer.sum === 3145728
            && buffer.statsAfter && buffer.statsAfter.count === 0;
          if (!cppOk) {
            results.ok = false;
            results.reason = `cpp-bridge check failed: ${JSON.stringify(results.cppBridge)}`;
          }
        } catch (err) {
          results.ok = false;
          results.cppBridgeError = String((err && err.message) || err);
        }

        // BackButton：enable → 状态 → disable
        try {
          const bbBefore = await BackButton.isEnabled();
          const bbOn = await BackButton.enable();
          const bbAfter = await BackButton.isEnabled();
          const bbHistory = await BackButton.canGoBack();
          const bbOff = await BackButton.disable();
          results.backButton = { before: bbBefore, on: bbOn, after: bbAfter, canGoBack: bbHistory, off: bbOff };
          const bbOk = !!bbOn && bbOn.enabled === true
            && !!bbAfter && bbAfter.enabled === true
            && !!bbHistory && typeof bbHistory.canGoBack === 'boolean'
            && !!bbOff && bbOff.enabled === false;
          if (!bbOk) {
            results.ok = false;
            results.reason = `back-button check failed: ${JSON.stringify(results.backButton)}`;
          }
        } catch (err) {
          results.ok = false;
          results.backButtonError = String((err && err.message) || err);
        }
        // MyPlugin（用户自制插件）：三端都应有实现，消息里带平台名
        try {
          const my = await MyPlugin.hello({ name: 'CI' });
          const expected = Capacitor.getPlatform() === 'ios'
            ? 'Hello CI from iosPlugin!'
            : Capacitor.getPlatform() === 'android'
              ? 'Hello CI from AndroidPlugin!'
              : 'Hello CI from WebPlugin!';
          results.myPlugin = my;
          if (!my || my.message !== expected) {
            results.ok = false;
            results.reason = `my-plugin check failed: expected ${expected}, got ${JSON.stringify(my)}`;
          }
        } catch (err) {
          results.ok = false;
          results.myPluginError = String((err && err.message) || err);
        }

        // WebViewToEdge：开 → 读安全区 → 关
        const toEdgeOn = await WebViewToEdge.setEnabled({ enabled: true });
        await new Promise((resolve) => setTimeout(resolve, 300));
        const toEdgeInsets = await WebViewToEdge.getInsets();
        await WebViewToEdge.setEnabled({ enabled: false });
        results.toEdge = { state: toEdgeOn, insets: toEdgeInsets };
        if (!toEdgeOn.enabled || typeof toEdgeInsets.top !== 'number') {
          results.ok = false;
          results.reason = `webview-to-edge failed: ${JSON.stringify(results.toEdge)}`;
        }

        // Fullscreen：进入 → 检查 → 监听/解除 → 退出
        // （放最后，避免隐藏系统栏影响前面的断言；无论成败都退出全屏）
        try {
          const fsOn = await Fullscreen.enable();
          await new Promise((resolve) => setTimeout(resolve, 400));
          const fsState = await Fullscreen.isFullscreen();
          const fsHandle = await Fullscreen.addListener('fullscreenChanged', () => {});
          const fsHasHandle = !!fsHandle && typeof fsHandle.remove === 'function';
          await fsHandle.remove();
          const fsOff = await Fullscreen.disable();
          await new Promise((resolve) => setTimeout(resolve, 400));
          results.fullscreen = { on: fsOn, state: fsState, off: fsOff, hasHandle: fsHasHandle };
          const fsOk = !!fsOn && fsOn.fullscreen === true
            && !!fsState && fsState.fullscreen === true
            && !!fsOff && fsOff.fullscreen === false
            && fsHasHandle;
          if (!fsOk) {
            results.ok = false;
            results.reason = `fullscreen check failed: ${JSON.stringify(results.fullscreen)}`;
          }
        } catch (err) {
          results.ok = false;
          results.fullscreenError = String((err && err.message) || err);
        }
        // ---------------- SecureStorage（Android Keystore / iOS Keychain / Web WebCrypto） ----------------
        try {
          await SecureStorage.clear();
          const setRes = await SecureStorage.set({ key: 'autotest.token', value: 'secret-token-123' });
          const got = await SecureStorage.get({ key: 'autotest.token' });
          const listed = await SecureStorage.keys();
          const removed = await SecureStorage.remove({ key: 'autotest.token' });
          const afterRemove = await SecureStorage.get({ key: 'autotest.token' });
          const info = await SecureStorage.getInfo();
          const biometry = await SecureStorage.isBiometryAvailable();

          // 生物识别：**不在自动测试里弹窗**（真机上会阻塞流程）。
          // 只有在设备明确没有可用生物识别时，才验证"必须立刻 reject"这条路径。
          let biometricPath = 'skipped';
          if (!biometry.available) {
            try {
              await SecureStorage.set({ key: 'autotest.bio', value: 'x', requireBiometric: true });
              biometricPath = 'unexpected-success';
            } catch (err) {
              biometricPath = `rejected:${String((err && err.message) || err).slice(0, 60)}`;
            }
          }

          results.secureStorage = {
            setRes,
            got,
            keys: listed.keys,
            removed,
            afterRemove,
            backend: info.backend,
            itemCount: info.itemCount,
            biometry,
            biometricPath,
          };
          const ssOk = setRes.requireBiometric === false
            && got.value === 'secret-token-123'
            && got.notFound === false
            && listed.keys.includes('autotest.token')
            && removed.deleted === true
            && afterRemove.notFound === true
            && afterRemove.value === null
            && typeof info.backend === 'string'
            && biometricPath !== 'unexpected-success';
          if (!ssOk) {
            results.ok = false;
            results.reason = `secure-storage 失败: ${JSON.stringify(results.secureStorage)}`;
          }
        } catch (err) {
          const message = String((err && err.message) || err);
          if (Capacitor.getPlatform() === 'ios' && message.includes('MISSING_ENTITLEMENT')) {
            // CODE_SIGNING_ALLOWED=NO / 无 provisioning 的模拟器 App 没有 keychain-access-groups；
            // 真机/正常签名的 App 不受影响，这里记录为跳过而不是把整套 autotest 判失败。
            results.secureStorage = { skipped: true, reason: message };
          } else {
            results.ok = false;
            results.secureStorageError = message;
          }
        }

        // ---------------- Permissions（只查不申请，避免系统弹窗卡住 CI） ----------------
        try {
          const checked = await Permissions.check({
            permissions: ['camera', 'microphone', 'location', 'notifications', 'photos', 'contacts', 'bluetooth'],
          });
          const supported = await Permissions.getSupported();
          const validStates = ['granted', 'denied', 'prompt', 'prompt-with-rationale', 'limited', 'restricted', 'unsupported'];
          const allValid = Object.values(checked.results).every((state) => validStates.includes(state));
          results.permissions = {
            results: checked.results,
            supportedCount: supported.permissions.length,
            supportedIds: supported.permissions.map((item) => item.id),
          };
          if (!allValid || supported.permissions.length === 0) {
            results.ok = false;
            results.reason = `permissions 失败: ${JSON.stringify(results.permissions)}`;
          }
        } catch (err) {
          results.ok = false;
          results.permissionsError = String((err && err.message) || err);
        }

        // ---------------- BackgroundKeepalive（Android 前台服务 / iOS 尽力模式） ----------------
        try {
          const capabilities = await BackgroundKeepalive.getCapabilities();
          const started = await BackgroundKeepalive.start({ mode: 'auto' });
          await new Promise((resolve) => setTimeout(resolve, 400));
          const running = await BackgroundKeepalive.isRunning();
          const stopped = await BackgroundKeepalive.stop();
          await new Promise((resolve) => setTimeout(resolve, 300));
          const afterStop = await BackgroundKeepalive.isRunning();

          // keepaliveExpired 监听器：这里只验证"能注册/能移除"（真正到期需要长时间后台，
          // 自动化里没法可靠触发；补发语义见 README）。
          const expiredHandle = await BackgroundKeepalive.addListener('keepaliveExpired', () => {});
          const expiredHandleOk = !!expiredHandle && typeof expiredHandle.remove === 'function';
          if (expiredHandleOk) await expiredHandle.remove();

          results.keepalive = {
            platform: capabilities.platform,
            continuous: capabilities.continuous,
            modes: capabilities.modes.map((mode) => mode.mode),
            started,
            running,
            stopped,
            afterStop,
            expiredHandleOk,
          };
          const expectedStart = Capacitor.getPlatform() === 'web' ? false : true;
          // iOS 默认模式已改为 backgroundTask（安全、无商店风险）；Android 是前台服务
          const expectedMode = Capacitor.getPlatform() === 'ios'
            ? 'background-task'
            : Capacitor.getPlatform() === 'android'
              ? 'foreground-service'
              : 'none';
          const kOk = capabilities.modes.length > 0
            && started.running === expectedStart
            && started.mode === expectedMode
            && running.running === expectedStart
            && running.mode === expectedMode
            && stopped.running === false
            && afterStop.running === false
            && expiredHandleOk;
          if (!kOk) {
            results.ok = false;
            results.reason = `background-keepalive 失败: ${JSON.stringify(results.keepalive)}`;
          }
        } catch (err) {
          results.ok = false;
          results.keepaliveError = String((err && err.message) || err);
        }

        // ---------------- LiveUpdate（离线自检 zip + SHA-256 + ECDSA 验签） ----------------
        try {
          const state = await LiveUpdate.getState();
          const configured = await LiveUpdate.configure({
            serverUrl: 'https://updates.example.com/testionic',
            publicKey: LIVE_UPDATE_FIXTURE.publicKeyPem,
            channel: 'production',
            allowUnsigned: false,
          });
          const config = await LiveUpdate.getConfig();
          results.liveUpdate = {
            state: { currentVersion: state.currentVersion, usingOta: state.usingOta, pending: state.pending },
            configured: { channel: configured.channel, preview: configured.publicKeyPreview },
            config: { channel: config.channel, appId: config.appId, timeoutMs: config.timeoutMs },
          };

          if (Capacitor.isNativePlatform()) {
            const [good, tampered, badSha] = await Promise.all([
              LiveUpdate.verifyBundle({
                zipBase64: LIVE_UPDATE_FIXTURE.zipBase64,
                sha256: LIVE_UPDATE_FIXTURE.sha256,
                signature: LIVE_UPDATE_FIXTURE.signatureBase64,
                publicKey: LIVE_UPDATE_FIXTURE.publicKeyPem,
              }),
              LiveUpdate.verifyBundle({
                zipBase64: LIVE_UPDATE_FIXTURE.zipBase64,
                sha256: LIVE_UPDATE_FIXTURE.sha256,
                signature: LIVE_UPDATE_FIXTURE.tamperedSignatureBase64,
                publicKey: LIVE_UPDATE_FIXTURE.publicKeyPem,
              }),
              LiveUpdate.verifyBundle({ zipBase64: LIVE_UPDATE_FIXTURE.zipBase64, sha256: 'deadbeef' }),
            ]);
            results.liveUpdate.verify = {
              good: {
                valid: good.valid,
                sha256: good.sha256,
                sha256Matches: good.sha256Matches,
                signatureValid: good.signatureValid,
                files: good.files,
                entries: good.entries,
                note: good.note,
              },
              tampered: { valid: tampered.valid, signatureValid: tampered.signatureValid },
              badSha: { valid: badSha.valid, sha256Matches: badSha.sha256Matches },
            };
            const luOk = good.valid === true
              && good.signatureValid === true
              && good.sha256Matches === true
              && good.sha256 === LIVE_UPDATE_FIXTURE.sha256
              && good.files === LIVE_UPDATE_FIXTURE.files.length
              && tampered.valid === false
              && tampered.signatureValid === false
              && badSha.valid === false
              && badSha.sha256Matches === false;
            if (!luOk) {
              results.ok = false;
              results.reason = `live-update 失败: ${JSON.stringify(results.liveUpdate)}`;
            }
          } else {
            results.liveUpdate.verify = 'skipped-on-web';
          }

          const cfgOk = !!config.publicKeyPreview && config.channel === 'production' && config.timeoutMs === 30000;
          if (!cfgOk) {
            results.ok = false;
            results.reason = `live-update 配置失败: ${JSON.stringify(config)}`;
          }
        } catch (err) {
          results.ok = false;
          results.liveUpdateError = String((err && err.message) || err);
        }

      } catch (err) {
        results.ok = false;
        results.error = String((err && err.message) || err);
      }

      window.__pluginTestResult = results;
      window.__autotestStage = 'python';
      // ---- Python（CPython/WASM）：运行时加载 + 会话执行 + 编辑器 ----
      try {
        const support = await checkPythonSupport();
        if (!support.supported) {
          // 旧 WebView（如 Chrome/87）本来就跑不了 Pyodide：跳过而不是判失败
          results.python = { skipped: true, reason: support.reason };
        } else {
          const pythonWithTimeout = withTimeout(async () => {
            // iOS 上强制走原生引擎（Python-Apple-support），用来验证它是否真的能跑；
            // Android 默认就是原生，Web 默认 Pyodide。
            const pythonInfo = await Python.initialize(
              Capacitor.getPlatform() === 'ios' ? { engine: 'native' } : {},
            );
            const pythonSession = await Python.createSession({ name: 'autotest' });
            const pythonOut = await Python.exec(
              pythonSession.sessionId,
              'import sys\nprint("python-autotest")\nprint(sys.version.split()[0])\n1 + 2',
            );
            const editor = initEditor('#python-editor-autotest', { value: 'print("hi")' });
            const editorValue = editor.getValue();
            editor.setValue('x = 1');
            const editorAfter = getEditorValue('#python-editor-autotest');
            destroyEditor('#python-editor-autotest');
            // iOS：验证"构建期嵌入的 pip 包"能否 import（ios/requirements.txt 里是 typing_extensions）
            // 注意要在 terminateSession 之前跑，否则会拿到 SESSION_NOT_FOUND。
            // 这里不用 six：它 import 时依赖 _struct（C 扩展，iOS 默认没有 lib-dynload）。
            let packages = null;
            if (Capacitor.getPlatform() === 'ios') {
              const pkg = await Python.exec(
                pythonSession.sessionId,
                'import typing_extensions\nprint(typing_extensions.__file__)',
              );
              packages = { typing_extensions: pkg.stdout.trim() };
            }
            await Python.terminateSession(pythonSession.sessionId);
            return {
              runtime: {
                engine: pythonInfo.engine,
                pyodideVersion: pythonInfo.pyodideVersion,
                pythonVersion: pythonInfo.pythonVersion,
              },
              packages,
              session: { state: pythonSession.state, stdinMode: pythonSession.stdinMode },
              exec: { result: pythonOut.result, stdout: pythonOut.stdout, stderr: pythonOut.stderr },
              editor: { initial: editorValue, after: editorAfter },
            };
          }, 120000);
          results.python = await pythonWithTimeout;
          const pythonPackagesOk =
            !results.python.packages ||
            String(results.python.packages.typing_extensions).includes('typing_extensions.py');
          const pythonOk =
            results.python.exec.stdout.includes('python-autotest') &&
            results.python.exec.result === '3' &&
            results.python.editor.initial === 'print("hi")' &&
            results.python.editor.after === 'x = 1' &&
            pythonPackagesOk;
          if (!pythonOk) {
            results.ok = false;
            results.reason = `python 校验失败: ${JSON.stringify(results.python)}`;
          }
        }
      } catch (err) {
        results.ok = false;
        results.pythonError = String((err && err.message) || err);
      }

      window.__autotestStage = 'linux';
      // ---- Linux VM（QEMU + 离线 Alpine）：启动 + exec + 交互 stdin + 崩溃隔离 ----
      try {
        const caps = await Linux.getCapabilities();
        const isIosPlatform = Capacitor.getPlatform() === 'ios';
        if (!caps.supported) {
          results.linux = { skipped: true, reason: (caps.reasons || []).join('; ') };
        } else if (isIosPlatform) {
          // iOS 走 iSH-ARM64（没有 QEMU、没有独立进程、没有 sendKey/持久化数据盘），
          // 所以这里只验证"引擎在线 + exec 能跑"。失败不判整体失败，只记录原因
          // （引擎还没装 rootfs 时 exec 会明确报错，这是已知阶段）。
          try {
          results.linuxIos = await withTimeout(async () => {
            const out = { caps: { engine: caps.engine, isolation: caps.isolation } };
            try {
              out.info = await Linux.getInfo();
            } catch (err) {
              out.infoError = String((err && err.message) || err);
            }
            try {
              // 必须先 start()（解包 rootfs + boot 客户机内核），否则 exec 会 abort
              out.start = await Linux.start({ bootTimeoutMs: 180000 });
            } catch (err) {
              out.startError = String((err && err.message) || err);
            }
            try {
              out.exec = await Linux.exec({ command: 'uname -m; cat /etc/alpine-release 2>/dev/null; echo IOS-$((3+4))', timeoutMs: 120000 });
            } catch (err) {
              out.execError = String((err && err.message) || err);
            }
            return out;
          }, 300000);
          } catch (err) {
            // 超时/异常也要留痕：否则 JSON 里连 linuxIos 都没有
            results.linuxIos = { fatal: String((err && err.message) || err) };
          }
        } else {
          results.linux = await withTimeout(async () => {
            const info = await Linux.getInfo();
            let exitEvent = null;
            const consoleChunks = [];
            const exitHandle = await Linux.addListener('vmExited', (ev) => {
              exitEvent = ev;
            });
            const consoleHandle = await Linux.addListener('consoleOutput', (ev) => {
              if (consoleChunks.length < 400) consoleChunks.push(ev.data);
            });

            await Linux.start({ memoryMb: 1024, cpus: 2 });

            const probe = await Linux.exec({
              command: 'uname -m; cat /etc/alpine-release; apk --version | head -1',
              timeoutMs: 90000,
            });

            // 交互式 stdin：写到**控制台** shell 并看回声。
            // 注意：exec 走 9p 文件通道（见 README 3.5），**不共享 tty**，所以
            // `exec('read x')` 没有 stdin，不能再用 write() 喂它（旧用例已失效）。
            const interactiveBefore = consoleChunks.join('').length;
            await Linux.write({ data: 'echo HELLO-from-webview\n' });
            await new Promise((resolve) => setTimeout(resolve, 1500));
            const interactiveResult = {
              code: 0,
              stdout: consoleChunks.join('').slice(interactiveBefore),
            };

            // 共享目录（9p）：客户机里读写 /mnt/host（放在 Ctrl-C 之前：控制台被信号
            // 搅过之后 busybox 偶尔会卡住，会把后面的 exec 一起拖成超时）
            const shareDir = await Linux.getShareDir();
            // /mnt/host 是在后台挂的（9p 模块在 TCG 下 insmod 很慢），所以这里轮询等待，
            // 别把"还没挂上"当成失败。
            let shareTest = { code: -1, stdout: '' };
            for (let i = 0; i < 30; i += 1) {
              try {
                shareTest = await Linux.exec({
                  command: 'echo SHARE-$((2+3)) > /mnt/host/.autotest && cat /mnt/host/.autotest',
                  timeoutMs: 20000,
                });
              } catch (err) {
                shareTest = { code: -1, stdout: '' };
              }
              if (shareTest.code === 0 && shareTest.stdout.includes('SHARE-5')) break;
              await new Promise((resolve) => setTimeout(resolve, 2000));
            }

            // 特殊键：先测一个**非破坏性**的（Ctrl-L 清屏 + 回车），再确认控制台仍可用。
            // Ctrl-C 不放进 autotest：客户机 busybox ash 在前台作业被 SIGINT 打断后
            // 偶尔会把控制台卡住（见 README「已知限制」），会让后续用例连锁超时；
            // 它由测试页的键盘条 + 真机手动验证（suspend/中断行为见 README 实测记录）。
            await Linux.sendKey({ key: 'ctrl+l' });
            await new Promise((resolve) => setTimeout(resolve, 600));
            const keyTest = await Linux.exec({
              command: 'echo KEY-$((4+4))',
              timeoutMs: 20000,
            });

            // 崩溃隔离：让客户机内核 panic（sysrq crash）-> QEMU 进程退出，App 必须活着。
            // 注意 PID 1 的 SIGKILL 会被内核忽略，所以不能用 kill -9 1。
            Linux.exec({ command: 'echo c > /proc/sysrq-trigger', timeoutMs: 8000 }).catch(() => null);
            for (let i = 0; i < 100 && !exitEvent; i += 1) {
              await new Promise((resolve) => setTimeout(resolve, 200));
            }
            const afterCrash = await Linux.getStatus();
            await consoleHandle.remove();
            await exitHandle.remove();

            return {
              runtime: {
                distributionVersion: info.distributionVersion,
                kernelRelease: info.kernelRelease,
                qemuVersion: info.qemuVersion,
                engine: info.engine,
                rootfsBytes: info.rootfsBytes,
              },
              probe: { code: probe.code, stdout: probe.stdout.trim(), stderr: probe.stderr.trim() },
              interactive: { code: interactiveResult.code, stdout: interactiveResult.stdout.trim() },
              specialKey: { code: keyTest.code, stdout: keyTest.stdout.trim() },
              share: {
                hostPath: shareDir.hostPath,
                guestPath: shareDir.guestPath,
                code: shareTest.code,
                stdout: shareTest.stdout.trim(),
              },
              crash: {
                exited: !!exitEvent,
                code: exitEvent && exitEvent.code,
                requested: exitEvent && exitEvent.requested,
                stateAfter: afterCrash.state,
              },
              consoleSeen: consoleChunks.join('').includes('capinux'),
            };
          }, 420000);

          const linuxOk =
            results.linux.probe.code === 0 &&
            /aarch64/.test(results.linux.probe.stdout) &&
            /apk-tools/.test(results.linux.probe.stdout) &&
            // 来自控制台回声（write() → ttyAMA0）
            results.linux.interactive.stdout.includes('HELLO-from-webview') &&
            results.linux.specialKey.code === 0 &&
            results.linux.specialKey.stdout.includes('KEY-8') &&
            results.linux.share.code === 0 &&
            results.linux.share.stdout.includes('SHARE-5') &&
            results.linux.crash.exited === true &&
            results.linux.crash.requested === false &&
            results.linux.crash.stateAfter === 'crashed';
          if (!linuxOk) {
            results.ok = false;
            results.reason = `linux 校验失败: ${JSON.stringify(results.linux)}`;
          }
        }
      } catch (err) {
        results.ok = false;
        results.linuxError = String((err && err.message) || err);
      }

      window.__autotestStage = 'done';
      this.print('AUTOTEST 结果', results);
      console.log(`PLUGIN_AUTOTEST_RESULT ${JSON.stringify(results)}`);

      // `--console-pty` 会截断超长单行；额外输出摘要 + 分块，CI/人工都能拼回完整 JSON。
      const summary = { ok: results.ok, reason: results.reason, platform: results.platform };
      for (const [key, value] of Object.entries(results)) {
        if (value && typeof value === 'object') {
          const flags = {};
          for (const flag of ['ok', 'error', 'reason', 'state', 'supported', 'skipped', 'available']) {
            if (value[flag] !== undefined) flags[flag] = value[flag];
          }
          if (Object.keys(flags).length) summary[key] = flags;
        } else if (typeof value === 'string' && /error/i.test(key)) {
          summary[key] = value;
        }
      }
      console.log('PLUGIN_AUTOTEST_SUMMARY ' + JSON.stringify(summary));
      const text = JSON.stringify(results);
      const chunkSize = 2500;
      const chunks = Math.ceil(text.length / chunkSize);
      for (let i = 0; i < text.length; i += chunkSize) {
        console.log(`PLUGIN_AUTOTEST_CHUNK ${i / chunkSize + 1}/${chunks} ${text.slice(i, i + chunkSize)}`);
      }
      console.log('PLUGIN_AUTOTEST_END');
    },

    // ---------------- SecureStorage ----------------

    async secureSet() {
      try {
        const res = await SecureStorage.set({ key: 'demo.token', value: `token-${Date.now()}` });
        this.print('SecureStorage.set 成功', res);
      } catch (err) {
        this.error('SecureStorage.set', err);
      }
    },

    async secureGet() {
      try {
        const res = await SecureStorage.get({ key: 'demo.token', reason: '读取演示 token' });
        this.print('SecureStorage.get 成功', res);
      } catch (err) {
        this.error('SecureStorage.get', err);
      }
    },

    async secureList() {
      try {
        const [keys, info] = await Promise.all([SecureStorage.keys(), SecureStorage.getInfo()]);
        this.print('SecureStorage 状态', { keys, info });
      } catch (err) {
        this.error('SecureStorage.keys', err);
      }
    },

    async secureRemove() {
      try {
        const res = await SecureStorage.remove({ key: 'demo.token' });
        this.print('SecureStorage.remove', res);
      } catch (err) {
        this.error('SecureStorage.remove', err);
      }
    },

    async secureClear() {
      try {
        const res = await SecureStorage.clear();
        this.print('SecureStorage.clear', res);
      } catch (err) {
        this.error('SecureStorage.clear', err);
      }
    },

    async secureBiometry() {
      try {
        const res = await SecureStorage.isBiometryAvailable();
        this.print('生物识别能力', res);
      } catch (err) {
        this.error('isBiometryAvailable', err);
      }
    },

    async secureSetBiometric() {
      try {
        const res = await SecureStorage.set({
          key: 'demo.bio',
          value: 'biometric-secret',
          requireBiometric: true,
          title: '保存生物识别数据',
          reason: '请验证身份以保存演示数据',
        });
        this.print('SecureStorage.set(requireBiometric) 成功', res);
      } catch (err) {
        this.error('SecureStorage.set(requireBiometric)', err);
      }
    },

    async secureAuthenticate() {
      try {
        const res = await SecureStorage.authenticate({ reason: '请验证身份（演示）', title: '身份验证' });
        this.print('authenticate', res);
      } catch (err) {
        this.error('authenticate', err);
      }
    },

    // ---------------- Permissions ----------------

    async permissionsCheck() {
      try {
        const res = await Permissions.check({
          permissions: ['camera', 'microphone', 'location', 'notifications', 'photos', 'contacts'],
        });
        this.print('权限检查', res);
      } catch (err) {
        this.error('Permissions.check', err);
      }
    },

    async permissionsRequest() {
      try {
        const res = await Permissions.request({ permissions: ['notifications'] });
        this.print('申请通知权限', res);
      } catch (err) {
        this.error('Permissions.request(notifications)', err);
      }
    },

    async permissionsRequestCamera() {
      try {
        const res = await Permissions.request({ permissions: ['camera'] });
        this.print('申请相机权限', res);
      } catch (err) {
        this.error('Permissions.request(camera)', err);
      }
    },

    async permissionsSupported() {
      try {
        const res = await Permissions.getSupported();
        this.print('支持的权限', res);
      } catch (err) {
        this.error('Permissions.getSupported', err);
      }
    },

    async permissionsOpenSettings() {
      try {
        const res = await Permissions.openAppSettings();
        this.print('打开设置页', res);
      } catch (err) {
        this.error('Permissions.openAppSettings', err);
      }
    },

    // ---------------- BackgroundKeepalive ----------------

    async keepaliveStart() {
      try {
        const res = await BackgroundKeepalive.start({
          mode: 'auto',
          notification: {
            title: '后台保活运行中',
            text: '点按返回应用',
            subText: '由 capacitor-background-keepalive 提供',
          },
        });
        this.print('启动保活', res);
      } catch (err) {
        this.error('BackgroundKeepalive.start', err);
      }
    },

    async keepaliveStop() {
      try {
        const res = await BackgroundKeepalive.stop();
        this.print('停止保活', res);
      } catch (err) {
        this.error('BackgroundKeepalive.stop', err);
      }
    },

    async keepaliveStatus() {
      try {
        const res = await BackgroundKeepalive.isRunning();
        this.print('保活状态', res);
      } catch (err) {
        this.error('BackgroundKeepalive.isRunning', err);
      }
    },

    async keepaliveCapabilities() {
      try {
        const res = await BackgroundKeepalive.getCapabilities();
        this.print('保活能力矩阵', res);
      } catch (err) {
        this.error('BackgroundKeepalive.getCapabilities', err);
      }
    },

    async keepaliveBattery() {
      try {
        const [ignored, requested] = await Promise.all([
          BackgroundKeepalive.isBatteryOptimizationIgnored(),
          BackgroundKeepalive.requestBatteryOptimizationExemption(),
        ]);
        this.print('电池优化豁免', { ignored, requested });
      } catch (err) {
        this.error('batteryOptimization', err);
      }
    },

    async keepaliveWatchExpired() {
      try {
        // iOS backgroundTask 到期事件；挂起期间产生的会在回到前台时补发（deliveredAfterResume:true）
        const handle = await BackgroundKeepalive.addListener('keepaliveExpired', (event) => {
          this.print('后台任务到期事件', event);
        });
        this.print('已监听 keepaliveExpired', {
          note: 'iOS：让 App 进后台待 30 秒以上（或等系统挂起）再回前台看这里；Android 不会触发该事件。',
        });
        this.keepaliveExpiredHandle = handle;
      } catch (err) {
        this.error('addListener(keepaliveExpired)', err);
      }
    },

    // ---------------- LiveUpdate ----------------

    async liveUpdateState() {
      try {
        const [state, config] = await Promise.all([LiveUpdate.getState(), LiveUpdate.getConfig()]);
        this.print('热更新状态', { state, config });
      } catch (err) {
        this.error('LiveUpdate.getState', err);
      }
    },

    async liveUpdateVerify() {
      try {
        const [ok, tampered, badSha] = await Promise.all([
          LiveUpdate.verifyBundle({
            zipBase64: LIVE_UPDATE_FIXTURE.zipBase64,
            sha256: LIVE_UPDATE_FIXTURE.sha256,
            signature: LIVE_UPDATE_FIXTURE.signatureBase64,
            publicKey: LIVE_UPDATE_FIXTURE.publicKeyPem,
          }),
          LiveUpdate.verifyBundle({
            zipBase64: LIVE_UPDATE_FIXTURE.zipBase64,
            sha256: LIVE_UPDATE_FIXTURE.sha256,
            signature: LIVE_UPDATE_FIXTURE.tamperedSignatureBase64,
            publicKey: LIVE_UPDATE_FIXTURE.publicKeyPem,
          }),
          LiveUpdate.verifyBundle({ zipBase64: LIVE_UPDATE_FIXTURE.zipBase64, sha256: 'deadbeef' }),
        ]);
        this.print('离线自检', { ok, tampered, badSha });
      } catch (err) {
        this.error('LiveUpdate.verifyBundle', err);
      }
    },

    async liveUpdateConfigure() {
      try {
        const res = await LiveUpdate.configure({
          serverUrl: 'https://updates.example.com/testionic',
          publicKey: LIVE_UPDATE_FIXTURE.publicKeyPem,
          channel: 'production',
          allowUnsigned: false,
        });
        this.print('配置热更新后端', res);
      } catch (err) {
        this.error('LiveUpdate.configure', err);
      }
    },

    async liveUpdateCheck() {
      try {
        const res = await LiveUpdate.checkForUpdate();
        this.print('检查更新', res);
      } catch (err) {
        this.error('LiveUpdate.checkForUpdate', err);
      }
    },

    async liveUpdateRollback() {
      try {
        const res = await LiveUpdate.rollback();
        this.print('回滚', res);
      } catch (err) {
        this.error('LiveUpdate.rollback', err);
      }
    },

    async liveUpdateReset() {
      try {
        const res = await LiveUpdate.reset();
        this.print('清空 OTA 包', res);
      } catch (err) {
        this.error('LiveUpdate.reset', err);
      }
    },

    async liveUpdateReload() {
      try {
        await LiveUpdate.reload();
      } catch (err) {
        this.error('LiveUpdate.reload', err);
      }
    },

    async runEcho() {
      try {
        const res = await NativeBasics.echo({ value: `hello from ${this.platform}` });
        this.print('echo 成功', res);
      } catch (err) {
        this.error('echo', err);
      }
    },

    async runToast() {
      try {
        await NativeBasics.showToast({ text: '来自原生 Toast 的问候', duration: 'short' });
        this.print('showToast 成功', { text: '来自原生 Toast 的问候' });
      } catch (err) {
        this.error('showToast', err);
      }
    },

    async loadDeviceInfo() {
      try {
        const info = await NativeBasics.getDeviceInfo();
        this.print('getDeviceInfo 成功', info);
      } catch (err) {
        this.error('getDeviceInfo', err);
      }
    },

    async applyColor(color) {
      try {
        const res = await NativeStatusBar.setBackgroundColor({ color });
        this.print(`setBackgroundColor ${color}`, res);
      } catch (err) {
        this.error('setBackgroundColor', err);
      }
    },

    async applyStyle(style) {
      try {
        await NativeStatusBar.setStyle({ style });
        const info = await NativeStatusBar.getInfo();
        this.print(`setStyle ${style}`, info);
      } catch (err) {
        this.error('setStyle', err);
      }
    },

    async loadStatusBarInfo() {
      try {
        const info = await NativeStatusBar.getInfo();
        this.print('getInfo', info);
      } catch (err) {
        this.error('getInfo', err);
      }
    },

    async applyTheme(theme) {
      try {
        const info = await SetForceDark.setTheme({ theme });
        this.print(`setTheme ${theme}`, {
          ...info,
          dataTheme: document.documentElement.getAttribute('data-theme'),
          prefersDark: window.matchMedia('(prefers-color-scheme: dark)').matches,
        });
      } catch (err) {
        this.error('SetForceDark.setTheme', err);
      }
    },

    async toggleForceDark(enabled) {
      try {
        await SetForceDark.setForceDark({ enabled });
        const info = await SetForceDark.getInfo();
        this.print(`setForceDark ${enabled}`, info);
      } catch (err) {
        this.error('SetForceDark.setForceDark', err);
      }
    },

    async loadDarkInfo() {
      try {
        const info = await SetForceDark.getInfo();
        this.print('SetForceDark.getInfo', {
          ...info,
          dataTheme: document.documentElement.getAttribute('data-theme'),
          prefersDark: window.matchMedia('(prefers-color-scheme: dark)').matches,
        });
      } catch (err) {
        this.error('SetForceDark.getInfo', err);
      }
    },

    async loadSystemInfo() {
      try {
        const [screen, viewport, safeArea, statusBar, navigationBar, cutout, system, webView, memory, storage, battery, network, app] = await Promise.all([
          SystemInfo.getScreenInfo(),
          SystemInfo.getViewport(),
          SystemInfo.getSafeAreaInsets(),
          SystemInfo.getStatusBarInfo(),
          SystemInfo.getNavigationBarInfo(),
          SystemInfo.getCutoutInfo(),
          SystemInfo.getSystemInfo(),
          SystemInfo.getWebViewInfo(),
          SystemInfo.getMemoryInfo(),
          SystemInfo.getStorageInfo(),
          SystemInfo.getBatteryInfo(),
          SystemInfo.getNetworkInfo(),
          SystemInfo.getAppInfo(),
        ]);
        this.print('SystemInfo 成功', {
          screen, viewport, safeArea, statusBar, navigationBar, cutout,
          system, webView, memory, storage, battery, network, app,
        });
      } catch (err) {
        this.error('SystemInfo', err);
      }
    },

    async fullscreenEnter() {
      try {
        const state = await Fullscreen.enable();
        this.print('Fullscreen.enable 成功', state);
      } catch (err) {
        this.error('Fullscreen.enable', err);
      }
    },

    async fullscreenExit() {
      try {
        const state = await Fullscreen.disable();
        this.print('Fullscreen.disable 成功', state);
      } catch (err) {
        this.error('Fullscreen.disable', err);
      }
    },

    async fullscreenToggle() {
      try {
        const state = await Fullscreen.toggle();
        this.print('Fullscreen.toggle 成功', state);
      } catch (err) {
        this.error('Fullscreen.toggle', err);
      }
    },

    async backButtonEnable() {
      await BackButton.enable();
      if (!this.backButtonHandle) {
        this.backButtonHandle = await BackButton.addListener('backButton', (event) => {
          this.backButtonEvents += 1;
          this.print('backButton 事件', { canGoBack: event.canGoBack, total: this.backButtonEvents });
          // 事件只负责通知；路由后退由 JS 自己决定
          if (window.history.length > 1) this.$router.back();
        });
      }
      const state = await BackButton.isEnabled();
      this.backButtonEnabled = state.enabled;
      this.print('BackButton.enable', state);
    },

    async backButtonDisable() {
      const state = await BackButton.disable();
      this.backButtonEnabled = state.enabled;
      this.print('BackButton.disable', state);
    },

    async backButtonState() {
      const enabled = await BackButton.isEnabled();
      const canGoBack = await BackButton.canGoBack();
      this.backButtonEnabled = enabled.enabled;
      this.print('BackButton 状态', { enabled, canGoBack });
    },

    async backButtonCanGoBack() {
      this.print('BackButton.canGoBack', await BackButton.canGoBack());
    },

    async backButtonGoBack() {
      this.print('BackButton.goBack', await BackButton.goBack());
    },

    async backButtonMinimize() {
      await BackButton.minimizeApp();
      this.print('BackButton.minimizeApp', { ok: true });
    },
    async loadFullscreenState() {
      try {
        const state = await Fullscreen.isFullscreen();
        this.print('Fullscreen.isFullscreen 成功', state);
      } catch (err) {
        this.error('Fullscreen.isFullscreen', err);
      }
    },

    async startFullscreenListen() {
      try {
        if (this.fullscreenHandle) {
          this.print('Fullscreen 监听', { status: '已在监听中，忽略重复开始' });
          return;
        }
        this.fullscreenHandle = await Fullscreen.addListener('fullscreenChanged', (state) => {
          this.print('fullscreenChanged 事件', state);
        });
        this.print('Fullscreen 监听已开始', { listening: true });
      } catch (err) {
        this.error('Fullscreen.addListener', err);
      }
    },

    async stopFullscreenListen() {
      try {
        if (!this.fullscreenHandle) {
          this.print('Fullscreen 监听', { status: '当前没有监听' });
          return;
        }
        await this.fullscreenHandle.remove();
        this.fullscreenHandle = null;
        this.print('Fullscreen 监听已取消', { listening: false });
      } catch (err) {
        this.error('Fullscreen.removeListener', err);
      }
    },

    async lockLandscape() {
      try {
        const state = await Rotation.lock({ orientation: 'landscape' });
        this.print('Rotation.lock(landscape) 成功', state);
      } catch (err) {
        this.error('Rotation.lock', err);
      }
    },

    async lockPortrait() {
      try {
        const state = await Rotation.lock({ orientation: 'portrait' });
        this.print('Rotation.lock(portrait) 成功', state);
      } catch (err) {
        this.error('Rotation.lock', err);
      }
    },

    async unlockRotation() {
      try {
        const state = await Rotation.unlock();
        this.print('Rotation.unlock 成功', state);
      } catch (err) {
        this.error('Rotation.unlock', err);
      }
    },

    async loadRotationLock() {
      try {
        const state = await Rotation.getLock();
        this.print('Rotation.getLock 成功', state);
      } catch (err) {
        this.error('Rotation.getLock', err);
      }
    },

    async enableKeyboardAvoid() {
      try {
        const state = await KeyboardAvoiding.enable();
        this.print('KeyboardAvoiding.enable 成功', state);
      } catch (err) {
        this.error('KeyboardAvoiding.enable', err);
      }
    },

    async disableKeyboardAvoid() {
      try {
        const state = await KeyboardAvoiding.disable();
        this.print('KeyboardAvoiding.disable 成功', state);
      } catch (err) {
        this.error('KeyboardAvoiding.disable', err);
      }
    },

    async loadKeyboardState() {
      try {
        const state = await KeyboardAvoiding.getState();
        this.print('KeyboardAvoiding.getState 成功', state);
      } catch (err) {
        this.error('KeyboardAvoiding.getState', err);
      }
    },

    async startKeyboardListen() {
      try {
        if (this.keyboardHandle) {
          this.print('KeyboardAvoiding 监听', { status: '已在监听中，忽略重复开始' });
          return;
        }
        this.keyboardHandle = await KeyboardAvoiding.addListener('keyboardChanged', (state) => {
          this.print('keyboardChanged 事件', state);
        });
        this.print('KeyboardAvoiding 监听已开始', { listening: true });
      } catch (err) {
        this.error('KeyboardAvoiding.addListener', err);
      }
    },

    async stopKeyboardListen() {
      try {
        if (!this.keyboardHandle) {
          this.print('KeyboardAvoiding 监听', { status: '当前没有监听' });
          return;
        }
        await this.keyboardHandle.remove();
        this.keyboardHandle = null;
        this.print('KeyboardAvoiding 监听已停止', { listening: false });
      } catch (err) {
        this.error('KeyboardAvoiding.removeListener', err);
      }
    },

    async pickFiles() {
      try {
        const result = await NativeFiles.pickFiles({ multiple: true });
        this.print('NativeFiles.pickFiles 成功', result);
      } catch (err) {
        this.error('NativeFiles.pickFiles', err);
      }
    },

    async pickFolders() {
      try {
        const result = await NativeFiles.pickFolders();
        this.print('NativeFiles.pickFolders 成功', result);
      } catch (err) {
        this.error('NativeFiles.pickFolders', err);
      }
    },

    async probeNativeFiles() {
      try {
        const { dir } = await this.nativeFilesSelfTest();
        this.print('NativeFiles 自检成功', dir);
      } catch (err) {
        this.error('NativeFiles 自检', err);
      }
    },

    /**
     * path-based 全链路自检：在 App 私有目录里建目录 → 写 → 读 → info → 列目录 → 重命名 → 删除。
     * 不依赖系统选择器，可被 autotest 调用。
     */
    async nativeFilesSelfTest() {
      // 逐个尝试拿一个可写目录：某个 API 失败/返回 null 不影响后面的尝试
      // （也顺便验证"拆分后的单条路径 API"这个设计）
      let base = null;
      let baseSource = null;
      const candidates = ['getAppExternalFilesDir', 'getAppFilesDir', 'getAppDocumentsDir'];
      for (const name of candidates) {
        try {
          const result = await NativeFiles[name]();
          if (result && result.path) {
            base = result.path;
            baseSource = name;
            break;
          }
        } catch {
          // 忽略，继续试下一个
        }
      }
      if (!base) {
        throw new Error('no writable app directory available');
      }
      const root = `${base}/nf-selftest`;
      const file = `${root}/hello.txt`;
      const content = `hello from native-files ${Date.now()}`;

      await NativeFiles.createFolder({ path: root });
      const write = await NativeFiles.writeFile({
        path: file,
        base64: btoa(content),
        mode: 'overwrite',
      });
      const read = await NativeFiles.readFile({ path: file });
      const contentOk = atob(read.base64) === content;
      const info = await NativeFiles.getInfo({ path: file });
      const list = await NativeFiles.listFolder({ path: root });
      const renamed = await NativeFiles.renameFolder({ path: root, newName: 'nf-selftest2' });
      const newFile = `${renamed.path}/hello.txt`;
      const infoAfterRename = await NativeFiles.getInfo({ path: newFile });
      await NativeFiles.deleteFile({ path: newFile });
      await NativeFiles.deleteFolder({ path: renamed.path, recursive: true });
      const infoAfterDelete = await NativeFiles.getInfo({ path: newFile });

      return {
        dir: {
          base,
          baseSource,
          writeBytes: write.bytes,
          readBytes: read.bytes,
          contentOk,
          infoSize: info.size,
          listCount: list.entries.length,
          renamedPath: renamed.path,
          infoAfterRenameExists: infoAfterRename.exists,
          infoAfterDeleteExists: infoAfterDelete.exists,
        },
      };
    },

    // ================================================================ 文件 URL（convertFileSrc）

    /**
     * 准备两个测试文件（文本 + 1x1 PNG），放在"公共 Documents"（拿不到就退回 App 文档目录）。
     * 返回真实绝对路径，供 convertFileSrc 转换。
     */
    // ================================================================ CppBridge（C/C++ 模板）

    async cppCoreInfo() {
      try {
        const info = await CppBridge.getCoreInfo();
        this.print('CppBridge.getCoreInfo', info);
      } catch (err) {
        this.error('CppBridge.getCoreInfo', err);
      }
    },

    async cppAdd() {
      try {
        const result = await CppBridge.add({ a: 7, b: 35 });
        this.print('CppBridge.add（C++）', result);
      } catch (err) {
        this.error('CppBridge.add', err);
      }
    },

    async cppCAdd() {
      try {
        const result = await CppBridge.cAdd({ a: 7, b: 35 });
        this.print('CppBridge.cAdd（纯 C）', result);
      } catch (err) {
        this.error('CppBridge.cAdd', err);
      }
    },

    async cppCStrlen() {
      try {
        const result = await CppBridge.cStrlen({ text: 'hello 中文' });
        this.print('CppBridge.cStrlen（纯 C）', result);
      } catch (err) {
        this.error('CppBridge.cStrlen', err);
      }
    },

    /**
     * 内存块自检：alloc → fill(3) → sum → stats → free。
     * 4MB / 4 字节 = 1048576 个 int32，每个值 3 → sum 应为 3145728。
     */
    async cppBufferRun(size, value) {
      const started = performance.now();
      const buffer = await CppBridge.allocBuffer({ size });
      let fillMs = 0;
      let sumMs = 0;
      let sum = null;
      let statsWhileHeld = null;
      let freed = null;
      let statsAfter = null;
      try {
        const fillStarted = performance.now();
        await CppBridge.fillBuffer({ handle: buffer.handle, value });
        fillMs = Math.round((performance.now() - fillStarted) * 100) / 100;

        const sumStarted = performance.now();
        sum = (await CppBridge.sumBuffer({ handle: buffer.handle })).sum;
        sumMs = Math.round((performance.now() - sumStarted) * 100) / 100;

        statsWhileHeld = await CppBridge.getBufferStats();
      } finally {
        // 兜底：即使上面抛错也把句柄释放掉，避免泄漏
        freed = await CppBridge.freeBuffer({ handle: buffer.handle }).catch(() => null);
        statsAfter = await CppBridge.getBufferStats().catch(() => null);
      }
      return {
        size: buffer.size,
        handle: String(buffer.handle),
        value,
        sum,
        fillMs,
        sumMs,
        statsWhileHeld,
        freed,
        statsAfter,
        totalMs: Math.round((performance.now() - started) * 100) / 100,
      };
    },

    async cppBufferSelfTest() {
      try {
        const result = await this.cppBufferRun(4 * 1024 * 1024, 3);
        this.print('CppBridge 内存块自检（4MB）', result);
      } catch (err) {
        this.error('CppBridge 内存块自检', err);
      }
    },

    async cppBufferBigTest() {
      try {
        const result = await this.cppBufferRun(64 * 1024 * 1024, 1);
        this.print('CppBridge 64MB 计时', result);
      } catch (err) {
        this.error('CppBridge 64MB 计时', err);
      }
    },

    async cppBufferStats() {
      try {
        const stats = await CppBridge.getBufferStats();
        this.print('CppBridge 缓冲统计（count>0 说明有句柄没释放）', stats);
      } catch (err) {
        this.error('CppBridge 缓冲统计', err);
      }
    },

    async urlTestFiles() {
      const shared = await NativeFiles.getSharedDocumentsDir();
      let base = shared.path;
      if (!base) {
        const appDocs = await NativeFiles.getAppDocumentsDir();
        base = appDocs.path;
      }
      if (!base) {
        throw new Error('no writable docs directory');
      }
      await NativeFiles.createFolder({ path: base });

      const txtPath = `${base}/nf-url-test.txt`;
      const pngPath = `${base}/nf-url-test.png`;
      const jsPath = `${base}/nf-url-test.js`;

      await NativeFiles.writeFile({
        path: txtPath,
        base64: btoa('hello-from-file-url-0123456789'),
        mode: 'overwrite',
      });
      // 1x1 红色 PNG
      const pngBase64 =
        'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==';
      await NativeFiles.writeFile({ path: pngPath, base64: pngBase64, mode: 'overwrite' });
      await NativeFiles.writeFile({
        path: jsPath,
        base64: btoa("window.__nfUrlScriptLoaded = 'yes';"),
        mode: 'overwrite',
      });

      return { base, txtPath, pngPath, jsPath };
    },

    async urlSchemeFetch() {
      try {
        const { txtPath } = await this.urlTestFiles();
        const url = Capacitor.convertFileSrc(txtPath);
        const res = await fetch(url);
        const text = await res.text();
        this.print('文件 URL fetch 成功', {
          url,
          status: res.status,
          contentType: res.headers.get('Content-Type'),
          contentLength: res.headers.get('Content-Length'),
          acceptRanges: res.headers.get('Accept-Ranges'),
          body: text,
        });
      } catch (err) {
        this.error('文件 URL fetch', err);
      }
    },

    async urlSchemeRange() {
      try {
        const { txtPath } = await this.urlTestFiles();
        const url = Capacitor.convertFileSrc(txtPath);
        const res = await fetch(url, { headers: { Range: 'bytes=6-17' } });
        const text = await res.text();
        this.print('文件 URL Range 请求', {
          status: res.status,
          contentRange: res.headers.get('Content-Range'),
          body: text,
        });
      } catch (err) {
        this.error('文件 URL Range', err);
      }
    },

    async urlSchemeImage() {
      try {
        const { pngPath } = await this.urlTestFiles();
        const url = Capacitor.convertFileSrc(pngPath);
        const loaded = await new Promise((resolve) => {
          const img = new Image();
          img.onload = () => resolve({ ok: true, width: img.naturalWidth, height: img.naturalHeight });
          img.onerror = () => resolve({ ok: false });
          img.src = url;
        });
        this.urlPreview = url;
        this.print('文件 URL 图片加载', { url, ...loaded });
      } catch (err) {
        this.error('文件 URL 图片', err);
      }
    },

    async urlSchemeScript() {
      try {
        const { jsPath } = await this.urlTestFiles();
        const url = Capacitor.convertFileSrc(jsPath);
        delete window.__nfUrlScriptLoaded;
        const loaded = await new Promise((resolve) => {
          const script = document.createElement('script');
          script.src = url;
          script.onload = () => resolve(true);
          script.onerror = () => resolve(false);
          document.head.appendChild(script);
        });
        this.print('文件 URL 动态 script', { url, loaded, marker: window.__nfUrlScriptLoaded });
      } catch (err) {
        this.error('文件 URL script', err);
      }
    },

    /** 一键自检：给按钮和 autotest 共用。 */
    async urlSchemeSelfTest() {
      const { base, txtPath, pngPath, jsPath } = await this.urlTestFiles();
      const txtUrl = Capacitor.convertFileSrc(txtPath);
      const pngUrl = Capacitor.convertFileSrc(pngPath);
      const jsUrl = Capacitor.convertFileSrc(jsPath);

      const plain = await fetch(txtUrl);
      const plainText = await plain.text();

      const range = await fetch(txtUrl, { headers: { Range: 'bytes=6-17' } });
      const rangeText = await range.text();

      const image = await new Promise((resolve) => {
        const img = new Image();
        img.onload = () => resolve({ ok: true, width: img.naturalWidth, height: img.naturalHeight });
        img.onerror = () => resolve({ ok: false });
        img.src = pngUrl;
      });

      delete window.__nfUrlScriptLoaded;
      const scriptLoaded = await new Promise((resolve) => {
        const script = document.createElement('script');
        script.src = jsUrl;
        script.onload = () => resolve(true);
        script.onerror = () => resolve(false);
        document.head.appendChild(script);
      });

      return {
        base,
        txtUrl,
        fetchOk: plain.status === 200 && plainText === 'hello-from-file-url-0123456789',
        fetchStatus: plain.status,
        contentType: plain.headers.get('Content-Type'),
        acceptRanges: plain.headers.get('Accept-Ranges'),
        rangeStatus: range.status,
        rangeContentRange: range.headers.get('Content-Range'),
        rangeOk: rangeText === plainText.slice(6, 18),
        rangeBody: rangeText,
        // Capacitor 8.6.0 的内置 Range 实现有 bug：Content-Range 写对了，但正文
        // 会把 start 之后的内容全部发回来（忽略 end）。这里如实记录，避免误判。
        rangeEndIgnored: rangeText.length > 12,
        imageOk: image.ok,
        imageWidth: image.width || 0,
        scriptOk: scriptLoaded === true && window.__nfUrlScriptLoaded === 'yes',
      };
    },

    async urlSchemeAll() {
      try {
        const result = await this.urlSchemeSelfTest();
        this.print('文件 URL 一键自检', result);
      } catch (err) {
        this.error('文件 URL 自检', err);
      }
    },

    async urlSchemeCleanup() {
      try {
        const { base } = await this.urlTestFiles();
        for (const name of ['nf-url-test.txt', 'nf-url-test.png', 'nf-url-test.js']) {
          await NativeFiles.deleteFile({ path: `${base}/${name}` }).catch(() => {});
        }
        this.urlPreview = '';
        this.print('文件 URL 测试文件已清理', { base });
      } catch (err) {
        this.error('文件 URL 清理', err);
      }
    },

    async loadAppDirectories() {
      try {
        // 逐个调用：某个路径取不到（比如 iOS 没有 downloads）不会影响其它调用
        const names = [
          'getAppFilesDir',
          'getAppCacheDir',
          'getAppTempDir',
          'getAppExternalFilesDir',
          'getAppExternalCacheDir',
          'getAppDocumentsDir',
          'getSharedStorageDir',
          'getDownloadsDir',
          'getSharedDocumentsDir',
          'getPicturesDir',
          'getDcimDir',
          'getMoviesDir',
          'getMusicDir',
          'getAlarmsDir',
          'getNotificationsDir',
          'getPodcastsDir',
          'getRingtonesDir',
          'getAppDataDir',
          'getAppExternalRootDir',
          'getNativeLibDir',
          'getLibraryDir',
          'getIcloudDocumentsDir',
          'getAppInstallPath',
        ];
        const out = {};
        for (const name of names) {
          try {
            const result = await NativeFiles[name]();
            out[name] = result && result.path ? result.path : `null (${(result && result.reason) || 'n/a'})`;
          } catch (err) {
            out[name] = `ERROR: ${String((err && err.message) || err)}`;
          }
        }
        this.print('NativeFiles 路径一览（逐个 API 查询）', out);
      } catch (err) {
        this.error('NativeFiles 路径一览', err);
      }
    },

    async checkAllFilesAccess() {
      try {
        const result = await NativeFiles.checkAllFilesAccess();
        this.print('NativeFiles.checkAllFilesAccess 成功', result);
      } catch (err) {
        this.error('NativeFiles.checkAllFilesAccess', err);
      }
    },

    async requestAllFilesAccess() {
      try {
        const result = await NativeFiles.requestAllFilesAccess();
        this.print('NativeFiles.requestAllFilesAccess 成功', result);
      } catch (err) {
        this.error('NativeFiles.requestAllFilesAccess', err);
      }
    },

    async loadForegroundState() {
      try {
        const state = await ForegroundState.getState();
        this.print('ForegroundState.getState 成功', state);
      } catch (err) {
        this.error('ForegroundState.getState', err);
      }
    },

    async startForegroundStateListen() {
      try {
        if (this.foregroundStateHandle) {
          this.print('ForegroundState 监听', { status: '已在监听中，忽略重复开始' });
          return;
        }
        this.foregroundStateHandle = await ForegroundState.addListener('stateChanged', (state) => {
          this.print('stateChanged 事件', state);
        });
        this.print('ForegroundState 监听已开始', { listening: true });
      } catch (err) {
        this.error('ForegroundState.addListener', err);
      }
    },

    async stopForegroundStateListen() {
      try {
        if (!this.foregroundStateHandle) {
          this.print('ForegroundState 监听', { status: '当前没有监听' });
          return;
        }
        await this.foregroundStateHandle.remove();
        this.foregroundStateHandle = null;
        this.print('ForegroundState 监听已停止', { listening: false });
      } catch (err) {
        this.error('ForegroundState.removeListener', err);
      }
    },

    async ensureHttp() {
      const info = await DataChannel.getHttpInfo();
      if (info.running) {
        return info;
      }
      return await DataChannel.startHttp();
    },

    async ensureWs() {
      const info = await DataChannel.getWsInfo();
      if (info.running) {
        return info;
      }
      return await DataChannel.startWebSocket();
    },

    async refreshDataChannelInfo() {
      const [http, webSocket] = await Promise.all([
        DataChannel.getHttpInfo(),
        DataChannel.getWsInfo(),
      ]);
      this.dataChannelInfo = { http, webSocket };
      return this.dataChannelInfo;
    },

    async startHttpServer() {
      try {
        const info = await DataChannel.startHttp();
        await this.refreshDataChannelInfo();
        this.print('DataChannel.startHttp 成功', info);
      } catch (err) {
        this.error('DataChannel.startHttp', err);
      }
    },

    async stopHttpServer() {
      try {
        const info = await DataChannel.stopHttp();
        await this.refreshDataChannelInfo();
        this.print('DataChannel.stopHttp 成功', info);
      } catch (err) {
        this.error('DataChannel.stopHttp', err);
      }
    },

    async startWsServer() {
      try {
        const info = await DataChannel.startWebSocket();
        await this.refreshDataChannelInfo();
        this.print('DataChannel.startWebSocket 成功', info);
      } catch (err) {
        this.error('DataChannel.startWebSocket', err);
      }
    },

    async stopWsServer() {
      try {
        const info = await DataChannel.stopWebSocket();
        await this.refreshDataChannelInfo();
        this.print('DataChannel.stopWebSocket 成功', info);
      } catch (err) {
        this.error('DataChannel.stopWebSocket', err);
      }
    },

    async loadDataChannelInfo() {
      try {
        await this.refreshDataChannelInfo();
        this.print('DataChannel 读取信息成功', this.dataChannelInfo);
      } catch (err) {
        this.error('DataChannel 读取信息', err);
      }
    },

    async revokeAllDataOtps() {
      try {
        const result = await DataChannel.revokeAllOtps();
        this.print('DataChannel.revokeAllOtps 成功', result);
      } catch (err) {
        this.error('DataChannel.revokeAllOtps', err);
      }
    },

    async dataChannelUpload() {
      try {
        const http = await this.ensureHttp();
        const sizeMB = 10;
        const path = `test/upload-${sizeMB}mb.bin`;
        const bytes = new Uint8Array(sizeMB * 1024 * 1024);
        // 填充部分随机内容（避免全零被压缩/优化，同时保持生成速度）
        const filler = new Uint8Array(65536);
        crypto.getRandomValues(filler);
        for (let offset = 0; offset < bytes.length; offset += filler.length) {
          bytes.set(filler.subarray(0, Math.min(filler.length, bytes.length - offset)), offset);
        }
        // 写操作：通过桥拿一次性 OTP（抓包拿不到生成过程）
        const otp = await DataChannel.createHttpOtp({ scope: 'write', path });
        const startedAt = performance.now();
        const res = await fetch(`${http.baseUrl}/upload?path=${path}`, {
          method: 'PUT',
          headers: {
            Authorization: `OTP ${otp.otp}`,
            'Content-Type': 'application/octet-stream',
          },
          body: bytes,
        });
        const json = await res.json();
        const elapsedMs = performance.now() - startedAt;
        this.print('DataChannel 上传完成', {
          status: res.status,
          uploadedBytes: json.bytes,
          storedSize: json.size,
          elapsedMs: Math.round(elapsedMs),
          speedMBps: Math.round(((sizeMB * 1000) / Math.max(1, elapsedMs)) * 100) / 100,
        });
      } catch (err) {
        this.error('DataChannel 上传', err);
      }
    },

    async dataChannelUploadChunked() {
      try {
        const http = await this.ensureHttp();
        const totalMB = 100;
        const chunkMB = 8;
        const chunkSize = chunkMB * 1024 * 1024;
        const totalBytes = totalMB * 1024 * 1024;
        const path = 'test/100mb-resumable.bin';
        // 复用同一个缓冲区：JS 侧内存恒定（这是分块上传的核心优势）
        if (!this.dcChunkBuffer || this.dcChunkBuffer.byteLength !== chunkSize) {
          this.dcChunkBuffer = new Uint8Array(chunkSize);
          crypto.getRandomValues(this.dcChunkBuffer.subarray(0, 65536));
        }
        const startedAt = performance.now();

        // 1) 查询已有进度：上次中断留下的 .part 会自动续传
        const statusOtp = await DataChannel.createHttpOtp({ scope: 'write', path });
        const status = await (
          await fetch(`${http.baseUrl}/upload?path=${path}&status=1&otp=${statusOtp.otp}`)
        ).json();
        let uploaded = status.partExists && status.partSize > 0 && status.partSize < totalBytes ? status.partSize : 0;
        const resumedFrom = uploaded;

        // 2) 按 offset 逐块上传（每块一个 write OTP）
        let chunks = 0;
        while (uploaded < totalBytes) {
          const size = Math.min(chunkSize, totalBytes - uploaded);
          const otp = await DataChannel.createHttpOtp({ scope: 'write', path });
          const res = await fetch(
            `${http.baseUrl}/upload?path=${path}&offset=${uploaded}&total=${totalBytes}`,
            {
              method: 'PUT',
              headers: { Authorization: `OTP ${otp.otp}` },
              body: this.dcChunkBuffer.subarray(0, size),
            },
          );
          if (!res.ok) {
            const err = await res.json().catch(() => ({}));
            throw new Error(`chunk@${uploaded} failed: HTTP ${res.status} ${err.code || ''} ${err.error || ''}`);
          }
          const json = await res.json();
          uploaded = json.partSize;
          chunks++;
        }

        // 3) finalize：校验总长度后原子落地（可选 &sha256=）
        const finOtp = await DataChannel.createHttpOtp({ scope: 'write', path });
        const finRes = await fetch(`${http.baseUrl}/upload?path=${path}&finalize=1&total=${totalBytes}`, {
          method: 'POST',
          headers: { Authorization: `OTP ${finOtp.otp}` },
        });
        const fin = await finRes.json();
        if (!finRes.ok) {
          throw new Error(`finalize failed: HTTP ${finRes.status} ${fin.code} ${fin.error}`);
        }
        const elapsedMs = performance.now() - startedAt;
        this.print('DataChannel 分块上传完成', {
          size: fin.size,
          chunks,
          chunkMB,
          resumedFrom,
          elapsedMs: Math.round(elapsedMs),
          speedMBps: Math.round(((totalMB * 1000) / Math.max(1, elapsedMs)) * 100) / 100,
        });
      } catch (err) {
        this.error('DataChannel 分块上传', err);
      }
    },

    async dataChannelUploadFile() {
      try {
        const file = this.$refs.dcFileInput && this.$refs.dcFileInput.files && this.$refs.dcFileInput.files[0];
        if (!file) {
          throw new Error('请先选择一个文件');
        }
        const http = await this.ensureHttp();
        const path = `test/${encodeURIComponent(file.name)}`;
        const otp = await DataChannel.createHttpOtp({ scope: 'write', path });
        const startedAt = performance.now();
        const res = await fetch(`${http.baseUrl}/upload?path=${path}`, {
          method: 'PUT',
          headers: { Authorization: `OTP ${otp.otp}` },
          body: file,
        });
        const json = await res.json();
        const elapsedMs = performance.now() - startedAt;
        this.print('DataChannel 上传文件完成', {
          name: file.name,
          fileSize: file.size,
          uploadedBytes: json.bytes,
          elapsedMs: Math.round(elapsedMs),
          speedMBps: Math.round(((file.size / 1024 / 1024 / Math.max(1, elapsedMs)) * 1000) * 100) / 100,
        });
      } catch (err) {
        this.error('DataChannel 上传文件', err);
      }
    },

    async dataChannelWebSocket() {
      try {
        const wsInfo = await this.ensureWs();
        const size = 1024 * 1024;
        const payload = new Uint8Array(size);
        // 注意：crypto.getRandomValues 单次上限 65536 字节，不能一次填充 1MB
        const filler = new Uint8Array(65536);
        crypto.getRandomValues(filler);
        for (let offset = 0; offset < size; offset += filler.length) {
          payload.set(filler.subarray(0, Math.min(filler.length, size - offset)), offset);
        }
        // 建连：一次性 WS OTP，通过子协议传递（不进 URL）
        const handshakeOtp = await DataChannel.createWsOtp();
        // 发送侧：批量取 4 个 OTP，避免每条消息一次桥调用
        const pool = await createWsOtpPool(4);
        const startedAt = performance.now();
        const result = await new Promise((resolve, reject) => {
          const ws = new WebSocket(wsInfo.wsUrl, [`otp.${handshakeOtp.otp}`]);
          ws.binaryType = 'arraybuffer';
          const timer = setTimeout(() => {
            try {
              ws.close();
            } catch (ignored) {
              // 忽略
            }
            reject(new Error('WebSocket 回显超时（15s）'));
          }, 15000);
          ws.onopen = () => {
            try {
              // 同步拼包（OTP 来自预取池，无桥往返）
              ws.send(encodeWsMessageWithOtp(pool.take(), payload));
            } catch (err) {
              clearTimeout(timer);
              reject(err);
            }
          };
          ws.onmessage = async (event) => {
            clearTimeout(timer);
            try {
              // 每条消息：解析 + validateAndConsumeOTP 校验
              const decoded = await decodeWsMessage(event.data);
              try {
                ws.close();
              } catch (ignored) {
                // 忽略
              }
              if (!decoded.ok) {
                reject(new Error(`消息校验失败: ${decoded.error}`));
                return;
              }
              const received = new Uint8Array(decoded.payload);
              resolve({
                sentBytes: size,
                receivedBytes: received.byteLength,
                sameLength: received.byteLength === size,
                sameHead: received[0] === payload[0],
                sameTail: received[size - 1] === payload[size - 1],
                roundTripMs: Math.round(performance.now() - startedAt),
              });
            } catch (err) {
              reject(err);
            }
          };
          ws.onerror = () => {
            clearTimeout(timer);
            reject(new Error('WebSocket 连接错误'));
          };
        });
        this.print('DataChannel WebSocket 回显完成', result);
      } catch (err) {
        this.error('DataChannel WebSocket', err);
      }
    },

    async startWithCustomRoot() {
      try {
        await DataChannel.stopHttp();
        const target =
          Capacitor.getPlatform() === 'ios'
            ? 'customData'
            : '/sdcard/Android/data/com.myapp.testionic/files/customData';
        const info = await DataChannel.startHttp({ rootDir: target });
        await this.refreshDataChannelInfo();
        this.print('DataChannel 自定义目录启动成功', info);
      } catch (err) {
        this.error('DataChannel 自定义目录启动', err);
      }
    },

    async dataChannelDownload() {
      try {
        const http = await this.ensureHttp();
        const path = 'test/upload-10mb.bin';
        // 读操作：一次性 OTP（媒体场景可用 reusable + 播放完 revoke）
        const otp = await DataChannel.createHttpOtp({ scope: 'read', path });
        const startedAt = performance.now();
        const res = await fetch(`${http.baseUrl}/download?path=${path}&otp=${otp.otp}`);
        if (!res.ok) {
          throw new Error(`download failed: HTTP ${res.status} ${await res.text()}`);
        }
        const buffer = await res.arrayBuffer();
        const elapsedMs = performance.now() - startedAt;
        this.print('DataChannel 下载完成', {
          status: res.status,
          bytes: buffer.byteLength,
          elapsedMs: Math.round(elapsedMs),
          speedMBps: Math.round(((buffer.byteLength / 1024 / 1024 / (elapsedMs || 1)) * 1000) * 100) / 100,
          head: Array.from(new Uint8Array(buffer).slice(0, 8)),
        });
      } catch (err) {
        this.error('DataChannel 下载', err);
      }
    },

    async loadRotation() {
      try {
        const state = await Rotation.getRotation();
        this.print('Rotation.getRotation 成功', state);
      } catch (err) {
        this.error('Rotation.getRotation', err);
      }
    },

    async startRotationListen() {
      try {
        if (this.rotationHandle) {
          this.print('Rotation 监听', { status: '已在监听中，忽略重复开始' });
          return;
        }
        this.rotationHandle = await Rotation.addListener('rotationChanged', (state) => {
          this.print('rotationChanged 事件', state);
        });
        this.print('Rotation 监听已开始', { listening: true });
      } catch (err) {
        this.error('Rotation.addListener', err);
      }
    },

    async stopRotationListen() {
      try {
        if (!this.rotationHandle) {
          this.print('Rotation 监听', { status: '当前没有监听' });
          return;
        }
        await this.rotationHandle.remove();
        this.rotationHandle = null;
        this.print('Rotation 监听已停止', { listening: false });
      } catch (err) {
        this.error('Rotation.removeListener', err);
      }
    },

    async setToEdge(enabled) {
      try {
        const state = await WebViewToEdge.setEnabled({ enabled });
        const cssTop = getComputedStyle(document.documentElement)
          .getPropertyValue('--safe-area-inset-top')
          .trim();
        this.print(`WebViewToEdge ${enabled ? '开启' : '关闭'}`, {
          ...state,
          cssVarTop: cssTop,
        });
      } catch (err) {
        this.error('WebViewToEdge.setEnabled', err);
      }
    },

    async loadToEdgeInfo() {
      try {
        const [insets, enabled] = await Promise.all([WebViewToEdge.getInsets(), WebViewToEdge.isEnabled()]);
        this.print('WebViewToEdge 状态', { ...enabled, insets });
      } catch (err) {
        this.error('WebViewToEdge.getInsets', err);
      }
    },
  },
};
</script>

<style scoped>
.plugin-test {
  max-width: 640px;
  margin: 0 auto;
  padding: 1rem;
  text-align: left;
}

.hint {
  color: var(--color-text);
  opacity: 0.7;
  font-size: 0.9rem;
}

.url-preview {
  display: block;
  width: 64px;
  height: 64px;
  image-rendering: pixelated;
  border: 1px solid rgba(127, 127, 127, 0.35);
  margin-top: 0.5rem;
}

.card {
  border: 1px solid rgba(127, 127, 127, 0.25);
  border-radius: 10px;
  padding: 0.75rem 1rem;
  margin: 1rem 0;
}

.card h2 {
  font-size: 1rem;
  margin: 0.25rem 0 0.75rem;
}

.swatches {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 0.5rem;
}

.python-editor {
  margin: 0.5rem 0;
  border: 1px solid rgba(127, 127, 127, 0.25);
  border-radius: 8px;
  overflow: hidden;
  text-align: left;
}

.py-stdin {
  display: flex;
  gap: 0.5rem;
  margin: 0.5rem 0;
}

.py-stdin input {
  flex: 1;
  min-width: 0;
  padding: 0.35rem 0.5rem;
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 12px;
  border: 1px solid rgba(127, 127, 127, 0.35);
  border-radius: 6px;
}

.key-group {
  align-items: center;
}

.key-group-label {
  min-width: 5.2em;
  color: #6b7280;
}

.py-output {
  margin: 0.5rem 0 0;
  padding: 0.6rem 0.75rem;
  max-height: 220px;
  overflow: auto;
  background: #14171a;
  color: #e8eaed;
  border-radius: 8px;
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 12px;
  line-height: 1.45;
  white-space: pre-wrap;
  word-break: break-word;
  /* 客户机输出里可能有 \t，固定 8 列制表位，避免不同浏览器表现不一致 */
  tab-size: 8;
  -moz-tab-size: 8;
  text-align: left;
}

.swatch {
  border-radius: 8px;
  padding: 0.75rem 0.5rem;
  color: #fff;
  font-size: 0.75rem;
  text-align: center;
}

.actions {
  display: flex;
  gap: 0.5rem;
  flex-wrap: wrap;
  margin: 0.5rem 0;
}

.actions button {
  font-size: 0.85rem;
  padding: 0.35rem 0.7rem;
}

.kb-input {
  width: 100%;
  box-sizing: border-box;
  margin: 0.5rem 0 0.25rem;
  padding: 0.5rem 0.7rem;
  font-size: 1rem;
  border-radius: 6px;
  border: 1px solid rgba(127, 127, 127, 0.45);
  background: rgba(127, 127, 127, 0.12);
  color: inherit;
}

.output {
  background: rgba(127, 127, 127, 0.12);
  border-radius: 8px;
  padding: 1rem;
  min-height: 8rem;
  white-space: pre-wrap;
  word-break: break-all;
  font-size: 0.85rem;
}
</style>
