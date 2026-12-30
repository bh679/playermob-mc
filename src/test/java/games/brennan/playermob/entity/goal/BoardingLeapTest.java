package games.brennan.playermob.entity.goal;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Heights and jump maths for boarding a moving train. Dungeon Train: box floor 78, deck surface 79. */
class BoardingLeapTest {

    private static final double TRAIN_SPEED = 0.1;
    private static final double AIR_DRAG = 0.98;

    private static AABB carriage(double minY) {
        return new AABB(0.0, minY, 0.0, 37.0, 85.0, 7.0);
    }

    @Test
    void railHeightIsNotHighEnoughHoweverTheBoxWobbles() {
        for (double minY : new double[] {77.986, 77.99, 78.0, 78.01}) {
            assertFalse(BoardingLeap.isLevelWithDeck(78, carriage(minY)), "a block below the deck, minY=" + minY);
            assertTrue(BoardingLeap.isLevelWithDeck(79, carriage(minY)), "on the deck's level, minY=" + minY);
        }
    }

    @Test
    void aMobBelowItsTowersHeightOnlyWaitsAWhile() {
        assertFalse(BoardingLeap.isLowWaitOver(79, 80, BoardingLeap.LOW_WAIT_TICKS), "an opening may still come");
        assertTrue(BoardingLeap.isLowWaitOver(79, 80, BoardingLeap.LOW_WAIT_TICKS + 1));
        assertFalse(BoardingLeap.isLowWaitOver(80, 80, 10_000), "as high as it goes: keep waiting");
    }

    @Test
    void ofTwoMobsInOneColumnOnlyTheLaterOneLeaves() {
        assertFalse(BoardingLeap.shouldLeaveColumn(0, true));
        assertTrue(BoardingLeap.shouldLeaveColumn(BoardingLeap.FAILED_HOPS, true));
        assertFalse(BoardingLeap.shouldLeaveColumn(BoardingLeap.FAILED_HOPS, false), "it was there first");
        assertTrue(BoardingLeap.shouldLeaveColumn(BoardingLeap.FAILED_HOPS_FIRST, false), "the other never left");
    }

    @Test
    void onlyFlatSoftThingsAreBrokenUnderfoot() {
        assertTrue(BoardingLeap.isLitter(0.0625, 0.1F), "carpet");
        assertTrue(BoardingLeap.isLitter(0.0, 0.0F), "mushroom");
        assertFalse(BoardingLeap.isLitter(0.5, 0.5F), "a slab is footing");
        assertFalse(BoardingLeap.isLitter(0.0, 4.0F), "cobweb");
        assertFalse(BoardingLeap.isLitter(0.0, -1.0F), "unbreakable");
    }

    @Test
    void aBuilderIsClearOfTheColumnBehindIt() {
        double halfWidth = 0.3;
        assertTrue(BoardingLeap.PILLAR_INSET - halfWidth > 0.01, "clear of what overhangs the next column");
        assertTrue(1.0 - BoardingLeap.PILLAR_INSET - halfWidth > 0.25, "and still well back from the train");
    }

    @Test
    void flatGroundIsNotStairs() {
        assertFalse(BoardingLeap.leadsUp(78, 78));
        assertFalse(BoardingLeap.leadsUp(78, 77));
        assertFalse(BoardingLeap.leadsUp(77, 78), "a single step");
        assertTrue(BoardingLeap.leadsUp(68, 78));
    }

    @Test
    void theSlabJumpClearsABlockAndAHalf() {
        assertTrue(apex(GapLeap.LAUNCH_UP) < 1.5, "an ordinary jump does not");
        assertTrue(apex(BoardingLeap.JUMP_FROM_SLAB) >= 1.5);
    }

    @Test
    void everySpotInReachIsReachedOnAMovingTrain() {
        for (double climb = -1.0; climb <= 1.0; climb += 1.0) {
            for (double distance = 0.8; distance <= BoardingLeap.MAX_REACH; distance += 0.1) {
                for (int side = -1; side <= 1; side += 2) {
                    assertLands(new Vec3(distance * 0.5 * side, climb, distance * Math.sqrt(0.75)));
                }
            }
        }
    }

    @Test
    void walksInToTheMiddleFromEitherSideInTime() {
        double middle = 3.5;
        for (double start : new double[] {0.3, 1.5, 2.5, 4.5, 5.5, 6.7}) {
            double z = start;
            int ticks = 0;
            while (!BoardingLeap.isSteppedIn(z, middle, ++ticks)) {
                Vec3 v = BoardingLeap.stepInVelocity(z, middle, 0.0, -0.08);
                assertTrue(v.x == 0.0 && v.y == -0.08, "straight across, falling as before");
                z += v.z;
            }
            assertTrue(Math.abs(middle - z) <= BoardingLeap.STEP_IN_REACHED, "from " + start + " got to " + z);
        }
    }

    @Test
    void keepsUpWithTheTrainWhileSteppingDown() {
        assertTrue(BoardingLeap.stepInVelocity(6.5, 3.5, TRAIN_SPEED, -0.2).x == TRAIN_SPEED);
    }

    @Test
    void walkingInGivesUpWhenBlocked() {
        assertFalse(BoardingLeap.isSteppedIn(1.5, 3.5, BoardingLeap.STEP_IN_TIMEOUT_TICKS));
        assertTrue(BoardingLeap.isSteppedIn(1.5, 3.5, BoardingLeap.STEP_IN_TIMEOUT_TICKS + 1));
    }

    @Test
    void clearsARailingFromATower() {
        double railingTop = 0.5;    // a fence on the deck, seen from a tower one block above it
        double halfWidth = 0.3;
        double y = 0.0;
        double z = -BoardingLeap.STAND_DISTANCE;
        double vy = GapLeap.LAUNCH_UP;
        Vec3 spot = new Vec3(0.0, -1.0, 1.5);
        while (z < 1.0 + halfWidth) {               // the railing stands in the outer block, 0 to 1
            Vec3 v = BoardingLeap.flightVelocity(new Vec3(0.0, y, z), spot, 0.0, vy);
            z += v.z;
            y += v.y;
            vy = fall(vy);
            if (z + halfWidth > 0.0 && z - halfWidth < 0.625) {
                assertTrue(y >= railingTop, "caught the railing at z=" + z + " y=" + y);
            }
        }
    }

    /** Flies the leap tick by tick and checks it comes down on the (moving) target. */
    private static void assertLands(Vec3 spot) {
        Vec3 pos = Vec3.ZERO;
        Vec3 target = spot;
        double vy = GapLeap.LAUNCH_UP;
        while (vy > 0.0 || pos.y > spot.y) {
            pos = pos.add(BoardingLeap.flightVelocity(pos, target, TRAIN_SPEED, vy));
            target = target.add(TRAIN_SPEED, 0.0, 0.0);
            vy = fall(vy);
        }
        double miss = Math.hypot(pos.x - target.x, pos.z - target.z);
        assertTrue(miss < 0.3, "missed " + spot + " by " + miss);
    }

    private static double fall(double vy) {
        return (vy - GapLeap.GRAVITY_PER_TICK) * AIR_DRAG;
    }

    private static double apex(double rise) {
        double y = 0.0;
        for (double v = rise; v > 0.0; v = fall(v)) {
            y += v;
        }
        return y;
    }

    @Test
    void touchingTheEdgeOfTheLandingBlockIsNotBeingOverIt() {
        Vec3 aim = new Vec3(100.5, 79.0, 3.5);
        assertTrue(BoardingLeap.isOver(new Vec3(100.8, 79.0, 3.5), aim));
        assertFalse(BoardingLeap.isOver(new Vec3(101.34, 79.02, 3.5), aim), "only its hitbox is on the block");
    }
}
