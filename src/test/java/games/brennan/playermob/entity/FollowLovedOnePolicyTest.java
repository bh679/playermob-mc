package games.brennan.playermob.entity;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static games.brennan.playermob.entity.FollowLovedOnePolicy.catchUpAcrossSeam;
import static games.brennan.playermob.entity.FollowLovedOnePolicy.followByBlocks;
import static games.brennan.playermob.entity.FollowLovedOnePolicy.followByCarriages;
import static games.brennan.playermob.entity.FollowLovedOnePolicy.keepByBlocks;
import static games.brennan.playermob.entity.FollowLovedOnePolicy.keepByCarriages;
import static games.brennan.playermob.entity.FollowLovedOnePolicy.leads;
import static games.brennan.playermob.entity.FollowLovedOnePolicy.marchDirectionToward;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pure-logic oracle for {@link FollowLovedOnePolicy} — the "catch up only when far" carriage
 * and block thresholds, plus the mutual-love leadership tiebreak. Primitives + {@link UUID}
 * only, so no Minecraft bootstrap is needed.
 */
class FollowLovedOnePolicyTest {

    @Test
    void chasesOnlyBeyondTwoCarriages() {
        assertFalse(followByCarriages(0));
        assertFalse(followByCarriages(1));
        assertFalse(followByCarriages(2)); // exactly 2 — "within", stay normal
        assertTrue(followByCarriages(3));  // more than 2 → catch up
        assertTrue(followByCarriages(6));
    }

    @Test
    void keepsCatchingUpUntilWithinOneCarriage() {
        assertTrue(keepByCarriages(3));
        assertTrue(keepByCarriages(2));  // still closing the gap
        assertFalse(keepByCarriages(1)); // caught up → release to normal
        assertFalse(keepByCarriages(0));
    }

    @Test
    void jumpsTheSeamOnlyWhenFarAndWalkingIsDone() {
        assertTrue(catchUpAcrossSeam(3, true));
        assertFalse(catchUpAcrossSeam(3, false)); // still rooms to walk: following does that
        assertFalse(catchUpAcrossSeam(2, true));  // close enough: the normal march crosses in its own time
        assertFalse(catchUpAcrossSeam(0, true));
    }

    @Test
    void blockFallbackOffTrain() {
        assertFalse(followByBlocks(24.0)); // exactly the gate — not yet
        assertTrue(followByBlocks(24.1));  // past it → chase
        assertTrue(keepByBlocks(11.0));    // still closing
        assertFalse(keepByBlocks(10.0));   // caught up → normal
        assertFalse(keepByBlocks(64.1));   // beyond scan → lost
    }

    @Test
    void leadershipIsTotalAndStable() {
        UUID a = new UUID(0L, 1L);
        UUID b = new UUID(0L, 2L);
        // Exactly one of a mutual pair leads — the other chases.
        assertTrue(leads(a, b));
        assertFalse(leads(b, a));
        // Deterministic, and a mob never leads over itself.
        assertTrue(leads(a, b));
        assertFalse(leads(a, a));
    }

    @Test
    void marchesTowardTheLovedCarriage() {
        assertEquals(1, marchDirectionToward(0, 3));    // loved ahead (higher index) → step up
        assertEquals(-1, marchDirectionToward(3, 0));   // loved behind (lower index) → step down
        assertEquals(0, marchDirectionToward(2, 2));    // same carriage → idle (march goals no-op)
        assertEquals(1, marchDirectionToward(-2, -1));  // monotonic across the signed carriage-0 origin
        assertEquals(-1, marchDirectionToward(1, -4));
    }
}
