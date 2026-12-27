package games.brennan.playermob.entity.goal;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Timing of {@link FallenOffCheck}: soon enough to catch the train, without a carriage scan every tick. */
class FallenOffCheckTest {

    private int age = 1000;
    private boolean fallen = false;
    private int scans = 0;
    private final FallenOffCheck check = new FallenOffCheck(() -> age, () -> {
        scans++;
        return fallen;
    });

    @Test
    void aMobAlreadyOffTheTrainIsCaughtOnTheFirstLook() {
        fallen = true;
        assertTrue(check.mustReboard());
    }

    @Test
    void aFallIsNoticedWithinHalfASecondWhicheverTicksTheGoalRunsOn() {
        for (int start : new int[] {0, 1}) {   // goals are evaluated on odd ticks for some mobs, even for others
            FallenOffCheck c = new FallenOffCheck(() -> age, () -> fallen);
            age = 2000 + start;
            fallen = false;
            assertFalse(c.mustReboard());
            fallen = true;
            int waited = 0;
            while (!c.mustReboard()) {
                age += 2;
                waited += 2;
            }
            assertEquals(FallenOffCheck.RECHECK_TICKS, waited);
        }
    }

    @Test
    void theAnswerIsReusedBetweenLooks() {
        for (int i = 0; i < FallenOffCheck.RECHECK_TICKS; i++) {
            check.mustReboard();
            age++;
        }
        assertEquals(1, scans);
        check.mustReboard();
        assertEquals(2, scans);
    }

    @Test
    void socialGoalsResumeOnceTheMobIsBackAboard() {
        fallen = true;
        assertTrue(check.mustReboard());
        fallen = false;
        age += FallenOffCheck.RECHECK_TICKS;
        assertFalse(check.mustReboard());
    }
}
