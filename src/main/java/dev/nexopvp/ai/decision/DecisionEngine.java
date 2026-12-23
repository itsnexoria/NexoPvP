package dev.nexopvp.ai.decision;

import dev.nexopvp.ai.Loadout;
import dev.nexopvp.ai.learning.Features;
import dev.nexopvp.ai.learning.LearningEngine;
import dev.nexopvp.ai.learning.LinearQ;
import dev.nexopvp.ai.llm.LlmAdvisor;
import dev.nexopvp.ai.memory.MemoryStore;
import dev.nexopvp.ai.memory.OpponentProfile;
import dev.nexopvp.combat.CombatManager;
import dev.nexopvp.combat.CombatStyle;
import dev.nexopvp.combat.strategies.CombatStrategy;
import dev.nexopvp.config.AiConfig;
import net.minecraft.client.MinecraftClient;

import java.util.ArrayDeque;
import java.util.EnumMap;
import java.util.Map;

/**
 * Dynamic combat-style selection.
 *
 *   score(style) = 0.52 * heuristic(situation, observed behaviour, predicted next action)
 *                + 0.22 * bandit bias (what worked against THIS opponent)
 *                + 0.18 * tanh(Q)      (reinforcement-learned value across ALL opponents)
 *                + 0.08 * alignment of the style with the aggression setting
 *                + 0.10 * loadout supply (what is actually in the inventory)
 *                + practice exploration / LLM advice bonuses
 *
 * Hysteresis (minimum dwell time + a score margin) prevents flip-flopping between styles mid-fight.
 */
public final class DecisionEngine {
    public String lastReason = "";
    public final Map<CombatStyle, Double> lastScores = new EnumMap<>(CombatStyle.class);
    /** Last decisions, newest last (used by diagnostics export and logging). */
    public final ArrayDeque<String> log = new ArrayDeque<>();
    private CombatStyle loggedStyle;
    private int loggedTick;

    public CombatStyle choose(MinecraftClient mc, Situation s, OpponentProfile prof, AiConfig cfg, CombatManager cm,
                              LearningEngine learn, LlmAdvisor.Advice adv, Loadout kit, int tick) {
        CombatStyle cur = cm.active;
        lastScores.clear();

        CombatStyle forced = CombatStyle.parse(cfg.combatStyle);
        if (forced != null && cm.strategies.get(forced).available(mc)) {
            lastReason = "forced by config";
            return forced;
        }

        double shift = (cfg.loadoutAdaptation && kit != null ? kit.aggressionShift() : 0);
        double agg = (cfg.aggression + shift + (prof != null && cfg.strategyAdaptation ? prof.aggressionBias : 0) + (adv != null ? adv.aggression : 0) - 50) / 50.0;
        if (s.tPopped) agg += 0.4;
        agg = Math.max(-1, Math.min(1, agg));

        double[] phi = cfg.rlEnabled ? Features.of(s) : null;
        LinearQ lq = cfg.rlEnabled ? new LinearQ(MemoryStore.data().rl) : null;

        CombatStyle best = null;
        double bestScore = -1e9;
        for (var e : cm.strategies.entrySet()) {
            CombatStrategy st = e.getValue();
            if (!st.available(mc)) continue;
            double h = st.suitability(s, prof);
            double l = learn.styleBias(prof, e.getKey());
            double q = lq != null ? Math.tanh(lq.q(e.getKey().name(), phi)) : 0;
            double a = agg * st.offensiveness();
            double sup = cfg.loadoutAdaptation && kit != null ? kit.supply(e.getKey()) : 0;
            double score = 0.52 * h + 0.22 * l + 0.18 * q + 0.08 * a + 0.10 * sup;
            // Practice: make sure every available style gets tried against this partner before settling.
            if (cfg.practiceMode && cfg.practiceExplore && prof != null && prof.stat(e.getKey().name()).pulls < 1.0) score += 0.30;
            if (adv != null && adv.style == e.getKey()) score += 0.20; // LLM advice is a nudge, not an override
            lastScores.put(e.getKey(), score);
            if (score > bestScore) { bestScore = score; best = e.getKey(); }
        }
        if (best == null) { lastReason = "no strategy available"; return CombatStyle.SWORD; }

        CombatStyle result = best;
        Double curScore = lastScores.get(cur);
        if (cfg.strategySwitching) {
            boolean leaveAxe = cur == CombatStyle.AXE && s.tShieldDown;
            if (curScore != null && best != cur && !leaveAxe && (cm.dwell < 30 || bestScore < curScore + 0.06)) {
                lastReason = "holding " + cur + " (switch margin not met)";
                result = cur;
            }
        } else if (curScore != null) {
            lastReason = "switching disabled";
            result = cur;
        }
        if (result == best) {
            lastReason = String.format(java.util.Locale.ROOT, "best %s (%.2f) risk=%.2f threat=%.2f%s", best, bestScore, s.risk, s.threat,
                    adv != null && adv.style != null ? " [LLM: " + adv.style + "]" : "");
        }
        // One line per change or per second, so the export covers minutes instead of 10 seconds.
        if (result != loggedStyle || tick - loggedTick >= 20 || tick < loggedTick) {
            loggedStyle = result; loggedTick = tick;
            log.addLast("t" + tick + " " + result + " | " + lastReason);
            while (log.size() > 200) log.removeFirst();
        }
        return result;
    }
}
