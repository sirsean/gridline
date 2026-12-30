package dev.gridline.firetv;

import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.Drawable;
import android.media.tv.TvInputInfo;
import android.provider.Settings;

import dev.gridline.shared.BaseHomeActivity;
import dev.gridline.shared.R;

import java.util.List;

public final class HomeActivity extends BaseHomeActivity {
    @Override
    protected boolean excludeApp(String packageName) {
        return super.excludeApp(packageName) || "dev.gridline.launcher".equals(packageName);
    }

    @Override
    protected void migrateFavorites(
            SharedPreferences prefs, List<String> pins, List<String> hidden) {
        pinOnce(prefs, pins, hidden, "prime_video_pin_v1", getString(R.string.prime_video_package));
        pinOnce(prefs, pins, hidden, "ps5_pin_v1", getString(R.string.ps5_input));
    }

    private void pinOnce(
            SharedPreferences prefs,
            List<String> pins,
            List<String> hidden,
            String key,
            String id) {
        if (prefs.getBoolean(key, false)) return;
        if (!pins.contains(id)) pins.add(id);
        hidden.remove(id);
        saveLists();
        prefs.edit().putBoolean(key, true).apply();
    }

    @Override
    protected boolean preferPhysicalInput(String inputId) {
        return getString(R.string.ps5_input).equals("input:" + inputId);
    }

    @Override
    protected Drawable inputIcon(TvInputInfo input) {
        return preferPhysicalInput(input.getId())
                ? getDrawable(R.drawable.ps5)
                : super.inputIcon(input);
    }

    @Override
    protected Intent inputIntent(String inputId) {
        if (!preferPhysicalInput(inputId)) return super.inputIntent(inputId);
        return new Intent(this, Ps5Activity.class).putExtra(Ps5Activity.INPUT, inputId);
    }

    @Override
    protected boolean launchControl(Intent intent) {
        boolean settings = Settings.ACTION_SETTINGS.equals(intent.getAction());
        if (settings) FireHomeService.openingSettings();
        boolean launched = super.launchControl(intent);
        if (settings && !launched) FireHomeService.cancelSettings();
        return launched;
    }
}
