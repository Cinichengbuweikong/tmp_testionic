// swift-tools-version: 5.9
import PackageDescription

// DO NOT MODIFY THIS FILE - managed by Capacitor CLI commands
let package = Package(
    name: "CapApp-SPM",
    platforms: [.iOS(.v15)],
    products: [
        .library(
            name: "CapApp-SPM",
            targets: ["CapApp-SPM"])
    ],
    dependencies: [
        .package(url: "https://github.com/ionic-team/capacitor-swift-pm.git", exact: "8.6.0"),
        .package(name: "CapacitorStatusBar", path: "../../../node_modules/@capacitor/status-bar"),
        .package(name: "CapacitorAutomation", path: "../../../plugins/capacitor-automation"),
        .package(name: "CapacitorBackButton", path: "../../../plugins/capacitor-back-button"),
        .package(name: "CapacitorBackgroundKeepalive", path: "../../../plugins/capacitor-background-keepalive"),
        .package(name: "CapacitorCppBridge", path: "../../../plugins/capacitor-cpp-bridge"),
        .package(name: "CapacitorDataChannel", path: "../../../plugins/capacitor-data-channel"),
        .package(name: "CapacitorForegroundState", path: "../../../plugins/capacitor-foreground-state"),
        .package(name: "CapacitorFullscreen", path: "../../../plugins/capacitor-fullscreen"),
        .package(name: "CapacitorKeyboardAvoiding", path: "../../../plugins/capacitor-keyboard-avoiding"),
        .package(name: "CapacitorLinux", path: "../../../plugins/capacitor-linux"),
        .package(name: "CapacitorLiveUpdate", path: "../../../plugins/capacitor-live-update"),
        .package(name: "CapacitorLocalServer", path: "../../../plugins/capacitor-local-server"),
        .package(name: "CapacitorMyPlugin", path: "../../../plugins/capacitor-my-plugin"),
        .package(name: "CapacitorNativeBasics", path: "../../../plugins/capacitor-native-basics"),
        .package(name: "CapacitorNativeFiles", path: "../../../plugins/capacitor-native-files"),
        .package(name: "CapacitorNativeRotation", path: "../../../plugins/capacitor-native-rotation"),
        .package(name: "CapacitorNativeStatusbar", path: "../../../plugins/capacitor-native-statusbar"),
        .package(name: "CapacitorPermissions", path: "../../../plugins/capacitor-permissions"),
        .package(name: "CapacitorPython", path: "../../../plugins/capacitor-python"),
        .package(name: "CapacitorSecureStorage", path: "../../../plugins/capacitor-secure-storage"),
        .package(name: "CapacitorSetForceDark", path: "../../../plugins/capacitor-set-force-dark"),
        .package(name: "CapacitorSystemInfo", path: "../../../plugins/capacitor-system-info"),
        .package(name: "CapacitorWebviewToEdge", path: "../../../plugins/capacitor-webview-to-edge"),
        .package(name: "CapacitorXterm", path: "../../../plugins/capacitor-xterm")
    ],
    targets: [
        .target(
            name: "CapApp-SPM",
            dependencies: [
                .product(name: "Capacitor", package: "capacitor-swift-pm"),
                .product(name: "Cordova", package: "capacitor-swift-pm"),
                .product(name: "CapacitorStatusBar", package: "CapacitorStatusBar"),
                .product(name: "CapacitorAutomation", package: "CapacitorAutomation"),
                .product(name: "CapacitorBackButton", package: "CapacitorBackButton"),
                .product(name: "CapacitorBackgroundKeepalive", package: "CapacitorBackgroundKeepalive"),
                .product(name: "CapacitorCppBridge", package: "CapacitorCppBridge"),
                .product(name: "CapacitorDataChannel", package: "CapacitorDataChannel"),
                .product(name: "CapacitorForegroundState", package: "CapacitorForegroundState"),
                .product(name: "CapacitorFullscreen", package: "CapacitorFullscreen"),
                .product(name: "CapacitorKeyboardAvoiding", package: "CapacitorKeyboardAvoiding"),
                .product(name: "CapacitorLinux", package: "CapacitorLinux"),
                .product(name: "CapacitorLiveUpdate", package: "CapacitorLiveUpdate"),
                .product(name: "CapacitorLocalServer", package: "CapacitorLocalServer"),
                .product(name: "CapacitorMyPlugin", package: "CapacitorMyPlugin"),
                .product(name: "CapacitorNativeBasics", package: "CapacitorNativeBasics"),
                .product(name: "CapacitorNativeFiles", package: "CapacitorNativeFiles"),
                .product(name: "CapacitorNativeRotation", package: "CapacitorNativeRotation"),
                .product(name: "CapacitorNativeStatusbar", package: "CapacitorNativeStatusbar"),
                .product(name: "CapacitorPermissions", package: "CapacitorPermissions"),
                .product(name: "CapacitorPython", package: "CapacitorPython"),
                .product(name: "CapacitorSecureStorage", package: "CapacitorSecureStorage"),
                .product(name: "CapacitorSetForceDark", package: "CapacitorSetForceDark"),
                .product(name: "CapacitorSystemInfo", package: "CapacitorSystemInfo"),
                .product(name: "CapacitorWebviewToEdge", package: "CapacitorWebviewToEdge"),
                .product(name: "CapacitorXterm", package: "CapacitorXterm")
            ]
        )
    ]
)
