package games.brennan.playermob.entity.goal;

import games.brennan.playermob.entity.goal.RepathBackoff.Outcome;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The search schedule the carriage goals use to stay cheap after failed paths. */
class RepathBackoffTest {

    private static final int BASE = 10;
    private static final long FAST = 1_000_000L; // 1 ms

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
    void slowSearchWithoutProgressJumpsStraightToTheCap() {
        RepathBackoff b = new RepathBackoff();
        b.record(0, Outcome.PARTIAL, RepathBackoff.SLOW_SEARCH_NANOS + 1, BASE);
        assertEquals(RepathBackoff.MAX_INTERVAL_TICKS, b.interval());
        assertFalse(b.maySearch(1, true), "a slow search allows no early retry");
        assertFalse(b.maySearch(RepathBackoff.MAX_INTERVAL_TICKS - 1, true));
        assertTrue(b.maySearch(RepathBackoff.MAX_INTERVAL_TICKS, false));
    }

    @Test
    void slowCompleteSearchDoublesTheBaseAndAllowsNoEarlyRetry() {
        RepathBackoff b = new RepathBackoff();
        b.record(0, Outcome.COMPLETE, RepathBackoff.SLOW_SEARCH_NANOS + 1, BASE);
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
        assertFalse(b.maySearch(5, true, false), "standing still: wait for the schedule");
        assertFalse(b.maySearch(1, true, true), "never inside the minimum gap");
        assertTrue(b.maySearch(5, true, true), "walked the partial path out: look again");
        assertFalse(b.maySearch(5, false, true), "only when the caller wants an early look");
    }

    @Test
    void noProgressRetryAfterASlowSearch() {
        RepathBackoff b = new RepathBackoff();
        b.record(0, Outcome.PARTIAL, RepathBackoff.SLOW_SEARCH_NANOS + 1, BASE);
        assertFalse(b.maySearch(50, true, true));
        b.record(RepathBackoff.MAX_INTERVAL_TICKS, Outcome.SKIPPED, 0, BASE);
        assertFalse(b.maySearch(RepathBackoff.MAX_INTERVAL_TICKS + 5, true, true),
            "a skipped search does not clear the slow flag");
    }

    @Test
    void partialWhileProgressingKeepsTheBaseInterval() {
        // With Sable Pathfinder every carriage path is partial, even while the mob walks.
        RepathBackoff b = new RepathBackoff();
        for (long now = 0; now < 100; now += BASE) {
            b.record(now, Outcome.PARTIAL, FAST, BASE, true);
            assertEquals(BASE, b.interval(), "a progressing mob is never backed off");
        }
        assertTrue(b.maySearch(102, true), "early retry stays open while progressing");
    }

    @Test
    void progressResetsANoProgressStreak() {
        RepathBackoff b = new RepathBackoff();
        b.record(0, Outcome.PARTIAL, FAST, BASE, false);
        b.record(20, Outcome.PARTIAL, FAST, BASE, false);
        assertEquals(4 * BASE, b.interval());
        b.record(60, Outcome.PARTIAL, FAST, BASE, true);
        assertEquals(BASE, b.interval());
    }

    @Test
    void slowButProgressingDoublesTheBaseInsteadOfCapping() {
        RepathBackoff b = new RepathBackoff();
        b.record(0, Outcome.PARTIAL, RepathBackoff.SLOW_SEARCH_NANOS + 1, BASE, true);
        assertEquals(2 * BASE, b.interval());
        assertFalse(b.maySearch(5, true, true), "no retry ahead of schedule after a slow search");
        assertTrue(b.isDue(2 * BASE));
    }

    @Test
    void failedSearchIsNeverGoodEvenWhenProgressing() {
        RepathBackoff b = new RepathBackoff();
        b.record(0, Outcome.FAILED, FAST, BASE, true);
        assertEquals(2 * BASE, b.interval());
        b.record(20, Outcome.SKIPPED, 0, BASE, true);
        assertEquals(4 * BASE, b.interval());
    }

    @Test
    void capNeverDropsBelowAVeryLongBase() {
        RepathBackoff b = new RepathBackoff();
        b.record(0, Outcome.FAILED, FAST, 150);
        assertEquals(150, b.interval(), "a base above the cap is used as the cap");
    }
}
