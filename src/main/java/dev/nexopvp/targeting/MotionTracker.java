package dev.nexopvp.targeting;

import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayDeque;

/**
 * Tracks the target's real motion (client-side entity velocity is unreliable for remote players, so
 * we difference positions ourselves) and models its strafing pattern and swing timing.
 *
 * Prediction use:
 *  - velocity()/predictedVelocity() feed aim lead.
 *  - If the target strafes with a regular period, predictedVelocity() reflects the lateral component
 *    just before the expected direction flip, so aim leads where they WILL be, not where they are.
 *  - msSinceSwing/swingInterval let shield logic raise guard right before their next hit.
 */
public final class MotionTracker {
    private final ArrayDeque<Vec3d> hist = new ArrayDeque<>();
    private int trackedId = -1;

    private int sinceFlip;
    private int lastLatSign;
    public double flipPeriod = 12;

    private boolean prevSwing;
    private int lastSwingTick = -100;
    public double swingInterval = 12;
    public int swings20;                  // swings in the last ~20 ticks
    private final ArrayDeque<Integer> swingTicks = new ArrayDeque<>();

    public double lateralSpeed;           // signed, relative to the line to me
    public double closingSpeed;           // positive when approaching me
    public boolean flippedThisTick;
    public boolean swungThisTick;
    public int tick;

    public void reset() { hist.clear(); trackedId = -1; sinceFlip = 0; lastLatSign = 0; swingTicks.clear(); }

    public void update(ClientPlayerEntity me, PlayerEntity t, int tick) {
        this.tick = tick;
        if (t == null) { reset(); return; }
        if (t.getId() != trackedId) { reset(); trackedId = t.getId(); }
        hist.addLast(t.getEntityPos());
        while (hist.size() > 5) hist.removeFirst();

        Vec3d v = velocity();
        Vec3d toMe = me.getEntityPos().subtract(t.getEntityPos());
        double hd = Math.hypot(toMe.x, toMe.z);
        if (hd > 1e-3) {
            double nx = toMe.x / hd, nz = toMe.z / hd;
            closingSpeed = v.x * nx + v.z * nz;
            lateralSpeed = v.x * -nz + v.z * nx;
        }

        flippedThisTick = false;
        sinceFlip++;
        int sign = Math.abs(lateralSpeed) > 0.05 ? (lateralSpeed > 0 ? 1 : -1) : 0;
        if (sign != 0) {
            if (lastLatSign != 0 && sign != lastLatSign) {
                flippedThisTick = true;
                if (sinceFlip >= 3 && sinceFlip <= 60) flipPeriod += (sinceFlip - flipPeriod) * 0.3;
                sinceFlip = 0;
            }
            lastLatSign = sign;
        }

        swungThisTick = t.handSwinging && !prevSwing;
        prevSwing = t.handSwinging;
        if (swungThisTick) {
            int gap = tick - lastSwingTick;
            if (gap >= 3 && gap <= 40) swingInterval += (gap - swingInterval) * 0.3;
            lastSwingTick = tick;
            swingTicks.addLast(tick);
        }
        while (!swingTicks.isEmpty() && tick - swingTicks.peekFirst() > 20) swingTicks.removeFirst();
        swings20 = swingTicks.size();
    }

    /** Average velocity in blocks/tick over the recent window. */
    public Vec3d velocity() {
        if (hist.size() < 2) return Vec3d.ZERO;
        return hist.peekLast().subtract(hist.peekFirst()).multiply(1.0 / (hist.size() - 1));
    }

    /** Velocity with the lateral component reflected if a strafe flip is due. */
    public Vec3d predictedVelocity(ClientPlayerEntity me, PlayerEntity t) {
        Vec3d v = velocity();
        if (sinceFlip >= flipPeriod - 1 && lastLatSign != 0) {
            Vec3d toMe = me.getEntityPos().subtract(t.getEntityPos());
            double hd = Math.hypot(toMe.x, toMe.z);
            if (hd > 1e-3) {
                double px = -toMe.z / hd, pz = toMe.x / hd;
                double lat = v.x * px + v.z * pz;
                v = v.subtract(px * 2 * lat, 0, pz * 2 * lat);
            }
        }
        return v;
    }

    public int ticksSinceSwing() { return tick - lastSwingTick; }

    /** True when the target is likely to swing within the next few ticks. */
    public boolean swingImminent(int window) {
        int since = ticksSinceSwing();
        return since >= swingInterval - window && since < swingInterval + 6;
    }
}
