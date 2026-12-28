package games.brennan.playermob.entity.goal;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Climbing out of a hole in the floor. Dungeon Train: track surface 77, box floor 78, deck surface 79. */
class DeckHoleEscapeTest {

    private static final double TRAIN_SPEED = 0.1;

    private static AABB carriage(double minY) {
        return new AABB(0.0, minY, 0.0, 37.0, 85.0, 7.0);
    }

    @Test
    void theTrackIsTooDeepToHopFromHoweverTheBoxWobbles() {
        for (double minY : new double[] {77.986, 77.99, 78.0, 78.01}) {
            assertFalse(DeckHoleEscape.isWithinHop(77.0, carriage(minY)), "on the track, minY=" + minY);
            assertTrue(DeckHoleEscape.isWithinHop(78.0, carriage(minY)), "on one block, minY=" + minY);
            assertTrue(DeckHoleEscape.isWithinHop(77.94, carriage(minY)), "sunk into the block, minY=" + minY);
        }
    }

    @Test
    void theMobJumpsFromFullTrackAndRailsButNotFromHalfSlabs() {
        assertTrue(DeckHoleEscape.canJumpOntoBlock(77.19, carriage(78.0)), "on a rail");
        assertTrue(DeckHoleEscape.canJumpOntoBlock(76.94, carriage(78.0)), "sunk into the track");
        assertFalse(DeckHoleEscape.canJumpOntoBlock(76.5, carriage(78.0)), "on a half-slab");
    }

    @Test
    void theBlockGoesOnTheTrackHoweverTheBoxWobbles() {
        for (double minY : new double[] {77.986, 78.0, 78.00004}) {
            assertEquals(new BlockPos(100, 77, 3),
                    DeckHoleEscape.landingCell(new Vec3(100.5, 78.2, 3.5), carriage(minY), 0.0), "minY=" + minY);
        }
    }

    @Test
    void theBlockGoesWhereTheTrainWillHaveCarriedTheMob() {
        Vec3 nearTheEdge = new Vec3(100.8, 78.2, 3.5);
        assertEquals(101, DeckHoleEscape.landingCell(nearTheEdge, carriage(78.0), TRAIN_SPEED).getX());
        assertEquals(100, DeckHoleEscape.landingCell(nearTheEdge, carriage(78.0), -TRAIN_SPEED).getX());
    }

    @Test
    void theShuffleIsCappedAndNeverOvershoots() {
        assertEquals(0.0, DeckHoleEscape.shuffleSpeed(0.0));
        assertTrue(DeckHoleEscape.shuffleSpeed(3.0) < 0.2);
        assertTrue(DeckHoleEscape.shuffleSpeed(0.1) <= 0.1);
        assertEquals(-DeckHoleEscape.shuffleSpeed(0.5), DeckHoleEscape.shuffleSpeed(-0.5));
    }

    @Test
    void theMobStaysWithTheRowItChoseUntilItHasHadLongEnough() {
        assertFalse(DeckHoleEscape.keepsRow(Double.NaN, 0), "none chosen yet");
        assertTrue(DeckHoleEscape.keepsRow(3.5, 1));
        assertFalse(DeckHoleEscape.keepsRow(3.5, DeckHoleEscape.ROW_TICKS + 1));
    }

    @Test
    void aLateBlockGoesNearerBecauseTheMobLandsSooner() {
        assertEquals(101, DeckHoleEscape.landingCell(new Vec3(100.8, 78.25, 3.5), carriage(78.0), TRAIN_SPEED).getX());
        assertEquals(100, DeckHoleEscape.landingCell(new Vec3(100.8, 78.02, 3.5), carriage(78.0), TRAIN_SPEED).getX());
    }

    @Test
    void heldUpOnlyWhenNoNearerOnEitherAxisWithSomeWayToGo() {
        assertTrue(DeckHoleEscape.isHeldUp(-0.42, 0.8, -0.42, 0.8));
        assertFalse(DeckHoleEscape.isHeldUp(-0.30, 0.8, -0.42, 0.8), "moving along");
        assertFalse(DeckHoleEscape.isHeldUp(-0.42, 0.7, -0.42, 0.8), "moving across");
        assertFalse(DeckHoleEscape.isHeldUp(0.05, 0.1, 0.05, 0.1), "arrived");
        assertFalse(DeckHoleEscape.isHeldUp(-0.42, 0.8, Double.NaN, Double.NaN), "first tick");
    }

    /** A vanilla jump off the track: the block fits for the stated ticks from the top on, so later rolls miss. */
    @Test
    void theBlockFitsUnderAJumpForThePlacingWindow() {
        for (double trackY : new double[] {77.0, 77.1875}) {
            double y = trackY;
            double vy = GapLeap.LAUNCH_UP;
            int fits = 0;
            for (int tick = 0; tick < 12; tick++) {
                y += vy;
                vy = (vy - 0.08) * 0.98;
                if (DeckHoleEscape.isPastTop(vy) && y >= 78.0) {
                    fits++;
                }
            }
            assertEquals(DeckHoleEscape.PLACE_WINDOW_TICKS, fits, "from y " + trackY);
        }
        assertTrue(DeckHoleEscape.MAX_LATE_TICKS >= DeckHoleEscape.PLACE_WINDOW_TICKS, "some rolls miss");
    }
}
