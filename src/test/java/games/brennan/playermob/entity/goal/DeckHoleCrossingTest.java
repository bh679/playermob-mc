package games.brennan.playermob.entity.goal;

import games.brennan.playermob.compat.DeckHole;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeckHoleCrossingTest {

    private static DeckHole hole(int length, boolean roomToJump) {
        return new DeckHole(new BlockPos(20, 125, 3), 1, length, roomToJump);
    }

    @Test
    void skillSetsTheLongestJump() {
        int[] expected = {2, 2, 2, 2, 3, 3, 3, 4, 4, 4, 4};
        for (int skill = 0; skill <= 10; skill++) {
            assertEquals(expected[skill], DeckHoleCrossing.longestJump(skill), "skill " + skill);
        }
    }

    @Test
    void aLongerHoleIsBridged() {
        assertTrue(DeckHoleCrossing.canJump(10, hole(4, true)));
        assertFalse(DeckHoleCrossing.canJump(10, hole(5, true)));
        assertFalse(DeckHoleCrossing.canJump(5, hole(4, true)));
        assertTrue(DeckHoleCrossing.canJump(0, hole(2, true)));
    }

    @Test
    void nobodyJumpsUnderALowCeiling() {
        assertFalse(DeckHoleCrossing.canJump(10, hole(1, false)));
    }

    @Test
    void theLongestJumpReachesTheFloorBeyondAtASprint() {
        double x = 0.0;   // at the edge; the floor beyond starts at 4, and holds a mob 0.3 short of it
        for (int tick = 0; tick < DeckHoleCrossing.JUMP_TICKS; tick++) {
            x += DeckHoleCrossing.flightSpeed(4.5 - x, DeckHoleCrossing.JUMP_TICKS - tick);
        }
        assertEquals(4.5, x, 0.1);
    }

    @Test
    void aShortJumpDoesNotOvershoot() {
        assertEquals(1.5 / 12, DeckHoleCrossing.flightSpeed(1.5, 12), 1e-9);
        assertEquals(-GapLeap.SPRINT_SPEED, DeckHoleCrossing.flightSpeed(-9.0, 2), 1e-9);
        assertEquals(0.1, DeckHoleCrossing.flightSpeed(0.1, -3), 1e-9);
    }
}
