package games.brennan.playermob.compat;

import games.brennan.playermob.entity.PotionPolicy.Effect;
import games.brennan.playermob.entity.PotionPolicy.Nature;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Version-bridging access to potions: their contents moved from NBT (MC 1.20.1) to the
 * {@code POTION_CONTENTS} component (1.21.1), and the thrown potion entity split into a splash and a
 * lingering one (1.21.11). As in {@link ItemDataCompat}, the guards live inside each method.
 */
public final class PotionCompat {

    private PotionCompat() {}

    public static boolean isDrinkable(ItemStack stack) {
        return stack.is(Items.POTION);
    }

    public static boolean isThrowable(ItemStack stack) {
        return stack.is(Items.SPLASH_POTION) || isLingering(stack);
    }

    public static boolean isLingering(ItemStack stack) {
        return stack.is(Items.LINGERING_POTION);
    }

    /** The potion's effects as they would land on {@code target}; empty for water or any other item. */
    public static List<Effect> effectsOn(ItemStack stack, LivingEntity target) {
        if (!isDrinkable(stack) && !isThrowable(stack)) return List.of();
        List<Effect> effects = new ArrayList<>();
        for (MobEffectInstance instance : instances(stack)) {
            effects.add(new Effect(effect(instance).getDescriptionId(), nature(effect(instance)),
                lands(instance, target)));
        }
        return List.copyOf(effects);
    }

    private static Iterable<MobEffectInstance> instances(ItemStack stack) {
        //? if >=1.21.1 {
        return stack.getOrDefault(net.minecraft.core.component.DataComponents.POTION_CONTENTS,
            net.minecraft.world.item.alchemy.PotionContents.EMPTY).getAllEffects();
        //?} else {
        /*return net.minecraft.world.item.alchemy.PotionUtils.getMobEffects(stack);*/
        //?}
    }

    private static MobEffect effect(MobEffectInstance instance) {
        //? if >=1.21.1 {
        return instance.getEffect().value();
        //?} else {
        /*return instance.getEffect();*/
        //?}
    }

    private static Nature nature(MobEffect effect) {
        return switch (effect.getCategory()) {
            case BENEFICIAL -> Nature.HELPFUL;
            case HARMFUL -> Nature.HARMFUL;
            case NEUTRAL -> Nature.NEUTRAL;
        };
    }

    private static boolean isInstant(MobEffect effect) {
        //? if >=26 {
        /*return effect.isInstantaneous();
        *///?} else {
        return effect.isInstantenous();
        //?}
    }

    private static boolean lands(MobEffectInstance instance, LivingEntity target) {
        if (!target.isAffectedByPotions()) return false;
        if (isInstant(effect(instance))) return true;
        if (!target.canBeAffected(instance)) return false;
        MobEffectInstance active = target.getEffect(instance.getEffect());
        return active == null || active.getAmplifier() < instance.getAmplifier();
    }

    /** {@code drinker} feels the effects of the potion, as a player who drank it would. */
    public static void applyDrunk(ItemStack stack, LivingEntity drinker) {
        //? if >=1.21.11 {
        /*net.minecraft.world.item.alchemy.PotionContents contents = stack.getOrDefault(
            net.minecraft.core.component.DataComponents.POTION_CONTENTS,
            net.minecraft.world.item.alchemy.PotionContents.EMPTY);
        contents.applyToLivingEntity(drinker, stack.getOrDefault(
            net.minecraft.core.component.DataComponents.POTION_DURATION_SCALE, 1.0F));
        *///?} else {
        for (MobEffectInstance instance : instances(stack)) {
            if (isInstant(effect(instance))) {
                effect(instance).applyInstantenousEffect(drinker, drinker, drinker, instance.getAmplifier(), 1.0);
            } else {
                drinker.addEffect(new MobEffectInstance(instance));
            }
        }
        //?}
    }

    public static SoundEvent drinkSound() {
        //? if >=1.21.11 {
        /*return SoundEvents.GENERIC_DRINK.value();
        *///?} else {
        return SoundEvents.GENERIC_DRINK;
        //?}
    }

    public static SoundEvent throwSound(ItemStack stack) {
        return isLingering(stack) ? SoundEvents.LINGERING_POTION_THROW : SoundEvents.SPLASH_POTION_THROW;
    }

    /** {@code thrower} throws the splash or lingering potion in this direction, as the vanilla entity. */
    public static void throwPotion(ServerLevel level, LivingEntity thrower, ItemStack stack, Vec3 direction,
                                   float speed, float aimError) {
        ItemStack one = stack.copyWithCount(1);
        //? if >=1.21.11 {
        /*net.minecraft.world.entity.projectile.throwableitemprojectile.AbstractThrownPotion potion = isLingering(one)
            ? new net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownLingeringPotion(level, thrower, one)
            : new net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownSplashPotion(level, thrower, one);
        *///?} else {
        net.minecraft.world.entity.projectile.ThrownPotion potion =
            new net.minecraft.world.entity.projectile.ThrownPotion(level, thrower);
        potion.setItem(one);
        //?}
        potion.shoot(direction.x, direction.y, direction.z, speed, aimError);
        level.addFreshEntity(potion);
    }
}
