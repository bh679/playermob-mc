package games.brennan.playermob.entity.goal;

import games.brennan.playermob.compat.TrainConfinement;
import games.brennan.playermob.compat.TrainEnvironment.HoleExit;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Gets a mob out of a hole in a carriage's floor (a creeper's blast, say). Part of {@link TrainRecoveryGoal}.
 *
 * <p>In such a hole the mob stands on the track, two blocks below the deck, with floor all round it. It
 * cannot jump out and it cannot walk off the side of the track, so the train drags it along. This puts one
 * block under the mob as it jumps, and from there the deck is an ordinary leap away.</p>
 *
 * <p>The block stays where it is while the train moves on, so the mob keeps pace with the train in the air,
 * the block goes where the mob will come down, and the leap follows on the tick it lands.</p>
 *
 * <p>With no block to use, it breaks one off the carriage first: see {@link HoleBlockBreaker}.</p>
 *
 * <p>The mob's building speed sets the pace: how long it waits before each try, and how late in the jump the
 * block goes down. Too late and it misses, lands back on the track, and tries again.</p>
 */
final class DeckHoleEscape {

    /** What this needs from the recovery it runs in. */
    interface Recovery {
        /** Backpack slot of a block to place, or negative if there is none. */
        int blockSlot();

        /**
         * One tick of breaking a block to climb out on; {@link #blockSlot} finds it once taken. Where the mob is
         * to go meanwhile if it is getting out under the side of the train instead, or {@code null}.
         */
        Vec3 breakBlock(AABB carriage);

        boolean place(BlockPos pos, int slot);

        /** Ticks this mob waits on the ground before each try. */
        int waitTicks();

        /** Ticks past the top of this jump that the mob gets its block down: see {@link #MAX_LATE_TICKS}. */
        int rollLateTicks();

        /** The mob is jumping for another try. */
        void onTry();

        /** The mob came down without having put its block under it. */
        void onMiss();

        /** Pick the placed block up again: left on the track, it stops the next mob, and the train runs over it. */
        void takeBack(BlockPos pos);

        /** Leap at a deck point, which then moves with the train. */
        void leapTo(Vec3 deckPoint);
    }

    /**
     * Latest a mob may be with its block. The block fits under it for about {@value #PLACE_WINDOW_TICKS} ticks
     * at the top of a jump, so the last rolls miss.
     */
    static final int MAX_LATE_TICKS = 5;
    static final int PLACE_WINDOW_TICKS = 4;
    /** Rising no faster than this is the top of the jump. */
    private static final double TOP_OF_JUMP_SPEED = 0.01;
    /** Ticks in the hole before the first jump, however fast the mob: the train's speed has to be measured. */
    static final int SETTLE_TICKS = 10;
    /** Ticks to stay with one row before looking again, in case something is in the way. */
    static final int ROW_TICKS = 40;
    /** Close enough to the middle of the row to place under. */
    private static final double ROW_TOLERANCE = 0.2;
    /** The nearest column is never further than half a block; further means it must walk along first. */
    private static final double COLUMN_TOLERANCE = 0.6;
    /** Fastest the mob shuffles inside the hole, on top of the train's speed. */
    private static final double SHUFFLE_SPEED = 0.12;
    /** Less than this in a tick, relative to the train, is not getting anywhere. */
    private static final double HELD_UP_DISTANCE = 0.01;
    private static final int HELD_UP_TICKS = 5;
    /** Long enough to clear a corner: half a block at {@link #SHUFFLE_SPEED}. */
    private static final int ONE_WAY_TICKS = 8;
    /** A jump clears 1.25 blocks; a mob on a moving train sinks into what it stands on by up to 0.1. */
    private static final double HOP_HEIGHT = 1.2;
    /** Fall per tick near the top of a jump, roughly: how long until the mob stands on the block. */
    private static final double FALL_PER_TICK = 0.08;
    private static final double MAX_LANDING_TICKS = 3.0;

    private final PlayerMobEntity mob;
    private final Recovery recovery;
    private int ticksInHole;
    /** The row being made for, and for how long. */
    private double rowZ = Double.NaN;
    private int ticksOnRow;
    private boolean jumping;
    /** Ticks on the ground since the last try, and ticks left before this jump's block goes down. */
    private int waited;
    private int lateTicks;
    /** The block put down on this jump, until it is picked up again. */
    private BlockPos placedAt;
    /** How far the mob was from its column and row last tick, to tell when it is held up. */
    private double lastAlong = Double.NaN;
    private double lastAcross = Double.NaN;
    private int heldUpTicks;
    /** Ticks left of moving one way only, and which way. */
    private int oneWayTicks;
    private boolean goAcross = true;

    DeckHoleEscape(PlayerMobEntity mob, Recovery recovery) {
        this.mob = mob;
        this.recovery = recovery;
    }

    void reset() {
        ticksInHole = 0;
        rowZ = Double.NaN;
        jumping = false;
        waited = 0;
        heldUpTicks = 0;
        oneWayTicks = 0;
        goAcross = true;
        lastAlong = Double.NaN;
        lastAcross = Double.NaN;
        takeBlockBack();
    }

    /**
     * True until the mob leaps for the deck. Part-way up it is high enough to be read as back aboard, but it
     * is still over the hole.
     */
    boolean isInHole() {
        return ticksInHole > 0;
    }

    /** One tick. True if the mob is in a hole and this moved it; false leaves it to the rest of recovery. */
    boolean tick(AABB carriage, double trainSpeedX) {
        HoleExit exit = TrainConfinement.holeExit(mob, carriage);
        if (exit == null) {
            reset();
            return false;
        }
        ticksInHole++;
        ticksOnRow++;
        if (!keepsRow(rowZ, ticksOnRow)) {
            rowZ = exit.placeZ();
            ticksOnRow = 0;
        }
        mob.getNavigation().stop();
        mob.getLookControl().setLookAt(exit.deck().x, exit.deck().y + 1.0, exit.deck().z);
        if (mob.onGround()) {
            tickGrounded(exit, carriage, trainSpeedX);
        } else {
            tickAirborne(exit, carriage, trainSpeedX);
        }
        return true;
    }

    private void tickGrounded(HoleExit exit, AABB carriage, double trainSpeedX) {
        boolean inPlace = Math.abs(exit.placeX() - mob.getX()) <= COLUMN_TOLERANCE
                && Math.abs(exit.placeZ() - mob.getZ()) <= COLUMN_TOLERANCE;
        if (isWithinHop(mob.getY(), carriage) && inPlace) {   // from anywhere else the way is not known to be clear
            jumping = false;
            ticksInHole = 0;
            recovery.leapTo(exit.deck());
            return;
        }
        if (jumping) {
            jumping = false;
            waited = 0;
            if (placedAt == null) {
                recovery.onMiss();
            }
        }
        if (recovery.blockSlot() < 0 && !isWithinHop(mob.getY(), carriage)) {
            takeBlockBack();   // it came down beside the block it had placed
            if (recovery.blockSlot() < 0) {
                Vec3 out = recovery.breakBlock(carriage);
                if (out == null) {
                    shuffle(exit, trainSpeedX, mob.getDeltaMovement().y);
                } else {
                    shuffle(out.x - mob.getX(), out.z - mob.getZ(), trainSpeedX, mob.getDeltaMovement().y);
                }
                return;
            }
        }
        waited++;
        // Look down before leaving the ground: the top of a jump is too short to turn the head in.
        boolean looking = lookAtLanding(carriage, trainSpeedX);
        double vy = mob.getDeltaMovement().y;
        if (ticksInHole >= SETTLE_TICKS && waited >= recovery.waitTicks() && looking && recovery.blockSlot() >= 0
                && canJumpOntoBlock(mob.getY(), carriage)
                && Math.abs(rowZ - mob.getZ()) <= ROW_TOLERANCE && Math.abs(exit.placeX() - mob.getX()) <= COLUMN_TOLERANCE) {
            takeBlockBack();
            jumping = true;
            lateTicks = recovery.rollLateTicks();
            recovery.onTry();
            vy = GapLeap.LAUNCH_UP;
        }
        shuffle(exit, trainSpeedX, vy);
    }

    private void tickAirborne(HoleExit exit, AABB carriage, double trainSpeedX) {
        double vy = mob.getDeltaMovement().y;
        shuffle(exit, trainSpeedX, vy);
        if (!jumping || placedAt != null) {
            return;
        }
        boolean looking = lookAtLanding(carriage, trainSpeedX);
        if (!isPastTop(vy) || lateTicks-- > 0 || !looking) {
            return;
        }
        BlockPos under = landingCell(mob.position(), carriage, trainSpeedX);
        int slot = recovery.blockSlot();
        if (slot < 0 || mob.getY() < under.getY() + 1.0) {
            return;
        }
        if (recovery.place(under, slot)) {
            placedAt = under;
        } else {
            rowZ = Double.NaN;   // something is in the way: look for another row
        }
    }

    /**
     * Moves toward the column and row being made for. A corner of floor left by the blast can hold a mob that
     * pushes both ways at once; it then goes along the train and across it in turn.
     */
    private void shuffle(HoleExit exit, double trainSpeedX, double vy) {
        shuffle(exit.placeX() - mob.getX(), rowZ - mob.getZ(), trainSpeedX, vy);
    }

    private void shuffle(double along, double across, double trainSpeedX, double vy) {
        heldUpTicks = isHeldUp(along, across, lastAlong, lastAcross) ? heldUpTicks + 1 : 0;
        lastAlong = along;
        lastAcross = across;
        if (oneWayTicks > 0) {
            oneWayTicks--;
        } else if (heldUpTicks >= HELD_UP_TICKS) {
            heldUpTicks = 0;
            oneWayTicks = ONE_WAY_TICKS;
            goAcross = !goAcross;
        }
        boolean oneWay = oneWayTicks > 0;
        mob.setDeltaMovement(trainSpeedX + (oneWay && goAcross ? 0.0 : shuffleSpeed(along)), vy,
                oneWay && !goAcross ? 0.0 : shuffleSpeed(across));
    }

    /** Look at where the block will go. The point, not its cell: the cell jumps a block as the train moves on. */
    private boolean lookAtLanding(AABB carriage, double trainSpeedX) {
        return mob.placementAim().aimAt(() -> landingPoint(mob.position(), carriage, trainSpeedX));
    }

    private void takeBlockBack() {
        if (placedAt != null) {
            recovery.takeBack(placedAt);
            placedAt = null;
        }
    }

    /**
     * True if the mob should stay with the row it chose. Halfway between two rows the nearest one changes
     * every tick, and a mob that follows it never moves. Pure.
     */
    static boolean keepsRow(double rowZ, int ticksOnRow) {
        return !Double.isNaN(rowZ) && ticksOnRow <= ROW_TICKS;
    }

    /** True if the mob still has some way to go and got no nearer since the last tick. Pure. */
    static boolean isHeldUp(double along, double across, double lastAlong, double lastAcross) {
        return Math.max(Math.abs(along), Math.abs(across)) > ROW_TOLERANCE
                && Math.abs(along - lastAlong) < HELD_UP_DISTANCE && Math.abs(across - lastAcross) < HELD_UP_DISTANCE;
    }

    /** True if a mob with its feet at {@code y} can reach the deck in one jump. Pure. */
    static boolean isWithinHop(double y, AABB carriage) {
        return BoardingLeap.deckFeetY(carriage) - y <= HOP_HEIGHT;
    }

    /**
     * True if a jump from {@code y} gets the feet above the block to be placed, whose top is one below the
     * deck. The track is part half-slabs, which are too low; the mob runs on until it is over a full block. Pure.
     */
    static boolean canJumpOntoBlock(double y, AABB carriage) {
        return BoardingLeap.deckFeetY(carriage) - 1.0 - y <= HOP_HEIGHT;
    }

    /** True from the top of a jump on, when the block can go under the mob. Pure. */
    static boolean isPastTop(double vy) {
        return vy <= TOP_OF_JUMP_SPEED;
    }

    /** The cell under the hole, as far along as the train will have carried the mob on landing. Pure. */
    static BlockPos landingCell(Vec3 position, AABB carriage, double trainSpeedX) {
        return BlockPos.containing(landingPoint(position, carriage, trainSpeedX));
    }

    /** The floor of {@link #landingCell} right where the mob will come down. Pure. */
    static Vec3 landingPoint(Vec3 position, AABB carriage, double trainSpeedX) {
        int blockY = BoardingLeap.deckFeetY(carriage) - 2;
        double ticks = Mth.clamp((position.y - blockY - 1.0) / FALL_PER_TICK, 1.0, MAX_LANDING_TICKS);
        return new Vec3(position.x + trainSpeedX * ticks, blockY, position.z);
    }

    /** Speed toward something {@code offset} blocks away, easing to a stop. Pure. */
    static double shuffleSpeed(double offset) {
        return Mth.clamp(offset * 0.3, -SHUFFLE_SPEED, SHUFFLE_SPEED);
    }
}
