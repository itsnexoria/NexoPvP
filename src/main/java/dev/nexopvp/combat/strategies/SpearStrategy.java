package dev.nexopvp.combat.strategies;

import dev.nexopvp.ai.decision.Situation;
import dev.nexopvp.ai.memory.OpponentProfile;
import dev.nexopvp.combat.CombatContext;
import dev.nexopvp.combat.CombatStyle;
import dev.nexopvp.movement.MovementController;
import dev.nexopvp.utils.Aim;
import dev.nexopvp.utils.Controls;
import dev.nexopvp.utils.Inv;
import net.minecraft.client.MinecraftClient;
import net.minecraft.item.ItemStack;

import java.util.function.Predicate;

/**
 * Spear (1.21.11), two attacks:
 *  - JAB (left click): long reach (~4.5 blocks), used to poke from outside sword range.
 *  - CHARGE (hold use while moving): damage scales with relative speed, so the AI takes a run-up of 6-14 blocks,
 *    holds use while sprinting straight through the target, then backs off to open a gap again (hit and run).
 *
 * State machine:  JAB_MODE --(gap 6..14, aligned, ready)--> CHARGING --(contact / overshoot / timeout)--> RECOVER --> JAB_MODE
 *
 * The reach and charge timings below are best-effort values from public documentation, not confirmed
 * against the game files: tune the constants if your server differs.
 */
public final class SpearStrategy extends MeleeStrategy {
    private static final double JAB_REACH = 4.5;
    private static final double JAB_HOLD = 3.9;      // sit just outside sword reach
    private static final double CHARGE_MIN = 6.0, CHARGE_MAX = 14.0;
    private static final int CHARGE_MAX_TICKS = 40, RECOVER_TICKS = 25;

    private boolean charging, launched;
    private int chargeTicks, cooldown, recover;
    private final dev.nexopvp.movement.PearlBoost boost = new dev.nexopvp.movement.PearlBoost();

    @Override public void reset() { super.reset(); charging = launched = false; chargeTicks = recover = 0; boost.reset(); }

    @Override public boolean busy() { return charging || launched || boost.active(); }
    @Override public CombatStyle style() { return CombatStyle.SPEAR; }
    @Override public boolean available(MinecraftClient mc) { return mc.player != null && Inv.has(mc.player, Inv::spear); }
    @Override public double offensiveness() { return 0.35; }
    @Override protected Predicate<ItemStack> weapon() { return Inv::spear; }
    @Override protected double reach() { return JAB_REACH; }

    @Override
    public void tick(CombatContext c) {
        var p = c.me;
        if (c.tick % 20 == 0 || !Inv.spear(p.getMainHandStack())) {
            int slot = Inv.bring(c.mc, Inv::spear, Inv::tier);
            if (slot >= 0) Inv.select(p, slot);
        }
        if (!charging && c.cfg.spearCharge && boost.tick(c)) return;
        if (boost.active() && p.isOnGround()) return; // pearl still in flight: no charge or second launch
        Aim.toward(p, c.aimPoint(), (float) c.cfg.aimSpeed);
        if (cooldown > 0) cooldown--;
        double d = c.s.reach;
        boolean aligned = Aim.error(p, c.aimPoint()) < 10;

        if (launched && p.isOnGround() && !charging) launched = false;
        // Wind charge at our feet: charging on the way down adds fall speed to the hit.
        if (!charging && c.cfg.spearCharge && cooldown == 0 && p.isOnGround() && d >= 4 && d < 10 && c.s.myHpFrac > 0.5) {
            int w = Inv.bring(c.mc, s -> Inv.is(s, "wind_charge"), s -> 0);
            if (w >= 0) {
                Inv.select(p, w);
                p.setPitch(90f);
                Controls.jump = true;
                c.mc.interactionManager.interactItem(p, net.minecraft.util.Hand.MAIN_HAND);
                launched = true; cooldown = 8;
                return;
            }
        }

        if (charging) {
            chargeTicks++;
            Controls.use = true;                                        // hold the charge
            c.move.want(MovementController.Intent.CLOSE, 0.5);          // keep running through them
            boolean contact = d < 1.3;
            boolean overshot = chargeTicks > 6 && c.s.closing < -0.05;  // they are now moving away from us
            boolean lost = chargeTicks > 8 && !aligned;
            if (contact || overshot || lost || chargeTicks > CHARGE_MAX_TICKS || p.isTouchingWater() || c.s.myHpFrac < 0.25) {
                charging = false; chargeTicks = 0; cooldown = c.cfg.spearCooldown; recover = RECOVER_TICKS;
                Controls.use = false;
            }
            return;
        }

        // Start a charge: enough run-up, facing them, on the ground, healthy, able to sprint.
        boolean falling = (launched || boost.active()) && !p.isOnGround() && p.getVelocity().y < 0;
        boolean canCharge = c.cfg.spearCharge && cooldown == 0 && (falling || recover == 0 && p.isOnGround()) && aligned
                && d >= (falling ? 2 : CHARGE_MIN) && d <= (falling ? 30 : CHARGE_MAX) && !c.s.hazard && !p.isTouchingWater()
                && c.s.myHpFrac > 0.35 && p.getHungerManager().getFoodLevel() > 6;
        if (canCharge) {
            charging = true; chargeTicks = 0; launched = false;
            c.ai.tracker.noteAttack();
            Controls.use = true;
            c.move.want(MovementController.Intent.CLOSE, 0.5);
            return;
        }

        if (recover > 0) {
            recover--;
            c.move.want(MovementController.Intent.HOLD_RANGE, 7.0);    // turn and open a gap for the next run
        } else if (c.cfg.spearCharge && cooldown == 0 && d > 4.6 && d < CHARGE_MIN) {
            c.move.want(MovementController.Intent.HOLD_RANGE, 7.5);    // too close for a run-up: back off
        } else {
            c.move.want(MovementController.Intent.HOLD_RANGE, JAB_HOLD);
        }

        // Jab whenever they are in reach and the cooldown is charged.
        if (c.ready(0.95) && d <= JAB_REACH && Aim.error(p, c.aimPoint()) < 14) c.attack();
    }

    @Override
    public double suitability(Situation s, OpponentProfile p) {
        double v = 0.45;
        if (s.tWeapon.equals("sword") || s.tWeapon.equals("axe")) v += 0.15; // out-reach shorter weapons
        if (s.dist > 6) v += 0.08;                                          // room for a charge
        if (p != null && p.strafeRate > 0.5) v += 0.05;
        if (s.cornered) v -= 0.15;                                          // no room to run
        return v;
    }
}
