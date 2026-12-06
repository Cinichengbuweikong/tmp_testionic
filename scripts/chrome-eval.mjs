// Evaluates JS in a Chrome/Edge page via CDP (web-side smoke testing).
//
// Usage:
//   node scripts/chrome-eval.mjs --port 9222 --expr "location.href"
//   node scripts/chrome-eval.mjs --port 9222 --file scripts/xterm-selftest.js --screenshot build/xterm-web.png
//
// The page should already be open (headless Chrome with --remote-debugging-port).
import { writeFile, mkdir } from 'node:fs/promises';
import path from 'node:path';

const args = process.argv.slice(2);
const arg = (name, fallback) => {
  const i = args.indexOf(`--${name}`);
  return i >= 0 ? args[i + 1] : fallback;
};

const port = arg('port', '9222');
const evalTimeoutMs = Number(arg('timeout', '120000'));
const screenshot = arg('screenshot', '');
let expression = arg('expr');
const file = arg('file');
if (!expression && file) {
  expression = await (await import('node:fs/promises')).readFile(file, 'utf8');
}
if (!expression) {
  console.error('missing --expr or --file');
  process.exit(2);
}

const targets = await (await fetch(`http://127.0.0.1:${port}/json`)).json();
const page =
  targets.find((t) => t.type === 'page' && /127\.0\.0\.1|localhost|index\.html/.test(t.url)) ??
  targets.find((t) => t.type === 'page') ??
  targets[0];
if (!page) {
  console.error('no debuggable page target found');
  process.exit(2);
}

const ws = new WebSocket(page.webSocketDebuggerUrl);
await new Promise((resolve, reject) => {
  ws.onopen = resolve;
  ws.onerror = (e) => reject(new Error(`websocket error: ${e.message ?? e}`));
});

let nextId = 0;
const pending = new Map();
ws.onmessage = (event) => {
  const msg = JSON.parse(event.data);
  if (msg.id && pending.has(msg.id)) {
    pending.get(msg.id)(msg);
    pending.delete(msg.id);
  }
};
const send = (method, params) =>
  new Promise((resolve) => {
    const id = ++nextId;
    pending.set(id, resolve);
    ws.send(JSON.stringify({ id, method, params }));
  });

const response = await Promise.race([
  send('Runtime.evaluate', {
    expression,
    awaitPromise: true,
    returnByValue: true,
    userGesture: true,
  }),
  new Promise((_, reject) =>
    setTimeout(() => reject(new Error('CDP evaluate timeout (' + evalTimeoutMs + 'ms)')), evalTimeoutMs),
  ),
]).catch((err) => {
  console.error(String(err && err.message ? err.message : err));
  process.exit(4);
});

if (response.error) {
  console.error(JSON.stringify(response.error));
  process.exit(3);
}
const details = response.result?.exceptionDetails;
if (details) {
  console.error(JSON.stringify(details.exception?.description ?? details.text ?? details));
  process.exit(3);
}

if (screenshot) {
  const shot = await send('Page.captureScreenshot', { format: 'png' });
  if (shot.result?.data) {
    const out = path.resolve(screenshot);
    await mkdir(path.dirname(out), { recursive: true });
    await writeFile(out, Buffer.from(shot.result.data, 'base64'));
    console.error(`[chrome-eval] screenshot -> ${out}`);
  }
}

ws.close();
console.log(JSON.stringify(response.result?.result?.value ?? null, null, 2));
process.exit(0);
