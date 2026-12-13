# plugins/ — 自定义 Capacitor 插件集合

> 📘 想自己写插件？先看 **[从零制作 Capacitor 插件指南](../docs/capacitor-plugin-guide.md)**。

这里存放为本项目（以及未来的项目）自己写的 Capacitor 插件。每个插件是一个**独立的 npm 包**，可以被任意 Capacitor 应用用 `file:` 方式引入，也可以日后发布到 npm / 私有 registry。

## 现有插件

| 插件 | Android | iOS | Web | 说明 |
| --- | --- | --- | --- | --- |
| [capacitor-native-basics](./capacitor-native-basics/) | ✅ 已验证 | ✅ 本机模拟器 | ✅ | 原生 Toast、设备信息、echo 自检（参考实现） |
| [capacitor-cpp-bridge](./capacitor-cpp-bridge/) | ✅ 已验证（真机 + 模拟器） | ✅ 本机模拟器 | ✅ | **C/C++ 桥模板**：一份共享 C/C++ 核心（C++ 与纯 C 各一个编译单元）+ JNI/Swift 薄桥 + `extern "C"` 接口；示例 `add`/`cAdd`/`strlen` + ⚠️ danger 的 native 内存句柄 API（零拷贝演示）。详见 [INTRO](./capacitor-cpp-bridge/INTRO.md) |
| [capacitor-native-statusbar](./capacitor-native-statusbar/) | ✅ 已验证 | ✅ 本机模拟器 | ✅ | 状态栏背景色 + 图标亮暗（绕过 Android 15+/MIUI 的 setStatusBarColor 失效；0.2.0 修复暗色模式 force dark 导致白色失效） |
| [capacitor-set-force-dark](./capacitor-set-force-dark/) | ✅ 已验证 | ✅ 本机模拟器 | ✅ | 设置/关闭 WebView 的 forceDark，注入 data-theme/color-scheme 并派发主题变化事件 |
| [capacitor-webview-to-edge](./capacitor-webview-to-edge/) | ✅ 已验证 | ✅ 本机模拟器 | ✅ | 运行时开关：WebView 内容铺满整屏（延伸进状态栏），并提供安全区 insets |
| [capacitor-system-info](./capacitor-system-info/) | ✅ 已验证 | ✅ 本机模拟器 | ✅ | 屏幕/视口/安全区/系统栏/系统/WebView/内存/电量/网络 等 13 个独立只读 API |
| [capacitor-native-rotation](./capacitor-native-rotation/) | ✅ 已验证 | ✅ 本机模拟器 | ✅ | 屏幕方向：getRotation + rotationChanged 事件 + 主动锁定横屏/竖屏（视频全屏播放场景） |
| [capacitor-data-channel](./capacitor-data-channel/) | ✅ 已验证 | ✅ 本机模拟器 | ✅ | 原生↔WebView 二进制数据通道：**HTTP/WS 独立启停** + **OTP 鉴权**（桥下发、一次性、可 revoke；**WS 每条消息一个 OTP**、**批量 OTP**）+ **断点续传上传**（offset/status/finalize + sha256）+ 两级连接限流；只负责传输，权限/文件管理交给 native-files。详见 [INTRO](./capacitor-data-channel/INTRO.md) / [EXAMPLES](./capacitor-data-channel/EXAMPLES.md) |
| [capacitor-foreground-state](./capacitor-foreground-state/) | ✅ 已验证 | ✅ 本机模拟器 | ✅ | 应用前后台状态：`getState` + `stateChanged` 事件（含 `backgroundDuration` 后台时长），支持取消单个/所有监听。详见 [INTRO](./capacitor-foreground-state/INTRO.md) |
| [capacitor-native-files](./capacitor-native-files/) | ✅ 已验证 | ✅ 本机模拟器 | ✅ | 本地文件系统：系统文件/文件夹选择器、**真实绝对路径**读写（可直接拼路径遍历）、删除、列目录、新建/删除/重命名文件夹、`getInfo`、**所有文件访问权限**、**常用目录（23 个单条路径 API）**；README 含「WebView 直接读文件的 3 种方案（`convertFileSrc` / 自定义 scheme / 本地 HTTP）+ Capacitor 8.6.0 实测坑」 |
| [capacitor-fullscreen](./capacitor-fullscreen/) | ✅ 已验证 | ✅ 本机模拟器 | ✅ | 沉浸式全屏：隐藏状态栏+导航栏，带状态事件（可监听/解除） |
| [capacitor-keyboard-avoiding](./capacitor-keyboard-avoiding/) | ✅ 已验证 | ✅ 本机模拟器 | ✅ | 键盘避让：keyboardChanged 事件（带高度）+ 可选自动避让（Android 补差 / iOS contentInset） |
| [capacitor-my-plugin](./capacitor-my-plugin/) | ✅ 已验证（手机） | ✅ 本机模拟器 | ✅ | 学习用最小插件：`hello({ name })` 三端返回问候语（Android/iOS/Web） |
| [capacitor-back-button](./capacitor-back-button/) | ✅ 已验证（模拟器） | ✅ 本机模拟器 | ✅ | **返回键拦截**（PopScope 等价）：`enable()` 后 Android 返回键改为派发 `backButton` 事件，由 JS 决定回路由 / `minimizeApp()` / `exitApp()`；另提供 `canGoBack/goBack`；**iOS** 左边缘侧滑会派发同一个 `backButton` 事件（不自动导航，0.2.1） |
| [capacitor-secure-storage](./capacitor-secure-storage/) | ✅ 已验证（真机 + 模拟器） | ✅ 本机模拟器 | ✅（WebCrypto，非系统级） | **安全加密存储**：iOS Keychain / Android Keystore(AES-256-GCM) / Web WebCrypto；支持 `requireBiometric` 生物识别门控（Face ID / 指纹），错误码区分"未录入/取消/密钥失效/备份恢复" |
| [capacitor-background-keepalive](./capacitor-background-keepalive/) | ✅ 已验证（真机 + 模拟器） | ✅ 本机模拟器 | ❌（浏览器无后台执行） | **后台保活**：Android 前台服务 + 常驻通知（`specialUse`/`mediaPlayback`/`dataSync`，处理 Android 14+ 类型与 15+ 超时）+ 电池优化豁免；iOS 提供 `audio`/`location`/`backgroundTask` 三种**明确标注限制**的尽力模式（README 有 App Store 2.5.4 风险说明） |
| [capacitor-live-update](./capacitor-live-update/) | ✅ 已验证（真机，含端到端 OTA） | ✅ 本机模拟器 | ❌（只能 check） | **热更新（OTA）**：从后端拉 zip → **SHA-256 + ECDSA P-256 验签** → 解压到私有目录 → 切换 Capacitor 的 WebView 根路径；**原子安装 + 启动自愈（未确认自动回滚）+ 原生升级丢弃 OTA**；iOS 自带 ZipArchive（Compression 框架，无第三方依赖） |
| [capacitor-permissions](./capacitor-permissions/) | ✅ 已验证（真机 + 模拟器） | ✅ 本机模拟器 | ✅（Permissions API） | **权限检查/申请**：统一 id（camera/microphone/location/notifications/photos/storage/contacts/calendar/reminders/bluetooth/motion/activityRecognition/bodySensors/tracking/speech），Android 走 Capacitor `@Permission` 别名，iOS 逐框架映射并串行请求 |
| [capacitor-python](./capacitor-python/) | ✅ 已验证（真机） | ✅ 本机模拟器 | ✅（Pyodide） | **原生 CPython 3.11**：Android=Chaquopy、iOS=Python-Apple-support、Web=Pyodide；会话句柄 + 流式 stdio + 阻塞 stdin + 编辑器 |
| [capacitor-linux](./capacitor-linux/) | ✅ 已验证（真机，Android 7.0+/arm64） | ✅ 模拟器（iSH-ARM64；真机待回归） | ❌（明确不支持） | **离线 Linux 环境**：Android=QEMU TCG（独立进程、ram/disk）、iOS=iSH-ARM64（realfs、PTY shell）；exec/write/sendKey、9p/realfs 共享目录；原生只发原始字节，纯文本用 `capacitor-linux/utils` 的 `ansiStrip`；Android ≈+85MB |
| [capacitor-xterm](./capacitor-xterm/) | ✅ 已验证（真机） | ✅ 静态检查（CI 编译待跑） | ✅（headless Chrome 自检） | **xterm.js 封装**：终端在 WebView 渲染（同步 `write`，不走桥）+ FitAddon 自动适配 + 主题/事件/剪贴板；通用 `connect({ output, input })` 可接任意数据源（Linux/Python/WebSocket…，插件本身不含专用适配器）；构建期检查 xterm 版本/API |
| [capacitor-local-server](./capacitor-local-server/) | ✅ 已验证（真机 + 模拟器，探针 33/33 + HTTP E2E 50/50） | ✅ CI 模拟器（编译 + autotest + 宿主 HTTP E2E） | ❌（浏览器不能监听端口） | **本地 HTTP 服务模板**：静态文件服务（绝对路径 + Range/目录列表/SPA 回退）+ API 服务（原生路由在 `NativeRoutes` 扩展，可 `forwardToJs()` 转交 JS，base64 响应体）；JS 侧启停/开关路由/动态增删 JS 路由/查路由表 + Origin&token ACL；测试页 `/#/local-server` |
| [capacitor-automation](./capacitor-automation/) | ✅ 真机（API 29，无障碍/root/Shizuku） | ❌ 占位（`UNSUPPORTED_PLATFORM`） | ❌ | **Android 无障碍自动化**：控件树/点击/滑动/全局按键/文本、root+Shizuku shell、截屏 + ML Kit OCR；音量上+下按住 1.5 秒全局急停；测试页 `/#/automation` |

## 新增插件的标准流程

1. 复制 `capacitor-native-basics` 作为骨架（改包名、`capacitor` 字段、Java 包名、`@CapacitorPlugin(name=...)`）。
2. 写 `src/definitions.ts`（API 契约）→ `src/web.ts`（浏览器降级）→ `android/.../XxxPlugin.java`（原生实现）。
3. 插件目录里 `npm install && npm run build`。
4. 应用根目录：`npm install ./plugins/<plugin-name>`。
5. `npx cap sync android`，命令行应打印 `Found N Capacitor plugins for android` 并包含你的插件。
6. `npm run android:deploy` 部署到模拟器验证。

## Capacitor CLI 的识别规则（踩过的坑）

- 插件 `package.json` 必须有 `capacitor` 字段，否则 CLI 不会把它当插件：
  ```json
  "capacitor": { "android": { "src": "android" } }
  ```
- Android 插件类必须满足 CLI 的正则扫描：
  - `package xxx.yyy;` 必须**顶格**写（不能有缩进）；
  - `@CapacitorPlugin(...)` 也必须顶格，且同一文件里随后出现 `class XxxPlugin`。
- Gradle 模块名 = 包名去掉 `@`、把 `/` 换成 `-`（如 `@scope/foo` → `scope-foo`）。
- `compileSdk` / `minSdk` / Java 版本从宿主工程的 `variables.gradle` 读取，插件里要写好 `project.hasProperty(...)` 的兜底值，这样插件单独打开也能编译。

## 插件工程约定

- Java 21（跟随宿主工程 `capacitor.build.gradle`），AGP 8.13.0，compileSdk 36 / minSdk 24。
- 每个插件自带 `README.md` 写清 API 与用法；`definitions.ts` 里用 JSDoc 写 `@since`。
- Web 端必须提供降级实现（`src/web.ts`），保证 `npm run dev` 和 PWA 可用。

## 与 iOS 的关系

当前开发/验证环境已经是 **macOS + Xcode 26 + iOS 26.5 模拟器**：

- 每个插件都有 `Package.swift` + `ios/Sources/<Class>Plugin/...`，并在 `package.json` 的
  `capacitor.ios` 里声明；
- 改完插件后先 `npx cap sync ios`（不要只用 `copy`，否则 `packageClassList` 不会更新），
  再 `xcodebuild`/Xcode 编译；
- `npm run verify:ios` 做静态一致性检查，`npm run audit:plugins` 检查 jsName/方法数/包字段；
- 已有 `.github/workflows/ios.yml`，本机没有环境时仍可推 CI 编译 + 模拟器 autotest。

### iOS 插件注意点

- `CAPBridgedPlugin` 必须提供 `identifier`、`jsName`、`pluginMethods` 三个成员，缺一个都不会被注册；
- `@objc(<Class>Plugin)` 一定要加，否则桥接找不到类；
- `pluginMethods` 里的方法名必须与 `@objc func xxx(_ call: CAPPluginCall)` 完全一致；
- 改完 `npx cap sync ios` 并重新编译，避免旧 Swift 二进制/旧 `packageClassList` 被装进模拟器；
- 每个插件目录都有 `INTRO.md`（简短介绍/API/平台差异），详细字段仍看 `README.md`。

---

## 归档 / 复制到其它项目（2026-12-05 清理说明）

本目录已经**清理过构建产物与依赖**，可以直接整体拷走使用（清理后总计约 **11 MB**）：

| 已删除（都可由命令重新生成） | 保留 |
|---|---|
| `node_modules/`、`dist/`（TS 产物）、`android/build/`、`android/.cxx/`、`android/.gradle/` | `package.json` / `package-lock.json`、`src/`、`android/src/`、`ios/Sources/` |
| `capacitor-linux/runtime/`（Android 的 kernel/rootfs/QEMU，约 197 MB，由脚本生成） | `capacitor-linux/scripts/`（生成运行时用的脚本）、`runtime.lock.json` |
| `capacitor-linux/ios/ish-build/`（iSH 中间产物） | **`capacitor-linux/ios/CapISH.xcframework/`（iOS 预编译 iSH 引擎，双切片）**、`ios/ish-headers/`、`ios/Sources/CapISHBridge/`、`Resources/rootfs.tar`、`Package.swift`、`PREBUILT.md`、许可证 |

> **iOS 上的 `capacitor-linux` 不需要重新构建 iSH**：`Package.swift` 检测到
> `ios/CapISH.xcframework` 就把它作为 `binaryTarget` 链进来（`hasISH` 分支），
> 配合 `ish-headers` + `CapISHBridge` 与 `Resources/rootfs.tar` 即可直接 `npx cap sync ios` 使用。
> 只有升级 iSH 引擎 / 改 `scripts/vm/*.c` 时才需要 `scripts/fetch-ish-ios-runtime.sh` 重建。

### 拷到新项目后的步骤

```bash
# 1) 安装依赖（每个插件都是独立 npm 包）
cd plugins/<plugin> && npm install && npm run build     # 生成 dist/
# 或者：在宿主项目里用 file: 依赖引入后，跑一次
npm install && npm run build:plugins

# 2) 同步原生工程（不要用 copy，否则 packageClassList 不更新）
npx cap sync

# 3) 只有 Android 的 capacitor-linux 需要生成运行时（约 85 MB，需要网络）
cd plugins/capacitor-linux && python3 scripts/fetch-linux-runtime.py

# 4) capacitor-python 的 iOS 运行时（如果需要 iOS 的 Python）
node plugins/capacitor-python/scripts/fetch-python-ios-runtime.mjs
```

其它平台的注意事项见各插件 `README.md`；本目录的 `.gitignore` 已覆盖上面这些产物目录，
重新构建后也不会误提交。
