package games.brennan.playermob.entity.goal;

import games.brennan.playermob.entity.ReactionChannel;
import games.brennan.playermob.compat.TrainConfinement;
import games.brennan.playermob.entity.FollowLovedOnePolicy;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * On a Dungeon Train, march the mob from the carriage room it's finished
 * exploring to the next room, in a fixed direction chosen on boarding.
 *
 * <p><b>Why this is so small.</b> Intra-room exploration — looting chests,
 * collecting drops, fighting mobs — is already done by the (train-confined)
 * {@link RaidContainersGoal}, {@link CollectFloorItemsGoal},
 * {@link HarvestCropsGoal}, and {@link WeaponAwareAttackGoal}, all registered at
 * a higher priority than this goal. So whenever there's anything to do in the
 * current room, one of those runs and this goal can't start (they share
 * {@code Flag.MOVE}). This goal only fires once the room is clear within those
 * goals' reach, and its job is purely to walk to the next room — at which point
 * the higher-priority goals see the new room's contents and take over again, or,
 * if the room is empty, this goal re-fires and hops to the room after. That
 * priority interplay is what produces "fully explore the room, then advance."</p>
 *
 * <p><b>Direction.</b> Read from {@link PlayerMobEntity#effectiveTrainMarchDir()} — normally the
 * fixed {@link PlayerMobEntity#getTrainExploreDir() boarding direction} (latched once on boarding,
 * march toward carriage 0 and past it, kept thereafter so travel stays consistent across 0), but
 * redirected toward a player the mob loves while one rides the same train. So a loved mob abandons
 * its fixed march to travel with that player, and idles here ({@code dir == 0}) once it shares their
 * carriage.</p>
 *
 * <p><b>Catch-up.</b> A second instance sits beside {@link FollowLovedOneGoal} at priority 2 and only
 * runs while a loved player is far away past a gap ({@link LovedPlayerSeam#shouldCatchUp}), so the mob
 * runs room to room toward them instead of looting on the way.</p>
 *
 * <p><b>Moving target.</b> The waypoint — the centre of the next room — is
 * re-resolved every tick via {@link TrainConfinement#nextCarriageTarget}, because
 * the carriage is a moving Sable sub-level. Pathing reuses the same
 * {@code GroundPathNavigation} that already loots/fights inside a moving carriage,
 * with {@link PlayerMobDoorGoal} opening interior doors en route.</p>
 *
 * <p><b>Scope.</b> Within a single carriage <em>group</em>. When the next room
 * would be in another group (a physical gap, no longer the same sub-level),
 * {@code nextCarriageTarget} returns {@code null} and this goal yields;
 * {@link CrossGroupGapGoal} (same priority) then leaps the gap to the adjacent
 * group, after which this goal resumes there. Off a train (always on Fabric/Forge,
 * and on NeoForge without Dungeon Train) {@link TrainConfinement#isConfined} is
 * false and this goal never engages, so behaviour is unchanged.</p>
 */
public final class AdvanceCarriageGoal extends Goal implements DescribableGoal {

    /** ~2.5 blocks: close enough to the next room's centre to count as "entered". */
    private static final double REACH_DISTANCE_SQR = 6.25;
    private static final int PATH_TIMEOUT_TICKS = 200;   // 10s to reach the next room (moving target + doors)
    private static final int REPATH_INTERVAL = 10;       // re-path every 0.5s to track the moving room (backs off on failure)
    private static final int POST_VISIT_COOLDOWN = 10;   // 0.5s after a hop before rescanning
    private static final int EMPTY_SCAN_COOLDOWN = 20;   // 1s between checks when off-train / not yet latched
    private static final int BOUNDARY_COOLDOWN = 40;     // 2s at a group boundary (CrossGroupGapGoal leaps it)

    private final PlayerMobEntity mob;
    /** Only marches to catch up with a loved player; see {@link LovedPlayerSeam#shouldCatchUp}. */
    private final boolean catchUpOnly;

    private final CarriageMover mover;
    private final DeckHoleCrossing holeCrossing;

    private final ScanCooldown scanCooldown = new ScanCooldown();
    /** Lowest room index of the group whose end armed the boundary cooldown, or {@code NO_CARRIAGE}. */
    private int boundaryGroup = TrainConfinement.NO_CARRIAGE;
    private int phaseTicks = 0;
    private Vec3 target;

    public AdvanceCarriageGoal(PlayerMobEntity mob, double moveSpeed) {
        this(mob, moveSpeed, moveSpeed, false);
    }

    /**
     * The instance that runs toward a loved player who is far ahead; see the class comment.
     *
     * @param moveSpeed the careful speed for getting over holes in the floor
     */
    public static AdvanceCarriageGoal catchingUp(PlayerMobEntity mob, double moveSpeed) {
        return new AdvanceCarriageGoal(mob, moveSpeed, FollowLovedOnePolicy.CATCH_UP_SPEED, true);
    }

    private AdvanceCarriageGoal(PlayerMobEntity mob, double moveSpeed, double walkSpeed, boolean catchUpOnly) {
        this.mob = mob;
        this.catchUpOnly = catchUpOnly;
        this.mover = new CarriageMover(mob, "advance", walkSpeed, REPATH_INTERVAL);
        this.holeCrossing = new DeckHoleCrossing(mob, moveSpeed);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public String objective() {
        return "Exploring train";
    }

    @Override
    public String subObjective() {
        return "next carriage";
    }

    @Override
    public boolean canUse() {
        if (!scanCooldown.ready(mob.tickCount) && !leftBoundaryGroup()) {
            return false;
        }
        boundaryGroup = TrainConfinement.NO_CARRIAGE;
        if (!TrainConfinement.isConfined(mob)) {
            scanCooldown.arm(mob.tickCount, mob.reactTicks(ReactionChannel.MOVEMENT, EMPTY_SCAN_COOLDOWN));
            return false;
        }
        if (mob.getTarget() != null) {
            return false; // combat preempts — recheck promptly once it's over
        }
        if (catchUpOnly && !LovedPlayerSeam.shouldCatchUp(mob)) {
            return false; // cheap without a loved player aboard
        }
        int dir = mob.effectiveTrainMarchDir();
        if (dir == 0) {
            scanCooldown.arm(mob.tickCount, mob.reactTicks(ReactionChannel.MOVEMENT, EMPTY_SCAN_COOLDOWN)); // not latched yet, or a loved player shares our carriage (idle with them)
            return false;
        }
        Vec3 next = TrainConfinement.nextCarriageTarget(mob, dir);
        if (next == null) {
            scanCooldown.arm(mob.tickCount, BOUNDARY_COOLDOWN); // group boundary (behaviour #2) or unresolved
            var group = TrainConfinement.groupBox(mob);
            boundaryGroup = group == null ? TrainConfinement.NO_CARRIAGE : group.lowPIdx();
            return false;
        }
        target = next;
        return true;
    }

    /**
     * True once the mob stands on a different group from the one whose end armed the boundary
     * cooldown: {@link CrossGroupGapGoal} has carried it over, and there are rooms ahead again, so
     * march on at once rather than wait out a cooldown meant for the old group's end.
     */
    private boolean leftBoundaryGroup() {
        if (boundaryGroup == TrainConfinement.NO_CARRIAGE) {
            return false;
        }
        var group = TrainConfinement.groupBox(mob);
        return group != null && group.lowPIdx() != boundaryGroup;
    }

    /** A more urgent goal waits until a jump over a hole has landed; without steering the mob would drop into it. */
    @Override
    public boolean isInterruptable() {
        return !holeCrossing.isJumping();
    }

    @Override
    public boolean canContinueToUse() {
        if (holeCrossing.isJumping() && mob.isAlive()) {
            return true;   // never abandoned over a hole
        }
        return target != null
            && mob.isAlive()
            && !mob.isDeadOrDying()
            && mob.getTarget() == null
            && TrainConfinement.isConfined(mob)
            && phaseTicks <= PATH_TIMEOUT_TICKS;
    }

    @Override
    public void start() {
        TrainMotionDiag.marchStarted(mob, "advance");
        phaseTicks = 0;
        mob.setMarchingCarriages(true); // the door reflex may assume the train axis while we walk
        mover.beginRun();
        mover.moveToward(target, true);
    }

    @Override
    public void stop() {
        holeCrossing.reset();
        mob.getNavigation().stop();
        mob.setMarchingCarriages(false);
        target = null;
        phaseTicks = 0;
        scanCooldown.arm(mob.tickCount, mob.reactTicks(ReactionChannel.MOVEMENT, POST_VISIT_COOLDOWN));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        if (holeCrossing.tick(mob.effectiveTrainMarchDir())) {
            return;   // getting over a hole in the floor has its own time limit
        }
        phaseTicks++;
        // Re-resolve every tick: the carriage moves, so last tick's world point has drifted. dir 0
        // means a loved player now shares our carriage (travel-with-you idle); a null means we crossed
        // out of the group or lost the carriage — either way give up this hop.
        int dir = mob.effectiveTrainMarchDir();
        Vec3 next = dir == 0 ? null : TrainConfinement.nextCarriageTarget(mob, dir);
        if (next == null) {
            stop();
            return;
        }
        target = next;
        mob.getLookControl().setLookAt(target.x, target.y, target.z);

        if (mob.distanceToSqr(target.x, target.y, target.z) < REACH_DISTANCE_SQR) {
            // Reached the next room's centre — well inside it. Stop so the
            // higher-priority raid/collect/combat goals can act on its contents;
            // if it's empty, canUse re-fires and hops to the following room.
            stop();
            return;
        }
        // Re-path on the 0.5 s schedule to track the moving room, or sooner if navigation
        // finished early. CarriageMover backs off after failed/partial paths (which used to
        // re-search every tick here, since a failed path leaves navigation "done") and skips
        // the search while the current path still leads to the same carriage-frame block.
        mover.moveToward(target, mob.getNavigation().isDone());
    }
}
