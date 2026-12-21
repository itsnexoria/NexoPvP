package dev.nexopvp.ai.learning;

import dev.nexopvp.config.AiConfig;

import java.util.Random;

/**
 * Online hill-climbing of a few global settings from real fight results.
 *
 * Each candidate setting set is used for WINDOW fights and judged by its mean fight reward. A trial that beats the
 * current best by a margin becomes the new best; otherwise it is dropped. Every few trials the best is re-measured,
 * because a lucky baseline would otherwise block all improvement. Fight results are noisy, so this needs dozens of
 * fights to settle: it is a slow, safe nudge, not a quick fix.
 */
public final class ParamTuner {
    public record Spec(String name, double min, double max, double step) {}

    public static final Spec[] SPECS = {
            new Spec("aggression", 0, 100, 10),
            new Spec("defensiveness", 0, 100, 10),
            new Spec("healBelowPercent", 30, 85, 5),
            new Spec("retreatHealthPercent", 15, 50, 5),
            new Spec("preferredRange", 2.2, 3.0, 0.2),
            new Spec("critTiming", 0, 1, 1),
            new Spec("attributeSwap", 0, 1, 1),
            new Spec("sTap", 0, 1, 1),
    };
    public static final int WINDOW = 8;
    private static final int REMEASURE_EVERY = 4;
    private static final double MARGIN = 0.05;

    /** Persisted in memory.json. */
    public static final class State {
        public double[] base;
        public double baseMean;
        public double[] trial;
        public int trialParam = -1;
        public double sum;
        public int n, trialsSinceBase, accepted, rejected;
        public boolean baselineDone;
    }

    private ParamTuner() {}

    public static State init(double[] current) {
        State s = new State();
        s.base = current.clone();
        return s;
    }

    public static boolean valid(State s) {
        return s != null && s.base != null && s.base.length == SPECS.length;
    }

    /** Values that should be in the config right now. */
    public static double[] active(State s) { return s.trial != null && s.baselineDone ? s.trial : s.base; }

    /** @return true if the active values changed (apply them to the config). */
    public static boolean report(State s, double reward, Random rnd) {
        s.sum += reward;
        if (++s.n < WINDOW) return false;
        double mean = s.sum / s.n;
        s.sum = 0; s.n = 0;
        if (!s.baselineDone) {
            s.baseMean = mean;
            s.baselineDone = true;
            s.trialsSinceBase = 0;
            propose(s, rnd);
            return true;
        }
        if (mean > s.baseMean + MARGIN) {
            s.base = s.trial.clone();
            s.baseMean = mean;
            s.accepted++;
        } else {
            s.rejected++;
        }
        if (++s.trialsSinceBase >= REMEASURE_EVERY) {
            s.baselineDone = false;   // measure the (possibly new) best again before the next trial
            s.trial = null;
            return true;
        }
        propose(s, rnd);
        return true;
    }

    private static void propose(State s, Random rnd) {
        int i = rnd.nextInt(SPECS.length);
        Spec sp = SPECS[i];
        double dir = rnd.nextBoolean() ? 1 : -1;
        double v = clamp(s.base[i] + dir * sp.step(), sp);
        if (v == s.base[i]) v = clamp(s.base[i] - dir * sp.step(), sp);
        s.trial = s.base.clone();
        s.trial[i] = Math.round(v * 100.0) / 100.0;
        s.trialParam = i;
    }

    private static double clamp(double v, Spec sp) { return Math.max(sp.min(), Math.min(sp.max(), v)); }

    public static double[] readFrom(AiConfig c) {
        return new double[]{c.aggression, c.defensiveness, c.healBelowPercent, c.retreatHealthPercent, c.preferredRange,
                c.critTiming ? 1 : 0, c.attributeSwap ? 1 : 0, c.sTap ? 1 : 0};
    }

    public static void applyTo(AiConfig c, double[] v) {
        c.aggression = (int) Math.round(v[0]);
        c.defensiveness = (int) Math.round(v[1]);
        c.healBelowPercent = (int) Math.round(v[2]);
        c.retreatHealthPercent = (int) Math.round(v[3]);
        c.preferredRange = v[4];
        c.critTiming = v[5] >= 0.5;
        c.attributeSwap = v[6] >= 0.5;
        c.sTap = v[7] >= 0.5;
    }

    public static String describe(State s) {
        if (!valid(s)) return "Tuner not started";
        StringBuilder sb = new StringBuilder("Accepted ").append(s.accepted).append(", rejected ").append(s.rejected);
        if (s.trial != null && s.baselineDone && s.trialParam >= 0)
            sb.append("; testing ").append(SPECS[s.trialParam].name()).append("=").append(s.trial[s.trialParam]);
        else sb.append("; measuring baseline");
        return sb.toString();
    }
}
