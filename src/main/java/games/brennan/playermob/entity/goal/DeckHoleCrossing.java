package games.brennan.playermob.entity.goal;

import com.mojang.logging.LogUtils;
import games.brennan.playermob.PlayerMobConfig;
import games.brennan.playermob.compat.DeckHole;
import games.brennan.playermob.compat.GameRuleCompat;
import games.brennan.playermob.compat.TrainConfinement;
import games.brennan.playermob.entity.PlayerMobEntity;
import games.brennan.playermob.entity.ReactionChannel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

import java.util.List;

/**
 * Gets a mob travelling along a train over a hole in a carriage's floor that it can't walk round. Used by
 * {@link AdvanceCarriageGoal} and {@link CrossGroupGapGoal}.
 *
 * <p>The mob's movement skill sets the longest hole it jumps. Anything longer it bridges, one block at a
 * time, at the pace of its building skill, with blocks it carries; if it has too few it goes to get some
 * ({@link BridgeErrand}). The bridge stays, so others can walk over it. A mob that may not build stops at the
 * edge.</p>
 *
 * <p>Positions are kept in the carriage's block frame, where the hole stands still.</p>
 */
final class DeckHoleCrossing {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Skill from which a mob jumps three blocks, and four. */
    static final int GOOD_JUMPER = 4;
    static final int BEST_JUMPER = 7;

    private static final int SCAN_INTERVAL_TICKS = 10;
    private static final int PLACE_INTERVAL_TICKS = 10;
    private static final int REPATH_INTERVAL_TICKS = 10;
    /** Give up on getting to the edge, or on a block that won't go down, and leave the hole alone for a while. */
    private static final int GIVE_UP_TICKS = 200;
    private static final int LEAVE_ALONE_TICKS = 200;
    private static final int STUCK_TRACE_TICKS = 40;

    /** From this far before the edge the mob steers itself instead of following a route. */
    private static final double NEAR_EDGE = 1.2;
    private static final double NEAR_ROW = 0.6;
    /** Where to stand, in blocks past the edge. A mob is held up to 0.3 past it. */
    private static final double TAKE_OFF = 0.0;
    private static final double BUILD_FROM = 0.15;
    private static final double IN_PLACE = 0.12;
    private static final double SHUFFLE_SPEED = 0.12;
    /** How far onto the floor beyond the hole to come down. */
    private static final double LANDING_INSET = 0.5;
    /** Ticks a jump from the floor back to the same height takes. */
    static final int JUMP_TICKS = 12;
    private static final int FLIGHT_TIMEOUT_TICKS = 30;
    private static final int MIN_AIRBORNE_TICKS = 3;
    /** The most the train's own motion is made up for, per tick. */
    private static final double MAX_CORRECTION = 0.4;
    /** A mob waits for another that is building within this distance. */
    private static final double BUILDER_DISTANCE = 6.0;

    /** As far as a mob gets that is fetching blocks. */
    private static final double FETCHER_DISTANCE = 96.0;
    private static final int FETCHER_CHECK_TICKS = 20;

    private final PlayerMobEntity mob;
    private final double moveSpeed;

    private DeckHole hole;
    private int nextScanTick;
    private int nextPathTick;
    private int nextPlaceTick;
    private int leaveAloneUntil;
    private int ticksWithoutProgress;
    private int nextFetcherCheckTick;
    private boolean someoneFetching;
    private boolean building;
    private boolean steady;

    /** Ticks since take-off, or -1 on the ground. */
    private int flightTicks = -1;
    private Vec3 lastFramePos;
    private double lastWantedX;
    private double correctionX;

    DeckHoleCrossing(PlayerMobEntity mob, double moveSpeed) {
        this.mob = mob;
        this.moveSpeed = moveSpeed;
    }

    /** True in mid-jump, when the owning goal must not be stopped. */
    boolean isJumping() {
        return flightTicks >= 0;
    }

    void reset() {
        if (isJumping()) {
            mob.setCrossingGap(false);
            traceFlight("OVER");
        }
        hole = null;
        ticksWithoutProgress = 0;
        flightTicks = -1;
        lastFramePos = null;
        correctionX = 0.0;
        building = false;
        mob.setBuildingOverHole(false);
        holdSteady(false);
    }

    /** One tick. True if there is a hole in the way and this moved the mob; false leaves it to the goal. */
    boolean tick(int dir) {
        if (isJumping()) {
            tickFlight();
            return true;
        }
        if (mob.tickCount < leaveAloneUntil || !mob.onGround()) {
            return hole != null && mob.tickCount >= leaveAloneUntil;
        }
        if (mob.tickCount >= nextScanTick || (hole != null && hole.dir() != dir)) {
            nextScanTick = mob.tickCount + SCAN_INTERVAL_TICKS;
            hole = TrainConfinement.holeAhead(mob, dir);
        }
        if (hole == null) {
            reset();
            return false;
        }
        boolean jumps = !building && canJump(mob.reactionSpeed(ReactionChannel.MOVEMENT), hole);
        if ((!jumps && !mayBuild()) || ++ticksWithoutProgress > GIVE_UP_TICKS) {
            trace("GIVE UP {} mayBuild={} after={}", hole, mayBuild(), ticksWithoutProgress);
            leaveAloneUntil = mob.tickCount + LEAVE_ALONE_TICKS;
            reset();
            return false;
        }
        if (!building && isSomeoneBuilding()) {
            waitHere();
            return true;
        }
        if (!jumps && BridgeBlocks.supply(mob.getInventory()) < hole.length()) {
            return fetchBlocks();
        }
        Vec3 at = framePos();
        if (!isAtEdge(at)) {
            walkToEdge();
            return true;
        }
        mob.getNavigation().stop();
        holdSteady(true);
        faceAcross();
        if (jumps) {
            tickTakeOff(at);
        } else {
            tickBuild(at);
        }
        return true;
    }

    /**
     * Too few blocks for a bridge: go and get some, unless another mob is out getting them. True while waiting
     * for that one; otherwise the owning goal is left to itself, and {@link GatherBridgeBlocksGoal} takes over.
     */
    private boolean fetchBlocks() {
        if (mob.tickCount >= nextFetcherCheckTick) {
            nextFetcherCheckTick = mob.tickCount + FETCHER_CHECK_TICKS;
            someoneFetching = isSomeoneFetching();
        }
        if (someoneFetching) {
            waitHere();
            return true;
        }
        BridgeErrand errand = mob.bridgeErrand();
        if (errand.mayStart(mob.tickCount) && BridgeBlocks.hasRoomForMore(mob.getInventory())) {
            trace("SHORT {} has={}", hole, BridgeBlocks.supply(mob.getInventory()));
            errand.start(hole, mob.tickCount);
        } else {
            if (errand.isActive()) {
                errand.giveUp(mob.tickCount);   // on the way back, and stopped by another hole
            }
            leaveAloneUntil = mob.tickCount + LEAVE_ALONE_TICKS;
        }
        reset();
        return false;
    }

    /** Waits for the mob that is seeing to the hole. Held steady: the crowd coming up behind would push it in. */
    private void waitHere() {
        ticksWithoutProgress = 0;
        mob.getNavigation().stop();
        holdSteady(true);
    }

    private boolean isSomeoneFetching() {
        return !mob.level().getEntitiesOfClass(PlayerMobEntity.class, mob.getBoundingBox().inflate(FETCHER_DISTANCE, 4.0, 6.0),
                other -> other != mob && other.bridgeErrand().isFor(hole)).isEmpty();
    }

    // ---- To the edge ------------------------------------------------------

    private boolean isAtEdge(Vec3 at) {
        double past = hole.pastEdge(at.x);
        return past >= -NEAR_EDGE && past < 0.5 && Math.abs(at.z - hole.middleZ()) <= NEAR_ROW
                && Math.abs(at.y - hole.feetY()) < 0.7;
    }

    private void walkToEdge() {
        holdSteady(false);
        if (mob.tickCount < nextPathTick) {
            return;
        }
        nextPathTick = mob.tickCount + REPATH_INTERVAL_TICKS;
        Vec3 edge = inWorld(hole.xPastEdge(-0.5), hole.feetY(), hole.middleZ());
        mob.getNavigation().moveTo(edge.x, edge.y, edge.z, moveSpeed);
    }

    /** Steps to a point {@code past} blocks beyond the edge, in the middle of the row. True once there. */
    private boolean shuffleTo(Vec3 at, double past) {
        double along = hole.xPastEdge(past) - at.x;
        double across = hole.middleZ() - at.z;
        // Straighten up on the floor first: going out at a slant would miss the block being stood on.
        double alongNow = Math.abs(across) > 2 * IN_PLACE && hole.pastEdge(at.x) > -0.3 ? 0.0 : along;
        mob.setDeltaMovement(DeckHoleEscape.shuffleSpeed(alongNow), mob.getDeltaMovement().y,
                DeckHoleEscape.shuffleSpeed(across));
        return Math.abs(along) <= IN_PLACE && Math.abs(across) <= IN_PLACE;
    }

    // ---- Jump -------------------------------------------------------------

    /** The longest hole a mob with this movement skill jumps. Pure. */
    static int longestJump(int movementSkill) {
        return movementSkill >= BEST_JUMPER ? 4 : movementSkill >= GOOD_JUMPER ? 3 : 2;
    }

    static boolean canJump(int movementSkill, DeckHole hole) {
        return hole.roomToJump() && hole.length() <= longestJump(movementSkill);
    }

    private void tickTakeOff(Vec3 at) {
        lookAcross();
        if (!shuffleTo(at, TAKE_OFF)) {
            return;
        }
        trace("JUMP {} skill={}", hole, mob.reactionSpeed(ReactionChannel.MOVEMENT));
        flightTicks = 0;
        correctionX = 0.0;
        lastFramePos = null;
        mob.setCrossingGap(true);
        mob.setDeltaMovement(mob.getDeltaMovement().x, GapLeap.LAUNCH_UP, 0.0);
        steerFlight(at);
    }

    private void tickFlight() {
        flightTicks++;
        Vec3 at = framePos();
        traceFlight("AT");
        boolean down = flightTicks >= MIN_AIRBORNE_TICKS && mob.onGround();
        if (down || at.y < hole.feetY() - 1.0 || flightTicks > FLIGHT_TIMEOUT_TICKS) {
            boolean made = down && at.y >= hole.feetY() - 0.3;
            trace("JUMP {} ticks={} past={} length={} y={}", made ? "MADE" : "SHORT", flightTicks,
                    hole.pastEdge(at.x), hole.length(), at.y - hole.feetY());
            reset();
            nextScanTick = 0;
            return;
        }
        lookAcross();
        steerFlight(at);
    }

    /**
     * Keeps the speed over the floor right for the landing spot. The train may or may not carry a mob in the
     * air, so what it really moved last tick is compared with what was wanted, and the difference made up.
     */
    private void steerFlight(Vec3 at) {
        if (lastFramePos != null) {
            correctionX = Mth.clamp(correctionX + lastWantedX - (at.x - lastFramePos.x), -MAX_CORRECTION, MAX_CORRECTION);
        }
        double target = hole.xPastEdge(hole.length() + LANDING_INSET);
        lastWantedX = flightSpeed(target - at.x, JUMP_TICKS - flightTicks);
        lastFramePos = at;
        double across = Mth.clamp(hole.middleZ() - at.z, -0.05, 0.05);
        mob.setDeltaMovement(lastWantedX + correctionX, mob.getDeltaMovement().y, across);
    }

    /** Speed to cover {@code distance} in what is left of the jump, no faster than a sprint. Pure. */
    static double flightSpeed(double distance, int ticksLeft) {
        return Mth.clamp(distance / Math.max(1, ticksLeft), -GapLeap.SPRINT_SPEED, GapLeap.SPRINT_SPEED);
    }

    // ---- Bridge -----------------------------------------------------------

    private boolean mayBuild() {
        return GameRuleCompat.mobGriefing(mob.level());
    }

    private void tickBuild(Vec3 at) {
        if (!building) {
            building = true;
            mob.setBuildingOverHole(true);
            nextPlaceTick = mob.tickCount + placeInterval();
            trace("BRIDGE {} building={} movement={}", hole, mob.reactionSpeed(ReactionChannel.BUILDING),
                    mob.reactionSpeed(ReactionChannel.MOVEMENT));
        }
        BlockPos cell = hole.first();
        boolean looking = mob.placementAim().aimAtCell(cell, pos -> !mob.level().getBlockState(pos).canBeReplaced(),
                point -> TrainConfinement.fromBlockFrame(mob, point));
        boolean inPlace = shuffleTo(at, BUILD_FROM);
        if (ticksWithoutProgress % STUCK_TRACE_TICKS == 0) {
            trace("BRIDGE slow after={} inPlace={} looking={} slot={} pitch={} yaw={} inSpace={}", ticksWithoutProgress, inPlace,
                    looking, BridgeBlocks.firmSlot(mob.getInventory()), mob.getXRot(), mob.getYHeadRot(), inSpace(cell));
        }
        if (!inPlace || !looking || mob.tickCount < nextPlaceTick) {
            return;
        }
        if (BridgeBlocks.firmSlot(mob.getInventory()) < 0 && BridgeBlocks.makePlanks(mob.getInventory())) {
            mob.swing(InteractionHand.MAIN_HAND);
        }
        if (place(cell)) {
            nextPlaceTick = mob.tickCount + placeInterval();
            nextScanTick = 0;
            ticksWithoutProgress = 0;
        }
    }

    private int placeInterval() {
        return mob.reactTicks(ReactionChannel.BUILDING, PLACE_INTERVAL_TICKS);
    }

    private boolean place(BlockPos cell) {
        int slot = BridgeBlocks.firmSlot(mob.getInventory());
        if (slot < 0 || !(mob.level() instanceof ServerLevel level) || !level.getBlockState(cell).canBeReplaced()) {
            return false;
        }
        if (!inSpace(cell).isEmpty()) {
            return false;   // someone is down there
        }
        ItemStack stack = mob.getInventory().getItem(slot);
        BlockState state = ((BlockItem) stack.getItem()).getBlock().defaultBlockState();
        level.setBlock(cell, state, Block.UPDATE_ALL);
        stack.shrink(1);
        if (stack.isEmpty()) {
            mob.getInventory().setItem(slot, ItemStack.EMPTY);
        }
        mob.swing(InteractionHand.MAIN_HAND);
        mob.placementAim().placed("bridge " + cell.toShortString());
        level.playSound(null, BlockPos.containing(middleOf(cell)), state.getSoundType().getPlaceSound(), SoundSource.BLOCKS,
                1.0F, 0.9F + mob.getRandom().nextFloat() * 0.1F);
        trace("BRIDGE placed {} left={}", cell.toShortString(), hole.length() - 1);
        return true;
    }

    /** Whoever is where the block has to go. */
    private List<Entity> inSpace(BlockPos cell) {
        AABB space = AABB.ofSize(middleOf(cell), 1.0, 0.9, 1.0);   // clear of the feet of a mob standing on the floor
        return mob.level().getEntities(mob, space, e -> e.blocksBuilding);
    }

    private Vec3 middleOf(BlockPos cell) {
        return inWorld(cell.getX() + 0.5, cell.getY() + 0.5, cell.getZ() + 0.5);
    }

    /** True if another mob is bridging the hole already: wait for it rather than crowd it. */
    private boolean isSomeoneBuilding() {
        return !mob.level().getEntitiesOfClass(PlayerMobEntity.class, mob.getBoundingBox().inflate(BUILDER_DISTANCE, 1.0, 4.0),
                other -> other != mob && other.isBuildingOverHole()).isEmpty();
    }

    // ---- Shared -----------------------------------------------------------

    /**
     * Turns the whole mob, not just its head. The train's motion makes the body follow {@code yRot} every tick,
     * and a mob that came facing backwards could then never turn its head to where the block goes.
     */
    private void faceAcross() {
        mob.setYRot(Mth.approachDegrees(mob.getYRot(), hole.dir() > 0 ? -90.0F : 90.0F, PlacementAim.TURN_SPEED));
    }

    private void lookAcross() {
        Vec3 far = inWorld(hole.xPastEdge(hole.length() + LANDING_INSET), hole.feetY() + 1.0, hole.middleZ());
        mob.getLookControl().setLookAt(far.x, far.y, far.z);
    }

    /** At the edge nobody may push the mob in. */
    private void holdSteady(boolean on) {
        if (steady != on) {
            steady = on;
            mob.setBoarding(on);
        }
    }

    private Vec3 framePos() {
        return TrainConfinement.toBlockFrame(mob, mob.position());
    }

    private Vec3 inWorld(double x, double y, double z) {
        return TrainConfinement.fromBlockFrame(mob, new Vec3(x, y, z));
    }

    private void traceFlight(String what) {
        Vec3 at = framePos();
        trace("FLIGHT {} ticks={} past={} y={} wanted={} correction={} ground={} bumped={}", what, flightTicks, hole.pastEdge(at.x),
                at.y - hole.feetY(), lastWantedX, correctionX, mob.onGround(), mob.horizontalCollision);
    }

    private void trace(String format, Object... args) {
        if (PlayerMobConfig.debugSpawnLog()) {
            LOGGER.info("[DeckHole #" + mob.getId() + "] " + format, args);
        }
    }
}
