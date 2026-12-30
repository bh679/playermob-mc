package games.brennan.playermob.entity.goal;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Heights, reach and jump maths for climbing back onto a moving train; see {@link TrainRecoveryGoal}.
 * No world access, so all of it is unit-tested.
 *
 * <p><b>Heights.</b> The bottom of a carriage's box is the underside of its floor. It wobbles (77.99 one
 * tick, 78.00 the next), so it is always rounded: {@code floor} flipped the answer between ticks. The
 * surface a mob stands on is one block above it.</p>
 *
 * <p><b>The jump.</b> A mob beside the train is not carried by it, and vanilla air control is far too weak
 * to cross to the deck: a standing jump covers about one block. So the leap sets its own speed each tick,
 * like {@link GapLeap}, on top of the train's: a full jump, to clear the deck's railing, at a sprint until
 * it is over its landing spot, where it stays until it comes down.</p>
 */
public final class BoardingLeap {

    /** Farthest landing spot (blocks, level) worth leaping at. */
    public static final double MAX_REACH = 3.5;
    /**
     * Farthest from the carriage's side a mob may stand and still wait for an opening. The outer half-block
     * or so of a carriage is wall or railing, so from farther out nothing behind it is in reach.
     */
    static final double STAND_DISTANCE = 1.9;
    /** Give up on a leap that has not landed by now. */
    static final int FLIGHT_TIMEOUT_TICKS = 30;
    /** Not read as landed before this, so the launch tick doesn't count. */
    static final int MIN_AIRBORNE_TICKS = 3;
    /** A stairway must climb at least this far above the mob; less is just the ground. */
    static final int MIN_STAIRS_RISE = 2;

    /** How long a mob level with the deck, but short of its tower's full height, waits before building the rest. */
    static final int LOW_WAIT_TICKS = 40;
    /** Tries at placing a block where somebody stands (about three to a jump) before building elsewhere. */
    static final int TAKEN_LIMIT = 10;
    /** The same for the mob that was there first, so that two in each other's way don't both leave. */
    static final int TAKEN_LIMIT_FIRST = 30;

    /**
     * How far from the back edge of its column a mob stands to build. More than half its width: at exactly
     * half, a sliver of it stayed under whatever overhangs the next column, and stopped every jump.
     */
    static final double PILLAR_INSET = 0.35;

    /** Tallest thing (blocks) a mob stands in rather than on: a carpet. */
    private static final double LITTER_HEIGHT = 0.0625;
    /** Hardest thing (vanilla destroy speed) broken in passing. */
    private static final float LITTER_HARDNESS = 0.5F;

    /** Walking speed (blocks a tick) from the landing spot to the middle of the deck. */
    static final double STEP_IN_SPEED = 0.15;
    /** Near enough to the middle (blocks): the narrowest deck, three wide, still has floor all round. */
    static final double STEP_IN_REACHED = 0.5;
    /** Give up on reaching the middle by now, and carry on from wherever the mob is. */
    static final int STEP_IN_TIMEOUT_TICKS = 30;

    /** Upward speed that clears 1.5 blocks, to place a block above a slab the mob stands on. */
    static final double JUMP_FROM_SLAB = 0.48;

    /** From the middle of a block: near enough that the mob's middle is well inside it. */
    private static final double LANDED_DISTANCE = 0.35;

    private BoardingLeap() {}

    /** Block Y of the feet of a mob standing on the deck. */
    static int deckFeetY(AABB carriage) {
        return (int) Math.round(carriage.minY) + 1;
    }

    /** True if standing with the feet in block {@code feetY} is level with the deck or higher. */
    static boolean isLevelWithDeck(int feetY, AABB carriage) {
        return feetY >= deckFeetY(carriage);
    }

    /** True if a route up to {@code topFeetY} really climbs, rather than being the ground the mob is on. */
    static boolean leadsUp(int feetY, int topFeetY) {
        return topFeetY - feetY >= MIN_STAIRS_RISE;
    }

    /** True once a mob waiting for an opening below {@code capY}, where railings hide most, should build up. */
    static boolean isLowWaitOver(int feetY, int capY, int waitedTicks) {
        return feetY < capY && waitedTicks > LOW_WAIT_TICKS;
    }

    /** True once a mob should give up on its column: somebody was in the way of its block {@code taken} times. */
    static boolean shouldLeaveColumn(int taken, boolean otherWasFirst) {
        return taken >= (otherWasFirst ? TAKEN_LIMIT : TAKEN_LIMIT_FIRST);
    }

    /** True for something flat and soft in the feet's own cell, to break so that a tower can start there. */
    static boolean isLitter(double height, float destroySpeed) {
        return height <= LITTER_HEIGHT && destroySpeed >= 0.0F && destroySpeed <= LITTER_HARDNESS;
    }

    /** True once a mob walking in from its landing should stop: it is at the middle, or out of time. */
    static boolean isSteppedIn(double z, double middleZ, int ticks) {
        return Math.abs(middleZ - z) <= STEP_IN_REACHED || ticks > STEP_IN_TIMEOUT_TICKS;
    }

    /**
     * Velocity for one tick of walking in to the middle: straight across the deck. The train carries
     * a mob that stands on it, so its speed is only added in the air ({@code trainSpeedX}, else 0).
     */
    static Vec3 stepInVelocity(double z, double middleZ, double trainSpeedX, double vy) {
        double across = Math.max(-STEP_IN_SPEED, Math.min(STEP_IN_SPEED, middleZ - z));
        return new Vec3(trainSpeedX, vy, across);
    }

    /**
     * Velocity for one tick of the leap: a sprint toward {@code target}, easing to a stop over it so the
     * mob cannot overshoot, plus the train's own speed.
     */
    static Vec3 flightVelocity(Vec3 from, Vec3 target, double trainSpeedX, double vy) {
        double distance = Math.hypot(target.x - from.x, target.z - from.z);
        return GapLeap.launchVelocity(from, target, Math.min(GapLeap.SPRINT_SPEED, distance), vy)
                .add(trainSpeedX, 0.0, 0.0);
    }

    /** True if {@code from} is over {@code target}, not just touching the edge of the block it is on. Pure. */
    static boolean isOver(Vec3 from, Vec3 target) {
        return Math.hypot(target.x - from.x, target.z - from.z) <= LANDED_DISTANCE;
    }
}
