package dev.gridline.shared;

/**
 * A six-second loop measured in visible uptime, independent of frame drops and animation scales.
 */
final class WallpaperPulse {
    private static final int PERIOD_MS = 6000;
    private static final float STRENGTH = 0.40f;
    private static final double MAGENTA_DELAY = 2.65; // radians behind teal
    static final int FRAMES = 180;
    static final int FRAME_MS = PERIOD_MS / FRAMES;

    private long startedAt = -1;
    private long elapsed;

    boolean running() {
        return startedAt >= 0;
    }

    /** Only transitions should enqueue or cancel a frame. Freeze the phase while hidden. */
    boolean setRunning(boolean enabled, long now) {
        if (enabled == running()) return false;
        if (enabled) {
            startedAt = now;
        } else {
            elapsed = position(now);
            startedAt = -1;
        }
        return true;
    }

    private long position(long now) {
        return running() ? (elapsed + now - startedAt) % PERIOD_MS : elapsed;
    }

    int frame(long now) {
        return (int) (position(now) * FRAMES / PERIOD_MS);
    }

    // C3's red channel carries the magenta traces and green carries teal. Modulate the
    // original artwork, including its baked-in glow, in one pass. Blue belongs to both.
    static float[] colorMatrix(int frame) {
        double phase = frame * 2 * Math.PI / FRAMES;
        float teal = (float) ((1 + Math.sin(phase)) / 2);
        float pink = (float) ((1 + Math.sin(phase - MAGENTA_DELAY)) / 2);
        float tealLevel = 1 - STRENGTH * (1 - teal);
        float pinkLevel = 1 - STRENGTH * (1 - pink);

        // The preview's pale central highlight occupies about half of each neon line.
        float tealCore = 0.48f * STRENGTH * teal * teal * teal;
        float pinkCore = 0.48f * STRENGTH * pink * pink * pink;
        float blueFromPink = 0.61f * (pinkLevel - 1) + 0.32f * pinkCore;
        float blueFromTeal = 0.96f * (tealLevel - 1);
        return new float[] {
            pinkLevel,
            0.71f * tealCore,
            0,
            0,
            0, // red
            0.82f * pinkCore,
            tealLevel,
            0,
            0,
            0, // green
            blueFromPink,
            blueFromTeal,
            1,
            0,
            0, // blue
            0,
            0,
            0,
            1,
            0 // alpha
        };
    }
}
