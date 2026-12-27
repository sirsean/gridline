package dev.gridline.shared;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Pure layout policy: nearest distance first, preserving slots within a band. */
public final class PopularityLayout {
    public static final int CENTER_ROW = 1, CENTER_COL = 2;
    public static final String ALL_APPS = "@all-apps";
    private static final int[][] PREFERRED = {
        {1, 2}, {0, 2}, {1, 1}, {1, 3}, {2, 2},
        {0, 1}, {0, 3}, {1, 0}, {1, 4}, {2, 1}
    };

    public static final class Placement {
        public final String id;
        public final int row, col, distance;
        public final long count;

        public Placement(String id, int row, int col, long count) {
            this.id = id;
            this.row = row;
            this.col = col;
            this.distance = Math.abs(row - CENTER_ROW) + Math.abs(col - CENTER_COL);
            this.count = Math.max(0, count);
        }
    }

    private static int preference(Placement p) {
        for (int i = 0; i < PREFERRED.length; i++)
            if (p.row == PREFERRED[i][0] && p.col == PREFERRED[i][1]) return i;
        return 100 + p.row * 5 + p.col;
    }

    static List<Placement> cells(int appCount) {
        int rows = Math.max(3, (appCount + 5) / 5);
        List<Placement> result = new ArrayList<>();
        for (int row = 0; row < rows; row++)
            for (int col = 0; col < 5; col++) {
                if (row != 2 || col != 3) result.add(new Placement("", row, col, 0));
            }
        Collections.sort(
                result,
                Comparator.comparingInt((Placement p) -> p.distance)
                        .thenComparingInt(PopularityLayout::preference));
        return result;
    }

    public static List<Placement> plan(
            List<String> ids, Map<String, Long> counts, List<Placement> previous) {
        return plan(ids, counts, counts, previous);
    }

    public static List<Placement> plan(
            List<String> ids,
            Map<String, Long> counts,
            Map<String, Long> weights,
            List<Placement> previous) {
        if (ids.size() != new HashSet<>(ids).size())
            throw new IllegalArgumentException("Duplicate favorites");
        Map<String, Placement> old = new HashMap<>();
        for (Placement p : previous) old.put(p.id, p);
        Map<String, Integer> order = new HashMap<>();
        for (int i = 0; i < ids.size(); i++) order.put(ids.get(i), i);
        List<String> ranked = new ArrayList<>(ids);
        Collections.sort(
                ranked,
                (a, b) -> {
                    int byWeight = Long.compare(value(weights, b), value(weights, a));
                    if (byWeight != 0) return byWeight;
                    int da = old.containsKey(a) ? old.get(a).distance : Integer.MAX_VALUE;
                    int db = old.containsKey(b) ? old.get(b).distance : Integer.MAX_VALUE;
                    int byDistance = Integer.compare(da, db);
                    return byDistance != 0
                            ? byDistance
                            : Integer.compare(order.get(a), order.get(b));
                });
        Map<Integer, List<Placement>> bands = new LinkedHashMap<>();
        for (Placement cell : cells(ids.size()))
            bands.computeIfAbsent(cell.distance, k -> new ArrayList<>()).add(cell);
        List<Placement> result = new ArrayList<>();
        int offset = 0;
        for (List<Placement> band : bands.values()) {
            int end = Math.min(ranked.size(), offset + band.size());
            List<String> members = ranked.subList(offset, end);
            List<Placement> free = new ArrayList<>(band);
            List<String> remaining = new ArrayList<>();
            for (String id : members) {
                Placement before = old.get(id);
                int found = -1;
                for (int i = 0; before != null && i < free.size(); i++)
                    if (sameCell(before, free.get(i))) {
                        found = i;
                        break;
                    }
                if (found < 0) remaining.add(id);
                else {
                    Placement at = free.remove(found);
                    result.add(new Placement(id, at.row, at.col, value(counts, id)));
                }
            }
            for (String id : remaining) {
                Placement before = old.get(id);
                int best = 0;
                if (before != null)
                    for (int i = 1; i < free.size(); i++) {
                        if (moves(before, free.get(i)) < moves(before, free.get(best))) best = i;
                    }
                Placement at = free.remove(best);
                result.add(new Placement(id, at.row, at.col, value(counts, id)));
            }
            offset = end;
            if (offset == ranked.size()) break;
        }
        return Collections.unmodifiableList(result);
    }

    static long value(Map<String, Long> counts, String id) {
        Long n = counts.get(id);
        return n == null ? 0 : Math.max(0, n);
    }

    static boolean sameCell(Placement a, Placement b) {
        return a.row == b.row && a.col == b.col;
    }

    private static int moves(Placement a, Placement b) {
        return Math.abs(a.row - b.row) + Math.abs(a.col - b.col);
    }

    public static String neighbor(List<Placement> places, String fromId, int dr, int dc) {
        Placement from = null, best = null;
        for (Placement p : places) if (p.id.equals(fromId)) from = p;
        if (from == null) return fromId;
        for (Placement p : places) {
            boolean aligned =
                    dr != 0
                            ? p.col == from.col && (p.row - from.row) * dr > 0
                            : p.row == from.row && (p.col - from.col) * dc > 0;
            if (aligned && (best == null || moves(from, p) < moves(from, best))) best = p;
        }
        return best == null ? fromId : best.id;
    }
}
