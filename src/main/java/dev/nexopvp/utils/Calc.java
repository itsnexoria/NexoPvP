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
        double d = e.getEntityPos().add(0, e.getHeight() * 0.5, 0).distanceTo(crystal) / 12.0;
        if (d > 1) return 0;
        double impact = 1 - d;
        double dmg = (impact * impact + impact) / 2.0 * 7.0 * 12.0 + 1.0;
        dmg *= 1.5;
        dmg *= 1.0 - Math.min(20.0, e.getArmor()) / 25.0;
        return dmg;
    }

    /** Same as crystalDamage but for where the entity is expected to be (movement prediction). */
    public static double crystalDamageAt(Vec3d crystal, Vec3d entityPos, LivingEntity e) {
        double d = entityPos.add(0, e.getHeight() * 0.5, 0).distanceTo(crystal) / 12.0;
        if (d > 1) return 0;
        double impact = 1 - d;
        double dmg = (impact * impact + impact) / 2.0 * 7.0 * 12.0 + 1.0;
        dmg *= 1.5;
        dmg *= 1.0 - Math.min(20.0, e.getArmor()) / 25.0;
        return dmg;
    }

    public static double clamp(double v, double lo, double hi) { return Math.max(lo, Math.min(hi, v)); }
}
