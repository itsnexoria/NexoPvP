package dev.nexopvp.physics;

/**
 * Ender pearl flight model (same constants as the game): launch speed 1.5, gravity 0.03/tick, air drag 0.99,
 * the thrower's own velocity is added. Collision is delegated so this class has no Minecraft dependency.
 */
public final class PearlPhysics {
    public interface Collider {
        /** First solid point on the segment a->b, or null if the segment is clear. */
        double[] hit(double ax, double ay, double az, double bx, double by, double bz);
    }

    public record Landing(double x, double y, double z, int ticks, boolean hit) {}

    private PearlPhysics() {}

    /**
     * @param eye       thrower eye position
     * @param yawDeg    Minecraft yaw (0 = +Z, 90 = -X)
     * @param pitchDeg  Minecraft pitch (negative = looking up)
     * @param vel       thrower velocity (blocks/tick)
     */
    public static Landing simulate(double[] eye, double yawDeg, double pitchDeg, double[] vel, Collider c, int maxTicks, double voidY) {
        double yaw = Math.toRadians(yawDeg), pitch = Math.toRadians(pitchDeg);
        double dx = -Math.sin(yaw) * Math.cos(pitch), dy = -Math.sin(pitch), dz = Math.cos(yaw) * Math.cos(pitch);
        double vx = dx * 1.5 + vel[0], vy = dy * 1.5 + vel[1], vz = dz * 1.5 + vel[2];
        double x = eye[0], y = eye[1] - 0.1, z = eye[2];
        for (int t = 1; t <= maxTicks; t++) {
            double nx = x + vx, ny = y + vy, nz = z + vz;
            double[] h = c.hit(x, y, z, nx, ny, nz);
            if (h != null) return new Landing(h[0], h[1], h[2], t, true);
            x = nx; y = ny; z = nz;
            vx *= 0.99; vy = vy * 0.99 - 0.03; vz *= 0.99;
            if (y < voidY) return new Landing(x, y, z, t, false);
        }
        return new Landing(x, y, z, maxTicks, false);
    }
}
