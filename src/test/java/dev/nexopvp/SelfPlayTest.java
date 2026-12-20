package dev.nexopvp;

import dev.nexopvp.sim.SelfPlay;
import dev.nexopvp.sim.SelfPlay.Arch;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SelfPlayTest {
    static final Map<String, Double> P = SelfPlay.priors(400, 123);

    static String best(Arch a) {
        String b = null; double bv = -9;
        for (String s : SelfPlay.STYLES) { double v = P.get(a + ":" + s); if (v > bv) { bv = v; b = s; } }
        return b;
    }

    @Test void deterministicForSeed() { assertEquals(P, SelfPlay.priors(400, 123)); }

    @Test void axeBeatsSwordAgainstBlockers() { assertTrue(P.get("BLOCKER:AXE") > P.get("BLOCKER:SWORD") + 0.3); }
    @Test void shieldBeatsSwordAgainstRushers() { assertTrue(P.get("RUSHER:SHIELD") > P.get("RUSHER:SWORD")); }
    @Test void shieldIsWeakAgainstCrystals() { assertTrue(P.get("CRYSTALLER:SHIELD") < P.get("CRYSTALLER:SWORD")); }
    @Test void bestStyleVariesByOpponent() {
        java.util.Set<String> bests = new java.util.HashSet<>();
        for (Arch a : Arch.values()) bests.add(best(a));
        assertTrue(bests.size() >= 3, "one style should not win everywhere: " + bests);
    }
    @Test void allRewardsAreFiniteAndBounded() {
        for (double v : P.values()) assertTrue(Double.isFinite(v) && Math.abs(v) <= 2.31, "reward " + v);
    }
    @Test void classifierMapsObservedHabits() {
        assertEquals(Arch.BLOCKER, SelfPlay.classify(0.5, 0.2, 0, 0, 0));
        assertEquals(Arch.MACE_DIVER, SelfPlay.classify(0, 0.2, 0.6, 0, 0));
        assertEquals(Arch.CRYSTALLER, SelfPlay.classify(0, 0.2, 0, 0.4, 0));
        assertEquals(Arch.RUSHER, SelfPlay.classify(0, 0.1, 0, 0, 0));
    }
}
