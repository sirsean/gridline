package dev.gridline.shared;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Fire TV upgrades must keep undated counters and never reinterpret them as timestamps. */
public final class LifetimeHistoryTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static PopularitySession.State saved(int version, long count) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(0x53495232);
        out.writeInt(version);
        out.writeInt(1);
        out.writeUTF("prime");
        out.writeLong(count);
        out.writeInt(1);
        out.writeUTF("prime");
        out.writeInt(1);
        out.writeInt(2);
        return PopularitySession.State.read(
                new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
    }

    public static void main(String[] args) throws Exception {
        List<String> ids = Arrays.asList("other", "prime");
        PopularitySession session =
                new PopularitySession(saved(1, 18), () -> TimeUnit.DAYS.toMillis(900));
        PopularitySession.Snapshot snapshot = session.publish(ids);
        check(
                snapshot.count("prime") == 18 && snapshot.centerId().equals("prime"),
                "Retain lifetime totals");
        PopularitySession.State queued = session.state();
        session.recordOpen("prime");
        check(session.recordedCounts().get("prime") == 19, "Diagnostics include pending opens");
        check(
                new PopularitySession(queued).publish(ids).count("prime") == 18,
                "Queued saves must stay immutable");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        session.state().write(new DataOutputStream(bytes));
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()));
        check(in.readInt() == 0x53495232 && in.readInt() == 1, "Write the v1 header");
        check(
                in.readInt() == 1 && in.readUTF().equals("prime") && in.readLong() == 19,
                "Write undated totals");

        session = new PopularitySession(saved(1, Long.MAX_VALUE));
        session.recordOpen("prime");
        check(session.publish(ids).count("prime") == Long.MAX_VALUE, "Saturate rather than wrap");
        try {
            saved(2, 17);
            throw new AssertionError("Reject dated histories on Fire TV");
        } catch (IOException expected) {
            // Only v1 is supported.
        }
        System.out.println(
                "Fire TV lifetime history passed: v1 compatibility, immutable saves, saturation.");
    }
}
