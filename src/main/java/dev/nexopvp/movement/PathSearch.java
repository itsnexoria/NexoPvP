package dev.nexopvp.movement;

import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * Bounded A* over loaded blocks. A cell is a FEET position; it is standable when feet and head are free
 * and there is a full-height solid floor under it (or it is water). Moves: 8-way walking (diagonals only
 * when both side cells are free), one-block step-ups (cardinal only, needs headroom), drops of up to 3 blocks.
 * Lava, fire, cactus, magma, berry bushes and campfires are never entered. If the goal is not reached within
 * maxNodes the path to the explored node closest to the goal is returned, so the bot still makes progress
 * and re-plans from there.
 */
public final class PathSearch {
    private static final class N {
        final BlockPos pos; final long key; final N parent; final double g, f;
        boolean closed;
        N(BlockPos pos, N parent, double g, double h) { this.pos = pos; this.key = pos.asLong(); this.parent = parent; this.g = g; this.f = g + h; }
    }

    private static final int[][] DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    /** Minimal world view so the search can be unit-tested without Minecraft. */
    public interface Grid {
        boolean passable(BlockPos p);    // feet/head cell: no collision, no lava, no hazard
        boolean water(BlockPos p);       // cell contains water (swimmable)
        boolean solidFloor(BlockPos p);  // full-height, safe block to stand on
    }

    private PathSearch() {}

    /** @return waypoints (feet cells) excluding the start; empty if no usable start/goal. */
    public static List<BlockPos> find(Grid w, BlockPos start, BlockPos goal, int maxNodes) {
        BlockPos s = settle(w, start), e = settle(w, goal);
        if (s == null || e == null) return List.of();

        PriorityQueue<N> open = new PriorityQueue<>(Comparator.comparingDouble((N n) -> n.f));
        Map<Long, N> all = new HashMap<>();
        N sn = new N(s, null, 0, h(s, e));
        open.add(sn);
        all.put(sn.key, sn);
        N best = sn;
        int expanded = 0;

        while (!open.isEmpty() && expanded < maxNodes) {
            N cur = open.poll();
            if (cur.closed || all.get(cur.key) != cur) continue; // stale queue entry
            cur.closed = true;
            expanded++;
            if (cur.pos.equals(e)) { best = cur; break; }
            if (h(cur.pos, e) < h(best.pos, e)) best = cur;

            for (int[] d : DIRS) {
                boolean diag = d[0] != 0 && d[1] != 0;
                BlockPos side = cur.pos.add(d[0], 0, d[1]);
                if (diag && (!passable(w, cur.pos.add(d[0], 0, 0)) || !passable(w, cur.pos.add(0, 0, d[1]))
                        || !passable(w, cur.pos.add(d[0], 1, 0)) || !passable(w, cur.pos.add(0, 1, d[1])))) continue;

                BlockPos next = null;
                double cost = diag ? 1.414 : 1.0;
                if (standable(w, side)) {
                    next = side;
                } else if (!diag && passable(w, cur.pos.up(2)) && standable(w, side.up())) {
                    next = side.up(); cost += 0.5;                                  // step up
                } else if (!diag && passable(w, side) && passable(w, side.up())) {
                    for (int drop = 1; drop <= 3; drop++) {                         // walk off an edge and fall
                        BlockPos land = side.down(drop);
                        if (!passable(w, land.up())) break;
                        if (standable(w, land)) { next = land; cost += 0.8 + drop * 0.6; break; }
                        if (!passable(w, land)) break;
                    }
                }
                if (next == null) continue;
                if (w.water(next)) cost += 1.5;                  // swimming is slow

                double g = cur.g + cost;
                N old = all.get(next.asLong());
                if (old != null && old.g <= g) continue;
                N nn = new N(next, cur, g, h(next, e));
                all.put(nn.key, nn);
                open.add(nn);
            }
        }

        ArrayList<BlockPos> out = new ArrayList<>();
        for (N n = best; n != null && n.parent != null; n = n.parent) out.add(n.pos);
        Collections.reverse(out);
        return out;
    }

    private static double h(BlockPos a, BlockPos b) {
        double dx = Math.abs(a.getX() - b.getX()), dz = Math.abs(a.getZ() - b.getZ());
        double dy = Math.abs(a.getY() - b.getY());
        return Math.max(dx, dz) + 0.414 * Math.min(dx, dz) + dy * 0.6;
    }

    /** Nearest standable cell at or just below/above a position (players are often mid-jump). */
    private static BlockPos settle(Grid w, BlockPos p) {
        if (standable(w, p)) return p;
        if (standable(w, p.up())) return p.up();
        for (int i = 1; i <= 5; i++) if (standable(w, p.down(i))) return p.down(i);
        return null;
    }

    static boolean standable(Grid w, BlockPos p) {
        if (!w.passable(p) || !w.passable(p.up())) return false;
        return w.water(p) || w.solidFloor(p.down());
    }

    static boolean passable(Grid w, BlockPos p) { return w.passable(p); }
}
