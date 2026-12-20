package dev.pvpai.combat.strategies;

import dev.pvpai.combat.CombatContext;
import dev.pvpai.utils.Aim;
import dev.pvpai.utils.Inv;
import net.minecraft.item.ItemStack;

import java.util.function.Predicate;

/** Shared melee loop: equip the best weapon, aim with prediction, position, and attack when ready. */
public abstract class MeleeStrategy implements CombatStrategy {
    protected abstract Predicate<ItemStack> weapon();
    protected double threshold() { return 0.92; }
    protected double reach() { return 3.0; }
    protected double range(CombatContext c) { return Math.min(c.cfg.preferredRange, reach() - 0.2); }
    protected boolean canHit(CombatContext c) { return true; }
    protected void prepare(CombatContext c) {}

    @Override
    public void tick(CombatContext c) {
        // Scanning 36 slots through the item registry every tick is wasteful: only re-equip when the
        // held item stopped matching, or every second to pick up a better weapon.
        if (c.tick % 20 == 0 || !weapon().test(c.me.getMainHandStack())) {
            int slot = Inv.bring(c.mc, weapon(), Inv::tier);
            if (slot >= 0) Inv.select(c.me, slot);
        }
        Aim.toward(c.me, c.aimPoint(), 45f);
        c.move.want(c.defaultIntent(), range(c));
        prepare(c);
        if (c.ready(threshold()) && c.s.reach <= reach() && Aim.error(c.me, c.aimPoint()) < 16 && canHit(c)) c.attack();
    }
}
