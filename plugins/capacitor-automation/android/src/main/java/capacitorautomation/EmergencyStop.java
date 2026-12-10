package capacitorautomation;

import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;

import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 全局急停。
 *
 * 触发方式：无障碍服务开启“按键过滤”后，同时按住音量上 + 音量下 1.5 秒。
 * 急停后所有 Automation 调用立即返回 EMERGENCY_STOPPED，正在跑的 root/Shizuku
 * 子进程会被销毁；必须显式 resetEmergencyStop() 才能恢复。
 */
public final class EmergencyStop {

    public static final String REASON_VOLUME_COMBO = "volume-up+volume-down";
    private static final long HOLD_MS = 1500L;

    private static final AtomicBoolean STOPPED = new AtomicBoolean(false);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final CopyOnWriteArrayList<Runnable> LISTENERS = new CopyOnWriteArrayList<>();

    private static boolean volumeUp;
    private static boolean volumeDown;
    private static boolean comboTriggered;
    private static Runnable pendingTrigger;

    private EmergencyStop() {}

    public static boolean isStopped() {
        return STOPPED.get();
    }

    public static void reset() {
        STOPPED.set(false);
        volumeUp = false;
        volumeDown = false;
        comboTriggered = false;
        cancelPending();
    }

    public static void requestStop(String reason) {
        if (!STOPPED.compareAndSet(false, true)) {
            return;
        }
        cancelPending();
        RootShell.killAll();
        ShizukuShell.killAll();
        MAIN.post(() -> {
            for (Runnable listener : LISTENERS) {
                try {
                    listener.run();
                } catch (Throwable ignored) {
                    // 急停路径绝不抛出
                }
            }
        });
    }

    public static void addListener(Runnable listener) {
        LISTENERS.addIfAbsent(listener);
    }

    public static void removeListener(Runnable listener) {
        LISTENERS.remove(listener);
    }

    /** 由 AccessibilityService.onKeyEvent 调用；返回 false，按键继续交给系统。 */
    public static void onKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        if (code != KeyEvent.KEYCODE_VOLUME_UP && code != KeyEvent.KEYCODE_VOLUME_DOWN) {
            return;
        }
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        if (code == KeyEvent.KEYCODE_VOLUME_UP) {
            volumeUp = down;
        } else {
            volumeDown = down;
        }
        if (!volumeUp || !volumeDown) {
            if (event.getAction() == KeyEvent.ACTION_UP) {
                comboTriggered = false;
            }
            cancelPending();
            return;
        }
        if (comboTriggered || pendingTrigger != null) {
            return;
        }
        pendingTrigger = () -> {
            pendingTrigger = null;
            if (volumeUp && volumeDown && !STOPPED.get()) {
                comboTriggered = true;
                requestStop(REASON_VOLUME_COMBO);
            }
        };
        MAIN.postDelayed(pendingTrigger, HOLD_MS);
    }

    private static void cancelPending() {
        if (pendingTrigger != null) {
            MAIN.removeCallbacks(pendingTrigger);
            pendingTrigger = null;
        }
    }
}
