package dev.gridline.firetv;

/** Fire's Settings wrapper opens Home first. Let that transition finish without redirecting. */
final class HomeRedirectPolicy {
    private long settingsUntil;

    void openingSettings(long now) {
        settingsUntil = now + 3000;
    }

    void cancelSettings() {
        settingsUntil = 0;
    }

    boolean redirect(String window, long now) {
        if (window.equals("com.amazon.tv.launcher.ui.MainSettingsActivity")) {
            settingsUntil = 0;
            return false;
        }
        return now >= settingsUntil
                && (window.equals("com.amazon.tv.launcher.ui.HomeActivity_vNext")
                        || window.equals("com.amazon.tv.launcher.ui.HomeActivity"));
    }
}
