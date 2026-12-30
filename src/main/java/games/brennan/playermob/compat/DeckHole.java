package games.brennan.playermob.compat;

import net.minecraft.core.BlockPos;

/**
 * A hole in a carriage's floor and the straight way over it, in the carriage's own block frame (see
 * {@link TrainEnvironment#toBlockFrame}), so it stays true while the train moves.
 *
 * @param first      the missing floor block next to the near edge
 * @param dir        which way over, along X: {@code -1} or {@code +1}
 * @param length     floor blocks missing in a row
 * @param roomToJump the way over is three blocks high, not just two
 */
public record DeckHole(BlockPos first, int dir, int length, boolean roomToJump) {

    /** How far {@code x} is past the near edge: negative while still on the floor. */
    public double pastEdge(double x) {
        double edge = dir > 0 ? first.getX() : first.getX() + 1;
        return (x - edge) * dir;
    }

    /** Along the train, the point {@code past} blocks beyond the near edge; negative is still on the floor. */
    public double xPastEdge(double past) {
        return (dir > 0 ? first.getX() : first.getX() + 1) + past * dir;
    }

    /** The middle of the row the way over takes. */
    public double middleZ() {
        return first.getZ() + 0.5;
    }

    /** Feet height of a mob on the floor beside the hole. */
    public double feetY() {
        return first.getY() + 1.0;
    }
}
