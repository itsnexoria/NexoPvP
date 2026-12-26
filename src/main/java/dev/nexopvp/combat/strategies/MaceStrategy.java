package dev.nexopvp.combat.strategies;

import dev.nexopvp.ai.decision.Situation;
import dev.nexopvp.ai.memory.OpponentProfile;
import dev.nexopvp.combat.CombatContext;
import dev.nexopvp.combat.CombatStyle;
import dev.nexopvp.movement.MovementController;
import dev.nexopvp.utils.Aim;
import dev.nexopvp.utils.Inv;
import net.minecraft.client.MinecraftClient;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Hand;

import java.util.function.Predicate;

/**
 * Mace: damage scales with fall distance, so the AI builds height first.
 *
 * Phases (with wind charges): 0 grounded -> jump (phase 1) -> a few ticks into the jump look straight
 * down and pop a wind charge for extra height (phase 2, airborne) -> steer at the target in the air and
 * smash when falling with fallDistance >= 1.5 and in reach -> landing returns to phase 0.
 * Without wind charges it still hops and swings opportunistically while falling.
 */
public final class MaceStrategy extends MeleeStrategy {
    private final dev.nexopvp.movement.LungeChain lunge = new dev.nexopvp.movement.LungeChain();
    private final dev.nexopvp.movement.PearlBoost boost = new dev.nexopvp.movement.PearlBoost();
    private int phase, timer, lastWind = -100, landedTicks, lastPearl = -200, comboUntil;
    private net.minecraft.util.math.Vec3d lastPos;

    @Override public void reset() { super.reset(); phase = timer = landedTicks = comboUntil = 0; lastPos = null; boost.reset(); }

    @Override public CombatStyle style() { return CombatStyle.MACE; }
    @Override public boolean available(MinecraftClient mc) { return mc.player != null && Inv.has(mc.player, Inv::mace); }
    @Override public double offensiveness() { return 0.9; }
    @Override protected Predicate<ItemStack> weapon() { return Inv::mace; }
    @Override protected double threshold() { return 0.85; }

    @Override public boolean busy() { return phase != 0 || boost.active(); }

    private static boolean windCharge(ItemStack s) { return Inv.is(s, "wind_charge"); }

    @Override
    public void tick(CombatContext c) {
        var p = c.me;
        boolean grounded = p.isOnGround();
        boolean hasWind = Inv.has(p, MaceStrategy::windCharge);

        if (boost.tick(c)) return;
        if (boost.active()) { lastPos = null; if (grounded) { phase = 2; landedTicks = 0; } } // the teleport is ours: no second launch

        if (c.cfg.pearlMace && hasWind && !boost.active()) {
            var pos = p.getEntityPos();
            // A jump of several blocks in one tick is the pearl teleport landing: launch immediately.
            if (lastPos != null && pos.distanceTo(lastPos) > 6) comboUntil = c.tick + 30;
            lastPos = pos;
            if (comboUntil > c.tick && phase == 0 && c.s.dist < 14) {
                c.move.forceJump = true;
                phase = 1; timer = 1; comboUntil = 0;
            } else if (phase == 0 && grounded && c.s.dist > 12 && c.s.dist < 30 && c.tick - lastPearl > 100
                    && c.ai.survival.pearlIn(c.ai, p, c.target)) {
                lastPearl = c.tick;
                return;
            }
        }

        if (grounded) { landedTicks++; if (phase == 2 && landedTicks > 3) phase = 0; if (phase == 1 && landedTicks > 6) phase = 0; }
        else landedTicks = 0;

        if (phase == 2 && lunge.tick(c, hasWind)) return;

        // Phase 1 -> 2: mid-jump, throw a wind charge straight down.
        if (phase == 1 && !grounded && --timer <= 0) {
            int w = Inv.bring(c.mc, MaceStrategy::windCharge, s -> 0);
            if (w >= 0) {
                Inv.select(p, w);
                p.setPitch(90f);
                c.mc.interactionManager.interactItem(p, Hand.MAIN_HAND);
                lastWind = c.tick;
            }
            phase = 2;
            return; // mace re-equipped next tick
        }

        // Waiting on the ground for the next launch: trade with the sword instead of standing there.
        if (grounded && hasWind && (boost.active() || phase == 0 && c.tick - lastWind <= 40) && c.s.reach <= 3.0) {
            int sword = Inv.bring(c.mc, Inv::swordOrAxe, Inv::tier);
            if (sword >= 0) {
                Inv.select(p, sword);
                Aim.toward(p, c.aimPoint(), (float) c.cfg.aimSpeed);
                c.move.want(MovementController.Intent.CLOSE, 2.2);
                if (c.ready(0.9) && Aim.error(p, c.aimPoint()) < 16) c.attack();
                return;
            }
        }

        int slot = Inv.bring(c.mc, Inv::mace, Inv::tier);
        if (slot >= 0) Inv.select(p, slot);
        if (!grounded && c.s.dist > 2.8 && phase == 2) {
            // Steer toward where the target WILL be when we come down on it (gravity is 0.08 blocks/tick^2),
            // not where it stands now: a moving target is otherwise missed every time.
            double h = Math.max(0, p.getY() - c.target.getY());
            double ticks = Math.min(22, Math.sqrt(2 * h / 0.08) + 2);
            var lead = c.target.getEntityPos().add(c.motion.velocity().x * ticks, 0, c.motion.velocity().z * ticks).add(0, 1.0, 0);
            Aim.toward(p, lead, 90f);
        } else {
            Aim.toward(p, c.aimPoint(), (float) c.cfg.aimSpeed);
        }
        c.move.want(MovementController.Intent.CLOSE, 2.2);
        c.move.noStrafe = !grounded; // steer straight in the air

        // Phase 0 -> 1: start the launch when the target is close enough to reach after rising.
        // Launch only when the mace will be recharged by the time we land (~1.5 s in the air) and a miss will not kill us
        // (a miss after a wind-charge launch is a ~7 heart fall).
        if (phase == 0 && grounded && hasWind && c.tick - lastWind > 40 && c.s.dist < 8 && c.s.dist > 1.5 && landedTicks > 2
                && p.getAttackCooldownProgress(0.5f) > 0.3 && p.getHealth() >= 4 + 7 * Inv.fallFactor(p)) {
            c.move.forceJump = true;
            phase = 1; timer = 1; landedTicks = 0; // throw as soon as we leave the ground
        } else if (phase == 0 && grounded && !hasWind && c.ready(0.85) && c.s.reach < 4.0) {
            c.move.forceJump = true; // wind-free fallback: hop so the hit lands on the way down
        }

        boolean falling = !grounded && p.getVelocity().y < -0.05;
        double fall = p.fallDistance;
        boolean smash = falling && fall >= 1.5;
        boolean aligned = Aim.error(p, c.aimPoint()) < 18;
        if (c.s.reach <= reach() && aligned && c.ready(0.85) && (smash || grounded && !hasWind || fall >= 0.5 && falling)) c.attack();
    }

    @Override
    public double suitability(Situation s, OpponentProfile p) {
        boolean wind = MinecraftClient.getInstance().player != null && Inv.has(MinecraftClient.getInstance().player, MaceStrategy::windCharge);
        double v = (wind ? 0.65 : 0.12); // without a wind charge the mace has no way to build a fall
        if (!s.tBlocking) v += 0.1;
        if (s.tArmor > 14) v += 0.1;                       // smash damage ignores a lot of armor's impact
        if (s.tWeapon.equals("mace")) v -= 0.05;
        var me = MinecraftClient.getInstance().player;
        if (me != null && Inv.featherFalling(me) >= 3) v += 0.1;   // a missed smash costs little with feather falling
        if (s.hazard) v -= 0.2;                            // don't launch near lava/void
        if (s.myHpFrac < 0.4) v -= 0.15;
        return v;
    }
}
