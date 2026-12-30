package games.brennan.playermob.compat;

import net.minecraft.core.BlockPos;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

/**
 * Finds a hole in a carriage's floor that a mob can't walk round. Pure: it sees the carriage only through
 * {@link Cells}, in the carriage's own coordinates.
 */
public final class DeckHoleFinder {

    /** Cells ahead of the mob in which a hole's near edge is looked for. */
    static final int LOOK_AHEAD = 8;
    /** Longest hole worth crossing. */
    static final int MAX_LENGTH = 8;
    /** Cells behind the mob a way round may use. */
    private static final int LOOK_BEHIND = 4;
    /** Far enough to see that the floor past the longest hole can be reached some other way. */
    private static final int WALK_AHEAD = LOOK_AHEAD + MAX_LENGTH + 4;
    /** How far above the floor a way round may climb, over furniture. */
    private static final int MAX_CLIMB = 3;
    /** A mob steps over anything this low without noticing: carpet, a plate, a slab. */
    private static final double LOW = 0.5;

    private DeckHoleFinder() {}

    /** What the finder needs to know about a carriage's blocks. */
    @FunctionalInterface
    public interface Cells {
        /** Height of what is solid in this cell: 0 for nothing, 1 for a full block, more for a fence. */
        double height(int x, int y, int z);
    }

    /** The carriage's extent: the height of its floor blocks, and its first and last cells each way. */
    public record Deck(int floorY, int minX, int maxX, int minZ, int maxZ) {}

    /**
     * The shortest way over a hole that bars the way, or {@code null}.
     *
     * @param feet the cell the mob stands in
     * @param dir  {@code -1} or {@code +1} along X
     */
    public static DeckHole find(Cells cells, Deck deck, BlockPos feet, int dir) {
        if (!hasHoleAhead(cells, deck, feet, dir)) {
            return null;   // nearly always; the rest is worth its cost only at a hole
        }
        Set<BlockPos> reachable = reachable(cells, deck, feet, dir);
        DeckHole best = null;
        for (int z = deck.minZ; z <= deck.maxZ; z++) {
            for (int ahead = -1; ahead <= LOOK_AHEAD; ahead++) {   // -1: the mob may lean out over the hole
                int edgeX = feet.getX() + ahead * dir;
                if (!reachable.contains(new BlockPos(edgeX, deck.floorY + 1, z))) {
                    continue;
                }
                DeckHole hole = holeFrom(cells, deck, edgeX + dir, z, dir, reachable);
                if (hole != null && (best == null || isBetter(hole, best, feet))) {
                    best = hole;
                }
            }
        }
        return best;
    }

    private static boolean isBetter(DeckHole a, DeckHole b, BlockPos feet) {
        if (a.length() != b.length()) {
            return a.length() < b.length();
        }
        return Math.abs(a.first().getZ() - feet.getZ()) < Math.abs(b.first().getZ() - feet.getZ());
    }

    private static boolean hasHoleAhead(Cells cells, Deck deck, BlockPos feet, int dir) {
        for (int ahead = 0; ahead <= LOOK_AHEAD + 1; ahead++) {
            int x = feet.getX() + ahead * dir;
            for (int z = deck.minZ; z <= deck.maxZ; z++) {
                if (isOpen(cells, deck, x, z)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** The hole whose first missing block is at {@code (x, z)}, if there is floor beyond that can't be walked to. */
    private static DeckHole holeFrom(Cells cells, Deck deck, int x, int z, int dir, Set<BlockPos> reachable) {
        boolean roomToJump = isClear(cells, x - dir, deck.floorY + 3, z);
        for (int length = 0; length <= MAX_LENGTH; length++) {
            int at = x + length * dir;
            BlockPos feet = new BlockPos(at, deck.floorY + 1, z);
            if (canStand(cells, deck, feet)) {
                return length == 0 || reachable.contains(feet) ? null
                        : new DeckHole(new BlockPos(x, deck.floorY, z), dir, length,
                                roomToJump && isClear(cells, at, deck.floorY + 3, z));
            }
            if (!isOpen(cells, deck, at, z)) {
                return null;   // a wall, or the end of the carriage
            }
            roomToJump &= isClear(cells, at, deck.floorY + 3, z);
        }
        return null;
    }

    /** No floor here, and room for a mob to pass over. */
    private static boolean isOpen(Cells cells, Deck deck, int x, int z) {
        return isInside(deck, x, z) && cells.height(x, deck.floorY, z) <= 0.0
                && isClear(cells, x, deck.floorY + 1, z) && isClear(cells, x, deck.floorY + 2, z);
    }

    private static boolean isInside(Deck deck, int x, int z) {
        return x >= deck.minX && x <= deck.maxX && z >= deck.minZ && z <= deck.maxZ;
    }

    private static boolean isClear(Cells cells, int x, int y, int z) {
        return cells.height(x, y, z) <= LOW;
    }

    private static boolean canStand(Cells cells, Deck deck, BlockPos feet) {
        if (!isInside(deck, feet.getX(), feet.getZ())) {
            return false;
        }
        double under = cells.height(feet.getX(), feet.getY() - 1, feet.getZ());
        double least = feet.getY() == deck.floorY + 1 ? 0.0 : LOW;   // one stands in carpet, not on it
        return under > least && under <= 1.0 && isClear(cells, feet.getX(), feet.getY(), feet.getZ())
                && isClear(cells, feet.getX(), feet.getY() + 1, feet.getZ());
    }

    /** Every cell the mob can walk to without crossing the hole, up and down furniture included. */
    private static Set<BlockPos> reachable(Cells cells, Deck deck, BlockPos feet, int dir) {
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> open = new ArrayDeque<>();
        for (int y = Math.min(feet.getY(), deck.floorY + 1 + MAX_CLIMB); y > deck.floorY && open.isEmpty(); y--) {
            startAt(cells, deck, feet.atY(y), dir, seen, open);
        }
        while (!open.isEmpty()) {
            BlockPos from = open.poll();
            for (int side = 0; side < 4; side++) {
                BlockPos beside = from.offset(side == 0 ? 1 : side == 1 ? -1 : 0, 0, side == 2 ? 1 : side == 3 ? -1 : 0);
                int ahead = (beside.getX() - feet.getX()) * dir;
                if (ahead < -LOOK_BEHIND || ahead > WALK_AHEAD) {
                    continue;
                }
                int top = Math.min(from.getY() + 1, deck.floorY + 1 + MAX_CLIMB);
                for (int y = top; y > deck.floorY; y--) {
                    BlockPos to = beside.atY(y);
                    if (canStand(cells, deck, to)) {
                        if (seen.add(to)) {
                            open.add(to);
                        }
                        break;
                    }
                }
            }
        }
        return seen;
    }

    /** The mob's own cell; when its middle is already over the hole, the floor it still stands on is beside that. */
    private static void startAt(Cells cells, Deck deck, BlockPos feet, int dir, Set<BlockPos> seen, ArrayDeque<BlockPos> open) {
        for (BlockPos start : new BlockPos[] {feet, feet.offset(-dir, 0, 0), feet.offset(0, 0, 1), feet.offset(0, 0, -1)}) {
            if (canStand(cells, deck, start)) {
                seen.add(start);
                open.add(start);
                return;
            }
        }
    }
}
