package dev.nexopvp.utils;

import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.Vec3d;

public final class Calc {
    private Calc() {}

    /**
     * Worst-case end crystal damage (power 6, exposure assumed 1.0, Hard-difficulty x1.5),
     * reduced by an armor-points approximation. Deliberately conservative: it over-estimates damage
     * so the AI never takes a crystal trade it can't afford.
     */
    public static double crystalDamage(Vec3d crystal, LivingEntity e) {
        return crystalDamageAt(crystal, e.getEntityPos(), e);
    }

    /** Same as crystalDamage but for where the entity is expected to be (movement prediction). */
    public static double crystalDamageAt(Vec3d crystal, Vec3d entityPos, LivingEntity e) {
        return explosionDamageAt(crystal, entityPos, e, 6);
    }

    public static double explosionDamageAt(Vec3d center, Vec3d entityPos, LivingEntity e, double power) {
        return Rules.explosionDamage(entityPos.add(0, e.getHeight() * 0.5, 0).distanceTo(center), power, e.getArmor());
    }

    public static double clamp(double v, double lo, double hi) { return Math.max(lo, Math.min(hi, v)); }
}
