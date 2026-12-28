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
 */
final class DeckHoleEscape {

    /** What this needs from the recovery it runs in. */
    interface Recovery {
        /** Backpack slot of a block to place, or negative if there is none. */
        int blockSlot();

        /** Hand the mob some planks if it may still have them. */
        void grantBlocks();

        boolean place(BlockPos pos, int slot);

        /** Pick the placed block up again: left on the track, it stops the next mob, and the train runs over it. */
        void takeBack(BlockPos pos);

        /** Leap at a deck point, which then moves with the train. */
        void leapTo(Vec3 deckPoint);
    }

    /** Ticks in the hole before the first jump: the train's speed has to be measured first. */
    static final int SETTLE_TICKS = 10;
    /** Ticks to stay with one row before looking again, in case something is in the way. */
    static final int ROW_TICKS = 40;
    /** Close enough to the middle of the row to place under. */
    private static final double ROW_TOLERANCE = 0.2;
    /** The nearest column is never further than half a block; further means it must walk along first. */
    private static final double COLUMN_TOLERANCE = 0.6;
    /** Fastest the mob shuffles inside the hole, on top of the train's speed. */
    private static final double SHUFFLE_SPEED = 0.12;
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
    /** The block put down on this jump, until it is picked up again. */
    private BlockPos placedAt;

    DeckHoleEscape(PlayerMobEntity mob, Recovery recovery) {
        this.mob = mob;
        this.recovery = recovery;
    }

    void reset() {
        ticksInHole = 0;
        rowZ = Double.NaN;
        jumping = false;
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
        if (isWithinHop(mob.getY(), carriage)) {
            jumping = false;
            ticksInHole = 0;
            recovery.leapTo(exit.deck());
            return;
        }
        jumping = false;
        double vy = mob.getDeltaMovement().y;
        if (ticksInHole >= SETTLE_TICKS && canJumpOntoBlock(mob.getY(), carriage)
                && Math.abs(rowZ - mob.getZ()) <= ROW_TOLERANCE && Math.abs(exit.placeX() - mob.getX()) <= COLUMN_TOLERANCE) {
            if (recovery.blockSlot() < 0) {
                recovery.grantBlocks();
            } else {
                takeBlockBack();
                jumping = true;
                vy = GapLeap.LAUNCH_UP;
            }
        }
        shuffle(exit, trainSpeedX, vy);
    }

    private void tickAirborne(HoleExit exit, AABB carriage, double trainSpeedX) {
        double vy = mob.getDeltaMovement().y;
        shuffle(exit, trainSpeedX, vy);
        if (!jumping || placedAt != null || vy > 0.0) {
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

    private void shuffle(HoleExit exit, double trainSpeedX, double vy) {
        mob.setDeltaMovement(trainSpeedX + shuffleSpeed(exit.placeX() - mob.getX()), vy,
                shuffleSpeed(rowZ - mob.getZ()));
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

    /** The cell under the hole, as far along as the train will have carried the mob on landing. Pure. */
    static BlockPos landingCell(Vec3 position, AABB carriage, double trainSpeedX) {
        int blockY = BoardingLeap.deckFeetY(carriage) - 2;
        double ticks = Mth.clamp((position.y - blockY - 1.0) / FALL_PER_TICK, 1.0, MAX_LANDING_TICKS);
        return BlockPos.containing(position.x + trainSpeedX * ticks, blockY, position.z);
    }

    /** Speed toward something {@code offset} blocks away, easing to a stop. Pure. */
    static double shuffleSpeed(double offset) {
        return Mth.clamp(offset * 0.3, -SHUFFLE_SPEED, SHUFFLE_SPEED);
    }
}
