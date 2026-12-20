package dev.nexopvp.combat.strategies;

import dev.nexopvp.ai.decision.Situation;
import dev.nexopvp.ai.memory.OpponentProfile;
import dev.nexopvp.combat.CombatStyle;
import dev.nexopvp.utils.Inv;
import net.minecraft.client.MinecraftClient;
import net.minecraft.item.ItemStack;

import java.util.function.Predicate;

/** Baseline sprint-hit sword combat with W-tap. Always "available": falls back to any weapon/held item. */
public final class SwordStrategy extends MeleeStrategy {
    @Override public CombatStyle style() { return CombatStyle.SWORD; }
    @Override public boolean available(MinecraftClient mc) { return true; }
    @Override public double offensiveness() { return 0.1; }

    @Override
    protected Predicate<ItemStack> weapon() {
        // Prefer a real sword; otherwise any melee weapon; otherwise whatever is held (match nothing -> keep slot).
        var p = MinecraftClient.getInstance().player;
        if (p != null && Inv.has(p, Inv::sword)) return Inv::sword;
        if (p != null && Inv.has(p, Inv::meleeWeapon)) return Inv::meleeWeapon;
        return s -> false;
    }

    @Override
    public double suitability(Situation s, OpponentProfile p) {
        double v = 0.55;
        if (!s.tBlocking) v += 0.1;
        if (s.tShieldDown) v += 0.2;                           // shield knocked out: just trade damage
        if (p != null && p.strafeRate > 0.6) v += 0.05;       // sword's fast cooldown copes with erratic movement
        if (p != null && p.cps > 9) v += 0.05;                 // fast clickers: trade quickly
        return v;
    }
}
