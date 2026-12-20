package dev.pvpai.ai.learning;

import dev.pvpai.ai.memory.Encounter;
import dev.pvpai.ai.memory.MemoryStore;
import dev.pvpai.ai.memory.OpponentProfile;
import dev.pvpai.ai.memory.StrategyStat;
import dev.pvpai.combat.CombatStyle;
import dev.pvpai.config.AiConfig;
import dev.pvpai.config.ConfigManager;

import java.util.Map;

/**
 * Real adaptation, in two layers:
 *
 * 1. STYLE BANDIT (per opponent, shrunk toward the global average):
 *      bias(style) = shrunkMean(reward) + c * sqrt(ln(N+2) / (n+1))      (UCB1-style exploration)
 *    DecisionEngine adds this to its heuristic score, so styles that have beaten THIS player
 *    are chosen more, unexplored styles get tried, and styles that lost get abandoned.
 *
 * 2. PARAMETER ADAPTATION: after each fight a rule-based post-mortem inspects what happened
 *    (died with healing unused, out-traded, healed while being hit...) and rewrites the
 *    opponent's healBonus / aggressionBias / retreatBias, which Survival and AiController read.
 *
 * Both layers are reinforcement-learning compatible: reward is a scalar per encounter, credited to
 * styles by time share, so the bandit could be swapped for a policy-gradient/Q learner later.
 */
public final class LearningEngine {
    private static final double SHRINK_K = 3.0;

    /** Learned preference for a style against an opponent, roughly in [-1, 1.2]. Zero if adaptation is off. */
    public double styleBias(OpponentProfile p, CombatStyle style) {
        AiConfig cfg = ConfigManager.get();
        if (!cfg.adaptiveLearning || !cfg.strategyAdaptation || p == null) return 0;
        StrategyStat g = MemoryStore.global(style.name());
        StrategyStat o = p.stat(style.name());
        double globalMean = g.pulls > 0 ? g.meanReward : 0;
        double shrunk = (o.meanReward * o.pulls + globalMean * SHRINK_K) / (o.pulls + SHRINK_K);
        double totalPulls = 0;
        for (StrategyStat s : p.styles.values()) totalPulls += s.pulls;
        double explore = 0.25 * Math.sqrt(Math.log(totalPulls + 2) / (o.pulls + 1));
        return Math.max(-1, Math.min(1, shrunk)) + explore * 0.5;
    }

    /** Called once when an encounter ends. Updates stats, runs the post-mortem, and stores history. */
    public void finish(Encounter e, OpponentProfile p) {
        AiConfig cfg = ConfigManager.get();
        if (!cfg.adaptiveLearning || e.ticks < 60) return; // ignore fleeting contact

        // Reward: damage trade efficiency plus outcome bonus.
        double trade = (e.dealt - 1.15 * e.taken) / 20.0;
        e.reward = Math.max(-1.5, Math.min(1.5, trade)) + switch (e.outcome) {
            case WIN -> 0.8;
            case LOSS -> -0.8;
            default -> 0.0;
        };

        // Credit assignment by time share.
        int total = 0;
        for (int t : e.styleTicks.values()) total += t;
        String dom = "";
        int domTicks = -1;
        for (Map.Entry<String, Integer> en : e.styleTicks.entrySet()) {
            double share = total == 0 ? 0 : en.getValue() / (double) total;
            p.stat(en.getKey()).record(share, e.reward);
            MemoryStore.global(en.getKey()).record(share, e.reward);
            if (en.getValue() > domTicks) { domTicks = en.getValue(); dom = en.getKey(); }
            if (e.outcome == Encounter.Outcome.WIN) p.stat(en.getKey()).wins++;
            if (e.outcome == Encounter.Outcome.LOSS) p.stat(en.getKey()).losses++;
        }
        e.dominantStyle = dom;

        p.encounters++;
        p.dmgDealt += e.dealt;
        p.dmgTaken += e.taken;
        if (e.outcome == Encounter.Outcome.WIN) p.wins++;
        if (e.outcome == Encounter.Outcome.LOSS) p.losses++;
        p.lastSeen = System.currentTimeMillis();

        if (cfg.strategyAdaptation) postMortem(e, p);
        MemoryStore.addEncounter(e);
    }

    /** Rule-based analysis of WHY the fight went the way it did, then parameter updates. */
    private void postMortem(Encounter e, OpponentProfile p) {
        boolean lost = e.outcome == Encounter.Outcome.LOSS;
        boolean won = e.outcome == Encounter.Outcome.WIN;

        if (lost && e.heals == 0 && e.healItemsAtStart > 0 && e.minHpFrac < 0.35) {
            e.mistakes.add("Died with unused healing items");
            p.healBonus = Math.min(30, p.healBonus + 8);
        }
        if (e.heals > 0 && e.hitsWhileHealing >= 3) {
            e.mistakes.add("Healed while being hit (" + e.hitsWhileHealing + " hits)");
            p.retreatBias = Math.min(20, p.retreatBias + 4); // retreat earlier so healing happens at range
        }
        if (lost && e.taken > 2.0 * Math.max(1, e.dealt)) {
            e.mistakes.add("Out-traded: took " + (int) e.taken + " vs dealt " + (int) e.dealt);
            p.aggressionBias = Math.max(-25, p.aggressionBias - 10);
        }
        if (lost && e.attacks < e.ticks / 40) {
            e.mistakes.add("Too passive: few attacks landed attempts");
            p.aggressionBias = Math.min(25, p.aggressionBias + 6);
        }
        if (won && e.taken < 0.3 * Math.max(1, e.dealt)) {
            p.aggressionBias = Math.min(25, p.aggressionBias + 4); // dominated: press harder
        }
        if (won && e.minHpFrac < 0.25 && e.heals == 0) {
            e.mistakes.add("Won but nearly died without healing");
            p.healBonus = Math.min(30, p.healBonus + 4);
        }
        // Slow decay toward neutral so one freak fight can't permanently skew behaviour.
        p.healBonus *= 0.97;
        p.aggressionBias *= 0.98;
        p.retreatBias *= 0.97;
    }
}
