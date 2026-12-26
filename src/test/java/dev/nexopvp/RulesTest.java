package dev.nexopvp;

import dev.nexopvp.utils.Rules;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RulesTest {
    @Test void unloadedTargetIsNotAKill() {
        assertFalse(Rules.killed(14f));
        assertTrue(Rules.killed(0f));
    }

    @Test void armorFillsEmptySlotsButNeedsAMarginToReplace() {
        assertTrue(Rules.armorUpgrade(true, -1, 50));
        assertFalse(Rules.armorUpgrade(false, 650, 650));
        assertTrue(Rules.armorUpgrade(false, 450, 650));
    }

    @Test void toggleKeysArePressedOnlyToChangeState() {
        assertTrue(Rules.toggleNeedsPress(false, true));
        assertFalse(Rules.toggleNeedsPress(true, true));
        assertTrue(Rules.toggleNeedsPress(true, false));
    }

    @Test void eatingNeedsHealthToSpare() {
        assertTrue(Rules.canAffordToEat(20, 2, false));
        assertFalse(Rules.canAffordToEat(10, 4, false));
        assertFalse(Rules.canAffordToEat(20, 0, true));
    }

    @Test void explosionsWeakenWithDistanceAndArmor() {
        assertTrue(Rules.explosionDamage(2, 5, 0) > Rules.explosionDamage(5, 5, 0));
        assertTrue(Rules.explosionDamage(2, 5, 20) < Rules.explosionDamage(2, 5, 0));
        assertEquals(0, Rules.explosionDamage(11, 5, 0));
    }

    @Test
    void wtapFollowsKnockback() {
        assertTrue(Rules.holdWtap(1, 3, 0.4, 6));
        assertFalse(Rules.holdWtap(2, 2, 0.4, 6)); // knocked away: chase
        assertTrue(Rules.holdWtap(3, 2, 0, 6));    // still in our face: wait
        assertFalse(Rules.holdWtap(3, 3, 0, 6));
        assertFalse(Rules.holdWtap(6, 1, 0, 6));
    }

    @Test
    void disengagesOnlyWhenLowAndLosing() {
        assertTrue(Rules.shouldDisengage(0.4, 0.55, 0.8));
        assertFalse(Rules.shouldDisengage(0.4, 0.55, 0.45));
        assertFalse(Rules.shouldDisengage(0.7, 0.55, 1.0));
    }
}
