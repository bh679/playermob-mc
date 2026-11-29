package games.brennan.playermob.entity;

import games.brennan.playermob.entity.TotemOffhandPolicy.Candidate;
import games.brennan.playermob.entity.TotemOffhandPolicy.Offhand;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TotemOffhandPolicyTest {

    @Test
    void lowestRankWins() {
        Candidate undying = new Candidate(4, 1, 1, true);
        Candidate weak = new Candidate(2, 4, 9, true);
        assertEquals(undying, TotemOffhandPolicy.best(List.of(weak, undying)));
    }

    @Test
    void equalRanksPreferTheMostCarried() {
        Candidate few = new Candidate(1, 2, 1, true);
        Candidate many = new Candidate(3, 2, 5, true);
        assertEquals(many, TotemOffhandPolicy.best(List.of(few, many)));
    }

    @Test
    void disallowedAndNonTotemsAreSkipped() {
        Candidate breathless = new Candidate(0, 5, 1, false);
        Candidate notATotem = new Candidate(1, 0, 64, true);
        assertNull(TotemOffhandPolicy.best(List.of(breathless, notATotem)));
    }

    @Test
    void shieldKeepsTheOffhandAboveHalfHealth() {
        Candidate best = new Candidate(0, 1, 1, true);
        assertFalse(TotemOffhandPolicy.shouldEquip(best, Offhand.SHIELD, null, false));
        assertTrue(TotemOffhandPolicy.shouldEquip(best, Offhand.SHIELD, null, true));
        assertTrue(TotemOffhandPolicy.shouldEquip(best, Offhand.EMPTY, null, false));
        assertFalse(TotemOffhandPolicy.shouldEquip(best, Offhand.OTHER, null, true));
        assertTrue(TotemOffhandPolicy.lowHealth(10.0F, 20.0F));
        assertFalse(TotemOffhandPolicy.lowHealth(10.5F, 20.0F));
    }

    @Test
    void aBetterTotemReplacesTheHeldOne() {
        Candidate held = new Candidate(-1, 4, 1, true);
        assertTrue(TotemOffhandPolicy.shouldEquip(new Candidate(0, 2, 1, true), Offhand.TOTEM, held, false));
        assertFalse(TotemOffhandPolicy.shouldEquip(new Candidate(0, 4, 3, true), Offhand.TOTEM, held, false));
    }

    @Test
    void aTotemThatMayNoLongerBeHeldIsStowedAndReplaced() {
        Candidate held = new Candidate(-1, 5, 1, false); // breathless, out of air
        assertTrue(TotemOffhandPolicy.shouldStow(held));
        assertTrue(TotemOffhandPolicy.shouldEquip(new Candidate(0, 5, 1, true), Offhand.TOTEM, held, false));
        assertFalse(TotemOffhandPolicy.shouldStow(new Candidate(-1, 5, 1, true)));
    }

    @Test
    void shieldComesBackOnceHealed() {
        assertTrue(TotemOffhandPolicy.shieldBack(true, true, false));
        assertFalse(TotemOffhandPolicy.shieldBack(true, true, true));
        assertFalse(TotemOffhandPolicy.shieldBack(true, false, false));
    }
}
