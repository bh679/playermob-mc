package games.brennan.playermob.compat;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.function.IntPredicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * A carriage from above, one row per block across. {@code #} wall to the roof, {@code .} open floor,
 * {@code w} a wall with a window at head height, {@code L} a log and {@code s} stone on the floor.
 * Walls are ranked 2 like stone; logs are ranked 0. The floor is y 0 and the roof y 6.
 */
class BridgeBlockFinderTest {

    private static BridgeBlockFinder.Source find(int feetX, int feetZ, boolean wallsUsable, IntPredicate allowed, String... rows) {
        BridgeBlockFinder.Cells cells = new BridgeBlockFinder.Cells() {
            private char at(int x, int z) {
                return rows[z].charAt(x);
            }

            @Override
            public boolean isSolid(int x, int y, int z) {
                if (y <= 0 || y >= 6) {
                    return true;
                }
                return switch (at(x, z)) {
                    case '#' -> true;
                    case 'w' -> y != 2;
                    case 'L', 's' -> y == 1;
                    default -> false;
                };
            }

            @Override
            public int rank(BlockPos pos) {
                return switch (at(pos.getX(), pos.getZ())) {
                    case 'L' -> 0;
                    case 's' -> 2;
                    default -> wallsUsable ? 2 : -1;
                };
            }
        };
        int last = rows[0].length() - 1;
        BridgeBlockFinder.Room room = new BridgeBlockFinder.Room(
                new DeckHoleFinder.Deck(0, 0, last, 0, rows.length - 1), 6, x -> x == 0 || x == last);
        return BridgeBlockFinder.find(cells, room, new BlockPos(feetX, 1, feetZ), allowed);
    }

    @Test
    void aLogFurtherOffBeatsStoneCloseBy() {
        assertEquals(new BlockPos(6, 1, 2), find(2, 2, true, x -> true, "########", "#.s....#", "#.....L#", "########").block());
    }

    @Test
    void theNearerOfTwoLogsIsTaken() {
        assertEquals(new BlockPos(3, 1, 1), find(1, 1, false, x -> true, "########", "#..L.L.#", "#......#", "########").block());
    }

    @Test
    void nothingBeyondTheHoleIsTaken() {
        assertNull(find(2, 2, false, x -> x < 5, "########", "#......#", "#.....L#", "########"));
    }

    @Test
    void aWallIsTakenAboveFootHeight() {
        assertEquals(2, find(3, 1, true, x -> true, "########", "#......#", "#......#", "########").block().getY());
    }

    @Test
    void aWallWithAnOpeningIsNotMadeTaller() {
        BridgeBlockFinder.Source source = find(3, 1, true, x -> x == 3, "########", "#......#", "#......#", "###w####");
        assertEquals(0, source.block().getZ());                       // the whole wall, not the one with the window
        source = find(3, 1, true, x -> x == 3, "###w####", "#......#", "#......#", "###w####");
        assertEquals(4, source.block().getY());                       // clear of the window, a whole block between
    }

    @Test
    void aBlockFillingAGapInTheWallStays() {
        assertNull(find(3, 1, false, x -> true, "###L####", "#......#", "#......#", "########"));
    }

    @Test
    void aBuriedBlockIsLeftAlone() {
        BridgeBlockFinder.Source source = find(1, 1, false, x -> true, "########", "#.LLL..#", "#.LLL..#", "########");
        assertEquals(new BlockPos(2, 1, 1), source.block());
        assertEquals(new BlockPos(1, 1, 1), source.beside());
    }
}
