package games.brennan.playermob.entity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BreachSwapPolicyTest {

    private static final float BREACH_IV = 0.6F;

    @Test
    void needsTenOnBothChannels() {
        assertTrue(BreachSwapPolicy.applies(10, 10, true, true, 4, 20));
        assertFalse(BreachSwapPolicy.applies(9, 10, true, true, 4, 20));
        assertFalse(BreachSwapPolicy.applies(10, 9, true, true, 4, 20));
        assertFalse(BreachSwapPolicy.applies(9, 9, true, true, 4, 20));
    }

    @Test
    void needsTheGear() {
        assertFalse(BreachSwapPolicy.applies(10, 10, true, false, 4, 20), "no sword carried");
        assertFalse(BreachSwapPolicy.applies(10, 10, false, true, 4, 20), "sword or axe not in hand");
        assertFalse(BreachSwapPolicy.applies(10, 10, true, true, 0, 20), "mace without Breach, or none");
        assertTrue(BreachSwapPolicy.applies(10, 10, true, true, 1, 20), "Breach I is enough");
    }

    @Test
    void needsAnArmouredFoe() {
        assertFalse(BreachSwapPolicy.applies(10, 10, true, true, 4, 0));
        assertTrue(BreachSwapPolicy.applies(10, 10, true, true, 4, 1));
    }

    /** A player's netherite sword (8) against full diamond, iron and leather, as vanilla CombatRules gives it. */
    @Test
    void damageMatchesVanillaMaths() {
        assertEquals(2.24F, plain(8, 20, 8), 0.001F);
        assertEquals(7.04F, swapped(8, 20, 8), 0.001F);
        assertEquals(4.48F, plain(8, 15, 0), 0.001F);
        assertEquals(8.0F, swapped(8, 15, 0), 0.001F, "Breach can't push armour below nothing");
        assertEquals(10.34F, plain(11, 7, 0), 0.01F);
    }

    /** The figures measured in a running NeoForge 1.21.1 game: a diamond sword (7) against full diamond. */
    @Test
    void damageMatchesTheMeasuredHits() {
        assertEquals(1.89F, plain(7, 20, 8), 0.001F);
        assertEquals(6.09F, swapped(7, 20, 8), 0.001F);
    }

    @Test
    void swapsOnlyWhenItHitsHarder() {
        // Sharpness V adds 3 to the sword's hit and nothing to the swapped one.
        assertTrue(BreachSwapPolicy.hitsHarder(swapped(8, 20, 8), plain(11, 20, 8)), "full diamond");
        assertTrue(BreachSwapPolicy.hitsHarder(swapped(8, 15, 0), plain(11, 15, 0)), "full iron");
        assertFalse(BreachSwapPolicy.hitsHarder(swapped(8, 7, 0), plain(11, 7, 0)), "full leather");
        assertTrue(BreachSwapPolicy.hitsHarder(swapped(8, 7, 0), plain(8, 7, 0)), "full leather, plain sword");
        assertFalse(BreachSwapPolicy.hitsHarder(5.0F, 5.0F), "a tie is not worth it");
    }

    @Test
    void swordIsBackBeforeTheNextSwing() {
        assertTrue(BreachSwapPolicy.HOLD_TICKS > 0 && BreachSwapPolicy.HOLD_TICKS < 19);
    }

    private static float plain(float damage, float armor, float toughness) {
        return BreachSwapPolicy.afterArmor(damage, BreachSwapPolicy.armorFraction(damage, armor, toughness));
    }

    private static float swapped(float damage, float armor, float toughness) {
        return BreachSwapPolicy.afterArmor(damage,
            BreachSwapPolicy.armorFraction(damage, armor, toughness) - BREACH_IV);
    }
}
