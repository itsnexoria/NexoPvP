package dev.nexopvp.sim;

import dev.nexopvp.ai.learning.LearningEngine;
import dev.nexopvp.ai.memory.Encounter;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/**
 * Coarse duel simulator used for (a) weak warm-start priors and (b) regression-testing the learners.
 *
 * IMPORTANT: this is NOT a physics simulation of Minecraft. Each duel is a stochastic damage race whose
 * matchup multipliers encode common PvP knowledge (axes beat shields, shields beat rushers, spears out-reach,
 * explosions ignore shields...). The multipliers are hand-chosen assumptions. Priors from it are therefore
 * weak (they only act while the AI has fewer than 4 real fights against an opponent) and real fights override
 * them quickly.
 */
public final class SelfPlay {
    public enum Arch { BLOCKER, STRAFER, MACE_DIVER, CRYSTALLER, TURTLE, RUSHER }

    public static final String[] STYLES = {"SWORD", "AXE", "MACE", "SPEAR", "CRIT", "SHIELD", "CRYSTAL"};

    // my damage multiplier by [style][arch]; arch order = BLOCKER, STRAFER, MACE_DIVER, CRYSTALLER, TURTLE, RUSHER
    private static final double[][] DEAL = {
            /* SWORD   */ {0.5, 1.0, 1.0, 1.0, 0.8, 1.0},
            /* AXE     */ {1.3, 0.8, 1.0, 1.0, 1.1, 0.9},
            /* MACE    */ {0.9, 0.8, 0.9, 1.0, 1.2, 0.9},
            /* SPEAR   */ {0.6, 1.0, 1.2, 0.8, 0.8, 1.1},
            /* CRIT    */ {0.5, 0.7, 0.9, 0.9, 1.0, 0.9},
            /* SHIELD  */ {0.4, 0.8, 1.0, 0.6, 0.5, 1.1},
            /* CRYSTAL */ {1.2, 1.0, 1.0, 1.1, 1.3, 0.9}};
    // damage I take, multiplier by [style][arch]
    private static final double[][] TAKE = {
            /* SWORD   */ {1.0, 1.0, 1.0, 1.0, 1.0, 1.0},
            /* AXE     */ {1.0, 1.0, 1.0, 1.0, 1.0, 1.0},
            /* MACE    */ {1.0, 1.0, 1.15, 1.0, 1.0, 1.0},
            /* SPEAR   */ {0.9, 0.9, 0.8, 1.0, 0.9, 0.9},
            /* CRIT    */ {1.0, 1.0, 1.0, 1.0, 1.0, 1.0},
            /* SHIELD  */ {1.0, 0.6, 0.8, 1.0, 1.0, 0.55},
            /* CRYSTAL */ {1.0, 1.0, 1.0, 1.3, 1.0, 1.0}};
    private static final double[] BASE_DPS = {7, 6.5, 9, 6, 8, 4, 10};          // by style
    // fraction of the damage I deal that comes back at me (explosion splash, fall/knockback risk)
    private static final double[] SELF_DMG = {0, 0, 0.12, 0, 0, 0, 0.45};
    // fraction of time the style is actually able to attack (setup, run-ups, shield windows)
    private static final double[] UPTIME = {1.0, 0.9, 0.7, 0.85, 0.85, 0.8, 0.65};
    private static final double[] ARCH_DPS = {5.5, 5, 8, 10, 3, 7};             // by arch

    public static final class Result {
        public double dealt, taken;
        public Encounter.Outcome outcome;
        public double reward() { return LearningEngine.reward(dealt, taken, outcome); }
    }

    private SelfPlay() {}

    private static int idx(String style) {
        for (int i = 0; i < STYLES.length; i++) if (STYLES[i].equals(style)) return i;
        throw new IllegalArgumentException(style);
    }

    /** One fixed-style duel against an archetype (half-second steps, 60 s cap). */
    public static Result duel(String style, Arch arch, Random rnd) {
        int s = idx(style), a = arch.ordinal();
        double me = 20, opp = 20, dealt = 0, taken = 0;
        int heals = 2;
        for (int step = 0; step < 120 && me > 0 && opp > 0; step++) {
            double mine = BASE_DPS[s] * DEAL[s][a] * UPTIME[s] * 0.5 * (0.6 + 0.8 * rnd.nextDouble());
            double theirs = ARCH_DPS[a] * TAKE[s][a] * 0.5 * (0.6 + 0.8 * rnd.nextDouble()) + mine * SELF_DMG[s];
            if (me < 7 && heals > 0 && rnd.nextInt(3) != 0) { heals--; me += 6; mine = 0; theirs *= 1.5; } // eating costs tempo
            if (arch == Arch.TURTLE && step % 12 == 11) opp += 3;                                       // they heal
            opp -= mine; dealt += Math.max(0, mine);
            me -= theirs; taken += theirs;
        }
        Result r = new Result();
        r.dealt = dealt; r.taken = taken;
        r.outcome = opp <= 0 && me > 0 ? Encounter.Outcome.WIN : me <= 0 && opp > 0 ? Encounter.Outcome.LOSS : Encounter.Outcome.DRAW;
        return r;
    }

    /** Mean reward for every ARCH:STYLE pair. */
    public static Map<String, Double> priors(int duelsPerPair, long seed) {
        Random rnd = new Random(seed);
        Map<String, Double> out = new HashMap<>();
        for (Arch a : Arch.values()) {
            for (String st : STYLES) {
                double sum = 0;
                for (int i = 0; i < duelsPerPair; i++) sum += duel(st, a, rnd).reward();
                out.put(a.name() + ":" + st, sum / duelsPerPair);
            }
        }
        return out;
    }

    /** Map an observed opponent profile to the closest simulated archetype. */
    public static Arch classify(double blockRate, double strafeRate, double maceRate, double crystalRate, double healRate) {
        if (crystalRate > 0.15) return Arch.CRYSTALLER;
        if (maceRate > 0.3) return Arch.MACE_DIVER;
        if (blockRate > 0.3) return Arch.BLOCKER;
        if (healRate > 0.12) return Arch.TURTLE;
        if (strafeRate > 0.6) return Arch.STRAFER;
        return Arch.RUSHER;
    }
}
