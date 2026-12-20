package dev.nexopvp.combat.strategies;

import dev.nexopvp.combat.CombatContext;
import dev.nexopvp.utils.Aim;
import dev.nexopvp.utils.Inv;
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

    private int blockedWait;

    /**
     * A raised shield blocks everything except an axe hit (which disables it). Swinging a sword into one only
     * wastes the cooldown, so wait for the guard to drop, up to 2 seconds so a turtling opponent cannot stall us
     * forever. Does not apply when we are behind them (shields only cover the front) or their shield is disabled.
     */
    protected boolean shouldWaitForOpening(CombatContext c) {
        boolean covered = c.s.tBlocking && c.s.tHasShield && !c.s.tShieldDown && dev.nexopvp.utils.Aim.inFront(c.target, c.me.getEntityPos());
        if (!covered || dev.nexopvp.utils.Inv.axe(c.me.getMainHandStack())) { blockedWait = 0; return false; }
        return ++blockedWait < 40;
    }

    @Override
    public void tick(CombatContext c) {
        // Scanning 36 slots through the item registry every tick is wasteful: only re-equip when the
        // held item stopped matching, or every second to pick up a better weapon.
        if (c.tick % 20 == 0 || !weapon().test(c.me.getMainHandStack())) {
            int slot = Inv.bring(c.mc, weapon(), Inv::tier);
            if (slot >= 0) Inv.select(c.me, slot);
        }
        Aim.toward(c.me, c.aimPoint(), (float) c.cfg.aimSpeed);
        c.move.want(c.defaultIntent(), range(c));
        prepare(c);
        if (c.ready(threshold()) && c.s.reach <= reach() && Aim.error(c.me, c.aimPoint()) < 16 && canHit(c) && !shouldWaitForOpening(c)) c.attack();
    }
}
