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

    /**
     * Keep forward released after a hit? Two ticks always (resets sprint); then, up to maxTicks, while we are close and
     * the hit did not push them away, so we do not run into them. Chase at once when knockback carries them off.
     */
    public static boolean holdWtap(int ticksSinceHit, double distance, double awaySpeed, int maxTicks) {
        return ticksSinceHit < 2 || (ticksSinceHit < maxTicks && awaySpeed <= 0.1 && distance < 2.4);
    }

    /** Break off to make room for a slow heal: low enough to want it, and clearly losing the trade. */
    public static boolean shouldDisengage(double hpFrac, double healThreshold, double theirFrac) {
        return hpFrac < healThreshold && hpFrac + 0.1 < theirFrac;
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
