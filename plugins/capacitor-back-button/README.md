# capacitor-back-button

Capacitor 返回键插件：**接管 Android 硬件返回键，以及 iOS 的左边缘侧滑手势**，把它们变成
同一个 JS `backButton` 事件，让前端（Vue Router / React Router 等）决定"回上一级路由"还是
"退出 / 最小化"。作用等价于 Flutter 的 `PopScope`。

> 默认**不拦截**（保持系统行为：返回键直接退出 App）。调用 `enable()` 后才接管。

## 为什么需要它

Capacitor 的 WebView 在 Android 上默认不处理返回键：按返回键会**直接退出 App**，
而不是像浏览器那样回退前端路由。对于多级页面的 App（商城、设置页、详情页），
这会直接导致"按返回，应用没了"。

iOS 没有硬件返回键，但用户会习惯性地从屏幕左边缘右滑返回。WKWebView 自带的
`allowsBackForwardNavigationGestures` 只对整页历史有效，Vue Router 这类 SPA 的
`pushState` 路由不会触发；本插件用一个 native 边缘手势 + JS 兜底，把侧滑统一变成
`backButton` 事件，**不替 JS 自动导航**。

## 安装

```bash
npm install ./plugins/capacitor-back-button
npx cap sync
```

Android 侧无需任何额外配置（插件只用到 AndroidX 的 `OnBackPressedCallback`）。

## 用法（Vue Router）

```ts
import { BackButton } from 'capacitor-back-button';

// App 启动时开启拦截
await BackButton.enable();

BackButton.addListener('backButton', async () => {
  // 有上一级路由 → 回退；否则最小化（或 exitApp()）
  if (window.history.length > 1) {
    router.back();
  } else {
    await BackButton.minimizeApp(); // 类似微信：退到后台而不是杀掉
  }
});
```

组件卸载时可移除监听：

```ts
const handle = await BackButton.addListener('backButton', handler);
await handle.remove();
```

## API

| 方法 | 返回 | 说明 |
| --- | --- | --- |
| `enable()` | `{ enabled: boolean }` | 开启拦截：返回键改为派发 `backButton` 事件 |
| `disable()` | `{ enabled: boolean }` | 关闭拦截，恢复系统默认行为（Android 默认退出 App） |
| `isEnabled()` | `{ enabled: boolean }` | 当前是否开启 |
| `canGoBack()` | `{ canGoBack: boolean }` | WebView 是否有可回退历史 |
| `goBack()` | `{ wentBack: boolean }` | 让 WebView 回退一页 |
| `exitApp()` | `void` | 退出 App（**iOS 会 reject**） |
| `minimizeApp()` | `void` | 退到后台（Android `moveTaskToBack`；iOS 不做任何动作） |
| `setSwipeBackEnabled({ enabled })` | `{ enabled }` | **iOS**：开关左边缘侧滑手势（只派发 `backButton`，Android 固定 false） |
| `getSwipeBackEnabled()` | `{ enabled }` | 读取侧滑手势开关（Android 恒 false） |
| `addListener('backButton', cb)` | `PluginListenerHandle` | 监听返回键；载荷 `{ canGoBack }` |
| `removeAllListeners()` | `void` | 移除所有监听 |

## API 字段详解

### `enable()` → `{ enabled: boolean }`

- **参数**：无。
- **返回**：
  - `enabled`：操作完成后是否处于拦截状态。
    - Android：`true` 表示已接管返回键（返回键只会派发 `backButton` 事件，不再退出/回退）；
    - iOS：插件内部状态，同时会**自动开启**左边缘侧滑手势；手势只派发 `backButton` 事件，
      **不会自动导航**；
    - Web：只记录状态（无法真正拦截浏览器后退）。

```ts
const { enabled } = await BackButton.enable(); // true
```

### `disable()` → `{ enabled: boolean }`

- **参数**：无。
- **返回**：
  - `enabled`：固定为 `false`（表示已关闭拦截）。
- **副作用**：Android 恢复系统默认返回行为（默认是退出 App）；iOS 会**自动关闭**侧滑返回手势。

### `isEnabled()` → `{ enabled: boolean }`

- **参数**：无。
- **返回**：
  - `enabled`：当前是否开启拦截（只读，不改变任何状态）。

### `canGoBack()` → `{ canGoBack: boolean }`

- **参数**：无。
- **返回**：
  - `canGoBack`：当前 WebView 是否有可回退的历史记录。
    - 单页应用首次进入首页时通常是 `false`；
    - 发生过路由跳转（`pushState`/hash 变化）后通常为 `true`。

### `goBack()` → `{ wentBack: boolean }`

- **参数**：无。
- **返回**：
  - `wentBack`：是否真的执行了回退。
    - `true`：有历史，已调用 `webView.goBack()`；
    - `false`：没有历史，**不会报错**，也不会有任何页面变化。

> 它只操作 **WebView 历史**，不会调用你的路由器；Vue Router 会通过 `popstate` 感知到并同步路由。

### `exitApp()` → `Promise<void>`

- **参数**：无。
- **返回**：无（`Promise<void>`）。
- **平台行为**：
  - Android：`finish()` 当前 Activity（应用退出）；
  - iOS：**reject**，错误信息为"exitApp 在 iOS 上不可用：Apple 不允许第三方 App 主动退出"；
  - Web：`window.close()`（通常会被浏览器拦截，仅脚本打开的窗口有效）。

### `minimizeApp()` → `Promise<void>`

- **参数**：无。
- **返回**：无（`Promise<void>`）。
- **平台行为**：
  - Android：`moveTaskToBack(true)`，把任务退到后台（**进程保留**，类似微信返回桌面）；
  - iOS / Web：不做任何动作（直接 resolve）。

### `setSwipeBackEnabled(options)` → `{ enabled: boolean }`

- **参数** `options`：

  | 字段 | 类型 | 必填 | 默认 | 说明 |
  | --- | --- | --- | --- | --- |
  | `enabled` | `boolean` | 否 | `true` | `true` 开启侧滑返回；`false` 关闭 |

- **返回**：
  - `enabled`：实际生效的开关状态。
    - iOS：返回你设置的值，并立即安装/移除 `UIScreenEdgePanGestureRecognizer`（以及 JS 兜底）；
      识别到滑动只派发 `backButton` 事件，不自动导航；
    - Android：**恒为 `false`**（Android 没有这个手势，调用无效果）。

```ts
await BackButton.setSwipeBackEnabled({ enabled: true });  // iOS: 开启
await BackButton.setSwipeBackEnabled({ enabled: false }); // iOS: 关闭（如轮播图冲突时）
```

> `enable()` 会自动开启、`disable()` 会自动关闭；这个方法用于**单独**控制手势，不改变 `enable()` 的拦截状态。

### `getSwipeBackEnabled()` → `{ enabled: boolean }`

- **参数**：无。
- **返回**：
  - `enabled`：侧滑手势当前是否开启；Android 恒为 `false`。

### `addListener('backButton', listenerFunc)` → `Promise<PluginListenerHandle>`

- **参数**：

  | 字段 | 类型 | 说明 |
  | --- | --- | --- |
  | `eventName` | `'backButton'` | 固定事件名 |
  | `listenerFunc` | `(event: BackButtonEvent) => void` | 返回键被按下时调用 |

- **事件载荷 `BackButtonEvent`**：

  | 字段 | 类型 | 说明 |
  | --- | --- | --- |
  | `canGoBack` | `boolean` | **事件发生时** WebView 是否有可回退历史，可用于决定"回路由"还是"最小化/退出" |

- **返回** `PluginListenerHandle`：`{ remove(): Promise<void> }`，调用 `remove()` 解除本次监听。

```ts
const handle = await BackButton.addListener('backButton', (event) => {
  console.log(event.canGoBack); // boolean
  if (event.canGoBack) window.history.back();
  else void BackButton.minimizeApp();
});
// 之后：await handle.remove();
```

> 只有在 `enable()` 之后才会收到事件；可以注册多个监听器，都会收到同一事件。
> iOS 没有硬件返回键，但 `enable()` 后**左边缘侧滑会派发同一个 `backButton` 事件**；
> Web 端不会触发该事件。

### `removeAllListeners()` → `Promise<void>`

- **参数**：无。
- **返回**：无。
- **说明**：移除本插件的所有 `backButton` 监听（等价于逐个 `handle.remove()`）。

### 错误与边界速查

| 场景 | 结果 |
| --- | --- |
| 在 iOS 调 `exitApp()` | reject（Apple 不允许主动退出） |
| `goBack()` 时没有历史 | `{ wentBack: false }`，不报错、页面不变 |
| 开启拦截但没注册监听 | 返回键被消费但无人处理 → 表现为"按返回没反应" |
| 在 Android 调 `setSwipeBackEnabled({ enabled: true })` | 返回 `{ enabled: false }`（无此手势） |
| 在 iOS 期望 `backButton` 事件 | ✅ `enable()` 后左边缘侧滑会派发（与 Android 同一事件） |
| `addListener` 之后忘记 `remove` | 监听器会一直存在，页面重复挂载时会重复处理 |
## 平台差异

| 能力 | Android | iOS | Web |
| --- | --- | --- | --- |
| 拦截硬件返回键 | ✅ `OnBackPressedCallback` | ❌（系统没有硬件返回键） | ❌（无法拦截浏览器后退） |
| `backButton` 事件 | ✅ | ✅（`enable()` 后左边缘侧滑） | ❌ |
| `canGoBack / goBack` | ✅ WebView 历史 | ✅ WKWebView 历史 | ✅ `history` |
| `exitApp` | ✅ `finish()` | ❌ reject（Apple 不允许） | `window.close()`（通常被拦） |
| `minimizeApp` | ✅ `moveTaskToBack(true)` | 不做任何动作 | 不做任何动作 |
| 侧滑返回手势 | —（系统返回手势由系统处理） | ✅ 自定义左边缘手势，只派发 `backButton` 事件 | — |

> iOS 上 `enable()/disable()` 还会自动开启/关闭左边缘侧滑手势；手势**只派发 `backButton` 事件**，
> 不会自动导航，路由后退由 JS 监听器决定（见下）。

## iOS 侧滑返回

iOS 没有硬件返回键，原生应用一般靠"左上角返回按钮 + 左边缘侧滑"。Capacitor 是单个
`CAPBridgeViewController`，没有 `UINavigationController`，默认也没有边缘手势。

`enable()` / `setSwipeBackEnabled({ enabled: true })` 会在 WKWebView 左边缘安装一个
`UIScreenEdgePanGestureRecognizer`，并注入一份 JS `touchstart/touchend` 兜底。
**识别到滑动后只派发 `backButton` 事件，不会自动后退**（与 Android 的语义一致）：

```ts
await BackButton.enable();
BackButton.addListener('backButton', (event) => {
  // 这里由 JS 决定：路由后退 / 最小化 / 自定义
  if (window.history.length > 1) router.back();
  else void BackButton.minimizeApp();
});
```

实现细节：

1. native 手势与 JS 兜底识别成功后，都只调用 native 的 `emitBackButton()`；
2. 事件载荷是 `{ canGoBack }`；400ms 内的重复触发会去重，避免一次滑动发两次；
3. `allowsBackForwardNavigationGestures` 被设为 `false`，不使用系统自带的整页后退手势，
   避免和自定义手势同时触发；
4. 事件不会自动调用 `goBack()`/`history.back()`；不监听就不会发生任何事情。

**注意**：

1. 不是 Safari 那种可交互转场动画；WKWebView 没有暴露转场进度 API；
2. 页面内部有水平滑动组件（轮播图）时，边缘手势可能冲突，可按页面
   `setSwipeBackEnabled({ enabled: false })` 临时关掉；
3. Android 没有这个手势（系统返回手势由系统自己处理，`enable()` 的拦截逻辑已经覆盖）；
4. 左上角返回按钮仍需页面自己画，点击时调 `router.back()` 或 `BackButton.goBack()`。

### 实际效果与注意事项（iOS）

**你会看到的效果：**

- 从屏幕左边缘向右滑，插件只派发 `backButton` 事件，**页面不会自己动**；
- 只有监听器里执行了 `router.back()` / `window.history.back()` / `BackButton.goBack()`，
  才会回到上一级路由；
- 如果没注册监听器，或者监听器里不处理，侧滑**看起来没有任何效果**（但事件已经发出）；
- 触发条件：起点距左边缘 ≤ 24pt，水平位移 > 60pt（或速度 > 500pt/s），垂直位移 < 80pt；
- native 手势与 JS 兜底在 400ms 内去重，一次滑动只发一次事件。

**注意事项：**

1. **不自动导航**：这是刻意设计，和 Android 的 `backButton` 事件保持一致；
2. **不是 Safari 动画**：这是"松手后发事件"，没有跟手转场动画；WKWebView 没暴露进度 API；
3. **页面整页 reload 后**：native 手势仍在，但注入的 JS 兜底会丢；重新调用一次
   `enable()` / `setSwipeBackEnabled({enabled:true})` 即可重装（可重复调用，幂等）；
4. **水平滑动组件冲突**：轮播图/横向列表在左边缘滑动时可能和手势冲突，可在这些页面
   `setSwipeBackEnabled({enabled:false})`，离开时再打开；
5. **`canGoBack` 的含义**：它是 WKWebView 的整页历史，不是 Vue Router 的路由栈；
   SPA 里通常为 `false`，所以监听器里用 `window.history.length > 1` / 自己的路由状态判断更可靠；
6. **不要同时开系统手势**：插件会把 `allowsBackForwardNavigationGestures` 设为 `false`，
   避免系统手势和自定义手势各退一次；
7. **iOS 上 `goBack()` 仍只操作 WebView 历史**；SPA 路由请在自己的监听器里 `router.back()`。

## 工作方式

- Android：插件在 `load()` 里向 Activity 的 `OnBackPressedDispatcher` 注册一个
  `OnBackPressedCallback`，默认 `enabled=false`；`enable()` 时打开它，返回键不再走默认
  `finish()`，而是 `notifyListeners("backButton", { canGoBack })`。`disable()` 后恢复默认。
- 与 `@capacitor/app` 的关系：官方 App 插件也提供 `backButton` 事件；本插件是独立实现，
  额外提供 `enable/disable`、`canGoBack/goBack`、`minimizeApp`。如果项目已经用
  `@capacitor/app` 的 `backButton`，不必两个一起用。

## 注意

1. **`enable()` 之后必须处理事件**：不处理的话返回键会"没反应"（事件被消费了）。
   推荐处理函数里 `router.back()` / `minimizeApp()` / `exitApp()` 三选一。
2. 事件里的 `canGoBack` 是**事件发生时** WebView 的历史状态；SPA 首次进入通常为 `false`。
3. 如果只在某些页面需要拦截，可以在页面 `mounted` 时 `enable()`、`beforeDestroy` 时 `disable()`。
4. 不要在 `enable()` 状态下忘记 `disable()`，否则启动页/登录页也会被拦截。

## 实测（真机 Redmi K30S / Android 10 + 模拟器 Pixel 6 / Android 16）

| 检查 | 结果 |
| --- | --- |
| `enable()` 后按返回键 | `backButton` 事件触发（连按 2 次，计数 2），页面 URL 不变、Activity 不退出 ✅ |
| `disable()` 后按返回键 | Activity 正常退出，回到桌面 ✅ |
| autotest | `enabled:false → true → false`，`canGoBack` 正常 ✅ |
| 真机：路由回退 | `#/about` 按返回 → `#/`，事件 1 次、`canGoBack:true`、App 存活 ✅ |
| 真机：首页最小化 | 监听里调 `minimizeApp()`，按返回 → 回到桌面、进程存活 ✅ |
| 真机：关闭拦截 | `disable()` 后按返回 → Activity 退出、回到桌面 ✅ |
| iOS 侧滑 | `enable()` 后左边缘右滑 → 派发 `backButton`；监听器 `router.back()` → 回上一级 ✅ |
| 真机：完整 autotest | `ok: true`（首次偶发 data-channel 超时，重跑通过） |
| iOS 侧滑返回 | 模拟器实测：`enable()` 后左边缘侧滑派发 `backButton`，JS 监听器执行路由后退 |

### 验证状态

> **验证状态（2026-12-05）**：Android 在**真机**（Redmi K30S / Android 10 / API 29）与
> **模拟器**（Pixel 6 / Android 16 / API 36）上通过完整 autotest + smoke；
> iOS 由 CI 在每个 push 上编译验证（除 `capacitor-linux` 外，iOS 运行时行为没有在本项目 CI 中执行）。


## 已知限制 / 暂不修复（iOS）

- iOS 侧滑**只派发 `backButton` 事件**，不做 Safari 式交互转场，也不会自动 `goBack()`；
  JS 必须监听事件并调用 `router.back()` / `goBack()`。
- 触发条件：起点在左边缘 24pt 内、水平位移 >60pt 或速度 >500pt/s、垂直位移 <80pt；
  不是任意位置都能触发。
- `canGoBack` 来自 WKWebView 历史，不等于前端路由栈；前端仍需自己判断。
- `minimizeApp()` 在 iOS 上不做任何动作；`exitApp()` 在 iOS 上 reject（Apple 不允许）。
