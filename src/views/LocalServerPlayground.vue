<template>
  <div class="ls">
    <header class="bar">
      <h1>本地服务实验台</h1>
      <router-link class="navlink" to="/">← 首页</router-link>
      <router-link class="navlink" to="/plugin-test">插件测试</router-link>
      <span class="chip" :class="staticInfo.running || apiInfo.running || wsInfo.running ? 'ok' : ''">
        {{ staticInfo.running ? 'static:' + staticInfo.port : 'static:off' }}
        ·
        {{ apiInfo.running ? 'api:' + apiInfo.port : 'api:off' }}
        ·
        {{ wsInfo.running ? 'ws:' + wsInfo.port : 'ws:off' }}
      </span>
      <span class="meta">{{ platform }}</span>
      <span class="spacer" />
      <button class="btn" :disabled="selftestRunning" @click="runSelfTest">
        {{ selftestRunning ? '自检中…' : '自检' }}
      </button>
      <button class="btn" @click="stopAll">全部停止</button>
    </header>

    <main class="body">
      <div v-if="toast" class="toast" :class="toastKind">{{ toast }}</div>

      <section v-if="report" class="card report" :class="report.ok ? 'pass' : 'fail'">
        <div class="card-head">
          <strong>{{ report.ok ? 'SELF-TEST PASS' : 'SELF-TEST FAIL' }}</strong>
          <span class="meta">{{ report.elapsedMs }} ms · {{ report.platform }}</span>
          <span class="spacer" />
          <button class="btn" @click="report = null">关闭</button>
        </div>
        <ul class="checks">
          <li v-for="(value, name) in report.checks" :key="name" :class="value ? 'pass' : 'fail'">
            <span class="mark">{{ value ? '✓' : '✗' }}</span>
            <span class="name">{{ name }}</span>
          </li>
        </ul>
        <p v-if="report.failed && report.failed.length" class="mono fail-text">
          failed: {{ report.failed.join(', ') }}
        </p>
      </section>

      <div class="grid">
        <!-- ------------------------------------------------ 静态文件服务 -->
        <section class="card">
          <div class="card-head">
            <strong>静态文件服务</strong>
            <span class="chip" :class="staticInfo.running ? 'ok' : ''">{{ staticInfo.running ? 'running' : 'stopped' }}</span>
            <span class="spacer" />
            <button class="btn" @click="fillAppDir">用 App 目录</button>
          </div>
          <label class="field">
            <span>rootDir（设备绝对路径）</span>
            <input v-model="staticForm.rootDir" class="input mono" placeholder="/data/user/0/<pkg>/files/..." />
          </label>
          <div class="row">
            <label class="field small">
              <span>端口</span>
              <input v-model.number="staticForm.port" class="input" type="number" min="0" max="65535" />
            </label>
            <label class="check"><input v-model="staticForm.directoryListing" type="checkbox" /> 目录列表</label>
            <label class="check"><input v-model="staticForm.spaFallback" type="checkbox" /> SPA 回退</label>
            <label class="check"><input v-model="staticForm.showHidden" type="checkbox" /> 隐藏文件</label>
          </div>
          <label class="field">
            <span>只允许这些 Origin 访问（逗号分隔；留空 = 允许所有）</span>
            <input v-model="staticForm.origins" class="input mono" placeholder="http://localhost, capacitor://localhost" />
          </label>
          <div class="actions">
            <button class="btn primary" :disabled="staticBusy" @click="startStatic">启动</button>
            <button class="btn" :disabled="staticBusy" @click="stopStatic">停止</button>
          </div>
          <dl class="info">
            <div><dt>baseUrl</dt><dd class="mono">{{ staticInfo.baseUrl || '—' }} <a v-if="staticInfo.baseUrl" href="#" @click.prevent="copy(staticInfo.baseUrl)">复制</a></dd></div>
            <div><dt>rootPath</dt><dd class="mono ellipsis">{{ staticInfo.rootPath || '—' }}</dd></div>
            <div><dt>请求 / 字节</dt><dd>{{ staticInfo.requests }} / {{ staticInfo.bytesServed }}</dd></div>
            <div><dt>Range / 缓存</dt><dd>{{ staticInfo.enableRange ? 'on' : 'off' }} · {{ staticInfo.cacheControl }}</dd></div>
          </dl>
          <p class="hint">
            用电脑访问：<code>adb forward tcp:{{ staticInfo.port || 18090 }} tcp:{{ staticInfo.port || 18090 }}</code>
            然后浏览器打开 <code>http://127.0.0.1:{{ staticInfo.port || 18090 }}/</code>
          </p>
        </section>

        <!-- ------------------------------------------------ API 服务 -->
        <section class="card">
          <div class="card-head">
            <strong>API 服务</strong>
            <span class="chip" :class="apiInfo.running ? 'ok' : ''">{{ apiInfo.running ? 'running' : 'stopped' }}</span>
            <span class="spacer" />
            <span class="meta">路由 {{ apiInfo.routeCount }}</span>
          </div>
          <div class="row">
            <label class="field small">
              <span>端口</span>
              <input v-model.number="apiForm.port" class="input" type="number" min="0" max="65535" />
            </label>
            <label class="field small">
              <span>JS 超时 (ms)</span>
              <input v-model.number="apiForm.jsTimeoutMs" class="input" type="number" min="1000" />
            </label>
            <label class="field small">
              <span>请求体上限 (MB)</span>
              <input v-model.number="apiForm.maxBodyMb" class="input" type="number" min="1" />
            </label>
          </div>
          <div class="row">
            <label class="check"><input v-model="apiForm.requireToken" type="checkbox" /> 要求 token</label>
            <label class="field grow">
              <span>token（逗号分隔）</span>
              <input v-model="apiForm.tokens" class="input mono" :disabled="!apiForm.requireToken" />
            </label>
          </div>
          <label class="field">
            <span>只允许这些 Origin（逗号分隔；留空 = 允许所有）</span>
            <input v-model="apiForm.origins" class="input mono" placeholder="http://localhost" />
          </label>
          <div class="actions">
            <button class="btn primary" :disabled="apiBusy" @click="startApi">启动</button>
            <button class="btn" :disabled="apiBusy" @click="stopApi">停止</button>
          </div>
          <dl class="info">
            <div><dt>baseUrl</dt><dd class="mono">{{ apiInfo.baseUrl || '—' }} <a v-if="apiInfo.baseUrl" href="#" @click.prevent="copy(apiInfo.baseUrl)">复制</a></dd></div>
            <div><dt>路由 启用/总</dt><dd>{{ apiInfo.enabledRouteCount }} / {{ apiInfo.routeCount }}（原生 {{ apiInfo.nativeRouteCount }} · JS {{ apiInfo.jsRouteCount }}）</dd></div>
            <div><dt>请求 / 等 JS</dt><dd>{{ apiInfo.requests }} / {{ apiInfo.pendingJsRequests }}</dd></div>
            <div><dt>ACL</dt><dd>{{ apiInfo.accessControl && apiInfo.accessControl.requireToken ? 'token' : 'open' }} · {{ (apiInfo.accessControl && apiInfo.accessControl.allowedOrigins || []).join(',') || 'any origin' }}</dd></div>
          </dl>
          <p class="hint">
            示例：<code>curl -H "Authorization: Bearer {{ apiForm.tokens || 'TOKEN' }}" http://127.0.0.1:{{ apiInfo.port || 18091 }}/api/health</code>
          </p>
        </section>
      </div>

      <!-- ------------------------------------------------ WebSocket 服务 -->
      <section class="card">
        <div class="card-head">
          <strong>WebSocket 服务</strong>
          <span class="chip" :class="wsInfo.running ? 'ok' : ''">{{ wsInfo.running ? 'running' : 'stopped' }}</span>
          <span class="spacer" />
          <span class="meta">连接 {{ wsInfo.activeConnections }}/{{ wsInfo.connections }} · 消息 {{ wsInfo.messagesReceived }}/{{ wsInfo.messagesSent }}</span>
        </div>
        <div class="row">
          <label class="field small">
            <span>端口</span>
            <input v-model.number="wsForm.port" class="input" type="number" min="0" max="65535" />
          </label>
          <label class="field small">
            <span>消息上限 (KB)</span>
            <input v-model.number="wsForm.maxMessageKb" class="input" type="number" min="1" />
          </label>
        </div>
        <div class="row">
          <label class="check"><input v-model="wsForm.requireToken" type="checkbox" /> 要求 token</label>
          <label class="field grow">
            <span>token（逗号分隔）</span>
            <input v-model="wsForm.tokens" class="input mono" :disabled="!wsForm.requireToken" />
          </label>
        </div>
        <label class="field">
          <span>只允许这些 Origin（逗号分隔；留空 = 允许所有）</span>
          <input v-model="wsForm.origins" class="input mono" placeholder="http://localhost" />
        </label>
        <div class="actions">
          <button class="btn primary" :disabled="wsBusy" @click="startWs">启动</button>
          <button class="btn" :disabled="wsBusy" @click="stopWs">停止</button>
        </div>
        <dl class="info">
          <div><dt>baseUrl</dt><dd class="mono">{{ wsInfo.baseUrl || '—' }} <a v-if="wsInfo.baseUrl" href="#" @click.prevent="copy(wsInfo.baseUrl)">复制</a></dd></div>
          <div><dt>路由 启用/总</dt><dd>{{ wsInfo.enabledRouteCount }} / {{ wsInfo.routeCount }}（原生 {{ wsInfo.nativeRouteCount }} · JS {{ wsInfo.jsRouteCount }}）</dd></div>
          <div><dt>ACL</dt><dd>{{ wsInfo.accessControl && wsInfo.accessControl.requireToken ? 'token' : 'open' }} · {{ (wsInfo.accessControl && wsInfo.accessControl.allowedOrigins || []).join(',') || 'any origin' }}</dd></div>
        </dl>
        <p class="hint">
          启动后默认注册两条 JS 路由：<code>/ws/js/echo</code>（文本 / 二进制回显）与 <code>/ws/js/welcome</code>（连接即发送欢迎）。
          电脑试用：<code>adb forward tcp:{{ wsInfo.port || 18092 }} tcp:{{ wsInfo.port || 18092 }}</code>，
          然后 <code>npx wscat -c ws://127.0.0.1:{{ wsInfo.port || 18092 }}/ws/js/echo?access_token={{ wsForm.tokens || 'demo-token' }}</code>。
        </p>
      </section>

      <!-- ------------------------------------------------ 路由表 -->
      <section class="card">
        <div class="card-head">
          <strong>路由（{{ routes.length }}）</strong>
          <span class="spacer" />
          <button class="btn" @click="refreshRoutes">刷新</button>
        </div>
        <div class="table-wrap">
          <table class="table">
            <thead>
              <tr>
                <th>id</th><th>方法</th><th>路径</th><th>来源</th><th>启用</th><th>请求</th><th>失败</th><th />
              </tr>
            </thead>
            <tbody>
              <tr v-for="route in routes" :key="route.id">
                <td class="mono">{{ route.id }}</td>
                <td>{{ route.method }}</td>
                <td class="mono">{{ route.path }}</td>
                <td><span class="tag" :class="route.source">{{ route.source }}</span></td>
                <td>
                  <input type="checkbox" :checked="route.enabled" @change="toggleRoute(route, $event.target.checked)" />
                </td>
                <td>{{ route.requests }}</td>
                <td>{{ route.failures }}</td>
                <td>
                  <button v-if="route.source === 'js'" class="link danger" @click="deleteRoute(route)">删除</button>
                  <span v-else class="meta">—</span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <div class="row add">
          <select v-model="addForm.method" class="input small">
            <option v-for="method in methods" :key="method" :value="method">{{ method }}</option>
          </select>
          <input v-model="addForm.path" class="input mono grow" placeholder="/api/js/my-route（支持 :param 与结尾 *）" />
          <input v-model="addForm.id" class="input mono" placeholder="id（可留空）" />
          <button class="btn" :disabled="!apiInfo.running" @click="addRoute">添加 JS 路由</button>
        </div>
        <p class="hint">
          原生路由（source=native）写在 <code>NativeRoutes.java</code> / <code>NativeRoutes.swift</code>，
          JS 侧只能开关、不能删除；JS 路由在停服后会被移除。
        </p>
      </section>

      <!-- ------------------------------------------------ WebSocket 路由表 -->
      <section class="card">
        <div class="card-head">
          <strong>WebSocket 路由（{{ wsRoutes.length }}）</strong>
          <span class="spacer" />
          <button class="btn" @click="refreshWsRoutes">刷新</button>
        </div>
        <div class="table-wrap">
          <table class="table">
            <thead>
              <tr>
                <th>id</th><th>路径</th><th>来源</th><th>启用</th><th>连接</th><th>活跃</th><th>消息</th><th>失败</th><th />
              </tr>
            </thead>
            <tbody>
              <tr v-for="route in wsRoutes" :key="route.id">
                <td class="mono">{{ route.id }}</td>
                <td class="mono">{{ route.path }}</td>
                <td><span class="tag" :class="route.source">{{ route.source }}</span></td>
                <td>
                  <input type="checkbox" :checked="route.enabled" @change="toggleWsRoute(route, $event.target.checked)" />
                </td>
                <td>{{ route.connections }}</td>
                <td>{{ route.activeConnections }}</td>
                <td>{{ route.messagesReceived }}</td>
                <td>{{ route.failures }}</td>
                <td>
                  <button v-if="route.source === 'js'" class="link danger" @click="deleteWsRoute(route)">删除</button>
                  <span v-else class="meta">—</span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <div class="row add">
          <input v-model="wsAddForm.path" class="input mono grow" placeholder="/ws/js/my-route（支持 :param 与结尾 *）" />
          <input v-model="wsAddForm.id" class="input mono" placeholder="id（可留空）" />
          <button class="btn" :disabled="!wsInfo.running" @click="addWsRoute">添加 JS 路由</button>
        </div>
        <p class="hint">
          原生 WebSocket 路由写在 <code>NativeWsRoutes.java</code> / <code>NativeWsRoutes.swift</code>（<code>ws.echo</code>、<code>ws.hello/:name</code>、<code>ws.info</code>、<code>ws.js/*</code>）。
          JS 路由在停服后会被移除；原生路由只能开关、不能删除。
        </p>
      </section>

      <div class="grid">
        <!-- ------------------------------------------------ 请求日志 -->
        <section class="card">
          <div class="card-head">
            <strong>请求日志（{{ logs.length }}）</strong>
            <span class="spacer" />
            <button class="btn" @click="logs = []">清空</button>
          </div>
          <ul class="logs">
            <li v-for="(entry, index) in logs.slice().reverse()" :key="index">
              <span class="tag" :class="entry.status < 400 ? 'ok' : 'fail'">{{ entry.status }}</span>
              <span class="mono">{{ entry.method }} {{ entry.path }}</span>
              <span class="meta">{{ entry.server }}</span>
              <span v-if="entry.routeId" class="meta">{{ entry.routeId }}</span>
              <span v-if="entry.forwardedToJs" class="tag js">js</span>
              <span class="spacer" />
              <span class="meta">{{ entry.durationMs }}ms · {{ entry.bytes }}B</span>
            </li>
            <li v-if="!logs.length" class="meta empty">还没有请求（用 curl 或点上面的「自检」）</li>
          </ul>
        </section>

        <!-- ------------------------------------------------ JS 转发示例 -->
        <section class="card">
          <div class="card-head">
            <strong>JS 处理请求</strong>
            <span class="chip" :class="handlerReady ? 'ok' : ''">{{ handlerReady ? 'listening' : 'off' }}</span>
          </div>
          <p class="hint">
            页面注册了 <code>requestReceived</code> 监听，并用 <code>createJsRouter</code> 处理：
            <code>GET /api/js/hello</code>、<code>POST /api/js/echo</code>（二进制回环）、
            <code>GET /api/js/text</code>、<code>GET /api/js/empty</code>。
          </p>
          <ul class="logs">
            <li v-for="(req, index) in forwarded.slice().reverse()" :key="index">
              <span class="tag js">js</span>
              <span class="mono">{{ req.method }} {{ req.path }}</span>
              <span class="meta">{{ req.bodyBytes }}B</span>
              <span class="spacer" />
              <span class="meta">{{ req.routeId }}</span>
            </li>
            <li v-if="!forwarded.length" class="meta empty">还没有转交给 JS 的请求</li>
          </ul>
          <p class="hint">
            超过 <code>jsTimeoutMs</code> 没回应 → 客户端收到 <code>504 E_JS_TIMEOUT</code>；
            没有监听者时 → <code>503 E_NO_JS_LISTENER</code>。
          </p>
        </section>
      </div>

      <!-- ------------------------------------------------ WebSocket 连接 / 消息 -->
      <section class="card">
        <div class="card-head">
          <strong>WebSocket 连接 / 消息（{{ wsEvents.length }}）</strong>
          <span class="chip" :class="wsHandlerReady ? 'ok' : ''">{{ wsHandlerReady ? 'listening' : 'off' }}</span>
          <span class="spacer" />
          <button class="btn" @click="wsEvents = []">清空</button>
        </div>
        <ul class="logs">
          <li v-for="(item, index) in wsEvents.slice().reverse()" :key="index">
            <span class="tag" :class="item.kind === 'open' ? 'js' : (item.kind === 'close' ? 'fail' : 'ok')">{{ item.kind }}</span>
            <span class="mono">{{ item.connectionId }}</span>
            <span class="meta">{{ item.routeId }}</span>
            <span class="mono">{{ item.text }}</span>
            <span class="spacer" />
            <button class="link" @click="useConnection(item.connectionId)">用此连接</button>
          </li>
          <li v-if="!wsEvents.length" class="meta empty">还没有 WebSocket 事件（用 wscat 连一条 /ws/js/echo 试试）</li>
        </ul>
        <div class="row add">
          <input v-model="wsSay.connectionId" class="input mono grow" placeholder="connectionId（点上面「用此连接」自动填入）" />
          <input v-model="wsSay.text" class="input mono grow" placeholder="要发送的文本" />
          <button class="btn" :disabled="!wsSay.connectionId" @click="sendWsText">发送</button>
        </div>
        <p class="hint">
          本页注册了 <code>wsConnection</code> / <code>wsMessage</code> / <code>wsClose</code> 监听：<code>ui-ws-echo</code> 路由把收到的消息原样发回，
          <code>ui-ws-welcome</code> 在连接建立时主动发一条欢迎消息。原生示例路由（<code>/ws/echo</code> 等）不经过 JS。
        </p>
      </section>

      <section class="card">
        <div class="card-head"><strong>怎么用</strong></div>
        <ol class="steps">
          <li>给别人用之前，先在 <code>NativeRoutes.java</code> / <code>NativeRoutes.swift</code> 里加原生路由。</li>
          <li>静态服务只接受<strong>设备上的绝对路径</strong>；选目录请用 <code>capacitor-native-files</code>，把路径传进来。</li>
          <li>服务只绑 <code>127.0.0.1</code>；要从电脑访问就 <code>adb forward tcp:端口 tcp:端口</code>。
            需要局域网访问时传 <code>host: '0.0.0.0'</code>（安全后果自负）。</li>
          <li>转交 JS 的响应体是 <strong>base64</strong>；文本用 <code>textToBase64()</code>，
            路由表可以用 <code>createJsRouter()</code>。大文件不要走桥，用静态服务或 capacitor-data-channel。</li>
        </ol>
      </section>
    </main>
  </div>
</template>

<script>
import { Capacitor } from '@capacitor/core';
import {
  LocalServer,
  binaryResponse,
  createJsRouter,
  emptyResponse,
  jsonResponse,
  textResponse,
  textToBase64,
} from 'capacitor-local-server';
import { NativeFiles } from 'capacitor-native-files';
import { runLocalServerProbe } from '../lib/local-server-selftest';

const METHODS = ['ANY', 'GET', 'POST', 'PUT', 'PATCH', 'DELETE', 'HEAD', 'OPTIONS'];

function splitList(value) {
  return String(value || '')
    .split(',')
    .map((item) => item.trim())
    .filter(Boolean);
}

function emptyStaticInfo() {
  return {
    running: false,
    port: 0,
    baseUrl: '',
    rootPath: '',
    requests: 0,
    bytesServed: 0,
    enableRange: true,
    cacheControl: 'no-store',
    accessControl: { allowedOrigins: [], requireToken: false },
  };
}

function emptyApiInfo() {
  return {
    running: false,
    port: 0,
    baseUrl: '',
    routeCount: 0,
    enabledRouteCount: 0,
    nativeRouteCount: 0,
    jsRouteCount: 0,
    requests: 0,
    pendingJsRequests: 0,
    accessControl: { allowedOrigins: [], requireToken: false, tokenCount: 0 },
  };
}

function emptyWsInfo() {
  return {
    running: false,
    port: 0,
    baseUrl: '',
    routeCount: 0,
    enabledRouteCount: 0,
    nativeRouteCount: 0,
    jsRouteCount: 0,
    connections: 0,
    activeConnections: 0,
    messagesReceived: 0,
    messagesSent: 0,
    maxMessageBytes: 0,
    maxConnections: 0,
    accessControl: { allowedOrigins: [], requireToken: false, tokenCount: 0 },
  };
}

export default {
  name: 'LocalServerPlayground',
  data() {
    return {
      platform: Capacitor.getPlatform(),
      staticInfo: emptyStaticInfo(),
      apiInfo: emptyApiInfo(),
      wsInfo: emptyWsInfo(),
      routes: [],
      wsRoutes: [],
      logs: [],
      forwarded: [],
      wsEvents: [],
      handled: 0,
      handlerReady: false,
      wsHandlerReady: false,
      methods: METHODS,
      staticBusy: false,
      apiBusy: false,
      wsBusy: false,
      selftestRunning: false,
      report: null,
      toast: '',
      toastKind: '',
      staticForm: {
        rootDir: '',
        port: 18090,
        directoryListing: true,
        spaFallback: false,
        showHidden: false,
        origins: 'http://localhost',
      },
      apiForm: {
        port: 18091,
        jsTimeoutMs: 30000,
        maxBodyMb: 32,
        requireToken: false,
        tokens: 'demo-token',
        origins: 'http://localhost',
      },
      addForm: { method: 'GET', path: '', id: '' },
      wsForm: {
        port: 18092,
        maxMessageKb: 256,
        requireToken: false,
        tokens: 'demo-token',
        origins: 'http://localhost',
      },
      wsAddForm: { path: '', id: '' },
      wsSay: { connectionId: '', text: 'hello websocket from UI' },
      handles: [],
      router: null,
      toastTimer: null,
    };
  },
  computed: {
    autotest() {
      return this.$route && this.$route.query && this.$route.query.autotest === '1';
    },
  },
  async mounted() {
    window.__localServerPlayground = {
      LocalServer,
      refresh: () => this.refreshAll(),
      runSelfTest: () => this.runSelfTest(),
    };
    await this.refreshAll();
    await this.fillAppDir(false);
    if (this.autotest) {
      // 自动化：直接跑探针（探针自己注册监听并与 E2E 脚本配合）
      await this.runSelfTest();
      return;
    }
    await this.registerListeners();
  },
  beforeDestroy() {
    this.handles.forEach((handle) => {
      try {
        handle.remove();
      } catch (error) {
        // 忽略
      }
    });
    this.handles = [];
  },
  methods: {
    notify(message, kind = '') {
      this.toast = message;
      this.toastKind = kind;
      clearTimeout(this.toastTimer);
      this.toastTimer = setTimeout(() => {
        this.toast = '';
      }, 4000);
    },
    async loadInfo() {
      try {
        this.staticInfo = await LocalServer.getStaticServerInfo();
        this.apiInfo = await LocalServer.getApiServerInfo();
        this.wsInfo = await LocalServer.getWebSocketServerInfo();
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      }
    },
    async refreshAll() {
      await this.loadInfo();
      await this.refreshRoutes();
      await this.refreshWsRoutes();
    },
    async refreshRoutes() {
      try {
        const result = await LocalServer.listRoutes();
        this.routes = result.routes;
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      }
    },
    async refreshWsRoutes() {
      try {
        const result = await LocalServer.listWsRoutes();
        this.wsRoutes = result.routes;
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      }
    },
    async fillAppDir(notify = true) {
      try {
        const dir = await NativeFiles.getAppDocumentsDir();
        if (!dir || !dir.path) {
          throw new Error('无法获取 App 文档目录');
        }
        this.staticForm.rootDir = `${dir.path}/local-server-demo`;
        if (notify) this.notify(`已填入 ${this.staticForm.rootDir}`, 'ok');
      } catch (error) {
        if (notify) this.notify(String((error && error.message) || error), 'fail');
      }
    },
    async writeDemoFiles() {
      const root = this.staticForm.rootDir.trim();
      if (!root) throw new Error('rootDir 不能为空');
      const files = [
        ['index.html', '<!doctype html><meta charset="utf-8"><h1>Hello from capacitor-local-server</h1><p><a href="hello.txt">hello.txt</a></p>'],
        ['hello.txt', `hello at ${new Date().toISOString()}`],
        ['sub/index.html', '<h1>sub/index.html</h1>'],
        ['data.json', JSON.stringify({ ok: true, from: 'static file' }, null, 2)],
      ];
      for (const [name, text] of files) {
        await NativeFiles.writeFile({ path: `${root}/${name}`, base64: textToBase64(text), mode: 'overwrite' });
      }
      return files.length;
    },
    async startStatic() {
      this.staticBusy = true;
      try {
        const written = await this.writeDemoFiles();
        const info = await LocalServer.startStaticServer({
          rootDir: this.staticForm.rootDir.trim(),
          port: Number(this.staticForm.port) || 0,
          directoryListing: this.staticForm.directoryListing,
          spaFallback: this.staticForm.spaFallback,
          showHidden: this.staticForm.showHidden,
          accessControl: {
            allowedOrigins: splitList(this.staticForm.origins),
          },
        });
        this.staticInfo = info;
        this.notify(`静态服务已启动（写入 ${written} 个示例文件）：${info.baseUrl}`, 'ok');
        await this.refreshAll();
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      } finally {
        this.staticBusy = false;
      }
    },
    async stopStatic() {
      this.staticBusy = true;
      try {
        this.staticInfo = await LocalServer.stopStaticServer();
        this.notify('静态服务已停止', 'ok');
        await this.refreshAll();
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      } finally {
        this.staticBusy = false;
      }
    },
    async startApi() {
      this.apiBusy = true;
      try {
        const info = await LocalServer.startApiServer({
          port: Number(this.apiForm.port) || 0,
          jsTimeoutMs: Number(this.apiForm.jsTimeoutMs) || 30000,
          maxBodyBytes: Math.max(1, Number(this.apiForm.maxBodyMb) || 32) * 1024 * 1024,
          accessControl: {
            allowedOrigins: splitList(this.apiForm.origins),
            requireToken: this.apiForm.requireToken,
            tokens: splitList(this.apiForm.tokens),
          },
        });
        this.apiInfo = info;
        this.notify(`API 服务已启动：${info.baseUrl}`, 'ok');
        await this.refreshAll();
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      } finally {
        this.apiBusy = false;
      }
    },
    async stopApi() {
      this.apiBusy = true;
      try {
        this.apiInfo = await LocalServer.stopApiServer();
        this.notify('API 服务已停止', 'ok');
        await this.refreshAll();
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      } finally {
        this.apiBusy = false;
      }
    },
    async startWs() {
      this.wsBusy = true;
      try {
        const info = await LocalServer.startWebSocketServer({
          port: Number(this.wsForm.port) || 0,
          maxMessageBytes: Math.max(1, Number(this.wsForm.maxMessageKb) || 256) * 1024,
          accessControl: {
            allowedOrigins: splitList(this.wsForm.origins),
            requireToken: this.wsForm.requireToken,
            tokens: splitList(this.wsForm.tokens),
          },
          routes: [
            { id: 'ui-ws-echo', path: '/ws/js/echo', description: 'UI 示例：文本 / 二进制回显' },
            { id: 'ui-ws-welcome', path: '/ws/js/welcome', description: 'UI 示例：连接即欢迎' },
          ],
        });
        this.wsInfo = info;
        this.notify(`WebSocket 服务已启动：${info.baseUrl}`, 'ok');
        await this.refreshAll();
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      } finally {
        this.wsBusy = false;
      }
    },
    async stopWs() {
      this.wsBusy = true;
      try {
        this.wsInfo = await LocalServer.stopWebSocketServer();
        this.notify('WebSocket 服务已停止', 'ok');
        await this.refreshAll();
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      } finally {
        this.wsBusy = false;
      }
    },
    async toggleWsRoute(route, enabled) {
      try {
        await LocalServer.setWsRouteEnabled({ routeId: route.id, enabled });
        await this.refreshWsRoutes();
        await this.loadInfo();
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      }
    },
    async deleteWsRoute(route) {
      try {
        const result = await LocalServer.removeWsRoute({ routeId: route.id });
        this.notify(result.removed ? `已删除 ${route.id}` : `未删除：${result.reason}`, result.removed ? 'ok' : 'fail');
        await this.refreshWsRoutes();
        await this.loadInfo();
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      }
    },
    async addWsRoute() {
      const path = this.wsAddForm.path.trim();
      if (!path) {
        this.notify('WebSocket 路由路径不能为空', 'fail');
        return;
      }
      try {
        const route = await LocalServer.addWsRoute({
          id: this.wsAddForm.id.trim() || undefined,
          path,
        });
        this.wsAddForm.path = '';
        this.wsAddForm.id = '';
        this.notify(`已添加 ${route.id} → ${route.path}`, 'ok');
        await this.refreshWsRoutes();
        await this.loadInfo();
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      }
    },
    async stopAll() {
      try {
        await LocalServer.stopWebSocketServer();
        await LocalServer.stopApiServer();
        await LocalServer.stopStaticServer();
        await this.refreshAll();
        this.notify('全部服务都已停止', 'ok');
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      }
    },
    async toggleRoute(route, enabled) {
      try {
        await LocalServer.setRouteEnabled({ routeId: route.id, enabled });
        await this.refreshRoutes();
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      }
    },
    async deleteRoute(route) {
      try {
        const result = await LocalServer.removeRoute({ routeId: route.id });
        this.notify(result.removed ? `已删除 ${route.id}` : `未删除：${result.reason}`, result.removed ? 'ok' : 'fail');
        await this.refreshRoutes();
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      }
    },
    async addRoute() {
      const path = this.addForm.path.trim();
      if (!path) {
        this.notify('路径不能为空', 'fail');
        return;
      }
      try {
        const route = await LocalServer.addRoute({
          id: this.addForm.id.trim() || undefined,
          method: this.addForm.method,
          path,
        });
        this.addForm.path = '';
        this.addForm.id = '';
        this.notify(`已添加 ${route.id} → ${route.path}`, 'ok');
        await this.refreshRoutes();
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      }
    },
    async registerListeners() {
      await this.registerJsHandler();
      await this.registerWsHandler();
      this.handles.push(
        await LocalServer.addListener('requestLog', (entry) => {
          this.logs.push(entry);
          if (this.logs.length > 200) this.logs.splice(0, this.logs.length - 200);
          this.loadInfo();
        }),
      );
      this.handles.push(
        await LocalServer.addListener('stateChanged', (state) => {
          if (state.staticServer) this.staticInfo = state.staticServer;
          if (state.apiServer) this.apiInfo = state.apiServer;
          this.wsInfo = state.webSocketServer || emptyWsInfo();
        }),
      );
    },
    async registerJsHandler() {
      this.router = createJsRouter({
        'GET /api/js/hello': (req) =>
          jsonResponse({
            from: 'js',
            platform: this.platform,
            method: req.method,
            path: req.path,
            query: req.query,
            routeId: req.routeId,
            time: new Date().toISOString(),
          }),
        'POST /api/js/echo': (req) => {
          const bytes = Uint8Array.from(atob(req.bodyBase64 || ''), (c) => c.charCodeAt(0));
          return binaryResponse(bytes, 'application/octet-stream', {
            headers: { 'X-Echo-Bytes': String(bytes.length) },
          });
        },
        'GET /api/js/text': () => textResponse('你好，本地服务 🚀'),
        'GET /api/js/empty': () => emptyResponse(204),
        'GET /api/js/bytes': () => binaryResponse(new Uint8Array(64).map((_, index) => index), 'application/octet-stream'),
      });
      this.handles.push(
        await LocalServer.addListener('requestReceived', async (request) => {
          this.handled += 1;
          this.forwarded.push({
            method: request.method,
            path: request.path,
            routeId: request.routeId,
            bodyBytes: request.bodyBytes,
          });
          if (this.forwarded.length > 100) this.forwarded.splice(0, this.forwarded.length - 100);
          try {
            const options = await this.router.respond(request);
            if (options) {
              await LocalServer.respondToRequest(options);
            }
          } catch (error) {
            this.notify(`JS 处理失败：${String((error && error.message) || error)}`, 'fail');
          }
        }),
      );
      this.handlerReady = true;
    },
    async registerWsHandler() {
      this.handles.push(
        await LocalServer.addListener('wsConnection', async (conn) => {
          this.pushWsEvent({ kind: 'open', connectionId: conn.connectionId, routeId: conn.routeId, text: conn.path });
          try {
            if (conn.routeId === 'ui-ws-welcome') {
              await LocalServer.wsSend({ connectionId: conn.connectionId, text: `welcome, ${conn.remoteAddress || 'client'}` });
            }
          } catch (error) {
            this.notify(`WS 欢迎消息发送失败：${String((error && error.message) || error)}`, 'fail');
          }
        }),
      );
      this.handles.push(
        await LocalServer.addListener('wsMessage', async (msg) => {
          const preview = msg.isBinary ? `[binary ${msg.bodyBytes} B]` : msg.text;
          this.pushWsEvent({ kind: 'message', connectionId: msg.connectionId, routeId: msg.routeId, text: preview });
          try {
            if (msg.routeId === 'ui-ws-echo') {
              if (msg.isBinary) {
                await LocalServer.wsSend({ connectionId: msg.connectionId, bodyBase64: msg.bodyBase64 });
              } else {
                await LocalServer.wsSend({ connectionId: msg.connectionId, text: msg.text });
              }
            }
          } catch (error) {
            this.notify(`WS 回显失败：${String((error && error.message) || error)}`, 'fail');
          }
        }),
      );
      this.handles.push(
        await LocalServer.addListener('wsClose', (info) => {
          this.pushWsEvent({
            kind: 'close',
            connectionId: info.connectionId,
            routeId: info.routeId,
            text: `code ${info.code}${info.reason ? ' · ' + info.reason : ''}`,
          });
        }),
      );
      this.wsHandlerReady = true;
    },
    pushWsEvent(entry) {
      this.wsEvents.push({ ...entry, at: Date.now() });
      if (this.wsEvents.length > 100) this.wsEvents.splice(0, this.wsEvents.length - 100);
      this.loadWsInfo();
    },
    async loadWsInfo() {
      try {
        this.wsInfo = await LocalServer.getWebSocketServerInfo();
      } catch (error) {
        // 忽略（事件期间拿状态失败不弹 toast）
      }
    },
    useConnection(connectionId) {
      this.wsSay.connectionId = connectionId;
    },
    async sendWsText() {
      const connectionId = String(this.wsSay.connectionId || '').trim();
      if (!connectionId) {
        this.notify('先填 connectionId（点上面的「用此连接」）', 'fail');
        return;
      }
      try {
        const result = await LocalServer.wsSend({ connectionId, text: this.wsSay.text });
        if (result.ok) {
          this.notify('已发送', 'ok');
          this.wsSay.text = '';
        } else {
          this.notify(`发送失败：${result.reason || 'UNKNOWN'}`, 'fail');
        }
        await this.loadWsInfo();
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      }
    },
    async runSelfTest() {
      this.selftestRunning = true;
      try {
        if (!this.autotest) {
          // 探针会注册自己的 listener（同一路径的 JS 响应）。先把页面的 listener 清掉，
          // 免得两个 router 同时响应同一条请求（宿主 E2E 的并发检查会看到不同的响应体）。
          await LocalServer.removeAllListeners();
          this.handles = [];
          this.handlerReady = false;
          this.wsHandlerReady = false;
        }
        const probe = await runLocalServerProbe();
        this.report = probe;
        window.__LOCAL_SERVER_SELFTEST = probe;
        this.notify(probe.ok ? '自检通过' : '自检失败，详见报告', probe.ok ? 'ok' : 'fail');
        if (!this.autotest) {
          // 普通页面：自检完把探针留下的 listener 清掉、接回页面自己的监听（探针启动的服务保持运行）。
          // 自动测试模式不能清 —— 宿主 E2E 还要靠探针的 listener 继续响应。
          await LocalServer.removeAllListeners();
          this.handles = [];
          await this.registerListeners();
        }
        await this.refreshAll();
      } catch (error) {
        this.notify(String((error && error.message) || error), 'fail');
      } finally {
        this.selftestRunning = false;
      }
    },
    async copy(text) {
      if (!text) return;
      try {
        if (navigator.clipboard && navigator.clipboard.writeText) {
          await navigator.clipboard.writeText(text);
        } else {
          const area = document.createElement('textarea');
          area.value = text;
          document.body.appendChild(area);
          area.select();
          document.execCommand('copy');
          area.remove();
        }
        this.notify('已复制', 'ok');
      } catch (error) {
        this.notify('复制失败：' + String((error && error.message) || error), 'fail');
      }
    },
  },
};
</script>

<style scoped>
.ls {
  display: flex;
  flex-direction: column;
  height: 100vh;
  background: #0f1419;
  color: #d8dee9;
  font: 13px/1.5 -apple-system, system-ui, 'Segoe UI', sans-serif;
}
.bar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  padding: 8px 12px;
  background: #161b22;
  border-bottom: 1px solid #232a33;
}
.bar h1 {
  font-size: 14px;
  margin: 0 4px 0 0;
  font-weight: 600;
}
.navlink {
  color: #7aa2f7;
  text-decoration: none;
  font-size: 12px;
}
.spacer {
  flex: 1;
}
.chip {
  padding: 2px 8px;
  border-radius: 10px;
  background: #232a33;
  font-size: 11px;
  color: #9aa5b1;
}
.chip.ok {
  background: #12351f;
  color: #6ed08a;
}
.meta {
  color: #7d8794;
  font-size: 11px;
}
.body {
  flex: 1;
  overflow-y: auto;
  padding: 12px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}
@media (max-width: 900px) {
  .grid {
    grid-template-columns: 1fr;
  }
}
.card {
  background: #161b22;
  border: 1px solid #232a33;
  border-radius: 10px;
  padding: 12px;
  display: flex;
  flex-direction: column;
  gap: 8px;
  min-width: 0;
}
.card.pass {
  border-color: #1d4d2a;
}
.card.fail {
  border-color: #5c1f1f;
}
.card-head {
  display: flex;
  align-items: center;
  gap: 8px;
}
.card-head strong {
  font-size: 13px;
}
.field {
  display: flex;
  flex-direction: column;
  gap: 4px;
  font-size: 11px;
  color: #9aa5b1;
}
.field.grow {
  flex: 1;
}
.field.small {
  width: 110px;
}
.row {
  display: flex;
  align-items: flex-end;
  gap: 8px;
  flex-wrap: wrap;
}
.row.add {
  align-items: center;
}
.check {
  display: flex;
  align-items: center;
  gap: 4px;
  color: #9aa5b1;
  font-size: 11px;
}
.input {
  background: #0d1117;
  border: 1px solid #2b333d;
  border-radius: 6px;
  color: #d8dee9;
  padding: 6px 8px;
  font-size: 12px;
  min-width: 0;
}
.input:disabled {
  opacity: 0.45;
}
.input.grow {
  flex: 1;
}
.input.small {
  width: 92px;
}
.btn {
  background: #21262d;
  border: 1px solid #30363d;
  color: #d8dee9;
  border-radius: 6px;
  padding: 5px 10px;
  font-size: 12px;
  cursor: pointer;
}
.btn:hover {
  background: #2b333d;
}
.btn.primary {
  background: #1f6feb;
  border-color: #1f6feb;
  color: #fff;
}
.btn:disabled {
  opacity: 0.5;
}
.link {
  background: none;
  border: none;
  color: #7aa2f7;
  cursor: pointer;
  font-size: 12px;
  padding: 0;
}
.link.danger {
  color: #f7768e;
}
.actions {
  display: flex;
  gap: 8px;
}
.info {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 4px 12px;
  margin: 0;
  font-size: 11px;
}
.info dt {
  color: #7d8794;
}
.info dd {
  margin: 0;
  color: #c0c8d2;
  overflow: hidden;
  text-overflow: ellipsis;
}
.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 11px;
}
.ellipsis {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.hint {
  color: #7d8794;
  font-size: 11px;
  margin: 0;
  line-height: 1.6;
}
.hint code,
.steps code {
  background: #0d1117;
  border: 1px solid #232a33;
  border-radius: 4px;
  padding: 0 3px;
  color: #b7c4d4;
}
.table-wrap {
  overflow-x: auto;
}
.table {
  width: 100%;
  border-collapse: collapse;
  font-size: 11px;
}
.table th,
.table td {
  text-align: left;
  padding: 4px 6px;
  border-bottom: 1px solid #232a33;
  white-space: nowrap;
}
.table th {
  color: #7d8794;
  font-weight: 500;
}
.tag {
  display: inline-block;
  padding: 0 6px;
  border-radius: 8px;
  background: #232a33;
  color: #9aa5b1;
  font-size: 10px;
}
.tag.native {
  background: #2a2340;
  color: #b39ddb;
}
.tag.js {
  background: #123042;
  color: #6fb3e0;
}
.tag.ok {
  background: #12351f;
  color: #6ed08a;
}
.tag.fail {
  background: #3a1a1a;
  color: #f7768e;
}
.logs {
  list-style: none;
  margin: 0;
  padding: 0;
  max-height: 240px;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.logs li {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 2px 0;
  border-bottom: 1px solid #1b222b;
  font-size: 11px;
}
.logs li.empty {
  justify-content: center;
  border: none;
  padding: 12px 0;
}
.checks {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(220px, 1fr));
  gap: 2px 12px;
  font-size: 11px;
}
.checks li {
  display: flex;
  gap: 6px;
}
.checks .mark {
  width: 12px;
}
.checks li.pass .mark {
  color: #6ed08a;
}
.checks li.fail .mark {
  color: #f7768e;
}
.fail-text {
  color: #f7768e;
}
.steps {
  margin: 0;
  padding-left: 18px;
  color: #9aa5b1;
  font-size: 11px;
  line-height: 1.8;
}
.toast {
  position: sticky;
  top: 0;
  z-index: 5;
  padding: 6px 10px;
  border-radius: 6px;
  background: #232a33;
  font-size: 12px;
}
.toast.ok {
  background: #12351f;
  color: #8ee0a4;
}
.toast.fail {
  background: #3a1a1a;
  color: #f8a0ae;
}
</style>
