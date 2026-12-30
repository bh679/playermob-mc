package games.brennan.playermob.entity.goal;

import games.brennan.playermob.compat.PlayerMobContainerHooks;
import games.brennan.playermob.entity.BlockSourcePolicy;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Finds the block beside the track that a mob which fell off the train breaks next, to climb back with. The
 * order is {@link BridgeBlockPriority#rankBeside}; of equally wanted blocks it takes the nearest.
 *
 * <p>Never taken: anything on the strip the train runs along, blocks with something inside, what somebody is
 * standing on, the ground around another mob that is building its own way up, and the mob's own way to the
 * train.</p>
 */
final class RecoveryBlockFinder {

    /** How far from its feet a mob looks. */
    static final int NEAR = 8;
    /** How far it looks if there is nothing near: on bare rock, trees and gravel are few and far between. */
    static final int FAR = 20;
    /** How far down it looks. */
    private static final int DEPTH = 8;
    /** The highest block it gets at from the ground, in blocks above its feet. */
    private static final int HIGHEST = 4;
    /** How far a mob reaches from its eyes. */
    private static final double REACH_SQR = 3.5 * 3.5;
    /** Blocks round a mob building its way up that belong to its tower or stairs. */
    private static final int BUILDER_ROOM = 1;

    private RecoveryBlockFinder() {}

    /** The ground at and under {@code feet}, and {@code room} blocks round it, that is not to be dug away. */
    record Footing(BlockPos feet, int room) {
        boolean covers(BlockPos pos) {
            return pos.getY() < feet.getY() && Math.abs(pos.getX() - feet.getX()) <= room
                    && Math.abs(pos.getZ() - feet.getZ()) <= room;
        }
    }

    /**
     * @param train  the carriage being climbed back to
     * @param lowest don't take blocks below this height: digging ever deeper, the mob would lose the train
     * @param radius  how far away to look, {@link #NEAR} or {@link #FAR}
     * @param inReach only blocks the mob reaches from where it stands
     */
    static BlockPos find(PlayerMobEntity mob, AABB train, int lowest, int radius, boolean inReach) {
        if (!(mob.level() instanceof ServerLevel level)) {
            return null;
        }
        BlockPos feet = mob.blockPosition();
        long now = mob.tickCount;
        List<Footing> footings = footings(mob, level, radius);
        Map<BlockState, Integer> ranks = new HashMap<>();
        BlockPos best = null;
        int bestRank = Integer.MAX_VALUE;
        double bestDistance = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.betweenClosed(feet.offset(-radius, -DEPTH, -radius), feet.offset(radius, HIGHEST, radius))) {
            double distance = feet.distSqr(pos);
            if (pos.getY() < lowest || (inReach && !isInReach(mob, pos)) || isOnTrackStrip(pos, train)) {
                continue;
            }
            BlockState state = TrainRecoveryGoal.loadedState(level, pos);
            if (state == null || state.isAir() || state.hasBlockEntity() || BlockSourcePolicy.isProtectedTrackBlock(state)) {
                continue;
            }
            int rank = ranks.computeIfAbsent(state, s -> rank(mob, level, s, pos.immutable()));
            if (rank == BridgeBlockPriority.NOT_WANTED || rank > bestRank || (rank == bestRank && distance >= bestDistance)
                    || mob.isBlockExplored(pos, now) || isOnTheWay(pos, feet, train) || footings.stream().anyMatch(f -> f.covers(pos))
                    || !hasOpenSide(level, pos) || !PlayerMobContainerHooks.mayBreak(mob, level, pos)) {
                continue;
            }
            best = pos.immutable();
            bestRank = rank;
            bestDistance = distance;
        }
        return best;
    }

    private static int rank(PlayerMobEntity mob, ServerLevel level, BlockState state, BlockPos pos) {
        if (state.getDestroySpeed(level, pos) < 0) {
            return BridgeBlockPriority.NOT_WANTED;
        }
        boolean natural = BlockSourcePolicy.isHandBreakable(state) || BlockSourcePolicy.isStoneClass(state);
        return BridgeBlockPriority.rankBeside(BridgeBlocks.drops(mob, level, state, pos, mob.bestToolFor(state)),
                mob.getInventory(), natural);
    }

    static boolean isInReach(PlayerMobEntity mob, BlockPos pos) {
        return mob.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) <= REACH_SQR;
    }

    /** True for a column the train passes over: the track, what holds it up, and the train itself. Pure. */
    static boolean isOnTrackStrip(BlockPos pos, AABB train) {
        return pos.getZ() >= Mth.floor(train.minZ + 0.5) && pos.getZ() < Mth.floor(train.maxZ + 0.5);
    }

    /** Ground the mob has yet to cross to get to the train: dug up, it would be in its own way. Pure. */
    static boolean isOnTheWay(BlockPos pos, BlockPos feet, AABB train) {
        if (pos.getY() >= feet.getY() || Math.abs(pos.getX() - feet.getX()) > BUILDER_ROOM) {
            return false;
        }
        double z = pos.getZ() + 0.5;
        return feet.getZ() + 0.5 < train.minZ ? z > feet.getZ() && z < train.minZ : z < feet.getZ() + 1.0 && z > train.maxZ;
    }

    private static List<Footing> footings(PlayerMobEntity mob, ServerLevel level, int radius) {
        List<Footing> out = new ArrayList<>();
        out.add(new Footing(mob.blockPosition(), BUILDER_ROOM));
        for (LivingEntity other : level.getEntitiesOfClass(LivingEntity.class, mob.getBoundingBox().inflate(radius + 1.0),
                e -> e != mob && e.isAlive())) {
            boolean builder = other instanceof PlayerMobEntity p && p.isRecovering();
            out.add(new Footing(other.blockPosition(), builder ? BUILDER_ROOM : 0));
        }
        return out;
    }

    private static boolean hasOpenSide(ServerLevel level, BlockPos pos) {
        for (Direction side : Direction.values()) {
            BlockPos next = pos.relative(side);
            BlockState state = TrainRecoveryGoal.loadedState(level, next);
            if (state != null && !state.isCollisionShapeFullBlock(level, next)) {
                return true;
            }
        }
        return false;
    }
}
