package games.brennan.playermob.entity.goal;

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
}
