package games.brennan.playermob.entity;

import net.minecraft.world.entity.Entity;
//? if >=1.21.1 {
import net.minecraft.world.entity.vehicle.VehicleEntity;
//?} else {
/*import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.vehicle.Boat;
*///?}

/**
 * Whether a PlayerMob may take a seat in a vehicle.
 *
 * <p>Vanilla boats and minecarts seat any mob that touches them and skip players. A PlayerMob is
 * treated like a player: it is never scooped up. It sits in a boat or minecart only when its own
 * behaviour asks to ({@link PlayerMobEntity#boardByChoice}), or when something seats it by force
 * (a saved passenger loading, a command, another mod's {@code startRiding(vehicle, true)}), which
 * never reaches this rule. Mounts such as horses are not covered.</p>
 */
public final class VehicleBoarding {

    private VehicleBoarding() {}

    /** The rule itself: only a scooping vehicle is refused, and only when the mob did not ask. */
    public static boolean mayRide(boolean scoopingVehicle, boolean byChoice) {
        return !scoopingVehicle || byChoice;
    }

    /** True for the vehicles that pick mobs up on contact: every boat, raft and minecart. */
    public static boolean isScoopingVehicle(Entity vehicle) {
        //? if >=1.21.1 {
        return vehicle instanceof VehicleEntity;
        //?} else {
        /*return vehicle instanceof Boat || vehicle instanceof AbstractMinecart;
        *///?}
    }
}
