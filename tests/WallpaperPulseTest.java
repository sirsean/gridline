package dev.gridline.shared;

/** Deterministic timing checks without a display or a real-time sleep. */
public final class WallpaperPulseTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void clock() {
        WallpaperPulse pulse = new WallpaperPulse();
        check(!pulse.running() && pulse.frame(1000) == 0, "Starts idle");
        check(pulse.setRunning(true, 1000), "First visible frame starts playback");
        check(!pulse.setRunning(true, 1700), "Repeated resume must not enqueue a second loop");
        check(pulse.frame(2500) == WallpaperPulse.FRAMES / 4, "Quarter cycle at 1.5 seconds");
        check(pulse.frame(6999) == WallpaperPulse.FRAMES - 1, "No early wrap");
        check(pulse.frame(7000) == 0, "Wrap exactly at six seconds");
        check(pulse.frame(38000) == pulse.frame(2000), "Missed frames cannot slow the pulse");

        check(pulse.setRunning(false, 38500), "Hide cancels playback");
        check(!pulse.setRunning(false, 39600), "Repeated hide needs no more work");
        int frozen = pulse.frame(38500);
        check(
                !pulse.running() && pulse.frame(100000) == frozen,
                "Hidden time cannot advance phase");
        check(pulse.setRunning(true, 100000), "Visible again");
        check(pulse.frame(100000) == frozen, "Return without jumping");
        check(pulse.frame(104500) == 0, "Continue from the saved phase");
    }

    private static void colors() {
        for (int i = 0; i < WallpaperPulse.FRAMES; i++) {
            float[] matrix = WallpaperPulse.colorMatrix(i);
            double phase = 2 * Math.PI * i / WallpaperPulse.FRAMES;
            // Dominant channels of teal and magenta span 60–100% on offset sine waves.
            check(Math.abs(matrix[6] - (0.8 + 0.2 * Math.sin(phase))) < 0.00001, "Teal pulse");
            check(
                    Math.abs(matrix[0] - (0.8 + 0.2 * Math.sin(phase - 2.65))) < 0.00001,
                    "Pink pulse");
            check(matrix[18] == 1 && matrix[19] == 0, "Keep wallpaper opaque");
            for (int row = 0; row < 3; row++) {
                check(matrix[row * 5 + 3] == 0 && matrix[row * 5 + 4] == 0, "Keep black black");
            }
        }
    }

    public static void main(String[] args) {
        clock();
        colors();
        System.out.println(
                "Wallpaper passed: six seconds, 40% depth, color offset and pause/resume.");
    }
}
