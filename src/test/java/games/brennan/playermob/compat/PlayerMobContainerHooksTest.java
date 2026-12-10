package games.brennan.playermob.compat;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Dispatch tests for the {@link PlayerMobContainerHooks} seam: the default allows every container, an
 * installed veto forbids exactly what it names, and a consumer fault allows rather than breaking the scan.
 * The live call site ({@code RaidContainersGoal}) is covered in game. {@code null} stands in for the mob.
 */
class PlayerMobContainerHooksTest {

    @AfterEach
    void reset() {
        PlayerMobContainerHooks.installVeto(null);
    }

    @Test
    void defaultAllowsEveryContainer() {
        assertTrue(PlayerMobContainerHooks.mayRaid(null, new BlockPos(1, 2, 3)));
    }

    @Test
    void vetoForbidsOnlyWhatItNames() {
        BlockPos kept = new BlockPos(5, 64, 5);
        PlayerMobContainerHooks.installVeto((mob, pos) -> pos.equals(kept));
        assertFalse(PlayerMobContainerHooks.mayRaid(null, kept));
        assertTrue(PlayerMobContainerHooks.mayRaid(null, kept.above()));
    }

    @Test
    void throwingVetoAllows() {
        PlayerMobContainerHooks.installVeto((mob, pos) -> { throw new IllegalStateException("boom"); });
        assertTrue(PlayerMobContainerHooks.mayRaid(null, BlockPos.ZERO));
    }

    @Test
    void breakingWithoutALevelIsAllowed() {
        PlayerMobContainerHooks.installVeto((mob, pos) -> true);
        assertTrue(PlayerMobContainerHooks.mayBreak(null, null, BlockPos.ZERO));
    }

    @Test
    void installingNullRestoresDefault() {
        PlayerMobContainerHooks.installVeto((mob, pos) -> true);
        PlayerMobContainerHooks.installVeto(null);
        assertTrue(PlayerMobContainerHooks.mayRaid(null, BlockPos.ZERO));
    }
}
