package dev.gridline.firetv;

/** Regression checks for the observed Fire OS Settings → Home → Settings transition. */
public final class HomeRedirectPolicyTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        String home = "com.amazon.tv.launcher.ui.HomeActivity_vNext";
        String settings = "com.amazon.tv.launcher.ui.MainSettingsActivity";
        HomeRedirectPolicy policy = new HomeRedirectPolicy();
        check(policy.redirect(home, 100), "Home normally redirects");
        check(!policy.redirect(settings, 110), "Settings is not a Home request");
        policy.openingSettings(200);
        check(
                !policy.redirect(home, 210),
                "Settings wrapper's intermediate Home must not steal Settings");
        check(!policy.redirect(settings, 220), "Settings can finish opening");
        check(policy.redirect(home, 230), "Home works immediately once Settings is open");
        policy.openingSettings(400);
        policy.cancelSettings();
        check(policy.redirect(home, 410), "A failed Settings launch cannot block Home");
        policy.openingSettings(500);
        check(
                policy.redirect(home, 3500),
                "An incomplete Settings transition eventually releases Home");
        check(!policy.redirect("android.app.Dialog", 4000), "Dialogs are not Home requests");
        System.out.println("Fire Home/Settings policy checks passed.");
    }
}
