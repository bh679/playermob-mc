package games.brennan.playermob.entity.goal;

import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pure-geometry tests for {@link TrainRecoveryGoal#isAboard(AABB, double, double, double, double)}:
 * which positions mean "still on the train", so recovery must not start (or has succeeded).
 *
 * <p>Laid out like Dungeon Train: 37-block groups 0.4 apart along X, 7 wide, box floor at Y 78, deck
 * surface at 79, rails at about 77.</p>
 */
class RecoveryAboardTest {

    private static final AABB BACK = new AABB(0.0, 78.0, 0.0, 37.0, 85.0, 7.0);
    private static final AABB FRONT = new AABB(37.4, 78.0, 0.0, 74.4, 85.0, 7.0);
    private static final double DECK_Y = 79.0;
    private static final double RAIL_Y = 77.0625;
    private static final double MID_Z = 3.5;
    private static final double HALF_WIDTH = 0.3;

    private static boolean aboard(AABB box, double x, double y, double z) {
        return TrainRecoveryGoal.isAboard(box, x, y, z, HALF_WIDTH);
    }

    @Test
    void onTheDeckIsAboard() {
        assertTrue(aboard(BACK, 18.0, DECK_Y, MID_Z));
        assertTrue(aboard(BACK, 37.0, DECK_Y, MID_Z), "exactly on the end");
    }

    @Test
    void middleOfTheSeamIsAboardWhicheverGroupIsNearest() {
        assertTrue(aboard(BACK, 37.2, DECK_Y, MID_Z));
        assertTrue(aboard(FRONT, 37.2, DECK_Y, MID_Z));
    }

    @Test
    void everyPointAcrossTheSeamIsAboardOneOfTheGroups() {
        for (double x = 37.0; x <= 37.4; x += 0.01) {
            assertTrue(aboard(BACK, x, DECK_Y, MID_Z) || aboard(FRONT, x, DECK_Y, MID_Z), "x=" + x);
        }
    }

    @Test
    void feetPastTheEndAreNotAboard() {
        assertTrue(aboard(BACK, 37.29, DECK_Y, MID_Z), "feet still reach the deck");
        assertFalse(aboard(BACK, 37.31, DECK_Y, MID_Z), "nothing under the feet");
        assertFalse(aboard(BACK, -0.31, DECK_Y, MID_Z), "same at the other end");
    }

    @Test
    void middleOfAWideGapIsNotAboard() {
        AABB farGroup = new AABB(39.0, 78.0, 0.0, 76.0, 85.0, 7.0);
        assertFalse(aboard(BACK, 38.0, DECK_Y, MID_Z));
        assertFalse(aboard(farGroup, 38.0, DECK_Y, MID_Z));
    }

    @Test
    void onTheRailsIsNotAboard() {
        assertFalse(aboard(BACK, 37.2, RAIL_Y, MID_Z), "on the rails under the seam");
        assertFalse(aboard(FRONT, 37.2, RAIL_Y, MID_Z), "on the rails under the seam");
        assertFalse(aboard(BACK, 18.0, RAIL_Y, MID_Z), "on the rails under a carriage");
    }

    @Test
    void onABlockPlacedInTheSeamIsNotAboard() {
        assertFalse(aboard(BACK, 37.2, 78.0, MID_Z), "one block up from the bed, one below the deck");
    }

    @Test
    void besideTheDeckIsNotAboard() {
        assertFalse(aboard(BACK, 18.0, DECK_Y, 7.2), "towering up against the side");
        assertFalse(aboard(BACK, 18.0, DECK_Y, -0.2), "and the other side");
        assertFalse(aboard(BACK, 37.2, DECK_Y, 7.2), "beside the seam");
    }

    @Test
    void onlyAMobRecentlyOnTheTrainMayRecover() {
        assertTrue(TrainRecoveryGoal.mayRecover(0, true));
        assertTrue(TrainRecoveryGoal.mayRecover(200, true), "the last tick of the window");
        assertFalse(TrainRecoveryGoal.mayRecover(201, true), "too long ago");
        assertFalse(TrainRecoveryGoal.mayRecover(0, false), "mobs may not change blocks");
    }
}
