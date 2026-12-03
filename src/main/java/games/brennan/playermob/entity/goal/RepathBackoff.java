package games.brennan.playermob.entity.goal;

/**
 * When a carriage goal may run its next path search. Pure logic, with no Minecraft types, so
 * the schedule can be unit-tested. {@link CarriageMover} applies it to live navigation.
 *
 * <p><b>Why this exists.</b> A path search is a synchronous A* on the server thread. The
 * carriage goals used to search every 0.5 s whatever the last search returned, and
 * {@link AdvanceCarriageGoal} searched <em>every tick</em> once a search failed (a failed search
 * leaves navigation "done", which also triggered a re-path). On a Dungeon Train a failed or
 * partial search is the expensive kind: it spends the whole node budget, sometimes reading
 * unloaded chunks. Dungeon Train's watchdog saw single ticks of 1.5–6 s.</p>
 *
 * <p><b>Schedule.</b> A good search (a complete path, or a partial one while the mob is making
 * progress) keeps the base interval, so a mob walking room to room tracks its target as before.
 * A failed, skipped, or no-progress partial search doubles the interval, up to
 * {@link #MAX_INTERVAL_TICKS}. A search slower than {@link #SLOW_SEARCH_NANOS} goes to the cap
 * unless it was good. An early retry (on goal start, or when navigation finishes early) is
 * only allowed after a fast good search, and never sooner than {@link #MIN_GAP_TICKS} after
 * the last one.</p>
 *
 * <p>Not thread-safe; one instance per goal, used on the server thread.</p>
 */
public final class RepathBackoff {

    /** What a path request turned into. */
    public enum Outcome {
        /** A path that reaches the target. */
        COMPLETE,
        /** A path that stops short of the target (the target is unreachable from here). */
        PARTIAL,
        /** No path at all. */
        FAILED,
        /** No search was run, e.g. the target's chunk is not loaded. Counts as a failure. */
        SKIPPED
    }

    /** Longest wait between searches after repeated failures: 5 s. */
    public static final int MAX_INTERVAL_TICKS = 100;
    /** A search slower than this (10 ms) is treated as the worst case and backs off fully. */
    public static final long SLOW_SEARCH_NANOS = 10_000_000L;
    /** Fewest ticks between two searches, even for early retries. */
    public static final int MIN_GAP_TICKS = 2;

    private long nextDueTick = Long.MIN_VALUE;
    private long lastSearchTick = Long.MIN_VALUE / 2;
    private int interval = 0;
    private boolean earlyRetryAllowed = true;
    private boolean lastSlow = false;

    /** True if the regular schedule allows a search at {@code now}. */
    public boolean isDue(long now) {
        return now >= nextDueTick;
    }

    /**
     * True if a search may run at {@code now} ahead of schedule, because the caller has a
     * reason to look again (goal just started, or navigation finished early). Only after a
     * fast good search (see {@link #record(long, Outcome, long, int, boolean)}), so failures
     * can never turn into a per-tick loop.
     */
    public boolean allowsEarlyRetry(long now) {
        return earlyRetryAllowed && now - lastSearchTick >= MIN_GAP_TICKS;
    }

    /** True if either the schedule or an early retry allows a search at {@code now}. */
    public boolean maySearch(long now, boolean wantsEarly) {
        return maySearch(now, wantsEarly, false);
    }

    /**
     * Like {@link #maySearch(long, boolean)}, plus a retry after progress. A mob that walked a
     * partial path to its end (an iron door, a block in the way) has moved since the last
     * search, so looking again from the new spot is worth it, as it was before back-off
     * existed. Allowed after any outcome except a slow search, and never inside
     * {@link #MIN_GAP_TICKS}. A mob that stands still can't use it, so it can't become a
     * per-tick loop.
     *
     * @param progressed the caller moved meaningfully since the last search
     */
    public boolean maySearch(long now, boolean wantsEarly, boolean progressed) {
        if (isDue(now) || (wantsEarly && allowsEarlyRetry(now))) {
            return true;
        }
        return wantsEarly && progressed && !lastSlow && now - lastSearchTick >= MIN_GAP_TICKS;
    }

    /** {@link #record(long, Outcome, long, int, boolean)} for a mob that has not moved. */
    public void record(long now, Outcome outcome, long elapsedNanos, int baseInterval) {
        record(now, outcome, elapsedNanos, baseInterval, false);
    }

    /**
     * Record a search (or a skipped one) at {@code now} and schedule the next.
     *
     * <p>A search counts as <em>good</em> if it reached the target, or if it was partial but the
     * mob has moved since the last one. Partial is not a reliable failure signal: with Sable
     * Pathfinder installed, every carriage path comes back partial, even while the mob walks
     * room to room. A good search keeps the base interval, or double the base if it was slow.
     * Anything else (failed, skipped, partial while standing still) doubles the interval up to
     * the cap, and a slow one goes straight to the cap.</p>
     *
     * @param baseInterval the normal re-path interval in ticks (at least 1)
     * @param elapsedNanos how long the search took; 0 for a skipped one
     * @param progressed   the mob moved meaningfully since its previous search
     */
    public void record(long now, Outcome outcome, long elapsedNanos, int baseInterval, boolean progressed) {
        int base = Math.max(1, baseInterval);
        int cap = Math.max(base, MAX_INTERVAL_TICKS);
        boolean slow = elapsedNanos > SLOW_SEARCH_NANOS;
        boolean good = outcome == Outcome.COMPLETE || (outcome == Outcome.PARTIAL && progressed);
        if (outcome != Outcome.SKIPPED) {
            lastSearchTick = now;
        }
        if (good) {
            interval = slow ? Math.min(cap, base * 2) : base;
        } else if (slow) {
            interval = cap;
        } else {
            interval = Math.min(cap, interval <= 0 ? base * 2 : interval * 2);
        }
        earlyRetryAllowed = good && !slow;
        if (outcome != Outcome.SKIPPED) {
            lastSlow = slow;
        }
        nextDueTick = now + interval;
    }

    /**
     * The current path is still good, so no search was needed. Check again after the base
     * interval. The failure streak is kept, because a reused path is not new evidence.
     */
    public void recordReuse(long now, int baseInterval) {
        nextDueTick = now + Math.max(1, baseInterval);
    }

    /** Ticks the schedule currently waits between searches (0 before the first search). */
    public int interval() {
        return interval;
    }
}
