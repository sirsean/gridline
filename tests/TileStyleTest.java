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
                previous.corner == 0
                        && previous.trace == 0
                        && previous.branch == 0
                        && previous.accent == 0,
                "No neon on unopened or utility tiles");
        for (int i = 1; i <= 50; i++) {
            TileStyle next = new TileStyle(i);
            check(
                    next.level == i && next.brightness > previous.brightness,
                    "Brightness increases at " + i);
            check(
                    next.corner >= previous.corner
                            && next.trace >= previous.trace
                            && next.branch >= previous.branch
                            && next.accent >= previous.accent,
                    "No loss of detail at " + i);
            check(i < 5 ? next.trace == 0 : next.trace >= .4f, "First circuit at five opens");
            check(
                    i < 15 ? next.branch == 0 : next.branch >= .4f,
                    "Second circuit at fifteen opens");
            check(
                    i < 25 ? next.accent == 0 : next.accent >= .4f,
                    "Magenta reserved for frequent use");
            previous = next;
        }
        check(new TileStyle(1).corner >= .4f, "First open marks the bevel");
        check(new TileStyle(4).brightness < .25f, "Occasional use stays subdued");
        check(new TileStyle(15).brightness > .6f, "Regular use stands out");
        check(
                previous.brightness == 1
                        && previous.corner == 1
                        && previous.trace == 1
                        && previous.branch == 1
                        && previous.accent == 1,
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
