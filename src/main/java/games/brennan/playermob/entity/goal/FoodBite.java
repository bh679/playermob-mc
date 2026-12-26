package games.brennan.playermob.entity.goal;

import games.brennan.playermob.compat.ItemDataCompat;
import games.brennan.playermob.compat.PlayerMobTotemHooks;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;

/**
 * How a PlayerMob eats one item: food raised in the offhand, the sound, the crumbs, then the food's own
 * heal and effects. Shared by {@link EatFoodGoal} and {@link GoldenAppleGoal}; the hand swap is
 * {@link games.brennan.playermob.entity.HeldConsumable}.
 */
final class FoodBite {

    /** Total ticks from "bite starts" to "heal applied". Matches vanilla 1.6s eat duration. */
    static final int EAT_TICKS = 32;
    /** The hand food is eaten from, so the weapon stays up. */
    static final EquipmentSlot HAND = EquipmentSlot.OFFHAND;

    /** Spawn an item-puff every N ticks while eating. 8 ticks = 4 bursts across the cycle. */
    private static final int PARTICLE_INTERVAL_TICKS = 8;
    private static final float SOUND_VOLUME = 0.5F;
    private static final float SOUND_PITCH_SPREAD = 0.4F;

    private FoodBite() {
    }

    /** Opening "om": vanilla plays the same sound on first bite for players. */
    static void playSound(PlayerMobEntity mob, ItemStack food) {
        //? if >=1.21.11 {
        /*// 26.x removed LivingEntity.getEatingSound; the eating sound rides the CONSUMABLE
        // component now (falling back to the generic eat sound for non-component food).
        // SoundEvents.GENERIC_EAT is a Holder<SoundEvent> in 26.x, so unwrap with value().
        net.minecraft.sounds.SoundEvent eatSound = ItemDataCompat
            .eatingSound(food, net.minecraft.sounds.SoundEvents.GENERIC_EAT.value());
        *///?} else {
        net.minecraft.sounds.SoundEvent eatSound = mob.getEatingSound(food);
        //?}
        mob.playSound(eatSound, SOUND_VOLUME,
            1.0F + (mob.getRandom().nextFloat() - mob.getRandom().nextFloat()) * SOUND_PITCH_SPREAD);
    }

    /** Crumbs, on the ticks that have them. {@code tick} counts from 1. */
    static void tickParticles(PlayerMobEntity mob, ItemStack food, int tick) {
        if (tick % PARTICLE_INTERVAL_TICKS == 0) mob.spawnEatingParticles(food);
    }

    /** The food's heal and its own effects. */
    static void apply(PlayerMobEntity mob, ItemStack food) {
        FoodProperties props = ItemDataCompat.foodProperties(food);
        if (props == null) return;
        mob.heal((float) ItemDataCompat.nutrition(props));
        ItemDataCompat.applyFoodEffects(food, props, mob, mob.getRandom());
    }

    /** Call once the hand is restored, so a totem set aside to eat is back when its rule is checked. */
    static void ate(PlayerMobEntity mob, ItemStack eaten) {
        PlayerMobTotemHooks.onAte(mob, eaten);
    }
}
