package games.brennan.playermob.entity.goal;

import games.brennan.playermob.compat.PotionCompat;
import games.brennan.playermob.entity.CombatConsumablePolicy;
import games.brennan.playermob.entity.CombatConsumablePolicy.Moment;
import games.brennan.playermob.entity.CombatConsumablePolicy.Tier;
import games.brennan.playermob.entity.HeldConsumable;
import games.brennan.playermob.entity.MeleeSpacing;
import games.brennan.playermob.entity.PlayerMobEntity;
import games.brennan.playermob.entity.PotionPolicy;
import games.brennan.playermob.entity.PotionPolicy.Effect;
import games.brennan.playermob.entity.PotionPolicy.Kind;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Drink a potion that helps, or splash it at its own feet when it has none to drink: a buff as a fight
 * opens, healing when losing it, Fire Resistance and Water Breathing when burning or drowning. The flow is
 * {@link CombatConsumableGoal}, what a potion is good for is {@link PotionPolicy}.
 */
public final class HelpfulPotionGoal extends PotionGoal {

    /** Vanilla's 1.6 s drink. */
    private static final int DRINK_TICKS = 32;
    private static final int GULP_INTERVAL_TICKS = 4;
    private static final float GULP_VOLUME = 0.5F;
    private static final float GULP_PITCH_SPREAD = 0.1F;

    /** A fire about to burn out isn't worth a potion: it must outlast the drink. */
    private static final int LASTING_FIRE_TICKS = 40;

    private static final Vec3 DOWN = new Vec3(0, -1, 0);
    private static final float DROP_SPEED = 0.5F;

    public HelpfulPotionGoal(PlayerMobEntity mob) {
        super(mob);
    }

    @Override
    public String objective() {
        return "Using helpful potion";
    }

    /** A buff is for the steady and up: an outmatched-only mob just heals. */
    @Override
    protected boolean opensWith(Tier tier, double foeStrength) {
        return tier != Tier.OUTMATCHED && super.opensWith(tier, foeStrength);
    }

    @Override
    protected boolean neededMidFight(Tier tier, LivingEntity foe) {
        return PotionPolicy.healsMidFight(tier, mob.getHealth(), mob.getMaxHealth(), foe.getHealth(), mob.foeStrength(foe));
    }

    @Override
    protected boolean situationArises(Tier tier, LivingEntity foe) {
        return burning(tier, foe) || drowning();
    }

    private boolean burning(Tier tier, LivingEntity foe) {
        if (mob.getRemainingFireTicks() > LASTING_FIRE_TICKS) return true;
        return foe != null && (foe instanceof Blaze || foe.isOnFire())
            && CombatConsumablePolicy.sizesUpNow(tier, CombatConsumablePolicy.inMeleeRange(MeleeSpacing.reach(mob, foe)));
    }

    private boolean drowning() {
        return mob.isUnderWater() && PotionPolicy.lowOnAir(mob.getAirSupply(), mob.getMaxAirSupply());
    }

    @Override
    protected int chooseSlot(Moment moment, Tier tier, LivingEntity foe, double foeStrength) {
        return switch (moment) {
            case OPENING -> findSlot(Kind.BUFF, tier);
            case LOSING -> findSlot(Kind.HEALING, tier);
            case SITUATION -> {
                int slot = burning(tier, foe) ? findSlot(Kind.FIRE_RESISTANCE, tier) : -1;
                yield slot < 0 && drowning() ? findSlot(Kind.WATER_BREATHING, tier) : slot;
            }
        };
    }

    /** The best such potion: one to drink before one to throw, then one that heals at once. */
    private int findSlot(Kind kind, Tier tier) {
        int best = -1;
        int bestScore = -1;
        for (int i = 0; i < mob.getInventory().getContainerSize(); i++) {
            ItemStack stack = mob.getInventory().getItem(i);
            boolean drink = PotionCompat.isDrinkable(stack);
            if (!drink && !(PotionCompat.isThrowable(stack) && PotionPolicy.throwsPotions(tier))) continue;
            List<Effect> effects = PotionCompat.effectsOn(stack, mob);
            if (PotionPolicy.classify(effects) != kind || !PotionPolicy.worthUsing(effects)) continue;
            int score = (drink ? 2 : 0) + (PotionPolicy.healsAtOnce(effects) ? 1 : 0);
            if (score > bestScore) {
                best = i;
                bestScore = score;
            }
        }
        return best;
    }

    @Override
    protected int useTicks(ItemStack item) {
        return PotionCompat.isDrinkable(item) ? DRINK_TICKS : THROW_TICKS;
    }

    @Override
    protected void onUseTick(ItemStack item, int tick) {
        if (!PotionCompat.isDrinkable(item) || tick % GULP_INTERVAL_TICKS != 0) return;
        mob.playSound(PotionCompat.drinkSound(), GULP_VOLUME, 1.0F - mob.getRandom().nextFloat() * GULP_PITCH_SPREAD);
    }

    @Override
    protected void applyEffect(ItemStack item, LivingEntity foe) {
        if (PotionCompat.isDrinkable(item)) {
            PotionCompat.applyDrunk(item, mob);
        } else {
            throwPotion(item, DOWN, DROP_SPEED, 0);
        }
    }

    @Override
    protected void onUsed(ItemStack used) {
        if (PotionCompat.isDrinkable(used)) HeldConsumable.stow(mob, new ItemStack(Items.GLASS_BOTTLE));
    }
}
