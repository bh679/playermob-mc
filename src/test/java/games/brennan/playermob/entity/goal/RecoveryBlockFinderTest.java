package games.brennan.playermob.entity.goal;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a mob beside the track leaves alone when it breaks blocks to climb back with. */
class RecoveryBlockFinderTest {

    @Test
    void nothingOnTheStripTheTrainRunsAlongIsTaken() {
        for (double wobble : new double[] {-0.01, 0.0, 0.01}) {
            AABB train = new AABB(0.0, 78.0, wobble, 37.0, 85.0, 7.0 + wobble);
            assertFalse(RecoveryBlockFinder.isOnTrackStrip(new BlockPos(5, 76, -1), train));
            assertTrue(RecoveryBlockFinder.isOnTrackStrip(new BlockPos(5, 76, 0), train));
            assertTrue(RecoveryBlockFinder.isOnTrackStrip(new BlockPos(500, 60, 6), train), "far off, and under the track");
            assertFalse(RecoveryBlockFinder.isOnTrackStrip(new BlockPos(5, 76, 7), train));
        }
    }

    @Test
    void theGroundUnderAMobStaysAndABuildersTowerToo() {
        BlockPos feet = new BlockPos(10, 70, 10);
        RecoveryBlockFinder.Footing bystander = new RecoveryBlockFinder.Footing(feet, 0);
        assertTrue(bystander.covers(feet.below()));
        assertFalse(bystander.covers(feet), "what it stands in isn't footing");
        assertFalse(bystander.covers(feet.below().east()));
        RecoveryBlockFinder.Footing builder = new RecoveryBlockFinder.Footing(feet, 1);
        assertTrue(builder.covers(feet.below(5)), "the foot of its tower");
        assertTrue(builder.covers(feet.below().east().north()));
        assertFalse(builder.covers(feet.below().east(2)));
    }

    @Test
    void theMobDoesNotDigUpItsOwnWayToTheTrain() {
        AABB train = new AABB(0.0, 78.0, 0.0, 37.0, 85.0, 7.0);
        BlockPos north = new BlockPos(10, 75, -5);
        assertTrue(RecoveryBlockFinder.isOnTheWay(new BlockPos(10, 74, -2), north, train));
        assertFalse(RecoveryBlockFinder.isOnTheWay(new BlockPos(10, 74, -7), north, train), "behind it");
        assertFalse(RecoveryBlockFinder.isOnTheWay(new BlockPos(12, 74, -2), north, train), "to the side");
        assertFalse(RecoveryBlockFinder.isOnTheWay(new BlockPos(10, 75, -2), north, train), "a wall in the way may go");
        BlockPos south = new BlockPos(10, 75, 11);
        assertTrue(RecoveryBlockFinder.isOnTheWay(new BlockPos(10, 74, 8), south, train));
        assertFalse(RecoveryBlockFinder.isOnTheWay(new BlockPos(10, 74, 13), south, train));
    }
}
