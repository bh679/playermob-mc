package games.brennan.playermob.entity.goal;

import com.mojang.logging.LogUtils;
import games.brennan.playermob.PlayerMobConfig;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * Makes a mob look at a spot before it puts a block there, as a player has to.
 *
 * <p>A goal calls one of the {@code aimAt} methods every tick it wants to place something, places only
 * once that returns {@code true}, then calls {@link #placed}. The head turns over several ticks, and a
 * watching client only hears about it every third one, so {@code true} means the head has been on the
 * spot for {@link #SETTLE_TICKS} ticks rather than that it was just told to turn.</p>
 *
 * <p>{@link #tick} runs after every goal and before the head turns, so nothing else the mob is looking
 * at (its enemy, its path) wins while it is placing.</p>
 */
public final class PlacementAim {

    /** Head turn per tick while aiming: a player's flick, where the vanilla default is a slow 10. */
    static final float TURN_SPEED = 40.0F;
    /** How far off the spot the head may point and still count as looking at it. */
    static final double TOLERANCE_DEGREES = 10.0;
    /** Ticks the head must have been on the spot: one full round of head updates to clients. */
    static final int SETTLE_TICKS = 3;
    /** Ticks to keep looking at the block once it is down. */
    static final int HOLD_TICKS = 3;
    /** Closer to straight up or down than this, turning sideways changes nothing but spins the head. */
    private static final double VERTICAL_LOOK_RADIUS = 0.15;

    private static final Direction[] SUPPORT_ORDER = {
        Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, Direction.UP
    };
    private static final Logger LOGGER = LogUtils.getLogger();

    private final PlayerMobEntity mob;

    /** Where to look; a supplier because on a moving train the spot moves too. */
    private Supplier<Vec3> spot;
    private int settledTicks;
    private int lastAimTick = Integer.MIN_VALUE;
    private int holdUntilTick = Integer.MIN_VALUE;
    /** The face picked for {@link #faceCell}, kept so the look doesn't jump between faces as the mob moves. */
    private BlockPos faceCell;
    private Direction faceSupport;

    public PlacementAim(PlayerMobEntity mob) {
        this.mob = mob;
    }

    /** Look at the empty cell {@code cell} in the world. {@code true} once the block may go in. */
    public boolean aimAtCell(BlockPos cell) {
        return aimAtCell(cell, pos -> !mob.level().getBlockState(pos).canBeReplaced(), UnaryOperator.identity());
    }

    /**
     * Look at the empty cell {@code cell} of another block grid, such as a carriage's.
     *
     * @param solid   whether a cell of that grid holds a block to place against
     * @param toWorld where a point of that grid is in the world right now
     */
    public boolean aimAtCell(BlockPos cell, Predicate<BlockPos> solid, UnaryOperator<Vec3> toWorld) {
        if (!cell.equals(faceCell)) {
            faceCell = cell.immutable();
            faceSupport = visibleSupport(faceCell, solid, toWorld);
        }
        Vec3 local = clickPoint(faceCell, faceSupport);
        return aimAt(() -> toWorld.apply(local));
    }

    /** Look at the middle of an existing block, to use an item on it. */
    public boolean aimAtBlock(BlockPos pos) {
        Vec3 center = Vec3.atCenterOf(pos);
        return aimAt(() -> center);
    }

    /** Look at {@code point}, which is re-read every tick. */
    public boolean aimAt(Supplier<Vec3> point) {
        int now = mob.tickCount;
        if (now != lastAimTick) {
            boolean onSpot = errorDegrees(point.get()) <= TOLERANCE_DEGREES;
            settledTicks = settle(settledTicks, onSpot, now - lastAimTick == 1);
            lastAimTick = now;
        }
        if (now <= holdUntilTick) {
            return false;                          // still looking at the block just placed
        }
        spot = point;
        return settledTicks >= SETTLE_TICKS;
    }

    /** The block is down: keep looking at it for a moment. */
    public void placed(String what) {
        holdUntilTick = mob.tickCount + HOLD_TICKS;
        if (PlayerMobConfig.debugSpawnLog() && spot != null) {
            LOGGER.info("[PlacementAim #{}] {} off={}", mob.getId(), what,
                String.format(java.util.Locale.ROOT, "%.1f", errorDegrees(spot.get())));
        }
    }

    /** Point the head. Call once a tick, after the goals and before the look control runs. */
    public void tick() {
        if (spot == null) {
            return;
        }
        if (mob.tickCount > holdUntilTick && mob.tickCount != lastAimTick) {
            spot = null;                           // nobody is placing any more
            faceCell = null;
            return;
        }
        Vec3 look = steadyWhenVertical(mob.getEyePosition(), spot.get(), mob.getYHeadRot());
        mob.getLookControl().setLookAt(look.x, look.y, look.z, TURN_SPEED, pitchLimit(mob.getXRot()));
        // A walking mob's head can't turn far from its body, so bring the body round as well.
        Vec3 to = look.subtract(mob.getEyePosition());
        float yaw = (float) (Math.toDegrees(Math.atan2(to.z, to.x)) - 90.0);
        if (Mth.degreesDifferenceAbs(mob.yBodyRot, yaw) > mob.getMaxHeadYRot()) {
            mob.yBodyRot = Mth.approachDegrees(mob.yBodyRot, yaw, TURN_SPEED);
        }
    }

    private double errorDegrees(Vec3 point) {
        return angleBetween(mob.getViewVector(1.0F), point.subtract(mob.getEyePosition()));
    }

    /** The first neighbour with a block whose shared face the mob can see, or {@code null}. */
    private Direction visibleSupport(BlockPos cell, Predicate<BlockPos> solid, UnaryOperator<Vec3> toWorld) {
        Vec3 eye = mob.getEyePosition();
        for (Direction side : SUPPORT_ORDER) {
            if (solid.test(cell.relative(side))
                    && facesEye(eye, toWorld.apply(clickPoint(cell, side)), toWorld.apply(Vec3.atCenterOf(cell)))) {
                return side;
            }
        }
        return null;
    }

    // ---- Pure maths, unit-tested ------------------------------------------

    /**
     * The up/down limit to give the look control this tick. It levels the head before every turn, so its
     * "speed" is really the furthest the head can tilt from level: the default 40 never reaches the mob's
     * own feet. Growing it from the current tilt gives a turn at {@link #TURN_SPEED} all the way down.
     */
    static float pitchLimit(float currentPitch) {
        return Math.min(90.0F, Math.abs(currentPitch) + TURN_SPEED);
    }

    /** Ticks in a row the head has been on the spot. A missed tick starts the count again. */
    static int settle(int before, boolean onSpot, boolean consecutive) {
        if (!onSpot) return 0;
        return consecutive ? before + 1 : 1;
    }

    /** Where a player would click: the face shared with the block at {@code support}, else mid-cell. */
    static Vec3 clickPoint(BlockPos cell, Direction support) {
        Vec3 center = Vec3.atCenterOf(cell);
        return support == null ? center
            : center.add(support.getStepX() * 0.5, support.getStepY() * 0.5, support.getStepZ() * 0.5);
    }

    /** Whether {@code eye} is on the open side of the face at {@code face} of the cell centred on {@code cell}. */
    static boolean facesEye(Vec3 eye, Vec3 face, Vec3 cell) {
        return eye.subtract(face).dot(cell.subtract(face)) > 0.0;
    }

    /** The angle in degrees between two directions; 0 if either has no length. */
    static double angleBetween(Vec3 a, Vec3 b) {
        double lengths = a.length() * b.length();
        if (lengths < 1.0e-6) return 0.0;
        return Math.toDegrees(Math.acos(Mth.clamp(a.dot(b) / lengths, -1.0, 1.0)));
    }

    /** {@code point}, or for one almost straight above or below, the same height along the current yaw. */
    static Vec3 steadyWhenVertical(Vec3 eye, Vec3 point, float headYaw) {
        double dx = point.x - eye.x;
        double dz = point.z - eye.z;
        if (dx * dx + dz * dz > VERTICAL_LOOK_RADIUS * VERTICAL_LOOK_RADIUS) return point;
        double yaw = Math.toRadians(headYaw);
        return new Vec3(eye.x - Math.sin(yaw) * 0.02, point.y, eye.z + Math.cos(yaw) * 0.02);
    }
}
