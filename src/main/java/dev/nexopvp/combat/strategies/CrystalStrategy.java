package dev.nexopvp.combat.strategies;

import dev.nexopvp.ai.decision.Situation;
import dev.nexopvp.ai.memory.OpponentProfile;
import dev.nexopvp.combat.CombatContext;
import dev.nexopvp.combat.CombatStyle;
import dev.nexopvp.movement.MovementController;
import dev.nexopvp.utils.Aim;
import dev.nexopvp.utils.Calc;
import dev.nexopvp.utils.Inv;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.Comparator;
import java.util.List;

/**
 * Crystal PvP loop, rate-limited to one action per 2 ticks:
 *   1. Break a crystal near the target if it is worth it and survivable.
 *   2. Otherwise place a crystal on obsidian/bedrock beside the target.
 *   3. Otherwise place obsidian next to the target to create a base.
 *   4. Otherwise (nothing to do for 20 ticks) hand over to melee.
 * Every explosion is pre-checked with Calc.crystalDamage (conservative worst case), and the AI
 * refuses trades that could kill it unless a totem is in the off-hand.
 */
public final class CrystalStrategy implements CombatStrategy {
    private static final double REACH = 4.3;
    private int lastAct = -10, idle;

    @Override public CombatStyle style() { return CombatStyle.CRYSTAL; }
    @Override public double offensiveness() { return 0.7; }

    @Override
    public boolean available(MinecraftClient mc) {
        ClientPlayerEntity p = mc.player;
        return p != null && Inv.has(p, s -> Inv.is(s, "end_crystal")) && Inv.has(p, s -> Inv.is(s, "obsidian"));
    }

    @Override
    public double suitability(Situation s, OpponentProfile p) {
        if (!s.tOnGround || s.tInWater) return 0.05;
        double v = 0.30;
        v += s.myHpFrac > 0.6 ? 0.2 : -0.25;
        if (!s.tHasTotem) v += 0.1;
        if (s.tBlocking) v += 0.1;                           // explosions ignore shields
        if (s.dist >= 3) v += 0.05;
        if (p != null) v += p.crystalRate * 0.1;
        return v;
    }

    @Override
    public void tick(CombatContext c) {
        ClientPlayerEntity p = c.me;
        PlayerEntity t = c.target;
        ClientWorld w = c.mc.world;
        c.move.want(MovementController.Intent.HOLD_RANGE, 4.2);
        if (c.tick - lastAct < 2) return;

        double budget = c.s.myHp - 5.0 + (p.getOffHandStack().isOf(net.minecraft.item.Items.TOTEM_OF_UNDYING) ? 12 : 0);

        // 1. Break
        List<EndCrystalEntity> crystals = w.getEntitiesByClass(EndCrystalEntity.class, t.getBoundingBox().expand(6), e -> true);
        EndCrystalEntity best = crystals.stream()
                .filter(e -> Aim.reach(p, e) <= 4.4)
                .filter(e -> Calc.crystalDamage(e.getEntityPos(), p) < budget)
                .min(Comparator.comparingDouble(e -> e.distanceTo(t))).orElse(null);
        if (best != null) {
            int sw = Inv.bring(c.mc, Inv::swordOrAxe, Inv::tier);
            if (sw >= 0) Inv.select(p, sw);
            Vec3d at = best.getBoundingBox().getCenter();
            Aim.toward(p, at, 90f);
            if (Aim.error(p, at) < 10) {
                c.mc.interactionManager.attackEntity(p, best);
                p.swingHand(Hand.MAIN_HAND);
                lastAct = c.tick; idle = 0; c.ai.tracker.noteAttack();
            }
            return;
        }

        // 2. Place crystal
        BlockPos base = findBase(c, w, budget);
        if (base != null) {
            int cs = Inv.bring(c.mc, s -> Inv.is(s, "end_crystal"), s -> 0);
            if (cs >= 0) {
                Inv.select(p, cs);
                Vec3d top = new Vec3d(base.getX() + 0.5, base.getY() + 1.0, base.getZ() + 0.5);
                Aim.toward(p, top, 90f);
                if (Aim.error(p, top) < 12) {
                    c.mc.interactionManager.interactBlock(p, Hand.MAIN_HAND, new BlockHitResult(top, Direction.UP, base, false));
                    p.swingHand(Hand.MAIN_HAND);
                    lastAct = c.tick; idle = 0;
                }
                return;
            }
        }

        // 3. Place obsidian
        BlockPos floor = findObsidianSpot(c, w);
        if (floor != null) {
            int ob = Inv.bring(c.mc, s -> Inv.is(s, "obsidian"), s -> 0);
            if (ob >= 0) {
                Inv.select(p, ob);
                Vec3d face = new Vec3d(floor.getX() + 0.5, floor.getY() + 1.0, floor.getZ() + 0.5);
                Aim.toward(p, face, 90f);
                if (Aim.error(p, face) < 12) {
                    c.mc.interactionManager.interactBlock(p, Hand.MAIN_HAND, new BlockHitResult(face, Direction.UP, floor, false));
                    p.swingHand(Hand.MAIN_HAND);
                    lastAct = c.tick; idle = 0;
                }
                return;
            }
        }

        // 4. Nothing to do: hit them with a weapon, and after a while let the engine re-pick a style.
        idle++;
        int sw = Inv.bring(c.mc, Inv::swordOrAxe, Inv::tier);
        if (sw >= 0) Inv.select(p, sw);
        Aim.toward(p, c.aimPoint(), 45f);
        if (c.ready(0.9) && c.s.reach <= 3.0) c.attack();
        if (idle > 20) c.ai.requestRestyle();
    }

    /** Best obsidian/bedrock block near the target that has room for a crystal and a survivable blast. */
    private BlockPos findBase(CombatContext c, ClientWorld w, double budget) {
        PlayerEntity t = c.target;
        ClientPlayerEntity p = c.me;
        BlockPos tb = t.getBlockPos();
        BlockPos bestPos = null;
        // Evaluate the blast where the target will be in ~3 ticks, and prize a lethal one.
        Vec3d tPos = t.getEntityPos().add(c.motion.predictedVelocity(p, t).multiply(3));
        double bestScore = 2.0; // minimum worthwhile net damage
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) for (int dy = -1; dy <= 0; dy++) {
            BlockPos b = tb.add(dx, dy, dz);
            var st = w.getBlockState(b);
            if (!st.isOf(Blocks.OBSIDIAN) && !st.isOf(Blocks.BEDROCK)) continue;
            if (!w.getBlockState(b.up()).isAir() || !w.getBlockState(b.up(2)).isAir()) continue;
            Vec3d center = new Vec3d(b.getX() + 0.5, b.getY() + 1.0, b.getZ() + 0.5);
            if (p.getEyePos().distanceTo(center) > REACH) continue;
            if (!w.getEntitiesByClass(EndCrystalEntity.class, new net.minecraft.util.math.Box(b.up()), e -> true).isEmpty()) continue;
            double self = Calc.crystalDamage(center, p);
            if (self >= budget) continue;
            double dmgT = Calc.crystalDamageAt(center, tPos, t);
            double score = dmgT - 0.7 * self + (dmgT >= t.getHealth() + t.getAbsorptionAmount() ? 12 : 0);
            if (score > bestScore) { bestScore = score; bestPos = b; }
        }
        return bestPos;
    }

    /** A floor block beside the target on whose top face we can place obsidian (becomes a crystal base next). */
    private BlockPos findObsidianSpot(CombatContext c, ClientWorld w) {
        PlayerEntity t = c.target;
        ClientPlayerEntity p = c.me;
        BlockPos tb = t.getBlockPos();
        BlockPos best = null;
        double bd = 1e9;
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            if (dx == 0 && dz == 0) continue;
            BlockPos floor = tb.add(dx, -1, dz);
            if (w.getBlockState(floor).getCollisionShape(w, floor).isEmpty()) continue;
            BlockPos at = floor.up();
            if (!w.getBlockState(at).isAir() || !w.getBlockState(at.up()).isAir() || !w.getBlockState(at.up(2)).isAir()) continue;
            Vec3d face = new Vec3d(floor.getX() + 0.5, floor.getY() + 1.0, floor.getZ() + 0.5);
            double d = p.getEyePos().distanceTo(face);
            if (d > REACH || d < 1.5) continue;
            if (d < bd) { bd = d; best = floor; }
        }
        return best;
    }
}
