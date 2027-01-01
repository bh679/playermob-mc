package games.brennan.playermob.entity.goal;

import games.brennan.playermob.compat.TrainConfinement;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

/**
 * The reusable ballistic carry-velocity leap across a Dungeon-Train inter-group gap,
 * extracted from {@link CrossGroupGapGoal} so both the forward-exploration crossing and the
 * flee escape ({@link FleeFromCategoryGoal}) share <em>one</em> tuned trajectory rather than
 * duplicating it (the trajectory tuning is delicate — see issue #54).
 *
 * <p><b>A sprint jump that moves with the train.</b> The train translates through world space
 * every tick, and an airborne mob is no longer carried by the ship — so the leap first
 * <em>measures the train's carry velocity</em> from the mob's own per-tick displacement while it
 * stands at the gap edge (a riding mob standing still is moved only by the train). The leap is then
 * a ballistic sprint jump <em>relative to the train</em>: a vanilla jump straight up plus a
 * sustained sprint toward the target, both on top of the carry, with gravity arcing it back down
 * onto the far group — exactly how a sprinting player crosses the gap. Staying genuinely airborne
 * (a real arc, not a floor-skim) matters: Sable only sticks a riding mob to a carriage while it is
 * grounded, so a low skim re-grounds on the origin and gets re-grabbed mid-leap.</p>
 *
 * <p><b>Sized to the gap.</b> The arc scales to the measured seam width
 * ({@link TrainConfinement#groupGapWidth}, read once at {@link #launch}), because Dungeon Train
 * v0.471.0 tightened inter-group gaps to ~0.4 blocks and a fixed ~3.8-block sprint leap across a
 * hand's-width seam looked absurd. A wide or unmeasurable gap keeps the original sprint-jump
 * values, so this is a no-op wherever the seam isn't measurably tight.</p>
 *
 * <p><b>Lifecycle</b> — single leap at a time, owned by one goal instance:</p>
 * <ol>
 *   <li>{@link #trackCarry} each tick while standing/settling at the gap edge.</li>
 *   <li>{@link #launch} to take off (freezes the carry, vanilla jump + sprint toward the target,
 *       and {@link PlayerMobEntity#setCrossingGap setCrossingGap(true)} so a passing hostile can't
 *       yank the mob mid-air).</li>
 *   <li>{@link #tickFlight} each tick while airborne — returns {@code true} once landed
 *       (re-boarded the far group, or reached the target room).</li>
 *   <li>{@link #reset} to clear state when the owning goal stops or re-arms. The owning goal is
 *       responsible for clearing {@code setCrossingGap(false)} (on landing and on its own stop).</li>
 * </ol>
 */
final class GapLeap {

    /** ~2.5 blocks: close enough to the target room centre to count as "arrived". */
    private static final double REACH_DISTANCE_SQR = 6.25;

    /** Airborne backstop (6s). The owning goal enforces it via {@link #flightTicks()}. */
    static final int FLIGHT_TIMEOUT_TICKS = 120;

    // Sprint-jump tuning. The leap is a ballistic arc, like a player: a vanilla jump straight up
    // plus a sustained sprint toward the target (air control), then gravity brings it down onto the
    // far group. The sprint is added on top of the train carry, so it tracks a moving train; it must
    // clear a normal carriage-group gap the way a sprinting player does. Confirmed via in-game
    // trajectory diagnostics (#54): the earlier "gentle floor-skim" re-grounded on the origin and
    // stalled, and a held-altitude hover floated too high and too far.
    static final double SPRINT_SPEED = 0.38; // horizontal sprint toward the target, on top of carry
    static final double LAUNCH_UP = 0.42;    // vanilla jump impulse; gravity arcs the rest

    // Gap-proportionate hop. Dungeon Train v0.471.0 tightened inter-group seams from ~1.0 blocks
    // to ~0.4 (min 0.3, max 0.5), which made the sprint jump above read as comically oversized: it
    // always travelled SPRINT_SPEED * airtime ~= 3.8 blocks regardless of the gap, because
    // launchVelocity normalises to a fixed speed and the target only sets *direction*, never
    // magnitude. For a measurably tight gap we scale both the impulse and the sustained speed to
    // the gap; a wide or unmeasurable gap keeps the exact values above, so the flee escape and any
    // older/wider spacing behave bit-identically to before.
    /** Gaps at or below this (blocks) get the small step-over hop. Covers DT's 0.3-0.5 plus AABB
     *  jitter, while leaving wider spacing on the proven sprint jump. */
    static final double SMALL_GAP_THRESHOLD = 1.5;
    /** Step-over impulse: ~7.5 ticks airborne, peak ~0.56 blocks. Deliberately kept well above
     *  skim height — per #54 a low skim re-grounds on the origin and gets re-grabbed mid-leap. */
    static final double HOP_UP = 0.30;
    /** Blocks past the far edge to aim for: the launch point is the nav-done position, short of
     *  the true edge, and the mob must land on deck rather than on the lip. Erring long means a
     *  slight overshoot onto the far deck rather than falling short into the gap. */
    static final double LANDING_MARGIN = 1.5;
    /** Speed floor, so a near-zero gap can't produce a hop so slow the train carry dominates. */
    static final double MIN_HOP_SPEED = 0.10;
    /** Vanilla gravity, for the airtime estimate. */
    static final double GRAVITY_PER_TICK = 0.08;
    /** Launch only this close (blocks) to the own group's edge. A hop is sized to land
     *  {@link #LANDING_MARGIN} past the far edge, and it reaches about
     *  {@code SPRINT_SPEED * airtime} ~= 2.85 blocks, so a launch further back lands on the origin
     *  group. Live-train diagnostics: launches 0.2-0.9 blocks out crossed, 4.7+ never did. */
    static final double LAUNCH_EDGE_MAX = 1.0;
    /** Where the mob walks to when navigation gave up short of the edge: this far inside it. */
    static final double EDGE_INSET = 0.4;
    /** Minimum ticks between path searches toward the own edge while closing in. */
    static final int CLOSE_IN_REPATH_TICKS = 10;
    /** Widest gap (blocks) worth leaping. The sprint jump reaches about 2.85 blocks, so a wider
     *  gap is not a seam but the end of the loaded train (DT's rolling window can leave the next
     *  group hundreds of blocks away); leaping it means falling off. Live train: a flee hop
     *  launched over a 187-block gap. */
    static final double MAX_LEAP_GAP = 2.5;

    /** What an approaching mob should do this tick. See {@link #approach}. */
    enum Approach {
        /** Keep following navigation (it may lead straight across a tight seam). */
        WALK,
        /** Navigation is done short of the edge: walking straight to the edge instead. */
        CLOSE_IN,
        /** At the edge with navigation done: settle, then {@link #launch}. */
        LAUNCH
    }

    /** Grace before the grounded-landing check, so the launch tick isn't read as a landing. */
    private static final int MIN_AIRBORNE_TICKS = 3;

    private boolean launched = false;
    /** Navigation to the far room gave up; now following a path to our own edge. */
    private boolean closingIn = false;
    private int closeInCooldown = 0;
    private boolean leftOrigin = false;
    private int flightTicks = 0;
    /** Sustained horizontal speed for the current hop, sized to the gap at {@link #launch}. */
    private double hopSpeed = SPRINT_SPEED;
    /** Which goal owns this leap, for the train diagnostics only. */
    private final String diagSource;

    GapLeap() {
        this("cross");
    }

    GapLeap(String diagSource) {
        this.diagSource = diagSource;
    }
    private Vec3 target;

    // Train carry tracking: the mob's world displacement per tick while riding == the
    // train's velocity. Measured during the approach/settle, frozen at launch, then added
    // to the flight velocity so the hop moves with the train.
    private boolean havePrevPos = false;
    private double prevX, prevY, prevZ;
    private Vec3 measuredCarry = Vec3.ZERO;
    private Vec3 launchCarry = Vec3.ZERO;

    /** True while closing in on the own edge by path (diagnostics). */
    boolean isClosingIn() {
        return closingIn;
    }

    /** True once {@link #launch} has fired and before {@link #reset}. */
    boolean isLaunched() {
        return launched;
    }

    /** Ticks elapsed since launch; {@code 0} until launched. The owning goal compares this
     *  against {@link #FLIGHT_TIMEOUT_TICKS} in its {@code canContinueToUse}. */
    int flightTicks() {
        return flightTicks;
    }

    /**
     * Measure the train's per-tick carry from the mob's world displacement. Call each tick while
     * the mob walks to / settles at the gap edge; while settled (not walking) the displacement is
     * pure carry, which is what {@link #launch} freezes.
     */
    void trackCarry(PlayerMobEntity mob) {
        if (havePrevPos) {
            measuredCarry = new Vec3(mob.getX() - prevX, mob.getY() - prevY, mob.getZ() - prevZ);
        }
        prevX = mob.getX();
        prevY = mob.getY();
        prevZ = mob.getZ();
        havePrevPos = true;
    }

    /**
     * Decide this approach tick. Navigation cannot path across the seam (without a cross-sub-level
     * pathfinder), so its partial path can end anywhere on the origin group, even at the far end.
     * Launching from there lands back on the origin. So the mob launches only within
     * {@link #LAUNCH_EDGE_MAX} of its own edge, and when navigation stops short it walks straight
     * to the edge first. Off a train (no group box) the old rule stands: launch once navigation
     * is done.
     *
     * @param navDone navigation is done (and, where the caller tracks it, a search really ran)
     * @param speed   move speed for the straight walk to the edge
     */
    Approach approach(PlayerMobEntity mob, int dir, boolean navDone, double speed) {
        double edge = TrainConfinement.ownEdgeDistance(mob, dir);
        Step step = decide(edge, mob.onGround(), closingIn, !mob.getNavigation().isDone(), navDone);
        switch (step) {
            case LAUNCH:
                return Approach.LAUNCH;
            case WALK:
                return Approach.WALK;
            case HOLD:
                return Approach.CLOSE_IN;
            default:
                break;
        }
        // Navigation to the far room gave up short of the edge. Path to our own edge instead: the
        // point is inside this group, so the path is complete, and it goes through the end door
        // (the door reflex only opens doors on the mob's path; a straight walk rammed it shut).
        if (--closeInCooldown <= 0) {
            closeInCooldown = CLOSE_IN_REPATH_TICKS;
            Vec3 edgePoint = TrainConfinement.ownEdgePoint(mob, dir, EDGE_INSET);
            if (edgePoint != null) {
                walkToEdge(mob, edgePoint, speed);
            }
        }
        closingIn = true;
        return Approach.CLOSE_IN;
    }

    /**
     * Path onto the edge block itself. A plain {@code moveTo} counts as arrived one block short, which
     * can leave the mob up to two blocks from the edge: too far to launch, with nowhere left to walk.
     */
    private static void walkToEdge(PlayerMobEntity mob, Vec3 edgePoint, double speed) {
        Path exact = mob.getNavigation().createPath(edgePoint.x, edgePoint.y, edgePoint.z, 0);
        if (exact != null && exact.canReach()) {
            mob.getNavigation().moveTo(exact, speed);
        } else {
            mob.getNavigation().moveTo(edgePoint.x, edgePoint.y, edgePoint.z, speed);
        }
    }

    /** One approach tick's decision; see {@link #decide}. */
    enum Step { LAUNCH, WALK, HOLD, CLOSE_IN }

    /**
     * Pure core of {@link #approach}.
     *
     * <ul>
     *   <li>Off a train (unknown edge): launch once navigation is done, as before.</li>
     *   <li>At the edge ({@code edge <= LAUNCH_EDGE_MAX}): launch from the ground, otherwise hold.
     *       This comes before any navigation check: with a cross-sub-level pathfinder the path
     *       stays partial (never "done") at a seam it cannot cross, and a mob that waited for it
     *       stood at the edge until another goal took over.</li>
     *   <li>Already closing in and still pathing: hold. Not closing in and navigation still
     *       going: walk on.</li>
     *   <li>Otherwise navigation stopped short: start closing in on the edge.</li>
     * </ul>
     */
    static Step decide(double edge, boolean onGround, boolean closingIn, boolean pathing, boolean navDone) {
        if (edge == TrainConfinement.UNKNOWN_GAP) {
            return navDone ? Step.LAUNCH : Step.WALK;
        }
        if (edge <= LAUNCH_EDGE_MAX) {
            // Only from the ground: a hop launched mid-air (a step or a bump) flew long and
            // drifted off the side of the pad in the live-train runs.
            return onGround ? Step.LAUNCH : Step.HOLD;
        }
        if (closingIn && pathing) {
            return Step.HOLD; // still following the path to our own edge
        }
        if (!closingIn && !navDone) {
            return Step.WALK;
        }
        return Step.CLOSE_IN;
    }

    /**
     * Takeoff toward {@code target}: a sprint toward it plus the frozen train carry, with a jump
     * up. From here gravity does the arc (see {@link #tickFlight}) — a normal player sprint jump.
     * Marks the mob as crossing so the leap can't be preempted mid-air.
     *
     * <p>The arc is sized to {@code gapWidth} (blocks, from
     * {@link TrainConfinement#groupGapWidth}): a tight Dungeon-Train seam gets a small step-over,
     * a wide or {@link TrainConfinement#UNKNOWN_GAP} one the full sprint jump. The gap is read
     * once, here — like the carry it is frozen for the flight, never re-queried mid-air.</p>
     */
    void launch(PlayerMobEntity mob, Vec3 target, double gapWidth) {
        this.launched = true;
        this.leftOrigin = false;
        this.flightTicks = 0;
        this.target = target;
        // Freeze the train's carry velocity for the airborne phase - but not for a tight seam. Live
        // Dungeon Train flight data showed Sable keeps carrying an airborne rider with the train
        // (every hop tick moved hop + 0.10 along X, the train's speed, in both directions), so the
        // "carry" measured at the edge was only the mob's own walking speed. Adding it threw the
        // hop 3-5 blocks deep or off the side of the pad. A wide or unknown gap keeps it unchanged.
        this.launchCarry = isSmallGap(gapWidth) ? Vec3.ZERO : measuredCarry;
        double rise = hopRise(gapWidth);
        int dir = target.x >= mob.getX() ? 1 : -1;
        this.hopSpeed = hopSpeed(gapWidth, rise, TrainConfinement.farEdgeDistance(mob, dir));
        TrainMotionDiag.launch(mob, diagSource, target, gapWidth, hopSpeed, rise, launchCarry);
        mob.setCrossingGap(true);
        mob.getNavigation().stop();
        Vec3 fwd = launchVelocity(mob.position(), target, hopSpeed, 0.0);
        mob.setDeltaMovement(launchCarry.x + fwd.x, rise, launchCarry.z + fwd.z);
    }

    /**
     * Advance the airborne hop one tick: sustain the sprint toward the (carry-tracked) far group
     * on top of the carry, leaving the vertical to gravity.
     *
     * @return {@code true} once landed — the caller should stop / transition (and clear
     *         {@code setCrossingGap(false)}). The caller is also responsible for the flight-timeout
     *         backstop via {@link #flightTicks()}.
     */
    boolean tickFlight(PlayerMobEntity mob) {
        flightTicks++;
        TrainMotionDiag.flight(mob, launchCarry, hopSpeed);

        // Back on solid ground: the reliable landing signal for a small hop. Neither signal below
        // fires at a tight seam — the mob's AABB may never leave a carriage box (so leftOrigin
        // never sets) and a short hop never gets within REACH_DISTANCE_SQR of the far room's
        // *centre* — which would strand the goal until FLIGHT_TIMEOUT_TICKS. MIN_AIRBORNE_TICKS
        // covers the launch tick itself; a mid-flight roof landing means we're already across.
        if (flightTicks >= MIN_AIRBORNE_TICKS && mob.onGround()) {
            return true;
        }

        boolean confined = TrainConfinement.isConfined(mob);

        // Landed? Check first, against last tick's target. Either we re-boarded a group after
        // leaving the origin's footprint, or we reached the target room (covers a gap small enough
        // we never left a box). Re-boarding is the primary signal and needs no target precision.
        if (!confined) {
            leftOrigin = true;
        } else if (leftOrigin
                || (target != null && mob.distanceToSqr(target.x, target.y, target.z) < REACH_DISTANCE_SQR)) {
            return true;
        }

        // Track the moving far group by advancing the frozen launch target by the train carry —
        // never re-resolve the group target mid-air: once the mob drifts it can latch onto a farther
        // group and the aim jumps (seen in diagnostics: horiz leapt 8 -> 40).
        if (target == null) {
            return true;
        }
        target = target.add(launchCarry);
        mob.getLookControl().setLookAt(target.x, target.y, target.z);

        Vec3 fwd = launchVelocity(mob.position(), target, hopSpeed, 0.0);
        Vec3 v = mob.getDeltaMovement();
        mob.setDeltaMovement(launchCarry.x + fwd.x, v.y, launchCarry.z + fwd.z);
        return false;
    }

    /** Clear all leap state so the owning goal can re-arm. Does not touch the mob's
     *  {@code crossingGap} flag — the owning goal clears that. */
    void reset() {
        reset(null);
    }

    /** {@link #reset()}, also closing {@code mob}'s leap diagnostics if a leap was in flight. */
    void reset(PlayerMobEntity mob) {
        if (mob != null && launched) {
            TrainMotionDiag.reset(mob);
        }
        launched = false;
        closingIn = false;
        closeInCooldown = 0;
        leftOrigin = false;
        flightTicks = 0;
        target = null;
        havePrevPos = false;
        measuredCarry = Vec3.ZERO;
        launchCarry = Vec3.ZERO;
        hopSpeed = SPRINT_SPEED;
    }

    /**
     * Vertical launch impulse for a gap of {@code gapWidth} blocks: a small step-over rise for a
     * measurably tight seam, the full sprint-jump impulse for a wide gap or an unmeasurable one
     * ({@link TrainConfinement#UNKNOWN_GAP}, i.e. off-train or without Dungeon Train).
     *
     * <p>Pure function of its input, so the trajectory tuning stays unit-testable — the same
     * reason {@link #launchVelocity} is static.</p>
     */
    static double hopRise(double gapWidth) {
        return isSmallGap(gapWidth) ? HOP_UP : LAUNCH_UP;
    }

    /**
     * Horizontal speed that carries the mob {@code gapWidth + LANDING_MARGIN} blocks during the
     * airtime of a {@code vy} impulse under vanilla gravity, clamped to
     * {@code [MIN_HOP_SPEED, SPRINT_SPEED]}. A wide or unmeasurable gap yields the full sprint
     * speed unchanged.
     *
     * <p>Airtime for an impulse {@code vy} is {@code 2 * vy / GRAVITY_PER_TICK} ticks (up and back
     * down to launch height), so distance is {@code speed * airtime} — invert that for the speed
     * that just covers the gap plus the landing margin.</p>
     */
    static double hopSpeed(double gapWidth, double vy) {
        return hopSpeed(gapWidth, vy, TrainConfinement.UNKNOWN_GAP);
    }

    /**
     * As {@link #hopSpeed(double, double)}, but when the distance to the far group's near edge is
     * known the hop covers <em>that</em> plus {@link #LANDING_MARGIN}, not just the seam: the mob
     * launches up to {@link #LAUNCH_EDGE_MAX} short of its own edge. A wide or unmeasurable gap
     * still yields the full sprint speed unchanged.
     */
    static double hopSpeed(double gapWidth, double vy, double farEdgeDistance) {
        if (!isSmallGap(gapWidth)) {
            return SPRINT_SPEED;
        }
        double airTicks = 2.0 * vy / GRAVITY_PER_TICK;
        double span = farEdgeDistance >= gapWidth ? farEdgeDistance : gapWidth;
        double needed = span + LANDING_MARGIN;
        return Math.min(SPRINT_SPEED, Math.max(MIN_HOP_SPEED, needed / airTicks));
    }

    /**
     * Whether a gap of {@code gapWidth} blocks can be leapt at all. An unmeasurable gap
     * ({@link TrainConfinement#UNKNOWN_GAP}) keeps the old behaviour and is leapt; a measured gap
     * wider than {@link #MAX_LEAP_GAP} is the end of the train, not a seam. Pure.
     */
    public static boolean isLeapable(double gapWidth) {
        return gapWidth < 0.0 || gapWidth <= MAX_LEAP_GAP;
    }

    /** A gap small enough to step over: measurable (non-negative) and within the threshold. */
    private static boolean isSmallGap(double gapWidth) {
        return gapWidth >= 0.0 && gapWidth <= SMALL_GAP_THRESHOLD;
    }

    /**
     * Velocity that carries an entity at {@code from} toward {@code to} at
     * {@code horizontalSpeed} blocks/tick in the XZ plane, with vertical component
     * {@code vy}. Degenerate (target directly above/below) yields a purely vertical
     * vector. Pure function of its inputs — the hop's sprint aim is unit-tested through it.
     */
    static Vec3 launchVelocity(Vec3 from, Vec3 to, double horizontalSpeed, double vy) {
        double dx = to.x - from.x;
        double dz = to.z - from.z;
        double flat = Math.sqrt(dx * dx + dz * dz);
        if (flat < 1.0e-4) {
            return new Vec3(0.0, vy, 0.0);
        }
        double scale = horizontalSpeed / flat;
        return new Vec3(dx * scale, vy, dz * scale);
    }
}
