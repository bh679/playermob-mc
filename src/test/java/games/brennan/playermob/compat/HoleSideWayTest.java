package games.brennan.playermob.compat;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.function.IntPredicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** One row of floor across the train, z 0 to 6: {@code #} floor, {@code .} hole, {@code X} can't be broken, {@code m} somebody on it. */
class HoleSideWayTest {

    private static HoleSideWay.Way find(String row, int z) {
        return find(row, z, at -> true);
    }

    private static HoleSideWay.Way find(String row, int z, IntPredicate hasGround) {
        return HoleSideWay.find((x, y, at) -> at < 0 || at > 6 || row.charAt(at) != '.',
                new DeckHoleFinder.Deck(0, 0, 36, 0, 6), new BlockPos(9, 0, z),
                p -> row.charAt(p.getZ()) != 'X', p -> row.charAt(p.getZ()) == 'm', hasGround);
    }

    @Test
    void theSideWithLessToClearIsChosen() {
        assertEquals(new BlockPos(9, 0, 1), find("##..###", 3).next());
        assertEquals(new BlockPos(9, 0, 5), find("###..##", 3).next());
    }

    @Test
    void clearingAsItGoesTheMobKeepsToTheSameSide() {
        assertEquals(new BlockPos(9, 0, 0), find("#...###", 2).next());
        assertEquals(new BlockPos(9, 0, 0), find("#...###", 1).next());
    }

    @Test
    void onceTheRowIsOpenItGoesOnPastTheSide() {
        HoleSideWay.Way way = find("....###", 1);
        assertNull(way.next());
        assertEquals(-2, way.toZ());
        assertEquals(8, find("###....", 5).toZ());
    }

    @Test
    void aBlockThatCannotBeBrokenBarsThatSide() {
        assertEquals(new BlockPos(9, 0, 4), find("X...###", 2).next());
        assertNull(find("X...##X", 2));
    }

    @Test
    void itNeverDropsOffWhereThereIsNoGround() {
        assertEquals(new BlockPos(9, 0, 5), find("##..###", 3, z -> z > 0).next().offset(0, 0, 1));
        assertNull(find("##..###", 3, z -> false));
    }

    @Test
    void theFloorIsNotDugAwayFromUnderSomebodyIfTheOtherSideWillDo() {
        assertEquals(new BlockPos(9, 0, 4), find("#m..###", 3).next());
    }
}
