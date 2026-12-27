package games.brennan.playermob.entity;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pure-logic tests for {@link FightConsumables}: a potion and an apple don't answer the same need. */
class FightConsumablesTest {

    private static final UUID FOE = new UUID(1, 1);
    private static final UUID OTHER = new UUID(2, 2);

    @Test
    void onePreparationPerFoe() {
        FightConsumables used = new FightConsumables();
        used.inFight(1000);
        assertFalse(used.isPreparedFor(FOE));
        used.preparedFor(FOE);
        assertTrue(used.isPreparedFor(FOE));
        assertFalse(used.isPreparedFor(OTHER));
    }

    @Test
    void aNewFightStartsAfresh() {
        FightConsumables used = new FightConsumables();
        int first = used.inFight(1000);
        used.preparedFor(FOE);
        assertEquals(first, used.inFight(1200), "10 s without a target is still the same fight");
        assertTrue(used.isPreparedFor(FOE));
        assertNotEquals(first, used.inFight(1401));
        assertFalse(used.isPreparedFor(FOE));
    }

    @Test
    void waitsBetweenUses() {
        FightConsumables used = new FightConsumables();
        assertFalse(used.usedJustNow(0), "nothing used yet");
        used.used(500);
        assertTrue(used.usedJustNow(599));
        assertFalse(used.usedJustNow(600));
    }
}
