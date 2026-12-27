package games.brennan.playermob.entity;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * What a {@link PlayerMobEntity} has already used in the fight it is in. Shared by all of the mob's
 * {@code CombatConsumableGoal}s, so two of them (a potion and a golden apple) don't answer the same need.
 * Session memory: not saved, not synced.
 */
public final class FightConsumables {

    /** Foes it has already strengthened itself for, whichever item did it. */
    private final Set<UUID> preparedFor = new HashSet<>();
    private int fight;
    private int lastTargetTick;
    private int lastUseTick = -CombatConsumablePolicy.USE_GAP_TICKS;

    /** Call while the mob has a target. Returns the number of the current fight, which changes with each new one. */
    public int inFight(int now) {
        if (now - lastTargetTick > CombatConsumablePolicy.FIGHT_OVER_TICKS) {
            fight++;
            preparedFor.clear();
        }
        lastTargetTick = now;
        return fight;
    }

    public boolean isPreparedFor(UUID foe) {
        return preparedFor.contains(foe);
    }

    public void preparedFor(UUID foe) {
        preparedFor.add(foe);
    }

    public void used(int now) {
        lastUseTick = now;
    }

    /** Whether it used something so recently that it fights on before using more. */
    public boolean usedJustNow(int now) {
        return CombatConsumablePolicy.tooSoon(now - lastUseTick);
    }
}
