package dev.gridline.firetv;

import android.content.Intent;
import android.content.SharedPreferences;
import android.provider.Settings;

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
}
