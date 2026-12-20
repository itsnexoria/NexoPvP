package dev.nexopvp.combat.strategies;

import dev.nexopvp.ai.decision.Situation;
import dev.nexopvp.ai.memory.OpponentProfile;
import dev.nexopvp.combat.CombatContext;
import dev.nexopvp.combat.CombatStyle;
import dev.nexopvp.movement.MovementController;
import dev.nexopvp.utils.Controls;
import dev.nexopvp.utils.Inv;
import net.minecraft.client.MinecraftClient;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;

import java.util.function.Predicate;

/**
 * Defensive shield play. Guard goes up when the opponent's swing is imminent (MotionTracker learned
 * their swing interval) or they are closing in; we counter-attack the moment our cooldown is ready.
 * Requires a shield in the off-hand (Survival's shield management puts one there when no totem is needed).
 */
public final class ShieldStrategy extends MeleeStrategy {
    @Override public CombatStyle style() { return CombatStyle.SHIELD; }
    @Override public boolean available(MinecraftClient mc) {
        return mc.player != null && mc.player.getOffHandStack().isOf(Items.SHIELD) && Inv.has(mc.player, Inv::swordOrAxe);
    }
    @Override public double offensiveness() { return -0.8; }
    @Override protected Predicate<ItemStack> weapon() { return Inv::swordOrAxe; }
    @Override protected double range(CombatContext c) { return 2.8; }

    @Override
    protected void prepare(CombatContext c) {
        c.move.want(MovementController.Intent.HOLD_RANGE, 2.8);
        boolean threatened = c.s.dist < 4.8 && (c.motion.swingImminent(3) || (c.cfg.sequencePrediction && c.s.pSwing > 0.45) || c.target.handSwinging || c.s.closing > 0.12 || !c.ready(0.6));
        if (c.me.getOffHandStack().isOf(Items.SHIELD) && threatened && !c.me.getItemCooldownManager().isCoolingDown(c.me.getOffHandStack())) {
            Controls.use = true; // hold guard; sprint is dropped by the game while blocking
        }
    }

    /** Vanilla blocks attacking while the guard is up: drop the guard for the swing, re-raise next tick. */
    @Override
    protected boolean canHit(CombatContext c) {
        Controls.use = false;
        return true;
    }

    @Override
    public double suitability(Situation s, OpponentProfile p) {
        double v = 0.30 + (1 - s.myHpFrac) * 0.25;
        if (s.healItems == 0) v += 0.15;
        if (s.tWeapon.equals("axe")) v -= 0.25;            // axes disable shields
        if (p != null && p.cps > 8) v += 0.1;
        if (s.tWeapon.equals("mace") || s.tWeapon.equals("crystal")) v -= 0.1;
        return v;
    }
}
