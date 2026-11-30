package games.brennan.playermob.entity;

import games.brennan.playermob.entity.CreakingHuntPolicy.Action;
import games.brennan.playermob.entity.CreakingHuntPolicy.Stance;
import games.brennan.playermob.entity.CreakingHuntPolicy.Tier;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CreakingHuntPolicyTest {

    @Test
    void tiersSplitAtFourAndEight() {
        for (int rs = 0; rs <= 3; rs++) assertEquals(Tier.FIGHT_OR_FLEE, CreakingHuntPolicy.tierFor(rs));
        for (int rs = 4; rs <= 7; rs++) assertEquals(Tier.SEARCH_LOGS, CreakingHuntPolicy.tierFor(rs));
        for (int rs = 8; rs <= 10; rs++) assertEquals(Tier.GO_FOR_HEART, CreakingHuntPolicy.tierFor(rs));
    }

    @Test
    void neutralDefaultSearchesTheLogs() {
        assertEquals(Tier.SEARCH_LOGS, CreakingHuntPolicy.tierFor(DispositionTraits.DEFAULT));
    }

    @Test
    void outOfRangeSpeedsClamp() {
        assertEquals(Tier.FIGHT_OR_FLEE, CreakingHuntPolicy.tierFor(-5));
        assertEquals(Tier.GO_FOR_HEART, CreakingHuntPolicy.tierFor(99));
    }

    @Test
    void slowMobsNeverHunt() {
        assertEquals(Action.GIVE_UP, CreakingHuntPolicy.choose(Tier.FIGHT_OR_FLEE, true, true, true));
    }

    @Test
    void searchersMineWhatTheySeeAndNeverDig() {
        assertEquals(Action.MINE_HEART, CreakingHuntPolicy.choose(Tier.SEARCH_LOGS, false, true, true));
        assertEquals(Action.MINE_LOG, CreakingHuntPolicy.choose(Tier.SEARCH_LOGS, false, false, true));
        assertEquals(Action.GIVE_UP, CreakingHuntPolicy.choose(Tier.SEARCH_LOGS, false, false, false));
        // Even told where the heart is, a searcher doesn't tunnel to it.
        assertEquals(Action.GIVE_UP, CreakingHuntPolicy.choose(Tier.SEARCH_LOGS, true, false, false));
    }

    @Test
    void quickMobsGoStraightForTheHeart() {
        assertEquals(Action.MINE_HEART, CreakingHuntPolicy.choose(Tier.GO_FOR_HEART, true, true, true));
        assertEquals(Action.DIG_TO_HEART, CreakingHuntPolicy.choose(Tier.GO_FOR_HEART, true, false, true));
        // Heart not found: falls back to searching the logs.
        assertEquals(Action.MINE_LOG, CreakingHuntPolicy.choose(Tier.GO_FOR_HEART, false, false, true));
        assertEquals(Action.GIVE_UP, CreakingHuntPolicy.choose(Tier.GO_FOR_HEART, false, false, false));
    }

    @Test
    void aggressionSplitsAtTwoAndFive() {
        for (int ff = 0; ff <= 2; ff++) assertEquals(Stance.AVOID, CreakingHuntPolicy.stanceFor(ff));
        for (int ff = 3; ff <= 5; ff++) assertEquals(Stance.RUN_PAST, CreakingHuntPolicy.stanceFor(ff));
        for (int ff = 6; ff <= 10; ff++) assertEquals(Stance.ENGAGE, CreakingHuntPolicy.stanceFor(ff));
        assertEquals(Stance.AVOID, CreakingHuntPolicy.stanceFor(-3));
        assertEquals(Stance.ENGAGE, CreakingHuntPolicy.stanceFor(42));
    }

    @Test
    void onlyHandyBuildersGoOverTheTop() {
        assertFalse(CreakingHuntPolicy.mayGoOverTop(3));
        assertTrue(CreakingHuntPolicy.mayGoOverTop(4));
        assertTrue(CreakingHuntPolicy.mayGoOverTop(10));
    }

    @Test
    void routeIsClearOnlyWithRoomToSpare() {
        // Running x 0 -> 9 along z 2.
        assertFalse(CreakingHuntPolicy.routeClear(0, 9, 2, 4.5, 2.5));   // standing in the way
        assertFalse(CreakingHuntPolicy.routeClear(0, 9, 2, 4.5, 4.5));   // 2.5 off the line
        assertTrue(CreakingHuntPolicy.routeClear(0, 9, 2, 4.5, 5.5));    // 3.5 off the line
        assertTrue(CreakingHuntPolicy.routeClear(0, 9, 2, 14.0, 2.0));   // well beyond the far end
        assertFalse(CreakingHuntPolicy.routeClear(9, 0, 2, -1.0, 2.0));  // just past the far end
    }

    @Test
    void roofIsTheFirstStandableCellAboveTheCeiling() {
        // Head at 0, air 1-2, ceiling 3-4 (two thick), sky above.
        assertEquals(5, CreakingHuntPolicy.roofStandY(0, y -> y == 3 || y == 4));
        // Open sky: no ceiling at all.
        assertNull(CreakingHuntPolicy.roofStandY(0, y -> false));
        // Ceiling with only one free cell above before another solid layer: next standable spot higher up.
        assertEquals(7, CreakingHuntPolicy.roofStandY(0, y -> y == 2 || y == 4 || y == 6));
    }
}
