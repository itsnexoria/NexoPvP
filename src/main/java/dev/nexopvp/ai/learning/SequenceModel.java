package dev.nexopvp.ai.learning;

import java.util.Iterator;
import java.util.Map;

/**
 * Per-opponent action sequence model: an order-3 n-gram over discretised opponent actions (sampled every
 * 4 ticks) with back-off. It learns habits such as "after two swings they block" or "they heal, then pearl"
 * and predicts the distribution of their NEXT action so the AI can act before it happens.
 *
 * The counts live in a map owned by the opponent profile, so they persist between sessions.
 */
public final class SequenceModel {
    public static final int N = 10;
    public static final int IDLE = 0, APPROACH = 1, RETREAT = 2, STRAFE_L = 3, STRAFE_R = 4, SWING = 5, BLOCK = 6, HEAL = 7, JUMP = 8, PEARL = 9;
    private static final int ORDER = 3, MAX_CONTEXTS = 3000;

    private final Map<String, int[]> counts;
    private final int[] hist = new int[ORDER];
    private int len;

    public SequenceModel(Map<String, int[]> backing) { this.counts = backing; }

    public void reset() { len = 0; }

    private String key(int order) {
        StringBuilder sb = new StringBuilder(order);
        for (int i = len - order; i < len; i++) sb.append((char) ('a' + hist[i])); // hist[0..len) is oldest -> newest
        return sb.toString();
    }

    /** Record that the opponent just did `sym` (after whatever came before it). */
    public void observe(int sym) {
        if (sym < 0 || sym >= N) return;
        for (int order = 1; order <= Math.min(ORDER, len); order++) {
            counts.computeIfAbsent(key(order), k -> new int[N])[sym]++;
        }
        if (len == ORDER) { System.arraycopy(hist, 1, hist, 0, ORDER - 1); hist[ORDER - 1] = sym; }
        else hist[len++] = sym;
        if (counts.size() > MAX_CONTEXTS) evict();
    }

    /** Distribution over the next action, blending orders 3, 2, 1 by how much evidence each has. */
    public double[] predict() {
        double[] out = new double[N];
        double wsum = 0;
        for (int order = Math.min(ORDER, len); order >= 1; order--) {
            int[] c = counts.get(key(order));
            if (c == null) continue;
            int total = 0;
            for (int v : c) total += v;
            if (total < 2) continue;
            double w = order * total / (total + 3.0);
            for (int i = 0; i < N; i++) out[i] += w * c[i] / total;
            wsum += w;
        }
        if (wsum == 0) { java.util.Arrays.fill(out, 1.0 / N); return out; }
        for (int i = 0; i < N; i++) out[i] /= wsum;
        return out;
    }

    public int contexts() { return counts.size(); }

    /** Drop the least-seen 10% of contexts. */
    private void evict() {
        int[] totals = new int[counts.size()];
        int i = 0;
        for (int[] c : counts.values()) { int t = 0; for (int v : c) t += v; totals[i++] = t; }
        java.util.Arrays.sort(totals);
        int cut = totals[Math.max(0, totals.length / 10)];
        for (Iterator<Map.Entry<String, int[]>> it = counts.entrySet().iterator(); it.hasNext(); ) {
            int t = 0;
            for (int v : it.next().getValue()) t += v;
            if (t <= cut) it.remove();
        }
    }
}
