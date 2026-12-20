import dev.nexopvp.movement.PathSearch;
import net.minecraft.util.math.BlockPos;
import java.util.*;

public class PathTest {
    /** Voxel world: set of solid cells, lava cells, water cells. Floor at y=0 solid everywhere in [-20,20]. */
    static class W implements PathSearch.Grid {
        Set<BlockPos> solid = new HashSet<>(), lava = new HashSet<>(), water = new HashSet<>();
        W() { for (int x = -20; x <= 20; x++) for (int z = -20; z <= 20; z++) solid.add(new BlockPos(x, 0, z)); }
        void box(int x0,int y0,int z0,int x1,int y1,int z1,Set<BlockPos> set){ for(int x=x0;x<=x1;x++)for(int y=y0;y<=y1;y++)for(int z=z0;z<=z1;z++)set.add(new BlockPos(x,y,z)); }
        void remove(int x0,int y0,int z0,int x1,int y1,int z1){ for(int x=x0;x<=x1;x++)for(int y=y0;y<=y1;y++)for(int z=z0;z<=z1;z++)solid.remove(new BlockPos(x,y,z)); }
        public boolean passable(BlockPos p) { return !solid.contains(p) && !lava.contains(p); }
        public boolean water(BlockPos p) { return water.contains(p); }
        public boolean solidFloor(BlockPos p) { return solid.contains(p); }
    }
    static int fails = 0;
    static void check(String name, boolean ok, String info) { System.out.println((ok ? "PASS " : "FAIL ") + name + "  " + info); if (!ok) fails++; }

    /** Walk the path and verify every step is a legal move. */
    static String validate(W w, BlockPos start, List<BlockPos> path) {
        BlockPos cur = start;
        for (BlockPos n : path) {
            int dx = Math.abs(n.getX()-cur.getX()), dz = Math.abs(n.getZ()-cur.getZ()), dy = n.getY()-cur.getY();
            if (dx > 1 || dz > 1 || (dx == 0 && dz == 0)) return "bad horizontal step " + cur + "->" + n;
            if (dy > 1 || dy < -3) return "bad vertical step " + cur + "->" + n;
            if (dy > 0 && (dx + dz) != 1) return "diagonal climb " + cur + "->" + n;
            if (!w.passable(n) || !w.passable(n.up())) return "inside block " + n;
            if (!w.water(n) && !w.solidFloor(n.down())) return "no floor " + n;
            if (w.lava.contains(n) || w.lava.contains(n.down())) return "lava " + n;
            cur = n;
        }
        return "";
    }

    public static void main(String[] a) {
        BlockPos S = new BlockPos(0, 1, 0);

        { W w = new W(); var p = PathSearch.find(w, S, new BlockPos(10, 1, 0), 700);
          check("open floor straight", !p.isEmpty() && p.get(p.size()-1).equals(new BlockPos(10,1,0)) && p.size() == 10, "len=" + p.size() + " " + validate(w,S,p)); }

        { W w = new W(); w.box(5,1,-8,5,3,8,w.solid); // wall 3 high, 17 wide, x=5
          var p = PathSearch.find(w, S, new BlockPos(10,1,0), 1500);
          boolean around = p.stream().anyMatch(b -> Math.abs(b.getZ()) >= 9);
          check("wall: routes around", !p.isEmpty() && p.get(p.size()-1).equals(new BlockPos(10,1,0)) && around && validate(w,S,p).isEmpty(), "len=" + p.size() + " " + validate(w,S,p)); }

        { W w = new W(); w.box(5,1,-30,5,1,30,w.solid); // 1-high wall: step over it
          var p = PathSearch.find(w, S, new BlockPos(10,1,0), 700);
          boolean over = p.stream().anyMatch(b -> b.getX()==5 && b.getY()==2);
          check("1-block wall: steps over", !p.isEmpty() && over && validate(w,S,p).isEmpty(), "len=" + p.size() + " " + validate(w,S,p)); }

        { W w = new W(); w.box(5,1,-30,5,2,30,w.solid); // 2-high wall, long: cannot step, must fail to reach (partial)
          var p = PathSearch.find(w, S, new BlockPos(10,1,0), 400);
          boolean reached = !p.isEmpty() && p.get(p.size()-1).equals(new BlockPos(10,1,0));
          check("2-high long wall: does not teleport through", !reached && validate(w,S,p).isEmpty(), "len=" + p.size() + " " + validate(w,S,p)); }

        { W w = new W(); w.box(4,0,-1,6,0,1,w.lava); w.remove(4,0,-1,6,0,1); // 3x3 lava pit in floor
          var p = PathSearch.find(w, S, new BlockPos(10,1,0), 700);
          check("lava pit: avoided", !p.isEmpty() && validate(w,S,p).isEmpty() && p.get(p.size()-1).equals(new BlockPos(10,1,0)), "len=" + p.size() + " " + validate(w,S,p)); }

        { W w = new W(); w.remove(4,0,-30,4,0,30); // 1-wide trench x=4, depth to y=-1 (floor gone): fall 1 then climb not possible (2 up)
          w.box(4,-1,-30,4,-1,30,w.solid);          // trench floor at y=-1, so landing at y=0 feet; climbing out = +1 step
          var p = PathSearch.find(w, S, new BlockPos(10,1,0), 900);
          check("trench: drop and climb out", !p.isEmpty() && validate(w,S,p).isEmpty() && p.get(p.size()-1).equals(new BlockPos(10,1,0)), "len=" + p.size() + " " + validate(w,S,p)); }

        { W w = new W(); w.box(8,1,-1,8,3,1,w.solid); // target on a 4-high tower
          w.box(10,1,0,10,4,0,w.solid);
          var p = PathSearch.find(w, S, new BlockPos(10,6,0), 900);
          check("tower target: partial path, valid", validate(w,S,p).isEmpty(), "len=" + p.size() + " " + validate(w,S,p)); }

        { W w = new W(); w.box(-1,1,-1,1,1,1,w.solid); w.solid.remove(new BlockPos(0,1,0)); // hole shape: start inside ring
          var p = PathSearch.find(w, S, new BlockPos(10,1,0), 700);
          check("start in 1-block ring: steps out", !p.isEmpty() && validate(w,S,p).isEmpty(), "len=" + p.size() + " " + validate(w,S,p)); }

        { W w = new W(); w.box(10,0,-30,10,0,30,w.solid); // goal in mid-air above floor: settles down
          var p = PathSearch.find(w, S, new BlockPos(10,6,0), 700);
          check("goal mid-air settles to floor", !p.isEmpty() && validate(w,S,p).isEmpty(), "len=" + p.size() + " last=" + (p.isEmpty()? "-" : p.get(p.size()-1))); }

        { W w = new W(); long t0 = System.nanoTime(); int n = 0;
          w.box(5,1,-15,5,3,15,w.solid); w.box(-3,1,-15,-3,3,15,w.solid);
          for (int i = 0; i < 20; i++) { PathSearch.find(w, S, new BlockPos(15,1,i-10), 2000); n++; }
          double ms = (System.nanoTime() - t0) / 1e6 / n;
          check("performance (2000-node budget)", ms < 25, String.format("%.2f ms per search", ms)); }

        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
