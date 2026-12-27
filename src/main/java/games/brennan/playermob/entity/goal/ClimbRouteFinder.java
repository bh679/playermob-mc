package games.brennan.playermob.entity.goal;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Finds an existing way up to a raised track, a ladder or a flight of stairs, for a mob that fell off
 * the train; {@link TrainRecoveryGoal} does the climbing.
 *
 * <p>Dungeon Train stamps one about every 100 blocks where the track stands on pillars, on alternating
 * sides, in the three columns next to the track. Its top row is level with the deck's floor, so a mob
 * on top of it stands exactly as high as one on the deck.</p>
 *
 * <p>Ladders are found by their blocks, because the pathfinder cannot see them. Stairs are found by
 * asking the pathfinder for a way to each likely top. That is dear, so only a few tops are tried, and
 * callers must not search every tick.</p>
 */
final class ClimbRouteFinder {

    /** How far along the track to look, either way. Beyond this the train is gone before the mob arrives. */
    static final int SCAN_X = 24;
    /** How many columns out from the track's side to look: the width of Dungeon Train's stairs. */
    static final int SCAN_OUT = 3;
    /** Rungs a ladder needs to count as a way up. */
    private static final int MIN_RUNGS = 3;
    /** Farthest down a ladder is followed. */
    private static final int MAX_RUNGS = 64;
    /** Full path searches allowed per side for each kind of route. */
    private static final int MAX_PATH_PROBES = 3;
    /**
     * Longest walk (blocks) to consider. The mob's own follow range is 32, and a spiral uses about two
     * and a half blocks of walking per block of height, so that ran out partway up an ordinary pillar.
     */
    private static final int MAX_WALK = 96;
    /** Lets the search visit enough of a tall spiral: the straight-line guess leads it astray below it. */
    private static final float SEARCH_EFFORT = 4.0F;
    /** Tops this close along the track belong to the same flight; one failed probe rules out them all. */
    private static final int SAME_FLIGHT_X = 3;
    /** Cost per column out: the nearer the top is to the train, the easier the jump. */
    private static final int OUT_COST = 4;

    /**
     * A way up. {@code base} is the cell a mob enters a ladder by (unused for stairs); {@code top} is the
     * highest rung to climb to, or the cell to stand in at the top of the stairs.
     */
    record ClimbRoute(BlockPos base, BlockPos top, boolean ladder) { }

    private ClimbRouteFinder() {}

    /** The best way up for {@code mob} beside {@code carriage}, or {@code null}. The mob's own side comes first. */
    static ClimbRoute find(Mob mob, AABB carriage) {
        if (!(mob.level() instanceof ServerLevel level)) return null;
        int near = Math.abs(mob.getZ() - carriage.minZ) <= Math.abs(mob.getZ() - carriage.maxZ) ? -1 : 1;
        ClimbRoute route = findOnSide(level, mob, carriage, near);
        return route != null ? route : findOnSide(level, mob, carriage, -near);
    }

    private static ClimbRoute findOnSide(ServerLevel level, Mob mob, AABB carriage, int side) {
        int feetY = mob.blockPosition().getY();
        int deckFeetY = BoardingLeap.deckFeetY(carriage);
        if (!BoardingLeap.leadsUp(feetY, deckFeetY)) return null;   // already up here
        ClimbRoute ladder = findLadder(level, mob, carriage, side, deckFeetY);
        if (ladder != null) return ladder;
        ClimbRoute stairs = findStairs(level, mob, carriage, side, deckFeetY);
        if (stairs != null || !BoardingLeap.leadsUp(feetY, deckFeetY - 1)) return stairs;
        // Stairs built level with the rails end one block short; the mob builds the last step.
        return findStairs(level, mob, carriage, side, deckFeetY - 1);
    }

    /** First column off the track on {@code side}. Rounded: a face at -0.0000002 is column 0, not -1. */
    static int firstColumn(AABB carriage, int side) {
        return side < 0 ? (int) Math.round(carriage.minZ) - 1 : (int) Math.round(carriage.maxZ);
    }

    // ---- Ladders ------------------------------------------------------------

    private static ClimbRoute findLadder(ServerLevel level, Mob mob, AABB carriage, int side, int deckFeetY) {
        List<ClimbRoute> found = new ArrayList<>();
        for (BlockPos column : columns(mob, carriage, side, deckFeetY - 1)) {
            ClimbRoute ladder = ladderAt(level, column);
            if (ladder != null) found.add(ladder);
        }
        return found.stream()
                .sorted(Comparator.comparingDouble(r -> r.base().distSqr(mob.blockPosition())))
                .limit(MAX_PATH_PROBES)
                .filter(r -> pathTo(mob, r.base(), 1) != null)
                .findFirst().orElse(null);
    }

    /**
     * The ladder whose rung at {@code topRung} lifts a mob level with the deck, or {@code null}. The way in
     * is its lowest rung, or the ground a block below it.
     */
    private static ClimbRoute ladderAt(ServerLevel level, BlockPos topRung) {
        int rungs = 0;
        while (rungs < MAX_RUNGS && isRung(level, topRung.below(rungs))) rungs++;
        if (rungs < MIN_RUNGS) return null;
        BlockPos lowest = topRung.below(rungs - 1);
        for (BlockPos entry : new BlockPos[] {lowest, lowest.below()}) {
            if (hasFooting(level, entry.below())) return new ClimbRoute(entry, topRung, true);
        }
        return null;
    }

    private static boolean isRung(ServerLevel level, BlockPos pos) {
        BlockState state = TrainRecoveryGoal.loadedState(level, pos);
        return state != null && state.is(BlockTags.CLIMBABLE);
    }

    // ---- Stairs -------------------------------------------------------------

    private static ClimbRoute findStairs(ServerLevel level, Mob mob, AABB carriage, int side, int topFeetY) {
        List<BlockPos> tops = columns(mob, carriage, side, topFeetY).stream()
                .filter(p -> hasFooting(level, p.below()) && TrainRecoveryGoal.hasDryHeadroom(level, p.below()))
                .toList();
        List<BlockPos> tried = new ArrayList<>();
        for (BlockPos top : tops) {
            if (tried.size() >= MAX_PATH_PROBES) break;
            if (tried.stream().anyMatch(t -> Math.abs(t.getX() - top.getX()) <= SAME_FLIGHT_X)) continue;
            tried.add(top);
            if (pathTo(mob, top, 0) != null) return new ClimbRoute(mob.blockPosition(), top, false);
        }
        return null;
    }

    private static boolean hasFooting(ServerLevel level, BlockPos pos) {
        BlockState state = TrainRecoveryGoal.loadedState(level, pos);
        return state != null && !state.getCollisionShape(level, pos).isEmpty();
    }

    // ---- Shared -------------------------------------------------------------

    /** Every cell at height {@code y} in the strip beside the track, cheapest to reach first. */
    private static List<BlockPos> columns(Mob mob, AABB carriage, int side, int y) {
        int first = firstColumn(carriage, side);
        int mobX = mob.blockPosition().getX();
        List<BlockPos> cells = new ArrayList<>();
        for (int out = 0; out < SCAN_OUT; out++) {
            for (int dx = -SCAN_X; dx <= SCAN_X; dx++) {
                cells.add(new BlockPos(mobX + dx, y, first + side * out));
            }
        }
        cells.sort(Comparator.comparingInt(p -> columnCost(p.getX() - mobX, Math.abs(p.getZ() - first))));
        return cells;
    }

    /** Order in which columns are tried: near the mob along the track, and near the track. */
    static int columnCost(int dx, int out) {
        return Math.abs(dx) + out * OUT_COST;
    }

    /** A complete path to within {@code accuracy} of {@code goal}, however long the climb, or {@code null}. */
    static Path pathTo(Mob mob, BlockPos goal, int accuracy) {
        PathNavigation navigation = mob.getNavigation();
        navigation.setMaxVisitedNodesMultiplier(SEARCH_EFFORT);
        try {
            // Unlike the two-argument form, this one takes a range and does not move the goal to the ground.
            Path path = navigation.createPath(goal, accuracy, MAX_WALK);
            return path != null && path.canReach() ? path : null;
        } finally {
            navigation.resetMaxVisitedNodesMultiplier();
        }
    }
}
