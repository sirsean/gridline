package dev.gridline.shared;

import static dev.gridline.shared.PopularitySession.State.bounded;
import static dev.gridline.shared.PopularitySession.State.identifier;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** Dated launches. Display actual counts, rank by linearly decaying weight. */
final class OpenHistory {
    static final int VERSION = 2;
    private static final long WINDOW_MS = TimeUnit.DAYS.toMillis(30);
    private static final int MAX_OPENS = 100_000;

    private static final class Open {
        final String id;
        final long timestamp;

        Open(String id, long timestamp) {
            this.id = id;
            this.timestamp = timestamp;
        }
    }

    private final List<Open> opens = new ArrayList<>();

    OpenHistory copy() {
        OpenHistory copy = new OpenHistory();
        copy.opens.addAll(opens);
        return copy;
    }

    boolean expire(long now) {
        return opens.removeIf(open -> open.timestamp <= now - WINDOW_MS);
    }

    void record(String id, long now) {
        if (opens.size() == MAX_OPENS) opens.remove(0);
        opens.add(new Open(id, now));
    }

    PopularitySession.Scores scores(long now) {
        Map<String, Long> counts = new LinkedHashMap<>();
        Map<String, Long> weights = new LinkedHashMap<>();
        for (Open open : opens) {
            // Clamp future timestamps after a backward clock adjustment.
            long age = Math.max(0, now - open.timestamp);
            // Diagnostics may read scores before the next hidden refresh prunes history.
            if (age >= WINDOW_MS) continue;
            counts.merge(open.id, 1L, Long::sum);
            weights.merge(open.id, WINDOW_MS - age, Long::sum);
        }
        return new PopularitySession.Scores(counts, weights);
    }

    void write(DataOutput out) throws IOException {
        out.writeInt(opens.size());
        for (Open open : opens) {
            out.writeUTF(open.id);
            out.writeLong(open.timestamp);
        }
    }

    static OpenHistory read(DataInput in, int version) throws IOException {
        if (version != 1 && version != VERSION) throw new IOException("Unknown counter format");
        int count = bounded(in.readInt(), version == 1 ? 4096 : MAX_OPENS);
        OpenHistory history = new OpenHistory();
        for (int i = 0; i < count; i++) {
            String id = identifier(in.readUTF());
            long value = in.readLong();
            if (value < 0) throw new IOException("Negative counter record");
            // Version 1 totals lack dates. Consume them and retain only the saved positions.
            if (version == VERSION) history.opens.add(new Open(id, value));
        }
        return history;
    }
}
