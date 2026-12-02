package games.brennan.playermob.entity.goal;

import com.mojang.logging.LogUtils;
import games.brennan.playermob.compat.TrainConfinement;
import games.brennan.playermob.entity.PlayerMobEntity;
import games.brennan.playermob.entity.ReactionChannel;
import games.brennan.playermob.entity.goal.RepathBackoff.Outcome;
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

    private BlockPos lastFrameBlock;
    private boolean searchedThisRun;

    CarriageMover(PlayerMobEntity mob, String goalName, double speed, int baseInterval) {
        this.mob = mob;
        this.goalName = goalName;
        this.speed = speed;
        this.baseInterval = baseInterval;
    }

    /** Call from the goal's {@code start()}: forget the last target, keep the back-off. */
    void beginRun() {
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
        long now = mob.tickCount;
        if (!backoff.maySearch(now, wantsEarly)) {
            return;
        }
        int base = mob.reactTicks(ReactionChannel.MOVEMENT, baseInterval);
        PathNavigation nav = mob.getNavigation();
        BlockPos frameBlock = BlockPos.containing(TrainConfinement.toBlockFrame(mob, target));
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
        backoff.record(now, outcome, elapsed, base);
        log(outcome, elapsed, path, target);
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
