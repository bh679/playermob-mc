package games.brennan.playermob.entity;

import games.brennan.playermob.entity.CombatConsumablePolicy.Space;
import games.brennan.playermob.entity.CombatConsumablePolicy.Tier;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pure-logic tests for {@link CombatConsumablePolicy}. */
class CombatConsumablePolicyTest {

    private static final float MAX = 20F;

    @Test
    void tierByReactionSpeed() {
        for (int rs = 0; rs <= 3; rs++) assertEquals(Tier.NEVER, CombatConsumablePolicy.tierFor(rs));
        for (int rs = 4; rs <= 5; rs++) assertEquals(Tier.OUTMATCHED, CombatConsumablePolicy.tierFor(rs));
        for (int rs = 6; rs <= 7; rs++) assertEquals(Tier.STEADY, CombatConsumablePolicy.tierFor(rs));
        for (int rs = 8; rs <= 10; rs++) assertEquals(Tier.TACTICAL, CombatConsumablePolicy.tierFor(rs));
        assertEquals(Tier.NEVER, CombatConsumablePolicy.tierFor(-4));
        assertEquals(Tier.TACTICAL, CombatConsumablePolicy.tierFor(40));
    }

    @Test
    void sizesUpInMeleeRangeOrOnSight() {
        assertFalse(CombatConsumablePolicy.sizesUpNow(Tier.NEVER, true));
        for (Tier tier : new Tier[] {Tier.OUTMATCHED, Tier.STEADY}) {
            assertFalse(CombatConsumablePolicy.sizesUpNow(tier, false));
            assertTrue(CombatConsumablePolicy.sizesUpNow(tier, true));
        }
        assertTrue(CombatConsumablePolicy.sizesUpNow(Tier.TACTICAL, false));
    }

    @Test
    void sizesUpJustBeforeItCanSwing() {
        assertTrue(CombatConsumablePolicy.inMeleeRange(MeleeSpacing.PLAYER_REACH + 0.9));
        assertFalse(CombatConsumablePolicy.inMeleeRange(MeleeSpacing.PLAYER_REACH + 1.1));
    }

    @Test
    void preparesByFoeStrength() {
        assertFalse(CombatConsumablePolicy.preparesFor(Tier.NEVER, 5.0));
        assertFalse(CombatConsumablePolicy.preparesFor(Tier.OUTMATCHED, 0.95));
        assertFalse(CombatConsumablePolicy.preparesFor(Tier.OUTMATCHED, 1.0));
        assertTrue(CombatConsumablePolicy.preparesFor(Tier.OUTMATCHED, 1.01));
        for (Tier tier : new Tier[] {Tier.STEADY, Tier.TACTICAL}) {
            assertFalse(CombatConsumablePolicy.preparesFor(tier, 0.89));
            assertTrue(CombatConsumablePolicy.preparesFor(tier, 0.9));
            assertTrue(CombatConsumablePolicy.preparesFor(tier, 2.0));
        }
    }

    @Test
    void topsUpWhenLosing() {
        assertFalse(CombatConsumablePolicy.topsUpMidFight(Tier.NEVER, 1F, MAX, 20F));
        assertFalse(CombatConsumablePolicy.topsUpMidFight(Tier.OUTMATCHED, 1F, MAX, 20F));

        assertTrue(CombatConsumablePolicy.topsUpMidFight(Tier.STEADY, 10F, MAX, 11F));
        assertFalse(CombatConsumablePolicy.topsUpMidFight(Tier.STEADY, 10.5F, MAX, 20F));
        assertTrue(CombatConsumablePolicy.topsUpMidFight(Tier.TACTICAL, 12F, MAX, 13F));
        assertFalse(CombatConsumablePolicy.topsUpMidFight(Tier.TACTICAL, 12.5F, MAX, 20F));

        // Hurt, but the foe is no better off.
        assertFalse(CombatConsumablePolicy.topsUpMidFight(Tier.STEADY, 8F, MAX, 8F));
        assertFalse(CombatConsumablePolicy.topsUpMidFight(Tier.TACTICAL, 8F, MAX, 5F));
    }

    @Test
    void pauseShrinksWithReactionSpeed() {
        assertEquals(30, CombatConsumablePolicy.pauseTicks(4));
        assertEquals(20, CombatConsumablePolicy.pauseTicks(6));
        assertEquals(10, CombatConsumablePolicy.pauseTicks(8));
        assertEquals(0, CombatConsumablePolicy.pauseTicks(10));
    }

    @Test
    void onlyTheTacticalMakeSpace() {
        for (Tier tier : Tier.values()) {
            assertEquals(tier == Tier.TACTICAL, CombatConsumablePolicy.makesSpace(tier));
        }
    }

    @Test
    void finishesOffAFoeThatIsNearlyDead() {
        for (int reaction : new int[] {6, 7, 8, 10}) {
            Tier tier = CombatConsumablePolicy.tierFor(reaction);
            assertTrue(CombatConsumablePolicy.finishesOff(tier, 24F, 8.0), "three hits left");
            assertFalse(CombatConsumablePolicy.finishesOff(tier, 24.5F, 8.0), "four hits left");
        }
        assertFalse(CombatConsumablePolicy.finishesOff(CombatConsumablePolicy.tierFor(5), 1F, 8.0), "not that clever");
    }

    @Test
    void backsOffUntilClearOrCornered() {
        assertEquals(Space.KEEP_GOING, CombatConsumablePolicy.space(3.0, 10, 5, 0));
        assertEquals(Space.CLEAR, CombatConsumablePolicy.space(8.0, 0, 0, 0));
        assertEquals(Space.CORNERED, CombatConsumablePolicy.space(3.0, 10, 10, 10), "no way out");
        assertEquals(Space.CORNERED, CombatConsumablePolicy.space(3.0, 60, 40, 0), "can't shake it off");
        assertEquals(Space.CORNERED, CombatConsumablePolicy.space(7.9, 100, 0, 0), "took too long");
        assertEquals(Space.CLEAR, CombatConsumablePolicy.space(8.0, 100, 40, 10), "made it at the last moment");
    }

    @Test
    void foeStrengthIsRelative() {
        assertEquals(1.0, DispositionResolver.foeStrength(25, 25), 1e-9);
        assertEquals(2.0, DispositionResolver.foeStrength(10, 20), 1e-9);
        assertTrue(Double.isFinite(DispositionResolver.foeStrength(0, 20)));
    }
}
