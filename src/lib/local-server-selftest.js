// capacitor-local-server 自检探针（真机 / 模拟器 / iOS CI 共用）
//
// 设计原则：
// 1. **JS 侧只做"桥能证明"的检查**（启停、路由表、ACL 配置、事件、错误码），
//    不依赖 WebView 能否 fetch 自己的 http://127.0.0.1（iOS 上可能被混合内容策略拦住）；
// 2. 真正的 HTTP 行为由**宿主侧脚本**验证：探针把两个服务留在固定端口上运行，
//    然后 `scripts/e2e-http.mjs` 从电脑用 node:http 直连（Android 走 adb forward，
//    iOS 模拟器与宿主共享 loopback）——那才是插件的真实使用方式；
// 3. 探针返回时不停止服务，宿主脚本跑完就结束（App 会被杀掉/重装）。
import { Capacitor } from '@capacitor/core';
import {
  LocalServer,
  binaryResponse,
  bytesToBase64,
  createJsRouter,
  emptyResponse,
  jsonResponse,
  textResponse,
  textToBase64,
} from 'capacitor-local-server';
import { NativeFiles } from 'capacitor-native-files';

/** 探针使用的固定端口（与 E2E 脚本、CI 约定一致）。 */
export const PROBE_STATIC_PORT = 18090;
export const PROBE_API_PORT = 18091;
export const PROBE_WS_PORT = 18092;
export const PROBE_TOKEN = 'ls-e2e-token';
export const PROBE_ALLOWED_ORIGIN = 'http://localhost';
/**
 * 允许的来源：WebView 自己的 origin 也在里面（Android `https://localhost`、iOS
 * `capacitor://localhost`），否则页面里 fetch 自己的服务会被 ACL 挡掉
 * （症状是浏览器只报 "Failed to fetch"）。`http://evil.example` 仍然会被拒绝。
 */
export const PROBE_ALLOWED_ORIGINS = [
  PROBE_ALLOWED_ORIGIN,
  'https://localhost',
  'capacitor://localhost',
  'ionic://localhost',
];

const ROOT_NAME = 'local-server-e2e';

/** 512 字节有规律的二进制（0..255 循环）。 */
function patternBytes(size) {
  const bytes = new Uint8Array(size);
  for (let i = 0; i < size; i += 1) {
    bytes[i] = i & 0xff;
  }
  return bytes;
}

function byteSum(bytes) {
  let sum = 0;
  for (let i = 0; i < bytes.length; i += 1) {
    sum = (sum + bytes[i]) % 100000;
  }
  return sum;
}

/** 把测试文件写进 App 私有目录（用 capacitor-native-files；本插件不管存储）。 */
async function seedFiles() {
  const dir = await NativeFiles.getAppDocumentsDir();
  if (!dir || !dir.path) {
    throw new Error('NativeFiles.getAppDocumentsDir() returned no path');
  }
  const root = `${dir.path}/${ROOT_NAME}`;
  const writes = [
    ['index.html', textToBase64('<!doctype html><html><body><h1>LS_INDEX</h1></body></html>')],
    ['hello.txt', textToBase64('hello-local-server')],
    ['sub/index.html', textToBase64('<h1>LS_SUB_INDEX</h1>')],
    ['中文.txt', textToBase64('中文内容')],
    ['.hidden.txt', textToBase64('hidden')],
    ['secret-outside.txt', textToBase64('SHOULD_NOT_BE_SERVED')],
    ['binary.bin', bytesToBase64(patternBytes(512))],
    ['big.bin', bytesToBase64(patternBytes(1024 * 1024))],
  ];
  for (const [name, base64] of writes) {
    await NativeFiles.writeFile({ path: `${root}/${name}`, base64, mode: 'overwrite' });
  }
  return root;
}

/**
 * 跑一次自检。
 *
 * @param {{ staticPort?: number, apiPort?: number, seed?: boolean }} [options]
 * @returns {Promise<object>} `{ ok, checks, details, staticBase, apiBase, token }`
 */
export async function runLocalServerProbe(options = {}) {
  const staticPort = options.staticPort ?? PROBE_STATIC_PORT;
  const apiPort = options.apiPort ?? PROBE_API_PORT;
  const wsPort = options.wsPort ?? PROBE_WS_PORT;
  const checks = {};
  const details = {};
  const handles = [];
  const startedAt = Date.now();

  /** 探针启动 API 服务时使用的访问控制（两处启动要完全一致）。 */
  const accessControl = {
    allowedOrigins: PROBE_ALLOWED_ORIGINS,
    requireToken: true,
    tokens: [PROBE_TOKEN],
  };

  const record = (name, value) => {
    checks[name] = value === true;
    if (value !== true) {
      details[name] = value;
    }
  };

  try {
    // ---------------------------------------------------------------- 准备目录
    const root = options.seed === false ? null : await seedFiles();
    details.rootDir = root;
    record('seedFiles', typeof root === 'string' && root.length > 1);

    // 干净起点
    await LocalServer.stopStaticServer();
    await LocalServer.stopApiServer();
    await LocalServer.stopWebSocketServer();

    // 无效 rootDir：相对路径必须被拒绝（必须在服务未启动时测，否则 start 会直接返回现有信息）
    let relativeRejected = false;
    try {
      await LocalServer.startStaticServer({ rootDir: 'relative/path' });
    } catch (error) {
      relativeRejected =
        /E_INVALID_ROOT/.test(String((error && error.message) || error)) || error.code === 'E_INVALID_ROOT';
    }
    record('staticRejectsRelativeRoot', relativeRejected);

    // ---------------------------------------------------------------- 事件 + JS 路由
    let requestEvents = 0;
    let logEvents = 0;
    let stateEvents = 0;
    const slowRequests = [];

    const router = createJsRouter({
      'GET /api/js/hello': (req) =>
        jsonResponse({
          from: 'js',
          method: req.method,
          path: req.path,
          query: req.query,
          routeId: req.routeId,
          platform: Capacitor.getPlatform(),
        }),
      // 二进制回环：请求体原样回给客户端（同时验证 base64 请求体 / 响应体）
      'POST /api/js/echo': (req) => {
        const bytes = Uint8Array.from(atob(req.bodyBase64 || ''), (c) => c.charCodeAt(0));
        return binaryResponse(bytes, 'application/octet-stream', {
          headers: { 'X-Echo-Bytes': String(bytes.length), 'X-Echo-Route': req.routeId },
        });
      },
      'GET /api/js/dynamic': () => textResponse('dynamic-route-ok'),
      // HEAD-only 路由：只有 HEAD 请求会命中（GET 不会）。
      // 注意路径故意放在 /api/js/* 通配之外，否则 GET 会被通配路由接走。
      'HEAD /api/head-only': () => ({
        status: 200,
        headers: { 'X-Head-Route': '1' },
        body: textToBase64('should-not-be-sent'),
      }),
      // 204 + body：服务端必须把 body 丢掉（RFC 不允许 204 带 body）
      'GET /api/js/204-body': () => ({
        status: 204,
        headers: { 'X-Body-Should-Be-Dropped': '1' },
        body: textToBase64('ignored'),
      }),
      // 请求头 → 响应头：JS 既能看到请求头，也能写响应头
      'GET /api/js/headers': (req) =>
        jsonResponse(
          { from: 'js', tag: req.headers['x-client-tag'] || '', headers: req.headers },
          {
            headers: {
              'X-Js-Source': 'router',
              'X-Echo-Tag': req.headers['x-client-tag'] || '',
            },
          },
        ),
      // 两个只有大小写不同的 Content-Type：服务端必须只保留最后一个
      'GET /api/js/dup-header': () => ({
        status: 200,
        headers: {
          'Content-Type': 'text/plain',
          'content-type': 'application/json',
        },
        body: 'dup',
      }),
      // 故意不回应：宿主侧应拿到 504 E_JS_TIMEOUT
      'GET /api/js/slow': (req) => {
        slowRequests.push(req.requestId);
        return undefined;
      },
      // 204 空响应
      'GET /api/js/empty': () => emptyResponse(204),
      'GET /api/js/text': () => textResponse('你好，本地服务 🚀'),
    });

    handles.push(
      await LocalServer.addListener('requestReceived', async (req) => {
        requestEvents += 1;
        try {
          const respondOptions = await router.respond(req);
          if (respondOptions) {
            await LocalServer.respondToRequest(respondOptions);
          }
        } catch (error) {
          details.lastForwardError = String((error && error.message) || error).slice(0, 160);
        }
      }),
    );
    handles.push(await LocalServer.addListener('requestLog', () => {
      logEvents += 1;
    }));
    handles.push(await LocalServer.addListener('stateChanged', () => {
      stateEvents += 1;
    }));

    // ---------------------------------------------------------------- WebSocket JS 转发监听
    let wsConnectionEvents = 0;
    let wsMessageEvents = 0;
    let wsCloseEvents = 0;
    handles.push(
      await LocalServer.addListener('wsConnection', async (conn) => {
        wsConnectionEvents += 1;
        try {
          if (conn.routeId === 'e2e-ws-welcome') {
            await LocalServer.wsSend({ connectionId: conn.connectionId, text: 'welcome from js' });
          } else if (conn.routeId === 'e2e-ws-kick') {
            await LocalServer.wsCloseConnection({ connectionId: conn.connectionId, code: 4000, reason: 'kicked' });
          }
        } catch (error) {
          details.lastWsEventError = String((error && error.message) || error).slice(0, 160);
        }
      }),
    );
    handles.push(
      await LocalServer.addListener('wsMessage', async (msg) => {
        wsMessageEvents += 1;
        try {
          if (msg.routeId === 'e2e-ws-echo') {
            if (msg.isBinary) {
              await LocalServer.wsSend({ connectionId: msg.connectionId, bodyBase64: msg.bodyBase64 });
            } else {
              await LocalServer.wsSend({ connectionId: msg.connectionId, text: `echo: ${msg.text}` });
            }
          } else if (msg.routeId === 'e2e-ws-stop' && msg.text === 'stop') {
            await LocalServer.stopWebSocketServer();
          }
        } catch (error) {
          details.lastWsEventError = String((error && error.message) || error).slice(0, 160);
        }
      }),
    );
    handles.push(await LocalServer.addListener('wsClose', () => {
      wsCloseEvents += 1;
    }));

    // ---------------------------------------------------------------- 静态服务
    const staticInfo = await LocalServer.startStaticServer({
      rootDir: root,
      port: staticPort,
      accessControl: { allowedOrigins: PROBE_ALLOWED_ORIGINS, allowMissingOrigin: true },
    });
    record('staticStarted', staticInfo.running === true && staticInfo.port === staticPort);
    record('staticBaseUrl', staticInfo.baseUrl === `http://127.0.0.1:${staticPort}`);
    record('staticRoot', staticInfo.rootPath === root || staticInfo.rootPath.endsWith(`/${ROOT_NAME}`));
    record('staticDefaults', staticInfo.enableRange === true && staticInfo.cacheControl === 'no-store');
    record('staticIdempotent', (await LocalServer.startStaticServer({ rootDir: root, port: staticPort })).port === staticPort);
    record('staticAcl', staticInfo.accessControl.requireToken === false && staticInfo.accessControl.allowedOrigins[0] === PROBE_ALLOWED_ORIGIN);

    // ---------------------------------------------------------------- API 服务
    const apiInfo = await LocalServer.startApiServer({
      port: apiPort,
      jsTimeoutMs: 1500,
      accessControl,
      routes: [{ id: 'e2e-dynamic', method: 'GET', path: '/api/js/dynamic', description: '探针动态路由' }],
    });
    record('apiStarted', apiInfo.running === true && apiInfo.port === apiPort);
    record('apiBaseUrl', apiInfo.baseUrl === `http://127.0.0.1:${apiPort}`);
    record('apiNativeRoutes', apiInfo.nativeRouteCount >= 5);
    record('apiJsRoutes', apiInfo.jsRouteCount === 1);
    record('apiAcl', apiInfo.accessControl.requireToken === true && apiInfo.accessControl.tokenCount === 1);
    record('apiTimeout', apiInfo.jsTimeoutMs === 1500);

    // ---------------------------------------------------------------- WebSocket 服务
    const wsSeedRoutes = [
      { id: 'e2e-ws-echo', path: '/ws/js/echo', description: '探针 WS JS 回显' },
      { id: 'e2e-ws-welcome', path: '/ws/js/welcome', description: '连接即欢迎' },
      { id: 'e2e-ws-kick', path: '/ws/js/kick', description: '连接即踢出' },
      { id: 'e2e-ws-stop', path: '/ws/js/stop', description: '收到 stop 后停止 WS 服务' },
      { id: 'e2e-ws-disabled', path: '/ws/js/disabled', enabled: false, description: '禁用的 WS 路由' },
    ];
    const wsInfo = await LocalServer.startWebSocketServer({
      port: wsPort,
      maxMessageBytes: 256 * 1024,
      accessControl,
      routes: wsSeedRoutes,
    });
    record('wsStarted', wsInfo.running === true && wsInfo.port === wsPort);
    record('wsBaseUrl', wsInfo.baseUrl === `ws://127.0.0.1:${wsPort}`);
    record('wsNativeRoutes', wsInfo.nativeRouteCount >= 4);
    record('wsJsRoutes', wsInfo.jsRouteCount === 5);
    record('wsAcl', wsInfo.accessControl.requireToken === true && wsInfo.accessControl.tokenCount === 1);
    record('wsMaxMessageBytes', wsInfo.maxMessageBytes === 256 * 1024);

    const wsListed = await LocalServer.listWsRoutes();
    const wsIds = wsListed.routes.map((route) => route.id);
    record('wsListRoutes', wsIds.includes('ws.echo') && wsIds.includes('e2e-ws-echo') && wsListed.summary.js === 5);
    record('wsListShape', wsListed.routes.every((route) => typeof route.path === 'string' && typeof route.enabled === 'boolean'));
    const wsDisabled = await LocalServer.setWsRouteEnabled({ routeId: 'e2e-ws-disabled', enabled: true });
    record('wsEnableRoute', wsDisabled.enabled === true);
    await LocalServer.setWsRouteEnabled({ routeId: 'e2e-ws-disabled', enabled: false });
    const wsAdded = await LocalServer.addWsRoute({ id: 'e2e-ws-temp', path: '/ws/js/temp', description: '临时 WS 路由' });
    record('wsAddRoute', wsAdded.id === 'e2e-ws-temp' && wsAdded.source === 'js' && wsAdded.enabled === true);
    record('wsRemoveRoute', (await LocalServer.removeWsRoute({ routeId: 'e2e-ws-temp' })).removed === true);
    const wsNativeRemoval = await LocalServer.removeWsRoute({ routeId: 'ws.echo' });
    record('wsRemoveNative', wsNativeRemoval.removed === false && wsNativeRemoval.reason === 'NATIVE_ROUTE');
    const wsSendUnknown = await LocalServer.wsSend({ connectionId: 'ws-does-not-exist', text: 'x' });
    record('wsSendUnknown', wsSendUnknown.ok === false && wsSendUnknown.reason === 'UNKNOWN_CONNECTION');
    const wsSendInvalid = await LocalServer.wsSend({ connectionId: 'ws-does-not-exist' });
    record('wsSendInvalid', wsSendInvalid.ok === false && wsSendInvalid.reason === 'INVALID_MESSAGE');
    const wsCloseInvalid = await LocalServer.wsCloseConnection({ connectionId: 'ws-does-not-exist', code: 999 });
    record('wsCloseInvalid', wsCloseInvalid.ok === false && wsCloseInvalid.reason === 'INVALID_CODE');
    const listed = await LocalServer.listRoutes();
    const ids = listed.routes.map((route) => route.id);
    record('listRoutes', ids.includes('native.health') && ids.includes('native.js') && ids.includes('e2e-dynamic'));
    record('listSummary', listed.summary.total === listed.routes.length && listed.summary.native >= 5);
    record('listRouteShape', listed.routes.every((route) => typeof route.path === 'string' && typeof route.enabled === 'boolean'));

    // 禁用 / 启用
    const disabled = await LocalServer.setRouteEnabled({ routeId: 'native.user', enabled: false });
    record('disableRoute', disabled.enabled === false);
    // 保持 native.user 禁用：宿主 E2E 用它验证 E_ROUTE_DISABLED

    // 状态跨启停保留
    await LocalServer.setRouteEnabled({ routeId: 'native.upper', enabled: false });
    await LocalServer.stopApiServer();
    record('jsRoutesRemovedOnStop', (await LocalServer.listRoutes()).summary.js === 0);
    // HTTP（API）停掉不影响 WebSocket 服务
    record('wsSurvivesApiStop', (await LocalServer.getWebSocketServerInfo()).running === true);
    const restarted = await LocalServer.startApiServer({ port: apiPort, accessControl, jsTimeoutMs: 1500 });
    record('apiRestarted', restarted.running === true && restarted.port === apiPort);
    record(
      'wsSurvivesApiRestart',
      (await LocalServer.getWebSocketServerInfo()).running === true && (await LocalServer.getWebSocketServerInfo()).port === wsPort,
    );
    const afterRestart = await LocalServer.listRoutes();
    const upper = afterRestart.routes.find((route) => route.id === 'native.upper');
    record('enabledStatePersists', !!upper && upper.enabled === false);
    await LocalServer.setRouteEnabled({ routeId: 'native.upper', enabled: true });
    // 重启后 JS 路由没了，重新加上
    await LocalServer.addRoute({ id: 'e2e-dynamic', method: 'GET', path: '/api/js/dynamic', description: '探针动态路由' });
    await LocalServer.addRoute({ id: 'e2e-head', method: 'HEAD', path: '/api/head-only', description: 'HEAD-only 路由' });
    await LocalServer.addRoute({ id: 'e2e-204', method: 'GET', path: '/api/js/204-body', description: '204 带 body 的协议检查' });
    await LocalServer.addRoute({ id: 'e2e-dup-header', method: 'GET', path: '/api/js/dup-header', description: '重复响应头检查' });

    // ---------------------------------------------------------------- 路由增删边界
    const added = await LocalServer.addRoute({ id: 'e2e-temp', method: 'GET', path: '/api/js/temp' });
    record('addRoute', added.id === 'e2e-temp' && added.source === 'js' && added.enabled === true);
    let duplicateRejected = false;
    try {
      await LocalServer.addRoute({ id: 'e2e-temp', method: 'GET', path: '/api/js/temp2' });
    } catch (error) {
      duplicateRejected = String((error && error.message) || error).includes('DUPLICATE_ROUTE_ID');
    }
    record('duplicateRouteRejected', duplicateRejected);
    let invalidPathRejected = false;
    try {
      await LocalServer.addRoute({ method: 'GET', path: 'no-slash' });
    } catch (error) {
      invalidPathRejected = String((error && error.message) || error).includes('INVALID_ROUTE_PATH');
    }
    record('invalidPathRejected', invalidPathRejected);

    // 路由 path 里带 ? / # 永远匹配不到（它们属于 query/fragment），必须拒绝
    let queryPathRejected = false;
    try {
      await LocalServer.addRoute({ method: 'GET', path: '/api/js/temp?x=1' });
    } catch (error) {
      queryPathRejected = String((error && error.message) || error).includes('INVALID_ROUTE_PATH');
    }
    record('queryPathRejected', queryPathRejected);
    record('removeRoute', (await LocalServer.removeRoute({ routeId: 'e2e-temp' })).removed === true);
    const nativeRemoval = await LocalServer.removeRoute({ routeId: 'native.health' });
    record('removeNativeRejected', nativeRemoval.removed === false && nativeRemoval.reason === 'NATIVE_ROUTE');
    record('removeUnknown', (await LocalServer.removeRoute({ routeId: 'nope' })).reason === 'NOT_FOUND');

    // ---------------------------------------------------------------- respondToRequest 边界
    const unknown = await LocalServer.respondToRequest({ requestId: 'req-does-not-exist', bodyBase64: '' });
    record('respondUnknown', unknown.ok === false && unknown.reason === 'UNKNOWN_REQUEST');
    const badBase64 = await LocalServer.respondToRequest({ requestId: 'req-does-not-exist', bodyBase64: '!!!' });
    record('respondInvalidBase64', badBase64.ok === false && badBase64.reason === 'INVALID_BASE64');
    record('eventsRegistered', typeof requestEvents === 'number' && stateEvents >= 2);

    // ---------------------------------------------------------------- WS 独立启停（不影响 HTTP）
    const wsStopped = await LocalServer.stopWebSocketServer();
    record(
      'wsStopKeepsHttp',
      wsStopped.running === false
        && (await LocalServer.getApiServerInfo()).running === true
        && (await LocalServer.getStaticServerInfo()).running === true,
    );
    record('wsJsRoutesRemovedOnStop', (await LocalServer.listWsRoutes()).summary.js === 0);
    const wsRestarted = await LocalServer.startWebSocketServer({
      port: wsPort,
      maxMessageBytes: 256 * 1024,
      accessControl,
      routes: wsSeedRoutes,
    });
    record(
      'wsRestartKeepsHttp',
      wsRestarted.running === true
        && wsRestarted.port === wsPort
        && wsRestarted.jsRouteCount === 5
        && (await LocalServer.getApiServerInfo()).running === true
        && (await LocalServer.getStaticServerInfo()).running === true,
    );

    // ---------------------------------------------------------------- WebView fetch（信息性）
    // 不判失败：iOS 上 capacitor:// 页面 fetch http://127.0.0.1 可能被混合内容策略拦住，
    // 插件本身不依赖它（外部客户端 / 桥事件才是主路径）。
    try {
      const fetchT = async (url, init = {}, ms = 4000) => {
        const controller = new AbortController();
        const timer = setTimeout(() => controller.abort(), ms);
        try {
          return await fetch(url, { ...init, signal: controller.signal, cache: 'no-store' });
        } finally {
          clearTimeout(timer);
        }
      };
      const res = await fetchT(`http://127.0.0.1:${staticPort}/hello.txt`);
      details.jsFetchStatic = { status: res.status, body: (await res.text()).slice(0, 40) };
      const apiRes = await fetchT(`http://127.0.0.1:${apiPort}/api/health`, {
        headers: { Authorization: `Bearer ${PROBE_TOKEN}` },
      });
      details.jsFetchApi = { status: apiRes.status, body: (await apiRes.text()).slice(0, 80) };
      record('jsFetchStatic', details.jsFetchStatic.status === 200 && details.jsFetchStatic.body.includes('hello-local-server'));
      record('jsFetchApi', details.jsFetchApi.status === 200 && details.jsFetchApi.body.includes('"ok":true'));
    } catch (error) {
      details.jsFetch = { skipped: String((error && error.message) || error).slice(0, 160) };
      checks.jsFetchStatic = true; // 记为通过，真实 HTTP 由宿主脚本验证
      checks.jsFetchApi = true;
    }

    // ---------------------------------------------------------------- 并发（本地 fetch 不保证，跳过）
    const elapsed = Date.now() - startedAt;
    const failed = Object.keys(checks).filter((key) => checks[key] !== true);
    const result = {
      ok: failed.length === 0,
      platform: Capacitor.getPlatform(),
      checks,
      failed,
      details,
      staticBase: `http://127.0.0.1:${staticPort}`,
      apiBase: `http://127.0.0.1:${apiPort}`,
      wsBase: `ws://127.0.0.1:${wsPort}`,
      token: PROBE_TOKEN,
      allowedOrigin: PROBE_ALLOWED_ORIGIN,
      jsRoutes: router.routes,
      requestEvents,
      logEvents,
      stateEvents,
      slowRequests,
      elapsedMs: elapsed,
      // 提醒宿主脚本：服务仍在运行
      serversLeftRunning: true,
    };
    console.log('PLUGIN_LOCALSERVER ' + JSON.stringify(result).slice(0, 1800));
    return result;
  } catch (error) {
    const result = {
      ok: false,
      platform: Capacitor.getPlatform(),
      checks,
      details,
      fatal: String((error && error.message) || error).slice(0, 300),
    };
    console.log('PLUGIN_LOCALSERVER ' + JSON.stringify(result).slice(0, 1800));
    return result;
  } finally {
    // 注意：故意**不**移除 handles / 不停服务——宿主 E2E 需要它们继续工作。
    void handles;
  }
}

/**
 * 停掉探针启动的两个服务（宿主 E2E 跑完后可调用；CI 里直接杀 App 也行）。
 */
export async function stopLocalServerProbe() {
  await LocalServer.stopWebSocketServer();
  await LocalServer.stopApiServer();
  await LocalServer.stopStaticServer();
  await LocalServer.removeAllListeners();
  return { stopped: true };
}
