package capacitorautomation;

import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.KeyEvent;
import android.widget.Toast;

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
    private static volatile Context appContext;

    private static boolean volumeUp;
    private static boolean volumeDown;
    private static boolean comboTriggered;
    private static Runnable pendingTrigger;

    private EmergencyStop() {}

    public static boolean isStopped() {
        return STOPPED.get();
    }

    /** 由插件/无障碍服务注入，用于急停时显示 Toast。 */
    public static void setAppContext(Context context) {
        if (context != null) {
            appContext = context.getApplicationContext();
        }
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
        LocalShell.killAll();
        MAIN.post(() -> {
            Context context = appContext;
            if (context != null) {
                try {
                    Toast.makeText(context, "急停已触发：自动化已全部停止", Toast.LENGTH_LONG).show();
                } catch (Throwable ignored) {
                    // Toast 失败不能影响急停
                }
                try {
                    Vibrator vibrator = (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
                    if (vibrator != null && vibrator.hasVibrator()) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            vibrator.vibrate(VibrationEffect.createOneShot(
                                500,
                                VibrationEffect.DEFAULT_AMPLITUDE
                            ));
                        } else {
                            vibrator.vibrate(500);
                        }
                    }
                } catch (Throwable ignored) {
                    // 没有震动权限/硬件时不能影响急停
                }
            }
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
