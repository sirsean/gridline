package dev.gridline.shared;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

/** Keep recorded history separate from what the user currently sees. */
public final class PopularitySession {
    private static final int MAGIC = 0x53495232;

    public static final class State {
        private final OpenHistory history;
        private final List<PopularityLayout.Placement> positions;

        private State(OpenHistory history, List<PopularityLayout.Placement> positions) {
            this.history = history;
            this.positions = Collections.unmodifiableList(new ArrayList<>(positions));
        }

        public static State empty() {
            return new State(new OpenHistory(), Collections.emptyList());
        }

        public void write(DataOutput out) throws IOException {
            out.writeInt(MAGIC);
            out.writeInt(OpenHistory.VERSION);
            history.write(out);
            out.writeInt(positions.size());
            for (PopularityLayout.Placement position : positions) {
                out.writeUTF(position.id);
                out.writeInt(position.row);
                out.writeInt(position.col);
            }
        }

        public static State read(DataInput in) throws IOException {
            if (in.readInt() != MAGIC) throw new IOException("Unknown counter file");
            OpenHistory history = OpenHistory.read(in, in.readInt());
            int positionCount = bounded(in.readInt(), 1024);
            List<PopularityLayout.Placement> positions = new ArrayList<>();
            for (int i = 0; i < positionCount; i++) {
                String id = identifier(in.readUTF());
                int row = bounded(in.readInt(), 4096);
                int col = bounded(in.readInt(), 4);
                positions.add(new PopularityLayout.Placement(id, row, col, 0));
            }
            return new State(history, positions);
        }

        static int bounded(int n, int max) throws IOException {
            if (n < 0 || n > max) throw new IOException("Invalid counter record");
            return n;
        }

        static String identifier(String id) throws IOException {
            if (id.isEmpty() || id.length() > 1024) throw new IOException("Invalid app identifier");
            return id;
        }
    }

    public static final class Snapshot {
        public final List<PopularityLayout.Placement> placements;
        public final Map<String, Long> counts;
        public final List<String> favorites;

        Snapshot(
                List<PopularityLayout.Placement> placements,
                Map<String, Long> counts,
                List<String> favorites) {
            this.placements = placements;
            this.counts = Collections.unmodifiableMap(new LinkedHashMap<>(counts));
            this.favorites = Collections.unmodifiableList(new ArrayList<>(favorites));
        }

        public String centerId() {
            for (PopularityLayout.Placement p : placements) if (p.distance == 0) return p.id;
            return PopularityLayout.ALL_APPS;
        }

        public long count(String id) {
            return PopularityLayout.value(counts, id);
        }
    }

    static final class Scores {
        final Map<String, Long> counts, weights;

        Scores(Map<String, Long> counts, Map<String, Long> weights) {
            this.counts = counts;
            this.weights = weights;
        }
    }

    private OpenHistory history;
    private final LongSupplier clock;
    private List<PopularityLayout.Placement> previous;
    private Snapshot published;
    private boolean visible;
    private long revision;

    public PopularitySession(State state) {
        this(state, System::currentTimeMillis);
    }

    PopularitySession(State state, LongSupplier clock) {
        history = state.history.copy();
        previous = state.positions;
        this.clock = clock;
    }

    public void setVisible(boolean value) {
        visible = value;
    }

    public boolean isVisible() {
        return visible;
    }

    public long revision() {
        return revision;
    }

    public Snapshot snapshot() {
        return published;
    }

    public State state() {
        return new State(history.copy(), previous);
    }

    public void recordOpen(String id) {
        if (id == null
                || id.isEmpty()
                || id.equals(PopularityLayout.ALL_APPS)
                || id.equals("input-settings")) return;
        long now = now();
        if (history.expire(now)) revision++;
        if (history.record(id, now)) revision++;
    }

    private long now() {
        return Math.max(0, clock.getAsLong());
    }

    Map<String, Long> recordedCounts() {
        return Collections.unmodifiableMap(history.scores(now()).counts);
    }

    public void reset() {
        history = new OpenHistory();
        previous = Collections.emptyList();
        revision++;
        // The published snapshot deliberately retains its old positions and counts.
    }

    public Snapshot publish(List<String> favorites) {
        if (visible) throw new IllegalStateException("Cannot publish while Home may be visible");
        long now = now();
        if (history.expire(now)) revision++;
        Scores scores = history.scores(now);
        Map<String, Long> counts = scores.counts;
        List<PopularityLayout.Placement> planned =
                PopularityLayout.plan(favorites, counts, scores.weights, previous);
        if (!samePositions(previous, planned)) revision++;
        previous = planned;
        if (published == null
                || !published.counts.equals(counts)
                || !published.favorites.equals(favorites)
                || !samePositions(published.placements, planned)) {
            published = new Snapshot(planned, counts, favorites);
        }
        return published;
    }

    private static boolean samePositions(
            List<PopularityLayout.Placement> a, List<PopularityLayout.Placement> b) {
        if (a.size() != b.size()) return false;
        Map<String, PopularityLayout.Placement> byId = new LinkedHashMap<>();
        for (PopularityLayout.Placement p : a) byId.put(p.id, p);
        for (PopularityLayout.Placement p : b) {
            PopularityLayout.Placement old = byId.get(p.id);
            if (old == null || !PopularityLayout.sameCell(old, p)) return false;
        }
        return true;
    }
}
