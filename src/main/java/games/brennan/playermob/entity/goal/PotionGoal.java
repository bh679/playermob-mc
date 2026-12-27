package games.brennan.playermob.entity.goal;

import games.brennan.playermob.PlayerMobConfig;
import games.brennan.playermob.compat.PotionCompat;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** What {@link HelpfulPotionGoal} and {@link HarmfulPotionGoal} share: the config switch and the throw. */
abstract class PotionGoal extends CombatConsumableGoal {

    /** How long a potion is held up before it is thrown. */
    static final int THROW_TICKS = 5;

    private static final float SOUND_VOLUME = 0.5F;
    private static final float THROW_PITCH = 0.4F;

    PotionGoal(PlayerMobEntity mob) {
        super(mob);
    }

    @Override
    protected boolean enabled() {
        return PlayerMobConfig.potionCombat();
    }

    final void throwPotion(ItemStack potion, Vec3 direction, float speed, float aimError) {
        if (!(mob.level() instanceof ServerLevel level)) return;
        PotionCompat.throwPotion(level, mob, potion, direction, speed, aimError);
        mob.playSound(PotionCompat.throwSound(potion), SOUND_VOLUME, THROW_PITCH / (mob.getRandom().nextFloat() * THROW_PITCH + 0.8F));
        mob.swing(net.minecraft.world.InteractionHand.OFF_HAND);
    }
}
