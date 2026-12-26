package dev.nexopvp.combat.strategies;

import dev.nexopvp.combat.CombatContext;
import dev.nexopvp.utils.Aim;
import dev.nexopvp.utils.Inv;
import net.minecraft.item.ItemStack;

import java.util.function.Predicate;

/** Shared melee loop: equip the best weapon, aim with prediction, position, and attack when ready. */
public abstract class MeleeStrategy implements CombatStrategy {
    protected abstract Predicate<ItemStack> weapon();
    protected double threshold() { return dev.nexopvp.config.ConfigManager.get().halfSwing ? 0.86 : 0.92; }
    protected double reach() { return 3.0; }
    protected double range(CombatContext c) { return Math.min(c.cfg.preferredRange, reach() - 0.2); }
    protected boolean canHit(CombatContext c) { return true; }
    protected void prepare(CombatContext c) {}

    private int blockedWait, readyWait;

    @Override public void reset() { blockedWait = readyWait = 0; }

    /**
     * Attribute swap: pick the best item for THIS hit (axe into a raised shield, mace on a fall), attack in the same
     * tick, and let the next tick's re-equip put the main weapon back. The game only resets the attack cooldown when
     * the held item differs at its own tick, so swapping and hitting inside one tick keeps the charge.
     */
    protected boolean burstSwap(CombatContext c) {
        var p = c.me;
        var held = p.getMainHandStack();
        if (c.s.reach > 3.0 || Aim.error(p, c.aimPoint()) >= 16) return false;
        Predicate<ItemStack> want = null;
        boolean covered = c.s.tBlocking && c.s.tHasShield && !c.s.tShieldDown && Aim.inFront(c.target, p.getEntityPos());
        if (covered && !Inv.axe(held)) want = Inv::axe;
        else if (!Inv.mace(held) && !p.isOnGround() && p.getVelocity().y < -0.1 && p.fallDistance >= 2.5) want = Inv::mace;
        // Breach swap: keep the sword's charge, land the hit with a Breach mace to cut through armor.
        if (want == null && Inv.sword(held) && c.s.tArmor > 14 && c.ready(0.95)) {
            Predicate<ItemStack> breach = s -> Inv.mace(s) && Inv.enchantLevel(s, "breach") > 0;
            if (Inv.has(p, breach)) {
                int slot = Inv.bring(c.mc, breach, Inv::tier);
                if (slot >= 0) { Inv.select(p, slot); c.attack(); return true; }
            }
        }
        if (want == null || !Inv.has(p, want)) return false;
        int orig = p.getInventory().getSelectedSlot();
        int slot = Inv.bring(c.mc, want, Inv::tier);
        if (slot < 0) return false;
        Inv.select(p, slot);
        if (c.ready(0.9)) { // cooldown is read with the NEW item's attack speed
            c.attack();
            // Stun slam: the axe drops the shield, the mace follows in the same tick (fall damage ignores cooldown).
            if (covered && !p.isOnGround() && p.getVelocity().y < -0.1 && p.fallDistance >= 2.5 && Inv.has(p, Inv::mace)) {
                int mace = Inv.bring(c.mc, Inv::mace, Inv::tier);
                if (mace >= 0) { Inv.select(p, mace); c.attack(); }
            }
            return true;
        }
        Inv.select(p, orig);
        return false;
    }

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
        // Spacing: while our cooldown is still charging and they are about to swing, stay just outside their reach
        // so their hit whiffs, then close in again when we are ready.
        if (c.cfg.spacing && c.s.dist < 3.6 && !c.ready(0.75) && !c.move.cornered
                && (c.motion.swingImminent(4) || (c.cfg.sequencePrediction && c.s.pSwing > 0.55))) {
            c.move.want(dev.nexopvp.movement.MovementController.Intent.HOLD_RANGE, 3.9);
        }
        prepare(c);
        if (c.cfg.attributeSwap && burstSwap(c)) return;
        boolean ready = c.ready(threshold());
        double prog = c.me.getAttackCooldownProgress(0.5f);
        boolean crit = c.cfg.critTiming && c.s.reach <= reach() + 0.6 && !c.me.isTouchingWater();
        // Crit timing: jump as the cooldown nears full so the swing lands on the way down (+50% damage).
        if (crit && c.me.isOnGround() && prog > 0.5 && !ready) c.move.forceJump = true;
        // A sprinting hit cannot crit: let go of sprint on the way down.
        if (crit && !c.me.isOnGround() && c.me.getVelocity().y < 0 && c.s.reach <= reach()) c.move.noSprint = true;
        if (ready) readyWait++; else readyWait = 0;
        boolean falling = !c.me.isOnGround() && c.me.getVelocity().y < -0.03;
        boolean critOk = !crit || falling || readyWait > 10; // never wait more than half a second for a crit
        if (ready && critOk && c.s.reach <= reach() && Aim.error(c.me, c.aimPoint()) < 16 && canHit(c) && !shouldWaitForOpening(c)) { c.attack(); readyWait = 0; }
    }
}
