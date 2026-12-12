package com.myapp.testionic;

import android.content.Intent;
import android.os.Bundle;

import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {

    /**
     * 演示 Linux &lt;-&gt; 原生双向通信的入口。
     *
     * <p>触发：
     * {@code adb shell am start -n com.myapp.testionic/.MainActivity --es lnDemo 1}
     * （Activity 是 singleTask，会走 onNewIntent，不会重建 WebView/VM）。
     */
    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        maybeStartLinuxNativeDemo(getIntent());
        maybeStartPythonNativeDemo(getIntent());
    }

    @Override
    public void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        maybeStartLinuxNativeDemo(intent);
        maybeStartPythonNativeDemo(intent);
    }

    private void maybeStartLinuxNativeDemo(Intent intent) {
        if (intent != null && intent.hasExtra("lnDemo")) {
            LinuxNativeBridgeDemo.start();
        }
    }

    private void maybeStartPythonNativeDemo(Intent intent) {
        if (intent != null && intent.hasExtra("pyNative")) {
            PythonNativeDemo.start(getApplicationContext());
        }
    }
}
