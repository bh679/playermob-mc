package games.brennan.playermob.entity.goal;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Digging through a bank beside the train. The mob's feet are at y 79, z -3; the train's side is at z 0. */
class BankDigTest {

    private static final BlockPos FAR = new BlockPos(0, 79, -3);
    private static final BlockPos NEAR = new BlockPos(0, 79, -2);
    private static final Direction TO_TRAIN = Direction.SOUTH;

    /** Earth from y 79 up, {@code height} blocks, in the two columns beside the train. */
    private static Set<BlockPos> bank(int height) {
        Set<BlockPos> cells = new HashSet<>();
        for (int z = -2; z <= -1; z++) {
            for (int y = 0; y < height; y++) cells.add(new BlockPos(0, 79 + y, z));
        }
        return cells;
    }

    @Test
    void openGroundNeedsNoDigging() {
        assertNull(BankDig.beforeStep(FAR, TO_TRAIN, bank(0)::contains));
        assertNull(BankDig.beforeLeap(NEAR, TO_TRAIN, 1, bank(0)::contains));
    }

    @Test
    void aSingleBlockIsHoppedNotDug() {
        assertNull(BankDig.beforeStep(FAR, TO_TRAIN, bank(1)::contains));
        assertNull(BankDig.beforeLeap(NEAR, TO_TRAIN, 1, Set.of(new BlockPos(0, 79, -1))::contains));
    }

    @Test
    void aSingleBlockUnderARoofIsDug() {
        Set<BlockPos> cells = Set.of(FAR.south(), FAR.above(2));
        assertEquals(FAR.south(), BankDig.beforeStep(FAR, TO_TRAIN, cells::contains));
    }

    @Test
    void aTwoHighBankLosesItsTopAndIsThenHopped() {
        Set<BlockPos> cells = bank(2);
        assertEquals(FAR.south().above(), BankDig.beforeStep(FAR, TO_TRAIN, cells::contains));
        cells.remove(FAR.south().above());
        assertNull(BankDig.beforeStep(FAR, TO_TRAIN, cells::contains));
    }

    @Test
    void aTallBankIsDugRightThrough() {
        Set<BlockPos> cells = bank(6);
        for (BlockPos p; (p = BankDig.beforeStep(FAR, TO_TRAIN, cells::contains)) != null; ) assertTrue(cells.remove(p));
        assertTrue(!cells.contains(NEAR) && !cells.contains(NEAR.above()), "room to stand");
        for (BlockPos p; (p = BankDig.beforeLeap(NEAR, TO_TRAIN, 1, cells::contains)) != null; ) assertTrue(cells.remove(p));
        for (int up = 0; up <= 2; up++) {
            assertTrue(!cells.contains(NEAR.south().above(up)), "room to leap, " + up + " up");
        }
        assertTrue(!cells.contains(NEAR.above(2)), "head room to take off");
        assertEquals(12 - 6, cells.size(), "and no more than that");
    }

    @Test
    void besideTheTrainNothingIsInTheWay() {
        assertNull(BankDig.beforeLeap(NEAR.south(), TO_TRAIN, 0, bank(6)::contains));
    }

    @Test
    void measuresHowHighABankIs() {
        assertEquals(0, BankDig.height(FAR, TO_TRAIN, bank(0)::contains, 4));
        assertEquals(2, BankDig.height(FAR, TO_TRAIN, bank(2)::contains, 4));
        assertEquals(4, BankDig.height(FAR, TO_TRAIN, bank(9)::contains, 4));
    }
}
