package dev.nexopvp.combat.strategies;

import dev.nexopvp.ai.decision.Situation;
import dev.nexopvp.ai.memory.OpponentProfile;
import dev.nexopvp.combat.CombatContext;
import dev.nexopvp.combat.CombatStyle;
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
    /** Mid-manoeuvre (launch, charge): don't switch style or let a gadget take the hand. */
    default boolean busy() { return false; }

    void tick(CombatContext c);

    /** Forget multi-tick state (charge, combo, timers) when the style is switched in or the fight ends. */
    default void reset() {}
}
