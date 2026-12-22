package dev.nexopvp.combat;

import dev.nexopvp.utils.Aim;
import dev.nexopvp.utils.Inv;
import net.minecraft.util.Hand;

/** Casts a fishing rod at a target 4-7 blocks away and reels it in, pulling them into melee range. */
public final class RodTrick {
    private int cd, reelIn = -1;

    public boolean tick(CombatContext c) {
        if (cd > 0) cd--;
        if (reelIn >= 0 && !Inv.is(c.me.getMainHandStack(), "fishing_rod")) { reelIn = -1; cd = 60; } // another item is in hand: reeling would use it
        if (reelIn >= 0) {
            Aim.toward(c.me, c.aimPoint(), 120f);
            if (--reelIn == 0) {
                c.mc.interactionManager.interactItem(c.me, Hand.MAIN_HAND); // reel in
                reelIn = -1;
                cd = 140;
            }
            return true;
        }
        if (cd > 0 || !c.cfg.useRod || c.s.dist < 4.0 || c.s.dist > 7.0 || c.s.myHpFrac < 0.3 || !c.me.canSee(c.target)) return false;
        int slot = Inv.bring(c.mc, s -> Inv.is(s, "fishing_rod"), s -> 0);
        if (slot < 0) { cd = 100; return false; }
        Inv.select(c.me, slot);
        Aim.toward(c.me, c.aimPoint(), 180f);
        c.mc.interactionManager.interactItem(c.me, Hand.MAIN_HAND); // cast
        reelIn = 7;
        return true;
    }
}
