package games.brennan.playermob.entity.goal;

import games.brennan.playermob.compat.DeckHole;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BridgeErrandTest {

    private static final DeckHole HOLE = new DeckHole(new BlockPos(20, 5, 3), -1, 4, true);

    @Test
    void theMobStopsToLookThenGoesBackThenOnAgain() {
        BridgeErrand errand = new BridgeErrand();
        assertEquals(-1, errand.marchDir(-1));
        errand.start(HOLE, 100);
        assertEquals(0, errand.marchDir(-1));
        assertEquals(-1, errand.facingDir(-1));
        errand.turnBack();
        assertEquals(1, errand.marchDir(-1));
        assertEquals(1, errand.facingDir(-1));
        errand.finish();
        assertEquals(-1, errand.marchDir(-1));
        assertEquals(-1, errand.facingDir(-1));
        assertTrue(errand.mayStart(101));
    }

    @Test
    void aFailedErrandIsNotTriedAgainAtOnce() {
        BridgeErrand errand = new BridgeErrand();
        errand.start(HOLE, 100);
        assertFalse(errand.mayStart(100));
        assertFalse(errand.isOutOfTime(100 + BridgeErrand.LONGEST_TICKS - 1));
        assertTrue(errand.isOutOfTime(100 + BridgeErrand.LONGEST_TICKS));
        errand.giveUp(3000);
        assertFalse(errand.mayStart(3000 + BridgeErrand.RETRY_TICKS - 1));
        assertTrue(errand.mayStart(3000 + BridgeErrand.RETRY_TICKS));
    }

    @Test
    void aHoleHalfFilledIsStillTheSameHole() {
        BridgeErrand errand = new BridgeErrand();
        assertFalse(errand.isFor(HOLE));
        errand.start(HOLE, 0);
        assertTrue(errand.isFor(new DeckHole(new BlockPos(18, 5, 3), -1, 2, true)));
        assertFalse(errand.isFor(new DeckHole(new BlockPos(18, 5, 3), 1, 2, true)));
        assertFalse(errand.isFor(new DeckHole(new BlockPos(60, 5, 3), -1, 4, true)));
    }
}
