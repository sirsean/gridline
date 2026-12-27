package dev.gridline.shared;

/** Visual range only. Ranking and saved history always use the full 30-day data. */
final class TileStyle {
    static final int MAX_OPENS = 50;

    final int level;
    final float brightness;
    final float branch;
    final float junction;
    final float lattice;

    TileStyle(long opens) {
        level = (int) Math.max(0, Math.min(MAX_OPENS, opens));
        // Make the first few visits noticeable while keeping the whole range distinct.
        brightness = (float) Math.sqrt(level / (float) MAX_OPENS);
        branch = fade(0, 12);
        junction = fade(8, 30);
        lattice = fade(22, MAX_OPENS);
    }

    private float fade(int start, int end) {
        return Math.max(0f, Math.min(1f, (level - start) / (float) (end - start)));
    }
}
