package games.brennan.playermob.entity;

import games.brennan.playermob.entity.HurtfulGround.Ground;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The rules of {@link HurtfulGround}: what hurts whom, what a route pays, when a mob counts as
 * stopped, and which safe floor it steps to. Reading real blocks needs a level and is covered by
 * the in-game Gate 2 test.
 *
 * <p>No {@code Bootstrap} needed: nothing here touches a registry.</p>
 */
class HurtfulGroundTest {

    @Test
    void fireHurtsUnlessTheMobIsFireProof() {
        assertTrue(HurtfulGround.hurts(Ground.FIRE, false));
        assertFalse(HurtfulGround.hurts(Ground.FIRE, true));
    }

    @Test
    void thornsAndTheLikeHurtEvenAFireProofMob() {
        assertTrue(HurtfulGround.hurts(Ground.OTHER, false));
        assertTrue(HurtfulGround.hurts(Ground.OTHER, true));
    }

    @Test
    void safeFloorAndNoFloorNeverHurt() {
        for (boolean fireProof : new boolean[] {false, true}) {
            assertFalse(HurtfulGround.hurts(Ground.SAFE, fireProof));
            assertFalse(HurtfulGround.hurts(Ground.NO_FOOTING, fireProof));
        }
    }

    @Test
    void aHurtfulStepCostsMoreThanVanillaAndSafeFloorNothing() {
        assertEquals(HurtfulGround.COST, HurtfulGround.cost(Ground.FIRE, false));
        assertEquals(HurtfulGround.COST, HurtfulGround.cost(Ground.OTHER, false));
        assertEquals(0.0F, HurtfulGround.cost(Ground.SAFE, false));
        assertTrue(HurtfulGround.COST > 16.0F, "vanilla already charges 16 for fire");
    }

    @Test
    void aCrossingIsNeverRuledOut() {
        // A negative cost is a wall to the route search: the mob could then never cross.
        for (Ground ground : Ground.values()) {
            assertTrue(HurtfulGround.cost(ground, false) >= 0.0F, ground.name());
        }
    }

    @Test
    void fireCostsAFireProofMobNothing() {
        assertEquals(0.0F, HurtfulGround.cost(Ground.FIRE, true));
        assertEquals(HurtfulGround.COST, HurtfulGround.cost(Ground.OTHER, true));
    }

    @Test
    void standingStillOnHurtfulGroundAddsUp() {
        int ticks = 0;
        for (int i = 0; i < HurtfulGround.STILL_TICKS; i++) {
            ticks = HurtfulGround.stillTicks(ticks, true, 0.0, 0.0);
        }
        assertEquals(HurtfulGround.STILL_TICKS, ticks);
    }

    @Test
    void movingAcrossHurtfulGroundIsNotStandingOnIt() {
        assertEquals(0, HurtfulGround.stillTicks(2, true, 0.2, 0.0));
        assertEquals(0, HurtfulGround.stillTicks(2, true, 0.0, -0.2));
    }

    @Test
    void aTwitchStillCountsAsStandingStill() {
        assertEquals(3, HurtfulGround.stillTicks(2, true, 0.01, 0.01));
    }

    @Test
    void standingStillOnSafeGroundCountsForNothing() {
        assertEquals(0, HurtfulGround.stillTicks(2, false, 0.0, 0.0));
    }

    @Test
    void stepsToTheNearestSafeCell() {
        Vec3 feet = new Vec3(0.9, 64.0, 0.5); // near the east edge of cell (0, 64, 0)
        Set<BlockPos> safe = Set.of(new BlockPos(1, 64, 0), new BlockPos(-1, 64, 0), new BlockPos(0, 64, 2));
        assertEquals(new BlockPos(1, 64, 0), HurtfulGround.nearestSafe(feet, safe::contains));
    }

    @Test
    void prefersItsOwnLevelToAStepUpOrDown() {
        Vec3 feet = new Vec3(0.5, 64.0, 0.5);
        Set<BlockPos> safe = Set.of(new BlockPos(1, 65, 0), new BlockPos(-1, 64, 0), new BlockPos(0, 63, 1));
        assertEquals(new BlockPos(-1, 64, 0), HurtfulGround.nearestSafe(feet, safe::contains));
    }

    @Test
    void takesAStepUpWhenThatIsAllThereIs() {
        Vec3 feet = new Vec3(0.5, 64.0, 0.5);
        Set<BlockPos> safe = Set.of(new BlockPos(0, 65, 1));
        assertEquals(new BlockPos(0, 65, 1), HurtfulGround.nearestSafe(feet, safe::contains));
    }

    @Test
    void neverPicksTheCellItStandsInUnlessThatIsSafe() {
        Vec3 feet = new Vec3(0.5, 64.0, 0.5);
        Set<BlockPos> safe = Set.of(new BlockPos(2, 64, 0));
        assertEquals(new BlockPos(2, 64, 0), HurtfulGround.nearestSafe(feet, safe::contains));
    }

    @Test
    void findsNothingWhenSafeFloorIsOutOfReach() {
        Vec3 feet = new Vec3(0.5, 64.0, 0.5);
        Set<BlockPos> safe = Set.of(new BlockPos(HurtfulGround.REACH + 1, 64, 0), new BlockPos(0, 66, 0));
        assertNull(HurtfulGround.nearestSafe(feet, safe::contains));
    }
}
