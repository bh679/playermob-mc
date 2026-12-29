package games.brennan.playermob.entity;

import games.brennan.playermob.compat.TrainEnvironment.GroupBox;
import net.minecraft.world.phys.Vec3;

/**
 * The strip of cells that is on a Dungeon Train rather than beside or under it, in the coordinates
 * a route search uses. Along the train (X) it is open, so the next carriage group stays reachable.
 *
 * <p>The open end of a group is only three blocks wide, with track right below its sides. That
 * track is lower than the train's box, so the height limit covers it.</p>
 *
 * @param minY the level of the floor's own blocks: a mob stands above it, and in it only where something
 *             fills it (see {@link #isFloorLevel})
 * @param minZ first cell across the train
 * @param maxZ last cell across the train
 */
record DeckBand(int minY, int minZ, int maxZ) {

    /** Carriage blocks are stored in chunk-aligned plots, so two carriages' frames differ by this step. */
    private static final int PLOT_STEP = 16;
    /** A search starts in the mob's own cell or one beside it. */
    private static final int START_SLACK = 2;

    /**
     * The band for a search that starts at cell ({@code startY}, {@code startZ}).
     *
     * <p>Between two groups the search can use the other group's plot than the one {@code frame}
     * came from, so the band is moved by whole chunks to where the search really starts.</p>
     *
     * @param box   the group the mob rides, in world space
     * @param world the mob's position in world space
     * @param frame the same position in the block frame of its carriage
     * @return {@code null} if the search starts off the deck, where there is nothing to protect
     */
    static DeckBand forSearch(GroupBox box, Vec3 world, Vec3 frame, int startY, int startZ) {
        double shiftY;
        double shiftZ;
        if (Math.abs(startZ + 0.5 - world.z) <= START_SLACK) {
            shiftY = 0.0; // the search runs in world space
            shiftZ = 0.0;
        } else {
            shiftY = frame.y - world.y;
            shiftZ = frame.z - world.z
                + Math.round((startZ + 0.5 - frame.z) / PLOT_STEP) * (double) PLOT_STEP;
        }
        // Rounded: the box wobbles by a hair as the train moves.
        DeckBand band = new DeckBand((int) Math.round(box.minY() + shiftY),
            (int) Math.round(box.minZ() + shiftZ), (int) Math.round(box.maxZ() + shiftZ) - 1);
        return band.holds(startY, startZ) ? band : null;
    }

    /** Whether a mob standing in cell ({@code y}, {@code z}) is on the train. */
    boolean holds(int y, int z) {
        return y >= minY && z >= minZ && z <= maxZ;
    }

    /**
     * Whether cell height {@code y} is that of the floor's blocks. An empty cell there is a hole in the
     * floor: the track's rails under it make it look like somewhere to stand.
     */
    boolean isFloorLevel(int y) {
        return y == minY;
    }
}
