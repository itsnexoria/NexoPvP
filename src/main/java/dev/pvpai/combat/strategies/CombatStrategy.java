package dev.pvpai.combat.strategies;

import dev.pvpai.ai.decision.Situation;
import dev.pvpai.ai.memory.OpponentProfile;
import dev.pvpai.combat.CombatContext;
import dev.pvpai.combat.CombatStyle;
import net.minecraft.client.MinecraftClient;

/** One combat style: knows when it is usable, how well it fits, and how to execute a tick of it. */
public interface CombatStrategy {
    CombatStyle style();

    /** Has the required items for this style. */
    boolean available(MinecraftClient mc);

    /** Heuristic 0..1 fit for the situation, using observed opponent behaviour in the profile. */
    double suitability(Situation s, OpponentProfile p);

    /** -1 (defensive) .. +1 (offensive): how the style aligns with the aggression setting. */
    double offensiveness();

    void tick(CombatContext c);
}
