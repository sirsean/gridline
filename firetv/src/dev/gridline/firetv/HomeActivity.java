package dev.gridline.firetv;

import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.provider.Settings;
import android.view.View;

import dev.gridline.shared.BaseHomeActivity;
import dev.gridline.shared.R;

import org.json.JSONException;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.List;

public final class HomeActivity extends BaseHomeActivity {
    @Override
    protected boolean excludeApp(String packageName) {
        return super.excludeApp(packageName) || "dev.gridline.launcher".equals(packageName);
    }

    @Override
    protected void migrateFavorites(
            SharedPreferences prefs, List<String> pins, List<String> hidden) {
        // Preserve existing favorites and respect subsequent unpins.
        if (prefs.getBoolean("prime_video_pin_v1", false)) return;
        String prime = getString(R.string.prime_video_package);
        if (!pins.contains(prime)) pins.add(prime);
        hidden.remove(prime);
        saveLists();
        prefs.edit().putBoolean("prime_video_pin_v1", true).apply();
    }

    @Override
    protected boolean launchControl(Intent intent) {
        boolean settings = Settings.ACTION_SETTINGS.equals(intent.getAction());
        if (settings) FireHomeService.openingSettings();
        boolean launched = super.launchControl(intent);
        if (settings && !launched) FireHomeService.cancelSettings();
        return launched;
    }

    // Read rendered tiles without suspending the Home accessibility service.
    @Override
    public void dump(String prefix, FileDescriptor fd, PrintWriter out, String[] args) {
        super.dump(prefix, fd, out, args);
        try {
            out.println(prefix + "SIRSEAN_FIRE_SNAPSHOT " + homeDiagnostics());
        } catch (JSONException error) {
            out.println(prefix + "SIRSEAN_FIRE_SNAPSHOT_ERROR " + error);
        }
    }

    @Override
    protected View createBackdrop() {
        return new Backdrop();
    }

    private final class Backdrop extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Backdrop() {
            super(HomeActivity.this);
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override
        protected void onDraw(Canvas c) {
            c.drawColor(BG);
            paint.setStrokeWidth(dp(.5f));
            paint.setColor(Color.rgb(20, 24, 23));
            for (int x = 0; x < getWidth(); x += dp(32)) c.drawLine(x, 0, x, getHeight(), paint);
            for (int y = 0; y < getHeight(); y += dp(32)) c.drawLine(0, y, getWidth(), y, paint);
            paint.setColor(Color.rgb(63, 60, 24));
            c.drawLine(dp(48), dp(130), getWidth() - dp(48), dp(130), paint);
            paint.setColor(YELLOW);
            c.drawRect(dp(48), dp(130), dp(100), dp(131), paint);
            paint.setColor(Color.rgb(42, 51, 46));
            for (int x = dp(16); x < getWidth(); x += dp(128))
                for (int y = dp(16); y < getHeight(); y += dp(128)) {
                    c.drawLine(x - dp(2), y, x + dp(2), y, paint);
                    c.drawLine(x, y - dp(2), x, y + dp(2), paint);
                }
        }
    }
}
