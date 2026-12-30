package games.brennan.playermob.compat;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import java.util.function.IntPredicate;
import java.util.function.Predicate;

/**
 * Finds a block in a carriage worth breaking to bridge a hole with. Pure, like {@link DeckHoleFinder}, and in
 * the carriage's own coordinates.
 *
 * <p>The roof is never taken, and the floor only by a mob already down in a hole in it. Nor is a wall at foot height, or a wall block with an opening
 * above or below it: either would leave a gap a mob could walk out of.</p>
 */
public final class BridgeBlockFinder {

    /** How far along the train to look, each way. */
    static final int LOOK_ALONG = 8;
    /** The highest block a mob on the floor gets at, in blocks above the floor. */
    static final int HIGHEST = 4;

    /** Blocks each way to look from down in a hole. */
    private static final int HOLE_REACH = 4;
    /** Added to a floor block's rank, to put it behind everything else. */
    private static final int FLOOR_COST = 100;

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

    /**
     * The most wanted block for a mob down in a hole in the floor, or {@code null}. The floor round the hole
     * is only taken if nothing else is in reach: it makes the hole bigger.
     *
     * @param eye     where the mob looks from
     * @param inReach whether the mob gets at a block from there
     * @param clear   whether nobody stands on a floor block
     */
    public static BlockPos findFromHole(Cells cells, Room room, BlockPos eye, Predicate<BlockPos> inReach, Predicate<BlockPos> clear) {
        DeckHoleFinder.Deck deck = room.deck;
        int top = Math.min(deck.floorY() + HIGHEST, room.roofY - 1);
        BlockPos best = null;
        int bestCost = Integer.MAX_VALUE;
        double bestDistance = Double.MAX_VALUE;
        for (int x = Math.max(deck.minX(), eye.getX() - HOLE_REACH); x <= Math.min(deck.maxX(), eye.getX() + HOLE_REACH); x++) {
            for (int y = deck.floorY(); y <= top; y++) {
                for (int z = Math.max(deck.minZ(), eye.getZ() - HOLE_REACH); z <= Math.min(deck.maxZ(), eye.getZ() + HOLE_REACH); z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    boolean floor = y == deck.floorY();
                    int rank = cells.isSolid(x, y, z) ? cells.rank(pos) : -1;
                    int cost = floor ? rank + FLOOR_COST : rank;
                    double distance = pos.distSqr(eye);
                    if (rank < 0 || cost > bestCost || (cost == bestCost && distance >= bestDistance)
                            || !(floor ? mayOpenFloor(cells, deck, pos) && clear.test(pos) : mayTake(cells, room, pos))
                            || !inReach.test(pos)) {
                        continue;
                    }
                    best = pos;
                    bestCost = cost;
                    bestDistance = distance;
                }
            }
        }
        return best;
    }

    /**
     * True for a floor block at the edge of a hole that the train can spare: nothing stands on it, it is not
     * along the outside of the train, and there is floor to climb out onto beyond it.
     */
    private static boolean mayOpenFloor(Cells cells, DeckHoleFinder.Deck deck, BlockPos pos) {
        if (pos.getX() <= deck.minX() || pos.getX() >= deck.maxX() || pos.getZ() <= deck.minZ() || pos.getZ() >= deck.maxZ()
                || cells.isSolid(pos.getX(), pos.getY() + 1, pos.getZ())) {
            return false;
        }
        for (Direction away : Direction.Plane.HORIZONTAL) {
            BlockPos hole = pos.relative(away.getOpposite());
            BlockPos beyond = pos.relative(away);
            if (!cells.isSolid(hole.getX(), hole.getY(), hole.getZ()) && isOpenFloor(cells, beyond)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isOpenFloor(Cells cells, BlockPos floor) {
        return cells.isSolid(floor.getX(), floor.getY(), floor.getZ())
                && !cells.isSolid(floor.getX(), floor.getY() + 1, floor.getZ())
                && !cells.isSolid(floor.getX(), floor.getY() + 2, floor.getZ());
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
