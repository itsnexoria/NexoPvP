package dev.pvpai.combat.strategies;

import dev.pvpai.ai.decision.Situation;
import dev.pvpai.ai.memory.OpponentProfile;
import dev.pvpai.combat.CombatContext;
import dev.pvpai.combat.CombatStyle;
import dev.pvpai.movement.MovementController;
import dev.pvpai.utils.Inv;
import net.minecraft.client.MinecraftClient;
import net.minecraft.item.ItemStack;

import java.util.function.Predicate;

/**
 * Spear (1.21.11): longer reach than other melee weapons, so the AI fights from just outside the
 * opponent's range and pokes, backing off if they close in. Uses the spear's jab (normal attack).
 * Reach/lunge values are best-effort: verify in-game and tune REACH if your server differs.
 */
public final class SpearStrategy extends MeleeStrategy {
    private static final double REACH = 4.0;

    @Override public CombatStyle style() { return CombatStyle.SPEAR; }
    @Override public boolean available(MinecraftClient mc) { return mc.player != null && Inv.has(mc.player, Inv::spear); }
    @Override public double offensiveness() { return 0.3; }
    @Override protected Predicate<ItemStack> weapon() { return Inv::spear; }
    @Override protected double reach() { return REACH; }
    @Override protected double threshold() { return 0.95; }
    @Override protected double range(CombatContext c) { return 3.4; }

    @Override
    protected void prepare(CombatContext c) {
        // Keep the reach advantage: hold range rather than closing to melee distance.
        c.move.want(MovementController.Intent.HOLD_RANGE, 3.4);
    }

    @Override
    public double suitability(Situation s, OpponentProfile p) {
        double v = 0.45;
        if (s.tWeapon.equals("sword") || s.tWeapon.equals("axe")) v += 0.15; // out-reach shorter weapons
        if (p != null && p.strafeRate > 0.5) v += 0.05;
        if (s.dist > 3.2) v += 0.05;
        return v;
    }
}
