package dev.nexopvp;

import dev.nexopvp.ai.learning.SequenceModel;
import org.junit.jupiter.api.Test;

import java.util.HashMap;

import static org.junit.jupiter.api.Assertions.*;

class SequenceModelTest {
    static int argmax(double[] d) { int b = 0; for (int i = 1; i < d.length; i++) if (d[i] > d[b]) b = i; return b; }

    @Test void learnsRepeatingPattern() {
        SequenceModel m = new SequenceModel(new HashMap<>());
        int[] pat = {SequenceModel.SWING, SequenceModel.SWING, SequenceModel.BLOCK, SequenceModel.HEAL};
        for (int i = 0; i < 200; i++) m.observe(pat[i % pat.length]);
        // history now ends after pat[(200-1)%4] = HEAL; next must be SWING, then SWING, BLOCK, HEAL ...
        for (int k = 0; k < 8; k++) {
            int expected = pat[(200 + k) % pat.length];
            double[] d = m.predict();
            assertEquals(expected, argmax(d), "step " + k);
            assertTrue(d[expected] > 0.7, "confidence " + d[expected]);
            m.observe(expected);
        }
    }

    @Test void distributionIsNormalised() {
        SequenceModel m = new SequenceModel(new HashMap<>());
        java.util.Random r = new java.util.Random(1);
        for (int i = 0; i < 500; i++) m.observe(r.nextInt(SequenceModel.N));
        double s = 0; for (double v : m.predict()) { assertTrue(v >= 0); s += v; }
        assertEquals(1.0, s, 1e-9);
    }

    @Test void noDataGivesUniform() {
        double[] d = new SequenceModel(new HashMap<>()).predict();
        assertEquals(1.0 / SequenceModel.N, d[3], 1e-9);
    }

    @Test void persistsThroughBackingMap() {
        var map = new HashMap<String, int[]>();
        SequenceModel a = new SequenceModel(map);
        for (int i = 0; i < 60; i++) { a.observe(SequenceModel.BLOCK); a.observe(SequenceModel.SWING); }
        SequenceModel b = new SequenceModel(map);        // a new session with the same saved counts
        b.observe(SequenceModel.BLOCK);
        assertEquals(SequenceModel.SWING, argmax(b.predict()));
    }

    @Test void evictionKeepsMapBounded() {
        SequenceModel m = new SequenceModel(new HashMap<>());
        java.util.Random r = new java.util.Random(2);
        for (int i = 0; i < 40000; i++) m.observe(r.nextInt(SequenceModel.N));
        assertTrue(m.contexts() <= 3000 + 1, "contexts " + m.contexts());
    }
}
