package games.brennan.playermob.entity.goal;

import com.mojang.logging.LogUtils;
import games.brennan.playermob.compat.TrainConfinement;
import games.brennan.playermob.compat.TrainEnvironment.GroupBox;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Log-only: what a PlayerMob does in the 5 s after it crosses to another carriage group. Off by
 * default, on with {@code -Dplayermob.trainDiag=true} (see {@link TrainMotionDiag}).
 *
 * <ul>
 *   <li>{@code [LandDiag] CROSS}: a crossing. {@code via} is {@code leap} or {@code walk}.</li>
 *   <li>{@code [LandDiag] ROUTE}: any new route while aboard: each step in world space, and as stored.</li>
 *   <li>{@code [LandDiag] T}: position and speed every other tick.</li>
 *   <li>{@code [LandDiag] LEFT}: the first tick the mob is off the deck, with where and why.</li>
 *   <li>{@code [LandDiag] DONE}: whether it is aboard when the 5 s are up.</li>
 * </ul>
 *
 * <p>Server thread only. State is keyed weakly by mob, so it vanishes with the mob.</p>
 */
public final class TrainLandingDiag {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int WINDOW_TICKS = 100;
    private static final int TRACE_EVERY_TICKS = 2;
    private static final int MAX_ROUTE_NODES = 24;
    /** This far below the landing height counts as off the deck (deeper than a slab or a hop). */
    private static final double DROP_BLOCKS = 0.75;

    private static final Map<PlayerMobEntity, Window> WINDOWS = new WeakHashMap<>();
    private static final Map<PlayerMobEntity, Integer> LAST_GROUP = new WeakHashMap<>();

    private static final Map<PlayerMobEntity, Path> LAST_ROUTE = new WeakHashMap<>();

    private TrainLandingDiag() {}

    private static final class Window {
        final double deckY;
        int ticks;
        boolean left;

        Window(double deckY) {
            this.deckY = deckY;
        }
    }

    /** Call every server tick for every mob, aboard or not, after its goals have run. */
    public static void tick(PlayerMobEntity mob, String goals) {
        if (!TrainMotionDiag.ENABLED) {
            return;
        }
        noticeCrossing(mob);
        Window w = WINDOWS.get(mob);
        noticeRoute(mob, w == null ? -1 : w.ticks, goals);
        if (w != null) {
            follow(mob, w, goals);
        }
    }

    private static void noticeCrossing(PlayerMobEntity mob) {
        GroupBox under = TrainConfinement.groupBoxUnder(mob);
        if (under == null || !mob.onGround()) {
            return;
        }
        Integer before = LAST_GROUP.put(mob, under.lowPIdx());
        if (before == null || before == under.lowPIdx()) {
            return;
        }
        LOGGER.info("[LandDiag] CROSS mob={} via={} from={} to={} pos={} box=x{}..{} z{}..{}",
            mob.getId(), TrainMotionDiag.leaptWithin(mob, WINDOW_TICKS / 2) ? "leap" : "walk", before, under.lowPIdx(),
            f(mob.position()), f(under.minX()), f(under.maxX()), f(under.minZ()), f(under.maxZ()));
        WINDOWS.put(mob, new Window(mob.getY()));
    }

    /** Logs each new route of a mob aboard; {@code t} is ticks since its last crossing, or -1. */
    private static void noticeRoute(PlayerMobEntity mob, int t, String goals) {
        Path route = mob.getNavigation().getPath();
        if (route == null || route == LAST_ROUTE.get(mob) || !TrainConfinement.isConfined(mob)) {
            return;
        }
        LAST_ROUTE.put(mob, route);
        GroupBox under = TrainConfinement.groupBoxUnder(mob);
        LOGGER.info("[LandDiag] ROUTE mob={} t={} goals={} reach={} next={} y={} z={} steps={}", mob.getId(), t, goals,
            route.canReach(), route.getNextNodeIndex(), f(mob.getY()),
            under == null ? "na" : f(under.minZ()) + ".." + f(under.maxZ()), steps(route));
    }

    private static void follow(PlayerMobEntity mob, Window w, String goals) {
        w.ticks++;
        boolean aboard = TrainConfinement.isConfined(mob) && mob.getY() >= w.deckY - DROP_BLOCKS;
        if (w.ticks % TRACE_EVERY_TICKS == 0 || (!aboard && !w.left)) {
            LOGGER.info("[LandDiag] T mob={} t={} pos={} v={} ground={} hurt={} goals={}", mob.getId(), w.ticks,
                f(mob.position()), f(mob.getDeltaMovement()), mob.onGround(), mob.hurtTime, goals);
        }
        if (!aboard && !w.left) {
            w.left = true;
            LOGGER.info("[LandDiag] LEFT mob={} t={} pos={} goals={} hurt={} routing={}", mob.getId(), w.ticks,
                f(mob.position()), goals, mob.hurtTime, !mob.getNavigation().isDone());
        }
        if (w.ticks >= WINDOW_TICKS) {
            LOGGER.info("[LandDiag] DONE mob={} aboard={} left={}", mob.getId(), aboard, w.left);
            WINDOWS.remove(mob);
        }
    }

    /** Every step as {@code world<stored}: the first is where the mob is sent, the second its own frame. */
    private static String steps(Path route) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < Math.min(route.getNodeCount(), MAX_ROUTE_NODES); i++) {
            BlockPos world = route.getNodePos(i);
            BlockPos stored = route.getNode(i).asBlockPos();
            out.append(world.getX()).append(',').append(world.getY()).append(',').append(world.getZ()).append('<')
                .append(stored.getX()).append(',').append(stored.getY()).append(',').append(stored.getZ()).append(' ');
        }
        return out.toString().trim();
    }

    private static String f(Vec3 v) {
        return f(v.x) + "," + f(v.y) + "," + f(v.z);
    }

    private static String f(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }
}
