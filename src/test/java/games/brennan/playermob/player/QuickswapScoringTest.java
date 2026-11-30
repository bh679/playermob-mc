package games.brennan.playermob.player;

import games.brennan.playermob.entity.ReactionChannel;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The echo's Items (Quickswap) reaction speed, scored from swap-to-use and container clicks. */
class QuickswapScoringTest {

    private static ReflexTally repeat(int n, UnaryOperator<ReflexTally> f) {
        ReflexTally t = ReflexTally.EMPTY;
        for (int i = 0; i < n; i++) t = f.apply(t);
        return t;
    }

    @Test
    void swapScoreRampsFromFastToSlow() {
        assertEquals(10.0, ReflexTally.swapToUseScore(0), 1e-9);
        assertEquals(10.0, ReflexTally.swapToUseScore(3), 1e-9);
        assertEquals(5.0, ReflexTally.swapToUseScore(8), 1e-9);
        assertEquals(0.0, ReflexTally.swapToUseScore(20), 1e-9);
        assertEquals(0.0, ReflexTally.swapToUseScore(40), 1e-9);
    }

    @Test
    void fastSwapsScoreHighSlowSwapsLow() {
        assertTrue(repeat(30, t -> t.withSwapToUse(2)).reactionSpeed(ReactionChannel.ITEMS) >= 8);
        assertTrue(repeat(30, t -> t.withSwapToUse(18)).reactionSpeed(ReactionChannel.ITEMS) <= 2);
    }

    @Test
    void oneLuckySwapCantJumpToTheTop() {
        assertTrue(ReflexTally.EMPTY.withSwapToUse(0).reactionSpeed(ReactionChannel.ITEMS) <= 2);
    }

    @Test
    void quickContainerHandlingScoresHigh() {
        ReflexTally quick = repeat(30, t -> t.withContainerGap(3));
        for (int i = 0; i < 10; i++) quick = quick.withContainerOpen(6);
        assertTrue(quick.reactionSpeed(ReactionChannel.ITEMS) >= 8);
        ReflexTally slow = repeat(30, t -> t.withContainerGap(15));
        for (int i = 0; i < 10; i++) slow = slow.withContainerOpen(40);
        assertEquals(0, slow.reactionSpeed(ReactionChannel.ITEMS));
    }

    @Test
    void itemEvidenceLeavesTheOverallScoreAndOtherChannelsAlone() {
        ReflexTally fights = repeat(30, t -> t.withStrikeBack(8));
        ReflexTally fightsAndSwaps = fights;
        for (int i = 0; i < 30; i++) fightsAndSwaps = fightsAndSwaps.withSwapToUse(0).withContainerGap(2);
        assertEquals(fights.rawScore(), fightsAndSwaps.rawScore(), 1e-9);
        assertEquals(fights.reactionSpeed(ReactionChannel.MELEE), fightsAndSwaps.reactionSpeed(ReactionChannel.MELEE));
        assertTrue(fightsAndSwaps.reactionSpeed(ReactionChannel.ITEMS) >= 8);
    }

    @Test
    void itemTalliesSurviveSaveAndLoad() {
        ReflexTally t = ReflexTally.EMPTY.withSwapToUse(5).withContainerGap(4).withContainerOpen(12);
        CompoundTag tag = t.save();
        ReflexTally back = ReflexTally.load(tag);
        assertEquals(1, back.swapSamples());
        assertEquals(t.swapScore(), back.swapScore(), 1e-6);
        assertEquals(1, back.containerGaps());
        assertEquals(1, back.containerOpens());
        assertEquals(t.reactionSpeed(ReactionChannel.ITEMS), back.reactionSpeed(ReactionChannel.ITEMS));
    }

    @Test
    void anOldTallyWithoutItemKeysLoadsAsNoItemEvidence() {
        CompoundTag old = repeat(10, t -> t.withStrikeBack(6)).save();
        for (String key : new String[] {"SwapSamples", "SwapScore", "ContainerGapSum", "ContainerGaps",
                "ContainerOpenSum", "ContainerOpens"}) {
            old.remove(key);
        }
        ReflexTally back = ReflexTally.load(old);
        assertEquals(0, back.swapSamples());
        assertEquals(0, back.reactionSpeed(ReactionChannel.ITEMS));
    }
}
