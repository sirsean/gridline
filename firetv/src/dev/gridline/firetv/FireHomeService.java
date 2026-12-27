package dev.gridline.firetv;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;

/** Opens our home when Fire OS brings Amazon Home forward. Reads no screen content. */
public final class FireHomeService extends AccessibilityService {
    private static final HomeRedirectPolicy policy = new HomeRedirectPolicy();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private long lastLaunch;
    private final Runnable openHome = this::showHome;

    static void openingSettings() {
        policy.openingSettings(SystemClock.uptimeMillis());
    }

    static void cancelSettings() {
        policy.cancelSettings();
    }

    private final BroadcastReceiver screen =
            new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    handler.removeCallbacks(openHome);
                    if (Intent.ACTION_SCREEN_ON.equals(intent.getAction()))
                        handler.postDelayed(openHome, 500);
                }
            };

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        registerReceiver(screen, filter);
        Log.i("SirseanFire", "Home redirect connected");
        handler.postDelayed(openHome, 500);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || !"com.amazon.tv.launcher"
                        .contentEquals(
                                event.getPackageName() == null ? "" : event.getPackageName()))
            return;
        String name = event.getClassName() == null ? "" : event.getClassName().toString();
        Log.i("SirseanFire", "Amazon window: " + name);
        if (policy.redirect(name, SystemClock.uptimeMillis())) showHome();
    }

    private void showHome() {
        PowerManager power = (PowerManager) getSystemService(POWER_SERVICE);
        if (power == null || !power.isInteractive()) return;
        long now = SystemClock.uptimeMillis();
        if (now - lastLaunch < 400) return;
        lastLaunch = now;
        try {
            startActivity(
                    new Intent(this, HomeActivity.class)
                            .addCategory(Intent.CATEGORY_HOME)
                            .addFlags(
                                    Intent.FLAG_ACTIVITY_NEW_TASK
                                            | Intent.FLAG_ACTIVITY_CLEAR_TOP
                                            | Intent.FLAG_ACTIVITY_NO_ANIMATION));
            Log.i("SirseanFire", "Opened sirsean");
        } catch (RuntimeException error) {
            Log.e("SirseanFire", "Could not open sirsean", error);
        }
    }

    @Override
    public void onInterrupt() {}

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        try {
            unregisterReceiver(screen);
        } catch (IllegalArgumentException ignored) {
        }
        super.onDestroy();
    }
}
