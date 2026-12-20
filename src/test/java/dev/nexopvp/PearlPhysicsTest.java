package dev.nexopvp;

import dev.nexopvp.physics.PearlPhysics;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PearlPhysicsTest {
    /** Flat ground at y = 0. */
    static final PearlPhysics.Collider FLOOR = (ax, ay, az, bx, by, bz) -> {
        if (ay > 0 && by <= 0) {
            double t = ay / (ay - by);
            return new double[]{ax + (bx - ax) * t, 0, az + (bz - az) * t};
        }
        return null;
    };
    static final double[] EYE = {0, 1.62, 0}, STILL = {0, 0, 0};

    @Test void landsOnTheGroundInFront() {
        var l = PearlPhysics.simulate(EYE, 0, -30, STILL, FLOOR, 200, -64);
        assertTrue(l.hit());
        assertEquals(0, l.y(), 1e-9);
        assertTrue(l.z() > 10, "yaw 0 is +Z, got z=" + l.z());
        assertEquals(0, l.x(), 1e-9);
    }

    @Test void yawNinetyGoesNegativeX() {
        var l = PearlPhysics.simulate(EYE, 90, -30, STILL, FLOOR, 200, -64);
        assertTrue(l.x() < -10);
        assertEquals(0, l.z(), 1e-6);
    }

    @Test void rangeGrowsWithPitchUpTo45() {
        double prev = -1;
        for (int p = 0; p >= -40; p -= 10) {
            var l = PearlPhysics.simulate(EYE, 0, p, STILL, FLOOR, 400, -64);
            assertTrue(l.z() > prev, "pitch " + p + " range " + l.z() + " <= " + prev);
            prev = l.z();
        }
    }

    @Test void straightDownLandsAtFeet() {
        var l = PearlPhysics.simulate(EYE, 0, 90, STILL, FLOOR, 50, -64);
        assertEquals(0, Math.hypot(l.x(), l.z()), 0.01);
        assertTrue(l.ticks() <= 2);
    }

    @Test void fallingIntoTheVoidIsReportedAsMiss() {
        var l = PearlPhysics.simulate(EYE, 0, -30, STILL, (a, b, c, d, e, f) -> null, 400, -64);
        assertFalse(l.hit());
        assertTrue(l.y() < -64);
    }

    @Test void throwerVelocityCarriesOver() {
        var still = PearlPhysics.simulate(EYE, 0, -30, STILL, FLOOR, 200, -64);
        var running = PearlPhysics.simulate(EYE, 0, -30, new double[]{0, 0, 0.28}, FLOOR, 200, -64);
        assertTrue(running.z() > still.z());
    }
}
