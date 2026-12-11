# Capacitor 9 相对 Capacitor 8 的更新概要与升级指南

> **依据文档**：[Updating to 9.0](https://capacitorjs.com/docs/updating/9-0)、[Updating plugins to 9.0](https://capacitorjs.com/docs/updating/plugins/9-0)、[Updating to 8.0](https://capacitorjs.com/docs/updating/8-0)、[Updating to 8.5](https://capacitorjs.com/docs/updating/8-5)、[Capacitor 9 Starts Here](https://ionic.io/blog/capacitor-9-starts-here)
> **参考版本**：Capacitor 9.1.x（npm `@capacitor/core` 当前最新 9.1.1）
> **整理日期**：2026-12-11

---

## 一、TL;DR

Capacitor 9 不是一次功能堆料式的大版本，而是**一次底层现代化**。真正意义上的"架构级"变化只有一个：

> **Cordova 兼容层从"默认内置"改为"按需引入"** —— 没装 Cordova 插件的应用不再打包 Cordova 运行时，原生代码更少、启动初始化更轻。

其余内容可以分为三类：

1. **生态硬性门槛**：Node 24、Xcode 27 / Swift 6、iOS 16、AGP 9 / Gradle 9、Android API 37。这些不是 Capacitor 的自主选择，而是跟着 Apple、Google、Gradle 的节奏走。
2. **一次性清理历史包袱**：把 7.x / 8.x 里标了 deprecated 的 Java / Swift / Objective-C API 全部删除（主要影响插件作者，少量影响有自定义原生代码的应用）。
3. **默认值调整带来的行为变化**：Android 默认开启 R8、默认开启 edge-to-edge、System Bars 默认 `insetsHandling: 'native'`、Splash 淡出时长归零。这几项最容易在"编译通过但表现变了"的场景里踩坑。

iOS 侧另有一个绕不开的改动：**应用启动入口从 UIKit（`AppDelegate` + `Main.storyboard`）迁移到 SwiftUI（`App` struct）**。所有应用都必须改，包括已经在 8.5 上的应用。

---

## 二、版本与门槛对照

| 项目 | Capacitor 8 | Capacitor 9 |
| --- | --- | --- |
| Node.js | 22+ | **24+**（Node 24 自带 npm 11，Node 22 是 npm 10） |
| npm | 10 | 11（npm 12 下 `npx cap migrate` 可能报告 install script 被拦截，需先批准） |
| Xcode | 26.0+ | **27+**（内含 Swift 6） |
| iOS Deployment Target | 15.0 | **16.0** |
| Android Studio | Otter 2025.2.1+ | **2026.1.4+** |
| Android Gradle Plugin | 8.13.0 | **9.4.1** |
| Gradle Wrapper | 8.14.3 | **9.8.2** |
| Kotlin | 2.2.20（独立插件） | AGP 9 内置（Kotlin 2.2.10，不再单独 apply） |
| minSdkVersion | 24 | **26** |
| compileSdkVersion / targetSdkVersion | 36 / 36 | **37 / 37**（targetSdkVersion 不再显式声明） |
| cordovaAndroidVersion | 14.0.1 | **15.1.0** |
| google-services 插件 | 4.4.4 | **4.5.0** |

Android 核心依赖版本：`androidxActivityVersion 1.13.0`、`androidxAppCompatVersion 1.8.0`、`androidxCoordinatorLayoutVersion 1.3.0`、`androidxCoreVersion 1.19.1`、`androidxFragmentVersion 1.9.1`、`coreSplashScreenVersion 1.2.0`、`androidxWebkitVersion 1.17.1`、`junitVersion 4.13.2`、`androidxJunitVersion 1.3.0`、`androidxEspressoCoreVersion 3.7.0`。

---

## 三、架构级变化：Cordova 支持成为可选项

### 变化内容

历史上 Cordova 运行时被无条件打进每个应用：

- Android：Cordova framework + Cordova plugins module；
- iOS：`CapacitorCordova` CocoaPods pod / `Cordova` SPM product。

Capacitor 9 起，`npx cap sync`（或 `update`）会检测已安装插件中是否存在 Cordova 插件，**只在需要时才接入**。对不使用 Cordova 的应用：

- Android 侧 Cordova 运行时从 `capacitor-android` 拆出，成为独立的 `capacitor-cordova-android` 模块；`capacitor.settings.gradle` 与 `app/capacitor.build.gradle` 只在需要时才 include `capacitor-cordova-android` 和 `capacitor-cordova-android-plugins`。
- iOS 侧 `Podfile` / `Package.swift` 不再加入 `CapacitorCordova`。

### 对已有项目的影响（重点）

Capacitor 9 之前创建的 Android 工程，会在 CLI **不会重新生成**的文件里硬编码 Cordova 模块引用。若既没装 Cordova 插件、又没开 `forceCordovaInclusion`，这些残留会让 Gradle 构建失败：

```
Could not get unknown property 'cdvPluginPostBuildExtras' for project ':capacitor-cordova-android-plugins'
```

需要删除的残留（`npx cap migrate` 会尝试处理，但**只在行内容与 8.0 模板严格一致时才删**，Windows 换行符会导致匹配失败且不报警）：

`android/settings.gradle`

```groovy
-include ':capacitor-cordova-android-plugins'
-project(':capacitor-cordova-android-plugins').projectDir = new File('./capacitor-cordova-android-plugins/')
```

`android/app/build.gradle`

```groovy
-repositories {
-    flatDir{
-        dirs '../capacitor-cordova-android-plugins/src/main/libs', 'libs'
-    }
-}
-
-in    implementation project(':capacitor-cordova-android-plugins')
```

> ⚠️ 注意：迁移工具会**整块**删除 `repositories`，连 `libs` 也一起删。如果你的应用按名字引用了 `app/libs` 下的 `.aar`，需要把 `repositories { flatDir { dirs 'libs' } }` 加回来。

### 如果确实需要保留这一层

- **应用侧**：在 Capacitor 配置里设置 `forceCordovaInclusion: true`，两个平台都会强制接入 Cordova 运行时。
- **原生代码直接引用了兼容层符号**（如 Android 的 `com.getcapacitor.cordova.CordovaPlugin`、iOS 的 `CapacitorCordova` pod/product）时，要么开这个开关，要么删掉引用。
- **插件作者**：插件文档明确指出目前**没有**配置开关能让插件强制要求宿主包含该层；SPM 插件还应删掉无条件的 `Cordova` product 依赖。

---

## 四、iOS（一）：启动入口迁移到 SwiftUI

### 变化内容

`@main` 从 `AppDelegate.swift` 移到新的 `App.swift`，由 SwiftUI 声明场景，`CAPBridgeViewController` 通过 `UIViewControllerRepresentable` 嵌入其中。被替换掉的 UIKit 入口包括 `Main.storyboard`、AppDelegate 持有的 `UIWindow`、以及 `SceneDelegate` 里的窗口配置。

文件级变化：

| 文件 | 变化 |
| --- | --- |
| `App.swift` | **新增**。`@main struct ... : App`，通过 `@UIApplicationDelegateAdaptor` 接管 `AppDelegate`，声明 `WindowGroup { CapacitorView() }` |
| `CapacitorView.swift` | **新增**。`UIViewControllerRepresentable`，把 `CAPBridgeViewController` 暴露给 SwiftUI |
| `SceneDelegate.swift` | **清空**。类保留（`configurationForConnecting` 仍以它为 `delegateClass`），但方法全部移除 |
| `AppDelegate.swift` | **降级**。改为 `NSObject`（不再是 `UIResponder`），去掉 `@main`、`window`、`application(_:open:options:)`、`application(_:continue:restorationHandler:)`；保留 `didFinishLaunchingWithOptions` 与 `configurationForConnecting`；**新增** `application(_:supportedInterfaceOrientationsFor:)` 转发给 Capacitor |
| `Info.plist` | `UIApplicationSceneManifest` 精简到只剩 `UIApplicationSupportsMultipleScenes`；移除 `UIMainStoryboardFile` |
| `Base.lproj/Main.storyboard` | **删除**（`LaunchScreen.storyboard` 必须保留，iOS 仍要求启动图） |

### 三个必须知道的坑

1. **不要用 `@main` 替换 `@UIApplicationMain`**。Swift 6 会拒绝已废弃的 `@UIApplicationMain`，但正确做法是把该属性从 `AppDelegate` 上**删除**——`@main` 属于 `App.swift` 里的 `App` struct。一个应用声明两个入口是编译不过的。
2. **方向锁定**：SwiftUI 下桥接视图控制器是宿主控制器的子视图，不再是窗口的根控制器，UIKit 不再向 `CAPBridgeViewController` 询问支持的方向。不实现 `application(_:supportedInterfaceOrientationsFor:)` 转发的话，`ScreenOrientation.lock()` 只在下次设备旋转前有效。
3. **深链会断**：URL scheme 与通用链接现在通过 `App.swift` 里的 `.onOpenURL` / `.onContinueUserActivity` → `SceneDelegateProxy` 投递。**如果 `SceneDelegate` 自己实现了 `scene(_:openURLContexts:)` 或 `scene(_:continue:)`，会抢走 SwiftUI 修饰符的投递，链接不再到达桥接层**——这正是 Capacitor 9 的 `SceneDelegate` 保持空实现的原因。自定义路由逻辑要写进 `.onOpenURL` 闭包。

### 迁移工具能自动做什么

对仍是模板形态的工程，`npx cap migrate` 会写 `App.swift` / `CapacitorView.swift` / `SceneDelegate.swift`、注册到 App target、重写 `AppDelegate.swift`、更新 `Info.plist`、删除 `Main.storyboard`。每个步骤幂等，中断后重跑即可补齐。

以下情况迁移工具会跳过改写、改为打印手工步骤：

- `AppDelegate.swift` 里没有 `AppDelegate` 类；
- 自己管理 `UIWindow`（SwiftUI 现在拥有窗口）；
- 自定义了 `application(_:open:options:)` 或 `application(_:continue:restorationHandler:)` 的方法体（场景生命周期不再调用它们）。

---

## 五、iOS（二）：SPM 项目改为源码编译

| 项目 | Capacitor 8 | Capacitor 9 |
| --- | --- | --- |
| Capacitor 来源 | 从 `capacitor-swift-pm` 仓库下载预编译二进制 | 指向 `node_modules/@capacitor/ios`，Xcode 与 App 一起源码编译 |
| `debug.xcconfig` | 存在，设置 `CAPACITOR_DEBUG = true` | 删除；`Info.plist` 里的 `CAPACITOR_DEBUG` 键一并删除 |
| `Package.resolved` | 可能被提交 | 加入 `ios/App/CapApp-SPM/.gitignore` |
| Debug 下 WebView 可调试 | 靠 `CAPACITOR_DEBUG` 键（预编译二进制看不到 App 的 `DEBUG`） | 直接检查 `DEBUG` 编译条件，行为不变，`ios.webContentsDebuggingEnabled` 仍可覆盖 |

连带的工程影响：

- CI 里构建 iOS 必须先 `npm install` 再 `npx cap sync ios`，然后才能让 Xcode 解析包；
- 升级后**首次构建明显变慢**（要编译 Capacitor 本体）；
- 解析失败时清理 SPM 缓存；
- `Package.swift` 不需要手改，`npx cap sync ios` 会重新生成，并把各 SPM 插件的依赖也重指向同一个包（保证 App 与插件共用一份 Capacitor），同时会对"为其它大版本编译的插件"给出警告。

另外：文档提示 CocoaPods Trunk **计划于 2026-12-02 起转为只读**（该日期已过，若你仍在用 CocoaPods，建议尽快迁移到 SPM——新项目默认已是 SPM）。

### 推荐的 Xcode 构建设置

`npx cap migrate` 会把 Apple 当前推荐的设置写入工程与每个 target 的**所有**构建配置，并且每次运行都会重写（覆盖你改过的值）：

| 设置 | 值 | 作用 |
| --- | --- | --- |
| `CLANG_WARN_DEPRECATED_OBJC_IMPLEMENTATIONS` | `YES` | 警告实现了已废弃方法的 Objective-C 代码 |
| `CLANG_WARN_OBJC_IMPLICIT_RETAIN_SELF` | `YES` | 警告 block 隐式持有 `self` |
| `CLANG_WARN_QUOTED_INCLUDE_IN_FRAMEWORK_HEADER` | `YES` | 警告 framework 头文件里的引号 include |
| `STRING_CATALOG_GENERATE_SYMBOLS` | `YES` | 为 String Catalog 键生成 Swift 符号 |
| `ENABLE_USER_SCRIPT_SANDBOXING` | `YES`（仅 SPM） | Run Script 阶段只能读写声明过的文件 |

前四项只产生警告或生成符号；**只有 `ENABLE_USER_SCRIPT_SANDBOXING` 可能弄坏构建**，所以迁移工具对 CocoaPods 工程不开启（CocoaPods 注入的脚本阶段在该设置下会失败）。若你自己有 Run Script（如上传崩溃符号），要在 **Input Files / Output Files** 里声明文件，或在该 target 上设回 `NO`（注意：项目级设 `NO` 无效，且重跑 migrate 会再打开）。

---

## 六、Android（一）：AGP 9 / Gradle 9 的连锁改造

### 必须做的工程改动

1. **Android Studio 升级**到 2026.1.4+，再用 `Tools -> AGP Upgrade Assistant` 选 `9.4.1` 执行。
2. **清理 `gradle.properties`**：AGP Upgrade Assistant 会把一批旧默认值显式写回，Capacitor 应用一个都不需要，其中两个会直接弄坏构建：

   ```properties
   - android.defaults.buildfeatures.resvalues=true
   - android.sdk.defaultTargetSdkToCompileSdkIfUnset=false   # 关掉后 AGP 不再推断 targetSdkVersion
   - android.enableAppCompileTimeRClass=false
   - android.usesSdkInManifest.disallowed=false
   - android.uniquePackageNames=false
   - android.dependency.useConstraints=true
   - android.r8.strictFullModeForKeepRules=false
   - android.r8.optimizedResourceShrinking=false
   - android.builtInKotlin=false                              # 关掉 AGP 9 内置的 Kotlin 支持
   - android.newDsl=false
   ```

3. **删除 `targetSdkVersion`**：AGP 9 在未显式设置时从 `compileSdkVersion` 推断。

   ```groovy
   defaultConfig {
       applicationId "com.getcapacitor.app"
       minSdkVersion rootProject.ext.minSdkVersion
   -   targetSdkVersion rootProject.ext.targetSdkVersion
       versionCode 1
       versionName "1.0"
   }
   ```

4. **`proguard-android.txt` → `proguard-android-optimize.txt`**：AGP 9 移除了前者，即使 `minifyEnabled false` 也会在配置阶段报错。

5. **显式声明依赖版本变量**：`app/build.gradle` 目前靠 Gradle 向上层工程查找 `rootProject.ext` 的值，这种隐式查找在 Gradle 9.6 已废弃、Gradle 10 变报错。在文件顶部补：

   ```groovy
   def androidxAppCompatVersion = rootProject.ext.androidxAppCompatVersion
   def androidxCoordinatorLayoutVersion = rootProject.ext.androidxCoordinatorLayoutVersion
   def coreSplashScreenVersion = rootProject.ext.coreSplashScreenVersion
   def junitVersion = rootProject.ext.junitVersion
   def androidxJunitVersion = rootProject.ext.androidxJunitVersion
   def androidxEspressoCoreVersion = rootProject.ext.androidxEspressoCoreVersion
   ```

6. **`core-ktx` → `core`**：`androidx.core:core` 1.19.0 把 `core-ktx` 的扩展函数全部并入自身，`core-ktx` 变成空壳兼容包。显式依赖低于 1.19.0 的 `core-ktx` 可能触发重复类错误。

   ```groovy
   - implementation "androidx.core:core-ktx:1.17.0"
   + implementation "androidx.core:core:1.19.1"
   ```

7. **移除独立 Kotlin 插件**：AGP 9 原生内置 KGP（Kotlin 2.2.10）。仍 apply `kotlin-android` 或声明独立 `kotlin-stdlib` / `kotlin-gradle-plugin` 会导致**重复插件构建失败**。

8. **移除 `jcenter()`**：Gradle 9 彻底删除该仓库助手，任何残留都会在配置阶段失败，改用 `mavenCentral()`。

9. **`google-services` 插件**升到 `4.5.0`；**Gradle wrapper** 升到 `9.8.2`（迁移工具还会重新生成 wrapper JAR 与脚本；手工可用 `./gradlew wrapper --gradle-version 9.8.2 --distribution-type all`）。

### 新增：Android 17（API 37）的局域网权限

Capacitor 9 默认 `targetSdkVersion = 37`。应用若需要访问局域网内的设备（本地服务器、打印机、智能家居），必须申请 `ACCESS_LOCAL_NETWORK` 运行时权限，否则连接会**超时或失败且没有明确错误**；访问公网不受影响。

```xml
<uses-permission android:name="android.permission.ACCESS_LOCAL_NETWORK" />
```

Capacitor 不提供申请该权限的插件，需自行在运行时请求。若用 `server.url` 或 `npx cap run --url` 做实时重载，请参考文档的 "Live Reload on Android 17"。

---

## 七、Android（二）：默认行为变化（最容易"编译通过但表现不对"）

| 变化 | 影响 | 处置 |
| --- | --- | --- |
| **Release 构建默认开启 R8**（`minifyEnabled true`） | 反射 / JNI / Gson 模型 / `kotlin.Pair` 等 R8 看不见的代码会在 release 挂掉；Google Play 自 2027 年 2 月起对较大应用强制要求代码优化 | 升级后务必测**release** 包；出问题见文档 "Using R8"；也可暂时设回 `false` |
| **`MainActivity` 默认开启 edge-to-edge** | 布局会延伸到系统栏下面 | 模板用 `EdgeToEdge.enable(this)` / `enableEdgeToEdge()`，需在 `super.onCreate(...)` 之后调用 |
| **System Bars 的 `insetsHandling` 默认 `'css'` → `'native'`** | **不再注入 `--safe-area-inset-*` CSS 变量**，依赖这些变量的布局会位移；未知值也回退到 `'native'` | 改用标准 `env(safe-area-inset-*)`，或显式设 `plugins.SystemBars.insetsHandling = 'css'` 保持旧行为。`'native'` 与 `'css'` 都依赖 edge-to-edge 已开启 |
| **Splash Screen 的 `launchFadeOutDuration` 默认 200 → 0** | 旧默认会挡住 `SplashScreen.hide()` 之后立刻做的 UI 变更 | 需要 200ms 淡出就在配置里显式写 `launchFadeOutDuration: 200` |
| 迁移工具对 edge-to-edge 的自动化有边界 | `android/app/src/main/java` 下找不到引用 `BridgeActivity` 的文件、或找到多个、或 Activity 没有类体（如 Kotlin 单行 `class MainActivity : BridgeActivity()`）时，只打印手工步骤 | 手工加 `onCreate` 覆盖与 import |

---

## 八、CLI 变化

`cap run` 原本分开的实时重载参数（`--live-reload` / `-l`、`--host`、`--port`、`--https`）合并为单一 `--url`：

```sh
# 旧
npx cap run android -l --host 192.168.1.181 --port 5173
# 新
npx cap run android --url http://192.168.1.181:5173
```

直接传开发服务器（Vite、webpack 等）打印出来的完整 URL。

---

## 九、官方插件（统一到 9.0.0）

### 行为变更

| 插件 | 变更 |
| --- | --- |
| System Bars | Android `insetsHandling` 默认 `'css'` → `'native'`，不再注入 `--safe-area-inset-*`（见上表） |
| Splash Screen | Android `launchFadeOutDuration` 默认 `200` → `0` |
| Push Notifications | iOS 不再支持已废弃的 `alert` 展示选项，改用 `banner` 和/或 `list` |
| InAppBrowser | **仅 Android**：5.0.0 起不再声明 `ACCESS_COARSE_LOCATION` / `ACCESS_FINE_LOCATION`（Google Play 定位权限政策收紧，定位也不属于该插件核心功能）。若 InAppBrowser 打开的网页需要定位，自行在 manifest 声明；同时声明粗略+精确定位可能需要向 Play Store 提交声明，够用的话只加 `ACCESS_COARSE_LOCATION` |
| Contacts | 无代码级 breaking change，但 Google Play 正在限制通讯录权限，可能要求你调整应用 |

### Android 依赖变量上调

`androidxMaterialVersion 1.14.0`（Action Sheet、Camera）、`androidxBrowserVersion 1.10.0`（Browser、InAppBrowser）、`androidxExifInterfaceVersion 1.4.2`（Camera）、`playServicesLocationVersion 21.4.0` + `kotlinxCoroutinesVersion 1.11.0`（Geolocation）、`kotlinxCoroutinesVersion 1.11.0`（Barcode Scanner）、Google Maps：`googleMapsPlayServicesVersion 20.1.0`、`googleMapsUtilsVersion 5.0.0`、`googleMapsKtxVersion` / `googleMapsUtilsKtxVersion` 6.0.1。

> `googleMapsUtilsVersion` 5.0.0 带有上游 Google Maps Utils 的破坏性变更，直接依赖它的插件需对照上游 release notes 检查。

---

## 十、插件作者的 API 移除（应用有自定义原生代码也需对照）

完整对照表见 `updating-plugins-9-0.bilingual.md`，此处只列主线：

**Android**：`@NativePlugin` 注解 → `@CapacitorPlugin`；`Plugin.saveCall` / `getSavedCall` / `freeSavedCall` / `hasDefinedPermissions` / `hasPermission` / `pluginRequestPermission(s)` / `startActivityForResult(...int)` 等一批旧 API 改为 `Bridge.saveCall`、`PluginCall.setKeepAlive(true)`、`Plugin.isPermissionDeclared`、`requestPermissionForAlias(...)+@PermissionCallback`、`startActivityForResult(...String)+@ActivityCallback` 等；`CapConfig(AssetManager, JSONObject)`、`PluginCall.save/isSaved/hasOption/isReleased` 等一并移除。

**iOS**：`CAPBridge` 兼容类**整个删除**（`getLastUrl` / `handleOpenUrl` / `handleContinueActivity` 等改走 `ApplicationDelegateProxy.shared`）；`CAPBridgeProtocol` 上大量 getter/setter 方法改为属性（`getWebView()` → `webView`、`isDevMode()` → `isDevEnvironment`、`getStatusBarStyle()` → `statusBarStyle` 等）；`CAPNotifications` 枚举改为 `Notification.Name.capacitor*` 常量。

SPM 插件还需：`Package.swift` 的平台改 `.iOS(.v16)`、依赖从 `capacitor-swift-pm` 改指 `https://github.com/ionic-team/capacitor.git`，product 的 package 名改为 `capacitor`。

**Android 插件额外要求**：`hasProperty()` 改为在 `rootProject` 上调用；给插件一个**唯一的 `namespace`**（AGP 9 默认 `android.uniquePackageNames=true`，与其它模块撞名会构建失败，常见原因是从脚手架继承的 `com.mycompany.plugins.example`）；若代码依赖 R8 需保留的符号，提供 `consumerProguardFiles "proguard-rules.pro"` 并把该文件加进 `package.json` 的 `files`（keep 规则要窄，不能带 `-dontobfuscate` 这类全局选项）。

---

## 十一、升级方法概要

### 路径 A：交给 CLI（推荐）

```sh
# 1. 升级 CLI
npm i -D @capacitor/cli@latest
# 2. 自动迁移（幂等，可重复执行；跳过的步骤会在终端打印手工做法）
npx cap migrate
# 3. 把其余 Capacitor 包与插件升到同版本
npm i @capacitor/core@latest @capacitor/ios@latest @capacitor/android@latest @capacitor/app@latest
# 4. 重新生成依赖已安装插件的原生文件
npx cap sync
```

> npm 12 下若 `npx cap migrate` 报告 install script 被拦截，先按环境配置文档批准，再跑 `npx cap sync`。

### 路径 B：纯手工

1. 按上表升级 Node（24+）、Xcode（27+）、Android Studio（2026.1.4+）。
2. iOS：Deployment Target 改 16.0（Xcode 工程 + `Podfile` 的 `platform :ios, '16.0'`）。
3. iOS：落地 SwiftUI 入口（`App.swift`、`CapacitorView.swift`、清空 `SceneDelegate`、重写 `AppDelegate`、精简 `Info.plist`、删 `Main.storyboard`），并把三个新文件注册进 App target。
4. iOS（SPM）：删 `debug.xcconfig` 与 `CAPACITOR_DEBUG` 键，`Package.resolved` 加进 `.gitignore`。
5. Android：`variables.gradle` 版本对齐、`gradle.properties` 清理、`targetSdkVersion` 删除、ProGuard 文件名替换、依赖变量显式声明、`core-ktx`→`core`、移除独立 Kotlin 插件与 `jcenter()`、AGP/Gradle wrapper 升级。
6. Android：`MainActivity` 开启 edge-to-edge。
7. Cordova：无 Cordova 插件则删掉 `settings.gradle` / `app/build.gradle` 的残留（并留意 `libs` 的 `flatDir` 需要补回）。
8. 最后 `npx cap sync`，让 CLI 重新生成依赖插件的原生文件。

> 无论走哪条路径，**都要做第十二节的验证**：`npx cap migrate` 改写的入口文件与手工改的是同一批，风险相同。

### 升级后自检清单（iOS）

- 在 Xcode 27 上能编译，且没有"重复入口"错误；
- App 启动并正常渲染 Web 内容；
- 前后台切换能触发 JS 的 `pause` / `resume`；
- 若锁定方向：`ScreenOrientation.lock()` 后旋转设备仍保持锁定；
- 若用自定义 URL scheme：**冷启动**（App 被杀后点链接）与**热启动**都要能通过 `appUrlOpen` 与 `App.getLaunchUrl()` 拿到；
- 若用通用链接：冷启动尤其要注意——它走的是 `.onContinueUserActivity` 而非 `.onOpenURL`，`SceneDelegate` 里若残留 `scene(_:continue:)` 会静默抢走投递；
- 自定义原生代码满足第四节"审计"要求。

### 升级后自检清单（Android）

- `npx cap sync` 后 Gradle 能配置成功（无 `cdvPluginPostBuildExtras`、无 `jcenter()`、无重复插件报错）；
- 跑一次 **release** 构建并实际点一遍主要功能（R8 只在 release 生效）；
- edge-to-edge 下的安全区表现、以及是否还依赖 `--safe-area-inset-*` 变量；
- 若访问局域网设备，确认 `ACCESS_LOCAL_NETWORK` 已声明并在运行时请求。

---

## 十二、常见坑速查

| 症状 | 原因 | 处置 |
| --- | --- | --- |
| Gradle: `Could not get unknown property 'cdvPluginPostBuildExtras'` | 旧工程残留 Cordova 模块引用 | 删 `settings.gradle` / `app/build.gradle` 相关行 |
| Gradle: 配置阶段就失败，提示找不到 `proguard-android.txt` | AGP 9 已移除该文件 | 换 `proguard-android-optimize.txt` |
| 重复插件 / duplicate class | 仍单独 apply `kotlin-android`；或仍显式依赖旧 `core-ktx` | 移除独立 Kotlin 插件；改用 `androidx.core:core:1.19.1` |
| 构建报错提到 `targetSdkVersion` 未定义 | `android.sdk.defaultTargetSdkToCompileSdkIfUnset=false` 残留 | 从 `gradle.properties` 删掉该行 |
| Debug 正常、Release 崩溃 | R8 裁剪了反射/序列化用到的类 | 补 keep 规则，见 "Using R8" |
| iOS 编译报两个入口 | 既保留 `@UIApplicationMain` 又加了 `@main` | 从 `AppDelegate` 删掉旧属性 |
| iOS 旋转后方向锁失效 | 缺 `application(_:supportedInterfaceOrientationsFor:)` 转发 | 补上并 `import Capacitor` |
| 深链在冷启动不触发 | `SceneDelegate` 实现了 URL/activity 方法，抢走 SwiftUI 投递 | 清空 `SceneDelegate`，路由写进 `.onOpenURL` |
| `npx cap migrate` 没删掉 Cordova 行、也没提示 | 行内容与 8.0 模板不完全一致（如 CRLF） | 手工核对 `settings.gradle` 与 `app/build.gradle` |
| `cap run` 参数报错 | `-l / --host / --port / --https` 已移除 | 统一用 `--url <完整地址>` |

---

## 十三、对本仓库（testionic）的具体影响

当前 `package.json`：`@capacitor/core|android|ios ^8.6.0`、`@capacitor/cli ^8.6.0`、`@capacitor/status-bar ^8.0.4`。

已核对的事实：

- **没有安装任何 Cordova 插件**（`package.json` 中无 cordova 相关依赖）→ 可直接享受"Cordova 可选"带来的体积与启动收益；
- **iOS 已是 SPM**（存在 `ios/App/CapApp-SPM/Package.swift`）→ 会走"从 `node_modules/@capacitor/ios` 源码编译"的路径，首次构建变慢是预期行为；
- **Android 仍残留 Cordova 模块引用**：`android/settings.gradle` 第 2–3 行是 `include ':capacitor-cordova-android-plugins'` 与对应 `projectDir`。**不清理会在升级后直接构建失败**（见第三节），这是本项目升级时最需要盯的一处；
- 版本 8.6 已包含 8.5 的 UIScene 前置改动，无需回头补 8.5 的内容。

建议顺序：`npm i -D @capacitor/cli@latest` → `npx cap migrate` → 升级其余包到 9.1.x → 手查 `android/settings.gradle`、`android/app/build.gradle`、`gradle.properties`、`MainActivity` → `npx cap sync` → iOS 按第十一节清单验证 + Android 出一个 release 包验证 R8。
