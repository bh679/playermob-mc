package games.brennan.playermob.entity.goal;

import com.mojang.logging.LogUtils;
import games.brennan.playermob.compat.TrainConfinement;
import games.brennan.playermob.entity.PlayerMobEntity;
import games.brennan.playermob.entity.ReactionChannel;
import games.brennan.playermob.entity.goal.RepathBackoff.Outcome;
import games.brennan.playermob.entity.goal.RepathBackoff.Progress;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

/**
 * Issues the path searches for the carriage goals ({@link AdvanceCarriageGoal},
 * {@link CrossGroupGapGoal}) and keeps them cheap. A Dungeon Train watchdog caught single
 * searches from these goals stalling the server for seconds.
 *
 * <ul>
 *   <li><b>Back-off</b> ({@link RepathBackoff}): a failed or partial path waits longer before
 *       the next search, and a slow search waits longest.</li>
 *   <li><b>Reuse</b>: while the navigation still follows a path and the target sits in the same
 *       block of the mob's carriage frame, nothing is searched. Sable keeps such a path in the
 *       carriage frame, so it stays valid while the train moves.</li>
 *   <li><b>Unloaded targets</b>: no search toward a target whose chunk is not loaded.</li>
 *   <li><b>Timing</b>: every search is timed. A search over {@link RepathBackoff#SLOW_SEARCH_NANOS}
 *       is logged at DEBUG. Set {@code -Dplayermob.carriagePathTiming=true} to log every search at INFO.</li>
 * </ul>
 *
 * <p>The back-off is kept across goal restarts, so a goal that times out and starts again does
 * not get a free search. Not thread-safe; one per goal, on the server thread.</p>
 */
final class CarriageMover {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final boolean LOG_ALL = Boolean.getBoolean("playermob.carriagePathTiming");

    private final PlayerMobEntity mob;
    private final String goalName;
    private final double speed;
    private final int baseInterval;
    private final RepathBackoff backoff = new RepathBackoff();

    /** Progress needed before a retry ahead of schedule after a partial path: one block. */
    private static final double PROGRESS_DIST_SQR = 1.0;

    private BlockPos lastFrameBlock;
    private Vec3 lastSearchFramePos;
    private boolean searchedThisRun;

    CarriageMover(PlayerMobEntity mob, String goalName, double speed, int baseInterval) {
        this.mob = mob;
        this.goalName = goalName;
        this.speed = speed;
        this.baseInterval = baseInterval;
    }

    /** Call from the goal's {@code start()}: forget the last target, keep the back-off. */
    void beginRun() {
        // lastSearchFramePos is kept: a mob that walked into a new room since its last search
        // has made progress, and may look again as soon as the next hop starts.
        lastFrameBlock = null;
        searchedThisRun = false;
    }

    /**
     * True once a search has actually run during this goal run, even one that found no path.
     * A skipped or deferred search does not count. {@link CrossGroupGapGoal} uses this so that
     * navigation left "done" by a search that never ran cannot be read as reaching the edge.
     */
    boolean searchedThisRun() {
        return searchedThisRun;
    }

    /**
     * Ask to move toward {@code target}, searching only if the schedule allows.
     *
     * @param wantsEarly the caller has a reason to look again now (goal start, navigation done)
     */
    void moveToward(Vec3 target, boolean wantsEarly) {
        if (target == null) {
            return;
        }
        if (!canPathNow()) {
            // Vanilla refuses to path off the ground and clears the current path when asked.
            // Wait for landing instead, without counting it as a failure.
            return;
        }
        long now = mob.tickCount;
        Vec3 framePos = TrainConfinement.toBlockFrame(mob, mob.position());
        Progress progress = progressSince(lastSearchFramePos, framePos);
        if (!backoff.maySearch(now, wantsEarly, progress)) {
            return;
        }
        int base = mob.reactTicks(ReactionChannel.MOVEMENT, baseInterval);
        PathNavigation nav = mob.getNavigation();
        // X/Z only: the targets take the mob's own Y, so a jump or step would otherwise
        // read as a new target and defeat reuse.
        Vec3 frameTarget = TrainConfinement.toBlockFrame(mob, target);
        BlockPos frameBlock = BlockPos.containing(frameTarget.x, 0.0, frameTarget.z);
        if (frameBlock.equals(lastFrameBlock) && nav.getPath() != null && !nav.isDone()) {
            backoff.recordReuse(now, base);
            return;
        }
        if (!mob.level().hasChunkAt(BlockPos.containing(target))) {
            backoff.record(now, Outcome.SKIPPED, 0L, base);
            log(Outcome.SKIPPED, 0L, null, target);
            return;
        }
        long t0 = System.nanoTime();
        nav.moveTo(target.x, target.y, target.z, speed);
        long elapsed = System.nanoTime() - t0;
        Path path = nav.getPath();
        Outcome outcome = path == null ? Outcome.FAILED : path.canReach() ? Outcome.COMPLETE : Outcome.PARTIAL;
        searchedThisRun = true;
        lastFrameBlock = frameBlock;
        lastSearchFramePos = framePos;
        backoff.record(now, outcome, elapsed, base, progress);
        log(outcome, elapsed, path, target);
    }

    /**
     * How far the mob got since its previous search, in the carriage frame. A mob with no
     * previous search gets {@link Progress#FIRST}, so its first search is never treated as
     * standing still.
     */
    static Progress progressSince(Vec3 lastSearchPos, Vec3 now) {
        if (lastSearchPos == null) {
            return Progress.FIRST;
        }
        return now.distanceToSqr(lastSearchPos) >= PROGRESS_DIST_SQR ? Progress.MOVED : Progress.STILL;
    }

    /** Mirrors {@code GroundPathNavigation.canUpdatePath}: on the ground, in liquid, or riding. */
    private boolean canPathNow() {
        return mob.onGround() || mob.isInWater() || mob.isInLava() || mob.isPassenger();
    }

    private void log(Outcome outcome, long elapsedNanos, Path path, Vec3 target) {
        boolean slow = elapsedNanos > RepathBackoff.SLOW_SEARCH_NANOS;
        if (!LOG_ALL && !(slow && LOGGER.isDebugEnabled())) {
            return;
        }
        String msg = "[CarriagePath] {} mob={} outcome={} ms={} nodes={} dist={} nextIn={}t";
        Object[] args = {
            goalName, mob.getId(), outcome, String.format("%.2f", elapsedNanos / 1.0e6),
            path == null ? 0 : path.getNodeCount(),
            String.format("%.1f", Math.sqrt(mob.distanceToSqr(target))), backoff.interval()
        };
        if (LOG_ALL) {
            LOGGER.info(msg, args);
        } else {
            LOGGER.debug(msg, args);
        }
    }
}
