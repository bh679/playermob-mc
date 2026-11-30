package games.brennan.playermob.player;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Tick rules behind the Quickswap samples in {@link ReflexTracker}. */
class QuickswapTrackerTest {

    private ReflexTally tally = ReflexTally.EMPTY;
    private final ReflexTracker tracker = new ReflexTracker(update -> tally = update.apply(tally));

    @Test
    void aSlotChangeThenUseIsOneSample() {
        tracker.onSlotSelected(0, 0);           // baseline
        tracker.onSlotSelected(3, 100);
        tracker.onItemUse(104);
        assertEquals(1, tally.swapSamples());
        assertEquals(ReflexTally.swapToUseScore(4), tally.swapScore(), 1e-6);
    }

    @Test
    void theFirstSlotSeenIsOnlyTheBaseline() {
        tracker.onSlotSelected(5, 0);
        tracker.onItemUse(2);
        assertEquals(0, tally.swapSamples());
    }

    @Test
    void reselectingTheSameSlotIsNoSwap() {
        tracker.onSlotSelected(2, 0);
        tracker.onSlotSelected(2, 10);
        tracker.onItemUse(12);
        assertEquals(0, tally.swapSamples());
    }

    @Test
    void scrollingTimesFromTheFirstStep() {
        tracker.onSlotSelected(0, 0);
        tracker.onSlotSelected(1, 100);
        tracker.onSlotSelected(2, 103);
        tracker.onSlotSelected(3, 106);
        tracker.onItemUse(108);
        assertEquals(1, tally.swapSamples());
        assertEquals(ReflexTally.swapToUseScore(8), tally.swapScore(), 1e-6);
    }

    @Test
    void aSwapUsedTooLateIsNoSample() {
        tracker.onSlotSelected(0, 0);
        tracker.onSlotSelected(1, 100);
        tracker.onItemUse(100 + ReflexTracker.SWAP_WINDOW_TICKS + 1);
        assertEquals(0, tally.swapSamples());
    }

    @Test
    void expiryClosesAStaleSwap() {
        tracker.onSlotSelected(0, 0);
        tracker.onSlotSelected(1, 100);
        tracker.expire(100 + ReflexTracker.SWAP_WINDOW_TICKS + 1);
        tracker.onItemUse(100 + ReflexTracker.SWAP_WINDOW_TICKS + 2);
        assertEquals(0, tally.swapSamples());
    }

    @Test
    void oneUseResolvesOneSwap() {
        tracker.onSlotSelected(0, 0);
        tracker.onSlotSelected(1, 100);
        tracker.onItemUse(102);
        tracker.onItemUse(103);
        assertEquals(1, tally.swapSamples());
    }

    @Test
    void anOffhandSwapThenUseIsASample() {
        tracker.onOffhandSwap(50);
        tracker.onItemUse(55);
        assertEquals(1, tally.swapSamples());
    }

    @Test
    void containerClicksAreTimedFromTheOpeningThenFromEachOther() {
        tracker.onContainerOpen(0);
        tracker.onContainerClick(10);           // first click: 10 ticks after opening
        tracker.onContainerClick(14);           // gap 4
        tracker.onContainerClick(14);           // same tick: same gesture
        tracker.onContainerClick(19);           // gap 5
        tracker.onContainerClick(19 + ReflexTracker.CONTAINER_GAP_WINDOW_TICKS + 1); // deciding
        tracker.onContainerClose();
        assertEquals(1, tally.containerOpens());
        assertEquals(2, tally.containerGaps());
    }

    @Test
    void clicksWithNoContainerOpenAreIgnored() {
        tracker.onContainerClick(5);
        tracker.onContainerOpen(10);
        tracker.onContainerClose();
        tracker.onContainerClick(20);
        assertEquals(0, tally.containerOpens());
        assertEquals(0, tally.containerGaps());
    }

    @Test
    void aContainerLeftLongBeforeTheFirstClickIsNoOpenSample() {
        tracker.onContainerOpen(0);
        tracker.onContainerClick(ReflexTracker.CONTAINER_OPEN_WINDOW_TICKS + 1);
        tracker.onContainerClick(ReflexTracker.CONTAINER_OPEN_WINDOW_TICKS + 4);
        assertEquals(0, tally.containerOpens());
        assertEquals(1, tally.containerGaps());
    }
}
