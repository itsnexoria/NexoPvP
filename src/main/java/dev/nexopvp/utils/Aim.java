package dev.nexopvp.utils;

import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

public final class Aim {
    private Aim() {}

    public static float yawTo(Vec3d from, Vec3d to) {
        return (float) (MathHelper.atan2(to.z - from.z, to.x - from.x) * 180.0 / Math.PI) - 90f;
    }

    public static float pitchTo(Vec3d from, Vec3d to) {
        double dx = to.x - from.x, dz = to.z - from.z;
        return (float) -(MathHelper.atan2(to.y - from.y, Math.sqrt(dx * dx + dz * dz)) * 180.0 / Math.PI);
    }

    /** Rotate toward a world point, limited to maxStep degrees per tick (snaps when close). */
    public static void toward(ClientPlayerEntity p, Vec3d point, float maxStep) {
        Vec3d eye = p.getEyePos();
        stepTo(p, yawTo(eye, point), MathHelper.clamp(pitchTo(eye, point), -90f, 90f), maxStep);
    }

    public static void stepTo(ClientPlayerEntity p, float ty, float tp, float maxStep) {
        float dy = MathHelper.wrapDegrees(ty - p.getYaw());
        float dp = tp - p.getPitch();
        p.setYaw(p.getYaw() + MathHelper.clamp(dy, -maxStep, maxStep));
        p.setPitch(MathHelper.clamp(p.getPitch() + MathHelper.clamp(dp, -maxStep, maxStep), -90f, 90f));
    }

    /** Angular distance (deg) between current look direction and a point. */
    public static double error(ClientPlayerEntity p, Vec3d point) {
        Vec3d eye = p.getEyePos();
        double dy = MathHelper.wrapDegrees(yawTo(eye, point) - p.getYaw());
        double dp = pitchTo(eye, point) - p.getPitch();
        return Math.sqrt(dy * dy + dp * dp);
    }

    /** Is `from` inside the 180-degree frontal arc of `e`? (A shield only blocks what comes from the front.) */
    public static boolean inFront(Entity e, Vec3d from) {
        Vec3d look = e.getRotationVec(1.0f);
        Vec3d to = from.subtract(e.getEntityPos());
        double hd = Math.hypot(to.x, to.z);
        if (hd < 1e-6) return true;
        return (look.x * to.x + look.z * to.z) / (hd * Math.max(1e-6, Math.hypot(look.x, look.z))) > 0;
    }

    /** Eye-to-hitbox distance: what the server uses for reach checks. */
    public static double reach(Entity a, Entity b) {
        Vec3d eye = a.getEyePos();
        Box bb = b.getBoundingBox();
        double x = MathHelper.clamp(eye.x, bb.minX, bb.maxX);
        double y = MathHelper.clamp(eye.y, bb.minY, bb.maxY);
        double z = MathHelper.clamp(eye.z, bb.minZ, bb.maxZ);
        return eye.distanceTo(new Vec3d(x, y, z));
    }
}
