package games.brennan.playermob.entity.goal;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The space a tower needs. Dungeon Train: a tower tops out at y 80. */
class BuildSpotFinderTest {

    private static final int TOP_Y = 80;
    private static final AABB COLUMN = BuildSpotFinder.column(new BlockPos(10, 77, -2), TOP_Y);

    private static AABB mobAt(double x, double y) {
        return new AABB(x - 0.3, y, -1.8, x + 0.3, y + 1.8, -1.2);
    }

    @Test
    void aMobInTheColumnIsInTheWayAtAnyHeight() {
        assertTrue(COLUMN.intersects(mobAt(10.5, 77)));
        assertTrue(COLUMN.intersects(mobAt(10.5, 80)), "on top of its own tower");
    }

    @Test
    void aShoulderOverTheEdgeIsInTheWay() {
        assertTrue(COLUMN.intersects(mobAt(11.1, 79)));
        assertFalse(COLUMN.intersects(mobAt(11.5, 79)), "in the middle of the next column");
    }

    @Test
    void groundAboveTheTowersTopStillNeedsRoomToStand() {
        assertTrue(BuildSpotFinder.column(new BlockPos(10, 82, -2), TOP_Y).intersects(mobAt(10.5, 82)));
    }
}
