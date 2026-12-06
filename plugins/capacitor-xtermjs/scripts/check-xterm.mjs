#!/usr/bin/env node
/**
 * xterm.js 升级护栏（构建前跑；`npm run build` 会自动执行）。
 *
 * 它做三件事：
 * 1. 读**实际安装**的 `@xterm/xterm` / `@xterm/addon-fit` 版本，与 `src/compat.ts`
 *    里声明的支持范围比较；不在范围内直接失败并打印升级清单；
 * 2. 扫 xterm 的类型声明，确认封装用到的公开 API 都还在（版本号没变但 API 被删也能发现）；
 * 3. 校验 `package.json` 的 peerDependencies 与 `src/compat.ts` 的版本范围一致，
 *    避免"代码说支持 5.x、安装却要求 6.x"这种漂移。
 *
 * 为什么单独写脚本而不是在 CI 里手测：
 * 升级 xterm 最容易出问题的是"API 还在但行为变了"和"API 没了"，前者要靠终端自检页，
 * 后者可以在构建时 100% 拦下来，没必要让用户踩。
 */
import { existsSync, readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const require = createRequire(import.meta.url);
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');

const fail = (message) => {
  console.error(`\n[check-xterm] ${message}\n`);
  process.exit(1);
};

const readJson = (file) => {
  try {
    return JSON.parse(readFileSync(file, 'utf8'));
  } catch (err) {
    fail(`读不到 ${file}: ${err.message}`);
  }
};

const parseVersion = (version) => {
  const match = /^(\d+)\.(\d+)\.(\d+)/.exec(String(version ?? ''));
  if (!match) return null;
  return { major: Number(match[1]), minor: Number(match[2]), patch: Number(match[3]) };
};

/** 只支持本项目用到的 `>=x.y.z <a.b.c` 形式（够用且不引依赖）。 */
const parseRange = (range) => {
  const match = /^>=\s*(\d+)\.(\d+)\.(\d+)\s+<\s*(\d+)\.(\d+)\.(\d+)$/.exec(
    String(range ?? '').trim(),
  );
  if (!match) return null;
  return {
    min: { major: Number(match[1]), minor: Number(match[2]), patch: Number(match[3]) },
    max: { major: Number(match[4]), minor: Number(match[5]), patch: Number(match[6]) },
  };
};

const compare = (a, b) => a.major - b.major || a.minor - b.minor || a.patch - b.patch;

const satisfies = (version, range) => compare(version, range.min) >= 0 && compare(version, range.max) < 0;

const compatSource = readFileSync(path.join(root, 'src', 'compat.ts'), 'utf8');
const rangeFromSource = (name) => {
  const match = new RegExp(`${name}\\s*=\\s*'([^']+)'`).exec(compatSource);
  if (!match) fail(`src/compat.ts 里找不到 ${name}`);
  return match[1];
};

const xtermRangeText = rangeFromSource('XTERM_SUPPORTED_RANGE');
const addonRangeText = rangeFromSource('XTERM_ADDON_FIT_SUPPORTED_RANGE');
const xtermRange = parseRange(xtermRangeText);
const addonRange = parseRange(addonRangeText);
if (!xtermRange || !addonRange) {
  fail(`版本范围格式不支持（期望 ">=x.y.z <a.b.c"）：xterm="${xtermRangeText}", addon-fit="${addonRangeText}"`);
}

const resolvePkg = (name) => {
  try {
    return require.resolve(`${name}/package.json`, { paths: [root] });
  } catch {
    fail(`没有安装 ${name}。请在 plugins/capacitor-xtermjs 下执行 npm install。`);
  }
};

const xtermPkg = readJson(resolvePkg('@xterm/xterm'));
const addonPkg = readJson(resolvePkg('@xterm/addon-fit'));
const xtermVersion = parseVersion(xtermPkg.version);
const addonVersion = parseVersion(addonPkg.version);
if (!xtermVersion || !addonVersion) {
  fail(`无法解析版本：xterm=${xtermPkg.version}, addon-fit=${addonPkg.version}`);
}

const problems = [];
if (!satisfies(xtermVersion, xtermRange)) {
  problems.push(`@xterm/xterm 安装的是 ${xtermPkg.version}，封装声明支持 ${xtermRangeText}`);
}
if (!satisfies(addonVersion, addonRange)) {
  problems.push(`@xterm/addon-fit 安装的是 ${addonPkg.version}，封装声明支持 ${addonRangeText}`);
}

// ---- 公开 API 检查（版本号没变但 API 被删也能发现）----
const xtermTypes = path.join(path.dirname(resolvePkg('@xterm/xterm')), 'typings', 'xterm.d.ts');
const addonTypes = path.join(path.dirname(resolvePkg('@xterm/addon-fit')), 'typings', 'addon-fit.d.ts');
if (!existsSync(xtermTypes)) problems.push(`找不到 xterm 类型声明：${xtermTypes}`);
if (!existsSync(addonTypes)) problems.push(`找不到 addon-fit 类型声明：${addonTypes}`);
if (!existsSync(path.join(path.dirname(resolvePkg('@xterm/xterm')), 'css', 'xterm.css'))) {
  problems.push('找不到 css/xterm.css（封装会 import 它）');
}

const requiredMethods = [
  'open(',
  'write(',
  'writeln(',
  'clear(',
  'reset(',
  'focus(',
  'blur(',
  'resize(',
  'dispose(',
  'loadAddon(',
  'paste(',
  'selectAll(',
  'clearSelection(',
  'getSelection(',
  'scrollToBottom(',
  'scrollToTop(',
];
// xterm 5/6 里事件是实例属性（`onData: IEvent<string>`），类型声明里没有左括号。
const requiredEvents = [
  'onData:',
  'onResize:',
  'onKey:',
  'onTitleChange:',
  'onSelectionChange:',
];
if (existsSync(xtermTypes)) {
  const text = readFileSync(xtermTypes, 'utf8');
  for (const token of requiredMethods) {
    if (!text.includes(token)) problems.push(`xterm 类型声明里缺少 ${token}`);
  }
  for (const token of requiredEvents) {
    if (!text.includes(token)) problems.push(`xterm 类型声明里缺少 ${token}`);
  }
}
if (existsSync(addonTypes)) {
  const text = readFileSync(addonTypes, 'utf8');
  if (!text.includes('fit(')) problems.push('addon-fit 类型声明里缺少 fit(');
}

// ---- peerDependencies 与 compat.ts 同步检查 ----
const pkg = readJson(path.join(root, 'package.json'));
const peers = pkg.peerDependencies ?? {};
if (peers['@xterm/xterm'] !== xtermRangeText) {
  problems.push(`package.json peerDependencies["@xterm/xterm"]="${peers['@xterm/xterm']}" 与 compat.ts "${xtermRangeText}" 不一致`);
}
if (peers['@xterm/addon-fit'] !== addonRangeText) {
  problems.push(`package.json peerDependencies["@xterm/addon-fit"]="${peers['@xterm/addon-fit']}" 与 compat.ts "${addonRangeText}" 不一致`);
}

if (problems.length) {
  console.error('[check-xterm] 失败：');
  for (const problem of problems) console.error('  - ' + problem);
  console.error(`
[check-xterm] 升级 xterm 的步骤（详见 README「升级 xterm.js」）：
  1. 在 plugins/capacitor-xtermjs 下安装新版本（同时在 devDependencies 与 peerDependencies 里改）；
  2. 按新 API 调整 src/terminal.ts（必要时 src/themes.ts）；
  3. 同步 src/compat.ts 的 XTERM_SUPPORTED_RANGE / XTERM_ADDON_FIT_SUPPORTED_RANGE；
  4. 重新跑 npm run check:xterm 与终端自检页（Web + Android 真机）；
  5. 更新 README / INTRO 的版本说明。
`);
  process.exit(1);
}

console.log(
  `[check-xterm] OK: @xterm/xterm ${xtermPkg.version}（支持 ${xtermRangeText}）, `
    + `@xterm/addon-fit ${addonPkg.version}（支持 ${addonRangeText}）`,
);
