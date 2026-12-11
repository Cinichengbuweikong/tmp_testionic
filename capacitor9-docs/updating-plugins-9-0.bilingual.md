# 把插件升级到 Capacitor 9.0 / Updating plugins to 9.0

> **原文标题**：Updating plugins to 9.0
> **原文来源**：https://capacitorjs.com/docs/updating/plugins/9-0
> **原始 Markdown**：https://raw.githubusercontent.com/ionic-team/capacitor-docs/main/docs/main/updating/plugins/9-0.md
> **对应版本**：Capacitor Docs v9（main 分支）
> **抓取日期**：2026-12-11
> **阅读约定**：引用块（`>`）内为英文原文，其后紧接的中文为译文；代码、命令、文件名、API 名保持原样不译。

## Breaking changes in code / 代码层面的破坏性变更

### Android / Android 平台

> The `@NativePlugin` annotation and several deprecated permission and activity-result APIs from that era have been removed. For the overall migration pattern, see the [Capacitor 3 plugin migration guide](https://capacitorjs.com/docs/updating/plugins/3-0).

`@NativePlugin` 注解，以及来自那个时代的若干已弃用的权限与 activity-result 相关 API，均已被移除。关于整体的迁移模式，请参阅 [Capacitor 3 插件迁移指南](https://capacitorjs.com/docs/updating/plugins/3-0)。

> | Removed | Replacement |
> | :------ | :---------- |
> | `@NativePlugin` annotation | `@CapacitorPlugin` |
> | `Plugin.saveCall(PluginCall)` | `Bridge.saveCall(PluginCall)` or `PluginCall.setKeepAlive(true)` |
> | `Plugin.getSavedCall()` (no-arg) / `Plugin.savedLastCall` | `Bridge.getSavedCall(String)` |
> | `Plugin.freeSavedCall()` | `PluginCall.release(Bridge)` |
> | `Plugin.hasDefinedPermissions(String[])` | `Plugin.isPermissionDeclared(String)` |
> | `Plugin.hasPermission(String)` | `Plugin.getPermissionState(String)` / `getPermissionStates()`, or `ActivityCompat.checkSelfPermission(Context, String)` |
> | `Plugin.pluginRequestPermission(String, int)` | `Plugin.requestPermissionForAlias(...)` with `@PermissionCallback` |
> | `Plugin.pluginRequestPermissions(String[], int)` | `Plugin.requestPermissionForAliases(...)` with `@PermissionCallback` |
> | `Plugin.pluginRequestAllPermissions()` | `Plugin.requestAllPermissions(PluginCall, String)` with `@PermissionCallback` |
> | `Plugin.startActivityForResult(PluginCall, Intent, int)` | `Plugin.startActivityForResult(PluginCall, Intent, String)` with `@ActivityCallback` |
> | `Bridge.startActivityForPluginWithResult(PluginCall, Intent, int)` | `Plugin.startActivityForResult(PluginCall, Intent, String)` with `@ActivityCallback` |

| 已移除 | 替代方案 |
| :------ | :---------- |
| `@NativePlugin` 注解 | `@CapacitorPlugin` |
| `Plugin.saveCall(PluginCall)` | `Bridge.saveCall(PluginCall)`，或 `PluginCall.setKeepAlive(true)` |
| `Plugin.getSavedCall()`（无参）/ `Plugin.savedLastCall` | `Bridge.getSavedCall(String)` |
| `Plugin.freeSavedCall()` | `PluginCall.release(Bridge)` |
| `Plugin.hasDefinedPermissions(String[])` | `Plugin.isPermissionDeclared(String)` |
| `Plugin.hasPermission(String)` | `Plugin.getPermissionState(String)` / `getPermissionStates()`，或 `ActivityCompat.checkSelfPermission(Context, String)` |
| `Plugin.pluginRequestPermission(String, int)` | 配合 `@PermissionCallback` 使用 `Plugin.requestPermissionForAlias(...)` |
| `Plugin.pluginRequestPermissions(String[], int)` | 配合 `@PermissionCallback` 使用 `Plugin.requestPermissionForAliases(...)` |
| `Plugin.pluginRequestAllPermissions()` | 配合 `@PermissionCallback` 使用 `Plugin.requestAllPermissions(PluginCall, String)` |
| `Plugin.startActivityForResult(PluginCall, Intent, int)` | 配合 `@ActivityCallback` 使用 `Plugin.startActivityForResult(PluginCall, Intent, String)` |
| `Bridge.startActivityForPluginWithResult(PluginCall, Intent, int)` | 配合 `@ActivityCallback` 使用 `Plugin.startActivityForResult(PluginCall, Intent, String)` |

> Capacitor 9 also removes the remaining Java APIs that were deprecated in previous major versions. If your plugin still uses any of them, replace them as follows:

Capacitor 9 还移除了此前几个大版本中已弃用、但仍有残留的那些 Java API。如果你的插件仍在使用其中任何一个，请按如下方式替换：

> | Removed | Replacement |
> | :------ | :---------- |
> | `CapConfig(AssetManager, JSONObject)` constructor | `CapConfig.loadDefault(Context)` to load from `capacitor.config.json`, or `CapConfig.Builder` for embedded use |
> | `CapConfig.getObject(String)`, `getString(...)`, `getBoolean(...)`, `getInt(...)`, `getArray(...)` | The typed getters on `CapConfig` for main config values and the `PluginConfig` accessors for plugin config values |
> | `PluginCall.save()` | `setKeepAlive(true)` |
> | `PluginCall.isSaved()` | `isKeptAlive()` |
> | `PluginCall.hasOption(String)` | Typed accessors (`getString(...)`, `getInt(...)`, etc.) |
> | `PluginCall.isReleased()` | No replacement, released calls are managed by the bridge |
> | `Bridge.CAPACITOR_HTTPS_INTERCEPTOR_START` | `CAPACITOR_HTTP_INTERCEPTOR_START`, all proxied requests are handled by it |
> | `Plugin.getConfigValue(String)` | `getConfig()` and the typed accessors on `PluginConfig` |
> | `MessageHandler(Bridge, WebView, Object)` constructor | `MessageHandler(Bridge, WebView)` |
> | `WebViewLocalServer.PathHandler.getResponseHeaders()` | `buildDefaultResponseHeaders()` |

| 已移除 | 替代方案 |
| :------ | :---------- |
| `CapConfig(AssetManager, JSONObject)` 构造函数 | `CapConfig.loadDefault(Context)`（从 `capacitor.config.json` 加载），或用于嵌入式场景的 `CapConfig.Builder` |
| `CapConfig.getObject(String)`、`getString(...)`、`getBoolean(...)`、`getInt(...)`、`getArray(...)` | `CapConfig` 上用于主配置值的类型化 getter，以及 `PluginConfig` 上用于插件配置值的访问器 |
| `PluginCall.save()` | `setKeepAlive(true)` |
| `PluginCall.isSaved()` | `isKeptAlive()` |
| `PluginCall.hasOption(String)` | 类型化访问器（`getString(...)`、`getInt(...)` 等） |
| `PluginCall.isReleased()` | 无替代方案，已释放的 call 由 bridge 管理 |
| `Bridge.CAPACITOR_HTTPS_INTERCEPTOR_START` | `CAPACITOR_HTTP_INTERCEPTOR_START`，所有经代理的请求都由它处理 |
| `Plugin.getConfigValue(String)` | `getConfig()` 以及 `PluginConfig` 上的类型化访问器 |
| `MessageHandler(Bridge, WebView, Object)` 构造函数 | `MessageHandler(Bridge, WebView)` |
| `WebViewLocalServer.PathHandler.getResponseHeaders()` | `buildDefaultResponseHeaders()` |

### iOS / iOS 平台

> Capacitor 9 removes the Swift and Objective-C APIs that were deprecated in previous major versions. If your plugin still uses any of them, replace them as follows.

Capacitor 9 移除了此前几个大版本中已弃用的 Swift 与 Objective-C API。如果你的插件仍在使用其中任何一个，请按如下方式替换。

#### `CAPBridge` compatibility class removed / `CAPBridge` 兼容类已移除

> The `CAPBridge` class was a compatibility shim and has been removed entirely. Use the replacements below:

`CAPBridge` 类是一个兼容性垫片（shim），现已被彻底移除。请使用下面的替代方案：

> | Removed | Replacement |
> | :------ | :---------- |
> | `CAPBridge.statusBarTappedNotification` | `Notification.Name.capacitorStatusBarTapped` |
> | `CAPBridge.getLastUrl()` | `ApplicationDelegateProxy.shared.lastURL` |
> | `CAPBridge.handleOpenUrl(_:_:)` | `ApplicationDelegateProxy.shared.application(_:open:options:)` |
> | `CAPBridge.handleContinueActivity(_:_:)` | `ApplicationDelegateProxy.shared.application(_:continue:restorationHandler:)` |
> | `CAPBridge.handleAppBecameActive(_:)` | No longer needed, it was a no-op |

| 已移除 | 替代方案 |
| :------ | :---------- |
| `CAPBridge.statusBarTappedNotification` | `Notification.Name.capacitorStatusBarTapped` |
| `CAPBridge.getLastUrl()` | `ApplicationDelegateProxy.shared.lastURL` |
| `CAPBridge.handleOpenUrl(_:_:)` | `ApplicationDelegateProxy.shared.application(_:open:options:)` |
| `CAPBridge.handleContinueActivity(_:_:)` | `ApplicationDelegateProxy.shared.application(_:continue:restorationHandler:)` |
| `CAPBridge.handleAppBecameActive(_:)` | 不再需要，它原本就是一个空操作 |

#### Bridge (`CAPBridgeProtocol`) methods removed / Bridge（`CAPBridgeProtocol`）方法已移除

> | Removed | Replacement |
> | :------ | :---------- |
> | `getWebView()` | `webView` property |
> | `isSimulator()` | `isSimEnvironment` property |
> | `isDevMode()` | `isDevEnvironment` property |
> | `getStatusBarVisible()` / `setStatusBarVisible(_:)` | `statusBarVisible` property |
> | `getStatusBarStyle()` / `setStatusBarStyle(_:)` | `statusBarStyle` property |
> | `setStatusBarAnimation(_:)` | `statusBarAnimation` property |
> | `getUserInterfaceStyle()` | `userInterfaceStyle` property |
> | `getLocalUrl()` | `config.localURL` |
> | `getSavedCall(_:)` | `savedCall(withID:)` |
> | `releaseCall(callbackId:)` | `releaseCall(withID:)` |
> | `presentVC(_:animated:completion:)` | `viewController?.present(_:animated:completion:)` |
> | `dismissVC(animated:completion:)` | `viewController?.dismiss(animated:completion:)` |
> | `modulePrint(_:_:)` | `CAPLog.print(_:)` |

| 已移除 | 替代方案 |
| :------ | :---------- |
| `getWebView()` | `webView` 属性 |
| `isSimulator()` | `isSimEnvironment` 属性 |
| `isDevMode()` | `isDevEnvironment` 属性 |
| `getStatusBarVisible()` / `setStatusBarVisible(_:)` | `statusBarVisible` 属性 |
| `getStatusBarStyle()` / `setStatusBarStyle(_:)` | `statusBarStyle` 属性 |
| `setStatusBarAnimation(_:)` | `statusBarAnimation` 属性 |
| `getUserInterfaceStyle()` | `userInterfaceStyle` 属性 |
| `getLocalUrl()` | `config.localURL` |
| `getSavedCall(_:)` | `savedCall(withID:)` |
| `releaseCall(callbackId:)` | `releaseCall(withID:)` |
| `presentVC(_:animated:completion:)` | `viewController?.present(_:animated:completion:)` |
| `dismissVC(animated:completion:)` | `viewController?.dismiss(animated:completion:)` |
| `modulePrint(_:_:)` | `CAPLog.print(_:)` |

#### Other removals / 其他移除项

> | Removed | Replacement |
> | :------ | :---------- |
> | `CAPNotifications` enum | `Notification.Name.capacitor*` constants (e.g. `Notification.Name.capacitorOpenURL`) |
> | `PluginCallErrorData`, `PluginResultData` and `JSResultBody` typealiases | `PluginCallResultData` |
> | `CAPPluginCall.hasOption(_:)` | Typed accessors (`getString(_:)`, `getInt(_:)`, etc.) |
> | `JSDate.toString(_:)` | No longer needed, dates are mapped to strings during serialization |
> | `InstanceConfiguration.getPluginConfigValue(_:_:)` | `getPluginConfig(_:)` |
> | `InstanceConfiguration.getValue(_:)` / `getString(_:)` | Direct property accessors on `InstanceConfiguration` |
> | `CAPPlugin.getConfigValue(_:)` | `getConfig()` and the typed accessors on `PluginConfig` |
> | `CAPFileManager.getPortablePath(host:uri:)` | `portablePath(fromLocalURL:)` on the bridge |
> | `CapacitorBridge` initializer taking `cordovaConfiguration` | The initializer without the `cordovaConfiguration` parameter |
> | `CapacitorBridge.httpsInterceptorStartIdentifier` | `httpInterceptorStartIdentifier`, all proxied requests are handled by it |
> | `CapacitorUrlRequest.setRequestHeaders([String: String])` | `setRequestHeaders([String: Any])`. Note: the replacement sets header values instead of appending them, so repeated keys overwrite the previous value |

| 已移除 | 替代方案 |
| :------ | :---------- |
| `CAPNotifications` 枚举 | `Notification.Name.capacitor*` 常量（例如 `Notification.Name.capacitorOpenURL`） |
| `PluginCallErrorData`、`PluginResultData` 与 `JSResultBody` 类型别名 | `PluginCallResultData` |
| `CAPPluginCall.hasOption(_:)` | 类型化访问器（`getString(_:)`、`getInt(_:)` 等） |
| `JSDate.toString(_:)` | 不再需要，日期在序列化过程中会被映射为字符串 |
| `InstanceConfiguration.getPluginConfigValue(_:_:)` | `getPluginConfig(_:)` |
| `InstanceConfiguration.getValue(_:)` / `getString(_:)` | `InstanceConfiguration` 上直接访问属性 |
| `CAPPlugin.getConfigValue(_:)` | `getConfig()` 以及 `PluginConfig` 上的类型化访问器 |
| `CAPFileManager.getPortablePath(host:uri:)` | bridge 上的 `portablePath(fromLocalURL:)` |
| 接收 `cordovaConfiguration` 参数的 `CapacitorBridge` 初始化方法 | 不带 `cordovaConfiguration` 参数的那个初始化方法 |
| `CapacitorBridge.httpsInterceptorStartIdentifier` | `httpInterceptorStartIdentifier`，所有经代理的请求都由它处理 |
| `CapacitorUrlRequest.setRequestHeaders([String: String])` | `setRequestHeaders([String: Any])`。注意：替代方法设置的是 header 值而不是追加，因此重复的键会覆盖先前的值 |

## Updating Capacitor to 9.0 in your plugin / 在你的插件中把 Capacitor 升级到 9.0

> This guide covers plugin-author changes. If you're updating an app, see [Updating to 9.0](https://capacitorjs.com/docs/updating/9-0) instead.

> 📌 **注意**：本指南涵盖的是插件作者相关的变更。如果你要升级的是一个应用，请改看 [升级到 9.0](https://capacitorjs.com/docs/updating/9-0)。

### Using @capacitor/plugin-migration-v8-to-v9 / 使用 @capacitor/plugin-migration-v8-to-v9

> From the plugin folder, run `npx @capacitor/plugin-migration-v8-to-v9@latest` and it will perform most of the file changes automatically.

在插件目录下运行 `npx @capacitor/plugin-migration-v8-to-v9@latest`，它会自动完成大部分文件改动。

### Updating the files manually / 手动更新文件

#### Updating Capacitor dependencies / 更新 Capacitor 依赖

> Update `@capacitor/cli`, `@capacitor/core`, `@capacitor/android` and `@capacitor/ios` in devDependencies to `>=9.0.0`.
> Update `@capacitor/core` in peerDependencies to `>=9.0.0`

把 devDependencies 中的 `@capacitor/cli`、`@capacitor/core`、`@capacitor/android` 和 `@capacitor/ios` 更新为 `>=9.0.0`。
把 peerDependencies 中的 `@capacitor/core` 更新为 `>=9.0.0`

#### Cordova support is now optional / Cordova 支持现为可选

> Capacitor's Cordova compatibility layer is now only wired into a consuming app when that app actually has a Cordova plugin installed, on both Android and iOS. If your plugin's own native code directly references symbols from Capacitor's Cordova compatibility layer (for example `com.getcapacitor.cordova.CordovaPlugin` on Android), be aware that layer may not be present in a consuming app that has no Cordova plugins. There is currently no configuration option to force it to be included.

Capacitor 的 Cordova 兼容层现在只有在宿主应用确实安装了某个 Cordova 插件时，才会被接入该应用，Android 与 iOS 两端都是如此。如果你自己插件的原生代码直接引用了 Capacitor 的 Cordova 兼容层中的符号（例如 Android 上的 `com.getcapacitor.cordova.CordovaPlugin`），请注意：在一个没有安装任何 Cordova 插件的宿主应用中，该兼容层可能并不存在。目前还没有可以强制把它包含进来的配置项。

> If your plugin is SPM compatible, also remove the unconditional `Cordova` product dependency from your `Package.swift` — it's no longer guaranteed to be present in every consumer:

如果你的插件兼容 SPM，还要从 `Package.swift` 中移除那个无条件的 `Cordova` 产品依赖 —— 它已不再保证在每个使用方中都存在：

```diff
    dependencies: [
        .product(name: "Capacitor", package: "capacitor-swift-pm"),
-       .product(name: "Cordova", package: "capacitor-swift-pm"),
    ]
```

#### Clean up gradle.properties / 清理 gradle.properties

> AGP 9 changed the defaults of several `gradle.properties` flags, and the AGP Upgrade Assistant writes them back explicitly so your build keeps the AGP 8 behavior. A Capacitor plugin needs none of them: most are deprecated and will be removed in AGP 10, and a couple actively break a Capacitor 9 build (`android.builtInKotlin=false` turns off the Kotlin support that AGP 9 now bundles, and `android.sdk.defaultTargetSdkToCompileSdkIfUnset=false` stops AGP from inferring `targetSdkVersion`). Remove them:

AGP 9 改变了若干 `gradle.properties` 开关的默认值，而 AGP 升级助手（AGP Upgrade Assistant）会把这些开关显式写回文件，以便你的构建保持 AGP 8 的行为。Capacitor 插件完全不需要它们：其中大多数已弃用，并将在 AGP 10 中被移除，还有几个会直接破坏 Capacitor 9 的构建（`android.builtInKotlin=false` 会关闭 AGP 9 现在自带的 Kotlin 支持，`android.sdk.defaultTargetSdkToCompileSdkIfUnset=false` 会阻止 AGP 推断 `targetSdkVersion`）。请删除它们：

```diff
# gradle.properties

- android.defaults.buildfeatures.resvalues=true
- android.sdk.defaultTargetSdkToCompileSdkIfUnset=false
- android.enableAppCompileTimeRClass=false
- android.usesSdkInManifest.disallowed=false
- android.uniquePackageNames=false
- android.dependency.useConstraints=true
- android.r8.strictFullModeForKeepRules=false
- android.r8.optimizedResourceShrinking=false
- android.builtInKotlin=false
- android.newDsl=false
```

#### Call `hasProperty()` on `rootProject` / 在 `rootProject` 上调用 `hasProperty()`

> Gradle 9 deprecates looking up a property in a parent project, and Gradle 10 turns it into an error. The variable lookups in a plugin's `build.gradle` call `hasProperty()` on the plugin's own project, which only finds the value because Gradle falls back to the app's root project, where `variables.gradle` defines it. An app that sets these variables gets a warning like this for each one:

Gradle 9 已弃用在父项目中查找属性，Gradle 10 则会把它变成错误。插件 `build.gradle` 中的变量查找是在插件自己的 project 上调用 `hasProperty()` 的，之所以能找到值，只是因为 Gradle 会回退到应用的根 project —— 也就是 `variables.gradle` 定义该值的地方。设置了这些变量的应用，对每一个变量都会收到类似下面这样的警告：

```
Implicit lookup of properties in parent projects has been deprecated. This will fail with an error in Gradle 10. Property 'minSdkVersion' was not declared in project ':your-plugin' and was resolved from root project 'android'. This lookup was initiated by 'hasProperty()'.
```

> Call `hasProperty()` on `rootProject` instead, which is where the value is read from anyway. Do this for every variable lookup in `build.gradle`:

改为在 `rootProject` 上调用 `hasProperty()`，毕竟值本来就是从那里读取的。请对 `build.gradle` 中的每一处变量查找都这样做：

```diff
ext {
-   junitVersion = project.hasProperty('junitVersion') ? rootProject.ext.junitVersion : '4.13.2'
+   junitVersion = rootProject.hasProperty('junitVersion') ? rootProject.ext.junitVersion : '4.13.2'
}

android {
-   compileSdk = project.hasProperty('compileSdkVersion') ? rootProject.ext.compileSdkVersion : 36
+   compileSdk = rootProject.hasProperty('compileSdkVersion') ? rootProject.ext.compileSdkVersion : 36
    defaultConfig {
-       minSdkVersion project.hasProperty('minSdkVersion') ? rootProject.ext.minSdkVersion : 24
+       minSdkVersion rootProject.hasProperty('minSdkVersion') ? rootProject.ext.minSdkVersion : 24
    }
}
```

> The snippets in the rest of this guide already use the `rootProject` form.

本指南其余部分中的代码片段已经采用了 `rootProject` 形式。

#### Update Android Plugin Variables / 更新 Android 插件变量

> In your `build.gradle` file, update the following package versions:

在你的 `build.gradle` 文件中，更新以下包的版本：

```diff
ext {
    // Note: Some of the following dependencies are optional - only add/update the ones your plugin actually uses.
    // If you use any of these dependencies, update them to the versions shown below.
    junitVersion = rootProject.hasProperty('junitVersion') ? rootProject.ext.junitVersion : '4.13.2'
-   androidxAppCompatVersion = rootProject.hasProperty('androidxAppCompatVersion') ? rootProject.ext.androidxAppCompatVersion : '1.7.1'
+   androidxAppCompatVersion = rootProject.hasProperty('androidxAppCompatVersion') ? rootProject.ext.androidxAppCompatVersion : '1.8.0'
    androidxJunitVersion = rootProject.hasProperty('androidxJunitVersion') ? rootProject.ext.androidxJunitVersion : '1.3.0'
    androidxEspressoCoreVersion = rootProject.hasProperty('androidxEspressoCoreVersion') ? rootProject.ext.androidxEspressoCoreVersion : '3.7.0'
-   androidxActivityVersion = rootProject.hasProperty('androidxActivityVersion') ? rootProject.ext.androidxActivityVersion : '1.11.0'
+   androidxActivityVersion = rootProject.hasProperty('androidxActivityVersion') ? rootProject.ext.androidxActivityVersion : '1.13.0'
    androidxCoordinatorLayoutVersion = rootProject.hasProperty('androidxCoordinatorLayoutVersion') ? rootProject.ext.androidxCoordinatorLayoutVersion : '1.3.0'
-   androidxCoreVersion = rootProject.hasProperty('androidxCoreVersion') ? rootProject.ext.androidxCoreVersion : '1.17.0'
+   androidxCoreVersion = rootProject.hasProperty('androidxCoreVersion') ? rootProject.ext.androidxCoreVersion : '1.19.1'
    androidxFragmentVersion = rootProject.hasProperty('androidxFragmentVersion') ? rootProject.ext.androidxFragmentVersion : '1.8.9'
    firebaseMessagingVersion = rootProject.hasProperty('firebaseMessagingVersion') ? rootProject.ext.firebaseMessagingVersion : '25.0.1'
-   playServicesLocationVersion = rootProject.hasProperty('playServicesLocationVersion') ? rootProject.ext.playServicesLocationVersion : '21.3.0'
+   playServicesLocationVersion = rootProject.hasProperty('playServicesLocationVersion') ? rootProject.ext.playServicesLocationVersion : '21.4.0'
-   androidxBrowserVersion = rootProject.hasProperty('androidxBrowserVersion') ? rootProject.ext.androidxBrowserVersion : '1.9.0'
+   androidxBrowserVersion = rootProject.hasProperty('androidxBrowserVersion') ? rootProject.ext.androidxBrowserVersion : '1.10.0'
-   androidxMaterialVersion = rootProject.hasProperty('androidxMaterialVersion') ? rootProject.ext.androidxMaterialVersion : '1.13.0'
+   androidxMaterialVersion = rootProject.hasProperty('androidxMaterialVersion') ? rootProject.ext.androidxMaterialVersion : '1.14.0'
-   androidxExifInterfaceVersion = rootProject.hasProperty('androidxExifInterfaceVersion') ? rootProject.ext.androidxExifInterfaceVersion : '1.4.1'
+   androidxExifInterfaceVersion = rootProject.hasProperty('androidxExifInterfaceVersion') ? rootProject.ext.androidxExifInterfaceVersion : '1.4.2'
    coreSplashScreenVersion = rootProject.hasProperty('coreSplashScreenVersion') ? rootProject.ext.coreSplashScreenVersion : '1.2.0'
-   androidxWebkitVersion = rootProject.hasProperty('androidxWebkitVersion') ? rootProject.ext.androidxWebkitVersion : '1.14.0'
+   androidxWebkitVersion = rootProject.hasProperty('androidxWebkitVersion') ? rootProject.ext.androidxWebkitVersion : '1.16.0'
-   googleMapsPlayServicesVersion = rootProject.hasProperty('googleMapsPlayServicesVersion') ? rootProject.ext.googleMapsPlayServicesVersion : '19.2.0'
+   googleMapsPlayServicesVersion = rootProject.hasProperty('googleMapsPlayServicesVersion') ? rootProject.ext.googleMapsPlayServicesVersion : '20.1.0'
-   googleMapsUtilsVersion = rootProject.hasProperty('googleMapsUtilsVersion') ? rootProject.ext.googleMapsUtilsVersion : '3.19.1'
+   googleMapsUtilsVersion = rootProject.hasProperty('googleMapsUtilsVersion') ? rootProject.ext.googleMapsUtilsVersion : '5.0.0'
-   googleMapsKtxVersion = rootProject.hasProperty('googleMapsKtxVersion') ? rootProject.ext.googleMapsKtxVersion : '5.2.1'
-   googleMapsUtilsKtxVersion = rootProject.hasProperty('googleMapsUtilsKtxVersion') ? rootProject.ext.googleMapsUtilsKtxVersion : '5.2.1'
+   googleMapsKtxVersion = rootProject.hasProperty('googleMapsKtxVersion') ? rootProject.ext.googleMapsKtxVersion : '6.0.1'
+   googleMapsUtilsKtxVersion = rootProject.hasProperty('googleMapsUtilsKtxVersion') ? rootProject.ext.googleMapsUtilsKtxVersion : '6.0.1'
-   kotlinxCoroutinesVersion = rootProject.hasProperty('kotlinxCoroutinesVersion') ? rootProject.ext.kotlinxCoroutinesVersion : '1.10.2'
+   kotlinxCoroutinesVersion = rootProject.hasProperty('kotlinxCoroutinesVersion') ? rootProject.ext.kotlinxCoroutinesVersion : '1.11.0'
}
```

代码块开头的两行英文注释意为：其中部分依赖是可选的，只需添加/更新你的插件实际用到的那些；如果你用到了这些依赖，请更新为下面给出的版本。

> `googleMapsUtilsVersion` 5.0.0 includes upstream breaking changes to the Google Maps Utils API; check your usage against the [Google Maps Android Utility Library release notes](https://github.com/googlemaps/android-maps-utils/releases) if your plugin depends on it directly.

`googleMapsUtilsVersion` 5.0.0 包含 Google Maps Utils API 上游的破坏性变更；如果你的插件直接依赖它，请对照 [Google Maps Android Utility Library 发行说明](https://github.com/googlemaps/android-maps-utils/releases) 检查你的用法。

#### Migrate core-ktx to core / 从 core-ktx 迁移到 core

> `androidx.core:core` 1.19.1 merges every extension function previously shipped in `core-ktx` into `core` itself, turning `core-ktx` into an empty compatibility artifact. Drop the separate `androidxCoreKTXVersion` variable (reuse `androidxCoreVersion` instead) and depend on `core` rather than `core-ktx`:

`androidx.core:core` 1.19.1 把此前随 `core-ktx` 提供的所有扩展函数都合并进了 `core` 本身，使 `core-ktx` 变成一个空的兼容产物。请去掉单独的 `androidxCoreKTXVersion` 变量（改为复用 `androidxCoreVersion`），并依赖 `core` 而不是 `core-ktx`：

```diff
dependencies {
-   implementation "androidx.core:core-ktx:$androidxCoreVersion"
+   implementation "androidx.core:core:$androidxCoreVersion"
}
```

#### Remove targetSdkVersion, update minSdk/compileSdk / 移除 targetSdkVersion，更新 minSdk/compileSdk

> AGP 9 infers `targetSdkVersion` from `compileSdkVersion` when it isn't set, and on a library module (which is what your plugin's `android/build.gradle` is) `targetSdkVersion` has no runtime effect anyway, so drop it entirely:

在不设置的情况下，AGP 9 会从 `compileSdkVersion` 推断 `targetSdkVersion`；而且在 library 模块（你插件的 `android/build.gradle` 正是一个 library 模块）上，`targetSdkVersion` 本来就没有运行时效果，所以干脆把它完全去掉：

```diff
# build.gradle

android {
-    compileSdk rootProject.hasProperty('compileSdkVersion') ? rootProject.ext.compileSdkVersion : 36
+    compileSdk = rootProject.hasProperty('compileSdkVersion') ? rootProject.ext.compileSdkVersion : 37
    defaultConfig {
-        minSdkVersion rootProject.hasProperty('minSdkVersion') ? rootProject.ext.minSdkVersion : 24
+        minSdkVersion = rootProject.hasProperty('minSdkVersion') ? rootProject.ext.minSdkVersion : 26
-        targetSdkVersion rootProject.hasProperty('targetSdkVersion') ? rootProject.ext.targetSdkVersion : 36
    }
}
```

#### Rename the default ProGuard file / 重命名默认的 ProGuard 文件

> AGP 9 removed `proguard-android.txt` — any `build.gradle` that still references it fails at Gradle configuration time, even with `minifyEnabled false`. Most official plugins already switched to `proguard-android-optimize.txt` in Capacitor 8, but if yours (or a fork of one) hasn't yet:

AGP 9 移除了 `proguard-android.txt` —— 任何仍引用它的 `build.gradle` 都会在 Gradle 配置阶段失败，即使设置了 `minifyEnabled false` 也一样。大多数官方插件在 Capacitor 8 时就已经改用 `proguard-android-optimize.txt`，但如果你的插件（或它的某个 fork）还没有改：

```diff
buildTypes {
    release {
        minifyEnabled false
-       proguardFiles getDefaultProguardFile('proguard-android.txt'), 'proguard-rules.pro'
+       proguardFiles getDefaultProguardFile('proguard-android-optimize.txt'), 'proguard-rules.pro'
    }
}
```

#### Check your plugin with R8 / 用 R8 检查你的插件

> Capacitor 9 apps run R8 in release builds by default, so plugin code that R8 can't see being used breaks in release. Check your plugin for:

Capacitor 9 应用在 release 构建中默认会运行 R8，因此 R8 看不到被使用的插件代码会在 release 中出问题。请检查你的插件是否存在以下情况：

> - Classes or methods looked up by name, or created or called from native code (JNI)
> - Gson models without `@SerializedName`, Gson below 2.11, or library classes like `kotlin.Pair` serialized to JSON
> - Dependencies that reference classes your plugin doesn't include, which fail the app's release build with "Missing classes". Add the `-dontwarn` lines R8 lists in the app's `build/outputs/mapping/release/missing_rules.txt`.
> - Room below 2.7, WorkManager below 2.10, or firebase-components below 18.0.1, which need the rules in [Libraries with old keep rules](https://capacitorjs.com/docs/android/troubleshooting#libraries-with-old-keep-rules)

- 通过名称查找的类或方法，或由原生代码（JNI）创建或调用的类或方法
- 没有 `@SerializedName` 的 Gson 模型、低于 2.11 的 Gson，或被序列化为 JSON 的 `kotlin.Pair` 这类库中的类
- 引用了你的插件并未包含的类的依赖，它们会让应用的 release 构建失败并报 "Missing classes"。请把 R8 在应用的 `build/outputs/mapping/release/missing_rules.txt` 中列出的 `-dontwarn` 行加进去。
- 低于 2.7 的 Room、低于 2.10 的 WorkManager，或低于 18.0.1 的 firebase-components，它们需要 [拥有旧 keep 规则的库](https://capacitorjs.com/docs/android/troubleshooting#libraries-with-old-keep-rules) 中给出的规则

> Put the rules in `android/proguard-rules.pro` and ship that file to apps. `@capacitor/plugin-migration-v8-to-v9` does this for you when the file exists:

把规则放进 `android/proguard-rules.pro`，并把该文件随插件一起发布给应用。当该文件存在时，`@capacitor/plugin-migration-v8-to-v9` 会替你完成这一步：

```diff
// android/build.gradle
defaultConfig {
+   consumerProguardFiles "proguard-rules.pro"
}
```

```diff
// package.json
"files": [
+   "android/proguard-rules.pro",
```

> Keep the rules narrow, since they apply to every app that uses your plugin, and leave out global options like `-dontobfuscate`, which fail the app's build under AGP 9. To test, build your example app's release with `minifyEnabled true`, call each plugin method, and check it behaves as in a debug build.

规则要写得尽量窄，因为它们会作用于每一个使用你插件的应用；同时不要写 `-dontobfuscate` 这类全局选项，它们会让应用在 AGP 9 下构建失败。测试方法：用 `minifyEnabled true` 构建你示例应用的 release 版本，逐个调用插件方法，检查其行为是否与 debug 构建中一致。

#### Remove the standalone Kotlin plugin / 移除独立的 Kotlin 插件

> AGP 9 bundles the Kotlin Gradle Plugin natively (Kotlin `2.2.10`) instead of requiring it to be applied separately. If your plugin still applies `kotlin-android` (or `org.jetbrains.kotlin.android`) and declares its own `kotlin_version`/`kotlin-stdlib`/`kotlin-gradle-plugin`, remove them, otherwise you'll hit a duplicate-plugin build failure:

AGP 9 原生内置了 Kotlin Gradle Plugin（Kotlin `2.2.10`），不再要求单独应用它。如果你的插件仍在应用 `kotlin-android`（或 `org.jetbrains.kotlin.android`），并声明了自己的 `kotlin_version`/`kotlin-stdlib`/`kotlin-gradle-plugin`，请把它们移除，否则你会遇到重复插件构建失败（duplicate-plugin build failure）：

```diff
buildscript {
-   ext.kotlin_version = rootProject.hasProperty("kotlin_version") ? rootProject.ext.kotlin_version : '2.2.20'
    repositories {
        google()
        mavenCentral()
    }
    dependencies {
        classpath 'com.android.tools.build:gradle:9.4.1'
-       classpath "org.jetbrains.kotlin:kotlin-gradle-plugin:$kotlin_version"
    }
}
-apply plugin: 'kotlin-android'

dependencies {
-   implementation "org.jetbrains.kotlin:kotlin-stdlib:$kotlin_version"
}
```

#### Give your plugin a unique Android namespace / 为你的插件设置唯一的 Android 命名空间

> AGP 9 defaults `android.uniquePackageNames` to `true`: if your plugin's Android `namespace` collides with another library module in the same app, the build now fails instead of silently working. The most common cause is a leftover scaffold default (`create-capacitor-plugin` pre-fills the `namespace` prompt with `com.mycompany.plugins.example`, and pressing Enter accepts it). A fork that kept the original plugin's namespace unchanged can cause the same failure. Make sure your `namespace` in `build.gradle` is unique to your plugin.

AGP 9 把 `android.uniquePackageNames` 的默认值设为 `true`：如果你插件的 Android `namespace` 与同一应用中的另一个 library 模块冲突，构建现在会直接失败，而不是悄悄通过。最常见的原因是脚手架遗留的默认值（`create-capacitor-plugin` 会把 `namespace` 提示预填为 `com.mycompany.plugins.example`，直接按回车就会接受它）。某个 fork 如果沿用了原插件的命名空间而不做修改，也会导致同样的失败。请确保 `build.gradle` 中的 `namespace` 是你的插件独有的。

#### Remove jcenter() / 移除 jcenter()

> Gradle 9 fully removes the `jcenter()` repository helper (redirected to Maven Central since 2024). Any `build.gradle` that still calls it fails at Gradle configuration time:

Gradle 9 彻底移除了 `jcenter()` 这个仓库辅助方法（自 2024 年起它已被重定向到 Maven Central）。任何仍调用它的 `build.gradle` 都会在 Gradle 配置阶段失败：

```diff
repositories {
    google()
-   jcenter()
+   mavenCentral()
}
```

#### Update gradle plugin to 9.4.1 / 将 gradle 插件更新到 9.4.1

```diff
    dependencies {
-       classpath 'com.android.tools.build:gradle:8.13.0'
+       classpath 'com.android.tools.build:gradle:9.4.1'
    }
```

#### Update gradle wrapper to 9.8.2 / 将 gradle wrapper 更新到 9.8.2

```diff
# gradle-wrapper.properties

distributionBase=GRADLE_USER_HOME
distributionPath=wrapper/dists
- distributionUrl=https\://services.gradle.org/distributions/gradle-8.14.3-all.zip
+ distributionUrl=https\://services.gradle.org/distributions/gradle-9.8.2-all.zip
zipStoreBase=GRADLE_USER_HOME
zipStorePath=wrapper/dists
```

#### Update google services plugin / 更新 google services 插件

```diff
# build.gradle

    dependencies {
        classpath 'com.android.tools.build:gradle:9.4.1'
-       classpath 'com.google.gms:google-services:4.4.4'
+       classpath 'com.google.gms:google-services:4.5.0'
```

#### Raise iOS Deployment Target to 16 / 将 iOS 部署目标提升到 16

> If your plugin observes app lifecycle or URL-opening notifications, also check it against the iOS UIScene lifecycle adopted in Capacitor 8.5 — see [Audit your custom code and plugins](https://capacitorjs.com/docs/updating/8-5#audit-your-custom-code-and-plugins).

如果你的插件会监听应用生命周期或 URL 打开通知，还要对照 Capacitor 8.5 采用的 iOS UIScene 生命周期对它做检查 —— 参见 [审查你的自定义代码和插件](https://capacitorjs.com/docs/updating/8-5#audit-your-custom-code-and-plugins)。

> Update your plugin's `.podspec` file:

更新你插件的 `.podspec` 文件：

```diff
-  s.ios.deployment_target = '15.0'
+  s.ios.deployment_target = '16.0'
```

##### SPM compatible plugins / 兼容 SPM 的插件

> Update `Package.swift` file:

更新 `Package.swift` 文件：

```diff
-    platforms: [.iOS(.v15)],
+    platforms: [.iOS(.v16)],
```

##### Plugins with old structure / 使用旧结构的插件

> Do the following for your Xcode project: select the **Project** within the project editor and open the **Build Settings** tab. Under the **Deployment** section, change **iOS Deployment Target** to **iOS 16.0**. Repeat the same steps for any app **Targets**.

对你的 Xcode 项目执行以下操作：在项目编辑器中选中 **Project**，打开 **Build Settings** 标签页。在 **Deployment** 一节下，把 **iOS Deployment Target** 改为 **iOS 16.0**。对任何应用 **Targets** 重复同样的步骤。

> Then, open `ios/Podfile` and update the iOS version to 16.0:

然后，打开 `ios/Podfile`，把 iOS 版本更新为 16.0：

```diff
-platform :ios, '15.0'
+platform :ios, '16.0'
```

#### Update Capacitor SPM dependency / 更新 Capacitor SPM 依赖

> In SPM compatible plugins, update `Package.swift` file to point at Capacitor 9. Point to the Capacitor GitHub repository since now it's a source based package:

在兼容 SPM 的插件中，更新 `Package.swift` 文件使其指向 Capacitor 9。请指向 Capacitor 的 GitHub 仓库，因为它现在是一个基于源码的包：

```diff
    dependencies: [
-        .package(url: "https://github.com/ionic-team/capacitor-swift-pm.git", from: "8.0.0")
+        .package(url: "https://github.com/ionic-team/capacitor.git", from: "9.0.0")
    ],
```

> Then update the product package name:

然后更新 product 包名：

```diff
    dependencies: [
-        .product(name: "Capacitor", package: "capacitor-swift-pm")
+        .product(name: "Capacitor", package: "capacitor")
    ],
```
