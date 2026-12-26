package games.brennan.playermob.entity;

import games.brennan.playermob.entity.GoldenApplePolicy.Apple;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Pure-logic tests for {@link GoldenApplePolicy}. */
class GoldenApplePolicyTest {

    private static final double EVEN = 1.0;
    private static final double STRONGER = 1.1;

    @Test
    void plainFirstEnchantedForAStrongerFoe() {
        assertEquals(Apple.PLAIN, GoldenApplePolicy.choose(true, true, EVEN, false, false));
        assertEquals(Apple.ENCHANTED, GoldenApplePolicy.choose(true, true, STRONGER, false, false));
    }

    @Test
    void usesWhatItHas() {
        assertEquals(Apple.PLAIN, GoldenApplePolicy.choose(true, false, STRONGER, false, false));
        assertEquals(Apple.ENCHANTED, GoldenApplePolicy.choose(false, true, EVEN, false, false));
        assertEquals(Apple.NONE, GoldenApplePolicy.choose(false, false, STRONGER, false, false));
    }

    @Test
    void neverWastesOne() {
        assertEquals(Apple.NONE, GoldenApplePolicy.choose(true, false, STRONGER, true, false));
        assertEquals(Apple.NONE, GoldenApplePolicy.choose(false, true, STRONGER, false, true));
        assertEquals(Apple.NONE, GoldenApplePolicy.choose(true, true, STRONGER, true, true));
        // Long after an enchanted apple its resistance lingers, but a plain one is worth eating again.
        assertEquals(Apple.PLAIN, GoldenApplePolicy.choose(true, true, STRONGER, false, true));
    }
}
