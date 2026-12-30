package games.brennan.playermob.entity.goal;

import games.brennan.playermob.compat.GameRuleCompat;
import games.brennan.playermob.compat.PlayerMobContainerHooks;
import games.brennan.playermob.compat.TrainConfinement;
import games.brennan.playermob.entity.MiningMath;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Breaks one block of the carriage for a mob that is down in a hole in its floor with nothing to climb out on.
 * {@link DeckHoleEscape} keeps the mob in step with the train meanwhile, so the block stays in reach.
 */
final class HoleBlockBreaker {

    private static final int LOOK_INTERVAL_TICKS = 10;
    private static final int SWING_INTERVAL_TICKS = 4;

    private final PlayerMobEntity mob;
    /** In the carriage's block frame, where the blocks stand still. */
    private BlockPos block;
    private int breakTicks;
    private int breakTotal;
    private int nextLookTick;

    HoleBlockBreaker(PlayerMobEntity mob) {
        this.mob = mob;
    }

    void reset() {
        if (block != null) {
            mob.level().destroyBlockProgress(mob.getId(), block, -1);
        }
        block = null;
        breakTicks = 0;
        breakTotal = 0;
    }

    /** One tick of looking for a block or breaking it. The block it has just taken, or {@code null}. */
    BlockState tick(AABB carriage) {
        if (!(mob.level() instanceof ServerLevel level) || !GameRuleCompat.mobGriefing(level)) {
            return null;
        }
        Vec3 middle = block == null ? null : TrainConfinement.holeBlockInReach(mob, carriage, block);
        if (middle == null) {
            reset();
            if (mob.tickCount >= nextLookTick) {
                nextLookTick = mob.tickCount + LOOK_INTERVAL_TICKS;
                block = TrainConfinement.holeBlockSource(mob, carriage, (state, pos) ->
                        PlayerMobContainerHooks.mayBreak(mob, level, pos)
                                ? BridgeBlockPriority.rank(BridgeBlocks.drops(mob, level, state, pos, mob.bestToolFor(state)), mob.getInventory())
                                : BridgeBlockPriority.NOT_WANTED);
            }
            return null;
        }
        mob.getLookControl().setLookAt(middle.x, middle.y, middle.z);
        BlockState state = level.getBlockState(block);
        if (breakTotal == 0) {
            mob.equipBetterToolFor(state);
            breakTotal = MiningMath.breakTicks(state, level, block, mob.getMainHandItem());
        }
        if (breakTicks % SWING_INTERVAL_TICKS == 0) {
            mob.swing(InteractionHand.MAIN_HAND);
        }
        breakTicks++;
        level.destroyBlockProgress(mob.getId(), block, Math.min(9, breakTicks * 10 / breakTotal));
        if (breakTicks < breakTotal) {
            return null;
        }
        boolean taken = BridgeBlocks.take(mob, level, block);
        reset();
        return taken ? state : null;
    }
}
