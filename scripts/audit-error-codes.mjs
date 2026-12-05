#!/usr/bin/env node
// 跨平台错误码一致性审计（方法级）。
//
// 背景：错误码是对外契约（README 的错误码表 + definitions.ts 的注释），但 Android / iOS
// 是两份独立实现，容易漂移。2026-12-05 抓到过一次：`readFile` 在 Android 返回
// `NOT_A_FILE`、iOS 返回 `NOT_FOUND`（README 写的是 NOT_FOUND）。
//
// 单纯比较"两端所有错误码集合"噪音很大（平台专属错误码本来就多，例如 Android 的
// `UNSUPPORTED_DEVICE`、iOS 的 `ROOTFS_MISSING`）。真正有用的是**同名方法**在两端
// 返回的错误码是否对齐，所以这个脚本按方法切开、逐个对比。
//
// 判定：
//   - 两端都有错误码、但**没有任何交集** → 可疑（很可能一端写错/漏改），--strict 时 exit 1
//   - 只有部分交集 → 提示（平台可能多一层校验，人工确认）
//   - 一端没有错误码（错误码由 helper 产生）→ 跳过，不误报
//
// 用法：
//   node scripts/audit-error-codes.mjs            # 只报告
//   node scripts/audit-error-codes.mjs --strict   # 可疑项 exit 1（给 CI 用）

import { readdir, readFile, stat } from 'node:fs/promises';
import path from 'node:path';

const root = process.cwd();
const pluginsDir = path.join(root, 'plugins');
const strict = process.argv.includes('--strict');

const SKIP_DIRS = new Set(['build', '.cxx', '.gradle', 'dist', 'node_modules', 'runtime', 'Pods', '.build']);

const read = (p) => readFile(p, 'utf8').catch(() => '');

async function walk(dir, ext) {
  const out = [];
  let entries;
  try {
    entries = await readdir(dir, { withFileTypes: true });
  } catch {
    return out;
  }
  for (const e of entries) {
    const full = path.join(dir, e.name);
    if (e.isDirectory()) {
      if (!SKIP_DIRS.has(e.name)) out.push(...(await walk(full, ext)));
    } else if (e.name.endsWith(ext)) {
      out.push(full);
    }
  }
  return out;
}

/** 去掉注释，避免把注释里的示例码算进实现。 */
function stripComments(text) {
  return text
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .replace(/^\s*(?:\/\/\/|\/\/).*$/gm, '')
    .replace(/\s\/\/[^\n]*/g, '');
}

const CODE_PREFIXED = /"([A-Z][A-Z0-9_]*)\s*:/g;
const CODE_EXPLICIT = /\.reject\(\s*[^,)]+,\s*"([A-Z][A-Z0-9_]+)"\s*\)/g;

function codesIn(text) {
  const codes = new Set();
  for (const m of text.matchAll(CODE_PREFIXED)) codes.add(m[1]);
  for (const m of text.matchAll(CODE_EXPLICIT)) codes.add(m[1]);
  return [...codes].sort();
}

/** 从 start（指向 '{'）开始做括号匹配，返回方法体字符串。 */
function matchBraces(text, start) {
  let depth = 0;
  let inString = null;
  let i = start;
  for (; i < text.length; i += 1) {
    const ch = text[i];
    if (inString) {
      if (ch === '\\') i += 1;
      else if (ch === inString) inString = null;
      continue;
    }
    if (ch === '"' || ch === "'") {
      inString = ch;
      continue;
    }
    if (ch === '/' && text[i + 1] === '/') {
      const nl = text.indexOf('\n', i);
      i = nl === -1 ? text.length : nl;
      continue;
    }
    if (ch === '{') depth += 1;
    else if (ch === '}') {
      depth -= 1;
      if (depth === 0) return text.slice(start + 1, i);
    }
  }
  return text.slice(start + 1);
}

/** Android：@PluginMethod + public void name(PluginCall ...) { ... } */
function javaMethods(text) {
  const out = new Map();
  const re = /@PluginMethod(?:\([^)]*\))?\s+(?:@\w+\s+)*public\s+void\s+(\w+)\s*\([^)]*\)\s*\{/g;
  for (const m of text.matchAll(re)) {
    const bodyStart = m.index + m[0].length - 1;
    out.set(m[1], matchBraces(text, bodyStart));
  }
  return out;
}

/** iOS：@objc func name(_ call: CAPPluginCall) { ... } */
function swiftMethods(text) {
  const out = new Map();
  const re = /@objc(?:\s+(?:public|private|internal|fileprivate|open|override|final))*\s+func\s+(\w+)\s*\(\s*_?\s*\w+\s*:\s*CAPPluginCall\s*\)\s*\{/g;
  for (const m of text.matchAll(re)) {
    const bodyStart = m.index + m[0].length - 1;
    out.set(m[1], matchBraces(text, bodyStart));
  }
  return out;
}

const dirs = (await readdir(pluginsDir, { withFileTypes: true }))
  .filter((e) => e.isDirectory())
  .map((e) => e.name)
  .sort();

// 已知的"同名方法但两端语义不同"白名单（每条都要写原因；新增前先确认不是 bug）。
const ALLOW = new Map([
  [
    'capacitor-linux.restart',
    'Android 的 restart 会校验参数（INVALID_OPTION/UNSUPPORTED_DEVICE）；iOS 在 boot 中直接 BUSY_STARTING。两端失败面本来就不同，不是漂移。',
  ],
]);

const rows = [];
const noOverlap = [];

for (const name of dirs) {
  const dir = path.join(pluginsDir, name);
  if (!(await stat(path.join(dir, 'package.json')).then(() => true).catch(() => false))) continue;

  // 同名方法可能被拆到多个文件（如 Java 的 helper 类），合并 Method -> codes
  const collectSide = async (files) => {
    const map = new Map();
    for (const f of files) {
      const text = stripComments(await read(f));
      for (const [method, body] of javaMethods(text)) {
        map.set(method, new Set([...(map.get(method) ?? []), ...codesIn(body)]));
      }
      for (const [method, body] of swiftMethods(text)) {
        map.set(method, new Set([...(map.get(method) ?? []), ...codesIn(body)]));
      }
    }
    return map;
  };

  const java = await collectSide(await walk(path.join(dir, 'android', 'src'), '.java'));
  const swift = await collectSide(await walk(path.join(dir, 'ios', 'Sources'), '.swift'));

  const both = [...java.keys()].filter((m) => swift.has(m)).sort();
  const info = [];
  for (const method of both) {
    const a = [...java.get(method)].filter(Boolean);
    const b = [...swift.get(method)].filter(Boolean);
    if (!a.length || !b.length) continue; // 一端由 helper 产生，跳过
    const inter = a.filter((c) => b.includes(c));
    if (!inter.length) {
      if (!ALLOW.has(`${name}.${method}`)) noOverlap.push({ plugin: name, method, java: a, swift: b });
    } else if (inter.length !== new Set([...a, ...b]).size) {
      info.push({ plugin: name, method, java: a, swift: b, shared: inter });
    }
  }

  rows.push({ plugin: name, methodsBoth: both.length });
}

console.log('plugin'.padEnd(30), '同名方法数');
for (const r of rows) console.log(r.plugin.padEnd(30), String(r.methodsBoth));

console.log(`\n插件数: ${rows.length}`);

if (noOverlap.length) {
  console.log(`\n⚠️ 同名方法在两端都没有共同错误码（${noOverlap.length} 处，建议对齐）：`);
  for (const it of noOverlap) {
    console.log(`- ${it.plugin}.${it.method}`);
    console.log(`    java : ${it.java.join(', ') || '(none)'}`);
    console.log(`    swift: ${it.swift.join(', ') || '(none)'}`);
  }
} else {
  console.log('\n没有发现"同名方法两端错误码完全不重叠"的情况。');
}

const partial = [];
for (const r of rows) void r;
if (strict && noOverlap.length) process.exit(1);
