package games.brennan.playermob.entity.goal;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where to look for stairs and ladders beside a raised track. The rest reads the world, so it is tested in game. */
class ClimbRouteFinderTest {

    private static AABB carriage(double minZ, double maxZ) {
        return new AABB(0.0, 78.0, minZ, 37.0, 85.0, maxZ);
    }

    @Test
    void theFirstColumnIsJustOffTheTrackHoweverTheBoxWobbles() {
        for (double wobble : new double[] {-0.0000002, 0.0, 0.0000002}) {
            AABB box = carriage(wobble, 7.0 + wobble);
            assertEquals(-1, ClimbRouteFinder.firstColumn(box, -1), "north, wobble=" + wobble);
            assertEquals(7, ClimbRouteFinder.firstColumn(box, 1), "south, wobble=" + wobble);
        }
    }

    @Test
    void nearerColumnsAreTriedFirst() {
        assertTrue(ClimbRouteFinder.columnCost(2, 0) < ClimbRouteFinder.columnCost(-9, 0), "along the track");
        assertTrue(ClimbRouteFinder.columnCost(5, 0) < ClimbRouteFinder.columnCost(5, 1), "out from the track");
        assertEquals(ClimbRouteFinder.columnCost(4, 1), ClimbRouteFinder.columnCost(-4, 1), "either way along it");
    }

    @Test
    void theTopStepBesideTheTrainWinsOverTheOneBehindIt() {
        // The last two steps of a spiral: only the one beside the train is in jumping reach of the deck.
        assertTrue(ClimbRouteFinder.columnCost(7, 0) < ClimbRouteFinder.columnCost(6, 1));
    }

    /** The carriage group here runs from x=0 to x=37. */
    @Test
    void theGapToTheTrainIsMeasuredFromItsNearerEnd() {
        AABB box = carriage(0.0, 7.0);
        assertEquals(0.0, ClimbRouteFinder.gapAlongTrack(new BlockPos(1, 79, -1), box), "beside its back end");
        assertEquals(0.0, ClimbRouteFinder.gapAlongTrack(new BlockPos(36, 79, -1), box), "beside its front end");
        assertEquals(3.5, ClimbRouteFinder.gapAlongTrack(new BlockPos(40, 79, -1), box), "ahead of it");
        assertEquals(3.5, ClimbRouteFinder.gapAlongTrack(new BlockPos(-4, 79, -1), box), "behind it");
    }

    @Test
    void stairsJustAheadOfALongCarriageGroupAreNear() {
        // Seen in game: the middle of this group is 28 blocks from the top, but its front only 10.
        AABB box = new AABB(7960.6, 78.0, 0.0, 7997.6, 85.0, 7.0);
        assertEquals(9.9, ClimbRouteFinder.gapAlongTrack(new BlockPos(8007, 79, -1), box), 1.0e-6);
    }
}
