package dev.nexopvp.movement;

import dev.nexopvp.ai.decision.Situation;
import dev.nexopvp.ai.memory.OpponentProfile;
import dev.nexopvp.config.AiConfig;
import dev.nexopvp.targeting.MotionTracker;
import dev.nexopvp.utils.Aim;
import dev.nexopvp.utils.Controls;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.List;
import java.util.Random;
import net.minecraft.util.hit.HitResult;
import net.minecraft.world.RaycastContext;

/**
 * Translates a movement INTENT (set by strategies / AiController each tick) into key presses.
 *
 * Behaviours: approach, hold range, retreat (face away + sprint + hop), pursue, strafe with
 * randomised + profile-aware timing, hazard avoidance (lava/fire/cactus/void drops are checked
 * ahead of every pressed direction), corner detection with escape toward open space, and stuck recovery.
 * When the straight line is blocked, it follows the A* route from Pathfinder.
 */
public final class MovementController {
    public enum Intent { NONE, CLOSE, HOLD_RANGE, RETREAT, PURSUE }

    private Intent intent = Intent.NONE;
    private double range = 3.0;
    public boolean noSprint;      // crit logic needs sprint off at hit time
    public boolean forceJump;     // set by strategies (jump-crit, mace)
    public boolean noStrafe;
    public boolean cornered;      // result of last corner scan (read by AiController)
    public boolean hazardNear;
    public Vec3d threatPoint;     // set by AiController: centroid of all nearby enemies (retreat direction)

    private int scanTick;
    private int strafeDir = 1, strafeTimer, wtapAge = -1, stapTicks, stuckTicks, escapeTicks;
    private Vec3d lastPos = Vec3d.ZERO;
    private final Random rnd = new Random();

    public void want(Intent i, double range) { this.intent = i; this.range = range; }
    public void wtap() { wtapAge = 0; }
    /** S-tap: briefly step back after a hit to reset the opponent's knockback and re-open spacing. */
    public void stap() { stapTicks = 3; }
    public Intent intent() { return intent; }

    public void tick(ClientPlayerEntity p, PlayerEntity t, AiConfig cfg, MotionTracker mt, OpponentProfile prof, Situation s) {
        ClientWorld w = MinecraftClient.getInstance().world;
        Intent in = intent;
        boolean ns = noSprint, fj = forceJump, nst = noStrafe;
        intent = Intent.NONE; noSprint = false; forceJump = false; noStrafe = false; // one-tick requests
        if (w == null) return;

        if ((scanTick++ & 1) == 0) scanSurroundings(p, w, cfg); // every other tick is plenty

        if (in == Intent.NONE || t == null) {
            // Nothing requested: still escape water/lava on our own.
            if (p.isTouchingWater() || p.isInLava()) Controls.jump = true;
            return;
        }

        Vec3d to = t.getEntityPos().subtract(p.getEntityPos());
        double hd = Math.hypot(to.x, to.z);
        boolean airborne = !p.isOnGround();
        boolean fwd = false, back = false, jump = fj, sprint = false;

        boolean kiting = cfg.movementBehavior.equals("KITING");
        boolean aggressive = cfg.movementBehavior.equals("AGGRESSIVE");

        switch (in) {
            case CLOSE -> {
                double r = kiting ? range + 0.6 : aggressive ? Math.max(1.5, range - 0.5) : range;
                fwd = hd > r;
                back = hd < r - 1.0 && !aggressive;
                sprint = fwd; // walking cannot catch a sprinting opponent, and only sprint hits knock back
                if (cfg.bunnyHop && hd > 5 && sprint && p.isOnGround() && !kiting) jump = true; // sprint-jumping closes a gap faster than running
            }
            case HOLD_RANGE -> {
                fwd = hd > range + 0.5;
                back = hd < range - 0.7;
                sprint = hd > range + 2.0;
            }
            case PURSUE -> {
                fwd = true; sprint = true;
                if (cfg.bunnyHop && hd > 5 && p.isOnGround() && rnd.nextInt(3) == 0) jump = true;
            }
            case RETREAT -> {
                // Turn away and run; hop to make ourselves harder to hit.
                float away = Aim.yawTo(p.getEntityPos(), threatPoint != null ? threatPoint : t.getEntityPos()) + 180f;
                Aim.stepTo(p, away, 12f, 60f);
                fwd = true; sprint = true;
                if (cfg.bunnyHop && p.isOnGround() && hd < 9 && rnd.nextInt(4) != 0) jump = true;
            }
            default -> {}
        }

        // Pathfinding: when the straight line to the target is blocked (or it is far above/below us),
        // follow an A* route instead of walking into the wall.
        boolean pathable = cfg.usePathfinding && (in == Intent.CLOSE || in == Intent.PURSUE) && (hd > 2.5 || Math.abs(to.y) > 1.8);
        BlockPos wp = pathable ? nextWaypoint(p, t, w, cfg, to) : null;
        if (!pathable) path = List.of();
        boolean pathing = wp != null;
        boolean leap = false;
        if (pathing) {
            double wx = wp.getX() + 0.5 - p.getX(), wz = wp.getZ() + 0.5 - p.getZ();
            boolean above = Math.hypot(wx, wz) < 0.3; // waypoint straight up or down (ladder, water column)
            if (!above) Aim.stepTo(p, Aim.yawTo(p.getEntityPos(), new Vec3d(wp.getX() + 0.5, p.getY(), wp.getZ() + 0.5)), p.getPitch(), 45f);
            fwd = !above; back = false; sprint = hd > 4; jump = fj;
            BlockPos from = pathIdx > 0 ? path.get(pathIdx - 1) : pathStart;
            leap = from != null && Math.abs(wp.getX() - from.getX()) + Math.abs(wp.getZ() - from.getZ()) == 2
                    && (wp.getX() == from.getX() || wp.getZ() == from.getZ());
            if (leap) {
                sprint = false;
                double progress = (p.getX() - from.getX() - 0.5) * Integer.signum(wp.getX() - from.getX())
                        + (p.getZ() - from.getZ() - 0.5) * Integer.signum(wp.getZ() - from.getZ());
                if (p.isOnGround() && progress > 0.2) jump = true;
            }
            boolean vertical = p.isClimbing() || p.isTouchingWater();
            if (!leap && wp.getY() > p.getY() + (vertical ? 0.2 : 0.5) && (vertical || p.isOnGround())) jump = true; // step, climb or swim up
            if (p.isTouchingWater() && wp.getY() < p.getY() - 0.5) Controls.sneak = true; // dive
        }

        // Strafing: randomised period shaped by intensity; flips early if the opponent mirrors us.
        boolean left = false, right = false;
        boolean canStrafe = cfg.strafe && !nst && !pathing && in != Intent.RETREAT && in != Intent.PURSUE && hd < 4.5 && hd > 0.8;
        if (canStrafe) {
            strafeTimer--;
            if (strafeTimer <= 0) {
                if (rnd.nextInt(100) < 35 + cfg.strafeIntensity / 2) strafeDir = -strafeDir;
                double intensity = cfg.strafeIntensity / 100.0;
                strafeTimer = (int) (6 + rnd.nextInt(14) * (1.3 - intensity));
                if (prof != null && prof.strafeRate > 0.6) strafeTimer = Math.max(4, strafeTimer - 3); // they strafe a lot: stay unpredictable
            }
            if (cfg.strafeIntensity > 0) { left = strafeDir > 0; right = strafeDir < 0; }
            // Point blank, sprinting only runs us past them.
            if (hd < 2.5) sprint = false;
        }

        // Cornered: break out sideways toward the most open side.
        if (cornered && hd < 5 && !pathing) {
            escapeTicks = 12;
        }
        if (escapeTicks > 0 && !pathing) {
            escapeTicks--;
            int open = openSide(p, w);
            left = open > 0; right = open < 0; back = false; fwd = hd > 2.2;
            if (p.isOnGround()) jump = true;
        }

        // Stuck recovery: tried to move but barely did.
        Vec3d pos = p.getEntityPos();
        if ((fwd || back) && pos.squaredDistanceTo(lastPos) < 0.0016 && hd > 2.5) stuckTicks++; else stuckTicks = 0;
        lastPos = pos;
        if (pathing && stuckTicks > 8) { path = List.of(); pathCooldown = 0; stuckTicks = 0; jump = true; } // route blocked: re-plan
        else if (stuckTicks > 12) {
            jump = true; strafeDir = -strafeDir; escapeTicks = 8; stuckTicks = 0;
        }
        if (p.horizontalCollision && p.isOnGround()) jump = true; // auto-step blocks
        if ((p.isTouchingWater() && !(pathing && Controls.sneak)) || p.isInLava()) jump = true;

        // Hazard filter: never press a direction that leads into lava/fire/void.
        if (cfg.avoidHazards) {
            float yaw = p.getYaw();
            if (fwd && !leap && !safeDir(p, w, yaw)) { fwd = false; sprint = false; }
            if (back && !safeDir(p, w, yaw + 180f)) back = false;
            if (left && !safeDir(p, w, yaw - 90f)) { left = false; if (safeDir(p, w, yaw + 90f)) { right = true; strafeDir = -1; } }
            if (right && !safeDir(p, w, yaw + 90f)) { right = false; if (safeDir(p, w, yaw - 90f)) { left = true; strafeDir = 1; } }
        }

        // W-tap: release forward after a hit, for as long as the target's knockback calls for.
        if (wtapAge >= 0) {
            if (dev.nexopvp.utils.Rules.holdWtap(wtapAge, in == Intent.CLOSE ? hd : 99, -mt.closingSpeed, cfg.wtapMaxTicks)) { wtapAge++; fwd = false; sprint = false; }
            else wtapAge = -1;
        }
        if (stapTicks > 0) { stapTicks--; fwd = false; sprint = false; back = true; }
        if (ns || (airborne && in == Intent.CLOSE && hd < 3.5 && ns)) sprint = false;

        Controls.forward = fwd;
        Controls.back = back && !fwd;
        Controls.left = left && !right;
        Controls.right = right && !left;
        Controls.jump = jump;
        Controls.sprint = sprint && fwd && !ns;
    }

    /** Would a sidestep (dir < 0 left, > 0 right) avoid lava, fire and big drops? */
    public boolean safeStrafe(ClientPlayerEntity p, int dir) {
        ClientWorld w = MinecraftClient.getInstance().world;
        return w != null && safeDir(p, w, p.getYaw() + (dir < 0 ? -90f : 90f));
    }

    // ---------- pathfinding ----------

    private List<BlockPos> path = List.of();
    private int pathIdx, pathAge, pathCooldown, losTick;
    private boolean losClear = true;
    private BlockPos pathGoal, pathStart;

    public int pathRemaining() { return Math.max(0, path.size() - pathIdx); }

    private boolean lineClear(ClientPlayerEntity p, PlayerEntity t, ClientWorld w) {
        var hit = w.raycast(new RaycastContext(p.getEyePos(), t.getEyePos(), RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE, p));
        return hit.getType() == HitResult.Type.MISS;
    }

    /** Next waypoint to steer at, or null when a straight approach is fine (or no route exists). */
    private BlockPos nextWaypoint(ClientPlayerEntity p, PlayerEntity t, ClientWorld w, AiConfig cfg, Vec3d to) {
        if (losTick-- <= 0) { losTick = 4; losClear = lineClear(p, t, w); }
        if (losClear && Math.abs(to.y) <= 1.8) { path = List.of(); return null; }

        pathAge++; pathCooldown--;
        boolean goalMoved = pathGoal == null || pathGoal.getSquaredDistance(t.getBlockPos()) > 9;
        if ((path.isEmpty() || pathIdx >= path.size() || pathAge > 20 || goalMoved) && pathCooldown <= 0
                && (p.isOnGround() || p.isTouchingWater() || p.isClimbing())) { // not mid-jump over a gap
            pathStart = p.getBlockPos();
            path = Pathfinder.find(w, p.getBlockPos(), t.getBlockPos(), cfg.pathNodeBudget);
            pathIdx = 0; pathAge = 0; pathGoal = t.getBlockPos();
            pathCooldown = path.isEmpty() ? 20 : 10; // throttle searches
        }
        while (pathIdx < path.size()) {
            BlockPos wp = path.get(pathIdx);
            double dx = wp.getX() + 0.5 - p.getX(), dz = wp.getZ() + 0.5 - p.getZ();
            double dyMax = p.isClimbing() || p.isTouchingWater() ? 0.6 : 1.3;
            if (Math.hypot(dx, dz) < 0.6 && Math.abs(wp.getY() - p.getY()) < dyMax) pathIdx++;
            else return wp;
        }
        return null;
    }

    // ---------- environment scanning ----------

    private void scanSurroundings(ClientPlayerEntity p, ClientWorld w, AiConfig cfg) {
        BlockPos b = p.getBlockPos();
        int blocked = 0;
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI / 4;
            BlockPos q = BlockPos.ofFloored(p.getX() + Math.cos(a) * 1.4, p.getY() + 0.5, p.getZ() + Math.sin(a) * 1.4);
            if (!w.getBlockState(q).getCollisionShape(w, q).isEmpty()) blocked++;
        }
        cornered = blocked >= 4;
        hazardNear = false;
        for (int dx = -1; dx <= 1 && !hazardNear; dx++)
            for (int dz = -1; dz <= 1; dz++)
                if (dangerous(w, b.add(dx, 0, dz))) { hazardNear = true; break; }
    }

    /** +1 if the left side has more open space, -1 for right. */
    private int openSide(ClientPlayerEntity p, ClientWorld w) {
        int l = 0, r = 0;
        for (int d = 1; d <= 3; d++) {
            if (open(p, w, p.getYaw() - 90f, d)) l++;
            if (open(p, w, p.getYaw() + 90f, d)) r++;
        }
        return l >= r ? 1 : -1;
    }

    private boolean open(ClientPlayerEntity p, ClientWorld w, float yaw, double d) {
        Vec3d v = dir(yaw).multiply(d);
        BlockPos q = BlockPos.ofFloored(p.getX() + v.x, p.getY() + 0.5, p.getZ() + v.z);
        return w.getBlockState(q).getCollisionShape(w, q).isEmpty() && w.getBlockState(q.up()).getCollisionShape(w, q.up()).isEmpty();
    }

    private static Vec3d dir(float yaw) {
        double r = Math.toRadians(yaw);
        return new Vec3d(-Math.sin(r), 0, Math.cos(r));
    }

    /** Is stepping ~1.5 blocks in this yaw direction safe (no lava/fire/cactus, no drop > 3 blocks)? */
    private boolean safeDir(ClientPlayerEntity p, ClientWorld w, float yaw) {
        Vec3d d = dir(yaw);
        for (double k : new double[]{0.9, 1.7}) {
            BlockPos at = BlockPos.ofFloored(p.getX() + d.x * k, p.getY(), p.getZ() + d.z * k);
            if (dangerous(w, at) || dangerous(w, at.up())) return false;
            boolean ground = !p.isOnGround(); // airborne (mace launch, jump): only block/lava hazards matter, or we could never steer in the air
            for (int dy = 0; dy <= 3; dy++) {
                BlockPos g = at.down(dy);
                if (w.getFluidState(g).isIn(FluidTags.LAVA)) return false;
                if (w.getFluidState(g).isIn(FluidTags.WATER)) { ground = true; break; }
                if (!w.getBlockState(g).getCollisionShape(w, g).isEmpty()) { ground = true; break; }
            }
            if (!ground) return false;
        }
        return true;
    }

    public static boolean dangerous(ClientWorld w, BlockPos pos) {
        if (w.getFluidState(pos).isIn(FluidTags.LAVA)) return true;
        BlockState st = w.getBlockState(pos);
        Block b = st.getBlock();
        return b == Blocks.COBWEB || b == Blocks.FIRE || b == Blocks.SOUL_FIRE || b == Blocks.CACTUS || b == Blocks.MAGMA_BLOCK
                || b == Blocks.CAMPFIRE || b == Blocks.SOUL_CAMPFIRE || b == Blocks.SWEET_BERRY_BUSH || b == Blocks.WITHER_ROSE;
    }
}
