package dev.nexopvp.combat;

import dev.nexopvp.utils.Aim;
import dev.nexopvp.utils.Controls;
import dev.nexopvp.utils.Inv;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.Vec3d;

/** Crystal opener: slow-falling arrow, pearl in behind it, then the crystal strategy takes over. */
public final class SlowFallCombo {
    private int cd, pearlIn;

    public boolean tick(CombatContext c) {
        ClientPlayerEntity p = c.me;
        if (cd > 0) cd--;
        if (pearlIn > 0) {
            if (--pearlIn == 0) c.ai.survival.pearlIn(c.ai, p, c.target); // no pearl or no safe landing: just walk in
            return true;
        }
        double d = c.s.dist;
        if (!c.cfg.slowFallCombo || c.ai.combat.active != CombatStyle.CRYSTAL || cd > 0 || d < 6 || d > 25
                || c.s.myHpFrac < 0.5 || !p.canSee(c.target) || !Inv.has(p, Inv::slowFallingArrow)
                || !Inv.has(p, s -> Inv.is(s, "end_crystal")) || !Inv.has(p, s -> Inv.is(s, "obsidian"))) return false;
        int bow = Inv.bring(c.mc, s -> Inv.is(s, "bow"), s -> 0);
        if (bow < 0) return false;
        // The bow fires the first arrow in the inventory, so the slow-falling one has to be first.
        int first = Inv.find(p, Inv::arrow), slow = Inv.find(p, Inv::slowFallingArrow);
        if (first < 0 || slow < 0) return false;
        if (!Inv.slowFallingArrow(p.getInventory().getStack(first))) {
            Inv.swapHotbar(c.mc, slow, first < 9 ? first : bow == Inv.SPARE ? Inv.SPARE - 1 : Inv.SPARE);
            return true;
        }
        Inv.select(p, bow);
        c.move.want(dev.nexopvp.movement.MovementController.Intent.HOLD_RANGE, d);
        Vec3d aim = c.aimPoint().add(0, 0.0028 * d * d, 0);
        Aim.toward(p, aim, 40f);
        if (p.getItemUseTime() >= 20 && Aim.error(p, aim) < 3.5) {
            Controls.use = false; // release: fires
            cd = c.cfg.slowFallCooldownSec * 20;
            pearlIn = (int) (d / 3) + 2;
        } else {
            Controls.use = true;
        }
        return true;
    }
}
