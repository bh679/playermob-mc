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
 * <p><b>Schedule.</b> A good search (a complete path, or a partial one from a mob that moved
 * since its last search, or that never searched before) keeps the base interval, so a mob
 * walking room to room tracks its target as before. A failed, skipped, or standing-still
 * partial search doubles the interval, up to {@link #MAX_INTERVAL_TICKS}. Only a search slower
 * than {@link #VERY_SLOW_SEARCH_NANOS} goes straight to the cap. An early retry (on goal start,
 * or when navigation finishes early) is allowed after a fast good search, or after the mob
 * moved since a search that was not slow, and never sooner than {@link #MIN_GAP_TICKS} after the last one.</p>
 *
 * <p><b>Thresholds.</b> With Sable Pathfinder installed every carriage search costs several
 * milliseconds (median 5–6 ms on a Dungeon Train, with a long tail that grows under CPU load: p90
 * 13 ms on a quiet run, 28–38 ms on a busy one), so "slow" sits above the usual cost: {@link #SLOW_SEARCH_NANOS} only removes the early retries, and
 * {@link #VERY_SLOW_SEARCH_NANOS} is the worst case that backs off fully.</p>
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

    /** How far the mob got since its previous search. */
    public enum Progress {
        /** No previous search to compare with. Given the benefit of the doubt. */
        FIRST,
        /** Moved meaningfully since the previous search. */
        MOVED,
        /** Still about where the previous search left it. */
        STILL;

        boolean counts() {
            return this != STILL;
        }
    }

    /** Longest wait between searches after repeated failures: 5 s. */
    public static final int MAX_INTERVAL_TICKS = 100;
    /** A search slower than this (25 ms) allows no early retry of either kind, and doubles a good interval. */
    public static final long SLOW_SEARCH_NANOS = 25_000_000L;
    /** A search slower than this (50 ms) is the worst case: unless it was good, it backs off fully. */
    public static final long VERY_SLOW_SEARCH_NANOS = 50_000_000L;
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
     * fast good search, so failures can never turn into a per-tick loop.
     */
    public boolean allowsEarlyRetry(long now) {
        return earlyRetryAllowed && now - lastSearchTick >= MIN_GAP_TICKS;
    }

    /** {@link #maySearch(long, boolean, Progress)} for a mob that has not moved. */
    public boolean maySearch(long now, boolean wantsEarly) {
        return maySearch(now, wantsEarly, Progress.STILL);
    }

    /**
     * True if the schedule allows a search at {@code now}, or the caller wants an early look and
     * either the last search was fast and good, or the mob has moved since. A mob that walked a
     * partial path to its end, or reached the next room and restarted its goal, has new ground to
     * search from. Only {@link Progress#MOVED} counts here: a mob with no earlier search has no
     * evidence of moving. Not after a slow search, and never inside {@link #MIN_GAP_TICKS}. A mob
     * that stands still can't use the progress route, so it can't become a per-tick loop.
     */
    public boolean maySearch(long now, boolean wantsEarly, Progress progress) {
        if (isDue(now) || (wantsEarly && allowsEarlyRetry(now))) {
            return true;
        }
        return wantsEarly && progress == Progress.MOVED && !lastSlow && now - lastSearchTick >= MIN_GAP_TICKS;
    }

    /** {@link #record(long, Outcome, long, int, Progress)} for a mob that has not moved. */
    public void record(long now, Outcome outcome, long elapsedNanos, int baseInterval) {
        record(now, outcome, elapsedNanos, baseInterval, Progress.STILL);
    }

    /**
     * Record a search (or a skipped one) at {@code now} and schedule the next.
     *
     * <p>A search counts as <em>good</em> if it reached the target, or if it was partial and the
     * mob moved since the last one (or never searched before). Partial is not a reliable failure
     * signal: with Sable Pathfinder installed, every carriage path comes back partial, even while
     * the mob walks room to room. A good search keeps the base interval, or double the base if it
     * was slow. Anything else (failed, skipped, partial while standing still) doubles the interval
     * up to the cap, and a very slow one goes straight to the cap.</p>
     *
     * @param baseInterval the normal re-path interval in ticks (at least 1)
     * @param elapsedNanos how long the search took; 0 for a skipped one
     * @param progress     how far the mob got since its previous search
     */
    public void record(long now, Outcome outcome, long elapsedNanos, int baseInterval, Progress progress) {
        int base = Math.max(1, baseInterval);
        int cap = Math.max(base, MAX_INTERVAL_TICKS);
        boolean slow = elapsedNanos > SLOW_SEARCH_NANOS;
        boolean verySlow = elapsedNanos > VERY_SLOW_SEARCH_NANOS;
        boolean good = outcome == Outcome.COMPLETE || (outcome == Outcome.PARTIAL && progress.counts());
        if (outcome != Outcome.SKIPPED) {
            lastSearchTick = now;
            lastSlow = slow;
        }
        if (good) {
            interval = slow ? Math.min(cap, base * 2) : base;
        } else if (verySlow) {
            interval = cap;
        } else {
            interval = Math.min(cap, interval <= 0 ? base * 2 : interval * 2);
        }
        earlyRetryAllowed = good && !slow;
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
