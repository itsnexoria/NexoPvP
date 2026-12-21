package dev.nexopvp.combat.strategies;

import dev.nexopvp.ai.decision.Situation;
import dev.nexopvp.ai.memory.OpponentProfile;
import dev.nexopvp.combat.CombatStyle;
import dev.nexopvp.utils.Inv;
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
        if (s.tBlocking || s.tHasShield) v += dev.nexopvp.config.ConfigManager.get().attributeSwap ? 0.12 : 0.35;
        if (s.tShieldDown) v -= 0.7;                          // already disabled: the axe lost its edge
        v += s.pBlock * 0.2;                                   // they are about to raise their guard
        if (p != null) v += p.blockRate * 0.3;
        if (s.tHpFrac < 0.4) v += 0.1;                // a heavy hit can finish
        return v;
    }
}
