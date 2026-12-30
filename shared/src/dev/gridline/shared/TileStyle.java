package dev.gridline.shared;

/** Visual range only. Ranking and saved history always use the full 30-day data. */
final class TileStyle {
    static final int MAX_OPENS = 50;

    final int level;
    final float brightness;
    final float corner;
    final float trace;
    final float branch;
    final float accent;

    TileStyle(long opens) {
        level = (int) Math.max(0, Math.min(MAX_OPENS, opens));
        // Give the first 15 opens more of the color range so occasional use is easy to spot.
        brightness = .12f * fade(0, 1) + .38f * fade(1, 15) + .5f * fade(1, MAX_OPENS);
        corner = level == 0 ? 0 : .4f + .6f * brightness;
        trace = reveal(5, 10);
        branch = reveal(15, 24);
        accent = reveal(25, MAX_OPENS);
    }

    // Each new detail should already be visible from the couch when it appears.
    private float reveal(int first, int full) {
        return level < first ? 0 : .4f + .6f * fade(first, full);
    }

    private float fade(int start, int end) {
        return Math.max(0f, Math.min(1f, (level - start) / (float) (end - start)));
    }
}
