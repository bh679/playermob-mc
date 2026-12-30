package games.brennan.playermob.entity.goal;

import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Finds somewhere beside the train with open sky to build a tower, for a mob that stands under
 * something: a flight of stairs, another mob's tower, or in a ladder, where a jump only climbs. Also for
 * a mob that shares its column with another, so that neither can place a block.
 */
final class BuildSpotFinder {

    /** How far along the track to look, either way (blocks). */
    private static final int SCAN_X = 12;
    /** How far above and below the mob's feet the ground may be (blocks). */
    private static final int SCAN_UP = 3;
    private static final int SCAN_DOWN = 5;
    /** Columns out from the track's side a tower may stand in and still be near enough to jump from. */
    private static final int BUILD_COLUMNS = 2;
    /** Full path searches allowed. */
    private static final int MAX_PATH_PROBES = 3;
    /** Head room above the feet: the two cells the mob fills are clear already. */
    private static final int BODY_HEIGHT = 2;

    private BuildSpotFinder() {}

    /** True if a tower from {@code feet} up to standing at {@code topY} would run into something. */
    static boolean isBlocked(ServerLevel level, BlockPos feet, int topY) {
        for (int y = feet.getY(); y < topY + BODY_HEIGHT; y++) {
            BlockPos pos = feet.atY(y);
            if (ClimbRouteFinder.isRung(level, pos)) return true;
            if (y >= feet.getY() + BODY_HEIGHT && ClimbRouteFinder.hasFooting(level, pos)
                    && !ClimbRouteFinder.isLeaves(level, pos)) {
                return true;
            }
        }
        return false;
    }

    /** True if somebody else stands in the column a tower from {@code spot} up to {@code topY} would fill. */
    private static boolean isTaken(ServerLevel level, PlayerMobEntity mob, BlockPos spot, int topY) {
        return !level.getEntities(mob, column(spot, topY), e -> e.blocksBuilding).isEmpty();
    }

    /** The space a tower from {@code spot} fills, with the mob on top of it. */
    static AABB column(BlockPos spot, int topY) {
        return new AABB(spot.getX(), spot.getY(), spot.getZ(),
                spot.getX() + 1.0, Math.max(spot.getY(), topY) + BODY_HEIGHT, spot.getZ() + 1.0);
    }

    /**
     * The nearest cell on the mob's side of {@code carriage} it can walk to and build up from, or {@code null}.
     * With {@code elsewhere}, never the column it is in already.
     */
    static BlockPos find(PlayerMobEntity mob, AABB carriage, int topY, boolean elsewhere) {
        if (!(mob.level() instanceof ServerLevel level)) return null;
        int side = mob.getZ() < (carriage.minZ + carriage.maxZ) / 2.0 ? -1 : 1;
        int first = ClimbRouteFinder.firstColumn(carriage, side);
        BlockPos feet = mob.blockPosition();
        List<BlockPos> spots = new ArrayList<>();
        for (int out = 0; out < BUILD_COLUMNS; out++) {
            for (int dx = -SCAN_X; dx <= SCAN_X; dx++) {
                BlockPos around = new BlockPos(feet.getX() + dx, feet.getY(), first + side * out);
                if (elsewhere && around.equals(feet)) continue;
                BlockPos spot = groundAt(level, around);
                if (spot != null && !isBlocked(level, spot, topY) && !isTaken(level, mob, spot, topY)) spots.add(spot);
            }
        }
        return spots.stream()
                .sorted(Comparator.comparingDouble(s -> s.distSqr(feet)))
                .limit(MAX_PATH_PROBES)
                .filter(s -> ClimbRouteFinder.pathTo(mob, s, 0) != null)
                .findFirst().orElse(null);
    }

    /** The highest cell to stand in near {@code around}'s height, or {@code null}. */
    private static BlockPos groundAt(ServerLevel level, BlockPos around) {
        for (int dy = SCAN_UP; dy >= -SCAN_DOWN; dy--) {
            BlockPos floor = around.above(dy).below();
            if (ClimbRouteFinder.hasFooting(level, floor) && !ClimbRouteFinder.isLeaves(level, floor)
                    && TrainRecoveryGoal.hasDryHeadroom(level, floor)) {
                return floor.above();
            }
        }
        return null;
    }
}
