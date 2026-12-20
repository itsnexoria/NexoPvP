package dev.nexopvp.ai.learning;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Reinforcement learning over fight situations: a linear action-value function Q(style | situation features),
 * trained by every-visit Monte-Carlo with discounted returns and stochastic gradient descent.
 *
 *   Q(a, phi) = w_a . phi
 *   for each decision step t of a finished fight:  G_t = r_t + gamma * G_{t+1}
 *                                                  w_a += alpha * (G_t - Q(a, phi_t)) * phi_t
 *
 * Unlike the per-opponent bandit, this GENERALISES: what it learns about "opponent blocks, I have an axe"
 * transfers to players it has never fought. Weights persist in the memory database.
 */
public final class LinearQ {
    public static final double ALPHA = 0.04, GAMMA = 0.9, DECAY = 0.9995, CLIP = 1.5;

    private final Map<String, double[]> w;

    public LinearQ(Map<String, double[]> backing) { this.w = backing; }

    public double q(String style, double[] phi) {
        double[] ws = w.get(style);
        if (ws == null || ws.length != phi.length) return 0;
        double s = 0;
        for (int i = 0; i < phi.length; i++) s += ws[i] * phi[i];
        return s;
    }

    public static final class Step {
        final double[] phi; final String style; double reward;
        Step(double[] phi, String style) { this.phi = phi; this.style = style; }
    }

    /** The decisions taken during one fight, with per-segment trade rewards. */
    public static final class Trajectory {
        private final List<Step> steps = new ArrayList<>();
        private double markDealt, markTaken;

        public void clear() { steps.clear(); markDealt = markTaken = 0; }
        public int size() { return steps.size(); }

        /** Record a decision; closes the previous step's reward with the damage traded since it. */
        public void record(double[] phi, String style, double dealt, double taken) {
            closeLast(dealt, taken);
            steps.add(new Step(phi.clone(), style));
            markDealt = dealt; markTaken = taken;
        }

        /** End of fight: last segment's trade plus the outcome bonus. */
        public void close(double dealt, double taken, double terminalBonus) {
            closeLast(dealt, taken);
            if (!steps.isEmpty()) steps.get(steps.size() - 1).reward += terminalBonus;
        }

        private void closeLast(double dealt, double taken) {
            if (steps.isEmpty()) return;
            steps.get(steps.size() - 1).reward += (dealt - markDealt - 1.15 * (taken - markTaken)) / 20.0;
            markDealt = dealt; markTaken = taken;
        }
    }

    public void learn(Trajectory tr) {
        double g = 0;
        for (int i = tr.steps.size() - 1; i >= 0; i--) {
            Step s = tr.steps.get(i);
            g = s.reward + GAMMA * g;
            double target = Math.max(-2, Math.min(2, g));
            double[] ws = w.get(s.style);
            if (ws == null || ws.length != s.phi.length) { ws = new double[s.phi.length]; w.put(s.style, ws); }
            double err = Math.max(-CLIP, Math.min(CLIP, target - q(s.style, s.phi)));
            for (int k = 0; k < ws.length; k++) ws[k] = ws[k] * DECAY + ALPHA * err * s.phi[k];
        }
    }
}
