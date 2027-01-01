package games.brennan.playermob.entity.goal;

import games.brennan.playermob.entity.ReactionChannel;
import games.brennan.playermob.compat.TrainConfinement;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * On a Dungeon Train, carry the mob across the physical gap between two carriage
 * groups, so it keeps marching toward carriage 0 past a group boundary.
 *
 * <p><b>Where this fits.</b> {@link AdvanceCarriageGoal} walks the mob room-to-room
 * <em>within</em> a group and stops when the next room would be in another group
 * ({@link TrainConfinement#nextCarriageTarget} returns {@code null} — a physical gap,
 * separate Sable sub-levels). This goal takes over at exactly that point: it aims at
 * the adjacent group's nearest room ({@link TrainConfinement#nextGroupTarget}), walks
 * to the gap edge, then <em>hops</em> across via {@link GapLeap} and resumes within-group
 * marching on the far side. Both goals sit at priority 7 and share {@code Flag.MOVE}; they
 * are mutually exclusive because this one only engages once {@code nextCarriageTarget} is
 * {@code null}.</p>
 *
 * <p>The hop itself — a ballistic sprint jump that moves with the train (issue #54) — lives
 * in {@link GapLeap}, shared with the flee escape ({@link FleeFromCategoryGoal}). While
 * committed to a hop the mob declines new combat targets
 * ({@link PlayerMobEntity#setCrossingGap}) so a passing hostile can't abandon it mid-air, and
 * the latched {@link PlayerMobEntity#getTrainExploreDir()} is never reset, so the mob keeps the
 * same fixed direction on the far side. The approach follows
 * {@link PlayerMobEntity#effectiveTrainMarchDir()}, so a mob crossing toward a player it loves aims
 * at the group nearest that player.</p>
 *
 * <p><b>Catch-up.</b> A second instance sits beside {@link FollowLovedOneGoal} at priority 2 and only
 * runs while a loved player is far away beyond the gap ({@link LovedPlayerSeam#shouldCatchUp}), so
 * following can jump instead of waiting at the edge.</p>
 *
 * <p>Off a train (always on Fabric/Forge, and on NeoForge without Dungeon Train)
 * {@link TrainConfinement#nextGroupTarget} is {@code null} and this goal never engages,
 * so behaviour is unchanged.</p>
 */
public final class CrossGroupGapGoal extends Goal implements DescribableGoal {

    private static final int APPROACH_TIMEOUT_TICKS = 200; // 10s to reach the gap edge
    private static final int REPATH_INTERVAL = 10;         // re-issue approach moveTo every 0.5s
    private static final int SETTLE_TICKS = 3;             // nav done at the edge this long → hop (and carry is clean)
    private static final int POST_VISIT_COOLDOWN = 10;     // 0.5s after a crossing before rescanning
    private static final int EMPTY_SCAN_COOLDOWN = 20;     // 1s between checks when off-train / not latched
    private static final int BOUNDARY_COOLDOWN = 40;       // 2s when there's no further group to cross to
    private static final int WALKED_ACROSS_CHECK_TICKS = 5; // how often to check for a walked-over seam

    private final PlayerMobEntity mob;
    private final double moveSpeed;
    /** Only crosses to catch up with a loved player; see {@link LovedPlayerSeam#shouldCatchUp}. */
    private final boolean catchUpOnly;
    private final GapLeap leap = new GapLeap();

    private final ScanCooldown scanCooldown = new ScanCooldown();
    private int phaseTicks = 0;
    private int settleTicks = 0;
    /** Set when this run is over (landed, walked across, or lost the far group). The goal selector
     *  then ends it through {@link #canContinueToUse}; calling {@link #stop} from {@link #tick}
     *  left the goal running, so it relaunched at once from wherever it had landed. */
    private boolean finished = false;
    /** Lowest room index of the group this run started on, or {@code NO_CARRIAGE}. */
    private int originGroup = TrainConfinement.NO_CARRIAGE;
    private final CarriageMover mover;
    private final DeckHoleCrossing holeCrossing;
    private Vec3 target;

    public CrossGroupGapGoal(PlayerMobEntity mob, double moveSpeed) {
        this(mob, moveSpeed, false);
    }

    /** The instance that jumps toward a loved player who is far ahead; see the class comment. */
    public static CrossGroupGapGoal catchingUp(PlayerMobEntity mob, double moveSpeed) {
        return new CrossGroupGapGoal(mob, moveSpeed, true);
    }

    private CrossGroupGapGoal(PlayerMobEntity mob, double moveSpeed, boolean catchUpOnly) {
        this.mob = mob;
        this.moveSpeed = moveSpeed;
        this.catchUpOnly = catchUpOnly;
        this.mover = new CarriageMover(mob, "cross-gap", moveSpeed, REPATH_INTERVAL);
        this.holeCrossing = new DeckHoleCrossing(mob, moveSpeed);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public String objective() {
        return "Crossing gap";
    }

    @Override
    public String subObjective() {
        return leap.isLaunched() ? "leaping" : "approaching edge";
    }

    @Override
    public boolean canUse() {
        if (!scanCooldown.ready(mob.tickCount)) {
            return false;
        }
        if (!TrainConfinement.isConfined(mob)) {
            scanCooldown.arm(mob.tickCount, mob.reactTicks(ReactionChannel.MOVEMENT, EMPTY_SCAN_COOLDOWN));
            return false;
        }
        if (mob.getTarget() != null) {
            return false; // combat preempts — recheck promptly once it's over
        }
        if (catchUpOnly && !LovedPlayerSeam.shouldCatchUp(mob)) {
            return false; // cheap without a loved player aboard, and following waits on this answer
        }
        int dir = mob.effectiveTrainMarchDir();
        if (dir == 0) {
            scanCooldown.arm(mob.tickCount, mob.reactTicks(ReactionChannel.MOVEMENT, EMPTY_SCAN_COOLDOWN)); // not latched yet, or a loved player shares our carriage (idle with them)
            return false;
        }
        if (TrainConfinement.nextCarriageTarget(mob, dir) != null) {
            // Still rooms to explore within this group — that's AdvanceCarriageGoal's job.
            scanCooldown.arm(mob.tickCount, mob.reactTicks(ReactionChannel.MOVEMENT, EMPTY_SCAN_COOLDOWN));
            return false;
        }
        Vec3 next = TrainConfinement.nextGroupTarget(mob, dir);
        double gap = next == null ? TrainConfinement.UNKNOWN_GAP : TrainConfinement.groupGapWidth(mob, dir);
        if (next != null && !GapLeap.isLeapable(gap)) {
            TrainMotionDiag.tooWide(mob, "cross", dir, gap);
        }
        if (next == null || !GapLeap.isLeapable(gap)) {
            // Genuine end of the train this way, or the next group is too far to reach (DT's
            // rolling window has not closed the gap yet): don't leap off the end.
            scanCooldown.arm(mob.tickCount, BOUNDARY_COOLDOWN);
            return false;
        }
        target = next;
        return true;
    }

    /** A more urgent goal waits until a jump, over a hole or the gap, has landed; without steering the mob would drop into it. */
    @Override
    public boolean isInterruptable() {
        return !holeCrossing.isJumping() && !leap.isLaunched();
    }

    @Override
    public boolean canContinueToUse() {
        if (finished || !mob.isAlive() || mob.isDeadOrDying()) {
            return false;
        }
        if (holeCrossing.isJumping()) {
            return true;   // never abandoned over a hole
        }
        if (!leap.isLaunched()) {
            // Walking to the gap edge: still on the origin group, no combat, not timed out.
            return mob.getTarget() == null
                && TrainConfinement.isConfined(mob)
                && phaseTicks <= APPROACH_TIMEOUT_TICKS;
        }
        // Committed to the hop: finish crossing (a bounded window) even if a target
        // appears, so the mob is never abandoned mid-gap.
        return leap.flightTicks() <= GapLeap.FLIGHT_TIMEOUT_TICKS;
    }

    @Override
    public void start() {
        TrainMotionDiag.marchStarted(mob, "cross");
        phaseTicks = 0;
        settleTicks = 0;
        finished = false;
        var under = TrainConfinement.groupBoxUnder(mob);
        originGroup = under == null ? TrainConfinement.NO_CARRIAGE : under.lowPIdx();
        leap.reset(mob);
        mob.setMarchingCarriages(true); // the door reflex may assume the train axis while we walk
        mover.beginRun();
        mover.moveToward(target, true);
    }

    @Override
    public void stop() {
        if (!leap.isLaunched()) {
            TrainMotionDiag.approachEnd(mob, mob.effectiveTrainMarchDir(), phaseTicks, finished,
                leap.isClosingIn(), mob.getNavigation().getPath());
        }
        holeCrossing.reset();
        mob.getNavigation().stop();
        mob.setCrossingGap(false);
        mob.setMarchingCarriages(false);
        leap.reset(mob);
        target = null;
        phaseTicks = 0;
        settleTicks = 0;
        finished = false;
        originGroup = TrainConfinement.NO_CARRIAGE;
        scanCooldown.arm(mob.tickCount, mob.reactTicks(ReactionChannel.MOVEMENT, POST_VISIT_COOLDOWN));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        if (finished) {
            return;
        }
        if (leap.isLaunched()) {
            if (leap.tickFlight(mob)) {
                finish();
            }
        } else {
            tickApproach();
        }
    }

    /** Walk to the gap edge, tracking the train's carry velocity, then hop once settled. */
    private void tickApproach() {
        if (holeCrossing.tick(mob.effectiveTrainMarchDir())) {
            settleTicks = 0;
            return;   // getting over a hole in the floor has its own time limit
        }
        phaseTicks++;
        leap.trackCarry(mob);

        int dir = mob.effectiveTrainMarchDir();
        Vec3 next = dir == 0 ? null : TrainConfinement.nextGroupTarget(mob, dir);
        if (next == null) {
            finish(); // lost the adjacent group (or a loved player now shares our carriage)
            return;
        }
        if (walkedAcross()) {
            finish(); // a cross-sub-level pathfinder walked us over the seam: march on from here
            return;
        }
        target = next;
        mob.getLookControl().setLookAt(target.x, target.y, target.z);

        // Vanilla navigation can't path over the gap, so it stops at the near edge and reports
        // done. (With Sable Pathfinder or Sable Mob Paths the path can lead straight across a
        // narrow gap, and the mob simply walks over.) A few ticks of "done at the edge" means
        // we're as close as we can walk (and the carry reading is clean), so hop from here.
        // "Done" only counts once a search has actually run this approach: a deferred or
        // skipped search leaves navigation done without the mob having walked anywhere.
        // GapLeap.approach launches only at the edge: a partial path can end anywhere on this
        // group, and a hop from there lands back on it. When navigation stops short, the mob walks
        // straight to the edge first.
        boolean navDone = mob.getNavigation().isDone() && mover.searchedThisRun();
        switch (leap.approach(mob, dir, navDone, moveSpeed)) {
            case LAUNCH -> {
                if (++settleTicks >= SETTLE_TICKS) {
                    leap.launch(mob, target, TrainConfinement.groupGapWidth(mob, dir));
                }
            }
            case CLOSE_IN -> settleTicks = 0;
            case WALK -> {
                settleTicks = 0;
                mover.moveToward(target, false);
            }
        }
    }

    /** True once the mob stands on a different group from the one this run started on. */
    private boolean walkedAcross() {
        // groupBoxUnder scans every carriage (it must tell groups apart at a tight seam, which the
        // memoised lookup cannot), so check only every few ticks.
        if (originGroup == TrainConfinement.NO_CARRIAGE || phaseTicks % WALKED_ACROSS_CHECK_TICKS != 0) {
            return false;
        }
        var under = TrainConfinement.groupBoxUnder(mob);
        return under != null && under.lowPIdx() != originGroup;
    }

    /** End this run; the goal selector calls {@link #stop} next tick via {@link #canContinueToUse}. */
    private void finish() {
        finished = true;
        mob.getNavigation().stop();
        mob.setCrossingGap(false);
    }
}
