package dev.pvpai.ai.decision;

import dev.pvpai.ai.learning.LearningEngine;
import dev.pvpai.ai.memory.OpponentProfile;
import dev.pvpai.combat.CombatManager;
import dev.pvpai.combat.CombatStyle;
import dev.pvpai.combat.strategies.CombatStrategy;
import dev.pvpai.config.AiConfig;
import net.minecraft.client.MinecraftClient;

import java.util.EnumMap;
import java.util.Map;

/**
 * Dynamic combat-style selection.
 *
 *   score(style) = 0.60 * heuristic(situation, observed opponent behaviour)
 *                + 0.28 * learned bias (bandit from past encounters vs this opponent)
 *                + 0.12 * alignment of the style with the aggression setting (+ per-opponent learned bias)
 *
 * Hysteresis (minimum dwell time + a score margin) prevents flip-flopping between styles mid-fight.
 */
public final class DecisionEngine {
    public String lastReason = "";
    public final Map<CombatStyle, Double> lastScores = new EnumMap<>(CombatStyle.class);

    public CombatStyle choose(MinecraftClient mc, Situation s, OpponentProfile prof, AiConfig cfg, CombatManager cm, LearningEngine learn) {
        CombatStyle cur = cm.active;
        lastScores.clear();

        CombatStyle forced = CombatStyle.parse(cfg.combatStyle);
        if (forced != null && cm.strategies.get(forced).available(mc)) {
            lastReason = "forced by config";
            return forced;
        }

        double agg = (cfg.aggression + (prof != null ? prof.aggressionBias : 0) - 50) / 50.0;
        agg = Math.max(-1, Math.min(1, agg));

        CombatStyle best = null;
        double bestScore = -1e9;
        for (var e : cm.strategies.entrySet()) {
            CombatStrategy st = e.getValue();
            if (!st.available(mc)) continue;
            double h = st.suitability(s, prof);
            double l = learn.styleBias(prof, e.getKey());
            double a = agg * st.offensiveness();
            double score = 0.60 * h + 0.28 * l + 0.12 * a;
            lastScores.put(e.getKey(), score);
            if (score > bestScore) { bestScore = score; best = e.getKey(); }
        }
        if (best == null) { lastReason = "no strategy available"; return CombatStyle.SWORD; }

        Double curScore = lastScores.get(cur);
        if (cfg.strategySwitching) {
            if (curScore != null && best != cur && (cm.dwell < 30 || bestScore < curScore + 0.06)) {
                lastReason = "holding " + cur + " (switch margin not met)";
                return cur;
            }
        } else if (curScore != null) {
            lastReason = "switching disabled";
            return cur;
        }
        lastReason = String.format("best %s (%.2f) risk=%.2f threat=%.2f", best, bestScore, s.risk, s.threat);
        return best;
    }
}
