package games.brennan.playermob.entity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CreakingFearPolicyTest {

    private static final float EPS = 1.0e-5F;

    @Test
    void anAwakeCreakingNearbyIsFeared() {
        assertTrue(CreakingFearPolicy.fears(true, Integer.MAX_VALUE, 8.0));
        assertTrue(CreakingFearPolicy.fears(true, Integer.MAX_VALUE, CreakingFearPolicy.FEAR_RANGE));
    }

    @Test
    void aSleepingCreakingIsNot() {
        assertFalse(CreakingFearPolicy.fears(false, Integer.MAX_VALUE, 3.0));
    }

    @Test
    void aFarOneIsNot() {
        assertFalse(CreakingFearPolicy.fears(true, 0, CreakingFearPolicy.FEAR_RANGE + 0.1));
    }

    @Test
    void aHitIsRememberedForTenSeconds() {
        assertTrue(CreakingFearPolicy.fears(false, 0, 3.0));
        assertTrue(CreakingFearPolicy.fears(false, CreakingFearPolicy.HIT_MEMORY_TICKS, 3.0));
        assertFalse(CreakingFearPolicy.fears(false, CreakingFearPolicy.HIT_MEMORY_TICKS + 1, 3.0));
    }

    /** The world-space step the inputs produce, as Minecraft's travel turns them (x, z). */
    private static double[] step(float forward, float strafe, float faceYaw) {
        double sin = Math.sin(Math.toRadians(faceYaw));
        double cos = Math.cos(Math.toRadians(faceYaw));
        return new double[] {strafe * cos - forward * sin, forward * cos + strafe * sin};
    }

    @Test
    void walkingAwayFromWhatItFacesIsStraightBackwards() {
        // Facing south (yaw 0, +z), travelling north (-z).
        float move = CreakingFearPolicy.yawOf(0.0, -1.0);
        assertEquals(-1.0F, CreakingFearPolicy.forward(move, 0.0F), EPS);
        assertEquals(0.0F, CreakingFearPolicy.strafe(move, 0.0F), EPS);
    }

    @Test
    void walkingPastItIsSideways() {
        // Facing south, travelling east (+x): square to the side, no forward at all.
        float move = CreakingFearPolicy.yawOf(1.0, 0.0);
        assertEquals(0.0F, CreakingFearPolicy.forward(move, 0.0F), EPS);
        assertEquals(1.0F, Math.abs(CreakingFearPolicy.strafe(move, 0.0F)), EPS);
    }

    @Test
    void theInputsAlwaysCarryItTheWayItMeantToGo() {
        for (float face = -180.0F; face <= 180.0F; face += 37.0F) {
            for (double a = 0.0; a < Math.PI * 2; a += 0.7) {
                double dx = Math.cos(a);
                double dz = Math.sin(a);
                float move = CreakingFearPolicy.yawOf(dx, dz);
                double[] got = step(CreakingFearPolicy.forward(move, face), CreakingFearPolicy.strafe(move, face), face);
                assertEquals(dx, got[0], 1.0e-4, "x at face " + face + " angle " + a);
                assertEquals(dz, got[1], 1.0e-4, "z at face " + face + " angle " + a);
            }
        }
    }
}
