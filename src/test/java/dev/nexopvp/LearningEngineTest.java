package dev.nexopvp;

import dev.nexopvp.ai.learning.LearningEngine;
import dev.nexopvp.ai.memory.Encounter;
import dev.nexopvp.ai.memory.MemoryStore;
import dev.nexopvp.ai.memory.OpponentProfile;
import dev.nexopvp.combat.CombatStyle;
import dev.nexopvp.config.ConfigManager;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LearningEngineTest {
    static Encounter fight(String style, boolean win) {
        Encounter e = new Encounter();
        e.opponent = "Tester";
        e.ticks = 400;
        e.outcome = win ? Encounter.Outcome.WIN : Encounter.Outcome.LOSS;
        e.dealt = win ? 20 : 6;
        e.taken = win ? 5 : 20;
        e.minHpFrac = win ? 0.7 : 0.0;
        e.attacks = 20;
        e.styleTicks.put(style, 400);
        return e;
    }

    @Test void rewardsAreOrdered() {
        double win = LearningEngine.reward(20, 5, Encounter.Outcome.WIN);
        double draw = LearningEngine.reward(10, 10, Encounter.Outcome.DRAW);
        double loss = LearningEngine.reward(6, 20, Encounter.Outcome.LOSS);
        assertTrue(win > draw && draw > loss);
    }

    @Test void adaptsStyleChoiceToWhatWorkedAgainstThisPlayer() {
        MemoryStore.clearAll();
        ConfigManager.get().useSimPriors = false;
        LearningEngine le = new LearningEngine();
        OpponentProfile p = MemoryStore.profile("Tester");
        for (int i = 0; i < 6; i++) le.finish(fight("SWORD", false), p);   // sword keeps losing
        for (int i = 0; i < 6; i++) le.finish(fight("AXE", true), p);      // axe keeps winning
        double axe = le.styleBias(p, CombatStyle.AXE), sword = le.styleBias(p, CombatStyle.SWORD);
        assertTrue(axe > sword + 0.8, "axe " + axe + " sword " + sword);
    }

    @Test void biasIsPerOpponent() {
        MemoryStore.clearAll();
        ConfigManager.get().useSimPriors = false;
        LearningEngine le = new LearningEngine();
        OpponentProfile a = MemoryStore.profile("A"), b = MemoryStore.profile("B"), c = MemoryStore.profile("C");
        for (int i = 0; i < 8; i++) le.finish(fight("AXE", true), a);   // axe works against A
        for (int i = 0; i < 8; i++) le.finish(fight("AXE", false), c);  // axe fails against C
        double ba = le.styleBias(a, CombatStyle.AXE), bb = le.styleBias(b, CombatStyle.AXE), bc = le.styleBias(c, CombatStyle.AXE);
        assertTrue(ba > bb && bb > bc, "A " + ba + " fresh B " + bb + " C " + bc);
    }

    @Test void postMortemFlagsDyingWithUnusedHealing() {
        MemoryStore.clearAll();
        LearningEngine le = new LearningEngine();
        OpponentProfile p = MemoryStore.profile("Tester");
        Encounter e = fight("SWORD", false);
        e.healItemsAtStart = 3; e.heals = 0;
        le.finish(e, p);
        assertTrue(e.mistakes.stream().anyMatch(m -> m.contains("unused healing")));
        assertTrue(p.healBonus > 0, "should heal earlier next time");
    }

    @Test void simulatorPriorsOnlyAffectUnfamiliarOpponents() {
        MemoryStore.clearAll();
        ConfigManager.get().useSimPriors = true;
        MemoryStore.data().simPriors.put("RUSHER:SHIELD", 1.0);
        LearningEngine le = new LearningEngine();
        OpponentProfile fresh = MemoryStore.profile("Fresh");
        double with = le.styleBias(fresh, CombatStyle.SHIELD);
        fresh.encounters = 10;
        double without = le.styleBias(fresh, CombatStyle.SHIELD);
        assertTrue(with > without, "prior should help while unfamiliar (" + with + " vs " + without + ")");
    }

    @Test void shortContactIsNotLearnedFrom() {
        MemoryStore.clearAll();
        LearningEngine le = new LearningEngine();
        OpponentProfile p = MemoryStore.profile("Tester");
        Encounter e = fight("SWORD", false); e.ticks = 20;
        le.finish(e, p);
        assertEquals(0, p.encounters);
    }
}
