package dev.gridline.shared;

import static dev.gridline.shared.PopularitySession.State.bounded;
import static dev.gridline.shared.PopularitySession.State.identifier;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/** Fire TV ranks by lifetime opens and keeps the original version 1 file format. */
final class OpenHistory {
    static final int VERSION = 1;
    private final Map<String, Long> counts = new LinkedHashMap<>();

    OpenHistory copy() {
        OpenHistory copy = new OpenHistory();
        copy.counts.putAll(counts);
        return copy;
    }

    boolean expire(long now) {
        return false;
    }

    boolean record(String id, long now) {
        long before = PopularityLayout.value(counts, id);
        if (before == Long.MAX_VALUE) return false;
        counts.put(id, before + 1);
        return true;
    }

    PopularitySession.Scores scores(long now) {
        return new PopularitySession.Scores(counts, counts);
    }

    void write(DataOutput out) throws IOException {
        out.writeInt(counts.size());
        for (Map.Entry<String, Long> entry : counts.entrySet()) {
            out.writeUTF(entry.getKey());
            out.writeLong(entry.getValue());
        }
    }

    static OpenHistory read(DataInput in, int version) throws IOException {
        if (version != VERSION) throw new IOException("Unknown counter format");
        int count = bounded(in.readInt(), 4096);
        OpenHistory history = new OpenHistory();
        for (int i = 0; i < count; i++) {
            String id = identifier(in.readUTF());
            long value = in.readLong();
            if (value < 0) throw new IOException("Negative count");
            history.counts.put(id, value);
        }
        return history;
    }
}
