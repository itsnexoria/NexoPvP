package dev.nexopvp.utils;

/** Small game rules with no Minecraft types, so they can be unit tested. */
public final class Rules {
    private Rules() {}

    /** A target that vanished or was replaced was killed only if its health hit zero (not just unloaded). */
    public static boolean killed(float targetHealth) { return targetHealth <= 0; }

    /** An empty slot takes anything; a worn piece is replaced only by a clearly better one. */
    public static boolean armorUpgrade(boolean slotEmpty, double wornScore, double candidateScore) {
        return slotEmpty || candidateScore > wornScore + 60;
    }

    /** A toggle-mode key flips on each press, so press only when its state differs from what we want. */
    public static boolean toggleNeedsPress(boolean isDown, boolean wantDown) { return isDown != wantDown; }

    /** Would we still be comfortable after ~1.8 s of the damage rate we have been taking? */
    public static boolean canAffordToEat(double hp, double recentDps, boolean justHit) {
        return !justHit && hp - recentDps * 1.8 * 1.25 >= 6;
    }

    /** Explosion damage, assuming full exposure and Hard difficulty (deliberately pessimistic). */
    public static double explosionDamage(double distance, double power, double armor) {
        double d = distance / (2 * power);
        if (d > 1) return 0;
        double impact = 1 - d;
        double dmg = ((impact * impact + impact) / 2.0 * 7.0 * 2 * power + 1.0) * 1.5;
        return dmg * (1.0 - Math.min(20.0, armor) / 25.0);
    }
}
