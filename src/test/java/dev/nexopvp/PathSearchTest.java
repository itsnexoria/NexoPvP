package dev.nexopvp;

import dev.nexopvp.movement.PathSearch;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class PathSearchTest {
    /** Voxel world with a solid floor at y=0 in [-20,20]. */
    static class W implements PathSearch.Grid {
        final Set<BlockPos> solid = new HashSet<>(), lava = new HashSet<>();
        W() { for (int x = -20; x <= 20; x++) for (int z = -20; z <= 20; z++) solid.add(new BlockPos(x, 0, z)); }
        void box(int x0, int y0, int z0, int x1, int y1, int z1) {
            for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) solid.add(new BlockPos(x, y, z));
        }
        void carve(int x0, int y0, int z0, int x1, int y1, int z1) {
            for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) solid.remove(new BlockPos(x, y, z));
        }
        public boolean passable(BlockPos p) { return !solid.contains(p) && !lava.contains(p); }
        public boolean water(BlockPos p) { return false; }
        public boolean solidFloor(BlockPos p) { return solid.contains(p); }
    }

    static final BlockPos S = new BlockPos(0, 1, 0);

    /** Every step must be a legal move: 1 cell horizontally, up at most 1 (cardinal), down at most 3, never into blocks. */
    static void assertLegal(W w, List<BlockPos> path) {
        BlockPos cur = S;
        for (BlockPos n : path) {
            int dx = Math.abs(n.getX() - cur.getX()), dz = Math.abs(n.getZ() - cur.getZ()), dy = n.getY() - cur.getY();
            assertTrue(dx <= 1 && dz <= 1 && dx + dz > 0, "bad horizontal step " + cur + "->" + n);
            assertTrue(dy <= 1 && dy >= -3, "bad vertical step " + cur + "->" + n);
            if (dy > 0) assertEquals(1, dx + dz, "diagonal climb " + cur + "->" + n);
            assertTrue(w.passable(n) && w.passable(n.up()), "inside block " + n);
            assertTrue(w.solidFloor(n.down()), "no floor " + n);
            assertFalse(w.lava.contains(n) || w.lava.contains(n.down()), "lava " + n);
            cur = n;
        }
    }

    static BlockPos last(List<BlockPos> p) { return p.get(p.size() - 1); }

    @Test void openFloorIsStraight() {
        W w = new W();
        var p = PathSearch.find(w, S, new BlockPos(10, 1, 0), 700);
        assertEquals(10, p.size());
        assertEquals(new BlockPos(10, 1, 0), last(p));
        assertLegal(w, p);
    }

    @Test void routesAroundWall() {
        W w = new W(); w.box(5, 1, -8, 5, 3, 8);
        var p = PathSearch.find(w, S, new BlockPos(10, 1, 0), 1500);
        assertEquals(new BlockPos(10, 1, 0), last(p));
        assertTrue(p.stream().anyMatch(b -> Math.abs(b.getZ()) >= 9), "should detour around the wall end");
        assertLegal(w, p);
    }

    @Test void stepsOverOneBlockWall() {
        W w = new W(); w.box(5, 1, -30, 5, 1, 30);
        var p = PathSearch.find(w, S, new BlockPos(10, 1, 0), 700);
        assertTrue(p.stream().anyMatch(b -> b.getX() == 5 && b.getY() == 2));
        assertLegal(w, p);
    }

    @Test void cannotClimbTwoBlocks() {
        W w = new W(); w.box(5, 1, -30, 5, 2, 30);
        var p = PathSearch.find(w, S, new BlockPos(10, 1, 0), 400);
        assertFalse(!p.isEmpty() && last(p).equals(new BlockPos(10, 1, 0)), "must not pass a 2-high wall");
        assertLegal(w, p);
    }

    @Test void avoidsLava() {
        W w = new W(); w.carve(4, 0, -1, 6, 0, 1);
        for (int x = 4; x <= 6; x++) for (int z = -1; z <= 1; z++) w.lava.add(new BlockPos(x, 0, z));
        var p = PathSearch.find(w, S, new BlockPos(10, 1, 0), 700);
        assertEquals(new BlockPos(10, 1, 0), last(p));
        assertLegal(w, p);
    }

    @Test void dropsIntoAndClimbsOutOfTrench() {
        W w = new W(); w.carve(4, 0, -30, 5, 0, 30); w.box(4, -1, -30, 5, -1, 30); // two wide: too far to jump
        var p = PathSearch.find(w, S, new BlockPos(10, 1, 0), 900);
        assertEquals(new BlockPos(10, 1, 0), last(p));
        assertLegal(w, p);
    }

    @Test void midAirGoalSettlesToFloor() {
        W w = new W();
        var p = PathSearch.find(w, S, new BlockPos(10, 6, 0), 700);
        assertEquals(new BlockPos(10, 1, 0), last(p));
    }

    @Test void searchIsFast() {
        W w = new W(); w.box(5, 1, -15, 5, 3, 15); w.box(-3, 1, -15, -3, 3, 15);
        long t0 = System.nanoTime();
        for (int i = 0; i < 20; i++) PathSearch.find(w, S, new BlockPos(15, 1, i - 10), 2000);
        double ms = (System.nanoTime() - t0) / 1e6 / 20;
        assertTrue(ms < 25, "too slow: " + ms + " ms");
    }

    @Test void jumpsAOneBlockGap() {
        W w = new W(); w.carve(5, 0, -30, 5, 0, 30);
        var p = PathSearch.find(w, S, new BlockPos(10, 1, 0), 900);
        assertEquals(new BlockPos(10, 1, 0), last(p));
        assertFalse(p.stream().anyMatch(b -> b.getX() == 5), "should leap over, not enter");
    }

    @Test void neverJumpsOverLava() {
        W w = new W() { @Override public boolean deadly(BlockPos p) { return lava.contains(p); } };
        w.carve(5, 0, -30, 5, 0, 30);
        for (int z = -30; z <= 30; z++) w.lava.add(new BlockPos(5, -1, z));
        var p = PathSearch.find(w, S, new BlockPos(10, 1, 0), 900);
        assertTrue(p.isEmpty() || last(p).getX() < 5);
    }

    @Test void climbsALadder() {
        W w = new W() {
            @Override public boolean climbable(BlockPos p) { return p.getX() == 4 && p.getZ() == 0 && p.getY() >= 1 && p.getY() <= 4; }
        };
        w.box(5, 1, -30, 12, 4, 30);
        var p = PathSearch.find(w, S, new BlockPos(8, 5, 0), 2000);
        assertEquals(new BlockPos(8, 5, 0), last(p));
    }

    @Test void swimsUpToTheSurface() {
        W w = new W() {
            @Override public boolean water(BlockPos p) { return p.getY() >= 1 && p.getY() <= 4 && !solid.contains(p); }
        };
        var p = PathSearch.find(w, S, new BlockPos(0, 4, 0), 900);
        assertEquals(new BlockPos(0, 4, 0), last(p));
    }
}
