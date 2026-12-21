package dev.nexopvp.survival;

import dev.nexopvp.physics.PearlPhysics;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

/** Simulates candidate throws with the pearl physics model and keeps only landings that are safe. */
public final class PearlPlanner {
    public record Plan(float yaw, float pitch, Vec3d land) {}

    private PearlPlanner() {}

    /** @param escape true = maximise distance from {@code threat}; false = land close to it (but not on top). */
    public static Plan plan(ClientPlayerEntity p, ClientWorld w, Vec3d threat, boolean escape) {
        double base = dev.nexopvp.utils.Aim.yawTo(p.getEntityPos(), threat) + (escape ? 180 : 0);
        double[] eye = {p.getEyePos().x, p.getEyePos().y, p.getEyePos().z};
        Vec3d v = p.getVelocity();
        double[] vel = {v.x, p.isOnGround() ? 0 : v.y, v.z};
        double voidY = w.getBottomY() - 8;
        PearlPhysics.Collider col = (ax, ay, az, bx, by, bz) -> {
            var r = w.raycast(new RaycastContext(new Vec3d(ax, ay, az), new Vec3d(bx, by, bz),
                    RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, p));
            if (r.getType() == HitResult.Type.MISS) return null;
            Vec3d h = r.getPos();
            return new double[]{h.x, h.y, h.z};
        };
        Plan best = null;
        double bestScore = -1e9;
        int span = escape ? 90 : 20, step = escape ? 30 : 10;
        for (int dy = -span; dy <= span; dy += step) {
            for (int pitch = -60; pitch <= -8; pitch += 8) {
                float yaw = (float) (base + dy);
                var l = PearlPhysics.simulate(eye, yaw, pitch, vel, col, 90, voidY);
                if (!l.hit()) continue;
                Vec3d land = new Vec3d(l.x(), l.y(), l.z());
                if (!safe(w, land)) continue;
                double d = Math.hypot(land.x - threat.x, land.z - threat.z);
                double score = escape ? Math.min(d, 30) : (d < 3 ? -50 + d : -Math.abs(d - 3.5));
                if (escape) {
                    // Out of their line of sight is worth a lot: they cannot chase or shoot what they cannot see.
                    var los = w.raycast(new RaycastContext(land.add(0, 1.6, 0), threat.add(0, 1.6, 0),
                            RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, p));
                    if (los.getType() != HitResult.Type.MISS) score += 8;
                }
                if (score > bestScore) { bestScore = score; best = new Plan(yaw, pitch, land); }
            }
        }
        return best;
    }

    /** Solid, non-fluid floor; two blocks of headroom; no lava within 2 blocks. */
    public static boolean safe(ClientWorld w, Vec3d land) {
        BlockPos floor = BlockPos.ofFloored(land.x, land.y - 0.05, land.z);
        if (w.getBlockState(floor).isAir() || !w.getFluidState(floor).isEmpty()) return false;
        BlockPos feet = floor.up();
        if (w.getBlockState(feet).isSolid() || w.getBlockState(feet.up()).isSolid()) return false;
        for (int x = -2; x <= 2; x++)
            for (int y = -2; y <= 1; y++)
                for (int z = -2; z <= 2; z++)
                    if (w.getFluidState(floor.add(x, y, z)).isIn(FluidTags.LAVA)) return false;
        return true;
    }
}
