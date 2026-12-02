import Foundation
import UIKit
import WebKit
import Capacitor

/**
 * 返回键插件（iOS 侧）。
 *
 * iOS 没有硬件返回键，所以这里不提供"拦截"能力（`enable/disable` 仅记录状态，
 * 供 JS 统一调用）；`canGoBack/goBack` 基于 WKWebView 的历史可用；
 * `exitApp` 会 reject（Apple 不允许第三方 App 主动退出）；
 * `minimizeApp` 无对应概念，直接 resolve。
 */
@objc(BackButtonPlugin)
public class BackButtonPlugin: CAPPlugin, CAPBridgedPlugin {
    public let identifier = "BackButtonPlugin"
    public let jsName = "BackButton"
    public let pluginMethods: [CAPPluginMethod] = [
        CAPPluginMethod(name: "enable", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "disable", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "isEnabled", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "canGoBack", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "goBack", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "exitApp", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "minimizeApp", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "setSwipeBackEnabled", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "getSwipeBackEnabled", returnType: CAPPluginReturnPromise)
    ]

    private var enabled = false
    private var swipeBackEnabled = false
    private var edgePan: UIScreenEdgePanGestureRecognizer?
    /// 去重：native 手势和 JS 兜底可能同时识别同一次滑动，只派发一次事件。
    private var lastBackEventAt: TimeInterval = 0

    @objc public func enable(_ call: CAPPluginCall) {
        enabled = true
        setSwipeBack(true)
        call.resolve(["enabled": true])
    }

    @objc public func disable(_ call: CAPPluginCall) {
        enabled = false
        setSwipeBack(false)
        call.resolve(["enabled": false])
    }

    @objc public func setSwipeBackEnabled(_ call: CAPPluginCall) {
        let value = call.getBool("enabled", true)
        setSwipeBack(value)
        call.resolve(["enabled": value])
    }

    @objc public func getSwipeBackEnabled(_ call: CAPPluginCall) {
        call.resolve(["enabled": swipeBackEnabled])
    }

    /// 开启/关闭侧滑返回。
    ///
    /// `allowsBackForwardNavigationGestures` 只对 WKWebView 的**整页历史**生效；
    /// 本项目是 Vue Router SPA（`capacitor://localhost`），路由切换不产生 WebView 历史，
    /// 所以只开这个属性时用户看不到任何侧滑效果。
    ///
    /// 这里额外装一个左边缘 `UIScreenEdgePanGestureRecognizer`：松手时**只派发
    /// `backButton` 事件**，由 JS 监听器决定后退/最小化/自定义动作（与 Android 一致）。
    /// 代价是手势不是 Safari 那种可交互的转场动画（WebView 没有暴露对应进度 API）。
    private func setSwipeBack(_ value: Bool) {
        swipeBackEnabled = value
        DispatchQueue.main.async { [weak self] in
            guard let self, let webView = self.bridge?.webView else { return }
            // 不让系统原生手势和自定义边缘手势同时触发，避免一次侧滑退两页。
            webView.allowsBackForwardNavigationGestures = false
            let controller = webView.configuration.userContentController
            controller.removeScriptMessageHandler(forName: "capBackSwipe")
            let host = webView.scrollView
            if value {
                if self.edgePan == nil {
                    let gesture = UIScreenEdgePanGestureRecognizer(
                        target: self,
                        action: #selector(self.handleEdgePan(_:))
                    )
                    gesture.edges = .left
                    gesture.maximumNumberOfTouches = 1
                    gesture.cancelsTouchesInView = false
                    gesture.delegate = self
                    // 触摸实际落在 scrollView 上；装在 webView 上时会被内部的
                    // panGestureRecognizer 抢走，模拟器/真机都收不到 .ended。
                    host.addGestureRecognizer(gesture)
                    self.edgePan = gesture
                    CAPLog.print("[BackButton] edge swipe installed on scrollView")
                }
                self.edgePan?.isEnabled = true
                controller.add(self, name: "capBackSwipe")
                self.installJsFallback(webView)
            } else {
                if let gesture = self.edgePan {
                    host.removeGestureRecognizer(gesture)
                }
                self.edgePan = nil
                webView.evaluateJavaScript(
                    "window.__capBackSwipeEnabled = false;",
                    completionHandler: nil
                )
            }
        }
    }

    /// 统一出口：native 手势与 JS 兜底都只派发 `backButton` 事件，不替 JS 导航。
    private func emitBackButton() {
        let now = Date().timeIntervalSince1970
        guard now - lastBackEventAt > 0.4 else { return }
        lastBackEventAt = now
        let canGoBack = bridge?.webView?.canGoBack ?? false
        notifyListeners("backButton", data: ["canGoBack": canGoBack])
    }

    /// WebView 内部手势偶尔会吞掉边缘触摸，且模拟器里 UIScreenEdgePanGestureRecognizer
    /// 不一定能收到 .ended；再加一层纯 JS 左边缘滑动兜底。
    /// 识别成功后通过 WKScriptMessageHandler 回到 native，最终仍然派发 backButton 事件。
    private func installJsFallback(_ webView: WKWebView) {
        let js = """
        (function () {
          window.__capBackSwipeEnabled = true;
          if (window.__capBackSwipeInstalled) { return; }
          window.__capBackSwipeInstalled = true;
          var x0 = 0, y0 = 0, t0 = 0, active = false;
          document.addEventListener('touchstart', function (e) {
            if (!window.__capBackSwipeEnabled || e.touches.length !== 1) { return; }
            var t = e.touches[0];
            if (t.clientX <= 24) {
              active = true; x0 = t.clientX; y0 = t.clientY; t0 = Date.now();
            }
          }, { passive: true, capture: true });
          document.addEventListener('touchend', function (e) {
            if (!active) { return; }
            active = false;
            if (!window.__capBackSwipeEnabled) { return; }
            var t = e.changedTouches[0];
            var dx = t.clientX - x0;
            var dy = Math.abs(t.clientY - y0);
            if (dx > 60 && dy < 80 && Date.now() - t0 < 800) {
              if (window.webkit && window.webkit.messageHandlers &&
                  window.webkit.messageHandlers.capBackSwipe) {
                window.webkit.messageHandlers.capBackSwipe.postMessage(1);
              }
            }
          }, { passive: true, capture: true });
        })();
        """
        webView.evaluateJavaScript(js, completionHandler: nil)
    }

    @objc private func handleEdgePan(_ gesture: UIScreenEdgePanGestureRecognizer) {
        guard gesture.state == .ended else { return }
        let translation = gesture.translation(in: gesture.view).x
        let velocity = gesture.velocity(in: gesture.view).x
        guard translation > 60 || velocity > 500 else { return }
        guard let webView = bridge?.webView else { return }
        CAPLog.print("[BackButton] edge pan ended, translation=\(translation)")
        // API 约定：手势只负责"触发 backButton 事件"，不替 JS 做路由决定。
        // JS 监听器可以 router.back() / goBack() / minimizeApp() / 自定义。
        DispatchQueue.main.async {
            self.emitBackButton()
        }
    }

    @objc public func isEnabled(_ call: CAPPluginCall) {
        call.resolve(["enabled": enabled])
    }

    @objc public func canGoBack(_ call: CAPPluginCall) {
        call.resolve(["canGoBack": bridge?.webView?.canGoBack ?? false])
    }

    @objc public func goBack(_ call: CAPPluginCall) {
        guard let webView = bridge?.webView else {
            call.resolve(["wentBack": false])
            return
        }
        DispatchQueue.main.async {
            let wentBack = webView.canGoBack
            if wentBack {
                webView.goBack()
            }
            call.resolve(["wentBack": wentBack])
        }
    }

    @objc public func exitApp(_ call: CAPPluginCall) {
        call.reject("exitApp 在 iOS 上不可用：Apple 不允许第三方 App 主动退出")
    }

    @objc public func minimizeApp(_ call: CAPPluginCall) {
        call.resolve()
    }
}


extension BackButtonPlugin: UIGestureRecognizerDelegate {
    public func gestureRecognizer(
        _ gestureRecognizer: UIGestureRecognizer,
        shouldRecognizeSimultaneouslyWith otherGestureRecognizer: UIGestureRecognizer
    ) -> Bool {
        true
    }
}


extension BackButtonPlugin: WKScriptMessageHandler {
    /// JS 左边缘手势兜底 -> native；统一在这里派发 backButton 事件。
    public func userContentController(
        _ userContentController: WKUserContentController,
        didReceive message: WKScriptMessage
    ) {
        guard message.name == "capBackSwipe" else { return }
        emitBackButton()
    }
}
