package games.brennan.playermob.compat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Dispatch tests for the {@link PlayerMobItemReleaseHooks} seam: the default lets everything go,
 * null/empty stacks never reach the consumer, and a consumer fault lets the item go rather than
 * costing ordinary drops. The live call sites (death, drop, gift, trade, menu) are covered in game.
 * {@code null} stands in for a stack where the stack is never consulted (no bootstrap needed).
 */
class PlayerMobItemReleaseHooksTest {

    @AfterEach
    void reset() {
        PlayerMobItemReleaseHooks.install(null);
    }

    @Test
    void defaultAllowsEveryExit() {
        for (PlayerMobItemReleaseHooks.Exit exit : PlayerMobItemReleaseHooks.Exit.values()) {
            assertTrue(PlayerMobItemReleaseHooks.mayLeave(null, null, exit));
        }
    }

    @Test
    void nullStackNeverReachesTheGate() {
        PlayerMobItemReleaseHooks.install((mob, stack, exit) -> PlayerMobItemReleaseHooks.Decision.KEEP);
        assertEquals(PlayerMobItemReleaseHooks.Decision.ALLOW,
            PlayerMobItemReleaseHooks.decide(null, null, PlayerMobItemReleaseHooks.Exit.DEATH));
    }

    @Test
    void nullExitIsAllowed() {
        PlayerMobItemReleaseHooks.install((mob, stack, exit) -> PlayerMobItemReleaseHooks.Decision.KEEP);
        assertTrue(PlayerMobItemReleaseHooks.mayLeave(null, null, null));
    }

    @Test
    void installingNullRestoresDefault() {
        PlayerMobItemReleaseHooks.install((mob, stack, exit) -> PlayerMobItemReleaseHooks.Decision.KEEP);
        PlayerMobItemReleaseHooks.install(null);
        assertTrue(PlayerMobItemReleaseHooks.mayLeave(null, null, PlayerMobItemReleaseHooks.Exit.GIFT));
    }
}
