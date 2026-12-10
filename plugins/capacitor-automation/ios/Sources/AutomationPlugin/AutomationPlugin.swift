import Foundation
import Capacitor

/**
 * iOS 占位实现。
 *
 * 本插件当前只做 Android 无障碍自动化；iOS 没有等价的公开系统级能力，
 * 因此这里统一返回 UNSUPPORTED_PLATFORM，避免运行时“方法不存在”。
 */
@objc(AutomationPlugin)
public class AutomationPlugin: CAPPlugin, CAPBridgedPlugin {
    public let identifier = "AutomationPlugin"
    public let jsName = "Automation"
    public let pluginMethods: [CAPPluginMethod] = [
        CAPPluginMethod(name: "getCapabilities", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "isAccessibilityEnabled", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "openAccessibilitySettings", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "openOverlaySettings", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "requestShizukuPermission", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "isRootAvailable", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "getScreenInfo", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "getForegroundInfo", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "dumpTree", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "find", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "tap", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "tapOn", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "swipe", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "longPress", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "text", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "key", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "screenshot", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "ocr", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "shell", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "isEmergencyStopped", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "runScenario", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "stopScenario", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "getScenarioStatus", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "resetEmergencyStop", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "emergencyStop", returnType: CAPPluginReturnPromise)
    ]

    private func unsupported(_ call: CAPPluginCall) {
        call.reject("UNSUPPORTED_PLATFORM: Android-only automation plugin", "UNSUPPORTED_PLATFORM")
    }

    @objc func getCapabilities(_ call: CAPPluginCall) {
        call.resolve([
            "platform": "ios",
            "accessibility": false,
            "accessibilityEnabled": false,
            "gestures": false,
            "overlay": false,
            "screenshot": false,
            "ocr": false,
            "root": false,
            "shizuku": false,
            "shizukuAuthorized": false,
            "keyInjection": "none",
            "emergencyStop": false
        ])
    }

    @objc func isAccessibilityEnabled(_ call: CAPPluginCall) { call.resolve(["enabled": false]) }
    @objc func openAccessibilitySettings(_ call: CAPPluginCall) { unsupported(call) }
    @objc func openOverlaySettings(_ call: CAPPluginCall) { unsupported(call) }
    @objc func requestShizukuPermission(_ call: CAPPluginCall) { call.resolve(["granted": false]) }
    @objc func isRootAvailable(_ call: CAPPluginCall) { call.resolve(["available": false]) }
    @objc func getScreenInfo(_ call: CAPPluginCall) {
        call.resolve(["width": 0, "height": 0, "density": 1, "rotation": 0])
    }
    @objc func getForegroundInfo(_ call: CAPPluginCall) { unsupported(call) }
    @objc func dumpTree(_ call: CAPPluginCall) { unsupported(call) }
    @objc func find(_ call: CAPPluginCall) { unsupported(call) }
    @objc func tap(_ call: CAPPluginCall) { unsupported(call) }
    @objc func tapOn(_ call: CAPPluginCall) { unsupported(call) }
    @objc func swipe(_ call: CAPPluginCall) { unsupported(call) }
    @objc func longPress(_ call: CAPPluginCall) { unsupported(call) }
    @objc func text(_ call: CAPPluginCall) { unsupported(call) }
    @objc func key(_ call: CAPPluginCall) { unsupported(call) }
    @objc func screenshot(_ call: CAPPluginCall) { unsupported(call) }
    @objc func ocr(_ call: CAPPluginCall) { unsupported(call) }
    @objc func shell(_ call: CAPPluginCall) { unsupported(call) }
    @objc func isEmergencyStopped(_ call: CAPPluginCall) { call.resolve(["stopped": false]) }
    @objc func runScenario(_ call: CAPPluginCall) { unsupported(call) }
    @objc func stopScenario(_ call: CAPPluginCall) { call.resolve(["stopping": false]) }
    @objc func getScenarioStatus(_ call: CAPPluginCall) { call.resolve(["running": false, "status": "idle"]) }
    @objc func resetEmergencyStop(_ call: CAPPluginCall) { call.resolve(["stopped": false]) }
    @objc func emergencyStop(_ call: CAPPluginCall) { unsupported(call) }
}
