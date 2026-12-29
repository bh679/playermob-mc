package games.brennan.playermob.entity.goal;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import java.util.function.Predicate;

/**
 * Getting through a bank of earth between a fallen mob and the train. These are only the rules: which block
 * is next in the way. {@link TrainRecoveryGoal} does the digging, or climbs over what it can't dig.
 */
final class BankDig {

    /** The tallest bank (blocks above the mob's feet) worth building over when it can't be dug. */
    static final int MAX_CLIMB_OVER = 3;

    private BankDig() {}

    /**
     * The block to dig so a mob standing at {@code feet} can take one step {@code toward} the train, or
     * {@code null} if it can already walk or hop there. From the top down, so sand falls in only once.
     */
    static BlockPos beforeStep(BlockPos feet, Direction toward, Predicate<BlockPos> solid) {
        BlockPos next = feet.relative(toward);
        if (solid.test(next.above())) return next.above();
        if (!solid.test(next)) return null;
        boolean canHop = !solid.test(next.above(2)) && !solid.test(feet.above(2));
        return canHop ? null : next;
    }

    /**
     * The block to dig so a mob standing at {@code feet} can leap over the {@code columns} between it and the
     * train, or {@code null} if nothing is in the way. A leap rises a block, so it needs one more block of
     * head room than a step; it clears a single block, unless there is a roof close above that.
     */
    static BlockPos beforeLeap(BlockPos feet, Direction toward, int columns, Predicate<BlockPos> solid) {
        if (columns > 0 && solid.test(feet.above(2))) return feet.above(2);
        for (int i = 1; i <= columns; i++) {
            BlockPos column = feet.relative(toward, i);
            if (solid.test(column.above(2))) return column.above(2);
            if (solid.test(column.above())) return column.above();
            if (solid.test(column) && solid.test(column.above(3))) return column;
        }
        return null;
    }

    /** How many blocks above {@code feet} the bank one step {@code toward} the train reaches, up to {@code max}. */
    static int height(BlockPos feet, Direction toward, Predicate<BlockPos> solid, int max) {
        BlockPos next = feet.relative(toward);
        for (int h = max; h > 0; h--) {
            if (solid.test(next.above(h - 1))) return h;
        }
        return 0;
    }
}
