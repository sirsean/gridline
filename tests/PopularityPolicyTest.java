package dev.gridline.shared;

import java.io.*;
import java.util.*;

/** Plain-Java policy/persistence checks; no Android mock implementation. */
public final class PopularityPolicyTest {
    private static final List<String> IDS =
            Arrays.asList(
                    "youtube", "yttv", "netflix", "apple", "disney", "mlb", "chsn", "prime", "plex",
                    "hdmi");
    private static int assertions;

    private static void check(boolean value, String message) {
        assertions++;
        if (!value) throw new AssertionError(message);
    }

    private static PopularityLayout.Placement get(
            List<PopularityLayout.Placement> list, String id) {
        for (PopularityLayout.Placement p : list) if (p.id.equals(id)) return p;
        throw new AssertionError(id);
    }

    private static String center(List<PopularityLayout.Placement> list) {
        for (PopularityLayout.Placement p : list) if (p.distance == 0) return p.id;
        return "";
    }

    private static void same(
            List<PopularityLayout.Placement> a, List<PopularityLayout.Placement> b, String id) {
        PopularityLayout.Placement p = get(a, id), q = get(b, id);
        check(p.row == q.row && p.col == q.col, "Moved a stable app: " + id);
    }

    private static void frozenAndZero() {
        PopularitySession s = new PopularitySession(PopularitySession.State.empty());
        PopularitySession.Snapshot zero = s.publish(IDS);
        s.setVisible(true);
        check(zero.centerId().equals("youtube"), "Existing favorite order seeds zero-count ties");
        for (String id : IDS) check(zero.count(id) == 0, "Must start at zero");
        check(
                zero.placements.stream().filter(p -> p.distance == 1).count() == 4,
                "Four one-press apps");
        check(
                zero.placements.stream().filter(p -> p.distance == 2).count() == 5,
                "Five two-press apps");
        s.recordOpen("netflix");
        check(
                s.snapshot() == zero && zero.count("netflix") == 0,
                "Recording may not change visible counts");
        boolean refused = false;
        try {
            s.publish(IDS);
        } catch (IllegalStateException expected) {
            refused = true;
        }
        check(refused, "Must refuse a visible publication");
        // Pausing, losing focus, opening a dialog, or repeated Home do not mark it hidden.
        s.setVisible(true);
        check(s.snapshot() == zero, "Repeated visible Home must retain its snapshot");
        s.setVisible(false);
        PopularitySession.Snapshot next = s.publish(IDS);
        s.setVisible(true);
        check(
                next.centerId().equals("netflix") && next.count("netflix") == 1,
                "Hidden promotion reflects one accepted launch");
        for (String id :
                Arrays.asList("yttv", "apple", "disney", "mlb", "chsn", "prime", "plex", "hdmi"))
            same(zero.placements, next.placements, id);
        s.recordOpen("youtube");
        s.setVisible(false);
        PopularitySession.Snapshot tied = s.publish(IDS);
        s.setVisible(true);
        check(
                tied.count("netflix") == 1 && tied.count("youtube") == 1,
                "Counts include accepted launches of both apps");
        s.recordOpen("apple");
        s.setVisible(false);
        PopularitySession.Snapshot band = s.publish(IDS);
        s.setVisible(true);
        check(band.count("apple") == 1, "Accept an open from another app in the same band");
        s.reset();
        check(
                s.snapshot() == band && band.count("netflix") == 1,
                "Reset under a dialog may not change visible cards");
        s.setVisible(false);
        PopularitySession.Snapshot reset = s.publish(IDS);
        check(
                reset.centerId().equals("youtube"),
                "Reset clears learned positions as well as counts");
        for (String id : IDS) check(reset.count(id) == 0, "Reset must clear every count");
        check(s.publish(IDS) == reset, "No-op hidden returns reuse the same snapshot");
        long revision = s.revision();
        s.recordOpen(PopularityLayout.ALL_APPS);
        s.recordOpen("input-settings");
        check(s.revision() == revision, "Controls must not count as opens");
        boolean immutable = false;
        try {
            reset.counts.put("youtube", 99L);
        } catch (UnsupportedOperationException expected) {
            immutable = true;
        }
        check(immutable, "Published counts must be immutable");
    }

    private static void historiesAndNavigation() {
        Random random = new Random(1193);
        List<PopularityLayout.Placement> before = Collections.emptyList();
        for (int trial = 0; trial < 600; trial++) {
            int n = trial < 500 ? 10 : 1 + random.nextInt(35);
            List<String> ids = new ArrayList<>();
            Map<String, Long> counts = new LinkedHashMap<>();
            for (int i = 0; i < n; i++) {
                String id = i < IDS.size() ? IDS.get(i) : "extra" + i;
                ids.add(id);
                counts.put(id, (long) random.nextInt(101));
            }
            List<PopularityLayout.Placement> after = PopularityLayout.plan(ids, counts, before);
            int rows = Math.max(3, (n + 5) / 5);
            List<Integer> distances = new ArrayList<>();
            for (int r = 0; r < rows; r++)
                for (int c = 0; c < 5; c++)
                    if (r != 2 || c != 3) distances.add(Math.abs(r - 1) + Math.abs(c - 2));
            Collections.sort(distances);
            List<Long> weights = new ArrayList<>(counts.values());
            weights.sort(Collections.reverseOrder());
            long minimum = 0, cost = 0;
            for (int i = 0; i < n; i++) minimum += weights.get(i) * distances.get(i);
            Set<String> occupied = new HashSet<>();
            for (PopularityLayout.Placement p : after) {
                cost += p.count * p.distance;
                check(occupied.add(p.row + "," + p.col), "Overlapping cells");
                for (PopularityLayout.Placement old : before)
                    if (old.id.equals(p.id)
                            && old.distance == p.distance
                            && old.row < rows
                            && !(old.row == 2 && old.col == 3)) same(before, after, p.id);
            }
            check(cost == minimum, "Must minimize weighted directional presses");
            check(
                    counts.get(center(after)).equals(Collections.max(counts.values())),
                    "Highest count belongs at center");
            List<PopularityLayout.Placement> nodes = new ArrayList<>(after);
            nodes.add(new PopularityLayout.Placement(PopularityLayout.ALL_APPS, 2, 3, 0));
            Map<String, Integer> seen = new HashMap<>();
            ArrayDeque<String> queue = new ArrayDeque<>();
            String start = center(after);
            seen.put(start, 0);
            queue.add(start);
            while (!queue.isEmpty()) {
                String id = queue.remove();
                for (int[] d : new int[][] {{-1, 0}, {1, 0}, {0, -1}, {0, 1}}) {
                    String next = PopularityLayout.neighbor(nodes, id, d[0], d[1]);
                    if (!seen.containsKey(next)) {
                        seen.put(next, seen.get(id) + 1);
                        queue.add(next);
                    }
                }
            }
            for (PopularityLayout.Placement p : after)
                check(
                        seen.containsKey(p.id) && seen.get(p.id) == p.distance,
                        "D-pad graph must match assigned distance");
            before = after;
        }
    }

    private static void persistence() throws Exception {
        PopularitySession s = new PopularitySession(PopularitySession.State.empty());
        s.publish(IDS);
        s.recordOpen("netflix");
        s.publish(IDS);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        s.state().write(new DataOutputStream(bytes));
        PopularitySession restored =
                new PopularitySession(
                        PopularitySession.State.read(
                                new DataInputStream(
                                        new ByteArrayInputStream(bytes.toByteArray()))));
        PopularitySession.Snapshot snapshot = restored.publish(IDS);
        check(
                snapshot.count("netflix") == 1 && snapshot.centerId().equals("netflix"),
                "Counts and learned slots must survive restart");
        for (String id : IDS) same(s.snapshot().placements, snapshot.placements, id);
        boolean truncated = false;
        try {
            PopularitySession.State.read(
                    new DataInputStream(
                            new ByteArrayInputStream(Arrays.copyOf(bytes.toByteArray(), 7))));
        } catch (IOException expected) {
            truncated = true;
        }
        check(truncated, "Truncated files must be rejected");
        byte[] wrong = bytes.toByteArray();
        wrong[0] = 0;
        boolean bad = false;
        try {
            PopularitySession.State.read(new DataInputStream(new ByteArrayInputStream(wrong)));
        } catch (IOException expected) {
            bad = true;
        }
        check(bad, "Unknown format must be rejected");
    }

    public static void main(String[] args) throws Exception {
        frozenAndZero();
        historiesAndNavigation();
        persistence();
        System.out.println(
                "Popularity policy passed: "
                        + assertions
                        + " assertions; zero initialization, frozen visibility, ranking, D-pad"
                        + " paths, reset, and persistence.");
    }
}
