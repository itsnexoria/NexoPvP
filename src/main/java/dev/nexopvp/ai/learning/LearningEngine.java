package dev.nexopvp.ai.learning;

import dev.nexopvp.ai.memory.Encounter;
import dev.nexopvp.ai.memory.MemoryStore;
import dev.nexopvp.ai.memory.OpponentProfile;
import dev.nexopvp.ai.memory.StrategyStat;
import dev.nexopvp.combat.CombatStyle;
import dev.nexopvp.config.AiConfig;
import dev.nexopvp.config.ConfigManager;
import dev.nexopvp.sim.SelfPlay;

import java.util.Map;
import java.util.function.BiConsumer;

/**
 * Three learning layers:
 *
 * 1. STYLE BANDIT (per opponent, shrunk toward a prior):
 *      bias(style) = shrunkMean(reward) + exploration     (UCB1-style)
 *    The prior is the global average, or, for opponents with fewer than 4 recorded fights and when enabled,
 *    a weak prior from the self-play simulator for the opponent's archetype.
 *
 * 2. LINEAR Q (generalises across opponents, see LinearQ): trained from each fight's decision trajectory.
 *
 * 3. PARAMETER ADAPTATION: a rule-based post-mortem rewrites per-opponent healBonus / aggressionBias /
 *    retreatBias after each fight.
 */
public final class LearningEngine {
    private static final double SHRINK_K = 3.0;

    /** Hook so the LLM advisor can review finished fights without this class depending on it. */
    public static BiConsumer<Encounter, OpponentProfile> afterFinish;

    /** Shared by the learner and the simulator so both optimise the same objective. */
    public static double reward(double dealt, double taken, Encounter.Outcome outcome) {
        double trade = Math.max(-1.5, Math.min(1.5, (dealt - 1.15 * taken) / 20.0));
        return trade + outcomeBonus(outcome);
    }

    public static double outcomeBonus(Encounter.Outcome o) {
        return switch (o) { case WIN -> 0.8; case LOSS -> -0.8; default -> 0.0; };
    }

    /** Learned preference for a style against an opponent, roughly in [-1, 1.2]. Zero if adaptation is off. */
    public double styleBias(OpponentProfile p, CombatStyle style) {
        AiConfig cfg = ConfigManager.get();
        if (!cfg.adaptiveLearning || !cfg.strategyAdaptation || p == null) return 0;
        StrategyStat g = MemoryStore.global(style.name());
        StrategyStat o = p.stat(style.name());
        double base = g.pulls > 0 ? g.meanReward : 0;
        if (cfg.useSimPriors && p.encounters < 4) {
            Double sim = MemoryStore.data().simPriors.get(SelfPlay.classify(p.blockRate, p.strafeRate, p.maceRate, p.crystalRate, p.healRate).name() + ":" + style.name());
            if (sim != null) base = sim * 0.5; // deliberately discounted: the simulator is an assumption, not evidence
        }
        double shrunk = (o.meanReward * o.pulls + base * SHRINK_K) / (o.pulls + SHRINK_K);
        double totalPulls = 0;
        for (StrategyStat s : p.styles.values()) totalPulls += s.pulls;
        double explore = 0.25 * Math.sqrt(Math.log(totalPulls + 2) / (o.pulls + 1));
        return Math.max(-1, Math.min(1, shrunk)) + explore * 0.5;
    }

    public void finish(Encounter e, OpponentProfile p) { finish(e, p, null); }

    /** Called once when an encounter ends. Updates stats, runs the post-mortem, trains the Q function, stores history. */
    public void finish(Encounter e, OpponentProfile p, LinearQ.Trajectory traj) {
        AiConfig cfg = ConfigManager.get();
        if (!cfg.adaptiveLearning || e.ticks < 60) return; // ignore fleeting contact

        e.reward = reward(e.dealt, e.taken, e.outcome);

        // Forgetting: opponents change habits, so older evidence counts a little less each fight.
        for (StrategyStat st : p.styles.values()) st.pulls *= 0.95;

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

        if (traj != null && cfg.rlEnabled && traj.size() > 0) {
            traj.close(e.dealt, e.taken, outcomeBonus(e.outcome));
            new LinearQ(MemoryStore.data().rl).learn(traj);
        }

        p.encounters++;
        p.dmgDealt += e.dealt;
        p.dmgTaken += e.taken;
        if (e.outcome == Encounter.Outcome.WIN) p.wins++;
        if (e.outcome == Encounter.Outcome.LOSS) p.losses++;
        p.lastSeen = System.currentTimeMillis();

        if (cfg.strategyAdaptation) postMortem(e, p);
        MemoryStore.addEncounter(e);
        if (afterFinish != null) afterFinish.accept(e, p); // optional LLM post-fight review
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
            p.retreatBias = Math.min(10, p.retreatBias + 3); // retreat earlier so healing happens at range
        }
        if (lost && e.taken > 2.0 * Math.max(1, e.dealt)) {
            e.mistakes.add("Out-traded: took " + (int) e.taken + " vs dealt " + (int) e.dealt);
            p.aggressionBias = Math.max(-10, p.aggressionBias - 3); // losing is not a reason to stop attacking
        }
        if (lost && e.attacks < e.ticks / 40) {
            e.mistakes.add("Too passive: few attacks landed attempts");
            p.aggressionBias = Math.min(25, p.aggressionBias + 8);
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
