package games.brennan.playermob.compat;

import net.minecraft.core.BlockPos;

import java.util.function.IntPredicate;
import java.util.function.Predicate;

/**
 * The way out of a hole in a carriage's floor under the side of the train: along one row of floor blocks, which
 * a mob on the track clears in passing. Its feet are a block below the floor, so nothing above has to go. Pure,
 * like {@link DeckHoleFinder}, and in the carriage's own coordinates.
 */
public final class HoleSideWay {

    /** How many blocks of clearing it is worth not to dig the floor away from under somebody. */
    private static final int SOMEBODY_COST = 5;

    /** This many blocks beyond the edge of the floor the mob is out from under the train. */
    private static final int BESIDE = 2;

    private HoleSideWay() {}

    /** Whether something in this cell stops a mob. */
    @FunctionalInterface
    public interface Solid {
        boolean test(int x, int y, int z);
    }

    /**
     * @param next the first floor block to clear, or {@code null} if the row is open
     * @param toZ  the cell to make for: beyond the side once the row is open
     */
    public record Way(BlockPos next, int toZ) {}

    /**
     * The side with less to clear, the nearer of equals, or {@code null} if both are barred.
     *
     * @param feet     the mob's column, at floor height
     * @param occupied whether somebody else stands on a floor block
     * @param hasGround whether there is ground to come down on in the row at this z, beside the train
     */
    public static Way find(Solid solid, DeckHoleFinder.Deck deck, BlockPos feet, Predicate<BlockPos> mayBreak,
                           Predicate<BlockPos> occupied, IntPredicate hasGround) {
        Way best = null;
        int bestCost = Integer.MAX_VALUE;
        for (int side : new int[] {-1, 1}) {
            int edge = side < 0 ? deck.minZ() : deck.maxZ();
            if (!hasGround.test(edge + BESIDE * side)) {
                continue;
            }
            BlockPos next = null;
            int cost = 0;
            for (int z = feet.getZ(); cost >= 0 && z * side <= edge * side; z += side) {
                BlockPos pos = new BlockPos(feet.getX(), feet.getY(), z);
                if (!solid.test(pos.getX(), pos.getY(), z)) {
                    continue;
                }
                next = next == null ? pos : next;
                cost = !mayBreak.test(pos) ? -1 : cost + (occupied.test(pos) ? SOMEBODY_COST : 1);
            }
            if (cost < 0) {
                continue;
            }
            int total = cost * (deck.maxZ() - deck.minZ() + 1) + Math.abs(edge - feet.getZ());   // the distance only settles a tie
            if (total < bestCost) {
                bestCost = total;
                best = new Way(next, next == null ? edge + BESIDE * side : next.getZ());
            }
        }
        return best;
    }
}
