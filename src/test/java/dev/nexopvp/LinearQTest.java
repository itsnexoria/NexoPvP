package dev.nexopvp;

import dev.nexopvp.ai.learning.LinearQ;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class LinearQTest {
    /** Contextual bandit: style A pays +1 when x=1 and -1 when x=0; style B the opposite. Q must learn the rule. */
    @Test void learnsContextDependentBestAction() {
        LinearQ q = new LinearQ(new HashMap<>());
        Random r = new Random(7);
        for (int ep = 0; ep < 600; ep++) {
            double x = r.nextInt(2);
            double[] phi = {1, x};
            String style = r.nextBoolean() ? "A" : "B";       // uniform exploration
            double reward = (style.equals("A") ? 1 : -1) * (x == 1 ? 1 : -1) * (0.7 + 0.3 * r.nextDouble());
            LinearQ.Trajectory t = new LinearQ.Trajectory();
            t.record(phi, style, 0, 0);
            t.close(reward * 20.0 * 0, 0, reward);            // all reward via the terminal bonus
            q.learn(t);
        }
        assertTrue(q.q("A", new double[]{1, 1}) > q.q("B", new double[]{1, 1}) + 0.5);
        assertTrue(q.q("B", new double[]{1, 0}) > q.q("A", new double[]{1, 0}) + 0.5);
    }

    @Test void discountedReturnReachesEarlierDecisions() {
        LinearQ q = new LinearQ(new HashMap<>());
        for (int i = 0; i < 300; i++) {
            LinearQ.Trajectory t = new LinearQ.Trajectory();
            t.record(new double[]{1, 0}, "S", 0, 0);           // early decision, no immediate trade
            t.record(new double[]{1, 1}, "S", 0, 0);
            t.close(0, 0, 1.0);                                 // win at the end
            q.learn(t);
        }
        double early = q.q("S", new double[]{1, 0});
        assertTrue(early > 0.1, "early decision should inherit credit for the win, got " + early);
    }

    @Test void mismatchedFeatureLengthIsIgnoredNotCrashing() {
        var m = new HashMap<String, double[]>();
        m.put("S", new double[]{0.5, 0.5, 0.5});
        assertEquals(0.0, new LinearQ(m).q("S", new double[]{1, 1}), 0.0);
    }

    @Test void weightsStayBounded() {
        LinearQ q = new LinearQ(new HashMap<>());
        for (int i = 0; i < 5000; i++) {
            LinearQ.Trajectory t = new LinearQ.Trajectory();
            t.record(new double[]{1, 1, 1}, "S", 0, 0);
            t.close(0, 0, 50.0);                                // absurd reward
            q.learn(t);
        }
        assertTrue(Math.abs(q.q("S", new double[]{1, 1, 1})) < 10);
    }
}
