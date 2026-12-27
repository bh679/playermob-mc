package games.brennan.playermob.entity.goal;

import games.brennan.playermob.PlayerMobConfig;
import games.brennan.playermob.compat.PotionCompat;
import games.brennan.playermob.entity.CombatConsumablePolicy.Moment;
import games.brennan.playermob.entity.CombatConsumablePolicy.Tier;
import games.brennan.playermob.entity.DispositionResolver;
import games.brennan.playermob.entity.PlayerMobEntity;
import games.brennan.playermob.entity.PotionPolicy;
import games.brennan.playermob.entity.PotionPolicy.Effect;
import games.brennan.playermob.entity.PotionPolicy.Kind;
import games.brennan.playermob.entity.Reaction;
import games.brennan.playermob.entity.TargetCategory;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Throw a splash or lingering potion that hurts the foe: harmful ones, or healing at the undead. The flow is
 * {@link CombatConsumableGoal}, what hurts whom is {@link PotionPolicy}. Never where it would catch a player
 * or mob it likes; a tactical mob also spares itself and anyone else it has no quarrel with.
 */
public final class HarmfulPotionGoal extends PotionGoal {

    /** The splash's 4 blocks, and a little for a wide throw. */
    private static final double SPARE_RADIUS = 5.0;

    // A witch's throw: aimed at the legs, and a little higher for each block of distance.
    private static final float THROW_SPEED = 0.75F;
    private static final double AIM_BELOW_EYES = 1.1;
    private static final double RISE_PER_BLOCK = 0.2;

    public HarmfulPotionGoal(PlayerMobEntity mob) {
        super(mob);
    }

    @Override
    public String objective() {
        return "Throwing potion";
    }

    /** It hurts the foe, so a mob that has already drunk or eaten something still opens with it. */
    @Override
    protected boolean strengthensSelf() {
        return false;
    }

    /** The foe is often out of range, or a friend in the way, when it is first seen. */
    @Override
    protected boolean waitsForOpening() {
        return true;
    }

    @Override
    protected int chooseSlot(Moment moment, Tier tier, LivingEntity foe, double foeStrength) {
        if (!PotionPolicy.throwsPotions(tier) || foe == null || !foe.isAlive()) return -1;
        int slot = findSlot(tier, foe);
        if (slot < 0 || mob.distanceTo(foe) > PotionPolicy.THROW_RANGE || !mob.hasLineOfSight(foe)) return -1;
        return hurtsTheLiving(slot) && wouldCatchFriend(tier, foe) ? -1 : slot;
    }

    private int findSlot(Tier tier, LivingEntity foe) {
        for (int i = 0; i < mob.getInventory().getContainerSize(); i++) {
            ItemStack stack = mob.getInventory().getItem(i);
            if (!PotionCompat.isThrowable(stack)) continue;
            if (!PotionPolicy.hurtsFoe(PotionCompat.effectsOn(stack, foe), foe.isInvertedHealAndHarm())) continue;
            // A cloud lingers where the foe stood, and a careful mob won't throw one it then has to fight in.
            if (PotionCompat.isLingering(stack) && PotionPolicy.throwsWithCare(tier)
                    && hurtsTheLiving(i) && !holdsRangedWeapon()) continue;
            return i;
        }
        return -1;
    }

    /** Whether the potion would hurt the mob and its friends too, unlike healing thrown at the undead. */
    private boolean hurtsTheLiving(int slot) {
        List<Effect> effects = PotionCompat.effectsOn(mob.getInventory().getItem(slot), mob);
        return PotionPolicy.classify(effects) == Kind.HARMFUL;
    }

    private boolean holdsRangedWeapon() {
        ItemStack weapon = mob.getMainHandItem();
        return weapon.getItem() instanceof ProjectileWeaponItem
            || PlayerMobConfig.moddedRanged().isRangedWeapon(weapon);
    }

    private boolean wouldCatchFriend(Tier tier, LivingEntity foe) {
        if (isLiked(foe)) return true;
        return !mob.level().getEntitiesOfClass(LivingEntity.class, foe.getBoundingBox().inflate(SPARE_RADIUS),
            e -> e != mob && e != foe && e.isAlive()
                && (isLiked(e) || PotionPolicy.throwsWithCare(tier) && isBystander(e))).isEmpty();
    }

    private boolean isLiked(LivingEntity other) {
        return mob.feelingToward(other) >= DispositionResolver.FEELING_LOVE;
    }

    /** Someone the mob isn't fighting. Hostile mobs are always fair game. */
    private boolean isBystander(LivingEntity other) {
        TargetCategory category = TargetCategory.classify(other);
        return category != null && category != TargetCategory.HOSTILE_MOBS
            && !(other instanceof Mob m && m.getTarget() == mob)
            && mob.reactionToward(other) != Reaction.FIGHT;
    }

    @Override
    protected boolean clearToUse(int slot, Tier tier, LivingEntity foe) {
        return !(PotionPolicy.throwsWithCare(tier) && hurtsTheLiving(slot)
            && PotionPolicy.wouldCatchSelf(mob.distanceTo(foe)));
    }

    @Override
    protected int useTicks(ItemStack item) {
        return THROW_TICKS;
    }

    @Override
    protected void applyEffect(ItemStack item, LivingEntity foe) {
        int reaction = mob.reactionSpeed(reactionChannel());
        Vec3 motion = foe.getDeltaMovement();
        // Aim where the foe is headed. Only a steady hand has little enough error for that to matter.
        double flightTicks = mob.distanceTo(foe) / THROW_SPEED;
        double x = foe.getX() + motion.x * flightTicks - mob.getX();
        double z = foe.getZ() + motion.z * flightTicks - mob.getZ();
        double y = foe.getEyeY() - AIM_BELOW_EYES - mob.getEyeY();
        double rise = Math.sqrt(x * x + z * z) * RISE_PER_BLOCK;
        throwPotion(item, new Vec3(x, y + rise, z), THROW_SPEED, PotionPolicy.aimError(reaction));
    }
}
