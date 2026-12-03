package games.brennan.playermob.entity.goal;

import games.brennan.playermob.entity.goal.RepathBackoff.Outcome;
import games.brennan.playermob.entity.goal.RepathBackoff.Progress;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The search schedule the carriage goals use to stay cheap after failed paths. */
class RepathBackoffTest {

    private static final int BASE = 10;
    private static final long FAST = 1_000_000L; // 1 ms
    private static final long SABLE_TYPICAL = 13_000_000L; // p90 of a Sable Pathfinder carriage search
    private static final long SLOW = RepathBackoff.SLOW_SEARCH_NANOS + 1;
    private static final long VERY_SLOW = RepathBackoff.VERY_SLOW_SEARCH_NANOS + 1;

    @Test
    void firstSearchIsDueImmediately() {
        RepathBackoff b = new RepathBackoff();
        assertTrue(b.isDue(0));
        assertTrue(b.maySearch(0, true));
    }

    @Test
    void completePathKeepsTheBaseInterval() {
        RepathBackoff b = new RepathBackoff();
        b.record(0, Outcome.COMPLETE, FAST, BASE);
        assertFalse(b.isDue(BASE - 1));
        assertTrue(b.isDue(BASE));
        b.record(BASE, Outcome.COMPLETE, FAST, BASE);
        assertEquals(BASE, b.interval());
    }

    @Test
    void failuresDoubleTheIntervalUpToTheCap() {
        RepathBackoff b = new RepathBackoff();
        long now = 0;
        int[] expected = {20, 40, 80, 100, 100};
        for (int want : expected) {
            b.record(now, Outcome.PARTIAL, FAST, BASE);
            assertEquals(want, b.interval());
            assertFalse(b.isDue(now + want - 1), "no search before the interval");
            assertTrue(b.isDue(now + want));
            now += want;
        }
    }

    @Test
    void failedAndSkippedBackOffLikePartial() {
        RepathBackoff failed = new RepathBackoff();
        failed.record(0, Outcome.FAILED, FAST, BASE);
        RepathBackoff skipped = new RepathBackoff();
        skipped.record(0, Outcome.SKIPPED, 0, BASE);
        assertEquals(2 * BASE, failed.interval());
        assertEquals(2 * BASE, skipped.interval());
    }

    @Test
    void completeResetsAFailureStreak() {
        RepathBackoff b = new RepathBackoff();
        b.record(0, Outcome.FAILED, FAST, BASE);
        b.record(20, Outcome.FAILED, FAST, BASE);
        b.record(60, Outcome.COMPLETE, FAST, BASE);
        assertEquals(BASE, b.interval());
        b.record(70, Outcome.PARTIAL, FAST, BASE);
        assertEquals(2 * BASE, b.interval(), "streak restarts from the base");
    }

    @Test
    void verySlowSearchWithoutProgressJumpsStraightToTheCap() {
        RepathBackoff b = new RepathBackoff();
        b.record(0, Outcome.PARTIAL, VERY_SLOW, BASE);
        assertEquals(RepathBackoff.MAX_INTERVAL_TICKS, b.interval());
        assertFalse(b.maySearch(1, true), "a very slow search allows no early retry");
        assertFalse(b.maySearch(RepathBackoff.MAX_INTERVAL_TICKS - 1, true));
        assertTrue(b.maySearch(RepathBackoff.MAX_INTERVAL_TICKS, false));
    }

    @Test
    void slowCompleteSearchDoublesTheBaseAndAllowsNoEarlyRetry() {
        RepathBackoff b = new RepathBackoff();
        b.record(0, Outcome.COMPLETE, SLOW, BASE);
        assertEquals(2 * BASE, b.interval());
        assertFalse(b.maySearch(5, true));
    }

    @Test
    void earlyRetryOnlyAfterAFastCompleteAndNotBackToBack() {
        RepathBackoff b = new RepathBackoff();
        b.record(0, Outcome.COMPLETE, FAST, BASE);
        assertFalse(b.maySearch(1, true), "never twice within the minimum gap");
        assertTrue(b.maySearch(RepathBackoff.MIN_GAP_TICKS, true));
        assertFalse(b.maySearch(RepathBackoff.MIN_GAP_TICKS, false), "not due on schedule yet");

        b.record(2, Outcome.PARTIAL, FAST, BASE);
        assertFalse(b.maySearch(10, true), "no early retry after a partial path");
        b.record(30, Outcome.SKIPPED, 0, BASE);
        assertFalse(b.maySearch(40, true), "no early retry after a skipped search");
    }

    @Test
    void reuseWaitsTheBaseIntervalAndKeepsTheStreak() {
        RepathBackoff b = new RepathBackoff();
        b.record(0, Outcome.PARTIAL, FAST, BASE);
        b.recordReuse(20, BASE);
        assertFalse(b.isDue(29));
        assertTrue(b.isDue(30));
        b.record(30, Outcome.PARTIAL, FAST, BASE);
        assertEquals(4 * BASE, b.interval(), "reuse does not reset the failure streak");
    }

    @Test
    void progressAllowsARetryAfterAPartialPath() {
        RepathBackoff b = new RepathBackoff();
        b.record(0, Outcome.PARTIAL, FAST, BASE);
        assertFalse(b.maySearch(5, true, Progress.STILL), "standing still: wait for the schedule");
        assertFalse(b.maySearch(1, true, Progress.MOVED), "never inside the minimum gap");
        assertTrue(b.maySearch(5, true, Progress.MOVED), "walked the partial path out: look again");
        assertFalse(b.maySearch(5, false, Progress.MOVED), "only when the caller wants an early look");
    }

    @Test
    void noProgressRetryAfterASlowSearch() {
        RepathBackoff b = new RepathBackoff();
        b.record(0, Outcome.PARTIAL, SLOW, BASE);
        assertFalse(b.maySearch(5, true, Progress.MOVED));
        b.record(20, Outcome.SKIPPED, 0, BASE);
        assertFalse(b.maySearch(25, true, Progress.MOVED),
            "a skipped search does not clear the slow flag");
    }

    @Test
    void partialWhileProgressingKeepsTheBaseInterval() {
        // With Sable Pathfinder every carriage path is partial, even while the mob walks.
        RepathBackoff b = new RepathBackoff();
        for (long now = 0; now < 100; now += BASE) {
            b.record(now, Outcome.PARTIAL, FAST, BASE, Progress.MOVED);
            assertEquals(BASE, b.interval(), "a progressing mob is never backed off");
        }
        assertTrue(b.maySearch(102, true), "early retry stays open while progressing");
    }

    @Test
    void progressResetsANoProgressStreak() {
        RepathBackoff b = new RepathBackoff();
        b.record(0, Outcome.PARTIAL, FAST, BASE, Progress.STILL);
        b.record(20, Outcome.PARTIAL, FAST, BASE, Progress.STILL);
        assertEquals(4 * BASE, b.interval());
        b.record(60, Outcome.PARTIAL, FAST, BASE, Progress.MOVED);
        assertEquals(BASE, b.interval());
    }

    @Test
    void slowButProgressingDoublesTheBaseInsteadOfCapping() {
        RepathBackoff b = new RepathBackoff();
        b.record(0, Outcome.PARTIAL, VERY_SLOW, BASE, Progress.MOVED);
        assertEquals(2 * BASE, b.interval());
        assertFalse(b.maySearch(5, true, Progress.MOVED), "no retry ahead of schedule after a slow search");
        assertTrue(b.isDue(2 * BASE));
    }

    @Test
    void failedSearchIsNeverGoodEvenWhenProgressing() {
        RepathBackoff b = new RepathBackoff();
        b.record(0, Outcome.FAILED, FAST, BASE, Progress.MOVED);
        assertEquals(2 * BASE, b.interval());
        b.record(20, Outcome.SKIPPED, 0, BASE, Progress.FIRST);
        assertEquals(4 * BASE, b.interval());
    }

    @Test
    void capNeverDropsBelowAVeryLongBase() {
        RepathBackoff b = new RepathBackoff();
        b.record(0, Outcome.FAILED, FAST, 150);
        assertEquals(150, b.interval(), "a base above the cap is used as the cap");
    }

    @Test
    void typicalSablePathfinderSearchIsNotSlow() {
        RepathBackoff b = new RepathBackoff();
        b.record(0, Outcome.PARTIAL, SABLE_TYPICAL, BASE, Progress.MOVED);
        assertEquals(BASE, b.interval(), "a 13 ms search while marching keeps the base interval");
        assertTrue(b.maySearch(5, true, Progress.MOVED), "and leaves the retry after moving open");
    }

    @Test
    void slowSearchWithoutProgressDoublesInsteadOfCapping() {
        RepathBackoff b = new RepathBackoff();
        b.record(0, Outcome.PARTIAL, SLOW, BASE);
        assertEquals(2 * BASE, b.interval(), "slow but not very slow backs off like a failure");
        assertFalse(b.maySearch(5, true), "and allows no early retry");
        assertTrue(b.isDue(2 * BASE));
    }

    @Test
    void firstPartialSearchCountsAsGood() {
        RepathBackoff b = new RepathBackoff();
        b.record(0, Outcome.PARTIAL, SABLE_TYPICAL, BASE, Progress.FIRST);
        assertEquals(BASE, b.interval(), "a first search is not punished for having no earlier position");
        assertTrue(b.maySearch(RepathBackoff.MIN_GAP_TICKS, true, Progress.STILL),
            "a fast good first search allows an early retry");
    }

    @Test
    void slowFirstSearchIsNotParkedAtTheCap() {
        RepathBackoff b = new RepathBackoff();
        b.record(0, Outcome.PARTIAL, SLOW, BASE, Progress.FIRST);
        assertEquals(2 * BASE, b.interval(), "slow but good: doubled base, not the 5 s cap");
    }

    @Test
    void restartAfterMovingMaySearchDuringABackOff() {
        // A mob backed off while stuck, then walked on (e.g. reached the next room or landed a
        // leap) and its goal restarted: it may look again from the new spot.
        RepathBackoff b = new RepathBackoff();
        b.record(0, Outcome.PARTIAL, FAST, BASE, Progress.STILL);
        b.record(20, Outcome.PARTIAL, FAST, BASE, Progress.STILL);
        assertFalse(b.isDue(30));
        assertTrue(b.maySearch(30, true, Progress.MOVED));
        assertFalse(b.maySearch(30, true, Progress.STILL), "a restart without moving waits");
    }

    @Test
    void skippedFirstSearchCannotLoopEveryTick() {
        // A skipped search records no position, so the mob stays FIRST: that must not open the
        // progress retry, or an unloaded target would be re-checked every tick.
        RepathBackoff b = new RepathBackoff();
        b.record(0, Outcome.SKIPPED, 0, BASE, Progress.FIRST);
        assertFalse(b.maySearch(RepathBackoff.MIN_GAP_TICKS, true, Progress.FIRST));
        assertFalse(b.maySearch(2 * BASE - 1, true, Progress.FIRST));
        assertTrue(b.maySearch(2 * BASE, true, Progress.FIRST));
    }
}
