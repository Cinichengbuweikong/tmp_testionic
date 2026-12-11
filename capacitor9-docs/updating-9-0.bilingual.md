# 升级到 Capacitor 9.0 / Updating to Capacitor 9.0

> **原文标题**：Updating from Capacitor 8 to Capacitor 9
> **原文来源**：https://capacitorjs.com/docs/updating/9-0
> **原始 Markdown**：https://raw.githubusercontent.com/ionic-team/capacitor-docs/main/docs/main/updating/9-0.md
> **对应版本**：Capacitor Docs v9（main 分支）
> **抓取日期**：2026-12-11
> **阅读约定**：引用块（`>`）内为英文原文，其后紧接的中文为译文；代码块、命令、文件名、API 名保持原样不译。

---

> In this guide, you'll find steps to update your project to the current Capacitor 9 version as well as a list of breaking changes for our official plugins.

本指南列出将项目升级到当前 Capacitor 9 版本所需的步骤，以及我们官方插件的破坏性变更清单。

> This guide covers app-level changes. If you maintain a Capacitor plugin, see [Updating plugins to 9.0](https://capacitorjs.com/docs/updating/plugins/9-0) instead.

> 📌 **注意**：本指南涵盖应用层面的变更。如果你维护 Capacitor 插件，请改为参阅 [Updating plugins to 9.0](https://capacitorjs.com/docs/updating/plugins/9-0)。

## Cordova support is now optional / Cordova 支持现在是可选的

> Capacitor's Cordova compatibility layer is now only included in your app when your project actually has a Cordova plugin installed. Previously, the native Cordova runtime (the Cordova framework and the Cordova plugins module on Android, and the `CapacitorCordova` CocoaPods pod / `Cordova` SPM product on iOS) was always bundled into every app, whether or not it used any Cordova plugins.

Capacitor 的 Cordova 兼容层现在只有在你项目确实安装了 Cordova 插件时才会包含进你的应用。此前，原生 Cordova 运行时（Android 上的 Cordova framework 和 Cordova plugins 模块，以及 iOS 上的 `CapacitorCordova` CocoaPods pod / `Cordova` SPM product）总是被捆绑进每一个应用，无论它是否使用了任何 Cordova 插件。

> Running `npx cap sync` (or `update`) now detects whether any installed plugin is a Cordova plugin and only wires in the Cordova runtime when one is found. If your project has no Cordova plugins, you'll notice:

现在运行 `npx cap sync`（或 `update`）会检测已安装的插件中是否有 Cordova 插件，并且只有在找到时才接入 Cordova 运行时。如果你的项目没有任何 Cordova 插件，你会注意到：

> - On Android, the Cordova runtime moved out of `capacitor-android` into a separate `capacitor-cordova-android` module. The generated `capacitor.settings.gradle` and `app/capacitor.build.gradle` include it, and the `capacitor-cordova-android-plugins` module, only when the Cordova runtime is needed.
> - On iOS, `CapacitorCordova` is no longer added to your `Podfile` or `Package.swift`.

- 在 Android 上，Cordova 运行时已从 `capacitor-android` 移出，放入独立的 `capacitor-cordova-android` 模块。生成的 `capacitor.settings.gradle` 和 `app/capacitor.build.gradle` 只有在需要 Cordova 运行时的时候，才会引入它以及 `capacitor-cordova-android-plugins` 模块。
- 在 iOS 上，`CapacitorCordova` 不再被添加到你的 `Podfile` 或 `Package.swift` 中。

> If your app's native code (or a plugin you maintain) directly references symbols from Capacitor's Cordova compatibility layer — for example `com.getcapacitor.cordova.CordovaPlugin` on Android, or anything from the `CapacitorCordova` pod/product on iOS — without having an actual Cordova plugin installed, those references will fail to resolve after upgrading. To keep the layer, set [`forceCordovaInclusion`](https://capacitorjs.com/docs/reference/config) to `true` in your Capacitor config, which wires in the Cordova runtime on both platforms even with no Cordova plugin installed. Otherwise, remove the direct reference.

如果你应用的原生代码（或你维护的插件）在没有安装任何真实 Cordova 插件的情况下，直接引用了 Capacitor Cordova 兼容层中的符号——例如 Android 上的 `com.getcapacitor.cordova.CordovaPlugin`，或 iOS 上 `CapacitorCordova` pod/product 中的任何内容——那么升级之后这些引用将无法解析。要保留该兼容层，请在 Capacitor 配置中将 [`forceCordovaInclusion`](https://capacitorjs.com/docs/reference/config) 设为 `true`，这样即使没有安装 Cordova 插件，也会在两个平台上接入 Cordova 运行时。否则，请移除直接引用。

> Android projects created before Capacitor 9 also reference the Cordova plugins module from files the CLI doesn't regenerate. `npx cap migrate` removes those references. To remove them by hand, delete these lines, which the generated files now add back only when the Cordova runtime is needed:

在 Capacitor 9 之前创建的 Android 项目还会在一些 CLI 不会重新生成的文件中引用 Cordova 插件模块。`npx cap migrate` 会移除这些引用。若要手动移除，请删除下列行——生成的文件现在只有在需要 Cordova 运行时的时候才会把它们加回来：

```diff
# android/settings.gradle

 include ':app'
-include ':capacitor-cordova-android-plugins'
-project(':capacitor-cordova-android-plugins').projectDir = new File('./capacitor-cordova-android-plugins/')

 apply from: 'capacitor.settings.gradle'
```

```diff
# android/app/build.gradle

-repositories {
-    flatDir{
-        dirs '../capacitor-cordova-android-plugins/src/main/libs', 'libs'
-    }
-}
-
 dependencies {
     ...
-    implementation project(':capacitor-cordova-android-plugins')
 }
```

> If no Cordova plugin is installed and `forceCordovaInclusion` isn't set, leaving these lines in place breaks the Gradle build with `Could not get unknown property 'cdvPluginPostBuildExtras' for project ':capacitor-cordova-android-plugins'`. `npx cap migrate` only removes lines that match the Capacitor 8 template exactly, and doesn't warn when they don't (for example, with Windows line endings), so check both files after migrating. It also removes the whole `repositories` block, `libs` included: if your app references `.aar` files in `app/libs` by name, add back `repositories { flatDir { dirs 'libs' } }`.

如果没有安装 Cordova 插件且未设置 `forceCordovaInclusion`，保留这些行会使 Gradle 构建失败，并报出 `Could not get unknown property 'cdvPluginPostBuildExtras' for project ':capacitor-cordova-android-plugins'`。`npx cap migrate` 只会删除与 Capacitor 8 模板完全匹配的行，当不匹配时（例如使用 Windows 换行符）它不会给出警告，所以迁移后请检查这两个文件。它还会一并删除整个 `repositories` 块，包括其中的 `libs`：如果你的应用按名称引用 `app/libs` 中的 `.aar` 文件，请把 `repositories { flatDir { dirs 'libs' } }` 加回来。

> On iOS, `npx cap sync` regenerates the `Podfile` and `Package.swift` entries, so there's nothing to change by hand.

在 iOS 上，`npx cap sync` 会重新生成 `Podfile` 和 `Package.swift` 中的条目，因此无需手动修改。

## Breaking changes in @capacitor/cli / @capacitor/cli 中的破坏性变更

> `cap run`'s separate live-reload flags (`--live-reload`/`-l`, `--host`, `--port`, `--https`) have been merged into a single `--url` flag. Instead of:

`cap run` 原本独立的实时重载标志（`--live-reload`/`-l`、`--host`、`--port`、`--https`）已合并为单个 `--url` 标志。不再使用：

```sh
npx cap run android -l --host 192.168.1.181 --port 5173
```

> pass the full URL your dev server printed (Vite, webpack, etc.) directly:

而是直接传入你的开发服务器（Vite、webpack 等）所打印的完整 URL：

```sh
npx cap run android --url http://192.168.1.181:5173
```

## NodeJS 24+ / Node.js 24 以上

> Capacitor 9 requires NodeJS 24 or greater. (Latest LTS version is recommended.) Node 24 also comes with npm 11 by default, as opposed to npm 10 with Node 22.

Capacitor 9 要求 NodeJS 24 或更高版本。（建议使用最新的 LTS 版本。）Node 24 默认还附带 npm 11，而 Node 22 附带的是 npm 10。

## Using the CLI to Migrate / 使用 CLI 进行迁移

> Install the CLI:

安装 CLI：

```sh
npm i -D @capacitor/cli@latest
```

> Once installed, simply run the following to have the CLI handle the migration for you.

安装完成后，只需运行以下命令，让 CLI 为你处理迁移。

```sh
npx cap migrate
```

> If any of the steps for the migration are not able to be completed, additional information will be made available in the output in the terminal. The steps for doing the migration manually are listed out below.

如果迁移中的任何步骤无法完成，终端输出中会提供补充信息。手动执行迁移的步骤列在下方。

> If you use npm 12 and `npx cap migrate` reports blocked install scripts, approve them as described in [npm 12](https://capacitorjs.com/docs/getting-started/environment-setup#npm-12), then run `npx cap sync`.

如果你使用 npm 12，且 `npx cap migrate` 报告安装脚本被阻止，请按 [npm 12](https://capacitorjs.com/docs/getting-started/environment-setup#npm-12) 中所述批准这些脚本，然后运行 `npx cap sync`。

> If you migrate by hand, first update the rest of the Capacitor packages and each Capacitor plugin you use to the same version as the CLI, for example:

如果你手动迁移，请先把其余的 Capacitor 包以及你使用的每个 Capacitor 插件更新到与 CLI 相同的版本，例如：

```sh
npm i @capacitor/core@latest @capacitor/ios@latest @capacitor/android@latest @capacitor/app@latest
```

> Then apply the steps below and finish with `npx cap sync`, which regenerates the native files that depend on your installed plugins.

然后执行下面的步骤，最后运行 `npx cap sync`，它会重新生成那些依赖你所安装插件的原生文件。

> Whichever path you take, finish with the [iOS verification checklist](https://capacitorjs.com/docs/updating/9-0#verify-the-ios-migration). `npx cap migrate` rewrites the same entry point files the manual steps do, so a migrated project needs the same checks as a hand-edited one.

无论走哪条路径，最后都要执行 [iOS 验证清单](https://capacitorjs.com/docs/updating/9-0#verify-the-ios-migration)。`npx cap migrate` 重写的是与手动步骤相同的入口文件，因此自动迁移的项目需要和手工修改的项目一样进行校验。

## Breaking changes in @capacitor/android / @capacitor/android 中的破坏性变更

> `androidx.core:core` 1.19.0 folds `core-ktx` into itself, and AGP 9 bundles the Kotlin Gradle Plugin natively while Gradle 9 fully removes `jcenter()`. These rarely affect an app directly, unless you (or an old/community plugin) still pin an old `core-ktx` version, apply Kotlin standalone, or reference `jcenter()` — see [Migrate core-ktx to core](https://capacitorjs.com/docs/updating/9-0#migrate-core-ktx-to-core) and [Update Kotlin and remove jcenter()](https://capacitorjs.com/docs/updating/9-0#update-kotlin-and-remove-jcenter) below.

`androidx.core:core` 1.19.0 把 `core-ktx` 并入了自身，同时 AGP 9 原生捆绑了 Kotlin Gradle Plugin，而 Gradle 9 完全移除了 `jcenter()`。这些变更很少直接影响应用，除非你（或某个旧的/社区插件）仍然锁定旧的 `core-ktx` 版本、独立应用 Kotlin，或者引用 `jcenter()`——请参阅下方的 [Migrate core-ktx to core](https://capacitorjs.com/docs/updating/9-0#migrate-core-ktx-to-core) 和 [Update Kotlin and remove jcenter()](https://capacitorjs.com/docs/updating/9-0#update-kotlin-and-remove-jcenter)。

> Capacitor 9 also removes the Java APIs that were deprecated in previous major versions, most of them used by plugin authors — see [Breaking changes in code](https://capacitorjs.com/docs/updating/plugins/9-0#android). If your app has custom native code, check that list too.

Capacitor 9 还移除了在之前几个大版本中已废弃的 Java API，其中大部分由插件作者使用——请参阅 [Breaking changes in code](https://capacitorjs.com/docs/updating/plugins/9-0#android)。如果你的应用有自定义原生代码，也请核对该清单。

> Release builds now run R8 by default, which can break code that R8 can't see being used. See [Turn on R8 in release builds](https://capacitorjs.com/docs/updating/9-0#turn-on-r8-in-release-builds) below.

发布构建现在默认运行 R8，这可能会破坏 R8 看不到被使用的代码。请参阅下方的 [Turn on R8 in release builds](https://capacitorjs.com/docs/updating/9-0#turn-on-r8-in-release-builds)。

> The System Bars plugin now defaults `insetsHandling` to `'native'`, which no longer injects the `--safe-area-inset-*` CSS variables, and `MainActivity` enables edge-to-edge. See [Enable edge-to-edge](https://capacitorjs.com/docs/updating/9-0#enable-edge-to-edge) and [System Bars](https://capacitorjs.com/docs/updating/9-0#system-bars) below.

System Bars 插件现在把 `insetsHandling` 默认为 `'native'`，这不再注入 `--safe-area-inset-*` CSS 变量，并且 `MainActivity` 会启用 edge-to-edge。请参阅下方的 [Enable edge-to-edge](https://capacitorjs.com/docs/updating/9-0#enable-edge-to-edge) 和 [System Bars](https://capacitorjs.com/docs/updating/9-0#system-bars)。

## Breaking changes in @capacitor/ios / @capacitor/ios 中的破坏性变更

> Capacitor 9 boots iOS apps from a SwiftUI `App` struct instead of a UIKit `AppDelegate`. Your app project gains `App.swift` and `CapacitorView.swift`, the `AppDelegate` is demoted to a `@UIApplicationDelegateAdaptor`, your `SceneDelegate` is emptied out, and `Main.storyboard` is deleted. Every app needs this change, including apps already on 8.5 — see [Adopt the SwiftUI entry point](https://capacitorjs.com/docs/updating/9-0#adopt-the-swiftui-entry-point) below.

Capacitor 9 通过 SwiftUI 的 `App` struct 而不是 UIKit 的 `AppDelegate` 来启动 iOS 应用。你的应用工程会新增 `App.swift` 和 `CapacitorView.swift`，`AppDelegate` 被降级为 `@UIApplicationDelegateAdaptor`，`SceneDelegate` 被清空，`Main.storyboard` 被删除。每个应用都需要这项变更，包括已经在 8.5 上的应用——请参阅下方的 [Adopt the SwiftUI entry point](https://capacitorjs.com/docs/updating/9-0#adopt-the-swiftui-entry-point)。

> If you're updating from Capacitor 8.4 or earlier, read [Updating to 8.5](https://capacitorjs.com/docs/updating/8-5) as well. It covers the iOS UIScene lifecycle that the SwiftUI entry point builds on, and its audit section lists the custom native code patterns that both changes affect.

如果你是从 Capacitor 8.4 或更早版本升级，还请阅读 [Updating to 8.5](https://capacitorjs.com/docs/updating/8-5)。它涵盖 SwiftUI 入口所依赖的 iOS UIScene 生命周期，其审计章节列出了这两项变更都会影响的自定义原生代码模式。

> Capacitor 9 also removes the Swift and Objective-C APIs that were deprecated in previous major versions, most of them used by plugin authors — see [Breaking changes in code](https://capacitorjs.com/docs/updating/plugins/9-0#ios). If your app has custom native code (for example `CAPBridge.handleOpenUrl` in your AppDelegate), check that list too.

Capacitor 9 还移除了在之前几个大版本中已废弃的 Swift 和 Objective-C API，其中大部分由插件作者使用——请参阅 [Breaking changes in code](https://capacitorjs.com/docs/updating/plugins/9-0#ios)。如果你的应用有自定义原生代码（例如 AppDelegate 中的 `CAPBridge.handleOpenUrl`），也请核对该清单。

> Swift Package Manager projects now build Capacitor from source in `node_modules/@capacitor/ios` instead of downloading the prebuilt `capacitor-swift-pm` package, and no longer use `debug.xcconfig`. See [Swift Package Manager projects](https://capacitorjs.com/docs/updating/9-0#swift-package-manager-projects) below.

Swift Package Manager 项目现在会从 `node_modules/@capacitor/ios` 中的源码构建 Capacitor，而不是下载预编译的 `capacitor-swift-pm` 包，并且不再使用 `debug.xcconfig`。请参阅下方的 [Swift Package Manager projects](https://capacitorjs.com/docs/updating/9-0#swift-package-manager-projects)。

## iOS / iOS

> The following guide describes how to upgrade your Capacitor 8 iOS project to Capacitor 9.

以下指南说明如何将你的 Capacitor 8 iOS 项目升级到 Capacitor 9。

### Upgrade Xcode / 升级 Xcode

> Capacitor 9 requires Xcode 27 or newer.

Capacitor 9 要求 Xcode 27 或更新版本。

### Raise iOS Deployment Target / 提高 iOS 部署目标

> Capacitor 9 requires iOS 16.0 or greater.

Capacitor 9 要求 iOS 16.0 或更高版本。

> Do the following for your Xcode project: select the **Project** within the project editor and open the **Build Settings** tab. Under the **Deployment** section, change **iOS Deployment Target** to **iOS 16.0**. Repeat the same steps for any app **Targets**.

对你的 Xcode 项目执行以下操作：在项目编辑器中选中 **Project**，打开 **Build Settings** 标签页。在 **Deployment** 区块下，把 **iOS Deployment Target** 改为 **iOS 16.0**。对任何应用的 **Targets** 重复相同步骤。

> Then, if the project is using CocoaPods, open `ios/App/Podfile` and update the iOS version to 16.0:

然后，如果项目使用 CocoaPods，请打开 `ios/App/Podfile` 并把 iOS 版本更新为 16.0：

```ruby
platform :ios, '16.0'
```

### Apply the recommended project settings / 应用推荐的项目设置

> `npx cap migrate` turns on the build settings Apple recommends for current Xcode projects. It writes them into every build configuration of the project and of each target, and writes them again each time it runs, replacing values you changed:

`npx cap migrate` 会开启 Apple 为当前 Xcode 项目推荐的构建设置。它会把它们写入项目以及每个 target 的每一个构建配置中，并且每次运行时都会重新写入，覆盖你改动过的值：

> | Build setting                                   | Value | Effect                                                                               |
> | ----------------------------------------------- | ----- | ------------------------------------------------------------------------------------ |
> | `CLANG_WARN_DEPRECATED_OBJC_IMPLEMENTATIONS`    | `YES` | Warns when Objective-C code implements a deprecated method.                          |
> | `CLANG_WARN_OBJC_IMPLICIT_RETAIN_SELF`          | `YES` | Warns when an Objective-C block retains `self` implicitly.                           |
> | `CLANG_WARN_QUOTED_INCLUDE_IN_FRAMEWORK_HEADER` | `YES` | Warns about quoted includes in framework headers.                                    |
> | `STRING_CATALOG_GENERATE_SYMBOLS`               | `YES` | Generates Swift symbols for String Catalog keys.                                     |
> | `ENABLE_USER_SCRIPT_SANDBOXING`                 | `YES` | SPM projects only. Run Script phases can only read and write the files they declare. |

| 构建设置                                        | 值    | 作用                                                                                 |
| ----------------------------------------------- | ----- | ------------------------------------------------------------------------------------ |
| `CLANG_WARN_DEPRECATED_OBJC_IMPLEMENTATIONS`    | `YES` | 当 Objective-C 代码实现了已废弃的方法时发出警告。                                    |
| `CLANG_WARN_OBJC_IMPLICIT_RETAIN_SELF`          | `YES` | 当 Objective-C block 隐式持有 `self` 时发出警告。                                    |
| `CLANG_WARN_QUOTED_INCLUDE_IN_FRAMEWORK_HEADER` | `YES` | 对 framework 头文件中的引号式 include 发出警告。                                     |
| `STRING_CATALOG_GENERATE_SYMBOLS`               | `YES` | 为 String Catalog 的键生成 Swift 符号。                                              |
| `ENABLE_USER_SCRIPT_SANDBOXING`                 | `YES` | 仅 SPM 项目。Run Script 阶段只能读写它们自己声明的文件。                             |

> The settings are optional: new Capacitor 9 projects don't set them, and an app builds without them. The first four only add compiler warnings or generated symbols. User script sandboxing is the one that can break a build, which is why the migrator leaves it off for CocoaPods projects: the script phases CocoaPods adds fail under it. If your App target has Run Script phases of your own (for example, to upload crash symbols), list the files each script reads in **Input Files** and the files it writes in **Output Files**, or set `ENABLE_USER_SCRIPT_SANDBOXING` back to `NO` on the App target and on any other target with Run Script phases. A `NO` at project level has no effect, because the migrator sets the value on each target, and running `npx cap migrate` again turns it back on.

这些设置是可选的：新建的 Capacitor 9 项目不会设置它们，应用在没有它们的情况下也能构建。前四项只是增加编译器警告或生成符号。用户脚本沙箱是唯一可能破坏构建的设置，这也是迁移工具在 CocoaPods 项目中不开启它的原因：CocoaPods 添加的脚本阶段在它之下会失败。如果你的 App target 有自己的 Run Script 阶段（例如上传崩溃符号），请在 **Input Files** 中列出每个脚本读取的文件、在 **Output Files** 中列出它写入的文件，或者在 App target 以及任何带有 Run Script 阶段的 target 上把 `ENABLE_USER_SCRIPT_SANDBOXING` 重新设为 `NO`。在 project 层级设置 `NO` 没有效果，因为迁移工具是在每个 target 上设置该值的，而且再次运行 `npx cap migrate` 会把它重新打开。

> To apply the settings by hand, select the **Project** in the project editor, open the **Build Settings** tab with **All** selected, search for each setting by name, and set it to **Yes**. In a CocoaPods project, skip `ENABLE_USER_SCRIPT_SANDBOXING`.

要手动应用这些设置，请在项目编辑器中选中 **Project**，在选中 **All** 的情况下打开 **Build Settings** 标签页，按名称逐个搜索设置，并把它们设为 **Yes**。在 CocoaPods 项目中，跳过 `ENABLE_USER_SCRIPT_SANDBOXING`。

### Swift Package Manager projects / Swift Package Manager 项目

> These changes only apply if your iOS project uses Swift Package Manager. CocoaPods projects can skip to [Adopt the SwiftUI entry point](https://capacitorjs.com/docs/updating/9-0#adopt-the-swiftui-entry-point).

这些变更仅在你的 iOS 项目使用 Swift Package Manager 时适用。CocoaPods 项目可以跳到 [Adopt the SwiftUI entry point](https://capacitorjs.com/docs/updating/9-0#adopt-the-swiftui-entry-point)。

#### Capacitor builds from node_modules / Capacitor 从 node_modules 构建

> In Capacitor 8, `ios/App/CapApp-SPM/Package.swift` downloaded Capacitor as prebuilt binaries from the `capacitor-swift-pm` repository. In Capacitor 9 it points at the `@capacitor/ios` npm package you already have installed, and Xcode compiles Capacitor from source along with your app:

在 Capacitor 8 中，`ios/App/CapApp-SPM/Package.swift` 会从 `capacitor-swift-pm` 仓库下载预先编译好的 Capacitor 二进制。在 Capacitor 9 中，它指向你已安装的 `@capacitor/ios` npm 包，Xcode 会随你的应用一起从源码编译 Capacitor：

```diff
     dependencies: [
-        .package(url: "https://github.com/ionic-team/capacitor-swift-pm.git", exact: "8.6.2")
+        .package(name: "capacitor", path: "../../../node_modules/@capacitor/ios")
     ],
```

> You don't edit this file by hand: `npx cap sync ios` regenerates it. Sync also repoints the `Package.swift` of each SPM plugin from `capacitor-swift-pm` to the same package, so your app and its plugins share one copy of Capacitor, and it warns about plugins built for another major version of Capacitor.

你不需要手动编辑这个文件：`npx cap sync ios` 会重新生成它。sync 还会把每个 SPM 插件的 `Package.swift` 从 `capacitor-swift-pm` 重新指向同一个包，这样你的应用和它的插件共享同一份 Capacitor，并且它会针对为其他 Capacitor 大版本构建的插件给出警告。

> A few things follow from this:

由此带来几点：

> - Run `npm install` and then `npx cap sync ios` before Xcode resolves packages. A CI pipeline that builds the iOS app needs the same steps before `xcodebuild`.
> - The first build after updating takes longer, because Xcode compiles Capacitor itself.
> - If Xcode fails to resolve packages after the update, [reset the package caches](https://capacitorjs.com/docs/ios/spm#troubleshooting).

- 在 Xcode 解析包之前，先运行 `npm install`，再运行 `npx cap sync ios`。构建 iOS 应用的 CI 流水线在 `xcodebuild` 之前也需要相同的步骤。
- 更新后的第一次构建耗时更长，因为 Xcode 要自己编译 Capacitor。
- 如果更新后 Xcode 无法解析包，请[重置包缓存](https://capacitorjs.com/docs/ios/spm#troubleshooting)。

#### Ignore Package.resolved / 忽略 Package.resolved

> Tools that resolve the `CapApp-SPM` package on their own, such as the Swift extension for VS Code, write a `Package.resolved` lock file next to its `Package.swift`. It's a local build artifact, so Capacitor 9 projects ignore it in `ios/App/CapApp-SPM/.gitignore`, and `npx cap migrate` adds the entry to existing projects:

那些会自行解析 `CapApp-SPM` 包的工具（例如 VS Code 的 Swift 扩展）会在其 `Package.swift` 旁边写一个 `Package.resolved` 锁文件。它是本地构建产物，因此 Capacitor 9 项目在 `ios/App/CapApp-SPM/.gitignore` 中忽略它，`npx cap migrate` 会为现有项目添加这一条目：

```diff
+/Package.resolved
```

说明：这一行 diff 表示在 `.gitignore` 中新增 `/Package.resolved` 一条忽略规则。

> If you already committed the file, stop tracking it with `git rm --cached ios/App/CapApp-SPM/Package.resolved`. Xcode's own lock file, in `App.xcodeproj/project.xcworkspace/xcshareddata/swiftpm/`, is a different file and isn't affected.

如果你已经提交过该文件，请用 `git rm --cached ios/App/CapApp-SPM/Package.resolved` 停止跟踪它。Xcode 自己的锁文件位于 `App.xcodeproj/project.xcworkspace/xcshareddata/swiftpm/`，那是另一个文件，不受影响。

#### Remove debug.xcconfig / 移除 debug.xcconfig

> SPM projects created before Capacitor 9 have an `ios/debug.xcconfig` that sets `CAPACITOR_DEBUG = true` for Debug builds, and a `CAPACITOR_DEBUG` key in `Info.plist` that passes the value on. The prebuilt Capacitor binary read that key to make the web view inspectable in debug builds, because it couldn't see your app's `DEBUG` flag. Capacitor 9 compiles from source and checks `DEBUG` directly, so the file and the key are unused.

在 Capacitor 9 之前创建的 SPM 项目有一个 `ios/debug.xcconfig`，它为 Debug 构建设置 `CAPACITOR_DEBUG = true`，并在 `Info.plist` 中有一个 `CAPACITOR_DEBUG` 键来传递该值。预编译的 Capacitor 二进制会读取该键，以便在 debug 构建中让 web view 可被检查，因为它看不到你应用的 `DEBUG` 标志。Capacitor 9 从源码编译并直接检查 `DEBUG`，因此该文件和该键都不再被使用。

> `npx cap migrate` removes them:

`npx cap migrate` 会移除它们：

> - If `debug.xcconfig` only sets `CAPACITOR_DEBUG = true`, it unsets it as the Debug configuration file of the project and the App target, then deletes it.
> - If the file sets anything else, it keeps the file and warns you to delete the `CAPACITOR_DEBUG` line yourself.
> - In both cases, it removes the `CAPACITOR_DEBUG` key from `Info.plist`.

- 如果 `debug.xcconfig` 只设置了 `CAPACITOR_DEBUG = true`，它会将其从项目和 App target 的 Debug 配置文件中解除设置，然后删除该文件。
- 如果该文件还设置了其他内容，它会保留该文件，并警告你自己删除 `CAPACITOR_DEBUG` 行。
- 在两种情况下，它都会从 `Info.plist` 中移除 `CAPACITOR_DEBUG` 键。

> To remove them by hand:

手动移除的方法：

> 1. Remove the key from `ios/App/App/Info.plist`:

1. 从 `ios/App/App/Info.plist` 中移除该键：

```diff
-    <key>CAPACITOR_DEBUG</key>
-    <string>$(CAPACITOR_DEBUG)</string>
```

> 2. If `ios/debug.xcconfig` only sets `CAPACITOR_DEBUG = true`, select the **Project** in the project editor and open the **Info** tab. Under **Configurations**, expand **Debug** and set the configuration file of both the project and the App target to **None**. Then delete `debug.xcconfig` from the project navigator, choosing **Move to Trash**. If you edit `project.pbxproj` by hand instead, remove the two `baseConfigurationReference` lines that point at the file, its `PBXFileReference`, and its entry in the main group. If the file holds build settings of your own, keep it and delete only the `CAPACITOR_DEBUG = true` line.

2. 如果 `ios/debug.xcconfig` 只设置了 `CAPACITOR_DEBUG = true`，请在项目编辑器中选中 **Project**，打开 **Info** 标签页。在 **Configurations** 下展开 **Debug**，把项目和 App target 的配置文件都设为 **None**。然后从项目导航器中删除 `debug.xcconfig`，选择 **Move to Trash**。如果你改为手动编辑 `project.pbxproj`，请移除指向该文件的两行 `baseConfigurationReference`、它的 `PBXFileReference`，以及它在 main group 中的条目。如果该文件中包含你自己的构建设置，请保留它，只删除 `CAPACITOR_DEBUG = true` 那一行。

> Web inspection stays on in debug builds, and `ios.webContentsDebuggingEnabled` in your Capacitor config still overrides it. If code or build settings of your own read `CAPACITOR_DEBUG`, from `Info.plist` or as `$(CAPACITOR_DEBUG)`, they get no value after the migration. Check the `DEBUG` compilation condition instead.

web 检查在 debug 构建中仍会保持开启，并且 Capacitor 配置中的 `ios.webContentsDebuggingEnabled` 依然可以覆盖它。如果你自己的代码或构建设置会读取 `CAPACITOR_DEBUG`（从 `Info.plist` 或作为 `$(CAPACITOR_DEBUG)`），它们在迁移后将拿不到值。请改为检查 `DEBUG` 编译条件。

### Adopt the SwiftUI entry point / 采用 SwiftUI 入口

> `@main` moves out of `AppDelegate.swift` into a new `App.swift`, SwiftUI declares the app's scene, and `CAPBridgeViewController` is hosted inside that scene through a `UIViewControllerRepresentable`. The UIKit entry point it replaces — `Main.storyboard`, the `UIWindow` the AppDelegate owned, and the window setup in your `SceneDelegate` — is removed.

`@main` 从 `AppDelegate.swift` 移到一个新的 `App.swift`，由 SwiftUI 声明应用的场景，`CAPBridgeViewController` 通过 `UIViewControllerRepresentable` 托管在该场景内部。它所取代的 UIKit 入口——`Main.storyboard`、AppDelegate 拥有的 `UIWindow`，以及你 `SceneDelegate` 中的窗口设置——被移除。

> Swift 6 (bundled with Xcode 27) rejects the deprecated `@UIApplicationMain` attribute, but don't replace it with `@main`. In Capacitor 9 `@main` belongs on the `App` struct in `App.swift`. Delete the attribute from `AppDelegate` instead — an app that declares two entry points doesn't compile.

> ⚠️ **警告**：Swift 6（随 Xcode 27 捆绑）会拒绝已废弃的 `@UIApplicationMain` 属性，但不要把它替换成 `@main`。在 Capacitor 9 中，`@main` 属于 `App.swift` 里的 `App` struct。请改为从 `AppDelegate` 中删除该属性——声明了两个入口的应用无法编译通过。

> These are the files that change:

发生变化的是这些文件：

> - `App.swift` — new. An `@main` struct conforming to `App`. It adopts the `AppDelegate` through `@UIApplicationDelegateAdaptor` and declares a `WindowGroup` scene containing `CapacitorView()`.
> - `CapacitorView.swift` — new. A `UIViewControllerRepresentable` that makes `CAPBridgeViewController` available to SwiftUI.
> - `SceneDelegate.swift` — emptied. The class stays, with no methods at all.
> - `AppDelegate.swift` — demoted. It conforms to `NSObject` instead of `UIResponder`, keeps `application(_:didFinishLaunchingWithOptions:)` and `application(_:configurationForConnecting:options:)`, and gains `application(_:supportedInterfaceOrientationsFor:)`, which forwards to Capacitor. The `@main` attribute, the `window` property, `application(_:open:options:)`, and `application(_:continue:restorationHandler:)` go.
> - `Info.plist` — `UIApplicationSceneManifest` is reduced to `UIApplicationSupportsMultipleScenes`, because the AppDelegate now builds the scene configuration in code. `UIMainStoryboardFile` is removed.
> - `Base.lproj/Main.storyboard` — deleted. `LaunchScreen.storyboard` stays; iOS still requires a launch storyboard.

- `App.swift` —— 新增。一个遵循 `App` 的 `@main` struct。它通过 `@UIApplicationDelegateAdaptor` 采用 `AppDelegate`，并声明一个包含 `CapacitorView()` 的 `WindowGroup` 场景。
- `CapacitorView.swift` —— 新增。一个 `UIViewControllerRepresentable`，让 SwiftUI 可以使用 `CAPBridgeViewController`。
- `SceneDelegate.swift` —— 被清空。类保留，但完全没有方法。
- `AppDelegate.swift` —— 被降级。它遵循 `NSObject` 而不是 `UIResponder`，保留 `application(_:didFinishLaunchingWithOptions:)` 和 `application(_:configurationForConnecting:options:)`，并新增 `application(_:supportedInterfaceOrientationsFor:)`，转发给 Capacitor。`@main` 属性、`window` 属性、`application(_:open:options:)` 以及 `application(_:continue:restorationHandler:)` 被移除。
- `Info.plist` —— `UIApplicationSceneManifest` 缩减为 `UIApplicationSupportsMultipleScenes`，因为 AppDelegate 现在在代码中构建场景配置。`UIMainStoryboardFile` 被移除。
- `Base.lproj/Main.storyboard` —— 被删除。`LaunchScreen.storyboard` 保留；iOS 仍然要求有启动 storyboard。

> `App.swift`, `CapacitorView.swift`, `SceneDelegate.swift`, and `AppDelegate.swift` are the same files in the SPM and CocoaPods templates, so the steps below apply to both.

`App.swift`、`CapacitorView.swift`、`SceneDelegate.swift` 和 `AppDelegate.swift` 在 SPM 与 CocoaPods 模板中是相同的文件，因此下面的步骤对两者都适用。

### What the CLI migrates automatically / CLI 会自动迁移什么

> For a project that still matches the Capacitor template shape, `npx cap migrate` applies the whole change: it writes `App.swift`, `CapacitorView.swift`, and `SceneDelegate.swift`, registers all three with the Xcode App target, rewrites `AppDelegate.swift`, updates `Info.plist`, and deletes `Main.storyboard`. Each step is idempotent, so a run that stops part-way is finished by running `npx cap migrate` again. That also applies to a project migrated before the scene delegate or the orientation forward landed: run `npx cap migrate` again and it adds the missing file and wiring.

对于仍然符合 Capacitor 模板形态的项目，`npx cap migrate` 会应用全部变更：它写入 `App.swift`、`CapacitorView.swift` 和 `SceneDelegate.swift`，把这三个文件注册到 Xcode 的 App target，重写 `AppDelegate.swift`，更新 `Info.plist`，并删除 `Main.storyboard`。每一步都是幂等的，因此中途停止的一次运行可以通过再次运行 `npx cap migrate` 完成。这也适用于在场景代理或方向转发落地之前就迁移过的项目：再次运行 `npx cap migrate`，它会补上缺失的文件和接线。

> The migrator skips the automated rewrite and prints the manual steps instead when your `AppDelegate.swift`:

当你的 `AppDelegate.swift` 出现以下情况时，迁移工具会跳过自动重写，改为打印手动步骤：

> - has no `AppDelegate` class;
> - manages its own `UIWindow`, which the SwiftUI `App` struct now owns;
> - has a custom `application(_:open:options:)` or `application(_:continue:restorationHandler:)` body, which scenes no longer call.

- 没有 `AppDelegate` 类；
- 自己管理自己的 `UIWindow`，而该窗口现在归 SwiftUI 的 `App` struct 所有；
- 拥有自定义的 `application(_:open:options:)` 或 `application(_:continue:restorationHandler:)` 实现体，而场景不再调用它们。

> Three partial outcomes are worth watching for in the terminal output:

终端输出中有三种部分完成的结果值得留意：

> - An `AppDelegate.swift` that carries code of your own is converted in place rather than replaced with the Capacitor 9 template. Check what it still holds against step 4 below.
> - A `SceneDelegate.swift` that carries code of your own is kept rather than emptied, and it is still the app's scene delegate. Move its window setup into `App.swift` and its URL and activity handling into the SwiftUI scene body, as step 3 describes.
> - A `UIApplicationSceneManifest` that names a scene delegate class other than `SceneDelegate` is left untouched. Follow step 5 once that delegate is ported.

- 携带你自己代码的 `AppDelegate.swift` 会被就地转换，而不是被替换为 Capacitor 9 模板。请对照下面的第 4 步检查它仍然保留了哪些内容。
- 携带你自己代码的 `SceneDelegate.swift` 会被保留而不是被清空，并且它仍然是应用的场景代理。请按第 3 步所述，把它的窗口设置移到 `App.swift`，把它的 URL 与 activity 处理移到 SwiftUI 场景体。
- 指定了 `SceneDelegate` 以外场景代理类的 `UIApplicationSceneManifest` 不会被动改动。等该代理移植完成后，再执行第 5 步。

### Migrate the entry point by hand / 手动迁移入口

> Follow these steps when `npx cap migrate` skips the rewrite, or when you'd rather apply the change yourself. The starting point is a Capacitor 8.5 project; if you're on 8.4 or earlier, [adopt the UIScene lifecycle](https://capacitorjs.com/docs/updating/8-5) first.

当 `npx cap migrate` 跳过重写时，或者当你更愿意自己应用变更时，请按以下步骤操作。起点是一个 Capacitor 8.5 项目；如果你在 8.4 或更早版本上，请先[采用 UIScene 生命周期](https://capacitorjs.com/docs/updating/8-5)。

#### 1. Add App.swift / 1. 添加 App.swift

> Create `ios/App/App/App.swift`. This is the app's new entry point:

创建 `ios/App/App/App.swift`。这是应用新的入口：

```swift
import SwiftUI
import Capacitor

@main
struct CapacitorApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) var appDelegate

    var body: some Scene {
        WindowGroup {
            CapacitorView()
                .ignoresSafeArea()
                .onOpenURL { url in
                    SceneDelegateProxy.shared.handle(openURL: url)
                }
                .onContinueUserActivity(NSUserActivityTypeBrowsingWeb) { activity in
                    SceneDelegateProxy.shared.handle(userActivity: activity)
                }
        }
    }
}
```

> `@UIApplicationDelegateAdaptor` keeps your `AppDelegate` alive for the app-level callbacks that survive the scene lifecycle, such as push notification registration. `.ignoresSafeArea()` hands the full window to the WebView, which manages its own insets.

`@UIApplicationDelegateAdaptor` 让你的 `AppDelegate` 保持存活，以处理那些在场景生命周期之后仍然存在的应用级回调，例如推送通知注册。`.ignoresSafeArea()` 把整个窗口交给 WebView，由 WebView 自行管理其内边距。

#### 2. Add CapacitorView.swift / 2. 添加 CapacitorView.swift

> Create `ios/App/App/CapacitorView.swift`. It wraps the bridge view controller so SwiftUI can host it:

创建 `ios/App/App/CapacitorView.swift`。它包装桥接视图控制器，以便 SwiftUI 可以托管它：

```swift
import SwiftUI
import Capacitor

public struct CapacitorView: UIViewControllerRepresentable {
    public func makeUIViewController(context: Context) -> CAPBridgeViewController {
        CAPBridgeViewController()
    }

    public func updateUIViewController(_ vc: CAPBridgeViewController, context: Context) {}
}
```

> If your app uses a `CAPBridgeViewController` subclass, return it from `makeUIViewController(context:)` instead.

如果你的应用使用 `CAPBridgeViewController` 的子类，请改为在 `makeUIViewController(context:)` 中返回它。

#### 3. Empty out SceneDelegate.swift / 3. 清空 SceneDelegate.swift

> `App.swift` owns the window now, so the scene delegate keeps nothing but its declaration. Replace the body of `ios/App/App/SceneDelegate.swift` with:

`App.swift` 现在拥有窗口，因此场景代理除了声明之外不保留任何内容。把 `ios/App/App/SceneDelegate.swift` 的内容替换为：

```swift
import UIKit

class SceneDelegate: UIResponder, UIWindowSceneDelegate {}
```

> If your project is on Capacitor 8.4 or earlier and has no `SceneDelegate.swift`, create it with those contents. The class has to exist even though it's empty: `application(_:configurationForConnecting:options:)` names it as the `delegateClass`, and UIKit instantiates that type for each scene.

如果你的项目在 Capacitor 8.4 或更早版本上且没有 `SceneDelegate.swift`，请用上述内容创建它。这个类即使是空的也必须存在：`application(_:configurationForConnecting:options:)` 把它指定为 `delegateClass`，而 UIKit 会为每个场景实例化该类型。

> Anything your old `SceneDelegate` did has a new home. Window creation moves to `App.swift` — `WindowGroup` builds the window and `CapacitorView` supplies the root view controller. URL and universal-link handling, including the `SceneDelegateProxy.shared.scene(_:willConnectTo:options:)` call that delivered the URL or activity the app launched with, moves to the `.onOpenURL` and `.onContinueUserActivity` modifiers in `App.swift`; don't reimplement `scene(_:openURLContexts:)` or `scene(_:continue:)` here, because a scene delegate that implements them takes delivery away from those modifiers. Per-scene UIKit APIs that SwiftUI doesn't surface, such as `preferredWindowingControlStyle(for:)`, are what the class is for — add those here.

你旧 `SceneDelegate` 所做的一切都有了新的去处。窗口创建移到 `App.swift`——`WindowGroup` 构建窗口，`CapacitorView` 提供根视图控制器。URL 与通用链接处理，包括那个用于投递应用启动时所带 URL 或 activity 的 `SceneDelegateProxy.shared.scene(_:willConnectTo:options:)` 调用，都移到 `App.swift` 中的 `.onOpenURL` 和 `.onContinueUserActivity` 修饰符里；不要在这里重新实现 `scene(_:openURLContexts:)` 或 `scene(_:continue:)`，因为实现了它们的场景代理会从这些修饰符那里把投递权拿走。SwiftUI 未暴露的按场景 UIKit API（例如 `preferredWindowingControlStyle(for:)`）才是这个类的用途所在——把这些加在这里。

#### 4. Rework AppDelegate.swift / 4. 改造 AppDelegate.swift

> `App.swift` now owns the entry point and the window, so the `@main` attribute and the `window` property go. `application(_:configurationForConnecting:options:)` stays: it is what names `SceneDelegate` as the scene delegate class, and the Info.plist no longer does. A new `application(_:supportedInterfaceOrientationsFor:)` forwards to Capacitor, so orientation locks keep working.

`App.swift` 现在拥有入口和窗口，因此 `@main` 属性和 `window` 属性被移除。`application(_:configurationForConnecting:options:)` 保留：正是它把 `SceneDelegate` 指定为场景代理类，而 Info.plist 不再承担这一职责。新增的 `application(_:supportedInterfaceOrientationsFor:)` 转发给 Capacitor，从而让方向锁定继续生效。

> The diff starts from the Capacitor 8.5 SPM template, with the template's comments shortened to `// ...`. The CocoaPods template also declares `application(_:open:options:)` and `application(_:continue:restorationHandler:)`, which are covered below the diff. If your AppDelegate has `@main` instead of `@UIApplicationMain`, remove it the same way.

这段 diff 以 Capacitor 8.5 的 SPM 模板为起点，模板中的注释被简写为 `// ...`。CocoaPods 模板还声明了 `application(_:open:options:)` 和 `application(_:continue:restorationHandler:)`，这些内容在 diff 下方说明。如果你的 AppDelegate 用的是 `@main` 而不是 `@UIApplicationMain`，请用同样的方式删除。

```diff
 import UIKit
 import Capacitor

-@UIApplicationMain
-class AppDelegate: UIResponder, UIApplicationDelegate {
-
-    var window: UIWindow?
-
+class AppDelegate: NSObject, UIApplicationDelegate {
     func application(_ application: UIApplication, didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
-        // Override point for customization after application launch.
         return true
     }

-    func applicationWillResignActive(_ application: UIApplication) {
-        // ...
-    }
-
-    func applicationDidEnterBackground(_ application: UIApplication) {
-        // ...
-    }
-
-    func applicationWillEnterForeground(_ application: UIApplication) {
-        // ...
-    }
-
-    func applicationDidBecomeActive(_ application: UIApplication) {
-        // ...
-    }
-
-    func applicationWillTerminate(_ application: UIApplication) {
-        // ...
-    }
-
-    func application(_ application: UIApplication,
-                     configurationForConnecting connectingSceneSession: UISceneSession,
-                     options: UIScene.ConnectionOptions) -> UISceneConfiguration {
-        let config = UISceneConfiguration(name: "Default Configuration",
-                                          sessionRole: connectingSceneSession.role)
-        config.delegateClass = SceneDelegate.self
-        return config
-    }
+    func application(
+        _ application: UIApplication,
+        configurationForConnecting connectingSceneSession: UISceneSession,
+        options: UIScene.ConnectionOptions
+    ) -> UISceneConfiguration {
+        let configuration = UISceneConfiguration(name: nil, sessionRole: connectingSceneSession.role)
+        configuration.delegateClass = SceneDelegate.self
+        return configuration
+    }
+
+    func application(
+        _ application: UIApplication,
+        supportedInterfaceOrientationsFor window: UIWindow?
+    ) -> UIInterfaceOrientationMask {
+        ApplicationDelegateProxy.shared.application(application, supportedInterfaceOrientationsFor: window)
+    }
 }
```

> The name is now `nil` because step 5 removes the `UISceneConfigurations` entry that `"Default Configuration"` referred to. That's the only behavioral change in the method; the rest of the rewrite is the Capacitor 9 template's formatting, so the file you end up with matches a project migrated by `npx cap migrate` or created fresh. If your project is on Capacitor 8.4 or earlier and has no `configurationForConnecting` method, add the one above — without it UIKit builds the scene with no delegate of yours and nothing can answer per-scene callbacks.

名称现在是 `nil`，因为第 5 步会移除 `"Default Configuration"` 所引用的 `UISceneConfigurations` 条目。这是该方法中唯一的行为变更；改写的其余部分只是 Capacitor 9 模板的格式，因此你最终得到的文件与经 `npx cap migrate` 迁移或全新创建的项目一致。如果你的项目在 Capacitor 8.4 或更早版本上且没有 `configurationForConnecting` 方法，请添加上面这个方法——没有它，UIKit 构建场景时就没有你的代理，也就没有任何对象能应答按场景的回调。

> Add `application(_:supportedInterfaceOrientationsFor:)` and keep `import Capacitor`, which provides `ApplicationDelegateProxy`. Under SwiftUI the bridge view controller is a child of the hosting controller rather than the window's root view controller, so UIKit no longer asks `CAPBridgeViewController` which orientations it supports. Without the forward, an orientation locked with `ScreenOrientation.lock()` only holds until the device next rotates. If your AppDelegate already implements this method with logic of your own, `npx cap migrate` leaves it untouched, so merge the forward into it yourself.

添加 `application(_:supportedInterfaceOrientationsFor:)` 并保留 `import Capacitor`，它提供 `ApplicationDelegateProxy`。在 SwiftUI 下，桥接视图控制器是托管控制器的子控制器，而不是窗口的根视图控制器，因此 UIKit 不再询问 `CAPBridgeViewController` 支持哪些方向。没有这个转发，用 `ScreenOrientation.lock()` 锁定的方向只能保持到设备下次旋转。如果你的 AppDelegate 已经用自己的逻辑实现了这个方法，`npx cap migrate` 不会动它，因此你需要自己把转发合并进去。

> If your AppDelegate still declares `application(_:open:options:)` or `application(_:continue:restorationHandler:)`, both are dead code: scenes stopped calling them when you adopted the UIScene lifecycle in 8.5. What to do with each depends on its body:

如果你的 AppDelegate 仍声明了 `application(_:open:options:)` 或 `application(_:continue:restorationHandler:)`，两者都是死代码：当你在 8.5 中采用 UIScene 生命周期时，场景就停止调用它们了。如何处理各自取决于它的实现体：

> - If it only returns `ApplicationDelegateProxy.shared.application(...)` — the body the pre-8.5 template shipped — delete the method. The SwiftUI scene body forwards to the proxy now.
> - If you added handling of your own, move it into the `.onOpenURL` or `.onContinueUserActivity` closure in `App.swift` first, then delete the method. See [Route URL schemes and universal links](https://capacitorjs.com/docs/updating/9-0#route-url-schemes-and-universal-links).

- 如果它只返回 `ApplicationDelegateProxy.shared.application(...)`——即 8.5 之前的模板所带的实现体——请删除该方法。现在由 SwiftUI 场景体转发给代理。
- 如果你添加了自己的处理逻辑，请先把它移到 `App.swift` 中的 `.onOpenURL` 或 `.onContinueUserActivity` 闭包里，然后删除该方法。参见 [Route URL schemes and universal links](https://capacitorjs.com/docs/updating/9-0#route-url-schemes-and-universal-links)。

> The pre-8.5 template invited that custom code in a comment above each method, so read the body before deleting it. `npx cap migrate` skips the automated rewrite when it finds a custom body in either method, for the same reason.

8.5 之前的模板在每个方法上方的注释里邀请你写入这类自定义代码，所以在删除之前请先读一下实现体。出于同样的原因，当 `npx cap migrate` 在任一方法中发现自定义实现体时，它会跳过自动重写。

> The empty `applicationWillResignActive`, `applicationDidEnterBackground`, `applicationWillEnterForeground`, `applicationDidBecomeActive`, and `applicationWillTerminate` stubs that older templates shipped aren't called under the scene lifecycle either. The Capacitor 9 template drops them. If you added code to any of them, move it before you delete the method.

旧模板附带的那些空的 `applicationWillResignActive`、`applicationDidEnterBackground`、`applicationWillEnterForeground`、`applicationDidBecomeActive` 和 `applicationWillTerminate` 桩方法在场景生命周期下同样不会被调用。Capacitor 9 模板将它们移除。如果你曾向其中任何一个添加过代码，请在删除该方法之前先把它移走。

#### 5. Update Info.plist / 5. 更新 Info.plist

> `application(_:configurationForConnecting:options:)` builds the scene configuration in code, so the manifest no longer needs to name a configuration, a delegate class, or a storyboard. Reduce it to a single key, and remove `UIMainStoryboardFile` if your project still sets it:

`application(_:configurationForConnecting:options:)` 在代码中构建场景配置，因此 manifest 不再需要指定配置、代理类或 storyboard。把它缩减为单个键，并且如果你的项目仍然设置了 `UIMainStoryboardFile`，请移除它：

```diff
 <key>UIApplicationSceneManifest</key>
 <dict>
     <key>UIApplicationSupportsMultipleScenes</key>
     <false/>
-    <key>UISceneConfigurations</key>
-    <dict>
-        <key>UIWindowSceneSessionRoleApplication</key>
-        <array>
-            <dict>
-                <key>UISceneConfigurationName</key>
-                <string>Default Configuration</string>
-                <key>UISceneDelegateClassName</key>
-                <string>$(PRODUCT_MODULE_NAME).SceneDelegate</string>
-                <key>UISceneStoryboardFile</key>
-                <string>Main</string>
-            </dict>
-        </array>
-    </dict>
 </dict>
 <key>UILaunchStoryboardName</key>
 <string>LaunchScreen</string>
```

> Leave `UILaunchStoryboardName` alone. `LaunchScreen.storyboard` is still required.

不要动 `UILaunchStoryboardName`。`LaunchScreen.storyboard` 仍然是必需的。

#### 6. Delete Main.storyboard / 6. 删除 Main.storyboard

> `CapacitorView` supplies the root view controller, so the main storyboard has nothing left to do. Delete `ios/App/App/Base.lproj/Main.storyboard` and remove its reference from the App target. Deleting the file through Xcode removes the reference for you. If you edit `project.pbxproj` by hand, `Main.storyboard` is a `PBXVariantGroup` with a `Base` `PBXFileReference` as its child: remove both, plus the `PBXBuildFile` and the group and Resources build-phase entries that point at the variant group.

`CapacitorView` 提供根视图控制器，因此主 storyboard 已无事可做。删除 `ios/App/App/Base.lproj/Main.storyboard`，并从 App target 中移除它的引用。通过 Xcode 删除该文件会自动移除引用。如果你手动编辑 `project.pbxproj`，`Main.storyboard` 是一个 `PBXVariantGroup`，其子项是一个 `Base` 的 `PBXFileReference`：请把两者都移除，另外还要移除指向该 variant group 的 `PBXBuildFile`、group 以及 Resources 构建阶段的条目。

> Leave `LaunchScreen.storyboard` alone.

不要动 `LaunchScreen.storyboard`。

#### 7. Register the new files and sync / 7. 注册新文件并同步

> Add `App.swift`, `CapacitorView.swift`, and `SceneDelegate.swift` (unless it's already there) to the App target. Xcode does this when you add the files through the IDE. By hand, each file needs a `PBXFileReference`, a `PBXBuildFile`, an entry in the `App` group, and an entry in the target's Sources build phase.

把 `App.swift`、`CapacitorView.swift` 和 `SceneDelegate.swift`（如果尚未存在）添加到 App target。当你通过 IDE 添加文件时，Xcode 会自动完成。手动操作时，每个文件都需要一个 `PBXFileReference`、一个 `PBXBuildFile`、`App` group 中的一个条目，以及 target 的 Sources 构建阶段中的一个条目。

> Then run `npx cap sync ios`.

然后运行 `npx cap sync ios`。

### Route URL schemes and universal links / 路由 URL scheme 与通用链接

> Custom URL schemes and universal links reach the app through the SwiftUI scene body. `.onOpenURL` forwards to `SceneDelegateProxy.shared.handle(openURL:)` and `.onContinueUserActivity(NSUserActivityTypeBrowsingWeb)` forwards to `SceneDelegateProxy.shared.handle(userActivity:)`, which post the same notifications the AppDelegate and scene delegate paths posted before. Plugins that listen for `.capacitorOpenURL` or `.capacitorOpenUniversalLink` keep working, and `App.getLaunchUrl()` keeps returning the launch URL.

自定义 URL scheme 和通用链接通过 SwiftUI 场景体到达应用。`.onOpenURL` 转发到 `SceneDelegateProxy.shared.handle(openURL:)`，`.onContinueUserActivity(NSUserActivityTypeBrowsingWeb)` 转发到 `SceneDelegateProxy.shared.handle(userActivity:)`，它们发出的通知与之前 AppDelegate 和场景代理路径发出的通知相同。监听 `.capacitorOpenURL` 或 `.capacitorOpenUniversalLink` 的插件继续正常工作，`App.getLaunchUrl()` 也继续返回启动 URL。

> App-specific routing of your own goes in the same place. Code that used to live in `AppDelegate.application(_:open:options:)`, or in `SceneDelegate.scene(_:openURLContexts:)`, belongs in the `.onOpenURL` closure, alongside the forwarding call:

你自己的应用专属路由也放在同一位置。过去位于 `AppDelegate.application(_:open:options:)` 或 `SceneDelegate.scene(_:openURLContexts:)` 中的代码，应当放进 `.onOpenURL` 闭包中，与转发调用并列：

```diff
     var body: some Scene {
         WindowGroup {
             CapacitorView()
                 .ignoresSafeArea()
                 .onOpenURL { url in
+                    MyRouter.handle(url)
                     SceneDelegateProxy.shared.handle(openURL: url)
                 }
                 .onContinueUserActivity(NSUserActivityTypeBrowsingWeb) { activity in
                     SceneDelegateProxy.shared.handle(userActivity: activity)
                 }
         }
     }
```

> Don't put that routing in `SceneDelegate` instead. A scene delegate that implements `scene(_:openURLContexts:)` or `scene(_:continue:)` takes delivery away from the SwiftUI modifiers: `.onOpenURL` and `.onContinueUserActivity` stop firing, and links stop reaching the bridge. The Capacitor 9 `SceneDelegate` is empty for this reason.

> ⚠️ **警告**：不要把该路由放到 `SceneDelegate` 里。实现了 `scene(_:openURLContexts:)` 或 `scene(_:continue:)` 的场景代理会从 SwiftUI 修饰符那里把投递权拿走：`.onOpenURL` 和 `.onContinueUserActivity` 不再触发，链接也就无法到达桥接。Capacitor 9 的 `SceneDelegate` 为空正是这个原因。

### Audit your custom native code / 审计你的自定义原生代码

> Most apps need nothing beyond the steps above. Check your own native code and any custom plugins for these patterns, which `npx cap migrate` also reports when it finds them:

大多数应用除了上述步骤之外不需要做别的。请检查你自己的原生代码以及任何自定义插件是否存在这些模式，`npx cap migrate` 在发现它们时也会报告：

> - A `UIWindow` created or configured outside `App.swift`. The SwiftUI `App` struct owns the window now. Root view controller customization belongs in `CapacitorView`, and window-level customization in the scene body.
> - Custom `application(_:open:options:)` or `application(_:continue:restorationHandler:)` bodies. Move them into the SwiftUI scene body as shown above.
> - `scene(_:willConnectTo:options:)`, `scene(_:openURLContexts:)`, or `scene(_:continue:)` in your `SceneDelegate`. Window setup moves to `App.swift`, and link handling to the scene body — leaving the URL or activity methods in place breaks the SwiftUI modifiers. Other per-scene UIKit methods can stay.
> - `UIApplication.shared.applicationState`. Read the window scene's `activationState` instead.
> - `tmpWindow` or `TmpViewController`. Both were removed in Capacitor 8.5. Use the bridge's `viewController` as the presentation anchor.

- 在 `App.swift` 之外创建或配置的 `UIWindow`。窗口现在归 SwiftUI 的 `App` struct 所有。根视图控制器的定制应放在 `CapacitorView` 中，窗口级别的定制应放在场景体中。
- 自定义的 `application(_:open:options:)` 或 `application(_:continue:restorationHandler:)` 实现体。请按上面的示例把它们移到 SwiftUI 场景体中。
- `SceneDelegate` 中的 `scene(_:willConnectTo:options:)`、`scene(_:openURLContexts:)` 或 `scene(_:continue:)`。窗口设置移到 `App.swift`，链接处理移到场景体——把 URL 或 activity 相关方法留在原处会破坏 SwiftUI 修饰符。其他按场景的 UIKit 方法可以保留。
- `UIApplication.shared.applicationState`。请改为读取窗口场景的 `activationState`。
- `tmpWindow` 或 `TmpViewController`。两者都在 Capacitor 8.5 中被移除。请使用桥接的 `viewController` 作为展示锚点。

> The [audit section of the 8.5 guide](https://capacitorjs.com/docs/updating/8-5#audit-your-custom-code-and-plugins) covers the UIScene side of these in more detail.

[8.5 指南的审计章节](https://capacitorjs.com/docs/updating/8-5#audit-your-custom-code-and-plugins)更详细地涵盖了这些内容的 UIScene 一侧。

### Verify the iOS migration / 验证 iOS 迁移

> Run through this on a device or simulator after migrating, whether `npx cap migrate` applied the change or you followed the manual steps.

迁移后请在设备或模拟器上逐项执行，无论变更是由 `npx cap migrate` 应用的，还是你按手动步骤完成的。

> Every app:

每个应用：

> - The project builds on Xcode 27 with no duplicate entry point error.
> - The app launches and renders your web app.
> - Backgrounding and foregrounding the app fires the JavaScript `pause` and `resume` events.

- 项目能在 Xcode 27 上构建，且没有重复入口的错误。
- 应用能启动并渲染你的 web 应用。
- 把应用切到后台再切回前台，会触发 JavaScript 的 `pause` 和 `resume` 事件。

> If your app locks the screen orientation:

如果你的应用锁定屏幕方向：

> - After `ScreenOrientation.lock()`, rotating the device leaves the app in the locked orientation.

- 在 `ScreenOrientation.lock()` 之后，旋转设备时应用仍保持在锁定的方向。

> If your app registers a custom URL scheme:

如果你的应用注册了自定义 URL scheme：

> - A link reaches the app both cold (app killed, then link tapped) and warm (app already running). Check both cases against the `appUrlOpen` listener and `App.getLaunchUrl()`.

- 链接在冷启动（应用已被杀死，然后点击链接）和热启动（应用已在运行）两种情况下都能到达应用。请针对 `appUrlOpen` 监听器和 `App.getLaunchUrl()` 分别检查这两种情况。

> If your app handles universal links:

如果你的应用处理通用链接：

> - An associated-domain link reaches the app and routes to the right screen, both cold and warm. Check the same two surfaces, `appUrlOpen` and `App.getLaunchUrl()`. Cold start is the case to watch: it arrives through `.onContinueUserActivity` rather than `.onOpenURL`, and a `SceneDelegate` that still implements `scene(_:continue:)` silently takes delivery away from it.

- 关联域链接在冷启动和热启动两种情况下都能到达应用并路由到正确的页面。检查同样两个入口：`appUrlOpen` 和 `App.getLaunchUrl()`。冷启动是尤其要留意的情况：它经由 `.onContinueUserActivity` 而不是 `.onOpenURL` 到达，而仍然实现了 `scene(_:continue:)` 的 `SceneDelegate` 会静默地把投递权拿走。

> If your app has custom native code:

如果你的应用有自定义原生代码：

> - The patterns in [Audit your custom native code](https://capacitorjs.com/docs/updating/9-0#audit-your-custom-native-code) are gone, and anything your old `SceneDelegate` or `AppDelegate` did still happens.

- [Audit your custom native code](https://capacitorjs.com/docs/updating/9-0#audit-your-custom-native-code) 中列出的模式已被清除，并且你旧 `SceneDelegate` 或 `AppDelegate` 所做的任何事情仍然会发生。

> CocoaPods Trunk is expected to become read-only on December 2, 2026. If you haven't already, consider [migrating your app to SPM](https://capacitorjs.com/docs/ios/spm#using-spm-in-an-existing-capacitor-project), which is the default for new Capacitor projects.

> 📌 **注意**：CocoaPods Trunk 预计将于 2026 年 12 月 2 日变为只读。如果你还没有这样做，请考虑[把应用迁移到 SPM](https://capacitorjs.com/docs/ios/spm#using-spm-in-an-existing-capacitor-project)，这也是新建 Capacitor 项目的默认方式。

## Android / Android

> The following guide describes how to upgrade your Capacitor 8 Android project to Capacitor 9.

以下指南说明如何将你的 Capacitor 8 Android 项目升级到 Capacitor 9。

### Upgrade Android Studio / 升级 Android Studio

> Capacitor 9 requires Android Studio 2026.1.4 or newer.

Capacitor 9 要求 Android Studio 2026.1.4 或更新版本。

> Once it's updated, Android Studio can assist with some of the updates related to gradle. To start, run `Tools -> AGP Upgrade Assistant` and choose `9.4.1` as the version to update on dropdown. Then click `Run selected steps`.

更新完成后，Android Studio 可以协助完成部分与 gradle 相关的更新。首先运行 `Tools -> AGP Upgrade Assistant`，在下拉框中选择 `9.4.1` 作为要更新到的版本。然后点击 `Run selected steps`。

![APG Upgrade Assistant](https://raw.githubusercontent.com/ionic-team/capacitor-docs/main/static/img/v6/docs/android/agp-upgrade-assistant.png)

### Clean up gradle.properties / 清理 gradle.properties

> AGP 9 changed the defaults of several `gradle.properties` flags, and the AGP Upgrade Assistant writes them back explicitly so your build keeps the AGP 8 behavior. A Capacitor app needs none of them: most are deprecated and will be removed in AGP 10, and a couple actively break a Capacitor 9 build (`android.builtInKotlin=false` turns off the Kotlin support that AGP 9 now bundles, and `android.sdk.defaultTargetSdkToCompileSdkIfUnset=false` stops AGP from inferring `targetSdkVersion`). Remove them:

AGP 9 改变了若干 `gradle.properties` 标志的默认值，而 AGP Upgrade Assistant 会把它们显式写回，好让你的构建保持 AGP 8 的行为。Capacitor 应用完全不需要它们：其中大多数已废弃并将在 AGP 10 中移除，还有几个会直接破坏 Capacitor 9 的构建（`android.builtInKotlin=false` 会关闭 AGP 9 现已捆绑的 Kotlin 支持，`android.sdk.defaultTargetSdkToCompileSdkIfUnset=false` 会阻止 AGP 推断 `targetSdkVersion`）。请移除它们：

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

### Update Android Project Variables / 更新 Android 项目变量

> In your `variables.gradle` file, update your values to the following new minimums

在 `variables.gradle` 文件中，把你的值更新为以下新的最低要求：

```groovy
minSdkVersion = 26
compileSdkVersion = 37
targetSdkVersion = 37
androidxActivityVersion = '1.13.0'
androidxAppCompatVersion = '1.8.0'
androidxCoordinatorLayoutVersion = '1.3.0'
androidxCoreVersion = '1.19.1'
androidxFragmentVersion = '1.9.1'
coreSplashScreenVersion = '1.2.0'
androidxWebkitVersion = '1.17.1'
junitVersion = '4.13.2'
androidxJunitVersion = '1.3.0'
androidxEspressoCoreVersion = '3.7.0'
cordovaAndroidVersion = '15.1.0'
```

### Remove targetSdkVersion from your app's build.gradle / 从应用的 build.gradle 中移除 targetSdkVersion

> AGP 9 infers `targetSdkVersion` from `compileSdkVersion` when it isn't set explicitly, therefore you can remove it:

当未显式设置时，AGP 9 会从 `compileSdkVersion` 推断 `targetSdkVersion`，因此你可以移除它：

```diff
defaultConfig {
    applicationId "com.getcapacitor.app"
    minSdkVersion rootProject.ext.minSdkVersion
-   targetSdkVersion rootProject.ext.targetSdkVersion
    versionCode 1
    versionName "1.0"
}
```

### Rename the default ProGuard file / 重命名默认的 ProGuard 文件

> AGP 9 removed `proguard-android.txt`. In your `app/build.gradle`, replace it with `proguard-android-optimize.txt`, which also enables ProGuard optimizations:

AGP 9 移除了 `proguard-android.txt`。在你的 `app/build.gradle` 中，把它替换为 `proguard-android-optimize.txt`，这同时也会启用 ProGuard 优化：

```diff
buildTypes {
    release {
        minifyEnabled false
-       proguardFiles getDefaultProguardFile('proguard-android.txt'), 'proguard-rules.pro'
+       proguardFiles getDefaultProguardFile('proguard-android-optimize.txt'), 'proguard-rules.pro'
    }
}
```

### Turn on R8 in release builds / 在发布构建中开启 R8

> New Capacitor 9 apps build their release with R8, which shrinks, optimizes and obfuscates the app's code, and `npx cap migrate` turns it on in existing apps. Google Play will [require code optimization](https://support.google.com/googleplay/android-developer/answer/17492799) for larger apps from February 2027. If you're migrating by hand, or `npx cap migrate` warns that it couldn't set `minifyEnabled`, set it in the release block of `app/build.gradle`:

新建的 Capacitor 9 应用会用 R8 构建其发布版本，R8 会裁剪、优化并混淆应用的代码，`npx cap migrate` 会在现有应用中开启它。从 2027 年 2 月起，Google Play 将[要求代码优化](https://support.google.com/googleplay/android-developer/answer/17492799)，适用于规模较大的应用。如果你是手动迁移，或者 `npx cap migrate` 警告说它无法设置 `minifyEnabled`，请在 `app/build.gradle` 的 release 块中设置它：

```diff
buildTypes {
    release {
-       minifyEnabled false
+       minifyEnabled true
        proguardFiles getDefaultProguardFile('proguard-android-optimize.txt'), 'proguard-rules.pro'
    }
}
```

> R8 only runs in release builds, so test a release build of your app after updating. If something fails only in release, see [Using R8](https://capacitorjs.com/docs/android/troubleshooting#using-r8). To keep R8 off, set `minifyEnabled false`.

R8 只在发布构建中运行，因此更新后请测试应用的发布构建。如果某些功能只在发布版本中失败，请参阅 [Using R8](https://capacitorjs.com/docs/android/troubleshooting#using-r8)。若想保持 R8 关闭，请设置 `minifyEnabled false`。

### Declare dependency versions in your app's build.gradle / 在应用的 build.gradle 中声明依赖版本

> Your `app/build.gradle` references version variables that are declared in the root project's `variables.gradle`, and relies on Gradle walking up the project hierarchy to resolve them. That implicit lookup is deprecated in Gradle 9.6 and becomes an error in Gradle 10, so declare them explicitly at the top of the file:

你的 `app/build.gradle` 引用了在根项目的 `variables.gradle` 中声明的版本变量，并依赖 Gradle 向上遍历项目层级来解析它们。该隐式查找在 Gradle 9.6 中已废弃，在 Gradle 10 中会变成错误，因此在文件顶部显式声明它们：

```diff
apply plugin: 'com.android.application'

+ def androidxAppCompatVersion = rootProject.ext.androidxAppCompatVersion
+ def androidxCoordinatorLayoutVersion = rootProject.ext.androidxCoordinatorLayoutVersion
+ def coreSplashScreenVersion = rootProject.ext.coreSplashScreenVersion
+ def junitVersion = rootProject.ext.junitVersion
+ def androidxJunitVersion = rootProject.ext.androidxJunitVersion
+ def androidxEspressoCoreVersion = rootProject.ext.androidxEspressoCoreVersion

android {
```

> Those are the variables the Capacitor template declares. If your app references any other variable from `variables.gradle`, for example a dependency version used by a local plugin, declare it here too.

这些是 Capacitor 模板所声明的变量。如果你的应用还引用了 `variables.gradle` 中的其他变量，例如某个本地插件使用的依赖版本，也请在这里声明它。

### Migrate core-ktx to core / 将 core-ktx 迁移到 core

> `androidx.core:core` 1.19.0 merges every extension function previously shipped in `core-ktx` into `core` itself, turning `core-ktx` into an empty compatibility artifact. If your app (or an old/community plugin it depends on) still explicitly depends on `core-ktx` with a version older than `1.19.0`, you may hit a duplicate class error at build time; remove it, or depend on `core` instead:

`androidx.core:core` 1.19.0 把此前在 `core-ktx` 中提供的所有扩展函数合并进了 `core` 本身，使 `core-ktx` 变成一个空的兼容性产物。如果你的应用（或它依赖的旧/社区插件）仍然显式依赖低于 `1.19.0` 的 `core-ktx`，构建时可能会遇到重复类错误；请移除它，或改为依赖 `core`：

```diff
dependencies {
-   implementation "androidx.core:core-ktx:1.17.0"
+   implementation "androidx.core:core:1.19.1"
}
```

### Update Kotlin and remove jcenter() / 更新 Kotlin 并移除 jcenter()

> AGP 9 bundles the Kotlin Gradle Plugin natively (Kotlin `2.2.10`) instead of requiring it to be applied as a separate plugin. If your `build.gradle` still applies `kotlin-android` directly or declares a standalone `kotlin-stdlib`/`kotlin-gradle-plugin` dependency, remove them — keeping them alongside AGP 9's built-in Kotlin causes a duplicate-plugin build failure:

AGP 9 原生捆绑了 Kotlin Gradle Plugin（Kotlin `2.2.10`），不再需要把它作为独立插件应用。如果你的 `build.gradle` 仍然直接应用 `kotlin-android`，或声明了独立的 `kotlin-stdlib`/`kotlin-gradle-plugin` 依赖，请移除它们——把它们与 AGP 9 内置的 Kotlin 并存会导致插件重复的构建失败：

```diff
buildscript {
    dependencies {
        classpath 'com.android.tools.build:gradle:9.4.1'
-       classpath "org.jetbrains.kotlin:kotlin-gradle-plugin:2.2.20"
    }
}
-apply plugin: 'kotlin-android'

dependencies {
-   implementation "org.jetbrains.kotlin:kotlin-stdlib:2.2.20"
}
```

> Gradle 9 also fully removes the `jcenter()` repository helper (redirected to Maven Central since 2024). Any `build.gradle` that still calls it fails at Gradle configuration time:

Gradle 9 还完全移除了 `jcenter()` 仓库辅助方法（自 2024 年起已重定向到 Maven Central）。任何仍在调用它的 `build.gradle` 都会在 Gradle 配置阶段失败：

```diff
repositories {
    google()
-   jcenter()
+   mavenCentral()
}
```

### Update google services plugin / 更新 google services 插件

```diff
# build.gradle

    dependencies {
        classpath 'com.android.tools.build:gradle:9.4.1'
-       classpath 'com.google.gms:google-services:4.4.4'
+       classpath 'com.google.gms:google-services:4.5.0'

```

### Update gradle plugin to 9.4.1 / 将 gradle 插件更新到 9.4.1

```diff
# build.gradle

    dependencies {
-       classpath 'com.android.tools.build:gradle:8.13.0'
+       classpath 'com.android.tools.build:gradle:9.4.1'

```

### Update gradle wrapper to 9.8.2 / 将 gradle wrapper 更新到 9.8.2

```diff
# gradle-wrapper.properties

distributionBase=GRADLE_USER_HOME
distributionPath=wrapper/dists
- distributionUrl=https\://services.gradle.org/distributions/gradle-8.14.3-all.zip
+ distributionUrl=https\://services.gradle.org/distributions/gradle-9.8.2-all.zip
zipStoreBase=GRADLE_USER_HOME
zipStorePath=wrapper/dists
```

> `npx cap migrate` also regenerates the wrapper JAR and scripts. To do the same by hand, run this from the `android` folder after editing the file:

`npx cap migrate` 还会重新生成 wrapper 的 JAR 和脚本。要手动完成同样的操作，请在编辑该文件后从 `android` 文件夹运行：

```sh
./gradlew wrapper --gradle-version 9.8.2 --distribution-type all
```

### Enable edge-to-edge / 启用 edge-to-edge

> The Capacitor 9 Android template enables edge-to-edge in `MainActivity`. The System Bars plugin needs it to apply the safe area insets whenever `insetsHandling` isn't `'disable'`, including the new `'native'` default — see [System Bars](https://capacitorjs.com/docs/updating/9-0#system-bars).

Capacitor 9 的 Android 模板在 `MainActivity` 中启用 edge-to-edge。只要 `insetsHandling` 不是 `'disable'`（包括新的 `'native'` 默认值），System Bars 插件就需要它来应用安全区内边距——参见 [System Bars](https://capacitorjs.com/docs/updating/9-0#system-bars)。

> `npx cap migrate` makes the change in the Activity that extends `BridgeActivity`. If the Activity already overrides `onCreate`, it adds the call right after `super.onCreate(...)`; otherwise it adds an `onCreate` override. It adds the Java or Kotlin imports based on the file extension.

`npx cap migrate` 会在继承 `BridgeActivity` 的 Activity 中做出该变更。如果该 Activity 已经重写了 `onCreate`，它会把调用加在 `super.onCreate(...)` 之后；否则它会添加一个 `onCreate` 重写。它会根据文件扩展名添加 Java 或 Kotlin 的 import。

> The migrator skips the change and prints the manual step when no file in `android/app/src/main/java` references `BridgeActivity`, or more than one does (a local plugin that casts to `BridgeActivity` counts too). It does the same when the Activity has no class body to add `onCreate` to, like a Kotlin `class MainActivity : BridgeActivity()`. It also leaves the Activity alone when it already enables edge-to-edge, or when your Capacitor config sets `plugins.SystemBars.insetsHandling` to `'disable'`, since your own code is then handling the insets.

当 `android/app/src/main/java` 中没有任何文件引用 `BridgeActivity`，或有多个文件引用时（某个转换为 `BridgeActivity` 的本地插件也算一个），迁移工具会跳过该变更并打印手动步骤。当 Activity 没有类体可用来添加 `onCreate` 时（例如 Kotlin 的 `class MainActivity : BridgeActivity()`），它也会这样做。当该 Activity 已启用 edge-to-edge，或者你的 Capacitor 配置把 `plugins.SystemBars.insetsHandling` 设为 `'disable'`（此时由你自己的代码处理内边距）时，它也不会改动该 Activity。

> To make the change by hand in a Java `MainActivity`:

要在 Java 的 `MainActivity` 中手动做出该变更：

```diff
 package com.example.app;

+import android.os.Bundle;
+import androidx.activity.EdgeToEdge;
 import com.getcapacitor.BridgeActivity;

-public class MainActivity extends BridgeActivity {}
+public class MainActivity extends BridgeActivity {
+
+    @Override
+    protected void onCreate(Bundle savedInstanceState) {
+        super.onCreate(savedInstanceState);
+        EdgeToEdge.enable(this);
+    }
+}
```

> In a Kotlin `MainActivity`:

在 Kotlin 的 `MainActivity` 中：

```diff
 package com.example.app

+import android.os.Bundle
+import androidx.activity.enableEdgeToEdge
 import com.getcapacitor.BridgeActivity

-class MainActivity : BridgeActivity()
+class MainActivity : BridgeActivity() {
+    override fun onCreate(savedInstanceState: Bundle?) {
+        super.onCreate(savedInstanceState)
+        enableEdgeToEdge()
+    }
+}
```

> If your `MainActivity` already overrides `onCreate`, add only the imports and the `EdgeToEdge.enable(this)` or `enableEdgeToEdge()` call, right after `super.onCreate(...)`.

如果你的 `MainActivity` 已经重写了 `onCreate`，只需添加 import 以及 `EdgeToEdge.enable(this)` 或 `enableEdgeToEdge()` 调用，紧跟在 `super.onCreate(...)` 之后。

### Request the local network permission (Android 17) / 请求本地网络权限（Android 17）

> Capacitor 9 projects target API 37 (Android 17), as set in [Update Android Project Variables](https://capacitorjs.com/docs/updating/9-0#update-android-project-variables). Apps that target API 37 need the `ACCESS_LOCAL_NETWORK` runtime permission to connect to devices on the local network, such as a local server, a printer, or a smart-home device. Without it, those connections time out or fail without a clear error. Connections to the internet are not affected.

Capacitor 9 项目以 API 37（Android 17）为目标，如 [Update Android Project Variables](https://capacitorjs.com/docs/updating/9-0#update-android-project-variables) 中所设置。以 API 37 为目标的应用需要 `ACCESS_LOCAL_NETWORK` 运行时权限才能连接本地网络上的设备，例如本地服务器、打印机或智能家居设备。没有该权限，这些连接会超时或失败，且没有明确的错误。对互联网的连接不受影响。

> If your app's own code doesn't talk to devices on the local network, you don't need to change anything for this. If it does, declare the permission in `AndroidManifest.xml` and request it at runtime before the first request:

如果你应用自身的代码不与本地网络上的设备通信，你不需要为此做任何改动。如果确实需要，请在 `AndroidManifest.xml` 中声明该权限，并在第一次请求之前的运行期请求它：

```xml
<uses-permission android:name="android.permission.ACCESS_LOCAL_NETWORK" />
```

> Capacitor doesn't include a plugin for requesting this permission. See [Accessing Devices on the Local Network](https://capacitorjs.com/docs/android/configuration#accessing-devices-on-the-local-network) for the details.

Capacitor 不包含用于请求该权限的插件。详情请参阅 [Accessing Devices on the Local Network](https://capacitorjs.com/docs/android/configuration#accessing-devices-on-the-local-network)。

> If you use Live Reload with a local network address (`server.url` or `npx cap run --url`), see [Live Reload on Android 17](https://capacitorjs.com/docs/guides/live-reload#live-reload-on-android-17).

如果你对本地网络地址（`server.url` 或 `npx cap run --url`）使用实时重载，请参阅 [Live Reload on Android 17](https://capacitorjs.com/docs/guides/live-reload#live-reload-on-android-17)。

## Plugins / 插件

> Plugins have been updated to version 9.0.0, make sure to update them to use latest version.

插件已更新到 9.0.0 版本，请确保把它们更新到最新版本。

> The following plugin functionality has been modified or removed. Update your code accordingly.

以下插件功能已被修改或移除。请相应地更新你的代码。

### Action Sheet / Action Sheet（操作表）

> - `androidxMaterialVersion` variable has been updated to `1.14.0`.

- `androidxMaterialVersion` 变量已更新为 `1.14.0`。

### Barcode Scanner / Barcode Scanner（条码扫描器）

> - `kotlinxCoroutinesVersion` variable has been updated to `1.11.0`.

- `kotlinxCoroutinesVersion` 变量已更新为 `1.11.0`。

### Browser / Browser（浏览器）

> - `androidxBrowserVersion` variable has been updated to `1.10.0`.

- `androidxBrowserVersion` 变量已更新为 `1.10.0`。

### Camera / Camera（相机）

> - `androidxExifInterfaceVersion` variable has been updated to `1.4.2`.
> - `androidxMaterialVersion` variable has been updated to `1.14.0`.

- `androidxExifInterfaceVersion` 变量已更新为 `1.4.2`。
- `androidxMaterialVersion` 变量已更新为 `1.14.0`。

### Contacts / Contacts（联系人）

> - While this plugin had no breaking changes, Google Play is enforcing limitations around the Contacts Permissions for Android, which may require you to change your app. For more information, refer to the [Contacts plugin documentation](https://capacitorjs.com/docs/apis/contacts#android).

- 虽然该插件没有破坏性变更，但 Google Play 正在对 Android 的联系人权限施加限制，这可能要求你修改应用。更多信息请参阅 [Contacts 插件文档](https://capacitorjs.com/docs/apis/contacts#android)。

### Geolocation / Geolocation（地理位置）

> - `playServicesLocationVersion` variable has been updated to `21.4.0`.
> - `kotlinxCoroutinesVersion` variable has been updated to `1.11.0`.

- `playServicesLocationVersion` 变量已更新为 `21.4.0`。
- `kotlinxCoroutinesVersion` 变量已更新为 `1.11.0`。

### Google Maps / Google Maps（Google 地图）

> - `kotlinxCoroutinesVersion` variable has been updated to `1.11.0`.
> - `googleMapsPlayServicesVersion` variable has been updated to `20.1.0`.
> - `googleMapsUtilsVersion` variable has been updated to `5.0.0`.
> - `googleMapsKtxVersion` and `googleMapsUtilsKtxVersion` variables have been updated to `6.0.1`.

- `kotlinxCoroutinesVersion` 变量已更新为 `1.11.0`。
- `googleMapsPlayServicesVersion` 变量已更新为 `20.1.0`。
- `googleMapsUtilsVersion` 变量已更新为 `5.0.0`。
- `googleMapsKtxVersion` 和 `googleMapsUtilsKtxVersion` 变量已更新为 `6.0.1`。

### InAppBrowser / InAppBrowser（应用内浏览器）

> - **(Android only)** Plugin version 5.0.0 no longer declares `ACCESS_COARSE_LOCATION` nor `ACCESS_FINE_LOCATION`. This was done because [Google Play is enforcing restrictions on Location Permission](https://support.google.com/googleplay/android-developer/answer/16909972#location-permissions), and location access is not part of the plugin's core functionality. If you require location access in webpages opened in the InAppBrowser's WebView, you may need to add those permissions to your app's `AndroidManifest.xml`. If you add both `COARSE` and `FINE` to the manifest, keep in mind you may need to submit a declaration to publish to the Play Store; alternatively, if approximate location is sufficient, consider adding `ACCESS_COARSE_LOCATION` only.
> - `androidxBrowserVersion` variable has been updated to `1.10.0`.

- **（仅 Android）** 插件 5.0.0 版本不再声明 `ACCESS_COARSE_LOCATION` 和 `ACCESS_FINE_LOCATION`。这样做的原因是 [Google Play 正在对位置权限施加限制](https://support.google.com/googleplay/android-developer/answer/16909972#location-permissions)，而位置访问并非该插件的核心功能。如果你需要在 InAppBrowser 的 WebView 所打开的网页中访问位置，可能需要把这些权限添加到应用的 `AndroidManifest.xml` 中。如果你把 `COARSE` 和 `FINE` 都添加到 manifest，请注意你可能需要提交一份声明才能在 Play Store 发布；另外，如果粗略位置已足够，可以考虑只添加 `ACCESS_COARSE_LOCATION`。
- `androidxBrowserVersion` 变量已更新为 `1.10.0`。

### Push Notifications / Push Notifications（推送通知）

> The deprecated `alert` presentation option is no longer supported on iOS. Use `banner` and/or `list` instead.

已废弃的 `alert` 展示选项在 iOS 上不再受支持。请改用 `banner` 和/或 `list`。

### Splash Screen / Splash Screen（启动画面）

> The default value of `launchFadeOutDuration` on Android has changed from `200` to `0`, since the previous default could block UI changes made immediately after `SplashScreen.hide()`. If your app relies on the previous 200ms fade-out animation, set `launchFadeOutDuration: 200` explicitly in your Capacitor config.

Android 上 `launchFadeOutDuration` 的默认值已从 `200` 变为 `0`，因为此前的默认值可能会阻塞在 `SplashScreen.hide()` 之后立即进行的 UI 变更。如果你的应用依赖此前 200ms 的淡出动画，请在 Capacitor 配置中显式设置 `launchFadeOutDuration: 200`。

### System Bars / System Bars（系统栏）

> The [System Bars](https://capacitorjs.com/docs/apis/system-bars) plugin ships with Capacitor, and the default value of its `insetsHandling` option on Android has changed from `'css'` to `'native'`. Both handle the safe area insets, but `'native'` no longer injects the `--safe-area-inset-*` CSS variables into the web view, which can shift layouts that depend on them. If your app's CSS reads those variables, switch it to the standard `env(safe-area-inset-*)` values, or keep the previous behavior by setting `plugins.SystemBars.insetsHandling` to `'css'` in your Capacitor config.

[System Bars](https://capacitorjs.com/docs/apis/system-bars) 插件随 Capacitor 一起提供，它在 Android 上 `insetsHandling` 选项的默认值已从 `'css'` 变为 `'native'`。两者都会处理安全区内边距，但 `'native'` 不再向 web view 注入 `--safe-area-inset-*` CSS 变量，这可能会让依赖它们的布局发生位移。如果你应用的 CSS 读取这些变量，请改用标准的 `env(safe-area-inset-*)` 值；或者在 Capacitor 配置中把 `plugins.SystemBars.insetsHandling` 设为 `'css'`，以保持此前行为。

> Both `'native'` and `'css'` rely on edge-to-edge being enabled in your `MainActivity` — see [Enable edge-to-edge](https://capacitorjs.com/docs/updating/9-0#enable-edge-to-edge). An unknown `insetsHandling` value now also falls back to `'native'`.

`'native'` 和 `'css'` 都依赖于在你的 `MainActivity` 中启用 edge-to-edge——参见 [Enable edge-to-edge](https://capacitorjs.com/docs/updating/9-0#enable-edge-to-edge)。未知的 `insetsHandling` 值现在也会回退到 `'native'`。

