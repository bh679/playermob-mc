package games.brennan.playermob.entity.goal;

import games.brennan.playermob.PlayerMobConfig;
import games.brennan.playermob.compat.PotionCompat;
import games.brennan.playermob.entity.CombatConsumablePolicy;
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
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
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

    /** A thrown potion leaves this far below the thrower's eyes. */
    private static final double HAND_BELOW_EYES = 0.1;

    /** This near (blocks) the foe's feet a potion has as good as landed. */
    private static final double LANDED_HEIGHT = 0.5;

    /** Room (blocks) a potion needs either side to pass a creature, with as much again for a wobbly throw. */
    private static final double POTION_RADIUS = 0.6;

    /** How long the mob stays out of the splash it has just thrown. */
    private int standClearTicks;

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
        if (!hurtsTheLiving(slot)) return slot;
        if (wouldCatchFriend(tier, foe)) return -1;
        return PotionPolicy.throwsWithCare(tier) && !hasClearThrow(foe) ? -1 : slot;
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
        return hurtsTheLiving(mob.getInventory().getItem(slot));
    }

    private boolean hurtsTheLiving(ItemStack potion) {
        List<Effect> effects = PotionCompat.effectsOn(potion, mob);
        return PotionPolicy.classify(effects) == Kind.HARMFUL;
    }

    /** Whether nothing on the potion's way to the foe, block or creature, would break it early. */
    private boolean hasClearThrow(LivingEntity foe) {
        Vec3 at = throwFrom();
        Vec3 velocity = PotionPolicy.throwVelocity(foe.position().subtract(at), step(foe), true);
        for (int tick = PotionPolicy.landsWithin(at.distanceTo(foe.position())); tick > 0; tick--) {
            Vec3 next = at.add(velocity);
            if (next.y <= foe.getY() + LANDED_HEIGHT) return true;
            if (blocked(at, next, foe)) return false;
            at = next;
            velocity = PotionPolicy.slowed(velocity);
        }
        return true;
    }

    private boolean blocked(Vec3 from, Vec3 to, LivingEntity foe) {
        AABB way = new AABB(from, to).inflate(POTION_RADIUS);
        return !mob.level().getEntitiesOfClass(LivingEntity.class, way, e -> e != mob && e != foe && e.isPickable()).isEmpty()
            || mob.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mob))
            .getType() != HitResult.Type.MISS;
    }

    private Vec3 throwFrom() {
        return mob.getEyePosition().subtract(0, HAND_BELOW_EYES, 0);
    }

    private static Vec3 step(LivingEntity foe) {
        return new Vec3(foe.getX() - foe.xo, 0, foe.getZ() - foe.zo);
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
    protected int standClearTicks() {
        return standClearTicks;
    }

    @Override
    protected void applyEffect(ItemStack item, LivingEntity foe) {
        Vec3 toFoe = foe.position().subtract(throwFrom());
        int reaction = mob.reactionSpeed(reactionChannel());
        boolean careful = PotionPolicy.throwsWithCare(CombatConsumablePolicy.tierFor(reaction)) && hurtsTheLiving(item);
        Vec3 velocity = PotionPolicy.throwVelocity(toFoe, step(foe), careful);
        float aimError = PotionPolicy.aimError(reaction);
        standClearTicks = careful ? PotionPolicy.landsWithin(toFoe.horizontalDistance()) : 0;
        throwPotion(item, velocity, (float) velocity.length(), aimError);
    }
}
