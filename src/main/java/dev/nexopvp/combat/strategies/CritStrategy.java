package dev.nexopvp.combat.strategies;

import dev.nexopvp.ai.decision.Situation;
import dev.nexopvp.ai.memory.OpponentProfile;
import dev.nexopvp.combat.CombatContext;
import dev.nexopvp.combat.CombatStyle;
import dev.nexopvp.utils.Inv;
import net.minecraft.client.MinecraftClient;
import net.minecraft.item.ItemStack;

import java.util.function.Predicate;

/**
 * Critical-hit combat. Vanilla crit requires: falling (fallDistance > 0), not on ground, not sprinting,
 * not in water/climbing. So: jump when the cooldown is nearly charged and the target is in range,
 * drop sprint, and swing on the way down. If no crit window opens for 14 ticks the hit is taken anyway.
 */
public final class CritStrategy extends MeleeStrategy {
    private int waiting;

    @Override public void reset() { super.reset(); waiting = 0; }

    @Override public CombatStyle style() { return CombatStyle.CRIT; }
    @Override public boolean available(MinecraftClient mc) { return mc.player != null && Inv.has(mc.player, Inv::swordOrAxe); }
    @Override public double offensiveness() { return 0.4; }
    @Override protected Predicate<ItemStack> weapon() { return Inv::swordOrAxe; }
    @Override protected double threshold() { return dev.nexopvp.config.ConfigManager.get().halfSwing ? 0.86 : 0.9; }
    @Override protected double reach() { return 3.0; }

    @Override
    protected void prepare(CombatContext c) {
        var p = c.me;
        if (p.isOnGround() && c.ready(0.78) && c.s.reach < 3.8 && !p.isTouchingWater()) c.move.forceJump = true;
        if (c.s.reach < 4.5) c.move.noSprint = true;
    }

    @Override
    protected boolean canHit(CombatContext c) {
        var p = c.me;
        boolean crit = !p.isOnGround() && p.fallDistance > 0 && p.getVelocity().y < 0 && !p.isSprinting()
                && !p.isTouchingWater() && !p.isClimbing();
        if (crit) { waiting = 0; return true; }
        if (++waiting > 14) { waiting = 0; return true; } // no window (low ceiling, water): don't stall forever
        return false;
    }

    @Override
    public double suitability(Situation s, OpponentProfile p) {
        double v = 0.50;
        if (p != null && p.strafeRate > 0.6) v -= 0.1;     // erratic targets make timed jumps miss
        if (p != null && p.cps > 9) v -= 0.05;
        if (s.tInWater || s.hazard) v -= 0.3;
        if (s.tBlocking) v -= 0.05;
        if (s.tShieldDown) v += 0.15;
        return v;
    }
}
