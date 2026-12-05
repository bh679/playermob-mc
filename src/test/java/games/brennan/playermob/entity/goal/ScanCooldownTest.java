package games.brennan.playermob.entity.goal;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScanCooldownTest {

    @Test
    void readyBeforeArmed() {
        assertTrue(new ScanCooldown().ready(0));
    }

    @Test
    void waitsUntilTheDeadline() {
        ScanCooldown c = new ScanCooldown();
        c.arm(100, 40);
        assertFalse(c.ready(100));
        assertFalse(c.ready(139));
        assertTrue(c.ready(140));
    }

    @Test
    void timePassesWithoutPolling() {
        // The bug this replaces: a counter only drained when canUse was polled, and a
        // same-priority goal is not polled while the other one runs.
        ScanCooldown c = new ScanCooldown();
        c.arm(0, 40);
        assertTrue(c.ready(400), "a long crossing later, the boundary cooldown is long gone");
    }

    @Test
    void clearMakesItReadyAtOnce() {
        ScanCooldown c = new ScanCooldown();
        c.arm(10, 1000);
        c.clear();
        assertTrue(c.ready(11));
    }

    @Test
    void negativeTicksAreReadyNow() {
        ScanCooldown c = new ScanCooldown();
        c.arm(50, -5);
        assertTrue(c.ready(50));
    }
}
