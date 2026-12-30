package games.brennan.playermob.compat;

import net.minecraft.core.BlockPos;

import java.util.function.IntPredicate;

/**
 * Finds a block in a carriage worth breaking to bridge a hole with. Pure, like {@link DeckHoleFinder}, and in
 * the carriage's own coordinates.
 *
 * <p>The floor and the roof are never taken. Nor is a wall at foot height, or a wall block with an opening
 * above or below it: either would leave a gap a mob could walk out of.</p>
 */
public final class BridgeBlockFinder {

    /** How far along the train to look, each way. */
    static final int LOOK_ALONG = 8;
    /** The highest block a mob on the floor gets at, in blocks above the floor. */
    static final int HIGHEST = 4;

    private BridgeBlockFinder() {}

    /** What the finder needs to know about a carriage's blocks. */
    public interface Cells {
        /** True if something in this cell stops a mob. */
        boolean isSolid(int x, int y, int z);

        /** How much the block here is wanted: lower is better, negative is not at all. */
        int rank(BlockPos pos);
    }

    /**
     * A carriage group to look through.
     *
     * @param roofY   the height of its roof blocks
     * @param endWall whether an X is a wall across the train, at either end of a carriage
     */
    public record Room(DeckHoleFinder.Deck deck, int roofY, IntPredicate endWall) {}

    /** A block to break, and the open cell beside it to break it from. */
    public record Source(BlockPos block, BlockPos beside) {}

    /**
     * The most wanted block near {@code feet}, the nearest of those equally wanted, or {@code null}.
     *
     * @param allowedX which part of the train may be used: not beyond the hole
     */
    public static Source find(Cells cells, Room room, BlockPos feet, IntPredicate allowedX) {
        DeckHoleFinder.Deck deck = room.deck;
        int top = Math.min(deck.floorY() + HIGHEST, room.roofY - 1);
        Source best = null;
        int bestRank = Integer.MAX_VALUE;
        double bestDistance = Double.MAX_VALUE;
        for (int x = Math.max(deck.minX(), feet.getX() - LOOK_ALONG); x <= Math.min(deck.maxX(), feet.getX() + LOOK_ALONG); x++) {
            if (!allowedX.test(x)) {
                continue;
            }
            for (int y = deck.floorY() + 1; y <= top; y++) {
                for (int z = deck.minZ(); z <= deck.maxZ(); z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    double distance = pos.distSqr(feet);
                    int rank = cells.isSolid(x, y, z) ? cells.rank(pos) : -1;
                    if (rank < 0 || rank > bestRank || (rank == bestRank && distance >= bestDistance)) {
                        continue;
                    }
                    BlockPos beside = mayTake(cells, room, pos) ? besideOf(cells, room, pos) : null;
                    if (beside != null) {
                        best = new Source(pos, beside);
                        bestRank = rank;
                        bestDistance = distance;
                    }
                }
            }
        }
        return best;
    }

    private static boolean mayTake(Cells cells, Room room, BlockPos pos) {
        boolean wall = room.endWall.test(pos.getX()) || isOutermost(cells, room, pos, -1) || isOutermost(cells, room, pos, 1);
        return !wall || (pos.getY() > room.deck.floorY() + 1
                && cells.isSolid(pos.getX(), pos.getY() - 1, pos.getZ())
                && cells.isSolid(pos.getX(), pos.getY() + 1, pos.getZ()));
    }

    /** Nothing stands between this cell and the side of the train: it is the wall, or fills a gap in it. */
    private static boolean isOutermost(Cells cells, Room room, BlockPos pos, int side) {
        for (int z = pos.getZ() + side; z >= room.deck.minZ() && z <= room.deck.maxZ(); z += side) {
            if (cells.isSolid(pos.getX(), pos.getY(), z)) {
                return false;
            }
        }
        return true;
    }

    /** An open cell indoors next to {@code pos}, or {@code null} if it is buried. */
    private static BlockPos besideOf(Cells cells, Room room, BlockPos pos) {
        BlockPos[] around = {pos.north(), pos.south(), pos.west(), pos.east(), pos.above()};
        for (BlockPos beside : around) {
            if (beside.getX() >= room.deck.minX() && beside.getX() <= room.deck.maxX()
                    && beside.getZ() >= room.deck.minZ() && beside.getZ() <= room.deck.maxZ()
                    && !cells.isSolid(beside.getX(), beside.getY(), beside.getZ())
                    && !isOutermost(cells, room, beside, -1) && !isOutermost(cells, room, beside, 1)) {
                return beside;
            }
        }
        return null;
    }
}
