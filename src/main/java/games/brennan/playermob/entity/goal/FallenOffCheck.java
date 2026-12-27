package games.brennan.playermob.entity.goal;

import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;

/**
 * "Has this mob just fallen off the train?", for social goals that must stand down so
 * {@link TrainRecoveryGoal} can start. They share its priority, and an equal priority never interrupts
 * a running goal, so a mob knocked off mid-greeting used to keep bowing while the train left.
 *
 * <p>The answer is kept for {@link #RECHECK_TICKS}, because finding it looks at every carriage. Timed by
 * the mob's age, not by {@code age % n}: goals are only evaluated on every other tick, so a fixed
 * remainder would never come up for half the mobs.</p>
 */
final class FallenOffCheck {

    /** How long an answer is reused, in ticks. */
    static final int RECHECK_TICKS = 10;

    private final IntSupplier age;
    private final BooleanSupplier fallen;
    private boolean checked;
    private int checkedAt;
    private boolean answer;

    FallenOffCheck(IntSupplier age, BooleanSupplier fallen) {
        this.age = age;
        this.fallen = fallen;
    }

    /** True if the mob should be getting back aboard instead of whatever it is doing. */
    boolean mustReboard() {
        int now = age.getAsInt();
        if (!checked || now - checkedAt >= RECHECK_TICKS) {
            checked = true;
            checkedAt = now;
            answer = fallen.getAsBoolean();
        }
        return answer;
    }
}
