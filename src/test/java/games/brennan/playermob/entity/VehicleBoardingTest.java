package games.brennan.playermob.entity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The rule of {@link VehicleBoarding}: a boat or minecart never picks a PlayerMob up, and the mob
 * still gets in when it asks to. Telling a real boat from a horse needs a level and is covered by
 * the in-game Gate 2 test.
 *
 * <p>No {@code Bootstrap} needed: nothing here touches a registry.</p>
 */
class VehicleBoardingTest {

    @Test
    void aBoatOrMinecartNeverScoopsTheMobUp() {
        assertFalse(VehicleBoarding.mayRide(true, false));
    }

    @Test
    void theMobGetsInWhenItChoosesTo() {
        assertTrue(VehicleBoarding.mayRide(true, true));
    }

    @Test
    void mountsAreLeftAlone() {
        assertTrue(VehicleBoarding.mayRide(false, false));
        assertTrue(VehicleBoarding.mayRide(false, true));
    }
}
