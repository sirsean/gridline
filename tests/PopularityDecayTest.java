package dev.gridline.shared;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

public final class PopularityDecayTest {
    private static final List<String> FAVORITES = Arrays.asList("older", "newer");
    private static final long DAY = TimeUnit.DAYS.toMillis(1);
    private static final long START = 20_000 * DAY;

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static PopularitySession newSession(AtomicLong now) {
        return new PopularitySession(PopularitySession.State.empty(), now::get);
    }

    private static void newerOpensOutrankOlderOpens() {
        AtomicLong now = new AtomicLong(START);
        PopularitySession session = newSession(now);
        session.recordOpen("older");
        session.recordOpen("older");
        check(
                session.publish(FAVORITES).centerId().equals("older"),
                "Initially rank the old opens first");

        now.addAndGet(15 * DAY);
        session.recordOpen("newer");
        check(
                session.publish(FAVORITES).centerId().equals("older"),
                "Two 15-day opens tie a new open and keep the incumbent");

        now.incrementAndGet();
        PopularitySession.Snapshot ranked = session.publish(FAVORITES);
        check(
                ranked.centerId().equals("newer"),
                "A recent open outweighs two opens older than 15 days");
        check(
                ranked.count("older") == 2 && ranked.count("newer") == 1,
                "Visible counts are unweighted opens in the window");
    }

    private static void expiryIsPublishedOnlyWhenHidden() {
        AtomicLong now = new AtomicLong(START);
        PopularitySession session = newSession(now);
        session.recordOpen("older");
        now.set(START + 30 * DAY - 1);
        PopularitySession.Snapshot before = session.publish(FAVORITES);
        check(before.count("older") == 1, "Include the last millisecond inside the window");

        session.setVisible(true);
        now.incrementAndGet();
        check(session.recordedCounts().isEmpty(), "Diagnostics exclude expired opens");
        check(session.snapshot() == before, "Diagnostics cannot publish a new grid");
        session.recordOpen("newer");
        check(
                session.snapshot() == before && before.count("older") == 1,
                "Expiry and new launches leave the visible snapshot frozen");
        session.setVisible(false);
        PopularitySession.Snapshot after = session.publish(FAVORITES);
        check(
                after.centerId().equals("newer")
                        && after.count("older") == 0
                        && after.count("newer") == 1,
                "Expire exactly at 30 days and publish the new leader while hidden");
        check(
                session.publish(FAVORITES) == after,
                "An unchanged return reuses the published snapshot");
    }

    private static void timestampsSurviveRestart() throws Exception {
        AtomicLong now = new AtomicLong(START);
        PopularitySession session = newSession(now);
        session.recordOpen("older");
        now.addAndGet(DAY);
        session.recordOpen("newer");
        ByteArrayOutputStream saved = new ByteArrayOutputStream();
        session.state().write(new DataOutputStream(saved));

        now.set(START + 30 * DAY);
        PopularitySession restored = new PopularitySession(read(saved), now::get);
        PopularitySession.Snapshot afterRestart = restored.publish(FAVORITES);
        check(
                afterRestart.count("older") == 0 && afterRestart.count("newer") == 1,
                "Expire from original dates after restart");
        now.addAndGet(DAY);
        check(
                restored.publish(FAVORITES).count("newer") == 0,
                "Expire the remaining open at its own boundary");
    }

    private static void migratePositionsWithoutInventingDates() throws Exception {
        ByteArrayOutputStream saved = new ByteArrayOutputStream();
        DataOutputStream legacy = new DataOutputStream(saved);
        legacy.writeInt(0x53495232);
        legacy.writeInt(1);
        legacy.writeInt(1);
        legacy.writeUTF("newer");
        legacy.writeLong(Long.MAX_VALUE);
        legacy.writeInt(1);
        legacy.writeUTF("newer");
        legacy.writeInt(1);
        legacy.writeInt(2);

        PopularitySession session = new PopularitySession(read(saved), () -> START);
        PopularitySession.Snapshot migrated = session.publish(FAVORITES);
        check(
                migrated.centerId().equals("newer"),
                "Keep the existing center when the dated history is empty");
        check(
                migrated.count("newer") == 0,
                "Do not count undated lifetime history as recent usage");
        PopularitySession.State queued = session.state();
        session.setVisible(true);
        session.recordOpen("older");
        check(session.recordedCounts().get("older") == 1, "Diagnostics include pending opens");
        check(session.snapshot() == migrated, "The pending open leaves visible cards alone");
        check(
                new PopularitySession(queued, () -> START).publish(FAVORITES).count("older") == 0,
                "A pending launch cannot change an already queued save");
        session.setVisible(false);
        check(
                session.publish(FAVORITES).centerId().equals("older"),
                "Only dated opens affect ranking after upgrade");

        ByteArrayOutputStream upgraded = new ByteArrayOutputStream();
        session.state().write(new DataOutputStream(upgraded));
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(upgraded.toByteArray()));
        check(in.readInt() == 0x53495232 && in.readInt() == 2, "Save the v2 header");
        check(
                in.readInt() == 1 && in.readUTF().equals("older") && in.readLong() == START,
                "Store only the dated launch after migration");
        PopularitySession restored = new PopularitySession(read(upgraded), () -> START + 30 * DAY);
        PopularitySession.Snapshot expired = restored.publish(FAVORITES);
        check(
                expired.counts.isEmpty() && expired.centerId().equals("older"),
                "Keep the learned center after the first post-upgrade launch expires");
    }

    private static PopularitySession.State read(ByteArrayOutputStream saved) throws Exception {
        return PopularitySession.State.read(
                new DataInputStream(new ByteArrayInputStream(saved.toByteArray())));
    }

    public static void main(String[] args) throws Exception {
        newerOpensOutrankOlderOpens();
        expiryIsPublishedOnlyWhenHidden();
        timestampsSurviveRestart();
        migratePositionsWithoutInventingDates();
        System.out.println(
                "Popularity decay passed: linear ranking, 30-day cutoff, frozen Home, restart, and"
                        + " legacy migration.");
    }
}
