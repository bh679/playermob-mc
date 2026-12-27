package games.brennan.playermob.entity.goal;

import games.brennan.playermob.PlayerMobConfig;
import games.brennan.playermob.compat.ItemDataCompat;
import games.brennan.playermob.compat.PlayerMobTotemHooks;
import games.brennan.playermob.entity.CombatConsumablePolicy.Moment;
import games.brennan.playermob.entity.CombatConsumablePolicy.Tier;
import games.brennan.playermob.entity.GoldenApplePolicy;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Eat a golden apple in, or just before, a fight. The flow is {@link CombatConsumableGoal}, which apple is
 * {@link GoldenApplePolicy}, the bite is {@link FoodBite}. Ordinary eating stays with {@link EatFoodGoal}.
 */
public final class GoldenAppleGoal extends CombatConsumableGoal {

    public GoldenAppleGoal(PlayerMobEntity mob) {
        super(mob);
    }

    @Override
    public String objective() {
        return "Eating golden apple";
    }

    @Override
    protected boolean enabled() {
        return PlayerMobConfig.goldenAppleCombat();
    }

    @Override
    protected int chooseSlot(Moment moment, Tier tier, LivingEntity foe, double foeStrength) {
        int plain = findSlot(Items.GOLDEN_APPLE);
        int enchanted = findSlot(Items.ENCHANTED_GOLDEN_APPLE);
        if (plain < 0 && enchanted < 0) return -1;
        return switch (GoldenApplePolicy.choose(plain >= 0, enchanted >= 0, foeStrength,
                effectsActive(plain), effectsActive(enchanted))) {
            case NONE -> -1;
            case PLAIN -> plain;
            case ENCHANTED -> enchanted;
        };
    }

    private int findSlot(Item apple) {
        for (int i = 0; i < mob.getInventory().getContainerSize(); i++) {
            ItemStack stack = mob.getInventory().getItem(i);
            if (stack.is(apple) && PlayerMobTotemHooks.mayEat(mob, stack)) return i;
        }
        return -1;
    }

    private boolean effectsActive(int slot) {
        return slot >= 0 && ItemDataCompat.hasAnyFoodEffect(mob.getInventory().getItem(slot), mob);
    }

    @Override
    protected EquipmentSlot hand() {
        return FoodBite.HAND;
    }

    @Override
    protected int useTicks(ItemStack item) {
        return FoodBite.EAT_TICKS;
    }

    @Override
    protected void onUseStart(ItemStack item) {
        FoodBite.playSound(mob, item);
    }

    @Override
    protected void onUseTick(ItemStack item, int tick) {
        FoodBite.tickParticles(mob, item, tick);
    }

    @Override
    protected void applyEffect(ItemStack item, LivingEntity foe) {
        FoodBite.apply(mob, item);
    }

    @Override
    protected void onUsed(ItemStack used) {
        FoodBite.ate(mob, used);
    }
}
