import type { JsRequestPayload, RespondToRequestOptions } from './definitions';

/**
 * 纯 JS 工具（不依赖 Capacitor 桥，可在浏览器 / Node 里直接跑）。
 *
 * - base64 ↔ 文本 / 字节：`textToBase64` / `base64ToText` / `bytesToBase64` / `base64ToBytes`
 * - 路由匹配（与原生侧同一套规则）：`compileRoutePath` / `matchRoutePath`
 * - 一个很小的 JS 路由表：`createJsRouter` + `jsonResponse` / `textResponse` / `binaryResponse`
 *
 * 这些函数让"把请求转交给 JS 处理"只需要几行代码：
 *
 * ```ts
 * import { LocalServer, createJsRouter, jsonResponse, base64ToText } from 'capacitor-local-server';
 *
 * const router = createJsRouter({
 *   'GET /api/hello': () => jsonResponse({ ok: true }),
 *   'POST /api/echo': (req) => jsonResponse({ echo: base64ToText(req.bodyBase64) }),
 * });
 *
 * await LocalServer.addListener('requestReceived', async (req) => {
 *   const options = await router.respond(req);
 *   if (options) await LocalServer.respondToRequest(options);
 * });
 * ```
 */

// ==================================================================== base64

const CHUNK = 0x8000;

/** 字节数组 → base64 字符串。大数组分块转换，避免 `apply` 参数过多。 */
export function bytesToBase64(bytes: Uint8Array): string {
  if (bytes.length === 0) {
    return '';
  }
  let binary = '';
  for (let offset = 0; offset < bytes.length; offset += CHUNK) {
    const slice = bytes.subarray(offset, Math.min(offset + CHUNK, bytes.length));
    binary += String.fromCharCode.apply(null, slice as unknown as number[]);
  }
  return btoa(binary);
}

/** base64 字符串 → 字节数组（忽略空白；非法输入抛 `Error('INVALID_BASE64')`）。 */
export function base64ToBytes(base64: string): Uint8Array {
  const cleaned = base64.replace(/[\s\r\n\t]/g, '');
  if (cleaned.length === 0) {
    return new Uint8Array(0);
  }
  let binary: string;
  try {
    binary = atob(cleaned);
  } catch (e) {
    throw new Error('INVALID_BASE64');
  }
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i += 1) {
    bytes[i] = binary.charCodeAt(i) & 0xff;
  }
  return bytes;
}

/** UTF-8 文本 → base64。 */
export function textToBase64(text: string): string {
  return bytesToBase64(new TextEncoder().encode(text));
}

/** base64 → UTF-8 文本（非法字节用 U+FFFD 替换，不抛错）。 */
export function base64ToText(base64: string): string {
  return new TextDecoder('utf-8', { fatal: false }).decode(base64ToBytes(base64));
}

/** JSON → base64（`JSON.stringify` + UTF-8）。 */
export function jsonToBase64(value: unknown): string {
  return textToBase64(JSON.stringify(value));
}

// ==================================================================== 路径匹配

/** 路径模式里的一段。 */
export type RouteSegment =
  | { kind: 'literal'; value: string }
  | { kind: 'param'; name: string }
  | { kind: 'wildcard' };

/** 编译后的路由路径。 */
export interface CompiledRoutePath {
  /** 原始模式（`/api/users/:id`）。 */
  pattern: string;
  segments: RouteSegment[];
  /**
   * 特异性评分（越大越优先；原生侧用同一套算法）：`字面量段 × 2 + 参数段`。
   *
   * 注意：分数只在**能匹配同一个请求路径**的模式之间才有比较意义。像 `/api/users`
   * 与 `/api/users/:id` 永远匹配不到同一个路径，比较它们的分数没有意义。
   */
  score: number;
}

function splitPath(path: string): string[] {
  return path.split('/').filter((segment) => segment.length > 0);
}

/**
 * 编译路径模式。规则（原生 `RouteRegistry` 与这里必须一致）：
 * - 必须以 `/` 开头；
 * - `:name` 匹配**一段**，捕获到 `params`；
 * - 结尾的 `*` 匹配**剩余全部**（可以匹配 0 段）；
 * - 其它字符按字面量精确匹配（区分大小写）。
 */
export function compileRoutePath(pattern: string): CompiledRoutePath {
  if (typeof pattern !== 'string' || !pattern.startsWith('/')) {
    throw new Error('INVALID_ROUTE_PATH: path must start with "/"');
  }
  const raw = splitPath(pattern);
  const segments: RouteSegment[] = [];
  let literalCount = 0;
  let paramCount = 0;
  for (let i = 0; i < raw.length; i += 1) {
    const part = raw[i];
    if (part === '*') {
      if (i !== raw.length - 1) {
        throw new Error('INVALID_ROUTE_PATH: "*" is only allowed as the last segment');
      }
      segments.push({ kind: 'wildcard' });
      continue;
    }
    if (part.startsWith(':')) {
      const name = part.slice(1);
      if (!/^[A-Za-z_][A-Za-z0-9_]*$/.test(name)) {
        throw new Error(`INVALID_ROUTE_PATH: bad parameter name "${part}"`);
      }
      paramCount += 1;
      segments.push({ kind: 'param', name });
      continue;
    }
    literalCount += 1;
    segments.push({ kind: 'literal', value: part });
  }
  return {
    pattern,
    segments,
    score: literalCount * 2 + paramCount,
  };
}

/**
 * 用编译后的模式匹配一个路径。
 *
 * @returns 命中时返回 `params`（可能是空对象）；不命中返回 `null`。
 */
export function matchRoutePath(compiled: CompiledRoutePath, path: string): Record<string, string> | null {
  const parts = splitPath(path);
  const params: Record<string, string> = {};
  let index = 0;
  for (let i = 0; i < compiled.segments.length; i += 1) {
    const segment = compiled.segments[i];
    if (segment.kind === 'wildcard') {
      return params; // 吃掉剩余全部
    }
    if (index >= parts.length) {
      return null;
    }
    if (segment.kind === 'literal') {
      if (parts[index] !== segment.value) {
        return null;
      }
    } else {
      params[segment.name] = parts[index];
    }
    index += 1;
  }
  return index === parts.length ? params : null;
}

// ==================================================================== JS 路由表

/**
 * JS 路由的响应描述。
 *
 * **不是任何 `LocalServer.*` 方法或 `createJsRouter()` 的返回值**：它由响应构造器
 * （{@link jsonResponse} / {@link textResponse} / {@link binaryResponse} / {@link emptyResponse}）
 * 构造并返回，或者由你自己写的 JS 路由 handler 直接返回（handler 的返回类型
 * {@link JsRouteHandler} 就是 `JsRouteResponse | void | null`）。
 *
 * `createJsRouter().respond()` 会把它转成 `respondToRequest` 的参数
 * （{@link RespondToRequestOptions}，转换函数是 {@link toRespondOptions}）。
 */
export interface JsRouteResponse {
  status?: number;
  headers?: Record<string, string>;
  contentType?: string;
  /** `string` 按 UTF-8 编码；`Uint8Array` / `ArrayBuffer` 原样发送。 */
  body?: string | Uint8Array | ArrayBuffer | null;
}

/** 一个 JS 路由处理函数能返回的东西。 */
export type JsRouteResult = JsRouteResponse | void | null;

/** JS 路由处理函数。 */
export type JsRouteHandler = (request: JsRequestPayload) => JsRouteResult | Promise<JsRouteResult>;

/** `createJsRouter` 的匹配结果。 */
export interface JsRouterMatch {
  /** 命中的定义键（`"GET /api/hello"`）。 */
  route: string;
  method: string;
  path: string;
  params: Record<string, string>;
  handler: JsRouteHandler;
}

/** `createJsRouter` 返回的路由表。 */
export interface JsRouter {
  /** 路由条数。 */
  readonly size: number;
  /** 定义键列表（`"GET /api/hello"`）。 */
  readonly routes: string[];
  /** 按方法 + 路径查处理函数。 */
  match(method: string, path: string): JsRouterMatch | null;
  /**
   * 把一个 `requestReceived` 载荷转成 `respondToRequest` 参数。
   *
   * @returns 没有匹配的路由且没有 `fallback` 时返回 `undefined`。
   */
  respond(request: JsRequestPayload): Promise<RespondToRequestOptions | undefined>;
}

interface JsRouteEntry {
  /** 用户写的原始键（`"GET /api/hello"` / `"/api/hello"`）。 */
  key: string;
  method: string;
  compiled: CompiledRoutePath;
  handler: JsRouteHandler;
  order: number;
}

/** 允许的 HTTP 方法（HEAD 请求也会匹配 GET 路由；HEAD 路由只匹配 HEAD；ANY 匹配全部）。 */
const ALLOWED_METHODS = new Set(['GET', 'POST', 'PUT', 'PATCH', 'DELETE', 'HEAD', 'OPTIONS', 'ANY']);

interface JsRouteHit {
  entry: JsRouteEntry;
  params: Record<string, string>;
}

function pickBest(matches: JsRouteHit[]): JsRouteHit | null {
  if (matches.length === 0) {
    return null;
  }
  matches.sort((a, b) => b.entry.compiled.score - a.entry.compiled.score || a.entry.order - b.entry.order);
  return matches[0];
}

/**
 * 创建一个小型 JS 路由表。
 *
 * 键的写法：`"<METHOD> <PATH>"` 或 `"<PATH>"`（任意方法，等价于 `ANY`）。
 *
 * ```ts
 * const router = createJsRouter({
 *   'GET /api/hello': () => jsonResponse({ ok: true }),
 *   '/api/anything': (req) => textResponse(`you asked for ${req.path}`),
 *   'GET /files/:name': (req) => binaryResponse(memory[req.params.name], 'application/octet-stream'),
 * });
 * ```
 *
 * 匹配规则与原生侧一致（`:param` 单段、结尾 `*` 通配、字面量优先）。
 */
export function createJsRouter(
  definitions: Record<string, JsRouteHandler>,
  options: { fallback?: JsRouteHandler } = {},
): JsRouter {
  const entries: JsRouteEntry[] = [];
  let order = 0;
  for (const key of Object.keys(definitions)) {
    const handler = definitions[key];
    if (typeof handler !== 'function') {
      throw new Error(`INVALID_ROUTE_HANDLER: ${key}`);
    }
    const trimmed = key.trim();
    const spaceAt = trimmed.indexOf(' ');
    const method = spaceAt > 0 ? trimmed.slice(0, spaceAt).toUpperCase() : 'ANY';
    const path = spaceAt > 0 ? trimmed.slice(spaceAt + 1).trim() : trimmed;
    if (!ALLOWED_METHODS.has(method)) {
      throw new Error(`INVALID_ROUTE_METHOD: ${method}`);
    }
    entries.push({
      key: trimmed,
      method,
      compiled: compileRoutePath(path),
      handler,
      order: order++,
    });
  }

  const find = (method: string, path: string): JsRouteHit | null => {
    const upper = method.toUpperCase();
    const isHead = upper === 'HEAD';
    // HEAD 请求额外匹配 GET 路由；HEAD 路由只匹配 HEAD（与原生侧一致）
    const effective = isHead ? 'GET' : upper;
    const matches: JsRouteHit[] = [];
    for (const entry of entries) {
      const methodMatches =
        entry.method === 'ANY' ||
        entry.method === effective ||
        (isHead && entry.method === 'HEAD');
      if (!methodMatches) {
        continue;
      }
      const params = matchRoutePath(entry.compiled, path);
      if (params !== null) {
        matches.push({ entry, params });
      }
    }
    return pickBest(matches);
  };

  return {
    get size() {
      return entries.length;
    },
    get routes() {
      return entries.map((entry) => entry.key);
    },
    match(method: string, path: string): JsRouterMatch | null {
      const hit = find(method, path);
      if (!hit) {
        return null;
      }
      return {
        route: hit.entry.key,
        method: hit.entry.method,
        path: hit.entry.compiled.pattern,
        params: hit.params,
        handler: hit.entry.handler,
      };
    },
    async respond(request: JsRequestPayload): Promise<RespondToRequestOptions | undefined> {
      const hit = find(request.method, request.path);
      const handler = hit ? hit.entry.handler : options.fallback;
      if (!handler) {
        return undefined;
      }
      const params = hit ? hit.params : {};
      const result = await handler({ ...request, params: { ...request.params, ...params } });
      if (!result) {
        return undefined;
      }
      return toRespondOptions(request.requestId, result);
    },
  };
}

// ==================================================================== 响应构造

/** `jsonResponse` / `textResponse` / `binaryResponse` 的第二个参数。 */
export interface JsResponseInit {
  status?: number;
  headers?: Record<string, string>;
}

/** 合并 `Content-Type` 与用户 headers：大小写不敏感，用户给的优先（只保留一个 Content-Type 键）。 */
function withContentType(contentType: string, headers?: Record<string, string>): Record<string, string> {
  const merged: Record<string, string> = { 'Content-Type': contentType };
  for (const [key, value] of Object.entries(headers ?? {})) {
    const existing = Object.keys(merged).find((name) => name.toLowerCase() === key.toLowerCase());
    if (existing && existing !== key) {
      delete merged[existing];
    }
    merged[key] = String(value);
  }
  return merged;
}

/** JSON 响应（自动 `application/json` + UTF-8）。 */
export function jsonResponse(body: unknown, init: JsResponseInit = {}): JsRouteResponse {
  return {
    status: init.status ?? 200,
    headers: withContentType('application/json; charset=utf-8', init.headers),
    body: JSON.stringify(body),
  };
}

/** 纯文本响应（自动 `text/plain; charset=utf-8`）。 */
export function textResponse(body: string, init: JsResponseInit = {}): JsRouteResponse {
  return {
    status: init.status ?? 200,
    headers: withContentType('text/plain; charset=utf-8', init.headers),
    body,
  };
}

/** 二进制响应（必须给 `contentType`）。 */
export function binaryResponse(
  body: Uint8Array | ArrayBuffer,
  contentType: string,
  init: JsResponseInit = {},
): JsRouteResponse {
  return {
    status: init.status ?? 200,
    headers: withContentType(contentType, init.headers),
    body,
  };
}

/** 空响应（默认 204）。 */
export function emptyResponse(status = 204): JsRouteResponse {
  return { status, body: '' };
}

function bodyToBase64(body: JsRouteResponse['body']): string {
  if (body === undefined || body === null) {
    return '';
  }
  if (typeof body === 'string') {
    return textToBase64(body);
  }
  if (body instanceof Uint8Array) {
    return bytesToBase64(body);
  }
  if (body instanceof ArrayBuffer) {
    return bytesToBase64(new Uint8Array(body));
  }
  throw new Error('INVALID_RESPONSE_BODY: expected string, Uint8Array or ArrayBuffer');
}

/** 把 `JsRouteResponse` 转成 `respondToRequest` 的参数。 */
export function toRespondOptions(requestId: string, response: JsRouteResponse): RespondToRequestOptions {
  const headers: Record<string, string> = {};
  for (const key of Object.keys(response.headers ?? {})) {
    headers[key] = String((response.headers as Record<string, string>)[key]);
  }
  const options: RespondToRequestOptions = {
    requestId,
    status: response.status ?? 200,
    headers,
    bodyBase64: bodyToBase64(response.body),
  };
  if (response.contentType && !Object.keys(headers).some((key) => key.toLowerCase() === 'content-type')) {
    options.contentType = response.contentType;
  }
  return options;
}
