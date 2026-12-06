import Foundation
import UIKit
import Capacitor

/**
 * capacitor-xtermjs 的 iOS 原生侧。
 *
 * 终端渲染（xterm.js）完全在 WebView 里，原生不参与。这里只补 WebView 做不好的四件事：
 * 系统剪贴板（读/写）、常亮屏（`isIdleTimerDisabled`）、触感反馈、用系统浏览器打开链接。
 *
 * 所有 UIKit 操作都切到主线程；`CAPPluginCall` 可以从主线程 resolve。
 */
@objc(XtermPlugin)
public class XtermPlugin: CAPPlugin, CAPBridgedPlugin {
    public let identifier = "XtermPlugin"
    public let jsName = "Xterm"
    public let pluginMethods: [CAPPluginMethod] = [
        CAPPluginMethod(name: "getCapabilities", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "copyToClipboard", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "readClipboard", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "keepScreenOn", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "hapticFeedback", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "openExternal", returnType: CAPPluginReturnPromise)
    ]

    /// 探测原生能力（WebView 侧据此决定是否显示复制/粘贴/常亮按钮）。
    @objc func getCapabilities(_ call: CAPPluginCall) {
        call.resolve([
            "platform": "ios",
            "nativeBridge": true,
            "clipboard": true,
            "readClipboard": true,
            "keepScreenOn": true,
            "haptics": true,
            "openExternal": true
        ])
    }

    /// 写系统剪贴板。
    @objc func copyToClipboard(_ call: CAPPluginCall) {
        guard let text = call.getString("text") else {
            call.reject("INVALID_ARGUMENT: text is required", "INVALID_ARGUMENT")
            return
        }
        DispatchQueue.main.async {
            UIPasteboard.general.string = text
            call.resolve(["copied": true])
        }
    }

    /// 读系统剪贴板（终端里"粘贴"）。
    @objc func readClipboard(_ call: CAPPluginCall) {
        DispatchQueue.main.async {
            call.resolve(["text": UIPasteboard.general.string ?? ""])
        }
    }

    /// 保持屏幕常亮（终端长任务）。
    @objc func keepScreenOn(_ call: CAPPluginCall) {
        let enabled = call.getBool("enabled", false)
        DispatchQueue.main.async {
            UIApplication.shared.isIdleTimerDisabled = enabled
            call.resolve(["enabled": enabled])
        }
    }

    /// 一次触感反馈（软键盘按键/回车）。
    @objc func hapticFeedback(_ call: CAPPluginCall) {
        let style = (call.getString("style") ?? "light").lowercased()
        DispatchQueue.main.async {
            switch style {
            case "selection":
                let generator = UISelectionFeedbackGenerator()
                generator.prepare()
                generator.selectionChanged()
            case "success", "warning", "error":
                let generator = UINotificationFeedbackGenerator()
                generator.prepare()
                if style == "success" {
                    generator.notificationOccurred(.success)
                } else if style == "warning" {
                    generator.notificationOccurred(.warning)
                } else {
                    generator.notificationOccurred(.error)
                }
            case "heavy":
                let generator = UIImpactFeedbackGenerator(style: .heavy)
                generator.prepare()
                generator.impactOccurred()
            case "medium":
                let generator = UIImpactFeedbackGenerator(style: .medium)
                generator.prepare()
                generator.impactOccurred()
            default:
                let generator = UIImpactFeedbackGenerator(style: .light)
                generator.prepare()
                generator.impactOccurred()
            }
            call.resolve()
        }
    }

    /// 用系统浏览器打开 http(s)/mailto 链接。
    @objc func openExternal(_ call: CAPPluginCall) {
        guard let raw = call.getString("url"),
              let url = URL(string: raw),
              let scheme = url.scheme?.lowercased(),
              ["http", "https", "mailto"].contains(scheme) else {
            call.reject("INVALID_URL: 只允许 http/https/mailto 链接", "INVALID_URL")
            return
        }
        DispatchQueue.main.async {
            UIApplication.shared.open(url, options: [:]) { opened in
                call.resolve(["opened": opened])
            }
        }
    }
}
