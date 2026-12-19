// capacitor-local-server WebSocket 端到端测试（宿主侧脚本，Node 18+）。
//
// 用法（探针已在 App 内启动 WebSocket 服务，端口 18092，token ls-e2e-token）：
//   node plugins/capacitor-local-server/scripts/e2e-ws.mjs \
//     --url ws://127.0.0.1:18092 --token ls-e2e-token
//
// Android：先 `adb forward tcp:18092 tcp:18092`；iOS 模拟器与宿主共享 loopback。
//
// 为什么用裸 socket 而不是 `ws` 包 / 浏览器 WebSocket：
// - 要能自定义 Authorization / Origin / Sec-WebSocket-Version 等头；
// - 要能发**故意非法**的帧（未 mask、超长、非法 UTF-8、分片）验证协议错误处理。
// 脚本只依赖 Node 内置模块。
import net from 'node:net';
import { createHash, randomBytes } from 'node:crypto';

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
      args[key] = 'true';
    }
  }
  return args;
}

const args = parseArgs(process.argv.slice(2));
const WS_BASE = args.url || 'ws://127.0.0.1:18092';
const TOKEN = args.token || 'ls-e2e-token';
const parsedBase = new URL(WS_BASE);
const PORT = Number(parsedBase.port || 80);
const WS_PATH = parsedBase.pathname && parsedBase.pathname !== '/' ? parsedBase.pathname : '';

const AUTH = { Authorization: `Bearer ${TOKEN}` };
const WS_GUID = '258EAFA5-E914-47DA-95CA-C5AB0DC85B11';

function acceptFor(key) {
  return createHash('sha1').update(key + WS_GUID).digest('base64');
}

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

// ---------------------------------------------------------------- 断言 / 检查框架

function assert(condition, message) {
  if (!condition) throw new Error(message);
}

function assertEqual(actual, expected, label) {
  if (actual !== expected) {
    throw new Error(`${label}: expected ${JSON.stringify(expected)}, got ${JSON.stringify(actual)}`);
  }
}

function assertIncludes(text, part, label) {
  if (!String(text).includes(part)) {
    throw new Error(`${label}: expected to include ${JSON.stringify(part)}, got ${JSON.stringify(String(text).slice(0, 200))}`);
  }
}

let failures = 0;
let passed = 0;

async function check(name, fn) {
  const started = Date.now();
  try {
    await fn();
    passed += 1;
    console.log(`  \u2713 ${name} (${Date.now() - started}ms)`);
  } catch (error) {
    failures += 1;
    const detail = (error && error.stack ? error.stack.split('\n')[0] : String(error));
    console.log(`  \u2717 ${name}  ${error && error.message ? error.message : error}`);
    if (!error || !error.message) console.log(`      ${detail}`);
  }
}

// ---------------------------------------------------------------- WebSocket 原始客户端

function buildHandshakeText(opts = {}) {
  const key = opts.key || randomBytes(16).toString('base64');
  const lines = [`${opts.method || 'GET'} ${opts.target || '/ws/echo'} HTTP/1.1`, `Host: 127.0.0.1:${PORT}`];
  if (opts.upgrade !== false) lines.push(`Upgrade: ${opts.upgrade || 'websocket'}`);
  if (opts.connection !== false) lines.push(`Connection: ${opts.connection || 'Upgrade'}`);
  if (opts.version !== false) lines.push(`Sec-WebSocket-Version: ${opts.version || '13'}`);
  if (opts.key !== false) lines.push(`Sec-WebSocket-Key: ${key}`);
  for (const [name, value] of Object.entries(opts.headers || {})) lines.push(`${name}: ${value}`);
  return { key, text: lines.join('\r\n') + '\r\n\r\n' };
}

/** 握手：101 返回 `{status, headers, acceptOk, client}`；其它状态读 Content-Length 响应体后返回 `{status, headers, body}`。 */
function handshake(opts = {}) {
  return new Promise((resolve, reject) => {
    const { key, text } = buildHandshakeText(opts);
    const socket = net.connect(PORT, '127.0.0.1');
    let buffer = Buffer.alloc(0);
    let done = false;
    let headerEnd = -1;
    let status = 0;
    let headers = {};
    const timer = setTimeout(() => finish(new Error('handshake timeout')), opts.timeoutMs || 8000);
    function finish(error, value) {
      if (done) return;
      done = true;
      clearTimeout(timer);
      socket.destroy();
      if (error) reject(error);
      else resolve(value);
    }
    socket.on('error', (error) => finish(error));
    socket.on('data', (chunk) => {
      buffer = Buffer.concat([buffer, chunk]);
      if (headerEnd < 0) {
        headerEnd = buffer.indexOf('\r\n\r\n');
        if (headerEnd < 0) {
          if (buffer.length > 128 * 1024) finish(new Error('handshake response too large'));
          return;
        }
        const lines = buffer.subarray(0, headerEnd).toString('latin1').split('\r\n');
        const m = /^HTTP\/1\.[01] (\d{3})/.exec(lines[0] || '');
        status = m ? Number(m[1]) : 0;
        for (const line of lines.slice(1)) {
          const idx = line.indexOf(':');
          if (idx > 0) headers[line.slice(0, idx).trim().toLowerCase()] = line.slice(idx + 1).trim();
        }
        if (status === 101) {
          const rest = buffer.subarray(headerEnd + 4);
          done = true;
          clearTimeout(timer);
          socket.removeAllListeners('data');
          socket.removeAllListeners('error');
          socket.on('error', () => {});
          resolve({
            status,
            headers,
            acceptOk: headers['sec-websocket-accept'] === acceptFor(key),
            client: new WsClient(socket, rest),
          });
          return;
        }
      }
      const length = Number(headers['content-length'] || 0);
      if (buffer.length >= headerEnd + 4 + length) {
        const body = buffer.subarray(headerEnd + 4, headerEnd + 4 + length).toString('utf8');
        finish(null, { status, headers, body });
      }
    });
    socket.write(text);
  });
}

function errorCodeOf(result) {
  try {
    return JSON.parse(result.body).code;
  } catch (error) {
    return null;
  }
}

class WsClient {
  constructor(socket, initial) {
    this.socket = socket;
    this.buffer = initial && initial.length ? Buffer.from(initial) : Buffer.alloc(0);
    this.queue = [];
    this.waiters = [];
    this.ended = false;
    socket.on('data', (chunk) => {
      this.buffer = Buffer.concat([this.buffer, chunk]);
      this._parse();
    });
    socket.on('close', () => {
      this.ended = true;
      this._wake();
    });
    socket.on('error', () => {});
    this._parse();
  }

  _parse() {
    while (true) {
      const frame = this._tryFrame();
      if (!frame) break;
      this.queue.push(frame);
      this._wake();
    }
  }

  _tryFrame() {
    const b = this.buffer;
    if (b.length < 2) return null;
    const fin = (b[0] & 0x80) !== 0;
    const opcode = b[0] & 0x0f;
    const masked = (b[1] & 0x80) !== 0;
    let length = b[1] & 0x7f;
    let offset = 2;
    if (length === 126) {
      if (b.length < 4) return null;
      length = b.readUInt16BE(2);
      offset = 4;
    } else if (length === 127) {
      if (b.length < 10) return null;
      const hi = b.readUInt32BE(2);
      const lo = b.readUInt32BE(6);
      if (hi !== 0) throw new Error('server frame too large');
      length = lo;
      offset = 10;
    }
    let mask = null;
    if (masked) {
      if (b.length < offset + 4) return null;
      mask = b.subarray(offset, offset + 4);
      offset += 4;
    }
    if (b.length < offset + length) return null;
    const payload = Buffer.from(b.subarray(offset, offset + length));
    if (mask) for (let i = 0; i < length; i += 1) payload[i] ^= mask[i & 3];
    this.buffer = b.subarray(offset + length);
    return { fin, opcode, masked, payload };
  }

  _wake() {
    const waiters = this.waiters;
    this.waiters = [];
    for (const wake of waiters) wake();
  }

  waitForFrame(timeoutMs = 5000) {
    if (this.queue.length) return Promise.resolve(this.queue.shift());
    return new Promise((resolve, reject) => {
      let done = false;
      const timer = setTimeout(() => {
        if (done) return;
        done = true;
        reject(new Error(`timeout waiting for frame (${timeoutMs}ms)`));
      }, timeoutMs);
      const check = () => {
        if (done) return;
        if (this.queue.length) {
          done = true;
          clearTimeout(timer);
          resolve(this.queue.shift());
        } else if (this.ended) {
          done = true;
          clearTimeout(timer);
          resolve({ eof: true });
        } else {
          this.waiters.push(check);
        }
      };
      check();
    });
  }

  async nextMessage(timeoutMs = 5000) {
    while (true) {
      const frame = await this.waitForFrame(timeoutMs);
      if (frame.eof) return frame;
      if (frame.opcode === 0x1 || frame.opcode === 0x2 || frame.opcode === 0x8) return frame;
    }
  }

  sendRaw(buffer) {
    this.socket.write(buffer);
  }

  sendFrame(opcode, payload = Buffer.alloc(0), opts = {}) {
    const fin = opts.fin !== false;
    const masked = opts.masked !== false;
    const first = (fin ? 0x80 : 0) | ((opts.rsv || 0) & 0x70) | (opcode & 0x0f);
    const len = payload.length;
    let header;
    if (len <= 125) {
      header = Buffer.from([first, (masked ? 0x80 : 0) | len]);
    } else if (len <= 65535) {
      header = Buffer.alloc(4);
      header[0] = first;
      header[1] = (masked ? 0x80 : 0) | 126;
      header.writeUInt16BE(len, 2);
    } else {
      header = Buffer.alloc(10);
      header[0] = first;
      header[1] = (masked ? 0x80 : 0) | 127;
      header.writeUInt32BE(0, 2);
      header.writeUInt32BE(len, 6);
    }
    if (!masked) {
      this.socket.write(Buffer.concat([header, payload]));
      return;
    }
    const mask = randomBytes(4);
    const maskedPayload = Buffer.from(payload);
    for (let i = 0; i < maskedPayload.length; i += 1) maskedPayload[i] ^= mask[i & 3];
    this.socket.write(Buffer.concat([header, mask, maskedPayload]));
  }

  sendText(text) {
    this.sendFrame(0x1, Buffer.from(text, 'utf8'));
  }

  sendBinary(bytes) {
    this.sendFrame(0x2, Buffer.from(bytes));
  }

  sendPing(payload) {
    this.sendFrame(0x9, Buffer.from(payload));
  }

  sendClose(code = 1000, reason = '') {
    const reasonBytes = Buffer.from(reason, 'utf8');
    const payload = Buffer.alloc(2 + reasonBytes.length);
    payload.writeUInt16BE(code, 0);
    reasonBytes.copy(payload, 2);
    this.sendFrame(0x8, payload);
  }

  destroy() {
    this.socket.destroy();
  }
}

function closeDetails(frame) {
  if (!frame || frame.opcode !== 0x8) return null;
  if (frame.payload.length < 2) return { code: 1005, reason: '' };
  return { code: frame.payload.readUInt16BE(0), reason: frame.payload.subarray(2).toString('utf8') };
}

async function expectClose(client, expectedCode, timeoutMs = 5000) {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    const frame = await client.waitForFrame(Math.max(200, deadline - Date.now()));
    if (frame.eof) throw new Error('connection ended without a close frame');
    if (frame.opcode === 0x8) {
      const details = closeDetails(frame);
      assertEqual(details.code, expectedCode, 'close code');
      return details;
    }
  }
  throw new Error('timeout waiting for close frame');
}

/** 带 token 打开一条连接；断言 101 与 Sec-WebSocket-Accept。 */
async function open(pathWithQuery, opts = {}) {
  const target = pathWithQuery + (opts.noToken ? '' : `${pathWithQuery.includes('?') ? '&' : '?'}access_token=${encodeURIComponent(TOKEN)}`);
  const res = await handshake({
    target,
    headers: opts.headers || {},
    key: opts.key,
    version: opts.version,
    method: opts.method,
  });
  if (res.status !== 101) {
    throw new Error(`handshake expected 101, got ${res.status}: ${res.body}`);
  }
  assert(res.acceptOk, 'Sec-WebSocket-Accept mismatch');
  assert(res.client, 'missing client');
  return res.client;
}

// ================================================================ 测试

async function run() {
  console.log(`WebSocket E2E → ${WS_BASE}${WS_PATH} (auth token ${TOKEN.slice(0, 3)}…)\n`);

  // ---------------------------------------------------------------- 握手 / ACL

  await check('ws/reject-plain-http', async () => {
    const res = await handshake({ target: WS_PATH + '/ws/echo', upgrade: false, connection: 'close', version: false, key: false, headers: AUTH });
    assertEqual(res.status, 400, 'status');
    assertEqual(errorCodeOf(res), 'E_NOT_WEBSOCKET', 'code');
  });

  await check('ws/reject-bad-origin', async () => {
    const res = await handshake({ target: `${WS_PATH || ''}/ws/echo?access_token=${encodeURIComponent(TOKEN)}`, headers: { Origin: 'http://evil.example' } });
    assertEqual(res.status, 403, 'status');
    assertEqual(errorCodeOf(res), 'E_ORIGIN_DENIED', 'code');
    assertEqual(res.headers['access-control-allow-origin'] || '', '', 'no ACAO on denied');
  });

  await check('ws/reject-no-token', async () => {
    const res = await handshake({ target: `${WS_PATH || ''}/ws/echo`, headers: { Origin: 'http://localhost' } });
    assertEqual(res.status, 401, 'status');
    assertEqual(errorCodeOf(res), 'E_UNAUTHORIZED', 'code');
    assertIncludes(res.headers['www-authenticate'] || '', 'Bearer', 'www-authenticate');
  });

  await check('ws/reject-wrong-version', async () => {
    const res = await handshake({ target: `${WS_PATH || ''}/ws/echo?access_token=${encodeURIComponent(TOKEN)}`, version: '8' });
    assertEqual(res.status, 426, 'status');
    assertEqual(errorCodeOf(res), 'E_VERSION_UNSUPPORTED', 'code');
    assertEqual(res.headers['sec-websocket-version'], '13', 'advertised version');
  });

  await check('ws/reject-method', async () => {
    const res = await handshake({ method: 'POST', target: `${WS_PATH || ''}/ws/echo?access_token=${encodeURIComponent(TOKEN)}` });
    assertEqual(res.status, 405, 'status');
    assertEqual(errorCodeOf(res), 'E_METHOD_NOT_ALLOWED', 'code');
    assertEqual(res.headers.allow, 'GET', 'allow');
  });

  await check('ws/reject-unknown-route', async () => {
    const res = await handshake({ target: `${WS_PATH || ''}/ws/nope?access_token=${encodeURIComponent(TOKEN)}` });
    assertEqual(res.status, 404, 'status');
    assertEqual(errorCodeOf(res), 'E_NO_ROUTE', 'code');
  });

  await check('ws/reject-disabled-route', async () => {
    const res = await handshake({ target: `${WS_PATH || ''}/ws/js/disabled?access_token=${encodeURIComponent(TOKEN)}` });
    assertEqual(res.status, 404, 'status');
    assertEqual(errorCodeOf(res), 'E_ROUTE_DISABLED', 'code');
  });

  // ---------------------------------------------------------------- 原生路由 / 帧

  await check('ws/handshake-accept', async () => {
    const client = await open(`${WS_PATH || ''}/ws/echo`);
    assert(!client.ended, 'client should stay open');
    client.destroy();
  });

  await check('ws/echo-text', async () => {
    const client = await open(`${WS_PATH || ''}/ws/echo`);
    client.sendText('hello websocket 你好');
    const frame = await client.nextMessage();
    assertEqual(frame.opcode, 0x1, 'opcode');
    assertEqual(frame.fin, true, 'fin');
    assertEqual(frame.masked, false, 'server frames must not be masked');
    assertEqual(frame.payload.toString('utf8'), 'hello websocket 你好', 'payload');
    client.destroy();
  });

  await check('ws/echo-binary', async () => {
    const client = await open(`${WS_PATH || ''}/ws/echo`);
    const payload = Buffer.alloc(256);
    for (let i = 0; i < payload.length; i += 1) payload[i] = i;
    client.sendBinary(payload);
    const frame = await client.nextMessage();
    assertEqual(frame.opcode, 0x2, 'opcode');
    assertEqual(frame.payload.equals(payload), true, 'payload bytes');
    client.destroy();
  });

  await check('ws/echo-large-70k', async () => {
    const client = await open(`${WS_PATH || ''}/ws/echo`);
    const payload = Buffer.alloc(70000);
    for (let i = 0; i < payload.length; i += 1) payload[i] = (i * 13 + 7) & 0xff;
    client.sendBinary(payload);
    const frame = await client.nextMessage(15000);
    assertEqual(frame.opcode, 0x2, 'opcode');
    assertEqual(frame.payload.length, payload.length, 'length');
    assertEqual(frame.payload.equals(payload), true, 'payload bytes');
    client.destroy();
  });

  await check('ws/fragmented-text', async () => {
    const client = await open(`${WS_PATH || ''}/ws/echo`);
    client.sendFrame(0x1, Buffer.from('hel'), { fin: false });
    client.sendFrame(0x0, Buffer.from('lo '), { fin: false });
    client.sendFrame(0x0, Buffer.from('ws'), { fin: true });
    const frame = await client.nextMessage();
    assertEqual(frame.opcode, 0x1, 'opcode');
    assertEqual(frame.payload.toString('utf8'), 'hello ws', 'payload');
    client.destroy();
  });

  await check('ws/ping-pong', async () => {
    const client = await open(`${WS_PATH || ''}/ws/echo`);
    client.sendPing(Buffer.from('abc123'));
    const frame = await client.waitForFrame();
    assertEqual(frame.opcode, 0xa, 'opcode');
    assertEqual(frame.payload.toString('utf8'), 'abc123', 'payload');
    client.destroy();
  });

  await check('ws/close-handshake', async () => {
    const client = await open(`${WS_PATH || ''}/ws/echo`);
    client.sendClose(1000, 'bye');
    const { code, reason } = await expectClose(client, 1000);
    assertEqual(reason, 'bye', 'reason');
    // 回显 close 帧之后服务端会关闭 TCP；iOS 模拟器上 FIN 可能比 close 帧晚到一点，轮询等它
    const deadline = Date.now() + 2000;
    while (!client.ended && Date.now() < deadline) {
      await sleep(25);
    }
    assert(client.ended, 'socket should close after close frame');
  });

  await check('ws/hello-params', async () => {
    const client = await open(`${WS_PATH || ''}/ws/hello/alice?lang=zh`);
    const first = await client.nextMessage();
    assertEqual(first.opcode, 0x1, 'greeting opcode');
    assertEqual(first.payload.toString('utf8'), 'hello alice (zh)', 'greeting');
    client.sendText('ping');
    const second = await client.nextMessage();
    assertEqual(second.payload.toString('utf8'), 'echo: ping', 'echo');
    client.destroy();
  });

  await check('ws/info-route', async () => {
    const client = await open(`${WS_PATH || ''}/ws/info?mark=1`, { headers: { 'X-Client-Tag': 'ws-tag' } });
    const frame = await client.nextMessage();
    assertEqual(frame.opcode, 0x1, 'opcode');
    const info = JSON.parse(frame.payload.toString('utf8'));
    assertEqual(info.from, 'native', 'from');
    assertEqual(info.routeId, 'ws.info', 'routeId');
    assertEqual(info.method, 'GET', 'method');
    assertEqual(info.path, '/ws/info', 'path');
    assertEqual(info.query.mark, '1', 'query.mark');
    assertEqual(info.headers['x-client-tag'], 'ws-tag', 'header');
    assertEqual(typeof info.remoteAddress === 'string' && info.remoteAddress.length > 0, true, 'remoteAddress');
    client.destroy();
  });

  // ---------------------------------------------------------------- JS 转发路由

  await check('ws/js-echo', async () => {
    const client = await open(`${WS_PATH || ''}/ws/js/echo`);
    client.sendText('ping');
    const frame = await client.nextMessage();
    assertEqual(frame.opcode, 0x1, 'opcode');
    assertEqual(frame.payload.toString('utf8'), 'echo: ping', 'text echo');
    const bytes = Buffer.from([0, 1, 2, 250, 255, 77]);
    client.sendBinary(bytes);
    const binary = await client.nextMessage();
    assertEqual(binary.opcode, 0x2, 'binary opcode');
    assertEqual(binary.payload.equals(bytes), true, 'binary echo');
    client.destroy();
  });

  await check('ws/js-welcome', async () => {
    const client = await open(`${WS_PATH || ''}/ws/js/welcome`);
    const frame = await client.nextMessage();
    assertEqual(frame.opcode, 0x1, 'opcode');
    assertEqual(frame.payload.toString('utf8'), 'welcome from js', 'welcome text');
    client.destroy();
  });

  await check('ws/js-kick', async () => {
    const client = await open(`${WS_PATH || ''}/ws/js/kick`);
    const { code, reason } = await expectClose(client, 4000);
    assertEqual(reason, 'kicked', 'reason');
  });

  // ---------------------------------------------------------------- 协议错误

  await check('ws/unmasked-frame-rejected', async () => {
    const client = await open(`${WS_PATH || ''}/ws/echo`);
    client.sendFrame(0x1, Buffer.from('no mask'), { masked: false });
    const details = await expectClose(client, 1002);
    assert(details.code === 1002, 'protocol error close code');
  });

  await check('ws/oversize-rejected', async () => {
    const client = await open(`${WS_PATH || ''}/ws/echo`);
    // 探针配置 maxMessageBytes = 256 KiB；这里声明 300000 字节（只写头 + 少量数据即可触发）
    const header = Buffer.alloc(10);
    header[0] = 0x82;
    header[1] = 0x80 | 127;
    header.writeUInt32BE(0, 2);
    header.writeUInt32BE(300000, 6);
    client.sendRaw(Buffer.concat([header, randomBytes(4)]));
    const details = await expectClose(client, 1009, 8000);
    assertEqual(details.code, 1009, 'too big close code');
  });

  await check('ws/invalid-utf8-rejected', async () => {
    const client = await open(`${WS_PATH || ''}/ws/echo`);
    client.sendFrame(0x1, Buffer.from([0xff, 0xfe, 0xfd]));
    const details = await expectClose(client, 1007);
    assertEqual(details.code, 1007, 'invalid data close code');
  });

  await check('ws/invalid-close-code-rejected', async () => {
    const client = await open(`${WS_PATH || ''}/ws/echo`);
    const payload = Buffer.alloc(2);
    payload.writeUInt16BE(1005, 0);
    client.sendFrame(0x8, payload);
    const details = await expectClose(client, 1002);
    assertEqual(details.code, 1002, 'protocol error close code');
  });

  await check('ws/concurrent-4', async () => {
    const clients = await Promise.all([0, 1, 2, 3].map(() => open(`${WS_PATH || ''}/ws/echo`)));
    await Promise.all(
      clients.map(async (client, index) => {
        client.sendText(`concurrent-${index}`);
      }),
    );
    const results = await Promise.all(clients.map((client) => client.nextMessage(10000)));
    results.forEach((frame, index) => {
      assertEqual(frame.opcode, 0x1, `#${index} opcode`);
      assertEqual(frame.payload.toString('utf8'), `concurrent-${index}`, `#${index} payload`);
    });
    clients.forEach((client) => client.destroy());
  });

  // ---------------------------------------------------------------- 停止服务（最后一项）

  await check('ws/stop-closes-connections', async () => {
    const client = await open(`${WS_PATH || ''}/ws/js/stop`);
    client.sendText('stop');
    const { code } = await expectClose(client, 1001, 8000);
    assertEqual(code, 1001, 'going away');
    await sleep(300);
    let refused = false;
    try {
      const again = await handshake({ target: `${WS_PATH || ''}/ws/echo?access_token=${encodeURIComponent(TOKEN)}`, timeoutMs: 3000 });
      if (again.status !== 101) refused = true;
    } catch (error) {
      refused = true;
    }
    assert(refused, 'server should no longer accept connections after stop');
  });

  const ok = failures === 0;
  console.log(`\nLOCAL_SERVER_WS_E2E ${JSON.stringify({ ok, passed, failed: failures })}`);
  // 有检查失败时可能还留着没关的 socket；直接退出，避免 Node 因句柄未清而挂住
  process.exit(ok ? 0 : 1);
}

run().catch((error) => {
  console.error('e2e-ws fatal:', error);
  process.exitCode = 1;
});
