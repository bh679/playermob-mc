package games.brennan.playermob.entity.goal;

import com.mojang.logging.LogUtils;
import games.brennan.playermob.compat.TrainConfinement;
import games.brennan.playermob.compat.TrainEnvironment.GroupBox;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Log-only diagnostics for PlayerMob motion on a Dungeon Train: gap leaps and falls. Off by
 * default; {@code -Dplayermob.trainDiag=true} turns every line on at INFO. The live-train A/B
 * harness reads these lines, so their format is a contract with its {@code analyze.py}.
 *
 * <ul>
 *   <li>{@code [GapDiag] LAUNCH}: where the hop starts relative to both group edges.</li>
 *   <li>{@code [GapDiag] FLIGHT}: per-tick X travel against what the hop asked for.</li>
 *   <li>{@code [GapDiag] END}: the group under the mob at first ground contact. {@code crossed}
 *       means a different group from launch; {@code origin} the same; {@code seam} neither;
 *       {@code off} not on the train. This does not trust {@link GapLeap}'s own landing check.</li>
 *   <li>{@code [GapDiag] RESUME}: ticks from a {@code crossed} landing until a march goal starts
 *       again; the gap between them is time the mob stood idle on the new group.</li>
 *   <li>{@code [FallDiag]}: a mob that was on the train is no longer on it.</li>
 *   <li>{@code [TrainDiag] SAMPLE}: one line per mob per minute, for falls per mob-minute.</li>
 * </ul>
 *
 * <p>Server thread only. State is keyed weakly by mob, so it vanishes with the mob.</p>
 */
public final class TrainMotionDiag {

    private static final Logger LOGGER = LogUtils.getLogger();
    public static final boolean ENABLED = Boolean.getBoolean("playermob.trainDiag");

    /** Flight ticks logged per leap; the rest are summarised in END. */
    private static final int MAX_FLIGHT_LINES = 24;
    /** First flight tick whose ground contact counts as the landing (the launch tick is grounded). */
    private static final int MIN_LANDING_TICK = 2;
    /** Sample period: every 10 s, so carriages advanced per mob-minute resolves room-to-room moves. */
    public static final int SAMPLE_INTERVAL_TICKS = 200;

    private static final Map<PlayerMobEntity, Leap> LEAPS = new WeakHashMap<>();
    private static final Map<PlayerMobEntity, Integer> LAST_LAUNCH_TICK = new WeakHashMap<>();
    /** Tick of the last {@code crossed} landing that no march goal has followed up yet. */
    private static final Map<PlayerMobEntity, Integer> CROSSED_AT = new WeakHashMap<>();

    private TrainMotionDiag() {}

    private static final class Leap {
        final int originLow;
        final int dir;
        int ticks;
        double prevX;
        boolean ended;

        Leap(int originLow, int dir, double x) {
            this.originLow = originLow;
            this.dir = dir;
            this.prevX = x;
        }
    }

    /** Call at the very top of {@link GapLeap#launch}, before navigation is stopped. */
    static void launch(PlayerMobEntity mob, String source, Vec3 target, double gapWidth, double hopSpeed, double rise, Vec3 carry) {
        if (!ENABLED) {
            return;
        }
        int dir = target.x >= mob.getX() ? 1 : -1;
        GroupBox own = TrainConfinement.groupBox(mob);
        GroupBox far = TrainConfinement.adjacentGroupBox(mob, dir);
        double x = mob.getX();
        String ownEdge = "na", farEdge = "na", pastFar = "na", zOff = "na", halfW = "na", len = "na", rooms = "na";
        if (own != null) {
            ownEdge = f(dir < 0 ? x - own.minX() : own.maxX() - x);
            zOff = f(mob.getZ() - (own.minZ() + own.maxZ()) / 2.0);
            halfW = f((own.maxZ() - own.minZ()) / 2.0);
            len = f(own.maxX() - own.minX());
            rooms = Integer.toString(own.rooms());
        }
        if (far != null) {
            double edge = dir < 0 ? far.maxX() : far.minX();
            farEdge = f(Math.abs(edge - x));
            pastFar = f((target.x - edge) * dir);
        }
        Path path = mob.getNavigation().getPath();
        String pathState = path == null ? "none" : path.canReach() ? "complete" : "partial";
        LOGGER.info("[GapDiag] LAUNCH mob={} goal={} dir={} gap={} hopSpeed={} rise={} ownEdge={} farEdge={} pastFar={} "
                + "zOff={} halfW={} len={} rooms={} carryX={} path={} onGround={}",
            mob.getId(), source, dir, f(gapWidth), f(hopSpeed), f(rise), ownEdge, farEdge, pastFar,
            zOff, halfW, len, rooms, f(carry.x), pathState, mob.onGround());
        LEAPS.put(mob, new Leap(own == null ? Integer.MIN_VALUE : own.lowPIdx(), dir, x));
        LAST_LAUNCH_TICK.put(mob, mob.tickCount);
    }

    /** Whether {@code mob} launched a leap in the last {@code ticks} ticks. */
    static boolean leaptWithin(PlayerMobEntity mob, int ticks) {
        Integer launched = LAST_LAUNCH_TICK.get(mob);
        return launched != null && mob.tickCount - launched <= ticks;
    }

    /** Call at the top of {@link GapLeap#tickFlight}, before its own landing check. */
    static void flight(PlayerMobEntity mob, Vec3 carry, double hopSpeed) {
        if (!ENABLED) {
            return;
        }
        Leap leap = LEAPS.get(mob);
        if (leap == null || leap.ended) {
            return;
        }
        leap.ticks++;
        double dx = mob.getX() - leap.prevX;
        leap.prevX = mob.getX();
        GroupBox under = TrainConfinement.groupBoxUnder(mob);
        if (leap.ticks <= MAX_FLIGHT_LINES) {
            LOGGER.info("[GapDiag] FLIGHT mob={} t={} dx={} carryX={} hop={} vy={} onGround={} under={}",
                mob.getId(), leap.ticks, f(dx), f(carry.x), f(hopSpeed * leap.dir),
                f(mob.getDeltaMovement().y), mob.onGround(), under == null ? "none" : under.lowPIdx());
        }
        if (leap.ticks >= MIN_LANDING_TICK && mob.onGround()) {
            end(mob, leap, "ground");
        }
    }

    /** Call when the owning goal resets the leap: logs a leap that never touched ground. */
    static void reset(PlayerMobEntity mob) {
        if (!ENABLED) {
            return;
        }
        Leap leap = LEAPS.remove(mob);
        if (leap != null && !leap.ended) {
            end(mob, leap, "reset");
        }
    }

    private static void end(PlayerMobEntity mob, Leap leap, String how) {
        leap.ended = true;
        GroupBox under = TrainConfinement.groupBoxUnder(mob);
        String outcome;
        if (!TrainConfinement.isConfined(mob)) {
            outcome = "off";
        } else if (under == null) {
            outcome = "seam";
        } else if (under.lowPIdx() != leap.originLow) {
            outcome = "crossed";
        } else {
            outcome = "origin";
        }
        // How far past the landing group's near edge the mob came down (blocks into its deck).
        String into = "na";
        if (under != null) {
            into = f(leap.dir < 0 ? under.maxX() - mob.getX() : mob.getX() - under.minX());
        }
        LOGGER.info("[GapDiag] END mob={} outcome={} how={} ticks={} dir={} into={}",
            mob.getId(), outcome, how, leap.ticks, leap.dir, into);
        if ("crossed".equals(outcome)) {
            CROSSED_AT.put(mob, mob.tickCount);
        } else {
            CROSSED_AT.remove(mob);
        }
    }

    /** Call when a march goal ({@link AdvanceCarriageGoal} or {@link CrossGroupGapGoal}) starts. */
    static void marchStarted(PlayerMobEntity mob, String goal) {
        if (!ENABLED) {
            return;
        }
        Integer crossedAt = CROSSED_AT.remove(mob);
        if (crossedAt != null) {
            LOGGER.info("[GapDiag] RESUME mob={} goal={} ticks={}", mob.getId(), goal, mob.tickCount - crossedAt);
        }
    }

    /** Call when a gap approach ends without a leap: where the mob got to, and why it stopped. */
    static void approachEnd(PlayerMobEntity mob, int dir, int ticks, boolean finished, boolean closingIn, Path path) {
        if (!ENABLED) {
            return;
        }
        double edge = TrainConfinement.ownEdgeDistance(mob, dir);
        String pathState = path == null ? "none" : path.canReach() ? "complete" : "partial";
        LOGGER.info("[GapDiag] APPROACH_END mob={} dir={} ticks={} finished={} closingIn={} ownEdge={} path={} "
                + "onGround={} target={} confined={}",
            mob.getId(), dir, ticks, finished, closingIn, f(edge), pathState, mob.onGround(),
            mob.getTarget() != null, TrainConfinement.isConfined(mob));
    }

    /** Call when a goal refuses to leap because the next group is too far to reach. */
    static void tooWide(PlayerMobEntity mob, String source, int dir, double gapWidth) {
        if (ENABLED) {
            LOGGER.info("[GapDiag] TOO_WIDE mob={} goal={} dir={} gap={} ownEdge={}", mob.getId(), source, dir,
                f(gapWidth), f(TrainConfinement.ownEdgeDistance(mob, dir)));
        }
    }

    /** Call when the flee escape begins or ends its gap leap ({@code event} is begin or end:reason). */
    static void fleeLeap(PlayerMobEntity mob, String event, int dir, int ticks) {
        if (!ENABLED) {
            return;
        }
        GroupBox own = TrainConfinement.groupBox(mob);
        String zOff = own == null ? "na" : f(mob.getZ() - (own.minZ() + own.maxZ()) / 2.0);
        LOGGER.info("[GapDiag] FLEE mob={} event={} dir={} ticks={} ownEdge={} zOff={} launched={}",
            mob.getId(), event, dir, ticks, dir == 0 ? "na" : f(TrainConfinement.ownEdgeDistance(mob, dir)),
            zOff, LEAPS.containsKey(mob));
    }

    /**
     * Call when a mob that was on the train last tick no longer is.
     *
     * @param goals running goals on the last tick the mob was aboard
     * @param last  the group under the mob on that tick, or {@code null}
     */
    public static void fell(PlayerMobEntity mob, String goals, GroupBox last) {
        if (!ENABLED) {
            return;
        }
        Integer launched = LAST_LAUNCH_TICK.get(mob);
        String sinceLaunch = launched == null ? "never" : Integer.toString(mob.tickCount - launched);
        String xInto = "na", len = "na", zOff = "na", halfW = "na", yAbove = "na", rooms = "na";
        if (last != null) {
            xInto = f(mob.getX() - last.minX());
            len = f(last.maxX() - last.minX());
            zOff = f(mob.getZ() - (last.minZ() + last.maxZ()) / 2.0);
            halfW = f((last.maxZ() - last.minZ()) / 2.0);
            yAbove = f(mob.getY() - last.minY());
            rooms = Integer.toString(last.rooms());
        }
        Vec3 v = mob.getDeltaMovement();
        // Distance to the nearest carriage box now: ~0 means the mob is still on a deck whose
        // group stopped resolving (DT dropping it), larger means it really left the train.
        var near = TrainConfinement.nearestCarriage(mob, 16.0);
        String nearest = near == null ? "none"
            : f(distanceToBox(near.worldBox(), mob.getX(), mob.getY(), mob.getZ()));
        LOGGER.info("[FallDiag] mob={} crossing={} sinceLaunch={} xInto={} len={} rooms={} zOff={} halfW={} "
                + "yAbove={} v={},{},{} hurt={} nearest={} goals={}",
            mob.getId(), mob.isCrossingGap(), sinceLaunch, xInto, len, rooms, zOff, halfW, yAbove,
            f(v.x), f(v.y), f(v.z), mob.hurtTime, nearest, goals);
    }

    /** Once per {@link #SAMPLE_INTERVAL_TICKS} per mob: the denominator for falls per mob-minute. */
    public static void sample(PlayerMobEntity mob, boolean confined) {
        if (ENABLED) {
            LOGGER.info("[TrainDiag] SAMPLE mob={} confined={} carriage={}", mob.getId(), confined,
                confined ? TrainConfinement.carriageIndex(mob) : "none");
        }
    }

    private static double distanceToBox(net.minecraft.world.phys.AABB b, double x, double y, double z) {
        double dx = Math.max(Math.max(b.minX - x, 0.0), x - b.maxX);
        double dy = Math.max(Math.max(b.minY - y, 0.0), y - b.maxY);
        double dz = Math.max(Math.max(b.minZ - z, 0.0), z - b.maxZ);
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static String f(double v) {
        return String.format("%.2f", v);
    }
}
