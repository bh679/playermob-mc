package games.brennan.playermob.compat;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Carriages drawn from above, one row per block across, seven wide with a wall down each side.
 * {@code .} floor, {@code o} no floor, {@code #} wall, {@code b} a block on the floor, {@code c} carpet,
 * {@code L} a low ceiling over a hole, {@code f} a fence.
 */
class DeckHoleFinderTest {

    private static final int FLOOR = 125;

    private static DeckHole find(int feetX, int feetZ, int dir, String... rows) {
        DeckHoleFinder.Cells cells = (x, y, z) -> {
            if (z < 0 || z >= rows.length || x < 0 || x >= rows[z].length()) {
                return 0.0;
            }
            char c = rows[z].charAt(x);
            int up = y - FLOOR;
            if (up == 0) {
                return c == 'o' || c == 'L' ? 0.0 : 1.0;
            }
            return switch (c) {
                case '#' -> 1.0;
                case 'b' -> up == 1 ? 1.0 : 0.0;
                case 'f' -> up == 1 ? 1.5 : 0.0;
                case 'c' -> up == 1 ? 0.0625 : 0.0;
                case 'L' -> up == 3 ? 1.0 : 0.0;
                default -> 0.0;
            };
        };
        return DeckHoleFinder.find(cells, new DeckHoleFinder.Deck(FLOOR, 0, rows[0].length() - 1, 0, rows.length - 1),
                new BlockPos(feetX, FLOOR + 1, feetZ), dir);
    }

    @Test
    void aWholeFloorHasNoHole() {
        assertNull(find(1, 2, 1, "##########", "..........", "..........", "##########"));
    }

    @Test
    void aHoleWithFloorBesideItIsWalkedRound() {
        assertNull(find(1, 1, 1, "##########", "...oooo...", "...oooo...", "..........", "##########"));
    }

    @Test
    void theBlastSeenOnTheLiveTrainIsCrossedWhereItIsShortest() {
        // Blocks 20 to 23 gone right across, and the middle three of 24. Marching down, from x 28 (9 here).
        String[] blast = {"##############", "..oooo........", "..ooooo.......", "..ooooo.......", "..ooooo.......",
                "..oooo........", "##############"};
        DeckHole hole = find(9, 3, -1, blast);
        assertNotNull(hole);
        assertEquals(4, hole.length());
        assertEquals(-1, hole.dir());
        assertEquals(5, hole.first().getX());
        assertEquals(FLOOR, hole.first().getY());
        assertTrue(hole.first().getZ() == 1 || hole.first().getZ() == 5);
        assertTrue(hole.roomToJump());
    }

    @Test
    void aHalfBuiltBridgeIsTheRowToFinish() {
        DeckHole hole = find(4, 2, 1, "############", "...ooooo....", "...ooooo....", ".....ooo....", "...ooooo....", "############");
        assertEquals(3, hole.length());
        assertEquals(3, hole.first().getZ());
        assertEquals(5, hole.first().getX());
    }

    @Test
    void aFinishedBridgeIsTheWayRound() {
        assertNull(find(1, 1, 1, "############", "...ooooo....", "............", "...ooooo....", "############"));
    }

    @Test
    void aHoleBehindIsNoneOfItsBusiness() {
        String[] rows = {"##############", "..ooo.........", "..ooo.........", "##############"};
        assertNull(find(9, 1, 1, rows));
        assertNotNull(find(9, 1, -1, rows));
    }

    @Test
    void aWayRoundOverFurnitureCounts() {
        assertNull(find(1, 1, 1, "##########", "...oooo...", "..bbbbb...", "##########"));
    }

    @Test
    void aFenceIsNoWayRound() {
        assertNotNull(find(1, 1, 1, "##########", "...oooo...", "...ffff...", "##########"));
    }

    @Test
    void carpetIsFloor() {
        assertNull(find(1, 1, 1, "##########", "...oooo...", "cccccccccc", "##########"));
        assertEquals(4, find(1, 1, 1, "##########", ".ccoooocc.", "##########").length());
    }

    @Test
    void aHoleThatEndsAtAWallOrTheEndOfTheCarriageHasNoWayOver() {
        assertNull(find(1, 1, 1, "##########", "...ooo####", "##########"));
        assertNull(find(1, 1, 1, "######", "...ooo", "######"));
    }

    @Test
    void aLowCeilingLeavesNoRoomToJump() {
        assertFalse(find(1, 1, 1, "##########", "...oLoo...", "##########").roomToJump());
    }

    @Test
    void aMobLeaningOverTheEdgeStillSeesIt() {
        DeckHole hole = find(3, 1, 1, "##########", "...ooo....", "##########");
        assertEquals(3, hole.first().getX());
        assertEquals(3, hole.length());
    }

    @Test
    void tooLongAHoleIsLeftAlone() {
        assertNull(find(1, 1, 1, "##############", "...ooooooooo..", "##############"));
    }

    @Test
    void distancesPastTheEdgeRunTheWayOver() {
        DeckHole up = new DeckHole(new BlockPos(20, FLOOR, 3), 1, 4, true);
        DeckHole down = new DeckHole(new BlockPos(23, FLOOR, 3), -1, 4, true);
        assertEquals(-0.5, up.pastEdge(19.5), 1e-9);
        assertEquals(-0.5, down.pastEdge(24.5), 1e-9);
        assertEquals(19.5, up.xPastEdge(-0.5), 1e-9);
        assertEquals(24.5, down.xPastEdge(-0.5), 1e-9);
        assertEquals(3.5, down.middleZ(), 1e-9);
        assertEquals(FLOOR + 1.0, down.feetY(), 1e-9);
    }
}
