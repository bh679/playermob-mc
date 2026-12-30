package games.brennan.playermob.entity.goal;

import games.brennan.playermob.compat.GameRuleCompat;
import games.brennan.playermob.compat.PlayerMobContainerHooks;
import games.brennan.playermob.compat.TrainConfinement;
import games.brennan.playermob.compat.TrainEnvironment;
import games.brennan.playermob.entity.MiningMath;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Gets a mob that is down in a hole in a carriage's floor, with nothing to climb out on, a block of the carriage.
 * With none in reach that it can use (stone, without a pickaxe) it clears the floor to the side of the train
 * instead, and drops off there. {@link DeckHoleEscape} keeps it in step with the train meanwhile.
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
    /** Making for the side of the train, for want of a block it can use. */
    private boolean goingOut;

    HoleBlockBreaker(PlayerMobEntity mob) {
        this.mob = mob;
    }

    /**
     * What a tick came to.
     *
     * @param took  the block it has just broken, or {@code null}
     * @param goTo  where in the world to go, or {@code null} to stay with the hole
     */
    record Step(BlockState took, Vec3 goTo) {
        static final Step NONE = new Step(null, null);
    }

    void reset() {
        drop();
        goingOut = false;
    }

    private void drop() {
        if (block != null) {
            mob.level().destroyBlockProgress(mob.getId(), block, -1);
        }
        block = null;
        breakTicks = 0;
        breakTotal = 0;
    }

    /** One tick of looking for a block, breaking it, or getting out from under the train. */
    Step tick(AABB carriage) {
        if (!(mob.level() instanceof ServerLevel level) || !GameRuleCompat.mobGriefing(level)) {
            return Step.NONE;
        }
        if (block == null && mob.tickCount >= nextLookTick) {
            nextLookTick = mob.tickCount + LOOK_INTERVAL_TICKS;
            block = findUsable(level, carriage);
            goingOut = block == null;
        }
        Vec3 goTo = null;
        if (goingOut) {
            TrainEnvironment.SideWay way = TrainConfinement.holeSideWay(mob, pos -> PlayerMobContainerHooks.mayBreak(mob, level, pos));
            if (way == null) {
                drop();
                return Step.NONE;
            }
            goTo = way.to();
            if (way.next() == null || !way.next().equals(block)) {
                drop();
                block = way.next();
            }
        }
        if (block == null) {
            return new Step(null, goTo);
        }
        Vec3 middle = TrainConfinement.holeBlockInReach(mob, carriage, block);
        if (middle == null) {
            drop();
            return new Step(null, goTo);
        }
        return new Step(tickBreaking(level, middle), goTo);
    }

    private BlockPos findUsable(ServerLevel level, AABB carriage) {
        return TrainConfinement.holeBlockSource(mob, carriage, (state, pos) ->
                PlayerMobContainerHooks.mayBreak(mob, level, pos)
                        ? BridgeBlockPriority.rank(BridgeBlocks.drops(mob, level, state, pos, mob.bestToolFor(state)), mob.getInventory())
                        : BridgeBlockPriority.NOT_WANTED);
    }

    /** One tick of breaking {@link #block}. The block once it is broken, or {@code null}. */
    private BlockState tickBreaking(ServerLevel level, Vec3 middle) {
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
        drop();
        return taken ? state : null;
    }
}
