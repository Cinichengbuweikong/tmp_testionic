# capacitor-python

在 Capacitor App 里运行**真正的 Python**（不是 WebView 沙盒里的玩具）。两套原生引擎、一套 API：

| 平台 | 引擎 | Python | 依赖 WebView？ |
| --- | --- | --- | --- |
| **Android 7+** | **Chaquopy**（CPython 3.11 内嵌在 APK/AAR 里） | **3.11.x** | ❌ 不依赖 |
| **iOS 15+** | **Python-Apple-support**（CPython 3.11 静态库 + stdlib） | **3.11.x** | ❌ 不依赖 |
| Web | **Pyodide**（CPython → WebAssembly） | 3.14.x | ✅ 需要较新浏览器 |

> Chaquopy 只有 Android 版（Gradle 插件 + JVM 桥）；iOS 用 BeeWare 的 Python-Apple-support。
> 两者都是 **CPython 3.11**，共用同一份 `capython/runtime.py`（会话、stdout/stderr 代理、阻塞 stdin、
> JSON 结果）—— API 一样、Python 版本一样、行为一样。只有 Web 走 WASM。
>
> **Python ↔ App 原生代码**：Android/iOS 都有同进程双向桥（`native.call/register/emit` +
> `PythonNative`），并按会话隔离 handler；iOS 上还内置了 `http.request`（URLSession），
> 让没有 `socket` 的 Python 也能发网络请求。见「[Python ↔ App 原生代码](#python--app-原生代码双向调用)」。

```ts
import { Python } from 'capacitor-python';
import { initEditor } from 'capacitor-python/editor';

const editor = initEditor('#editor', { value: 'name = input("Name? ")\nprint("hi", name)' });

const session = await Python.createSession({ name: 'demo' });
session.onStdout((text) => console.log(text));     // 实时
session.onStderr((text) => console.warn(text));
session.onState((event) => console.log(event.state));

await session.exec(editor.getValue());             // 执行到 input() 会挂起
await session.writeStdin('Alice');                 // 输入 → 脚本继续
await session.terminate();
```

---

## 能力边界（你关心的六个问题）

### 1. "独立进程或线程运行 Python，崩溃不影响主程序" —— 做到一半，需要分清"崩溃"指什么

| 情况 | 会不会影响主程序 | 说明 |
| --- | --- | --- |
| Python 代码**抛未捕获异常**（`raise`、`NameError`、`ValueError`…） | ❌ 不影响 | 运行时在 Python 侧捕获所有 `BaseException`，转成 `{type, message, traceback}` 返回；会话继续可用，其它会话不受影响 |
| 用户代码 `sys.exit()` / `SystemExit` | ❌ 不影响 | 被捕获，当作正常结束 |
| 死循环 | ⚠️ 部分 | JS `Python.exec(..., timeoutMs)` 超时会 reject 并调用 `terminateSession`；Python 线程不会被强杀（要等它返回/下一条 bytecode），iOS 上无法强杀。`PythonNative.execBlocking` 的 timeout 只是调用方 Future 等待 |
| **段错误 / 原生崩溃**（C 扩展越界、`os._exit()`、JVM/ObjC 层崩溃） | ✅ **会影响，App 直接退出** | 原生引擎是**同进程**的。要真隔离只能把 Python 放进独立 OS 进程（Android `:python` 服务 / iOS 不可能），本插件没做 |
| Web（Pyodide） | ❌ 不影响 | 每会话独立 Web Worker，`terminate()` 可强杀 |

**结论**：会话级隔离（异常、变量互不污染、死循环可丢弃）做到了；**进程级隔离还没做**。
如果你要求"Python 段错误也不能带走 App"，那 Android 需要加 `:python` 独立进程 + AIDL（路线图里有），
iOS 上则**没有任何办法**（Apple 禁止 fork/exec/子进程）。

### 2. 实时 stdin / stdout / stderr —— stdout/stderr 完全做到；stdin 原生真阻塞

- **stdout / stderr**：Python 的 `write()` 一发生就通过回调（Android: Java 桥；iOS: C 模块）立刻推给 JS，
  是真正的流式；`print("x", end="")`、`input("提示：")` 的提示符都会即时出现（用 Pyodide 的 `batched` 会吞掉这些）。
- **stdin**：Android/iOS 上是**真阻塞**——`input()` 会挂住该会话的 Python 线程，等你 `writeStdin()` 才返回。
  实测（Android 真机）：`input("你叫什么？ ")` 的提示符实时出现 → 900ms 后 `writeStdin('Bob')` → 脚本继续。
- **Web**：浏览器拿不到 SharedArrayBuffer，只能"预先推入多行、脚本按顺序消费"（`queued` 模式）。

### 3. 多份代码同时运行 + 检测状态 + 交互 —— 做到了（但受 GIL 限制）

```ts
const a = await Python.createSession({ name: 'a' });
const b = await Python.createSession({ name: 'b' });
a.onStdout((t) => console.log('A:', t));
b.onStdout((t) => console.log('B:', t));

await Promise.all([a.exec('import time; time.sleep(1)'), b.exec('import time; time.sleep(1)')]);
// 实测总耗时 ~1010ms（不是 2000ms）→ 两个会话确实在交替执行
```

- **状态**：`session.state`（`idle/running/installing/terminated/error`）+ `onState()` 事件；
  `Python.listSessions()` 列出全部；
- **交互**：每个会话独立 `writeStdin` / `exec` / `run` / `terminate` / `restart`，globals 互不可见（`x=42` 在另一个会话里是 `NameError`）；
- **限制**：CPython 有 GIL，**CPU 密集**的代码不会真正并行（一个会话算 10 秒，另一个要排队）；
  I/O（`sleep`、网络、文件）会释放 GIL，所以能交错。要真并行只能多进程（同第 1 条）。

### 4. 安装 pip 包 / 打包时嵌入 —— 矩阵

| | Android | iOS | Web |
| --- | --- | --- | --- |
| **普通（纯 Python）包** | ✅ 构建期 `pip { install }` + ✅ 运行时 `installWheels()` | ✅ 构建期 `ios/requirements.txt` 嵌入 | ✅ 运行时 `micropip`（在线/离线） |
| **C 扩展包（numpy 等）** | ✅ 构建期 `pip { install 'numpy' }`（Chaquopy 有 Android wheel） | ⚠️ 需要宿主 App 加 Run Script + 自备 iOS wheel | ✅ 用 Pyodide 已编译的 numpy 轮子 |

实测：Android 构建期打包 `requests 2.34.2`（清数据后仍可 `import`）、运行时装 `six 1.17.0`；
iOS 构建期嵌入 `typing_extensions 4.12.2`（autotest 断言通过）；Web 走 micropip。
详细命令见 **[pip 包：三个平台的完整示例](#pip-包三个平台的完整示例)**。

### 5. 代码编辑器 —— 做到了

`capacitor-python/editor`：CodeMirror 6，Python 高亮、`if:` 自动缩进、括号匹配/折叠、
内置函数补全、`Mod-Enter` 运行、get/set/insert/focus/readOnly/theme/undo/redo、多实例、干净销毁。
测试页里有一个**真机实验台**（编辑器 + 运行 + 停止 + 重启 + stdin 输入框 + 流式输出）。

### 6. 未来升级 Python 版本 —— 设计好了，见 [维护与升级](#维护与升级python-版本)

- Android：改 `chaquopy { version }` 一行；
- iOS：改 `scripts/fetch-python-ios-runtime.mjs` 里的 `RELEASES` 表（版本号/URL/sha256），Swift 从
  `PythonRuntime.json` 读取 `series`，**不需要改代码**；
- Web：`fetch-python-runtime.mjs --version` + `DEFAULT_PYODIDE_VERSION`。
- 三端都有"升级检查清单"和回滚方式。

---

## 安装

```bash
# 1) 构建插件（生成 dist/）
cd plugins/capacitor-python && npm install && npm run build

# 2) 安装插件并同步原生工程
npm install ./plugins/capacitor-python
npx cap sync

# 3) iOS：下载原生 CPython 运行时（Python-Apple-support xcframework + 裁剪后的 stdlib，不入库）
node plugins/capacitor-python/scripts/fetch-python-ios-runtime.mjs

# 4) 只在还需要 Web 端时：下载 Pyodide 运行时（13MB，不入库）
node plugins/capacitor-python/scripts/fetch-python-runtime.mjs
```

- **Android**：`android/build.gradle` 已应用 Chaquopy，Python 3.11 + 三个 ABI（arm64-v8a / armeabi-v7a / x86_64）
  随 AAR 进入 APK，宿主 app 零配置。APK 约 +19MB（三 ABI）；正式发布建议 ABI split 或 App Bundle。
- **iOS**：`fetch-python-ios-runtime.mjs` 把 `Python.xcframework` 放到 `ios/`、裁剪后的 stdlib 放进 SPM 资源；
  `npx cap sync` 后 Xcode 自动链接/打包（插件本身**不需要 Podfile，也不需要改 Xcode 工程**）。
  但如果你要在 **App 原生 Swift 代码**里 `import CapacitorPython` 使用 `PythonNative`，
  需要按「Python ↔ App 原生代码」的 5.1 把 `CapacitorPython` product 直接加到 App target。
- **Web**：`public/python-runtime/` 是 Pyodide 资源，`npx cap sync` 会拷进 App；只做原生可以跳过第 4 步。

---

## 快速上手

```ts
import { Python, checkPythonSupport } from 'capacitor-python';
import { initEditor, getEditorValue } from 'capacitor-python/editor';

// 0) 平台能力（原生恒为 supported；Web 会检查浏览器版本）
const support = await checkPythonSupport();

// 1) 启动解释器（幂等；Android/iOS 约 1s）
const info = await Python.initialize();
console.log(info.engine, info.pythonVersion);      // 'native' | 'pyodide', '3.11.17'

// 2) 建会话 —— 返回会话句柄，自带流式输出 / stdin / 执行
const session = await Python.createSession({ name: 'demo' });
session.onStdout((text) => console.log(text));
session.onStderr((text) => console.warn(text));
session.onState((event) => console.log(event.state));

// 3) 执行（两种方式）
const r1 = await session.exec('print("a"); 1 + 1');   // { result:'2', stdout:'a\n', stderr:'' }
const r2 = session.run('for i in range(3): print(i)'); // 立即返回 { executionId }，输出走事件

// 4) stdin
await session.writeStdin('Alice');

// 5) 收尾
await session.terminate();
```

---

## Python ↔ App 原生代码（双向调用）

除了 JS ↔ Python，插件还提供了 **Python ↔ App 自己的 Java/Kotlin/Swift 代码** 的
同进程双向桥，不经过 WebView、socket 或新的进程：

- **Python → 原生**：`native.call("app.info", {...})` 同步拿原生返回值；`native.emit(...)` 发事件。
- **原生 → Python**：`PythonNative.call(session, "py.add", argsJson)` 调 Python 注册的函数并拿结果。
- 两端统一 JSON；Python handler 返回值会以 `{ok:true,result:...}` envelope 回传。
- **多会话兼容**：`native.register()` 的 handler 按会话隔离（A/B 注册同名 `who` 不会互相覆盖）；
  同一会话的 `exec` 和原生 `call` 串行化，不同会话仍可并发；stdout/stdin 仍按线程/会话归属。

### 先看全貌：两条方向

```
Python 代码（capython.native）                 App 原生代码（Java/Kotlin/Swift）
──────────────────────────────                 ─────────────────────────────
native.call("device.info", {...})  ─────────▶  PythonNative.registerHandler("device.info", ...)
                                                handler(payloadJson) -> JSON string
        ◀──────────── {ok, result} ───────────

native.register("py.add", fn)      ◀─────────  PythonNative.call(sessionId, "py.add", argsJson)
Python 的 fn(args: dict) -> JSON               返回 {ok, result} / {ok:false, type, message}
        ───────────── {ok, result} ──────────▶
```

- **Python → 原生**：topic + JSON payload；原生 handler 在 Python 调用线程上同步执行，返回 JSON。
- **原生 → Python**：session + function + JSON args；Python handler 接收 dict，返回 JSON 可序列化值。
- 两端统一 envelope：成功 `{ok:true,result:...}`，失败 `{ok:false,type,message,...}`。
- 全程**同进程**，不经过 WebView、socket 或新进程；iOS 的 C 回调由插件 load 或 `PythonNative.initialize()` 安装。

### `capython.native` 是从哪里来的？

它不是 pip 包装出来的，也不是运行时生成的；它是插件源码里的一份**纯 Python 模块**，
Android 和 iOS 各放了一份（内容相同）：

| 平台 | 源文件 | 构建时怎么进 App |
| --- | --- | --- |
| Android | `plugins/capacitor-python/android/src/main/python/capython/native.py` | Chaquopy 默认把 `src/main/python` 打进 AAR/APK 的 Python 资源 |
| iOS | `plugins/capacitor-python/ios/Sources/PythonPlugin/python/capython/native.py` | `Package.swift` 的 `.copy("python")` 把整个 `python/` 复制进 SPM 资源 bundle |

> 两份 `native.py` 内容相同；如果扩展桥本身，要同步两份并重建。

同目录还有：

```
capython/
├── __init__.py       # 包标记
├── native.py         # 本文的主角：Python <-> 原生桥
└── runtime.py        # 会话、stdout/stderr、stdin、exec/run 的运行时（引擎用）
```

**Android 运行时的加载路径**：

1. `PythonPlugin.initialize` → `PythonEngine.ensureStarted()` → Chaquopy `Python.start(...)`；
2. `Python.getInstance().getModule("capython.runtime")` 拿到 `runtime.py`，执行 `install()`；
3. `sys.path` 里已经有插件的 `src/main/python`（Chaquopy 打包的 Python 源码），所以用户代码
   `import capython.native` 能找到同一个包；
4. `native.py` 里的 `from java import jclass` 是 Chaquopy 提供的 Java 桥；它拿
   `capacitorpython.PythonBridge`，调用 `static nativeCall/nativeEmit`。

**iOS 运行时的加载路径**：

1. `PythonEngineIOS.start()` 从 `Bundle.module.resourceURL/python`（或宿主 Run Script 生成的
   `App.app/python`）找到资源根；
2. 把资源根、`lib/pythonX.Y`、`site-packages` 拼成 `sys.path`/`PYTHONPATH`，交给 C `cp_init`；
3. `python/capython/` 就在资源根下，所以 `import capython.native` 能直接加载；
4. `PythonShim.c` 在初始化时注册了一个低级 C 模块 `capython_bridge`，导出
   `emit`/`readline`/`post`/`call`；`native.py` 用 `import capython_bridge` 调它；
5. 插件 `PythonPlugin.load()` / `PythonNative.initialize()` 会调用 `installCallbacks()`，用
   `cp_set_message` / `cp_set_native_call` 把 `capython_bridge.post`/`call` 接到 Swift handler；
   纯 JS 路径不需要额外初始化。只有直接使用 `PythonEngineIOS.start()` 而绕过插件/`PythonNative`
   时，这两个 C 回调才不会被安装。

> `capython.runtime` 在 iOS 上由 C 以模块名 `capython_runtime` 执行（不是用户 import 的那份）；
> 用户代码只需要 `import capython.native`。`native.py` 的当前会话标记由 runtime 在执行前设置，
> 所以 `native.register()` 的 handler 才会归到正确会话。

**Web/Pyodide**：没有打包 `capython.native`，也没有原生桥。这一节只适用于 Android/iOS。

### `native` 是什么？`capython.native` 里有什么？

```python
import capython.native as native
```

这里的 `native` **就是 `capython.native` 模块对象本身**（module），不是类、不是实例、不是全局对象。
`as native` 只是起了一个短名字；你也可以：

```python
from capython.native import call, emit, register, platform
```

公开 API 只有这几个：

| API | 签名/返回 | 说明 |
| --- | --- | --- |
| `register(name, handler)` | `handler` 原样返回 | 注册一个**当前会话**的 Python handler，供原生 `PythonNative.call(sessionId, name, args)` 调用；`handler` 接收 dict，返回 JSON 可序列化值 |
| `unregister(name)` | `None` | 删除当前会话的 handler |
| `call(topic, payload=None, timeout=30.0)` | 原生 `result` 解码后的值 | 调原生 handler；失败抛 `RuntimeError`；`timeout` 单位是秒 |
| `emit(topic, payload=None)` | `None` | 给原生发事件，不等结果 |
| `platform()` | `"android"` / `"ios"` / `"unknown"` | **函数**，要写成 `native.platform()`，不是 `native.platform` 属性 |

模块里还有这些**内部实现**，不要依赖：

| 名称 | 作用 |
| --- | --- |
| `_Bridge` / `_PLATFORM` | 选中的底层桥（Java 或 C）和平台标记 |
| `_HANDLERS` | `{session_id: {name: handler}}` 的会话隔离注册表 |
| `_local` / `_set_current_session` | runtime 在执行前设置的**线程本地**当前会话 id |
| `_dispatch(session_id, name, payload)` | 原生 → Python 的内部分发入口 |
| `_native_call` / `_native_emit` | 平台相关的底层函数 |

**底层桥 vs 公开 API**：

- Android：`native.py` → `java.jclass("capacitorpython.PythonBridge")` → `nativeCall`/`nativeEmit`；
- iOS：`native.py` → `capython_bridge.call`/`post`（C）→ `cp_set_native_call`/`cp_set_message` 设置的回调；
- `capython_bridge` 是 iOS 的 C 模块，`PythonBridge` 是 Android 的 Java 类；**业务代码统一用
  `capython.native`**，不要直接依赖这两个底层实现。

**返回值/错误的形状**：

```python
# Python -> 原生：成功
native.call("device.info", {})          # -> {"platform": "ios", "system": "..."}

# 原生 handler 抛异常：Python 侧是 RuntimeError
try:
    native.call("device.info", {})
except RuntimeError as exc:
    print(exc)                          # PY_NATIVE_CALL_FAILED: IllegalStateException: ...
```

```java
// 原生 -> Python：成功
{"ok":true,"result":{"sum":5}}

// Python handler 不存在
{"ok":false,"type":"KeyError","message":"PY_NATIVE_NO_HANDLER: py.add"}

// Python handler 抛异常（runtime 捕获，不崩 App）
{"ok":false,"type":"ValueError","message":"...","traceback":"..."}
```

### 我应该选哪种接入方式？

| 方式 | 谁创建 Python 会话 | 原生 handler 写在哪 | 适合 |
| --- | --- | --- | --- |
| **JS 驱动** | JS `Python.createSession()` | App 原生代码（注册后，JS 执行 Python 调它） | 已有 JS UI，只想给 Python 暴露几个原生能力 |
| **App 原生驱动** | App `PythonNative.createSession()` | App 原生代码 | 原生页面/SDK 自己跑 Python，不经过 WebView |
| **插件级** | 任意 | 插件源码 `PythonPlugin.load()` / `PythonNative` | 所有使用该插件的 App 都要有的通用能力（如 `http.request`） |

大多数 App 用第一种即可：**App 只注册 handler，Python 代码仍由 JS/编辑器发起**。
下面 Android/iOS 两节都按“JS 驱动 + App 原生驱动”分别给完整例子。

### Python 侧

```python
import capython.native as native

# 1) 注册供原生调用的函数（只在“当前会话”有效）
def add(args):
    # 原生传的是 JSON object，runtime 已经解析成 dict
    return {"sum": args.get("a", 0) + args.get("b", 0)}

native.register("py.add", add)

# 2) 调原生 handler（同步拿结果；原生异常会变成 RuntimeError）
info = native.call("device.info", {"from": "python"})
print(info)  # 原生返回的 JSON 值，不是 JSON 字符串

# 3) 发事件，不等结果；原生监听者收到的是 payload JSON
native.emit("app.event", {"value": 1})

# 4) 平台（注意是函数）
print(native.platform())  # "android" / "ios" / "unknown"
```

要点：

- `native.call` 的 `payload` 会 `json.dumps`；不要传不可 JSON 序列化的对象（如打开的文件、自定义类实例）。
- 原生 handler 返回的 JSON 会先被原生侧包成 `{ok:true,result:...}`；`native.call` 只返回 `result`。
- 原生 handler 抛异常时，原生侧返回 `{ok:false,...}`；`native.call` 抛 `RuntimeError`，
  消息里带 `PY_NATIVE_CALL_FAILED`。
- `native.register` 的 handler **不是全局的**：A 会话注册 `who`，B 会话再注册同名 `who`，两者互不覆盖。
  原生调用时必须带对应的 `sessionId`。
- `native.register` 通常写在 `Python.exec/run` 的代码里（或由它 import 的模块里），不要写在
  模块顶层初始化以外的奇怪线程；当前会话由 runtime 在执行前设置。

### Android 一步步：给 Python 添加原生功能

#### 4.1 先定协议

先定三件事，后面代码都围绕它：

1. **topic**：例如 `device.info`、`app.toast`、`my.feature.do`；建议加模块前缀，避免冲突。
2. **payload**：Python 传给原生的 JSON object；原生 handler 收到的是 JSON **字符串**，自己解析。
3. **result**：原生返回 JSON 字符串；Python `native.call` 返回解析后的值。
   失败就抛异常，让原生侧返回 `{ok:false,...}`。

#### 4.2 最简方式（JS 驱动）：App 只注册 handler

适合“Python 代码由 JS/编辑器执行，只想让 Python 调几个原生能力”。

**第 1 步：在 App 模块新建 handler 类**

文件：`android/app/src/main/java/com/myapp/testionic/AppPythonBridge.java`

```java
package com.myapp.testionic;

import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import org.json.JSONObject;

import capacitorpython.PythonNative;

/** App 自己的 Python <-> 原生 handler。 */
public final class AppPythonBridge {
    private static volatile boolean installed = false;

    private AppPythonBridge() {}

    public static void install(Context context) {
        if (installed) {
            return;
        }
        installed = true;

        // Python: native.call("device.info", {}) -> {"platform":"android",...}
        PythonNative.registerHandler("device.info", payloadJson -> {
            JSONObject result = new JSONObject();
            result.put("platform", "android");
            result.put("sdk", Build.VERSION.SDK_INT);
            result.put("model", Build.MODEL);
            return result.toString();       // 必须是 JSON 字符串
        });

        // Python: native.call("app.toast", {"text":"hi"})
        PythonNative.registerHandler("app.toast", payloadJson -> {
            JSONObject args = new JSONObject(payloadJson);
            String text = args.optString("text", "");
            // handler 在 Python 线程上；UI 操作切主线程
            new Handler(Looper.getMainLooper()).post(() ->
                    Toast.makeText(context.getApplicationContext(), text, Toast.LENGTH_SHORT).show());
            return "{\"shown\":true}";
        });

        // 可选：提前启动解释器；JS 已经 Python.initialize() 时是幂等的。
        new Thread(() -> {
            try {
                PythonNative.initialize(context.getApplicationContext());
            } catch (Throwable ignored) {
                // 这里只预热；真正的错误由 Python.initialize/exec 报给 JS
            }
        }, "python-native-init").start();
    }
}
```

**第 2 步：在 Activity/Application 启动时注册**

`android/app/src/main/java/com/myapp/testionic/MainActivity.java`：

```java
@Override
protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    AppPythonBridge.install(getApplicationContext());
    // ... 原来的 super/webview 初始化
}
```

也可以放在自定义 `Application.onCreate()`；只要保证在 Python 第一次 `native.call` 之前执行。

**第 3 步：Python 侧直接调用**

这段代码可以来自 JS：

```js
await Python.exec(`
import capython.native as native
info = native.call("device.info", {})
print(info["platform"], info["sdk"])
native.call("app.toast", {"text": "hello from Python"})
`);
```

或者来自编辑器/后端下发的 Python 代码。`native` 就是上面说的模块。

**Android 的重要细节**：

- `PythonNative.registerHandler` 只写 `PythonBridge` 的静态 map，**不需要先 `initialize`**；
  JS 的 `Python.initialize()` 会启动解释器，之后 Python 调 handler 就能用。
- 上面 `initialize` 预热是可选的；不调用也能工作（只是首次 Python 启动稍慢）。
- 如果 App 完全不使用 JS，而由原生自己创建会话，看下一节。
- Kotlin 用法相同：`PythonNative.registerHandler("device.info") { payload -> ... }`；
  `initialize/execBlocking/call` 放到 `Dispatchers.IO`/后台线程，不要在 `Dispatchers.Main`。

#### 4.3 App 原生驱动：原生创建会话并调用 Python

适合原生的 Activity/Service/SDK 自己执行 Python，不经过 WebView。

```java
new Thread(() -> {
    try {
        // 1) 启动解释器（阻塞；必须在后台线程）
        PythonNative.initialize(getApplicationContext());

        // 2) 注册 Python -> 原生的 handler
        PythonNative.registerHandler("device.info", payloadJson -> {
            JSONObject result = new JSONObject();
            result.put("platform", "android");
            result.put("sdk", Build.VERSION.SDK_INT);
            return result.toString();
        });

        // 3) 原生创建会话
        String sessionId = PythonNative.createSession(getApplicationContext(), "native-demo");

        // 4) 执行 Python：调原生 handler + 注册给原生调用的 py.add
        String code = """
                import capython.native as native
                info = native.call("device.info", {})
                print(info)

                def add(args):
                    return {"sum": args.get("a", 0) + args.get("b", 0)}

                native.register("py.add", add)
                """;
        JSONObject exec = new JSONObject(
                PythonNative.execBlocking(sessionId, code, 120_000));
        Log.d("PyNative", "exec=" + exec);

        // 5) 原生 -> Python：调 py.add，拿 {ok:true,result:{sum:5}}
        JSONObject call = new JSONObject(
                PythonNative.call(sessionId, "py.add", "{\"a\":2,\"b\":3}", 30_000));
        Log.d("PyNative", "call=" + call);
    } catch (Throwable error) {
        Log.e("PyNative", "native python failed", error);
    }
}, "python-native-driver").start();
```

事件方向：

```python
# Python 侧
native.emit("app.event", {"value": 1})
```

```java
// App 侧（可以放在 install/初始化时）
PythonNative.addNativeListener((topic, payloadJson) -> {
    Log.d("PyNative", topic + " " + payloadJson);   // app.event {"value":1}
});
```

会话生命周期：

- `PythonNative` **没有** `terminateSession` facade；Android 的 `PythonPlugin.handleOnDestroy()`
  默认会 `terminateAll()`；
- 如果 App 要跨 Activity 长期持有，调用
  `PythonNative.setKeepSessionsOnBridgeDestroy(true)`，然后由 App 自己管理生命周期
  （需要精细终止时，可以用 JS 的 `Python.terminateSession(sessionId)`，或扩展 `PythonNative` facade）；
- 不要让 `execBlocking`/`call` 跑在主线程；`exec` 超时只是 Future 超时，Python 线程还在跑。

#### 4.4 Android 代码应该放在哪里？

| 内容 | 推荐位置 | 说明 |
| --- | --- | --- |
| **App 专属**的 handler/启动代码 | `android/app/src/main/java/com/myapp/testionic/` | 不需要改插件；升级插件不覆盖 |
| **所有 App 通用**的 handler | `plugins/capacitor-python/android/src/main/java/capacitorpython/`，在 `PythonPlugin.load()` 里注册 | 需要重新构建插件/AAR |
| Python 桥本身 | `plugins/capacitor-python/android/src/main/python/capython/native.py` | 纯 Python；不要为了业务改它 |
| 可复用的 Python 模块 | 插件 `android/src/main/python/` 下新增包 | 会打进 AAR；业务一次性代码也可以直接放 JS 字符串/Asset，用 `exec` 执行 |
| **不要改** | `android/app/src/main/assets/public/`、`dist/`、`build/`、`node_modules/` | 这些是 Web 构建产物或依赖，`cap copy`/构建会覆盖 |

> App 模块默认**没有** apply Chaquopy。自己往 `android/app/src/main/python` 放 `.py` 不会自动打包；
> 需要可 import 的模块时，放到插件的 `src/main/python` 并重建插件，或把代码作为字符串/Asset 传给 `exec`。

### iOS 一步步：给 Python 添加原生功能

#### 5.1 先让 App target 直接链接 `CapacitorPython`

这一步是 iOS 最容易卡住的地方。`ios/App/CapApp-SPM/Package.swift` 里虽然依赖了
`CapacitorPython` product，但 **App target 只依赖 `CapApp-SPM` target 时，Swift 不能直接
`import CapacitorPython`**；必须让 App target 自己链接这个 product。

在 Xcode 里：

1. 打开 `ios/App/App.xcodeproj`；
2. 选中 **App** target → **General** → **Frameworks, Libraries, and Embedded Content**；
3. 点 `+`，选择 **CapacitorPython**（来自 `CapacitorPython` package）；
4. 确认 App target 的 Swift 文件可以 `import CapacitorPython`；
5. 以后跑 `npx cap sync ios` 后回来检查这个链接是否还在（`CapApp-SPM` 是生成/管理文件，
   不要只改它的 target 依赖来替代 App target 的链接）。

如果列表里没有：先确认 `CapacitorPython` package 已经加到工程（`Package Dependencies`），
或者用 Xcode 的 **File → Add Package Dependencies…** 添加本仓库的插件包，再重复第 3 步。

> 这段链接只影响 **App 原生代码直接使用 `PythonNative`**。如果你完全不写 App 原生代码，
> 只通过 JS 使用插件，不需要这一步。

#### 5.2 最简方式（JS 驱动）：App 只注册 handler

**第 1 步：在 App target 新建 Swift 文件**

文件：`ios/App/App/AppPythonBridge.swift`（记得在 Xcode 里把文件加入 **App** target）。

```swift
import CapacitorPython
import Foundation
import UIKit

enum AppPythonBridge {
    private static var installed = false

    static func install() {
        guard !installed else { return }
        installed = true

        DispatchQueue.global(qos: .userInitiated).async {
            do {
                // 插件 load 已安装 C 回调；这里显式 initialize 会启动解释器并让
                // App 原生驱动的 createSession/exec 也能直接用。纯 JS 驱动时，
                // 只调用 JS Python.initialize 也可以。
                try PythonNative.shared.initialize()

                // Python: native.call("device.info", {})
                PythonNative.shared.registerHandler("device.info") { _ in
                    let info: [String: Any] = [
                        "platform": "ios",
                        "system": UIDevice.current.systemVersion,
                        "model": UIDevice.current.model
                    ]
                    let data = try JSONSerialization.data(withJSONObject: info)
                    return String(data: data, encoding: .utf8) ?? "{}"
                }

                // Python: native.call("app.openURL", {"url":"https://..."})
                PythonNative.shared.registerHandler("app.openURL") { payload in
                    guard let data = payload.data(using: .utf8),
                          let args = try JSONSerialization.jsonObject(with: data) as? [String: Any],
                          let text = args["url"] as? String,
                          let url = URL(string: text) else {
                        throw NSError(domain: "app", code: 1, userInfo: [
                            NSLocalizedDescriptionKey: "url is required"
                        ])
                    }
                    DispatchQueue.main.async {
                        UIApplication.shared.open(url)
                    }
                    return "{\"opened\":true}"
                }
            } catch {
                NSLog("AppPythonBridge initialize failed: \(error)")
            }
        }
    }
}
```

**第 2 步：在 AppDelegate 启动时安装**

```swift
func application(_ application: UIApplication,
                 didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
    AppPythonBridge.install()
    return true
}
```

**第 3 步：Python 侧直接调用**

```js
await Python.exec(`
import capython.native as native
info = native.call("device.info", {})
print(info["platform"], info["system"])
native.call("app.openURL", {"url": "https://example.com"})
`);
```

**iOS 的重要细节**：

- **C 回调已由插件安装**：`PythonPlugin.load()` 会调用
  `PythonNative.shared.installCallbacks()`，把 `capython_bridge` 的 `post`/`call` 接到 Swift handler。
  因此纯 JS 的 `Python.initialize()` + `native.call` 可以直接工作，不要求 App 先调用
  `PythonNative.initialize()`。
- **`PythonNative.shared.initialize()` 仍有用**：它会额外启动解释器（幂等），适合 App 原生驱动的
  `createSession/exec`；它也会再安装一次 C 回调（幂等）。
- 只有绕过插件、直接使用 `PythonEngineIOS.start()` 时，才需要自己确保 C 回调已安装。
- `initialize()` 会阻塞到解释器启动，放在后台队列；不要在主线程。
- handler 在 Python 调用的线程上执行；UI 操作要 `DispatchQueue.main.async`。
- handler 必须返回 **JSON 字符串**；返回对象/字典不会被自动序列化。

#### 5.3 App 原生驱动：原生创建会话并调用 Python

```swift
DispatchQueue.global(qos: .userInitiated).async {
    do {
        // 1) 初始化解释器 + C 回调
        try PythonNative.shared.initialize()

        // 2) 注册 Python -> 原生
        PythonNative.shared.registerHandler("device.info") { _ in
            let info: [String: Any] = [
                "platform": "ios",
                "system": UIDevice.current.systemVersion
            ]
            let data = try JSONSerialization.data(withJSONObject: info)
            return String(data: data, encoding: .utf8) ?? "{}"
        }

        // 3) 原生创建会话
        let sessionId = try PythonNative.shared.createSession(name: "native-demo")

        // 4) 执行 Python：调原生 + 注册 py.add
        let code = """
        import capython.native as native
        info = native.call("device.info", {})
        print(info)

        def add(args):
            return {"sum": args.get("a", 0) + args.get("b", 0)}

        native.register("py.add", add)
        """
        let execJson = PythonNative.shared.exec(session: sessionId, code: code)
        print("exec =", execJson)          // {"ok":true,"result":null}

        // 5) 原生 -> Python
        let callJson = PythonNative.shared.call(
            session: sessionId,
            function: "py.add",
            argsJson: "{\"a\":2,\"b\":3}"
        )
        print("call =", callJson)          // {"ok":true,"result":{"sum":5}}
    } catch {
        NSLog("native python failed: \(error)")
    }
}
```

事件方向：

```python
# Python 侧
native.emit("app.event", {"value": 1})
```

```swift
// App 侧：addEventListener 返回 token，用于取消
let token = PythonNative.shared.addEventListener { topic, payload in
    print("native event", topic, payload)   // app.event {"value":1}
}
// 不需要时：PythonNative.shared.removeEventListener(token)
```

会话生命周期：

- `PythonNative` 目前没有 `terminateSession` facade；iOS 侧用 JS 的
  `Python.terminateSession(sessionId)`，或随 App/引擎生命周期结束；
- JS `Python.terminateSession` 会 reset 空闲会话的 Python globals/native handlers；运行中的会话
  在 `cp_run`/`cp_run_native` 返回后清理，不会强杀；
- 原生长期持有时 `setKeepSessionsOnBridgeDestroy(true)` 只是记录标志，具体销毁仍由插件/App 管理；
- `exec`/`call` 是阻塞调用，必须在后台队列；`exec` 的 `timeoutMs` 是提示，Python 线程不会因为
  Swift 侧返回而立刻停止。

#### 5.4 iOS 代码应该放在哪里？

| 内容 | 推荐位置 | 说明 |
| --- | --- | --- |
| **App 专属**的 handler/启动代码 | `ios/App/App/AppPythonBridge.swift` + `AppDelegate.swift` | 不需要改插件；记得加入 App target |
| **所有 App 通用**的 handler | `plugins/capacitor-python/ios/Sources/PythonPlugin/`，在 `PythonPlugin.load()` 里注册 | 需要重新构建插件；插件 load 会安装 C 回调 |
| Python 桥本身 | `plugins/capacitor-python/ios/Sources/PythonPlugin/python/capython/native.py` | 纯 Python，SPM `.copy("python")` 打包 |
| 可复用的 Python 模块 | 插件 `ios/Sources/PythonPlugin/python/` 下新增包 | 会被复制进 SPM 资源；业务一次性代码可以直接放 JS 字符串/Asset |
| **不要改** | `ios/App/App/public/`、`ios/App/Pods/`、`dist/`、`build/` | Web 构建产物、Pods/构建目录，`cap copy`/构建会覆盖 |

> 插件级 handler 在 `PythonPlugin.load()` 注册即可；iOS 的 C 回调也由同一次 `load()` 安装。
> App 原生驱动（自己 `createSession/exec`）仍然要先在后台调用 `PythonNative.shared.initialize()`
> 启动解释器；纯 JS 驱动则只需 JS `Python.initialize()`。

### 自定义 Python 包：`import aaa` 到底能不能直接 import？

**结论**：能，但前提不是“建了目录”，而是这个目录最终进了该平台的 Python `sys.path`。
在本仓库里，把包放到**插件的 Python 源码根**，并在对应平台重新构建，Android/iOS 的 Python
代码里都可以直接：

```python
import aaa
```

| 平台 | 放在这里 | 为什么能 import |
| --- | --- | --- |
| Android | `plugins/capacitor-python/android/src/main/python/aaa/__init__.py` | Chaquopy 的 `src/main/python` 源集会打进 AAR/APK；解释器启动后该根在 `sys.path` |
| iOS | `plugins/capacitor-python/ios/Sources/PythonPlugin/python/aaa/__init__.py` | `Package.swift` 的 `.copy("python")` 把整个 `python/` 复制进 SPM 资源；`PythonEngineIOS.start()` 把资源根加入 `sys.path` |

包的最小结构：

```text
aaa/
└── __init__.py
```

```python
# aaa/__init__.py
VALUE = 42
```

验证：

```python
import sys
print(sys.path)
import aaa
print(aaa.VALUE, aaa.__file__)
```

关键注意事项：

- **两个平台是独立副本**：只放 Android 的目录时，iOS 会 `ModuleNotFoundError`；反之亦然。
  要两边都能 `import aaa`，两边各放一份。
- **不要只放 `android/app/src/main/python/`**：当前 App 模块没有 apply Chaquopy，这个目录不会
  自动进 APK；除非你自己给 App 配 Chaquopy source set，否则应放插件目录。
- **不要只放 `ios/App/App/python/`**：`ios/App/App` 是源码目录，不是 Python 运行时资源根。
- **iOS 可能优先用 `App.app/python`**：如果宿主用 BeeWare `install_python` 生成了
  `App.app/python`（里面有 `lib/`），`PythonEngineIOS.start()` 会优先用它；此时 `aaa` 要放到
  那个目录，或确保 SPM 资源根也在 `sys.path`。当前本仓库直接使用 SPM 资源。
- **要重新构建**：Android 重新 `./gradlew assembleDebug` 并安装 APK；iOS 重新 Xcode 构建
  （必要时先 `npx cap sync ios`）。如果 App 依赖的是已经打好的 AAR/远端 SPM 包，还需要重新构建/
  发布那个包，改源码目录不会自动更新已有产物。
- **这是纯 Python 包**：不需要改 `capython.native`/Java/Swift，也不需要注册 bridge；包名不要和
  已安装的第三方包重名。建议显式放 `__init__.py`（namespace package 也能用，但两端一致更稳）。
- **仅原生引擎适用**：Web/Pyodide 不包含这两个目录，`import aaa` 不成立。

### 原生 → Python：完整规则

#### 注册和调用的 session 关系

`native.register()` 的 handler 是**按会话**注册的；原生调用时必须给同一个 `sessionId`：

```python
# 这个 handler 属于执行这段代码的会话
native.register("py.add", lambda args: {"sum": args["a"] + args["b"]})
```

```java
// 同一个 sessionId 才找得到它
String json = PythonNative.call(sessionId, "py.add", "{\"a\":2,\"b\":3}", 30_000);
```

`sessionId` 的两种来源：

| 来源 | 怎么拿 | 适合 |
| --- | --- | --- |
| App 原生创建 | Android `PythonNative.createSession(context, name)`；iOS `try PythonNative.shared.createSession(name:)` | 原生自己驱动 Python |
| JS 创建 | `const s = await Python.createSession(); s.sessionId` | JS 驱动；把 id 通过自定义 Capacitor 插件方法/事件传给原生，原生才能 `PythonNative.call(id, ...)` |

注意：**Python → 原生的 handler（`registerHandler`）是全局 topic，不需要 sessionId**；
只有 **原生 → Python** 才需要 sessionId。

#### 返回值与错误

- 原生 → Python 的 `PythonNative.call` 返回的是**原始 JSON 字符串**，不会自动解析：
  - 成功：`{"ok":true,"result":...}`
  - Python handler 不存在：`{"ok":false,"type":"KeyError","message":"PY_NATIVE_NO_HANDLER: py.add"}`
  - Python handler 抛异常：`{"ok":false,"type":"ValueError","message":"...","traceback":"..."}`
- Android/iOS 的 `call` 不因为 Python handler 失败而抛异常；调用方必须检查 `ok`。
- Python handler 的返回值必须 JSON 可序列化；runtime 会用 `default=str` 兜底，
  但自定义对象会变成字符串，不要依赖这个行为。

```java
JSONObject result = new JSONObject(PythonNative.call(sid, "py.add", "{\"a\":1,\"b\":2}", 30_000));
if (!result.optBoolean("ok")) {
    Log.e("PyNative", result.optString("type") + ": " + result.optString("message"));
} else {
    Log.d("PyNative", "sum=" + result.getJSONObject("result").optInt("sum"));
}
```

```swift
let json = PythonNative.shared.call(session: sid, function: "py.add",
                                    argsJson: "{\"a\":1,\"b\":2}")
if let data = json.data(using: .utf8),
   let object = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
   object["ok"] as? Bool == true {
    print(object["result"] ?? [:])
} else {
    print("python handler failed: \(json)")
}
```

#### 事件（Python → 原生，不等待）

```python
native.emit("app.event", {"value": 1})
```

```java
// Android
PythonNative.addNativeListener((topic, payloadJson) -> Log.d("PyNative", topic + " " + payloadJson));
```

```swift
// iOS
let token = PythonNative.shared.addEventListener { topic, payload in
    print(topic, payload)
}
```

`emit` 是 fire-and-forget：没有返回值，监听者抛异常不会回传给 Python。
需要一个“有结果”的通知时，用 `native.call(topic, ...)`，不要用 `emit`。

### 错误、线程、超时、多会话

| 主题 | 规则 |
| --- | --- |
| **线程** | Android/iOS 的 `initialize`/`createSession`/`exec`/`call` 都是阻塞的；Android 不要在主线程，iOS 用后台队列。原生 handler 在 Python 调用线程上执行；Python handler 在 Python 执行/原生 call 线程上执行 |
| **UI** | Android handler 里用 `Handler(Looper.getMainLooper())`；iOS 用 `DispatchQueue.main.async` |
| **同一会话** | `exec` 与 `PythonNative.call` 由每会话锁串行；不要在原生 handler 里同步回调同一会话的 `PythonNative.call`（会等自己，Android 会死锁） |
| **不同会话** | 可以并发；A/B 的 `native.register` 同名 handler 互不覆盖 |
| **native.call 超时** | Python 的 `timeout` 会转成 `timeoutMs` 传给底层，但 Android/iOS 的 handler 目前**不会**被强制中断；handler 自己保证不长时间阻塞。内置 `http.request` 用 30s/60s 上限 |
| **exec 超时** | JS `Python.exec` 超时会 reject 并调用 `terminateSession`；`PythonNative.execBlocking` 的 timeout 只是调用方 Future 等待；两者都不会强杀 Python 线程（尤其 iOS） |
| **iOS C 回调** | 由插件 `PythonPlugin.load()` 的 `installCallbacks()` 安装（`PythonNative.initialize()` 也会安装）；纯 JS 首次 `native.call` 可直接用。只有绕过插件直接 `PythonEngineIOS.start()` 才需要自己安装 |
| **Web** | Pyodide 没有 `capython.native`/原生桥；`native.call` 不可用 |

### 常见坑（按症状查）

| 症状/报错 | 大概率原因 | 处理 |
| --- | --- | --- |
| iOS `unable to resolve module dependency: 'CapacitorPython'` | App target 没有直接链接 product | 按 5.1 在 Frameworks 里加 `CapacitorPython` |
| iOS `NO_HANDLER: native call handler not set` | 绕过插件直接启动 `PythonEngineIOS`，或插件 load 没执行 | 走正常插件启动；App 原生驱动调用 `PythonNative.initialize()` |
| Android `NetworkOnMainThreadException` / 卡 UI | 在主线程 `initialize/execBlocking/call` | 放到后台线程/协程 IO |
| Python `PY_NATIVE_CALL_FAILED: NO_HANDLER` | 原生 `registerHandler` 没注册，或 topic 拼错 | 检查 topic 完全一致；在 Python 调用前注册 |
| 原生 call 返回 `{ok:false,type:"KeyError",message:"PY_NATIVE_NO_HANDLER"}` | Python 没 `native.register`，或 sessionId 不对 | 在对应会话里注册；确认调用的是同一 sessionId |
| `SESSION_NOT_FOUND` | 用了已终止/不存在的会话 id | 重新 `createSession`；不要复用旧 id |
| `native.call` 返回字符串而不是对象 | 原生 handler 返回了非 JSON 字符串 | handler 返回 `JSONObject.toString()`/`JSONSerialization` 的 JSON |
| 改了 `native.py` 没生效 | 改的是 App 的副本/生成目录，或没重建 | 改插件源文件并重建；iOS 重新 `cap sync`/构建 |
| iOS 改了 Swift 没生效 | 文件没加入 App target | Xcode File Inspector 勾选 App target membership |
| 多会话同名 handler 串了 | 旧版本全局注册表 | 当前版本已按会话隔离；确认运行的是最新插件 |

### 落地检查清单

- [ ] 定好 `topic`、payload JSON、result JSON，以及失败时的错误类型；
- [ ] App 专属代码放在 App 模块；通用功能放在插件模块；
- [ ] Android 在 `MainActivity`/`Application` 注册 handler；iOS 在 `AppDelegate` 注册 handler；
      App 原生驱动（`createSession/exec`）再调用 `initialize()`；纯 JS 驱动只需 JS `Python.initialize()`；
- [ ] iOS App target 已直接链接 `CapacitorPython` product；
- [ ] Python 侧 `import capython.native as native` 能成功（`native.platform()` 有值）；
- [ ] Python → 原生：`native.call(topic, {...})` 能拿到结果；
- [ ] 原生 → Python：`native.register(name, fn)` 后在**同一会话** `PythonNative.call`；
- [ ] 事件：`native.emit` → `addNativeListener`/`addEventListener`；
- [ ] 跑一次 `Python.nativeDemo()` / `--es pyNative 1` 做回归；
- [ ] 确认没有改 `dist/`、`build/`、`assets/public/` 等生成目录。

### 自测方法 `nativeDemo`

插件暴露了一个 `nativeDemo()` 方法，内部完成“Python 调原生 → 原生调 Python”的闭环，
返回：

```json
{
  "ok": true,
  "result": {
    "ok": true,
    "pythonToNative": { "message": "hello-from-native" },
    "nativeToPython": { "sum": 5 },
    "multiSession": { "a": "A", "b": "B" }
  }
}
```

```js
const r = await window.Capacitor.Plugins.Python.nativeDemo();
```

> iOS 上 `nativeDemo()` 内部会调用 `PythonNative.shared.initialize()`，所以它也会启动解释器并验证
> C 回调；插件 load 本身已经安装了 C 回调，`nativeDemo` 不是纯 JS 使用桥的前置条件。

Android 对应的原生 App 示例仍可用：
`adb shell am start -n com.myapp.testionic/.MainActivity --es pyNative 1`，
logcat 里看 `PY_NATIVE_RESULT {"ok":true,...}`。

### 示例与验证

- Android：`--es pyNative 1`，logcat `PY_NATIVE_RESULT {"ok":true,...}`；
- iOS/Android 通用：JS 调 `Python.nativeDemo()`，CI 的 Linux 探针会打印
  `PLUGIN_PY_NATIVE` 并把 `pythonNative:true` 纳入 `CHECKS`；
- `multiSession` 验证 A/B 两个会话的同名 handler 不会串；
- 结果都包含两个方向：`pythonToNative` 和 `nativeToPython`。

### 通过原生桥给 iOS Python 提供网络

iOS 原生 CPython 没有 `lib-dynload`，`socket`/`ssl`/`ctypes` 不可用（见“已知限制”）。
插件在 `PythonPlugin.load()` 里预注册了一个 **`http.request` 原生 handler**：
Python 调它，原生用 iOS `URLSession` / Android `HttpURLConnection` 发请求，再把结果返回给 Python。
这不是新的 JS 插件 API，只是桥上的一个内置 handler。

> **iOS 初始化**：`PythonPlugin.load()` 已经安装 C 回调；JS `Python.initialize()` 启动解释器后，
> 纯 JS 的 `http.request` 直接可用。只有 App 完全不经过 JS、自己 `createSession/exec` 时，
> 才需要先调用 `PythonNative.initialize()` 启动解释器。

```python
import json
import capython.native as native

r = native.call(
    "http.request",
    {"url": "https://example.com", "method": "GET"},
    timeout=30,
)
print(r["status"], r["url"])
print(r["body"][:80])
```

返回值：

```json
{
  "status": 200,
  "url": "https://example.com",
  "headers": { "content-type": "text/html; charset=UTF-8" },
  "body": "<!doctype html>...",
  "bodyBase64": "..."
}
```

- Python 侧不需要 socket；请求/响应都走同进程原生桥；
- 只允许 `http`/`https`；响应上限 **2MB**；超时最长 **60s**；支持 `headers`、`body`/`bodyBase64`；
- 测试页：**Python 实验台 → “原生 HTTP（iOS 测试）”** 按钮会填入并运行上面的示例；
  iOS 的 C 回调和 `http.request` handler 都已在插件 load 时注册，纯 JS 路径可直接用；
- CI：Linux 探针跑同样的桥/handler；iOS 探针使用本地 `http://127.0.0.1:18080`
  （避免 CI 出网代理的 TLS 证书校验失败，NSURLError -1200），Android 用 `https://example.com`；
  断言 `PLUGIN_PY_HTTP` / `CHECKS.pythonHttp`。

### 限制（重要）

- **同进程**：Python 段错误/C 扩展崩溃会带走 App；本桥不做进程隔离（iOS 也无法 fork）。
- **GIL**：原生 → Python 会拿 GIL；Python 正在跑 CPU 密集代码时调用会延迟。
- **阻塞**：`PythonNative.initialize/exec/call` 都是阻塞的，Android 不要在主线程调用；
  iOS 用后台队列。`native.call` 的 timeout 目前是协议参数，原生 handler 应自己保证不长时间阻塞。
- **iOS 无 `lib-dynload`**：不要在 Python handler 里依赖 `socket`/`ctypes`/`ssl`；
  网络请走内置 `http.request`（URLSession），不要试图在 Python 里 `import socket`。
- **iOS C 回调**：由插件 `PythonPlugin.load()` 的 `installCallbacks()` 安装（`PythonNative.initialize()`
  也会安装）；纯 JS 路径不需要 App 额外初始化，只有绕过插件直接 `PythonEngineIOS.start()` 才需要自己安装。
- **多会话**：handler 按会话隔离；同一会话的 exec/native call 串行。不要在原生 handler 里
  同步回调同一会话的 `PythonNative.call`（会等待自己）。
- **handler 返回值**：建议返回 JSON 可序列化对象；原生 handler 必须返回 JSON 字符串。
- **会话生命周期**：Android `setKeepSessionsOnBridgeDestroy(true)` 可避免 Activity 销毁时清空；
  插件销毁仍由 `PythonPlugin.handleOnDestroy` 管理。
- **iOS 会话终止**：JS `Python.terminateSession` 会 reset 空闲会话的 Python globals/native handlers；
  正在执行的会话会在 `cp_run`/`cp_run_native` 返回后清理，但不会强杀正在执行的 Python 线程。

#### 仍未做的边界（2026-12-13 验证后）

1. **没有进程级隔离**：Python 段错误/原生崩溃仍会带走 App；本桥不做独立进程/AIDL。
2. **`native.call` 的 timeout 只是协议参数**：原生 handler 不会被强制中断；
   `PythonNative.execBlocking` 的 timeout 也只是 Future 等待，不会强杀 Python 线程。
3. **iOS 外部 HTTPS 依赖系统 TLS/代理**：真实设备/模拟器访问外网仍走 `URLSession` 的系统信任链；
   CI 为了避开代理证书问题，用本地 `http://127.0.0.1:18080` 验证桥本身。
4. **`http.request` 不是通用 HTTP 客户端**：非流式、响应上限 2MB、请求超时上限 60s；
   大文件/流式/WebSocket 需要自己在原生层实现专用 handler。
5. **Web/Pyodide 没有 `capython.native` 原生桥**：`native.call/register/emit` 只适用于
   Android/iOS 原生引擎。

设计背景和旧方案对比见 [`docs/python-linux-native-bridge-research.md`](../../docs/python-linux-native-bridge-research.md)。

## API 详解

### 3.1 `Python`（门面，单例）

#### `initialize(options?) → Promise<PythonRuntimeInfo>`

启动/解析运行时（幂等）。

| 参数 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `options.engine` | `'auto' \| 'native' \| 'pyodide'` | 否 | 默认 `auto`：Android/iOS 用原生、Web 用 Pyodide。`'pyodide'` 可在 iOS 上强制走 WASM |
| `options.runtimeUrl` | `string` | 否 | Web 专用：Pyodide 资源目录，默认 `python-runtime/` |
| `options.version` | `string` | 否 | Web 专用：Pyodide 版本目录，默认 `314.0.8`（= CPython 3.14） |
| `options.verify` | `boolean` | 否 | Web 专用：是否校验每个文件的 sha256，默认 `true` |

返回 `PythonRuntimeInfo`：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `engine` | `'native' \| 'pyodide'` | 实际使用的引擎 |
| `pythonVersion` | `string` | 解释器版本（原生 `3.11.17`/`3.11.18`，Web `3.14.2`） |
| `platform` | `string?` | 原生平台（`android` / `ios`）；Web 没有 |
| `pyodideVersion` | `string?` | 仅 Web：Pyodide 版本 |
| `runtimeUrl` | `string?` | 仅 Web：资源目录绝对 URL |
| `minimum` | `{ androidWebView: number; ios: string }?` | 仅 Web：最低 WebView 要求 |
| `files` | `{ name; bytes; sha256 }[]?` | 仅 Web：资源清单（可用于校验/展示） |

#### `getInfo() → Promise<PythonNativeInfo>`

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `platform` | `'android' \| 'ios' \| 'web'` | 平台 |
| `engine` | `'native' \| 'pyodide'` | 引擎 |
| `webViewVersion` | `string?` | Android：WebView 的 Chrome 主版本；iOS：系统版本 |
| `supported` | `boolean?` | 原生恒 `true`（不依赖 WebView）；Web 看浏览器版本 |
| `note` | `string?` | 说明（例如"原生 CPython，不依赖 WebView"） |

#### `createSession(options?) → Promise<PythonSessionHandle>`

| 参数 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `options.name` | `string` | 否 | 会话名（默认 `session-N`），只用于展示/日志 |
| `options.packages` | `string[]` | 否 | 创建后自动安装（Android：纯 Python wheel URL；Web：包名；iOS：会抛错） |
| `options.bootstrap` | `string` | 否 | `ready` 后先执行一次的初始化代码 |
| `options.pipIndexUrls` | `string[]` | 否 | Web 专用：PEP 503 simple index（自建源需 CORS） |
| `options.runtimeUrl` | `string` | 否 | Web 专用：本会话的运行时覆盖 |
| `options.outputBatchMs` | `number` | 否 | 输出批量间隔（默认 0 = 立即推送） |


**`options.packages` 的示例**（三个平台差异很大）：

```ts
// Web：包名（micropip 在线安装；纯 Python 或 Pyodide 已编译的轮子）
await Python.createSession({ packages: ['numpy', 'pandas', 'requests'] });

// Android：纯 Python wheel 的 URL（下载 → 解压到 files/python-packages → sys.path）
await Python.createSession({
  packages: ['https://cdn.jsdelivr.net/pyodide/v314.0.8/full/six-1.17.0-py2.py3-none-any.whl'],
});

// Android：本地 wheel 路径（先由 native-files 等放进 App 私有目录）
await Python.createSession({
  packages: ['/data/user/0/com.myapp.testionic/files/wheels/six-1.17.0-py2.py3-none-any.whl'],
});

// iOS：**不能**在创建时装包（会抛 IOS_EXTENSIONS_UNAVAILABLE，缺 zlib）。
// 纯 Python 包写进 plugins/capacitor-python/ios/requirements.txt，构建期嵌入；
// C 扩展包见「iOS C 扩展（numpy）」章节。
```

返回 **`PythonSessionHandle`**（见 3.2）。

#### 其它方法

| 方法 | 参数 | 返回 | 说明 |
| --- | --- | --- | --- |
| `listSessions()` | — | `Promise<PythonSessionInfo[]>` | 所有会话的信息（字段见 3.3） |
| `exec(sessionId, code, timeoutMs?)` | `string, string, number?` | `Promise<PythonExecResult>` | 执行并等待；超时会终止该会话**记录**并把调用方 reject（线程不会立刻停，见「多会话」里的警告） |
| `run(sessionId, code)` | `string, string` | `PythonRunResult` | 触发执行立即返回，输出走事件 |
| `writeStdin(sessionId, data)` | `string, string` | `Promise<void>` | 写一行到 stdin（自动补 `\n`） |
| `installPackages(sessionId, packages, options?)` | `string, string[], { indexUrls?: string[] }?` | `Promise<PythonInstallResult>` | 安装包（平台差异见 pip 章节） |
| `installWheels(sessionId, urls)` | `string, string[]` | `Promise<PythonInstallResult>` | 按 URL 安装 wheel |
| `restartSession(sessionId)` | `string` | `Promise<PythonSessionInfo>` | 终止并重建同名会话（返回新 id） |
| `terminateSession(sessionId)` | `string` | `Promise<void>` | 终止并释放 |
| `terminateAll()` | — | `Promise<void>` | 终止全部 |
| `addListener(event, cb)` | 见 3.4 | `{ remove(): void }` | 全局事件（不带会话过滤，建议用句柄） |
| `removeAllListeners()` | — | `void` | 清空全局监听 |

`PythonExecResult` 字段：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `executionId` | `string` | 本次执行 id |
| `result` | `string \| null` | 最后一个表达式求值的 `repr`（无返回值时 `null`） |
| `stdout` | `string` | 本次执行期间的 stdout 聚合 |
| `stderr` | `string` | 本次执行期间的 stderr 聚合 |



#### `installPackages` 和 `installWheels` 有什么区别？

| | `installPackages(sessionId, packages, options?)` | `installWheels(sessionId, urls)` |
| --- | --- | --- |
| 语义 | "装包"：参数可以是**包名**或 wheel 地址 | "装 wheel 文件"：只接受 wheel 的 URL / 本地路径 |
| Web | micropip 安装；支持包名、URL，支持 `options.indexUrls` 自定义源 | 把相对路径解析成绝对 URL 后安装；**不支持** `indexUrls` |
| Android | 参数按 **wheel 的 URL/路径** 处理；传包名报 `NATIVE_PIP_UNSUPPORTED` | 与 `installPackages` **完全等价**（内部同一实现） |
| iOS | 抛 `IOS_EXTENSIONS_UNAVAILABLE` | 同左 |
| 什么时候用 | 想在 Web 上按包名安装；或想用统一入口/自定义源 | 手里已经有 wheel 文件（离线包、自己编译的轮子） |

补充细节：

- **Android 两者等价**：原生没有 pip 进程，只能"下载 wheel → 解压 → `sys.path`"，
  所以 `installPackages(['six']) ` 和 `installWheels(['six']) ` 都会当成路径并失败；
  正确写法是传 URL：`installWheels(['https://.../six-1.17.0-py2.py3-none-any.whl'])`。
- **Web 的 `installWheels`** 会把 `python-wheels/xxx.whl` 解析成页面的绝对 URL（
  `https://localhost/python-wheels/xxx.whl`），所以离线包放在 `public/python-wheels/` 即可。
- 两个方法都只负责"装到当前会话的 `sys.path`"，不会重启会话；装完直接 `import`。
- 都支持重复安装（后装的同名文件会覆盖先装的）。

#### 安装示例（`installPackages` / `installWheels`）

```ts
const s = await Python.createSession();

// ---- Android：纯 Python wheel（URL 或本地路径）----
await s.installWheels(['https://example.com/wheels/six-1.17.0-py2.py3-none-any.whl']);
await s.installPackages(['https://example.com/wheels/requests-2.34.2-py3-none-any.whl']);
await s.installWheels(['/data/user/0/com.myapp.testionic/files/wheels/urllib3-2.8.0-py3-none-any.whl']);
// 装完直接 import（不需要重启会话）
await s.exec('import six; six.__version__');

// ---- Web：包名（micropip）----
await s.installPackages(['requests']);
await s.installPackages(['numpy', 'pandas']);
// Web：自定义源（PEP 503 simple index，需要 CORS）
await s.installPackages(['six'], { indexUrls: ['https://mirror.example/simple'] });
// Web：离线 wheel（放在 public/python-wheels/ 下）
await s.installWheels(['python-wheels/numpy-2.4.6-cp314-cp314-pyodide_2026_0_wasm32.whl']);

// ---- iOS：两者都会抛错 ----
try {
  await s.installWheels(['python-wheels/six-1.17.0-py2.py3-none-any.whl']);
} catch (error) {
  // IOS_EXTENSIONS_UNAVAILABLE: iOS 原生引擎暂不支持安装 wheel（需要 lib-dynload 的 zlib）
}
```

| 平台 | `installPackages([...])` 接受什么 | `installWheels([...])` 接受什么 |
| --- | --- | --- |
| Android | 纯 Python wheel 的 URL / 本地绝对路径（传包名会报 `NATIVE_PIP_UNSUPPORTED`） | 同左 |
| iOS | 不支持（抛 `IOS_EXTENSIONS_UNAVAILABLE`） | 不支持（同上） |
| Web | 包名（micropip）或 wheel URL | wheel 的 URL/相对路径 |

### 3.2 `PythonSessionHandle`（`createSession` 的返回值）

**这就是"一个会话"的对象**：流式输出、写 stdin、执行、状态都在它身上。

| 成员 | 类型 | 说明 |
| --- | --- | --- |
| `sessionId` | `string`（只读） | 会话 id（与事件里的 `sessionId` 一致） |
| `name` | `string`（只读） | 创建时传的名字 |
| `createdAt` | `number`（只读） | 创建时间戳（ms） |
| `state` | `PythonSessionState`（只读） | 当前状态：`loading/idle/running/installing/terminated/error` |
| `stdinMode` | `'blocking' \| 'queued'`（只读） | 原生 `blocking`（真阻塞）；Web `queued` |
| `pythonVersion` | `string?`（只读） | 版本（ready 后才有） |
| `onStdout(cb)` | `(text: string) => void` → `{remove}` | **实时** stdout |
| `onStderr(cb)` | `(text: string) => void` → `{remove}` | **实时** stderr |
| `onOutput(cb)` | `(event: PythonOutputEvent) => void` → `{remove}` | 合并流（事件里带 `stream: 'stdout'\|'stderr'`） |
| `onState(cb)` | `(event: PythonStateEvent) => void` → `{remove}` | 状态变化 |
| `writeStdin(data)` | `string` → `Promise<void>` | 写一行到 stdin（原生上会唤醒阻塞的 `input()`） |
| `exec(code, timeoutMs?)` | `string, number?` → `Promise<PythonExecResult>` | 执行并等待 |
| `run(code)` | `string` → `PythonRunResult` | 立即返回，输出走 `onStdout/onStderr` |
| `installPackages(packages, options?)` | 同门面 | `Promise<PythonInstallResult>` |
| `installWheels(urls)` | 同门面 | `Promise<PythonInstallResult>` |
| `terminate()` | → `Promise<void>` | 终止（状态置 `terminated`，监听自动清理） |
| `restart()` | → `Promise<PythonSessionHandle>` | 重建并返回**新句柄**（旧句柄失效） |
| `dispose()` | → `void` | 只取消本地监听，不终止 Python 会话 |

### 3.3 `PythonSessionInfo`（`listSessions()` 的元素）

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `sessionId` | `string` | 会话 id |
| `name` | `string` | 名字 |
| `state` | `PythonSessionState` | 状态 |
| `stdinMode` | `'blocking' \| 'queued'` | stdin 模式 |
| `createdAt` | `number` | 创建时间戳（ms） |
| `pythonVersion` | `string?` | 解释器版本 |

### 3.4 事件

| 事件 | payload 字段 |
| --- | --- |
| `sessionOutput` | `sessionId: string`、`stream: 'stdout' \| 'stderr'`、`data: string` |
| `sessionState` | `sessionId: string`、`state: PythonSessionState`、`message?: string` |
| `sessionDone` | `sessionId: string`、`executionId: string`、`result: string \| null` |
| `sessionError` | `sessionId: string`、`executionId: string \| null`、`type: string`（Python 异常类名）、`message: string`、`traceback?: string \| null` |

### 3.5 其它类型

| 类型 | 字段 |
| --- | --- |
| `PythonInstallResult` | `installed: string[]`（本次请求的包/wheel 列表） |
| `PythonRunResult` | `executionId: string` |
| `PythonNativeInfo` | 见 3.1 `getInfo()` |
| `PythonSessionState` | `'loading' \| 'idle' \| 'running' \| 'installing' \| 'terminated' \| 'error'` |

---

## stdin 的两种模式

| 模式 | 平台 | `input()` 行为 |
| --- | --- | --- |
| `blocking` | **Android / iOS** | 真正阻塞，`writeStdin()` 立刻让 `input()` 返回（实测：提示符实时出现，900ms 后输入，脚本继续） |
| `queued` | Web | 从预输入队列按顺序取；队列空时 `EOFError` |

```ts
const s = await Python.createSession();
s.onStdout((text) => append(text));       // 会先看到 "Name? "
s.run('name = input("Name? ")');
await s.writeStdin('Alice');              // 之后继续执行
```

> 原生端的 `input()` 最多等 **30s**（`PythonBridge.readLine` / `PythonEngineIOS.readLine`），超时按 EOF 处理（抛 `EOFError`）。
>
> Web 上要"边跑边打字"需要本地 HTTP 服务 + Worker 同步 XHR（路线图，未实现）。

---

## 多会话、并发与状态

```ts
const a = await Python.createSession({ name: 'a' });
const b = await Python.createSession({ name: 'b' });

await a.exec('secret = 42');
await b.exec('secret');                    // NameError：两个会话的 globals 完全隔离

// 并发（I/O 型）：sleep 期间释放 GIL，两个会话交替执行
const t0 = Date.now();
await Promise.all([a.exec('import time; time.sleep(1)'), b.exec('import time; time.sleep(1)')]);
console.log(Date.now() - t0);              // 实测 ~1010ms，而不是 2000ms

// 死循环：timeout 只能让"调用方"不再等待，并把该会话标记为 terminated
try {
  await a.exec('while True: pass', 3000);
} catch (error) {
  console.log(error.message);              // EXEC_TIMEOUT...
}
// ⚠️ 注意：那个 Python 线程还在跑、并且一直占着 GIL ——
//     此时**其它会话的 Python 调用也会被饿死**（b.exec 会一直等），只能重启 App 恢复。
//     所以：不要执行不受信任的无限循环；timeout 只是保护调用方，不是"硬 kill"。
```

状态流转：`loading → idle → running → idle`；安装包时 `installing`；终止后 `terminated`。
崩溃（异常）不会让会话变 `error`——异常通过 `exec` 的 reject 返回，会话仍是 `idle`。

---

## pip 包：三个平台的完整示例

### Android

**（A）普通包 + C 扩展包：构建期用 Chaquopy 的 pip 打进 APK**

```groovy
// plugins/capacitor-python/android/build.gradle
chaquopy {
    defaultConfig {
        version = '3.11'
        // 构建机需要有同版本 Python（3.11）；Windows 示例：'C:\\python311\\python.exe'
        buildPython '/usr/bin/python3.11'
        pip {
            install 'requests'          // 纯 Python（依赖 urllib3/certifi/idna 自动带上）
            install 'numpy==2.2.6'      // C 扩展：Chaquopy 从 chaquo.com/pypi 拿 Android wheel
            // install '-r', 'requirements.txt'
        }
    }
}
```

```ts
const s = await Python.createSession({ name: 'deps' });
await s.exec('import requests, numpy; (requests.__version__, numpy.__version__)');
```

> 实测：`pip { install 'requests' }` → 清空 App 数据后仍能 `import requests`（2.34.2）。
> numpy 需要构建机联网 + 同版本 Python；Chaquopy 的 index 里有 `numpy 1.26.2`（cp311，android_24）。

**（B）运行时安装纯 Python wheel（不需要重新打包）**

```ts
const s = await Python.createSession();
await s.installWheels(['https://example.com/wheels/six-1.17.0-py2.py3-none-any.whl']);
// 或者 Python.installPackages(s.sessionId, [url])
await s.exec('import six; six.__version__');   // 实测 '1.17.0'
```

> 只能装**纯 Python** wheel（解压到 `files/python-packages` + `sys.path`）。
> 传包名（如 `installPackages(['numpy'])`）会明确报 `NATIVE_PIP_UNSUPPORTED`。

### iOS

**（A）普通包：构建期嵌入（`ios/requirements.txt`）**

```bash
# plugins/capacitor-python/ios/requirements.txt
typing_extensions==4.12.2
```

```bash
node plugins/capacitor-python/scripts/fetch-python-ios-runtime.mjs
# 它会：下载 xcframework → 裁剪 stdlib → python3 -m pip install --target <stdlib>/site-packages
#       --only-binary=:all: -r requirements.txt → 扫描并拒绝任何 .so/.dylib
```

装好后随 SPM 资源进 App，直接 `import`。iOS autotest 会断言 `typing_extensions` 能导入；
`six` 这类 import 时依赖 `_struct` 的包在 iOS 上不可用（没有 lib-dynload）。

**（B）C 扩展包（numpy 等）：需要宿主 App 的 Run Script**

先回答几个最容易迷路的问题：

| 疑问 | 答案 |
| --- | --- |
| `plugins/capacitor-python/ios/Python.xcframework` 在哪？为什么看不到？ | **仓库里没有，要先生成**：跑 `node plugins/capacitor-python/scripts/fetch-python-ios-runtime.mjs` 之后才会出现在 `plugins/capacitor-python/ios/Python.xcframework/`（已被 `.gitignore` 忽略）。里面的 `build/utils.sh` 是 BeeWare 官方脚本，随 xcframework 一起下载，不是本仓库的文件。 |
| `app_packages/` 要自己新建吗？ | **要**。它是你放"要打进 App 的 C 扩展包"的目录，建议建在 `ios/App/app_packages/`（和 `App.xcodeproj` 同级）。空目录也可以，脚本会跳过。 |
| App target 在哪看？ | 用 Xcode 打开 **`ios/App/App.xcodeproj`**（本项目用 SPM，没有 `.xcworkspace`）→ 左侧 `TARGETS` → `App`。 |
| Build Settings 在哪设？ | 同一个 Xcode 窗口：选中 `App` target → `Build Settings` → 搜 `ENABLE_USER_SCRIPT_SANDBOXING` 改 `NO`；`IPHONEOS_DEPLOYMENT_TARGET` 改 `15.0`。 |
| `PYTHONPATH` 在哪设？ | **不用自己设**。插件启动时会把 `App.app/python/lib/python3.X`、`site-packages`、`App.app/app_packages` 拼成 `PYTHONPATH` 传给 CPython（`PythonEngineIOS.swift`）。检测到 `App.app/python` 时优先用它，否则退回 SPM 资源里的纯 Python stdlib。 |

**第一步：用 Briefcase 交叉编译出 numpy 的 iOS arm64 轮子**

PyPI 上没有 iOS 轮子（`pip install numpy` 只会得到 macOS 版本）。用 BeeWare 官方工具：

```bash
# 0) 需要 macOS + Xcode；Python 3.11（要和插件里的 CPython 版本一致）
python3 -m pip install briefcase

# 1) 建一个临时 Briefcase 工程
briefcase new -Q "app_name=wheelbuilder" -Q "formal_name=WheelBuilder" \
  -Q "bundle=com.example" -Q "project_name=wheelbuilder" \
  -Q "author=you" -Q "author_email=you@example.com" \
  -Q "url=https://example.com" -Q "license=MIT" \
  -Q "gui_framework=None" -Q "test_framework=None" \
  -Q "build_system=setuptools" -Q "sources=src" -Q "python_version=3.11"
cd wheelbuilder

# 2) 在 pyproject.toml 的 [tool.briefcase] 下加依赖
#    requires = ["numpy==2.2.6"]

# 3) 生成 iOS 工程并构建（这一步会交叉编译 numpy 及其 C 扩展）
briefcase create iOS
briefcase build iOS

# 4) 产物：numpy 的纯 Python 部分 + .so
ls build/wheelbuilder/ios/xcode/app_packages
```

把 `build/<app>/ios/xcode/app_packages/` **整个目录**复制到 `ios/App/app_packages/`。

> 关键：Briefcase 用的 Python 版本必须和插件一致（当前是 **3.11**），否则 `.so` 的 ABI 对不上
> （`cp311-cp311-iphoneos`）。
> 替代方案：mobile-forge / conda-forge 的 iOS 配方；或自己用 Xcode clang 交叉编译
> （`CC="xcrun -sdk iphoneos clang -arch arm64"` + `_PYTHON_HOST_PLATFORM=iphoneos`）。

**第二步：加 Run Script（只做一次，之后一直有效）**

Xcode → `App` target → `Build Phases` → `+` → `New Run Script Phase`，
拖到 **`Copy Bundle Resources` 之后、`Embed Frameworks` 之前**，脚本填：

```sh
set -e
# 注意：SRCROOT = ios/App，插件在仓库根的 plugins/ 下 → 往上两级
PLUGIN_DIR="$SRCROOT/../../plugins/capacitor-python"
XCFRAMEWORK="$PLUGIN_DIR/ios/Python.xcframework"
if [ ! -d "$XCFRAMEWORK" ]; then
  echo "error: 先运行 node plugins/capacitor-python/scripts/fetch-python-ios-runtime.mjs" >&2
  exit 1
fi
source "$XCFRAMEWORK/build/utils.sh"
# 参数：xcframework、app 目录（可空）、app_packages 目录（放 C 扩展）
install_python "$XCFRAMEWORK" "$SRCROOT/app" "$SRCROOT/app_packages"
```

它会把 `app_packages` 里的每个 `.so` 转成 `Frameworks/<模块名>.framework`，并用
`$EXPANDED_CODE_SIGN_IDENTITY` 签名（就是给 App 签名的那个身份），同时把 stdlib 拷到 `App.app/python`。

**第三步：Build Settings**

- `ENABLE_USER_SCRIPT_SANDBOXING = NO`（否则脚本不能写 App bundle；CPython 官方也要求）；
- `IPHONEOS_DEPLOYMENT_TARGET = 15.0`。

**第四步：验证**

```ts
const s = await Python.createSession();
await s.exec('import numpy; (numpy.__version__, int(numpy.arange(3).sum()))');
```

> 结论：**签名不是门槛**（普通开发者账号即可；模拟器未签名构建可跳过），**拿 iOS 轮子才是**。
> App Store 允许内嵌解释器和第三方库，但不要用它下发"改变 App 功能"的代码（2.5.2）。

### Web

```ts
const s = await Python.createSession({ pipIndexUrls: ['https://pypi.org/simple'] });

// 普通包（micropip 在线安装）
await s.installPackages(['requests']);
// C 扩展包：用 Pyodide 已编译的轮子（numpy/pandas/scipy/scikit-learn/lxml/pillow/cryptography…）
await s.installPackages(['numpy']);

// 离线：把 wheel 放进 public/python-wheels/，按 URL 安装
await s.installWheels(['python-wheels/numpy-2.4.6-cp314-cp314-pyodide_2026_0_wasm32.whl']);
```

自定义源（PEP 503 simple index，需要 CORS）：

```ts
const s = await Python.createSession({ pipIndexUrls: ['https://mirror.example/simple'] });
await s.installPackages(['six'], { indexUrls: ['https://mirror.example/simple', 'https://pypi.org/simple'] });
```

---

## 代码编辑器（框架无关）

```ts
import {
  initEditor, destroyEditor, getEditorValue, setEditorValue,
  insertEditorText, focusEditor, setEditorReadOnly, setEditorTheme,
  onEditorChange, undoEditor, redoEditor, destroyAllEditors, listEditors,
} from 'capacitor-python/editor';

const handle = initEditor('#editor', {
  value: 'print("hi")',
  theme: 'dark',          // 'light' | 'dark'
  lineNumbers: true,
  tabSize: 4,
  height: '320px',
  placeholder: '输入 Python 代码…',
  onRun: (code) => run(code),   // Ctrl/Cmd+Enter
  onChange: (code) => {},
});

handle.setValue('x = 1');
handle.insert('# 光标处插入');
handle.focus();
handle.setReadOnly(true);
handle.setTheme('light');
handle.destroy();
```

| `initEditor` 选项 | 类型 | 默认 | 说明 |
| --- | --- | --- | --- |
| `value` | `string` | `''` | 初始代码 |
| `theme` | `'light' \| 'dark'` | `'light'` | 主题 |
| `lineNumbers` | `boolean` | `true` | 行号 |
| `tabSize` | `number` | `4` | Tab 宽度 |
| `height` | `string` | `'320px'` | 编辑器高度（CSS） |
| `placeholder` | `string` | — | 占位文案 |
| `readOnly` | `boolean` | `false` | 只读 |
| `onRun` | `(code) => void` | — | `Mod-Enter` 回调 |
| `onChange` | `(code) => void` | — | 内容变化 |

返回的 `EditorHandle`：`selector`、`getValue()`、`setValue()`、`insert()`、`focus()`、
`setReadOnly()`、`setTheme()`、`destroy()`。

**真机实验台**：测试页的 "Python 实验台" 卡片就是完整示例（编辑器 + 运行/停止/重启 + stdin 输入框 +
流式输出）。实测 Android 真机：运行后实时出现 `你叫什么？ ` → 输入 `Bob` → 输出
`0 hello, Bob …` → `[结果] 3`。

## 使用例

```vue
<section class="card">
  <h2>Python 实验台（原生 CPython 3.11）</h2>
  <div id="python-editor" class="python-editor"></div>
  <div id="python-editor-autotest" style="display: none"></div>
  <div class="actions">
    <button @click="pyRun">运行（Ctrl/Cmd+Enter）</button>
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

<script>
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

mounted() {
  // 调试/自动化入口：CDP 里可以直接驱动 Python 运行时与编辑器
  window.__py = { Python, PythonNative, initEditor, getEditorValue, destroyEditor };
  // 调试/自动化入口：CDP 里直接操作 Linux VM（boot / exec / write / stop）
  window.__linux = { Linux };

  // Python 实验台：编辑器先建好（会话懒创建，避免每次进页面都启动解释器）
  try {
    this.pyEnsureEditor();
  } catch (error) {
    this.pyOutput = `[编辑器初始化失败] ${String((error && error.message) || error)}\n`;
  }
}
</script>
```

---

## 维护与升级 Python 版本

### 插件结构（改哪里）

| 文件 | 作用 |
| --- | --- |
| `src/index.ts` | 门面：按平台分流到原生/Pyodide；会话句柄 |
| `src/engine/runtime.ts` | Web 引擎（Pyodide）：Worker、会话、stdin 队列 |
| `src/definitions.ts` | 全部公开类型（API 参数/返回值） |
| `android/.../PythonEngine.java` / `PythonSession.java` / `PythonBridge.java` | Android 原生引擎（Chaquopy） |
| `android/src/main/python/capython/runtime.py` | Android 侧运行时（stdout/stderr 代理、阻塞 stdin、exec） |
| `ios/Sources/PythonPlugin/PythonEngineIOS.swift` | iOS 原生引擎（Py_* C API） |
| `ios/Sources/PythonShim/PythonShim.c` | C 包装层 + `capython_bridge` 模块 |
| `ios/Sources/PythonPlugin/python/capython/runtime.py` | iOS 侧运行时（与 Android 逻辑一致，桥不同） |
| `scripts/fetch-python-ios-runtime.mjs` | 下载/裁剪 iOS 运行时 + 装 `ios/requirements.txt` |
| `scripts/fetch-python-runtime.mjs` | 下载 Pyodide（Web） |

### 升级 Android 的 Python

1. `android/build.gradle`：`chaquopy { defaultConfig { version = '3.12' } }`
   （3.12+ 只支持 64 位 ABI，若还要 32 位设备就留在 3.11）；
2. 有构建期 pip 的，把 `buildPython` 换成对应小版本；
3. `gradlew :app:assembleDebug` + 真机跑测试页 autotest。

### 升级 iOS 的 Python

1. 在 `scripts/fetch-python-ios-runtime.mjs` 的 `RELEASES` 表里加新条目
   （`url` / `sha256` / `series` / `python`），改成默认版本；
2. `ios/requirements.txt` 里的包版本可能也要跟着换；
3. 重跑脚本（会重新生成 `python/lib/python3.X` 与 `PythonRuntime.json`）；
4. Swift **不用改**：`PythonEngineIOS` 从 `PythonRuntime.json` 读 `series` 来拼 stdlib 路径；
5. 本机跑一次 iOS autotest（会真实执行 `print`/`1+1`/`import typing_extensions`）。

### 升级 Web 的 Pyodide

```bash
node plugins/capacitor-python/scripts/fetch-python-runtime.mjs --version 315.0.0
# 然后改 src/engine/runtime.ts 的 DEFAULT_PYODIDE_VERSION，或调用 initialize({ version })
```

### 升级 / 改动后的检查清单

```bash
cd plugins/capacitor-python && npm run build
npm run audit:plugins           # 方法数 TS/Java/Swift 一致性
npm run verify:ios              # Swift 导出 vs TS 声明
# Android：gradlew :app:assembleDebug + 真机 autotest
# iOS：push 让 CI 跑（模拟器 autotest 会真实执行 Python）
```

### 回滚

- Android：把 `version` 改回去重新构建；
- iOS：`RELEASES` 表里旧条目还在，改回去重跑脚本（stdlib 会重新生成）；
- Web：旧版本目录可以并存（`public/python-runtime/<old>/`），`initialize({version})` 指定即可。

### 已知的版本坑

- Chaquopy 3.12+ 无 32 位 ABI；
- iOS 的 Python-Apple-support 分支是 `3.11-b13`/`3.13-b18`/`3.14-b14` 这种 tag，**不是** PyPI 版本号；
- Pyodide 的版本号规则是 `314.x` = CPython 3.14，改版本时注意对应关系。

---

## 错误码速查

| 码 | 何时出现 |
|---|---|
| `SESSION_NOT_FOUND` | `exec` / `run` 传入不存在的 `sessionId`（**两端一致**，2026-12-05 对齐） |
| `SESSION_TERMINATED` | 会话已销毁，或执行期间被 `terminateSession` 打断 |
| `PYTHON_INIT_FAILED` | `initialize()` 启动解释器失败（Android/iOS 同名，2026-12-05 对齐） |
| `PYTHON_EXEC_FAILED` | **引擎层**执行异常（不是 Python 业务异常） |
| `PYTHON_RESULT_PARSE_FAILED` | 引擎返回的结果不是合法 JSON（内部错误） |
| `WHEEL_*` / `DOWNLOAD_*` | `installWheels` 的下载/解压失败（条目数/体积上限、zip-slip 等） |

> **业务异常**（`raise ValueError(...)`、语法错误）的 `code` 是 **Python 异常类型名**
> （`ValueError` / `SyntaxError` …），不是 `PYTHON_EXEC_FAILED`；两端行为一致。
> 这些码也由 `npm run audit:errors` 自动检查两端是否漂移。

---

### 验证状态

> **验证状态（2026-12-13）**：Android 在**真机**（Redmi K30S / Android 10 / API 29）与
> **模拟器**（Pixel 6 / Android 16 / API 36）上通过 Python native/HTTP/多会话 IO 回归；
> iOS CI 现在会实际执行 Python ↔ 原生和 `http.request` 探针（`CHECKS.pythonNative/pythonHttp`），
> 同时保留其他插件回归。完整结果见文末实测记录。


## 已知限制

> Python ↔ 原生桥/HTTP 的完整“仍未做的边界”（timeout、iOS TLS、2MB/60s、Web 无桥）
> 见上文「仍未做的边界（2026-12-13 验证后）」；下面是引擎/平台本身的限制。

### Android（原生引擎）

1. **没有进程级隔离**：段错误 / `os._exit()` 会带走 App；普通异常/死循环不影响其它会话；
2. **中断是协作式的**：JS `Python.exec(..., timeoutMs)` 超时会 reject 并调用 `terminateSession`；
   Python 线程不会立刻停，要等它返回/下一条 bytecode。`PythonNative.execBlocking` 的 timeout
   只是调用方 Future 等待，不会强杀；
3. **C 扩展只能构建期装**（`pip { install }`），运行时只能纯 Python wheel；
4. **APK +19MB（三个 ABI）**：正式发布用 ABI split / App Bundle；
5. **`sys.stdout` 代理按线程转发**：用户代码自己开线程 `print()` 时没有会话关联，输出会被丢弃。

### iOS（原生引擎）

6. **没有 `lib-dynload`**：`zlib`/`ssl`/`sqlite3`/`_ctypes` 等 C 扩展缺失（需宿主 Run Script，见上）；
7. **运行时装 wheel 不可用**：`installPackages`/`installWheels` 抛 `IOS_EXTENSIONS_UNAVAILABLE`（缺 zlib）；
8. **中断**：同 Android，只能丢弃会话；
9. **体积**：stdlib ~14MB + 静态 libPython ~6MB。

### Web（Pyodide 引擎）

10. **浏览器版本**：Chrome ≥ 90 / iOS Safari ≥ 16.4；
11. **stdin 队列模式**；没有真线程/`subprocess`/`signal`；`ssl` 是桩；
12. **首次加载慢**：9.2MB wasm 编译，5~10s。

### Python ↔ 原生桥 / iOS 原生 HTTP

- **同进程 + GIL**：与上面的进程级限制相同；Python handler 里不要跑无限循环。
- **handler 会话隔离**：`native.register()` 按会话隔离；同一会话的 exec 与原生 call 串行。
  不要在原生 handler 里同步回调同一会话的 `PythonNative.call`（会等自己）。
- **`http.request` 是便利请求，不是通用 HTTP 客户端**：非流式、响应上限 2MB、超时上限 60s；
  需要大文件/流式/WebSocket 时请在 App 原生层实现专用 handler。
- **iOS 网络仍不要用 Python `socket`/`ssl`**：`http.request` 走 `URLSession`；Android 的同类 handler 走
  `HttpURLConnection`。两者都要求 URL 是 `http`/`https`。
- **测试页/CI**：测试页按钮使用 `https://example.com`；CI 的 iOS 探针使用本地 `http://127.0.0.1:18080`
  绕开 CI 代理的 TLS 证书问题（`NSAllowsLocalNetworking` 已在测试 App 的 Info.plist 中开启）。

---

## 与其他插件一起使用

- **capacitor-background-keepalive**：长任务在后台会被系统挂起（原生引擎也受 App 生命周期影响）；
  需要继续跑只能靠前台服务 —— 不要依赖后台跑 Python。
- **capacitor-native-files**：可以用它把用户的 `.py` 读进来再 `exec`；也可以把 wheel 放到用户目录再
  `installWheels`（需要 URL，可配合本地 HTTP 服务）。
- **capacitor-secure-storage**：不要把 API key 写死在 Python 代码里；用 secure-storage 取出后通过
  `bootstrap` 注入（如 `os.environ`）。
- **capacitor-live-update**：OTA 只换 Web 资源，**不会**换原生 Python 运行时；新 Web 包要兼容旧运行时。
- **capacitor-permissions**：pip 联网需要 INTERNET（Capacitor 默认已有）；无额外权限。

---

## iOS 原生引擎（实现细节）

Chaquopy 没有 iOS 版本，iOS 用 BeeWare [Python-Apple-support](https://github.com/beeware/Python-Apple-support)：

1. `scripts/fetch-python-ios-runtime.mjs` 下载 `Python-3.11-iOS-support.b13.tar.gz`（30.7MB，校验 sha256），
   解出 xcframework，裁剪 stdlib（46MB → ~14MB），**合并所有 slice 的 Headers**
   （`pyconfig-<arch>.h` 分散在不同 slice）；
2. `Package.swift`：`binaryTarget(name: "Python", path: "ios/Python.xcframework")` +
   `.copy("python")`（stdlib 作为 SPM 资源）+ C target `PythonShim`；
3. C shim 把 `Py_Initialize`/`PyRun_String` 包成稳定 API，并注册 `capython_bridge` 模块
   （`emit`/`readline`/`call`/`post`）；`cp_run_native` 供原生 → Python 调用；**不用 ctypes**（它也是 C 扩展）；
4. `readline`/`call`/`post` 在 C 回调里释放 GIL（否则阻塞 stdin 会卡住原生 handler / 其它会话）；
5. 输出经 delegate → `DispatchQueue.main.async` → `notifyListeners`；
6. `capython/native.py` 的 handler 按会话隔离；`PythonNative` facade 的 `registerHandler/call/emit`
   与 `PythonPlugin.nativeDemo` 共用同一套 C 桥；每个会话一把递归锁，避免 exec 与原生 call 并发改 globals；
7. `PythonPlugin.load()` 调用 `installCallbacks()` 并预注册 `http.request`：Python 线程里阻塞调用
   `URLSession`（GIL 已释放），返回 `{status,url,headers,body/bodyBase64}`；只允许 http/https、响应上限 2MB；
8. `PythonEngineIOS.terminate` 用 `cp_reset_session` 清理会话；空闲时立即清理，运行中的会话在
   `cp_run`/`cp_run_native` 返回后清理，避免反复创建/终止累积 globals/handlers。

---

## 实测记录（2026-11-27）

| 环境 | 结果 |
| --- | --- |
| **Android 10 真机（WebView 87）** | ✅ 原生 CPython 3.11.17：`exec('1+2')=3`、实时输出、`ValueError` 正常、异常后会话可继续、多会话隔离、**阻塞 stdin**、构建期 `requests 2.34.2`、运行时 `six 1.17.0`、编辑器实验台全流程；autotest `ok:true` |
| Android 16 模拟器 | ✅ 同一引擎（x86_64 ABI） |
| **iOS 模拟器（本机 macOS）** | ✅ 原生 CPython 3.11.18：`initialize/createSession/exec`、stdout 事件、编辑器、`import typing_extensions`（构建期嵌入）；autotest `ok:true` |
| 多会话并发 | ✅ 两个 `sleep(1)` 并发总耗时 ~1010ms |

## 实测记录（2026-12-13，Python ↔ 原生 / iOS 网络）

| 环境 | 结果 |
| --- | --- |
| **Android 10 真机（32e93a6d）** | ✅ `Python.nativeDemo()` 返回 `pythonToNative`、`nativeToPython`、`multiSession:{a:"A",b:"B"}`；Python `native.call("http.request", ...)` 请求 `https://example.com` 返回 `status:200`；多会话 stdin/stdout `a` 阻塞读入 `alpha`、`b` 独立输出；普通 APK 内置 Linux runtime + Python 桥 |
| **Android 16 模拟器（Pixel_6, x86_64）** | ✅ 同一套 nativeDemo、HTTP 200、多会话 stdin/stdout 回归；`Python.initialize/createSession/exec` 正常 |
| **iOS CI（模拟器）** | ✅ [run 49062243354](https://github.com/Cinichengbuweikong/tmp_testionic/actions/runs/49062243354) 全绿；`CHECKS` 含 `pythonNative:true`、`pythonHttp:true`；HTTP 探针在 nativeDemo **之前**执行（验证 plugin load 安装 C 回调），本地 `http://127.0.0.1:18080` 返回 200；`nativeDemo` 的 `multiSession` A/B 正确 |
| 多会话 handler 隔离 | ✅ A/B 两个会话注册同名 `who`，原生分别调用得到 `A`/`B`；`capython.native` 当前会话已改为线程本地 |
| iOS session 终止 | ✅ `Python.terminateSession` 清理空闲会话的 Python globals/native handlers；运行中的会话在 cp_run 返回后清理 |

---

## 路线图

- [x] Python ↔ App 原生双向桥（Android/iOS，含多会话 handler 隔离）
- [x] iOS Python 原生 HTTP（`http.request`/`URLSession`，测试页 + CI）
- [ ] Android 进程级隔离（`:python` 服务 + AIDL）
- [ ] iOS 的 `lib-dynload` 自动转换（插件提供 Run Script 片段 + 一个自写的 C 扩展 CI 验证）
- [ ] Web 的真阻塞 stdin（本地 HTTP 服务 + Worker 同步 XHR）
- [ ] 会话快照/恢复（MEMFS/IDBFS）
- [ ] 编辑器补全升级（基于包 API 的提示）

---

## 参考

- Python 官方：<https://docs.python.org/3/using/android.html>、<https://docs.python.org/3/using/ios.html>
- Chaquopy：<https://chaquo.com/chaquopy/doc/current/android.html>
- Python-Apple-support：<https://github.com/beeware/Python-Apple-support/releases>
- Pyodide：<https://pyodide.org/en/stable/usage/webworker.html>
- CodeMirror：<https://codemirror.net/docs/guide/>

## iOS 行为补充（2026-12）

- `cp_init` 结束后 `PyEval_SaveThread`，`cp_run` 用 `PyGILState_Ensure/Release`；
  两个会话并行 `exec` 实测都返回完整结果；
- native `exec` 在返回后等 80ms 排空 `sessionOutput`，修复 `print()` 尾部输出丢失；
- `ios/requirements.txt` 当前是纯 Python 的 `typing_extensions`；`six` 因 import 时依赖
  `_struct`，在无 lib-dynload 的 iOS 上不可用。
