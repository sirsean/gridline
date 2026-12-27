package dev.gridline.shared;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

public final class TileStyleTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void range() {
        TileStyle previous = new TileStyle(Long.MIN_VALUE);
        check(previous.level == 0 && previous.brightness == 0, "Clamp before narrowing to int");
        check(
                previous.branch == 0 && previous.junction == 0 && previous.lattice == 0,
                "Quiet baseline");
        for (int i = 1; i <= 50; i++) {
            TileStyle next = new TileStyle(i);
            check(
                    next.level == i && next.brightness > previous.brightness,
                    "Brightness increases at " + i);
            check(
                    next.branch >= previous.branch
                            && next.junction >= previous.junction
                            && next.lattice >= previous.lattice,
                    "No loss of detail at " + i);
            previous = next;
        }
        check(new TileStyle(1).branch > 0 && new TileStyle(1).junction == 0, "First open");
        check(new TileStyle(20).junction > 0 && new TileStyle(20).lattice == 0, "Middle range");
        check(
                previous.brightness == 1
                        && previous.branch == 1
                        && previous.junction == 1
                        && previous.lattice == 1,
                "Full design at 50");
        check(new TileStyle(Long.MAX_VALUE).level == 50, "No visual overflow");
    }

    private static void history() {
        long[] now = {0};
        PopularitySession session =
                new PopularitySession(PopularitySession.State.empty(), () -> now[0]);
        List<String> ids = Arrays.asList("a", "b");
        for (int i = 0; i < 51; i++) session.recordOpen("a");
        for (int i = 0; i < 52; i++) session.recordOpen("b");
        PopularitySession.Snapshot snapshot = session.publish(ids);
        check(
                snapshot.centerId().equals("b") && snapshot.count("b") == 52,
                "Uncapped ranking and history");
        check(new TileStyle(snapshot.count("b")).level == 50, "Only the design saturates");
        now[0] = TimeUnit.DAYS.toMillis(20);
        for (int i = 0; i < 20; i++) session.recordOpen("a");
        snapshot = session.publish(ids);
        check(
                snapshot.centerId().equals("a") && new TileStyle(snapshot.count("b")).level == 50,
                "Tile uses opens in the window even as ranking weights fade");
        session.setVisible(true);
        now[0] = TimeUnit.DAYS.toMillis(30);
        check(
                new TileStyle(session.snapshot().count("b")).level == 50,
                "No visible repaint on expiry");
        session.setVisible(false);
        snapshot = session.publish(ids);
        check(
                new TileStyle(snapshot.count("a")).level == 20
                        && new TileStyle(snapshot.count("b")).level == 0,
                "Republish with expired launches removed");
    }

    public static void main(String[] args) {
        range();
        history();
        System.out.println(
                "Tile appearance passed: brightness, layered traces, cap and 30-day expiry.");
    }
}
