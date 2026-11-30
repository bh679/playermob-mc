package games.brennan.playermob.entity;

import games.brennan.playermob.entity.CreakingHuntPolicy.Action;
import games.brennan.playermob.entity.CreakingHuntPolicy.Tier;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
}
