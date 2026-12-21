package dev.nexopvp;

import dev.nexopvp.ai.learning.ParamTuner;
import dev.nexopvp.config.AiConfig;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class ParamTunerTest {
    /** Noise-free objective with a single optimum: aggression 80, heal 45. */
    private static double reward(double[] v, Random noise) {
        return -Math.abs(v[0] - 80) / 50.0 - Math.abs(v[2] - 45) / 40.0 + noise.nextGaussian() * 0.05;
    }

    @Test
    void climbsTowardTheOptimum() {
        AiConfig c = new AiConfig();
        c.aggression = 30; c.healBelowPercent = 75;
        var st = ParamTuner.init(ParamTuner.readFrom(c));
        Random rnd = new Random(7), noise = new Random(3);
        for (int i = 0; i < 8 * 400; i++) ParamTuner.report(st, reward(ParamTuner.active(st), noise), rnd);
        assertTrue(st.base[0] > 55, "aggression should rise, was " + st.base[0]);
        assertTrue(st.base[2] < 65, "heal threshold should drop, was " + st.base[2]);
        assertTrue(st.accepted > 0);
    }

    @Test
    void valuesStayInBounds() {
        var st = ParamTuner.init(ParamTuner.readFrom(new AiConfig()));
        Random rnd = new Random(1);
        for (int i = 0; i < 8 * 300; i++) {
            ParamTuner.report(st, rnd.nextGaussian(), rnd);
            double[] a = ParamTuner.active(st);
            for (int k = 0; k < a.length; k++) {
                assertTrue(a[k] >= ParamTuner.SPECS[k].min() - 1e-9 && a[k] <= ParamTuner.SPECS[k].max() + 1e-9, ParamTuner.SPECS[k].name() + "=" + a[k]);
            }
        }
    }

    @Test
    void applyRoundTrips() {
        AiConfig c = new AiConfig();
        double[] v = ParamTuner.readFrom(c);
        v[0] = 90; v[5] = 0;
        ParamTuner.applyTo(c, v);
        assertEquals(90, c.aggression);
        assertFalse(c.critTiming);
    }
}
