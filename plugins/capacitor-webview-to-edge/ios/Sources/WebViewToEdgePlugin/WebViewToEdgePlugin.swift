import Foundation
import UIKit
import Capacitor

/**
 * WebViewToEdge 插件（iOS 侧，jsName = "WebViewToEdge"）。
 *
 * ============================ 这个插件解决什么 ============================
 *
 * 让 WebView 的内容铺满整屏、延伸到状态栏/底部 Home Indicator 下面
 * （不是隐藏系统栏的"全屏模式"），并且把安全区数值交给页面。
 *
 * iOS 的情况和 Android 不同：
 *   - Capacitor 的 `contentInsetAdjustmentBehavior` 默认就是 `.never`，
 *     WKWebView 本来就是铺满整屏的；页面只要写 `viewport-fit=cover` 就能拿到 `env(safe-area-inset-*)`。
 *   - 所以本插件在 iOS 上主要是：
 *       1. enable  → 确保 `.never`（内容贴边）；
 *          disable → 设为 `.automatic`（内容让出安全区，语义和 Android 的关闭一致）；
 *       2. 把 `safeAreaInsets` 写进 `--safe-area-inset-*` CSS 变量，和 Android 保持同一套用法；
 *       3. 旋转 / 前后台切换 / 布局变化时重新注入并派发 `insetsChanged`。
 *
 * ============================ 使用方式 ============================
 *
 * <pre>
 *   import { WebViewToEdge } from 'capacitor-webview-to-edge';
 *
 *   await WebViewToEdge.enable();
 *   const insets = await WebViewToEdge.getInsets(); // { top, right, bottom, left }
 * </pre>
 *
 * 页面里给顶部内容留空间：
 *
 * <pre>
 *   .header {
 *     padding-top: var(--safe-area-inset-top, env(safe-area-inset-top, 0px));
 *   }
 * </pre>
 */
@objc(WebViewToEdgePlugin)
public class WebViewToEdgePlugin: CAPPlugin, CAPBridgedPlugin {
    public let identifier = "WebViewToEdgePlugin"
    public let jsName = "WebViewToEdge"
    public let pluginMethods: [CAPPluginMethod] = [
        CAPPluginMethod(name: "enable", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "disable", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "setEnabled", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "isEnabled", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "getInsets", returnType: CAPPluginReturnPromise)
    ]

    /// 是否开启"内容延伸到屏幕边缘"，默认关闭。
    private var enabled = false
    /// 是否至少调用过一次 enable/disable；没调用前保持 App 的初始布局不变。
    private var hasToggled = false

    /// 上次派发过的安全区，用于去重。
    private var lastInsets = UIEdgeInsets.zero
    private var hasMeasured = false

    private var layoutObserver: LayoutObserverView?

    // MARK: - Lifecycle

    override public func load() {
        DispatchQueue.main.async { [weak self] in
            self?.installLayoutObserver()
            self?.updateInsets()
        }

        NotificationCenter.default.addObserver(
            self,
            selector: #selector(handleDidBecomeActive),
            name: UIApplication.didBecomeActiveNotification,
            object: nil
        )
    }

    deinit {
        NotificationCenter.default.removeObserver(self)
    }

    @objc private func handleDidBecomeActive() {
        updateInsets()
    }

    // MARK: - Plugin methods

    @objc func enable(_ call: CAPPluginCall) {
        setEnabledInternal(true, call: call)
    }

    @objc func disable(_ call: CAPPluginCall) {
        setEnabledInternal(false, call: call)
    }

    @objc func setEnabled(_ call: CAPPluginCall) {
        setEnabledInternal(call.getBool("enabled") ?? false, call: call)
    }

    @objc func isEnabled(_ call: CAPPluginCall) {
        call.resolve(["enabled": enabled])
    }

    @objc func getInsets(_ call: CAPPluginCall) {
        DispatchQueue.main.async { [weak self] in
            guard let self else {
                call.reject("Plugin deallocated")
                return
            }
            self.updateInsets()
            call.resolve(self.insetsDictionary(self.currentSafeAreaInsets()))
        }
    }

    // MARK: - Core

    private func setEnabledInternal(_ value: Bool, call: CAPPluginCall) {
        DispatchQueue.main.async { [weak self] in
            guard let self else {
                call.reject("Plugin deallocated")
                return
            }
            self.enabled = value
            self.hasToggled = true
            self.applyContentInsetBehavior()
            self.updateInsets()
            call.resolve([
                "enabled": self.enabled,
                "insets": self.insetsDictionary(self.currentSafeAreaInsets())
            ])
        }
    }

    /**
     * iOS 上 Capacitor 默认就是 `.never`（WebView 本身铺满整屏），所以 enable/disable
     * 不能只切 `contentInsetAdjustmentBehavior`，否则两者看起来都没变化。
     *
     * - enable：内容贴边，`contentInset = .zero`；
     * - disable：显式把顶部/底部安全区加回 `contentInset`，让内容"让出"状态栏/Home Indicator，
     *   与 Android 的关闭语义一致（而不是依赖 `.automatic` 在 WKWebView 上的不确定行为）。
     *
     * `contentInsetAdjustmentBehavior` 始终是 `.never`，避免系统再叠加一份 safeArea。
     */
    private func applyContentInsetBehavior() {
        guard let webView = bridge?.webView else {
            return
        }
        let insets = currentSafeAreaInsets()
        webView.scrollView.contentInsetAdjustmentBehavior = .never
        let contentInset = enabled
            ? .zero
            : UIEdgeInsets(top: insets.top, left: 0, bottom: insets.bottom, right: 0)
        webView.scrollView.contentInset = contentInset
        webView.scrollView.scrollIndicatorInsets = contentInset
    }

    private func currentSafeAreaInsets() -> UIEdgeInsets {
        bridge?.viewController?.view.safeAreaInsets ?? .zero
    }

    /// 重新读取安全区：变化时注入 CSS 变量并派发 insetsChanged。
    private func updateInsets() {
        let insets = currentSafeAreaInsets()
        // 关闭状态下旋转/安全区变化时，contentInset 也要跟着更新。
        if hasToggled && !enabled {
            applyContentInsetBehavior()
        }
        injectCssVariables(insets)

        let changed =
            !hasMeasured ||
            insets.top != lastInsets.top ||
            insets.right != lastInsets.right ||
            insets.bottom != lastInsets.bottom ||
            insets.left != lastInsets.left

        lastInsets = insets
        hasMeasured = true

        if changed {
            notifyListeners("insetsChanged", data: insetsDictionary(insets))
        }
    }

    /// 把安全区写进页面的 CSS 变量（单位 pt，等价 CSS px）。
    private func injectCssVariables(_ insets: UIEdgeInsets) {
        guard let webView = bridge?.webView else {
            return
        }
        let js = """
        (function () {
          var root = document.documentElement;
          if (!root) { return; }
          root.style.setProperty('--safe-area-inset-top', '\(insets.top)px');
          root.style.setProperty('--safe-area-inset-right', '\(insets.right)px');
          root.style.setProperty('--safe-area-inset-bottom', '\(insets.bottom)px');
          root.style.setProperty('--safe-area-inset-left', '\(insets.left)px');
        })();
        """
        DispatchQueue.main.async {
            webView.evaluateJavaScript(js, completionHandler: nil)
        }
    }

    private func insetsDictionary(_ insets: UIEdgeInsets) -> [String: Any] {
        [
            "top": Double(insets.top),
            "right": Double(insets.right),
            "bottom": Double(insets.bottom),
            "left": Double(insets.left)
        ]
    }

    // MARK: - Layout observer

    private func installLayoutObserver() {
        guard layoutObserver == nil, let host = bridge?.viewController?.view else {
            return
        }
        let observer = LayoutObserverView()
        observer.isHidden = true
        observer.frame = .zero
        observer.onLayout = { [weak self] in
            self?.updateInsets()
        }
        host.addSubview(observer)
        layoutObserver = observer
    }

    /// 隐藏视图，只用来感知父视图布局变化（旋转、分屏、安全区变化等）。
    private class LayoutObserverView: UIView {
        var onLayout: (() -> Void)?

        override func layoutSubviews() {
            super.layoutSubviews()
            onLayout?()
        }
    }
}
