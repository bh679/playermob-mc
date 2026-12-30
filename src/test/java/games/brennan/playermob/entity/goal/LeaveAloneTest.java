package games.brennan.playermob.entity.goal;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LeaveAloneTest {

    @Test
    void aThingIsLeftAloneForAWhileAndThenTriedAgain() {
        LeaveAlone items = new LeaveAlone(200);
        assertFalse(items.contains(7, 1000));
        items.add(7, 1000);
        assertTrue(items.contains(7, 1000));
        assertTrue(items.contains(7, 1199));
        assertFalse(items.contains(7, 1200));
    }

    @Test
    void otherThingsAreNotAffected() {
        LeaveAlone items = new LeaveAlone(200);
        items.add(7, 1000);
        items.add(8, 1100);
        assertFalse(items.contains(9, 1100));
        assertTrue(items.contains(7, 1150));
        assertTrue(items.contains(8, 1250));
    }
}
