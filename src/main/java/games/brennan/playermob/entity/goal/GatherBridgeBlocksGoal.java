package games.brennan.playermob.entity.goal;

import com.mojang.logging.LogUtils;
import games.brennan.playermob.PlayerMobConfig;
import games.brennan.playermob.compat.BridgeBlockFinder;
import games.brennan.playermob.compat.DeckHole;
import games.brennan.playermob.compat.GameRuleCompat;
import games.brennan.playermob.compat.PlayerMobContainerHooks;
import games.brennan.playermob.compat.TrainConfinement;
import games.brennan.playermob.entity.EquipmentEvaluator;
import games.brennan.playermob.entity.MiningMath;
import games.brennan.playermob.entity.PlayerMobEntity;
import games.brennan.playermob.entity.ReactionChannel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Breaks blocks on the train until the mob has enough to bridge the hole its {@link BridgeErrand} is for:
 * logs first, then more of what it carries, then anything else it can use.
 *
 * <p>With nothing within reach it turns the errand round, and the march goals ({@link AdvanceCarriageGoal},
 * {@link CrossGroupGapGoal}) carry the mob back through the train while this keeps looking. Positions are kept
 * in the carriage's block frame, where the blocks stand still.</p>
 */
public final class GatherBridgeBlocksGoal extends Goal implements DescribableGoal {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final int CHECK_INTERVAL_TICKS = 10;
    private static final int REPATH_INTERVAL_TICKS = 10;
    /** Give up on a block it can't get at after this long. */
    private static final int REACH_TIMEOUT_TICKS = 100;
    private static final double REACH_SQR = 3.5 * 3.5;
    private static final int SWING_INTERVAL_TICKS = 4;
    /** From this near the hole the mob sees whether it still needs a bridge. */
    private static final double SEES_HOLE_SQR = 24.0 * 24.0;

    private final PlayerMobEntity mob;
    private final double moveSpeed;

    private BridgeBlockFinder.Source source;
    private int nextCheckTick;
    private int nextPathTick;
    private int walkTicks;
    private int breakTicks;
    private int breakTotal;

    public GatherBridgeBlocksGoal(PlayerMobEntity mob, double moveSpeed) {
        this.mob = mob;
        this.moveSpeed = moveSpeed;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public String objective() {
        return "Finding blocks";
    }

    @Override
    public String subObjective() {
        return "for a bridge";
    }

    @Override
    public boolean canUse() {
        BridgeErrand errand = mob.bridgeErrand();
        if (!errand.isActive() || mob.tickCount < nextCheckTick) {
            return false;
        }
        nextCheckTick = mob.tickCount + CHECK_INTERVAL_TICKS;
        if (!isStillNeeded(errand) || !isFree()) {
            return false;
        }
        source = findSource(errand);
        if (source != null) {
            return true;
        }
        if (!errand.hasTurnedBack()) {
            trace("BACK none here");
            errand.turnBack();
        } else if (isEndOfTrain(-errand.hole().dir())) {
            trace("GIVE UP end of the train");
            errand.giveUp(mob.tickCount);
        }
        return false;
    }

    private boolean isFree() {
        return mob.getTarget() == null && !mob.isCrossingGap() && mob.onGround() && TrainConfinement.isConfined(mob);
    }

    /** Ends the errand when there is nothing left to fetch blocks for, or no time. */
    private boolean isStillNeeded(BridgeErrand errand) {
        int have = BridgeBlocks.supply(mob.getInventory());
        int need = blocksNeeded(errand.hole());
        if (have >= need) {
            trace("READY has={} needs={}", have, need);
            errand.finish();
        } else if (errand.isOutOfTime(mob.tickCount) || !GameRuleCompat.mobGriefing(mob.level())) {
            trace("GIVE UP has={} needs={}", have, need);
            errand.giveUp(mob.tickCount);
        }
        return errand.isActive();
    }

    /** What is left of the hole, as far as the mob can see; none if it can now jump it. */
    private int blocksNeeded(DeckHole hole) {
        if (framePos(mob.position()).distanceToSqr(Vec3.atCenterOf(hole.first())) > SEES_HOLE_SQR) {
            return hole.length();
        }
        int open = 0;
        for (int i = 0; i < hole.length(); i++) {
            if (mob.level().getBlockState(hole.first().offset(i * hole.dir(), 0, 0)).canBeReplaced()) {
                open++;
            }
        }
        boolean jumps = hole.roomToJump()
                && open <= DeckHoleCrossing.longestJump(mob.reactionSpeed(ReactionChannel.MOVEMENT));
        return jumps ? 0 : open;
    }

    private boolean isEndOfTrain(int dir) {
        return TrainConfinement.nextCarriageTarget(mob, dir) == null
                && (TrainConfinement.nextGroupTarget(mob, dir) == null
                || !GapLeap.isLeapable(TrainConfinement.groupGapWidth(mob, dir)));
    }

    // ---- Finding ----------------------------------------------------------

    private BridgeBlockFinder.Source findSource(BridgeErrand errand) {
        if (!(mob.level() instanceof ServerLevel level)) {
            return null;
        }
        DeckHole hole = errand.hole();
        long now = mob.tickCount;
        Map<BlockState, Integer> ranks = new HashMap<>();
        return TrainConfinement.bridgeBlockSource(mob, x -> hole.pastEdge(x + 0.5) < 0, (state, pos) ->
                mob.isBlockExplored(pos, now) || !PlayerMobContainerHooks.mayBreak(mob, level, pos)
                        ? BridgeBlockPriority.NOT_WANTED
                        : ranks.computeIfAbsent(state, s -> BridgeBlockPriority.rank(drops(level, s, pos, mob.bestToolFor(s)),
                                mob.getInventory())));
    }

    /** What breaking this block with {@code tool} leaves: nothing if the tool is no good for it. */
    private List<ItemStack> drops(ServerLevel level, BlockState state, BlockPos pos, ItemStack tool) {
        return MiningMath.canHarvest(state, tool) ? Block.getDrops(state, level, pos, null, mob, tool) : List.of();
    }

    // ---- Breaking ---------------------------------------------------------

    @Override
    public boolean canContinueToUse() {
        return source != null && mob.bridgeErrand().isActive() && mob.isAlive() && mob.getTarget() == null
                && TrainConfinement.isConfined(mob) && walkTicks <= REACH_TIMEOUT_TICKS && isStillThere();
    }

    private boolean isStillThere() {
        return !mob.level().getBlockState(source.block()).isAir();
    }

    @Override
    public void start() {
        nextPathTick = 0;
        walkTicks = 0;
        breakTicks = 0;
        breakTotal = 0;
        trace("TAKE {} at {}", mob.level().getBlockState(source.block()).getBlock().getDescriptionId(),
                source.block().toShortString());
    }

    @Override
    public void stop() {
        if (source != null) {
            mob.level().destroyBlockProgress(mob.getId(), source.block(), -1);
            if (walkTicks > REACH_TIMEOUT_TICKS) {
                trace("LEAVE can't reach {}", source.block().toShortString());
                mob.markBlockExplored(source.block());
            }
        }
        source = null;
        nextCheckTick = 0;
        mob.getNavigation().stop();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        if (source == null || !isStillThere()) {
            return;   // taken: the selector asks whether to go on only every other tick
        }
        if (!canReach()) {
            walkTicks++;
            breakTicks = 0;
            breakTotal = 0;
            if (mob.tickCount >= nextPathTick) {
                nextPathTick = mob.tickCount + REPATH_INTERVAL_TICKS;
                Vec3 to = inWorld(Vec3.atBottomCenterOf(source.beside()));
                mob.getNavigation().moveTo(to.x, mob.getY(), to.z, moveSpeed);
            }
            return;
        }
        mob.getNavigation().stop();
        Vec3 middle = inWorld(Vec3.atCenterOf(source.block()));
        mob.getLookControl().setLookAt(middle.x, middle.y, middle.z);
        BlockState state = mob.level().getBlockState(source.block());
        if (breakTotal == 0) {
            mob.equipBetterToolFor(state);
            breakTotal = MiningMath.breakTicks(state, mob.level(), source.block(), mob.getMainHandItem());
        }
        if (breakTicks % SWING_INTERVAL_TICKS == 0) {
            mob.swing(InteractionHand.MAIN_HAND);
        }
        breakTicks++;
        mob.level().destroyBlockProgress(mob.getId(), source.block(), Math.min(9, breakTicks * 10 / breakTotal));
        if (breakTicks >= breakTotal) {
            take(state);
        }
    }

    /** Near enough, with nothing in between. */
    private boolean canReach() {
        Vec3 eye = framePos(mob.getEyePosition());
        Vec3 middle = Vec3.atCenterOf(source.block());
        if (eye.distanceToSqr(middle) > REACH_SQR) {
            return false;
        }
        BlockHitResult hit = mob.level().clip(new ClipContext(eye, middle, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mob));
        return hit.getBlockPos().equals(source.block());
    }

    private void take(BlockState state) {
        BlockPos pos = source.block();
        if (mob.level() instanceof ServerLevel level && GameRuleCompat.mobGriefing(level)
                && PlayerMobContainerHooks.mayBreak(mob, level, pos)) {
            List<ItemStack> drops = drops(level, state, pos, mob.getMainHandItem());
            // The block breaks far away in the train's own space, so its sound is played where the mob is.
            level.playSound(null, mob.blockPosition(), state.getSoundType().getBreakSound(), SoundSource.BLOCKS,
                    1.0F, 0.85F + mob.getRandom().nextFloat() * 0.1F);
            if (level.destroyBlock(pos, false, mob)) {
                drops.forEach(this::pocket);
                trace("TOOK {} has={}", state.getBlock().getDescriptionId(), BridgeBlocks.supply(mob.getInventory()));
            }
        }
        mob.level().destroyBlockProgress(mob.getId(), pos, -1);
        source = null;
    }

    private void pocket(ItemStack drop) {
        ItemStack left = EquipmentEvaluator.addToContainer(mob.getInventory(), drop);
        if (!left.isEmpty()) {
            mob.dropAtLocation(left);
        }
    }

    // ---- Shared -----------------------------------------------------------

    private Vec3 framePos(Vec3 world) {
        return TrainConfinement.toBlockFrame(mob, world);
    }

    private Vec3 inWorld(Vec3 frame) {
        return TrainConfinement.fromBlockFrame(mob, frame);
    }

    private void trace(String format, Object... args) {
        if (PlayerMobConfig.debugSpawnLog()) {
            LOGGER.info("[BridgeBlocks #" + mob.getId() + "] " + format, args);
        }
    }
}
