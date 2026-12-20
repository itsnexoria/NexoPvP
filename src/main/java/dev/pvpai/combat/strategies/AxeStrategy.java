package dev.pvpai.combat.strategies;

import dev.pvpai.ai.decision.Situation;
import dev.pvpai.ai.memory.OpponentProfile;
import dev.pvpai.combat.CombatStyle;
import dev.pvpai.utils.Inv;
import net.minecraft.client.MinecraftClient;
import net.minecraft.item.ItemStack;

import java.util.function.Predicate;

/** Axe: slower, heavier hits, and disables shields. Waits for a full cooldown before swinging. */
public final class AxeStrategy extends MeleeStrategy {
    @Override public CombatStyle style() { return CombatStyle.AXE; }
    @Override public boolean available(MinecraftClient mc) { return mc.player != null && Inv.has(mc.player, Inv::axe); }
    @Override public double offensiveness() { return 0.5; }
    @Override protected Predicate<ItemStack> weapon() { return Inv::axe; }
    @Override protected double threshold() { return 1.0; }

    @Override
    public double suitability(Situation s, OpponentProfile p) {
        double v = 0.40;
        if (s.tBlocking || s.tHasShield) v += 0.35;
        if (p != null) v += p.blockRate * 0.3;
        if (s.tHpFrac < 0.4) v += 0.1;                // a heavy hit can finish
        return v;
    }
}
