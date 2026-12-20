package dev.nexopvp.ai.learning;

import dev.nexopvp.ai.decision.Situation;

/** Fixed-length feature vector of a fight situation, the input to LinearQ. Changing the layout resets learned weights. */
public final class Features {
    public static final int DIM = 22;

    private Features() {}

    private static double c(double v, double lo, double hi) { return Math.max(lo, Math.min(hi, v)); }

    public static double[] of(Situation s) {
        String w = s.tWeapon;
        return new double[]{
                1.0,
                s.myHpFrac,
                s.tHpFrac,
                Math.min(s.dist, 12) / 12.0,
                c((s.tArmor - s.myArmor) / 20.0, -1, 1),
                s.tBlocking ? 1 : 0,
                s.tHasShield ? 1 : 0,
                s.tHasTotem ? 1 : 0,
                w.equals("sword") ? 1 : 0,
                w.equals("axe") ? 1 : 0,
                w.equals("mace") ? 1 : 0,
                w.equals("spear") ? 1 : 0,
                w.equals("crystal") ? 1 : 0,
                w.equals("other") || w.equals("none") ? 1 : 0,
                s.healItems > 0 ? 1 : 0,
                s.cornered ? 1 : 0,
                c(s.closing * 3, -1, 1),
                s.pSwing,
                s.pBlock,
                s.pHeal,
                Math.min(s.others, 3) / 3.0,
                s.tOnGround ? 1 : 0};
    }
}
