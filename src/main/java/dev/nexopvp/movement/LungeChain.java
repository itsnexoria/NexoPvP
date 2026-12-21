package dev.nexopvp.movement;

import dev.nexopvp.combat.CombatContext;
import dev.nexopvp.utils.Aim;
import dev.nexopvp.utils.Controls;
import dev.nexopvp.utils.Inv;
import net.minecraft.item.ItemStack;

import java.util.function.Predicate;

/**
 * Air mobility with a Lunge spear. After a wind-charge launch the AI jabs with the spear (Lunge boosts it forward
 * in the facing direction, much farther in the air), then swaps back to the wind charges, then repeats, closing a
 * gap quickly before the mace smash. Lunge is horizontal-only at its best, so it faces level while jabbing.
 *
 * Facts used (Minecraft Wiki): Lunge triggers on a jab (left click), not a charge; boost is 0.458 blocks/tick per
 * level; it costs 1 hunger per level (needs food >= 7); it does not work in water or while gliding.
 */
public final class LungeChain {
    private int stage, wait, last = -100, count;

    private static final Predicate<ItemStack> LUNGE_SPEAR = s -> Inv.spear(s) && Inv.enchantLevel(s, "lunge") > 0;

    /** @return true if it acted this tick (the rest of the mace logic should skip). */
    public boolean tick(CombatContext c, boolean hasWind) {
        var p = c.me;
        if (!c.cfg.lungeChain || p.isOnGround() || p.isTouchingWater() || p.isGliding()) { stage = 0; count = 0; return false; }
        if (!Inv.has(p, LUNGE_SPEAR)) return false;

        if (stage == 1) {                       // swap back to the wind charges
            if (hasWind) {
                int w = Inv.bring(c.mc, s -> Inv.is(s, "wind_charge"), s -> 0);
                if (w >= 0) Inv.select(p, w);
            }
            if (--wait <= 0) stage = 0;
            return true;
        }
        double d = c.s.dist;
        int food = p.getHungerManager().getFoodLevel();
        if (count >= 3 || d < 4.5 || d > 30 || c.tick - last < 8 || food < 10) return false;

        int slot = Inv.bring(c.mc, LUNGE_SPEAR, Inv::tier);
        if (slot < 0) return false;
        Inv.select(p, slot);
        float yaw = Aim.yawTo(p.getEntityPos(), c.target.getEntityPos());
        Aim.stepTo(p, yaw, 0f, 180f);           // level look = longest lunge
        Controls.attackOnce = true;             // the jab is processed at the start of the next tick
        last = c.tick; count++; stage = 1; wait = 3;
        return true;
    }
}
