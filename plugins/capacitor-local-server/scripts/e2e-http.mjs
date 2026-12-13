// capacitor-local-server 宿主侧 HTTP 端到端测试
//
// 用法（服务已经由 App 里的探针启动并保持运行）：
//   node plugins/capacitor-local-server/scripts/e2e-http.mjs \
//     --static http://127.0.0.1:18090 --api http://127.0.0.1:18091 --token ls-e2e-token
//
// Android：先 `adb forward tcp:18090 tcp:18090 && adb forward tcp:18091 tcp:18091`
//          （App 内的探针在 18090/18091 上起了静态 / API 服务）。
// iOS 模拟器：模拟器与宿主共享 loopback，直接跑即可。
//
// 覆盖：静态文件（index/HEAD/Range/404/穿越/隐藏/中文/大文件/CORS）、
//       API（token / Origin / 方法不允许 / 路由禁用 / JS 转发 / 二进制回环 /
//       base64 大响应 / JS 超时 / 预检 / 405 / 404 / 413 / 411 / 并发）。
import http from 'node:http';
import net from 'node:net';
import { createHash } from 'node:crypto';

// ---------------------------------------------------------------- 参数

function parseArgs(argv) {
  const args = {};
  for (let i = 0; i < argv.length; i += 1) {
    const item = argv[i];
    if (!item.startsWith('--')) continue;
    const key = item.slice(2);
    const next = argv[i + 1];
    if (next && !next.startsWith('--')) {
      args[key] = next;
      i += 1;
    } else {
      args[key] = true;
    }
  }
  return args;
}

const args = parseArgs(process.argv.slice(2));
const STATIC_BASE = (args.static || 'http://127.0.0.1:18090').replace(/\/$/, '');
const API_BASE = (args.api || 'http://127.0.0.1:18091').replace(/\/$/, '');
const TOKEN = args.token || 'ls-e2e-token';
const ORIGIN = args.origin || 'http://localhost';
const staticPort = Number(new URL(STATIC_BASE).port || 80);
const apiPort = Number(new URL(API_BASE).port || 80);

// ---------------------------------------------------------------- 断言

const results = [];

function ok(name, detail) {
  results.push({ name, ok: true, detail });
}

function fail(name, detail) {
  results.push({ name, ok: false, detail });
}

async function check(name, fn) {
  try {
    await fn();
    ok(name);
  } catch (error) {
    fail(name, String((error && error.message) || error).slice(0, 300));
  }
}

function assert(condition, message) {
  if (!condition) {
    throw new Error(message);
  }
}

function assertEqual(actual, expected, message) {
  if (actual !== expected) {
    throw new Error(`${message}: expected ${JSON.stringify(expected)}, got ${JSON.stringify(actual)}`);
  }
}

function assertIncludes(haystack, needle, message) {
  if (!String(haystack).includes(needle)) {
    throw new Error(`${message}: ${JSON.stringify(String(haystack).slice(0, 200))} does not include ${JSON.stringify(needle)}`);
  }
}

// ---------------------------------------------------------------- HTTP 工具

function request(port, { method = 'GET', path = '/', headers = {}, body = null, timeoutMs = 15000 } = {}) {
  return new Promise((resolve, reject) => {
    const started = Date.now();
    const payload = body == null ? null : Buffer.isBuffer(body) ? body : Buffer.from(body);
    const finalHeaders = { ...headers };
    if (payload && finalHeaders['content-length'] == null && finalHeaders['Content-Length'] == null) {
      finalHeaders['Content-Length'] = String(payload.length);
    }
    const req = http.request(
      { host: '127.0.0.1', port, method, path, headers: finalHeaders, agent: false },
      (res) => {
        const chunks = [];
        res.on('data', (chunk) => chunks.push(chunk));
        res.on('end', () => {
          resolve({
            status: res.statusCode,
            headers: res.headers,
            body: Buffer.concat(chunks),
            durationMs: Date.now() - started,
          });
        });
      },
    );
    req.setTimeout(timeoutMs, () => req.destroy(new Error(`timeout after ${timeoutMs}ms`)));
    req.on('error', reject);
    if (payload && payload.length > 0) req.write(payload);
    req.end();
  });
}

/** 原始 socket 交换：用来发不合规请求（chunked / 超大 Content-Length / 乱码）。 */
function rawExchange(port, requestText, { timeoutMs = 8000 } = {}) {
  return new Promise((resolve, reject) => {
    const started = Date.now();
    const socket = net.connect(port, '127.0.0.1');
    let data = Buffer.alloc(0);
    let settled = false;
    const finish = () => {
      if (settled) return;
      settled = true;
      socket.destroy();
      const text = data.toString('latin1');
      const statusMatch = /^HTTP\/1\.[01] (\d{3})/.exec(text);
      const headerEnd = text.indexOf('\r\n\r\n');
      const head = headerEnd >= 0 ? text.slice(0, headerEnd) : text;
      const body = headerEnd >= 0 ? data.subarray(headerEnd + 4) : Buffer.alloc(0);
      resolve({
        status: statusMatch ? Number(statusMatch[1]) : 0,
        headers: head,
        body: body.toString('utf8'),
        durationMs: Date.now() - started,
      });
    };
    socket.setTimeout(timeoutMs, () => {
      finish();
    });
    socket.on('connect', () => {
      socket.write(requestText);
    });
    socket.on('data', (chunk) => {
      data = Buffer.concat([data, chunk]);
      if (data.includes('\r\n\r\n')) {
        // 有响应体时等 close；没有响应体（或者客户端只发了头部）就尽快结束
        const text = data.toString('latin1');
        const match = /Content-Length: (\d+)/i.exec(text);
        const headerEnd = text.indexOf('\r\n\r\n');
        if (match && headerEnd >= 0 && data.length >= headerEnd + 4 + Number(match[1])) {
          finish();
        }
      }
    });
    socket.on('end', finish);
    socket.on('close', finish);
    socket.on('error', (error) => {
      if (settled) return;
      settled = true;
      reject(error);
    });
  });
}

function json(response) {
  return JSON.parse(response.body.toString('utf8'));
}

/**
 * 带 `Expect: 100-continue` 的原始 POST：先只发请求头，**等服务器回 100** 再发 body。
 *
 * 用于验证服务端在收 body 之前先回 `100 Continue`（curl 对大请求体会自动这么做；
 * 不回的话客户端会白等 ~1s）。用裸 socket 而不是 `http.request`，避免 Node 客户端
 * 对 100-continue 的自动行为干扰断言。
 */
function expectContinueExchange(port, { headerText, body, timeoutMs = 10000 }) {
  return new Promise((resolve, reject) => {
    const payload = Buffer.isBuffer(body) ? body : Buffer.from(body);
    const socket = net.connect(port, '127.0.0.1');
    const chunks = [];
    let sawContinue = false;
    let settled = false;
    const timer = setTimeout(() => {
      if (settled) return;
      settled = true;
      socket.destroy();
      reject(new Error(`timeout after ${timeoutMs}ms (sawContinue=${sawContinue})`));
    }, timeoutMs);
    const finish = () => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      const text = Buffer.concat(chunks).toString('latin1');
      const idx = text.lastIndexOf('HTTP/1.1 ');
      const headEnd = text.indexOf('\r\n\r\n', idx);
      resolve({
        continued: sawContinue,
        status: Number(text.slice(idx + 9, idx + 12)),
        body: Buffer.from(text.slice(headEnd + 4), 'latin1'),
      });
    };
    socket.on('error', (error) => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      reject(error);
    });
    socket.on('data', (chunk) => {
      chunks.push(Buffer.from(chunk));
      const text = Buffer.concat(chunks).toString('latin1');
      if (!sawContinue && text.includes('HTTP/1.1 100 Continue')) {
        sawContinue = true;
        socket.write(payload);
      }
    });
    socket.on('close', finish);
    // 只发请求头；body 等 100 Continue 到达后再发
    socket.write(headerText);
  });
}

function pattern(size) {
  const bytes = Buffer.alloc(size);
  for (let i = 0; i < size; i += 1) {
    bytes[i] = i & 0xff;
  }
  return bytes;
}

const auth = { Authorization: `Bearer ${TOKEN}` };

// ---------------------------------------------------------------- 静态文件服务

async function runStaticTests() {
  await check('static/index', async () => {
    const res = await request(staticPort, { path: '/' });
    assertEqual(res.status, 200, 'status');
    assertIncludes(res.body.toString('utf8'), 'LS_INDEX', 'body');
    assertIncludes(res.headers['content-type'], 'text/html', 'content-type');
    assertEqual(res.headers['accept-ranges'], 'bytes', 'accept-ranges');
    assertEqual(res.headers['connection'], 'close', 'connection');
  });

  await check('static/text-and-length', async () => {
    const res = await request(staticPort, { path: '/hello.txt' });
    assertEqual(res.status, 200, 'status');
    assertEqual(res.body.toString('utf8'), 'hello-local-server', 'body');
    assertEqual(res.headers['content-length'], '18', 'content-length');
    assertIncludes(res.headers['content-type'], 'text/plain', 'content-type');
  });

  await check('static/head', async () => {
    const res = await request(staticPort, { path: '/hello.txt', method: 'HEAD' });
    assertEqual(res.status, 200, 'status');
    assertEqual(res.headers['content-length'], '18', 'content-length');
    assertEqual(res.body.length, 0, 'body must be empty for HEAD');
  });

  await check('static/directory-redirect', async () => {
    const res = await request(staticPort, { path: '/sub' });
    assertEqual(res.status, 302, 'status');
    assertEqual(res.headers.location, '/sub/', 'location');
  });

  await check('static/directory-index', async () => {
    const res = await request(staticPort, { path: '/sub/' });
    assertEqual(res.status, 200, 'status');
    assertIncludes(res.body.toString('utf8'), 'LS_SUB_INDEX', 'body');
  });

  await check('static/404', async () => {
    const res = await request(staticPort, { path: '/missing.txt' });
    assertEqual(res.status, 404, 'status');
    assertEqual(json(res).code, 'E_NOT_FOUND', 'code');
  });

  await check('static/path-traversal', async () => {
    const res = await request(staticPort, { path: '/../secret-outside.txt' });
    assert(res.status === 400 || res.status === 404, `status should be 400/404, got ${res.status}`);
    assert(!res.body.toString('utf8').includes('SHOULD_NOT_BE_SERVED'), 'must not serve outside file');
  });

  await check('static/path-traversal-encoded', async () => {
    const res = await request(staticPort, { path: '/%2e%2e/secret-outside.txt' });
    assert(res.status === 400 || res.status === 404, `status should be 400/404, got ${res.status}`);
    assert(!res.body.toString('utf8').includes('SHOULD_NOT_BE_SERVED'), 'must not serve outside file');
  });

  await check('static/hidden-file', async () => {
    const res = await request(staticPort, { path: '/.hidden.txt' });
    assertEqual(res.status, 404, 'status');
  });

  await check('static/unicode-path', async () => {
    const res = await request(staticPort, { path: '/%E4%B8%AD%E6%96%87.txt' });
    assertEqual(res.status, 200, 'status');
    assertEqual(res.body.toString('utf8'), '中文内容', 'body');
  });

  await check('static/range', async () => {
    const res = await request(staticPort, { path: '/binary.bin', headers: { Range: 'bytes=10-19' } });
    assertEqual(res.status, 206, 'status');
    assertEqual(res.headers['content-range'], 'bytes 10-19/512', 'content-range');
    assertEqual(res.body.length, 10, 'length');
    assertEqual(res.body.toString('hex'), pattern(512).subarray(10, 20).toString('hex'), 'body bytes');
  });

  await check('static/range-suffix', async () => {
    const res = await request(staticPort, { path: '/binary.bin', headers: { Range: 'bytes=-8' } });
    assertEqual(res.status, 206, 'status');
    assertEqual(res.body.toString('hex'), pattern(512).subarray(504).toString('hex'), 'body bytes');
  });

  await check('static/range-invalid', async () => {
    const res = await request(staticPort, { path: '/binary.bin', headers: { Range: 'bytes=999-' } });
    assertEqual(res.status, 416, 'status');
    assertEqual(res.headers['content-range'], 'bytes */512', 'content-range');
    // 非数字的 end：必须是 416，不能退化成整文件 200/206
    const badEnd = await request(staticPort, { path: '/binary.bin', headers: { Range: 'bytes=0-abc' } });
    assertEqual(badEnd.status, 416, 'non-numeric end must be 416');
  });

  await check('static/large-file-1mb', async () => {
    const res = await request(staticPort, { path: '/big.bin', timeoutMs: 30000 });
    assertEqual(res.status, 200, 'status');
    assertEqual(res.body.length, 1024 * 1024, 'length');
    const expected = pattern(1024 * 1024);
    const digestActual = createHash('sha256').update(res.body).digest('hex');
    const digestExpected = createHash('sha256').update(expected).digest('hex');
    assertEqual(digestActual, digestExpected, 'sha256');
  });

  await check('static/method-not-allowed', async () => {
    const res = await request(staticPort, { path: '/hello.txt', method: 'PUT', body: 'x' });
    assertEqual(res.status, 405, 'status');
    assertIncludes(res.headers.allow, 'GET', 'allow');
    assertIncludes(res.headers.allow, 'HEAD', 'allow');
  });

  await check('static/cors-allowed', async () => {
    const res = await request(staticPort, { path: '/hello.txt', headers: { Origin: ORIGIN } });
    assertEqual(res.status, 200, 'status');
    assertEqual(res.headers['access-control-allow-origin'], ORIGIN, 'acao');
  });

  await check('static/cors-denied', async () => {
    const res = await request(staticPort, { path: '/hello.txt', headers: { Origin: 'http://evil.example' } });
    assertEqual(res.status, 403, 'status');
    assertEqual(json(res).code, 'E_ORIGIN_DENIED', 'code');
  });

  await check('static/no-origin-allowed', async () => {
    const res = await request(staticPort, { path: '/hello.txt' });
    assertEqual(res.status, 200, 'status');
  });

  await check('static/raw-bad-request', async () => {
    const res = await rawExchange(staticPort, 'GARBAGE\r\n\r\n');
    assertEqual(res.status, 400, 'status');
  });
}

// ---------------------------------------------------------------- API 服务

async function runApiTests() {
  await check('api/unauthorized', async () => {
    const res = await request(apiPort, { path: '/api/health' });
    assertEqual(res.status, 401, 'status');
    assertEqual(json(res).code, 'E_UNAUTHORIZED', 'code');
    assertIncludes(res.headers['www-authenticate'], 'Bearer', 'www-authenticate');
  });

  await check('api/token-header', async () => {
    const res = await request(apiPort, { path: '/api/health', headers: auth });
    assertEqual(res.status, 200, 'status');
    const body = json(res);
    assertEqual(body.ok, true, 'ok');
    assertEqual(body.server, 'capacitor-local-server', 'server');
    assert(['android', 'ios'].includes(body.platform), `platform: ${body.platform}`);
    assert(typeof body.uptimeMs === 'number' && body.uptimeMs >= 0, 'uptimeMs');
    // 原生路由写的响应头
    assertEqual(res.headers['x-server-platform'], body.platform, 'x-server-platform');
    assertEqual(res.headers['x-route-id'], 'native.health', 'x-route-id');
  });

  await check('api/token-query', async () => {
    const res = await request(apiPort, { path: `/api/health?access_token=${encodeURIComponent(TOKEN)}` });
    assertEqual(res.status, 200, 'status');
  });

  await check('api/cors-allowed', async () => {
    const res = await request(apiPort, { path: '/api/health', headers: { ...auth, Origin: ORIGIN } });
    assertEqual(res.status, 200, 'status');
    assertEqual(res.headers['access-control-allow-origin'], ORIGIN, 'acao');
    assertIncludes(res.headers['access-control-allow-headers'], 'Authorization', 'allow-headers');
  });

  await check('api/cors-denied', async () => {
    const res = await request(apiPort, {
      path: '/api/health',
      headers: { ...auth, Origin: 'http://evil.example' },
    });
    assertEqual(res.status, 403, 'status');
    assertEqual(json(res).code, 'E_ORIGIN_DENIED', 'code');
  });

  await check('api/origin-checked-before-token', async () => {
    const res = await request(apiPort, { path: '/api/health', headers: { Origin: 'http://evil.example' } });
    assertEqual(res.status, 403, 'status');
    assertEqual(json(res).code, 'E_ORIGIN_DENIED', 'code');
  });

  await check('api/echo', async () => {
    const res = await request(apiPort, {
      path: '/api/echo?x=1&y=%E4%B8%AD',
      headers: { ...auth, Origin: ORIGIN, 'X-Custom': 'abc' },
    });
    assertEqual(res.status, 200, 'status');
    const body = json(res);
    assertEqual(body.method, 'GET', 'method');
    assertEqual(body.path, '/api/echo', 'path');
    assertEqual(body.query.x, '1', 'query.x');
    assertEqual(body.query.y, '中', 'query.y');
    assertEqual(body.headers['x-custom'], 'abc', 'headers');
    assertEqual(body.bodyBytes, 0, 'bodyBytes');
  });

  await check('api/native-post-body', async () => {
    const res = await request(apiPort, {
      path: '/api/native/upper',
      method: 'POST',
      headers: { ...auth, 'Content-Type': 'text/plain; charset=utf-8' },
      body: Buffer.from('hello 中文', 'utf8'),
    });
    assertEqual(res.status, 200, 'status');
    const body = json(res);
    assertEqual(body.upper, 'HELLO 中文', 'upper');
    assertEqual(body.bytes, Buffer.byteLength('hello 中文'), 'bytes');
    assertIncludes(body.contentType, 'text/plain', 'contentType');
  });

  await check('api/method-not-allowed', async () => {
    const res = await request(apiPort, { path: '/api/native/upper', headers: auth });
    assertEqual(res.status, 405, 'status');
    assertIncludes(res.headers.allow, 'POST', 'allow');
    assertEqual(json(res).code, 'E_METHOD_NOT_ALLOWED', 'code');
  });

  await check('api/native-request-response-headers', async () => {
    const res = await request(apiPort, {
      path: '/api/native/headers',
      headers: { ...auth, 'X-Client-Tag': 'native-tag' },
    });
    assertEqual(res.status, 200, 'status');
    // 原生处理函数写的响应头
    assertEqual(res.headers['x-response-from'], 'native', 'x-response-from');
    assertEqual(res.headers['x-echo-tag'], 'native-tag', 'x-echo-tag');
    assertEqual(res.headers['x-route-id'], 'native.headers', 'x-route-id');
    // 原生处理函数读到的请求头
    const body = json(res);
    assertEqual(body.tag, 'native-tag', 'body.tag');
    assertEqual(body.headers['x-client-tag'], 'native-tag', 'body.headers.x-client-tag');
    assertEqual(body.headers['authorization'], `Bearer ${TOKEN}`, 'body.headers.authorization');
  });

  await check('api/js-request-response-headers', async () => {
    const res = await request(apiPort, {
      path: '/api/js/headers',
      headers: { ...auth, 'X-Client-Tag': 'js-tag' },
    });
    assertEqual(res.status, 200, 'status');
    // JS 在 respondToRequest({ headers }) 里写的响应头
    assertEqual(res.headers['x-js-source'], 'router', 'x-js-source');
    assertEqual(res.headers['x-echo-tag'], 'js-tag', 'x-echo-tag');
    // JS 在 requestReceived 载荷里读到的请求头
    const body = json(res);
    assertEqual(body.tag, 'js-tag', 'body.tag');
    assertEqual(body.headers['x-client-tag'], 'js-tag', 'body.headers.x-client-tag');
    assertEqual(body.headers['authorization'], `Bearer ${TOKEN}`, 'body.headers.authorization');
  });

  await check('api/duplicate-case-headers', async () => {
    // JS 同时给了 'Content-Type' 和 'content-type'：服务端只能发一个（不能出现重复头）。
    // 具体哪个生效不保证（iOS 的 JS 对象键序不稳定），这里只断言"只有一个"。
    const res = await request(apiPort, { path: '/api/js/dup-header', headers: auth });
    assertEqual(res.status, 200, 'status');
    assertEqual(res.body.toString('utf8'), 'dup', 'body');
    const contentType = String(res.headers['content-type'] || '');
    assert(!contentType.includes(','), `duplicate header must be collapsed, got: ${contentType}`);
    assert(
      ['text/plain', 'application/json'].includes(contentType),
      `unexpected content-type: ${contentType}`,
    );
  });

  await check('api/head-only-route', async () => {
    // HEAD-only 路由：HEAD 命中、GET 不命中（405 + Allow: HEAD）
    const head = await request(apiPort, { path: '/api/head-only', method: 'HEAD', headers: auth });
    assertEqual(head.status, 200, 'HEAD status');
    assertEqual(head.headers['x-head-route'], '1', 'X-Head-Route');
    assertEqual(head.body.length, 0, 'HEAD must not return a body');
    assert(Number(head.headers['content-length']) > 0, 'Content-Length should describe the GET body');
    const get = await request(apiPort, { path: '/api/head-only', headers: auth });
    assertEqual(get.status, 405, 'GET on a HEAD-only route should be 405');
    assertIncludes(get.headers.allow, 'HEAD', 'Allow');
  });

  await check('api/204-with-body-suppressed', async () => {
    const res = await request(apiPort, { path: '/api/js/204-body', headers: auth });
    assertEqual(res.status, 204, 'status');
    assertEqual(res.body.length, 0, '204 must not carry a body');
    assertEqual(res.headers['content-length'], '0', 'content-length');
    assertEqual(res.headers['x-body-should-be-dropped'], '1', 'custom header kept');
  });

  await check('api/disabled-route', async () => {
    const res = await request(apiPort, { path: '/api/users/42', headers: auth });
    assertEqual(res.status, 404, 'status');
    assertEqual(json(res).code, 'E_ROUTE_DISABLED', 'code');
  });

  await check('api/no-route', async () => {
    const res = await request(apiPort, { path: '/api/nope', headers: auth });
    assertEqual(res.status, 404, 'status');
    assertEqual(json(res).code, 'E_NO_ROUTE', 'code');
  });

  await check('api/js-forward-json', async () => {
    const res = await request(apiPort, { path: '/api/js/hello?a=1', headers: { ...auth, Origin: ORIGIN } });
    assertEqual(res.status, 200, 'status');
    const body = json(res);
    assertEqual(body.from, 'js', 'from');
    assertEqual(body.method, 'GET', 'method');
    assertEqual(body.path, '/api/js/hello', 'path');
    assertEqual(body.query.a, '1', 'query');
    assertEqual(body.routeId, 'native.js', 'routeId should be the native catch-all');
    assertEqual(res.headers['access-control-allow-origin'], ORIGIN, 'cors on forwarded response');
  });

  await check('api/js-dynamic-route', async () => {
    const res = await request(apiPort, { path: '/api/js/dynamic', headers: auth });
    assertEqual(res.status, 200, 'status');
    assertEqual(res.body.toString('utf8'), 'dynamic-route-ok', 'body');
  });

  await check('api/js-utf8-text', async () => {
    const res = await request(apiPort, { path: '/api/js/text', headers: auth });
    assertEqual(res.status, 200, 'status');
    assertEqual(res.body.toString('utf8'), '你好，本地服务 🚀', 'utf8 body');
    assertIncludes(res.headers['content-type'], 'text/plain', 'content-type');
  });

  await check('api/js-empty-204', async () => {
    const res = await request(apiPort, { path: '/api/js/empty', headers: auth });
    assertEqual(res.status, 204, 'status');
    assertEqual(res.body.length, 0, 'body');
  });

  await check('api/js-binary-echo-256k', async () => {
    const payload = Buffer.alloc(256 * 1024);
    for (let i = 0; i < payload.length; i += 1) payload[i] = (i * 7 + 13) & 0xff;
    const res = await request(apiPort, {
      path: '/api/js/echo',
      method: 'POST',
      headers: { ...auth, 'Content-Type': 'application/octet-stream' },
      body: payload,
      timeoutMs: 30000,
    });
    assertEqual(res.status, 200, 'status');
    assertEqual(res.body.length, payload.length, 'length');
    assertEqual(res.body.toString('hex'), payload.toString('hex'), 'bytes');
    assertEqual(res.headers['x-echo-bytes'], String(payload.length), 'x-echo-bytes');
    assertIncludes(res.headers['content-type'], 'application/octet-stream', 'content-type');
  });

  await check('api/expect-100-continue', async () => {
    const result = await expectContinueExchange(apiPort, {
      headerText:
        'POST /api/js/echo HTTP/1.1\r\n'
        + 'Host: 127.0.0.1\r\n'
        + `Authorization: Bearer ${TOKEN}\r\n`
        + 'Content-Length: 5\r\n'
        + 'Expect: 100-continue\r\n\r\n',
      body: 'HELLO',
    });
    assertEqual(result.continued, true, 'server must send 100 Continue before the body');
    assertEqual(result.status, 200, 'status');
    assertEqual(result.body.toString('utf8'), 'HELLO', 'echoed body');
  });

  await check('api/js-timeout-504', async () => {
    const res = await request(apiPort, { path: '/api/js/slow', headers: auth, timeoutMs: 15000 });
    assertEqual(res.status, 504, 'status');
    assertEqual(json(res).code, 'E_JS_TIMEOUT', 'code');
    assert(res.durationMs >= 1200, `should wait for jsTimeoutMs, got ${res.durationMs}ms`);
    assert(res.durationMs <= 8000, `should not hang, got ${res.durationMs}ms`);
  });

  await check('api/preflight', async () => {
    const res = await request(apiPort, {
      path: '/api/health',
      method: 'OPTIONS',
      headers: {
        Origin: ORIGIN,
        'Access-Control-Request-Method': 'GET',
        'Access-Control-Request-Headers': 'authorization',
      },
    });
    assertEqual(res.status, 204, 'status');
    assertEqual(res.headers['access-control-allow-origin'], ORIGIN, 'acao');
    assertIncludes(res.headers['access-control-allow-methods'], 'GET', 'allow-methods');
  });

  await check('api/preflight-denied-origin', async () => {
    const res = await request(apiPort, {
      path: '/api/health',
      method: 'OPTIONS',
      headers: { Origin: 'http://evil.example', 'Access-Control-Request-Method': 'GET' },
    });
    assertEqual(res.status, 403, 'status');
  });

  await check('api/preflight-custom-headers', async () => {
    const res = await request(apiPort, {
      path: '/api/health',
      method: 'OPTIONS',
      headers: {
        Origin: ORIGIN,
        'Access-Control-Request-Method': 'GET',
        'Access-Control-Request-Headers': 'x-client-tag, authorization',
      },
    });
    assertEqual(res.status, 204, 'status');
    const allowed = String(res.headers['access-control-allow-headers'] || '').toLowerCase();
    assert(allowed.includes('x-client-tag'), `allow-headers should echo requested headers: ${allowed}`);
    assert(allowed.includes('authorization'), `allow-headers should keep defaults: ${allowed}`);
  });

  await check('api/chunked-rejected-411', async () => {
    const res = await rawExchange(
      apiPort,
      `POST /api/js/echo HTTP/1.1\r\nHost: 127.0.0.1\r\nTransfer-Encoding: chunked\r\nAuthorization: Bearer ${TOKEN}\r\n\r\n3\r\nabc\r\n0\r\n\r\n`,
    );
    assertEqual(res.status, 411, 'status');
    assertIncludes(res.body, 'E_LENGTH_REQUIRED', 'code');
  });

  await check('api/payload-too-large-413', async () => {
    const res = await rawExchange(
      apiPort,
      `POST /api/js/echo HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: ${40 * 1024 * 1024}\r\nAuthorization: Bearer ${TOKEN}\r\n\r\n`,
    );
    assertEqual(res.status, 413, 'status');
    assertIncludes(res.body, 'E_PAYLOAD_TOO_LARGE', 'code');
  });

  await check('api/body-truncated-to-content-length', async () => {
    // 客户端多发 5 字节：服务端只能把 Content-Length 声明的前 5 字节交给处理函数
    const res = await rawExchange(
      apiPort,
      `POST /api/js/echo HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: 5\r\nAuthorization: Bearer ${TOKEN}\r\n\r\n01234EXTRA`,
    );
    assertEqual(res.status, 200, 'status');
    assertEqual(res.body, '01234', 'body should be exactly Content-Length bytes');
  });

  await check('api/headers-too-large-431', async () => {
    const pad = 'x'.repeat(4000);
    let raw = 'GET /api/health HTTP/1.1\r\nHost: 127.0.0.1\r\n';
    for (let i = 0; i < 10; i += 1) raw += `X-Pad-${i}: ${pad}\r\n`;
    raw += '\r\n';
    const res = await rawExchange(apiPort, raw);
    assertEqual(res.status, 431, 'status');
    assertIncludes(res.body, 'E_HEADERS_TOO_LARGE', 'code');
  });

  await check('api/concurrent-8', async () => {
    const responses = await Promise.all(
      Array.from({ length: 8 }, () => request(apiPort, { path: '/api/js/hello?n=1', headers: auth })),
    );
    for (const res of responses) {
      assertEqual(res.status, 200, 'status');
      assertEqual(json(res).from, 'js', 'from');
    }
    const unique = new Set(responses.map((res) => res.body.toString('base64')));
    assertEqual(unique.size, 1, 'all responses should be identical');
  });
}

// ---------------------------------------------------------------- 主流程

async function main() {
  console.log(`static base: ${STATIC_BASE} (port ${staticPort})`);
  console.log(`api base   : ${API_BASE} (port ${apiPort})`);
  console.log('');

  try {
    await runStaticTests();
    await runApiTests();
  } catch (error) {
    fail('harness', String((error && error.message) || error));
  }

  for (const result of results) {
    if (result.ok) {
      console.log(`  ✓ ${result.name}`);
    } else {
      console.log(`  ✗ ${result.name}  ${result.detail || ''}`);
    }
  }

  const failed = results.filter((result) => !result.ok);
  const summary = {
    ok: failed.length === 0,
    passed: results.length - failed.length,
    failed: failed.length,
    failures: failed.map((result) => ({ name: result.name, detail: result.detail })),
  };
  console.log('');
  console.log('LOCAL_SERVER_E2E ' + JSON.stringify(summary));
  if (!summary.ok) {
    process.exit(1);
  }
}

main().catch((error) => {
  console.error('LOCAL_SERVER_E2E fatal: ' + String((error && error.message) || error));
  process.exit(1);
});
