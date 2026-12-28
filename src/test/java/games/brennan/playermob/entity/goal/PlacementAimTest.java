package games.brennan.playermob.entity.goal;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** When a mob counts as looking at the spot it is about to place a block in. */
class PlacementAimTest {

    private static final Vec3 EYE = new Vec3(0.5, 65.62, 0.5);

    /** Vanilla's yaw/pitch to direction, so the tests speak in head angles. */
    private static Vec3 look(double yaw, double pitch) {
        double y = Math.toRadians(yaw);
        double p = Math.toRadians(pitch);
        return new Vec3(-Math.sin(y) * Math.cos(p), -Math.sin(p), Math.cos(y) * Math.cos(p));
    }

    @Test
    void anglesAreMeasuredInEveryDirection() {
        assertEquals(0.0, PlacementAim.angleBetween(look(0, 90), new Vec3(0, -1.6, 0)), 0.01, "straight down");
        assertEquals(180.0, PlacementAim.angleBetween(look(0, 0), look(180, 0)), 0.01, "behind");
        assertEquals(90.0, PlacementAim.angleBetween(look(0, 0), look(-90, 0)), 0.01, "sideways");
        assertEquals(4.0, PlacementAim.angleBetween(look(178, 0), look(-178, 0)), 0.01, "across the half turn");
    }

    @Test
    void whichWayItFacesDoesNotMatterLookingStraightDown() {
        assertEquals(0.0, PlacementAim.angleBetween(look(170, 90), look(-10, 90)), 0.01);
    }

    @Test
    void aGlanceIsNotEnough() {
        int settled = 0;
        for (int tick = 1; tick < PlacementAim.SETTLE_TICKS; tick++) {
            settled = PlacementAim.settle(settled, true, true);
            assertTrue(settled < PlacementAim.SETTLE_TICKS, "tick " + tick);
        }
        assertEquals(PlacementAim.SETTLE_TICKS, PlacementAim.settle(settled, true, true));
    }

    @Test
    void lookingAwayOrMissingATickStartsAgain() {
        assertEquals(0, PlacementAim.settle(5, false, true));
        assertEquals(1, PlacementAim.settle(5, true, false));
    }

    @Test
    void theHeadCanTiltAllTheWayDown() {
        float pitch = 0.0F;
        for (int tick = 0; tick < 3; tick++) {
            pitch = Math.min(90.0F, PlacementAim.pitchLimit(pitch));   // vanilla levels the head, then tilts this far
        }
        assertEquals(90.0F, pitch);
        assertEquals(40.0F, PlacementAim.pitchLimit(0.0F), "but not in one snap");
    }

    @Test
    void clicksTheSharedFace() {
        BlockPos cell = new BlockPos(3, 64, 5);
        assertEquals(new Vec3(3.5, 64.0, 5.5), PlacementAim.clickPoint(cell, Direction.DOWN));
        assertEquals(new Vec3(4.0, 64.5, 5.5), PlacementAim.clickPoint(cell, Direction.EAST));
        assertEquals(new Vec3(3.5, 64.5, 5.5), PlacementAim.clickPoint(cell, null), "nothing to click: mid-cell");
    }

    @Test
    void onlyFacesTurnedToTheMobCount() {
        BlockPos ahead = new BlockPos(3, 64, 0);
        Vec3 center = Vec3.atCenterOf(ahead);
        assertTrue(PlacementAim.facesEye(EYE, PlacementAim.clickPoint(ahead, Direction.DOWN), center), "floor");
        assertTrue(PlacementAim.facesEye(EYE, PlacementAim.clickPoint(ahead, Direction.EAST), center), "far wall");
        assertFalse(PlacementAim.facesEye(EYE, PlacementAim.clickPoint(ahead, Direction.WEST), center),
            "the back of a block between it and the mob");
    }

    @Test
    void lookingStraightDownKeepsTheHeadStill() {
        for (double wobble = -0.1; wobble <= 0.1; wobble += 0.05) {
            Vec3 point = new Vec3(0.5 + wobble, 64.0, 0.5 - wobble * 0.5);
            Vec3 steady = PlacementAim.steadyWhenVertical(EYE, point, 30.0F);
            double yaw = Math.toDegrees(Math.atan2(steady.z - EYE.z, steady.x - EYE.x)) - 90.0;
            assertEquals(30.0, yaw, 0.1);
            assertTrue(PlacementAim.angleBetween(steady.subtract(EYE), point.subtract(EYE))
                < PlacementAim.TOLERANCE_DEGREES);
        }
    }

    @Test
    void aSpotOffToTheSideIsLeftAlone() {
        Vec3 point = new Vec3(2.0, 64.0, 0.5);
        assertEquals(point, PlacementAim.steadyWhenVertical(EYE, point, 30.0F));
    }
}
