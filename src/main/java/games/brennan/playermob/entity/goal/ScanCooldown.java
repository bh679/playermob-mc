package games.brennan.playermob.entity.goal;

/**
 * A goal's rescan cooldown, held as a deadline in game ticks rather than a counter.
 *
 * <p>Why a deadline. The goal selector polls a waiting goal's {@code canUse} only when that goal
 * could replace whatever holds its flags, which needs a strictly higher priority. So while
 * {@link CrossGroupGapGoal} runs, {@link AdvanceCarriageGoal} (same priority, same
 * {@code Flag.MOVE}) is never polled, and a counter decremented in {@code canUse} stays frozen
 * through the whole crossing. The mob then landed with a full cooldown still to burn and stood
 * idle on the new group. A deadline lets the time pass whether or not anyone is polling.</p>
 *
 * <p>Pass the mob's {@code tickCount} as {@code now}; it advances every server tick.</p>
 */
final class ScanCooldown {

    private int readyAt = Integer.MIN_VALUE;

    /** Don't rescan for {@code ticks} ticks from {@code now}. */
    void arm(int now, int ticks) {
        readyAt = now + Math.max(0, ticks);
    }

    /** Rescan at once. */
    void clear() {
        readyAt = Integer.MIN_VALUE;
    }

    /** True once the cooldown armed last has run out. */
    boolean ready(int now) {
        return now >= readyAt;
    }
}
