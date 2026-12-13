// capacitor-local-server / JS 工具自检（Node 直接跑源码，Node 22.18+ 支持 .ts 类型剥离）
//
//   node scripts/selftest-helpers.mjs
//
// 覆盖：base64 往返（UTF-8 / 二进制 / 大体积）、路由路径匹配、JS 路由表、响应构造。
import {
  base64ToBytes,
  base64ToText,
  binaryResponse,
  bytesToBase64,
  compileRoutePath,
  createJsRouter,
  emptyResponse,
  jsonResponse,
  jsonToBase64,
  matchRoutePath,
  textResponse,
  textToBase64,
  toRespondOptions,
} from '../src/helpers.ts';

const results = [];
let failed = 0;

function check(name, fn) {
  try {
    const value = fn();
    results.push({ name, ok: true });
    return value;
  } catch (error) {
    failed += 1;
    results.push({ name, ok: false, error: String((error && error.message) || error) });
    return undefined;
  }
}

function assert(condition, message) {
  if (!condition) {
    throw new Error(message);
  }
}

function eq(actual, expected, message) {
  const a = JSON.stringify(actual);
  const b = JSON.stringify(expected);
  if (a !== b) {
    throw new Error(`${message}: ${a} !== ${b}`);
  }
}

// ---------------------------------------------------------------- base64

check('base64/empty', () => {
  eq(bytesToBase64(new Uint8Array(0)), '', 'empty bytes');
  eq(base64ToBytes(''), new Uint8Array(0), 'empty string');
  eq(base64ToText(''), '', 'empty text');
});

check('base64/ascii', () => {
  eq(textToBase64('hello'), 'aGVsbG8=', 'hello');
  eq(base64ToText('aGVsbG8='), 'hello', 'hello back');
});

check('base64/utf8', () => {
  const text = '你好，世界 🚀 \u0000 \t\n';
  eq(base64ToText(textToBase64(text)), text, 'utf8 round trip');
});

check('base64/binary-all-bytes', () => {
  const bytes = new Uint8Array(256);
  for (let i = 0; i < 256; i += 1) bytes[i] = i;
  const decoded = base64ToBytes(bytesToBase64(bytes));
  eq(decoded.length, 256, 'length');
  for (let i = 0; i < 256; i += 1) assert(decoded[i] === i, `byte ${i}`);
});

check('base64/large-1mb', () => {
  const size = 1024 * 1024 + 7;
  const bytes = new Uint8Array(size);
  for (let i = 0; i < size; i += 1) bytes[i] = (i * 31) & 0xff;
  const b64 = bytesToBase64(bytes);
  b64MatchesLength(b64, size);
  const decoded = base64ToBytes(b64);
  eq(decoded.length, size, 'length');
  assert(decoded[12345] === bytes[12345], 'spot check');
});

function b64MatchesLength(b64, size) {
  const expected = Math.ceil(size / 3) * 4;
  eq(b64.length, expected, 'base64 length');
}

check('base64/whitespace-and-invalid', () => {
  eq(base64ToText('aGVs\nbG8g'), 'hello ', 'whitespace ignored');
  let threw = false;
  try {
    base64ToBytes('!!!not base64!!!');
  } catch (error) {
    threw = String(error.message) === 'INVALID_BASE64';
  }
  assert(threw, 'invalid base64 should throw INVALID_BASE64');
});

check('base64/json', () => {
  eq(base64ToText(jsonToBase64({ a: 1, b: '中文' })), '{"a":1,"b":"中文"}', 'json');
});

// ---------------------------------------------------------------- 路径匹配

check('path/compile', () => {
  const exact = compileRoutePath('/api/users');
  eq(exact.segments.length, 2, 'segments');
  const param = compileRoutePath('/api/users/:id');
  eq(param.segments[2], { kind: 'param', name: 'id' }, 'param segment');
  const wild = compileRoutePath('/files/*');
  eq(wild.segments[1], { kind: 'wildcard' }, 'wildcard');
  // 只有"能匹配同一个请求路径"的模式之间比较分数才有意义
  assert(
    compileRoutePath('/api/users/me').score > param.score,
    'literal should outrank param',
  );
  assert(param.score > compileRoutePath('/api/users/*').score, 'param should outrank wildcard');
  assert(compileRoutePath('/api/users/*').score > compileRoutePath('/api/*').score, 'longer prefix wins');
  assert(wild.score > 0, 'wildcard score');
});

check('path/compile-invalid', () => {
  for (const bad of ['api/x', '', '*', '/a/*/b', '/a/:', '/a/:1x']) {
    let threw = false;
    try {
      compileRoutePath(bad);
    } catch (error) {
      threw = true;
    }
    assert(threw, `should reject ${JSON.stringify(bad)}`);
  }
});

check('path/match', () => {
  eq(matchRoutePath(compileRoutePath('/'), '/'), {}, 'root');
  eq(matchRoutePath(compileRoutePath('/api/users'), '/api/users'), {}, 'exact');
  eq(matchRoutePath(compileRoutePath('/api/users'), '/api/users/'), {}, 'trailing slash');
  eq(matchRoutePath(compileRoutePath('/api/users'), '/api/users/1'), null, 'too long');
  eq(matchRoutePath(compileRoutePath('/api/users'), '/api'), null, 'too short');
  eq(matchRoutePath(compileRoutePath('/api/users'), '/api/USERS'), null, 'case sensitive');
  eq(matchRoutePath(compileRoutePath('/api/users/:id'), '/api/users/42'), { id: '42' }, 'param');
  eq(matchRoutePath(compileRoutePath('/api/users/:id/posts/:post'), '/api/users/7/posts/9'), {
    id: '7',
    post: '9',
  }, 'two params');
  eq(matchRoutePath(compileRoutePath('/files/*'), '/files/a/b/c.txt'), {}, 'wildcard');
  eq(matchRoutePath(compileRoutePath('/files/*'), '/files'), {}, 'wildcard empty');
  eq(matchRoutePath(compileRoutePath('/api/*'), '/apiary'), null, 'wildcard needs prefix');
});

// ---------------------------------------------------------------- JS 路由表

function fakeRequest(overrides = {}) {
  return {
    requestId: 'req-1',
    routeId: 'route-1',
    routePath: '/api/*',
    method: 'GET',
    path: '/api/hello',
    url: '/api/hello?x=1',
    query: { x: '1' },
    headers: {},
    params: {},
    bodyBase64: '',
    bodyBytes: 0,
    contentType: '',
    remoteAddress: '127.0.0.1',
    receivedAt: Date.now(),
    timeoutMs: 30000,
    ...overrides,
  };
}

await (async () => {
  const router = createJsRouter({
    'GET /api/hello': () => jsonResponse({ ok: true }),
    'POST /api/echo': (req) => textResponse(base64ToText(req.bodyBase64)),
    '/api/anything': () => textResponse('any'),
    'GET /api/users/:id': (req) => jsonResponse({ id: req.params.id }),
    'GET /api/users/*': () => textResponse('fallback'),
  });

  check('router/meta', () => {
    eq(router.size, 5, 'size');
    assert(router.routes.includes('GET /api/hello'), 'routes list');
  });

  check('router/method', () => {
    assert(router.match('GET', '/api/hello') !== null, 'GET match');
    eq(router.match('POST', '/api/hello'), null, 'POST should not match GET');
    assert(router.match('HEAD', '/api/hello') !== null, 'HEAD falls back to GET');
  });

  check('router/head-route', () => {
    const headOnly = createJsRouter({ 'HEAD /h': () => undefined, 'GET /g': () => undefined });
    eq(headOnly.match('HEAD', '/h').route, 'HEAD /h', 'HEAD route matches HEAD');
    eq(headOnly.match('GET', '/h'), null, 'GET must not match a HEAD route');
    eq(headOnly.match('HEAD', '/g').route, 'GET /g', 'HEAD falls back to GET route');
  });

  check('router/specificity', () => {
    eq(router.match('GET', '/api/users/42').route, 'GET /api/users/:id', 'param beats wildcard');
    eq(router.match('GET', '/api/users/42/posts').route, 'GET /api/users/*', 'wildcard');
    eq(router.match('GET', '/api/anything').route, '/api/anything', 'ANY route');
  });

  check('router/params', () => {
    eq(router.match('GET', '/api/users/42').params, { id: '42' }, 'params');
  });

  check('router/respond-json', async () => {
    const options = await router.respond(fakeRequest());
    eq(options.status, 200, 'status');
    eq(options.headers['Content-Type'], 'application/json; charset=utf-8', 'content type');
    eq(JSON.parse(base64ToText(options.bodyBase64)), { ok: true }, 'body');
  });

  check('router/respond-text-echo', async () => {
    const options = await router.respond(
      fakeRequest({ method: 'POST', path: '/api/echo', bodyBase64: textToBase64('hi 中文') }),
    );
    eq(base64ToText(options.bodyBase64), 'hi 中文', 'echo');
  });

  check('router/respond-no-match', async () => {
    eq(await router.respond(fakeRequest({ path: '/nope' })), undefined, 'undefined when no match');
  });

  check('router/fallback', async () => {
    const withFallback = createJsRouter({}, { fallback: () => textResponse('fallback') });
    const options = await withFallback.respond(fakeRequest({ path: '/whatever' }));
    eq(base64ToText(options.bodyBase64), 'fallback', 'fallback body');
  });

  check('router/undefined-result', async () => {
    const manual = createJsRouter({ '/manual': () => undefined });
    eq(await manual.respond(fakeRequest({ path: '/manual' })), undefined, 'void result');
  });

  check('router/invalid', () => {
    let threw = false;
    try {
      createJsRouter({ 'get /bad': () => undefined, '/x': 1 });
    } catch (error) {
      threw = true;
    }
    assert(threw, 'non-function handler should throw');
    threw = false;
    try {
      createJsRouter({ 'BOGUS /x': () => undefined });
    } catch (error) {
      threw = true;
    }
    assert(threw, 'bad method should throw');
  });
})();

// ---------------------------------------------------------------- 响应构造

check('response/builders', () => {
  const json = jsonResponse({ a: 1 }, { status: 201 });
  eq(json.status, 201, 'status');
  eq(json.headers['Content-Type'], 'application/json; charset=utf-8', 'json type');
  const text = textResponse('x');
  eq(text.headers['Content-Type'], 'text/plain; charset=utf-8', 'text type');
  const bin = binaryResponse(new Uint8Array([1, 2, 3]), 'image/png');
  eq(bin.headers['Content-Type'], 'image/png', 'binary type');
  eq(emptyResponse().status, 204, 'empty status');
});

check('response/content-type-merge', () => {
  // 用户用小写 / 全大写 Content-Type 覆盖时，结果里只能有一个 Content-Type 键
  const text = textResponse('x', { headers: { 'content-type': 'text/csv' } });
  const keys = Object.keys(text.headers).filter((key) => key.toLowerCase() === 'content-type');
  eq(keys.length, 1, 'only one content-type key');
  eq(text.headers['content-type'], 'text/csv', 'user override wins');

  const json = jsonResponse({ a: 1 }, { headers: { 'CONTENT-TYPE': 'application/vnd.api+json' } });
  const jsonKeys = Object.keys(json.headers).filter((key) => key.toLowerCase() === 'content-type');
  eq(jsonKeys.length, 1, 'json: only one content-type key');
  eq(json.headers['CONTENT-TYPE'], 'application/vnd.api+json', 'json: user override wins');
});

check('response/to-options', () => {
  const options = toRespondOptions('r1', jsonResponse({ a: 1 }));
  eq(options.requestId, 'r1', 'requestId');
  eq(JSON.parse(base64ToText(options.bodyBase64)), { a: 1 }, 'body');
  const custom = toRespondOptions('r2', {
    status: 404,
    headers: { 'X-Test': '1' },
    contentType: 'text/plain',
    body: 'nope',
  });
  eq(custom.status, 404, 'custom status');
  eq(custom.headers['X-Test'], '1', 'custom header');
  eq(custom.contentType, 'text/plain', 'contentType convenience field');
  const buffer = new Uint8Array([9, 8, 7]).buffer;
  eq(Array.from(base64ToBytes(toRespondOptions('r3', binaryResponse(buffer, 'x/y')).bodyBase64)), [9, 8, 7], 'arraybuffer body');
});

// ---------------------------------------------------------------- 报告

const ok = failed === 0;
const report = { ok, total: results.length, failed, failures: results.filter((r) => !r.ok) };
console.log('LOCAL_SERVER_JS_SELFTEST ' + JSON.stringify(report));
if (!ok) {
  for (const failure of report.failures) {
    console.error(`✗ ${failure.name}: ${failure.error}`);
  }
  process.exit(1);
}
console.log(`✓ ${results.length} checks passed`);
