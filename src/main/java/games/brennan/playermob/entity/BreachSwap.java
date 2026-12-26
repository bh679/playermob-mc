package games.brennan.playermob.entity;

import games.brennan.playermob.PlayerMobConfig;
import games.brennan.playermob.compat.ItemDataCompat;
import games.brennan.playermob.compat.ItemKindCompat;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;

/**
 * One {@link PlayerMobEntity}'s breach swap ({@link BreachSwapPolicy} decides when): puts the Breach mace
 * in hand right before a melee hit, and the sword back a moment later.
 *
 * <p>Nothing here deals damage. The normal {@code Mob.doHurtTarget} that follows reads its base damage
 * from the attack-damage attribute (still the sword's until the next tick) and its enchantments from the
 * item in hand (the mace), exactly as a player's hit does.</p>
 *
 * <p>The two items trade places: the mace's backpack slot holds the sword meanwhile, so nothing can
 * overflow. If anything else moves either one during the hold, the swap back is dropped and the mob's
 * usual weapon choice takes over.</p>
 */
final class BreachSwap {

    private final PlayerMobEntity mob;
    private ItemStack mace = ItemStack.EMPTY;
    private ItemStack weapon = ItemStack.EMPTY;
    private int slot = -1;
    private int ticksLeft;

    BreachSwap(PlayerMobEntity mob) {
        this.mob = mob;
    }

    /** Server, right before a melee hit on {@code target}: swap to the mace if it is worth it. */
    void beforeHit(LivingEntity target) {
        if (!PlayerMobConfig.breachSwapCombat() || !(mob.level() instanceof ServerLevel level)) return;
        int melee = mob.reactionSpeed(ReactionChannel.MELEE);
        int items = mob.reactionSpeed(ReactionChannel.ITEMS);
        if (!BreachSwapPolicy.skilled(melee, items)) return;
        if (mob.isUsingItem() && mob.getUsedItemHand() == InteractionHand.MAIN_HAND) return;

        ItemStack held = mob.getMainHandItem();
        ItemPickupPolicy.WeaponCategory kind = ItemPickupPolicy.weaponCategory(held);
        boolean swordInHand = kind == ItemPickupPolicy.WeaponCategory.SWORD;
        boolean carriesSword = swordInHand;
        SimpleContainer pack = mob.getInventory();
        int maceSlot = -1;
        int breach = 0;
        for (int i = 0; i < pack.getContainerSize(); i++) {
            ItemStack stack = pack.getItem(i);
            if (stack.isEmpty()) continue;
            carriesSword |= ItemKindCompat.isSword(stack);
            int breachHere = ItemDataCompat.maceBreachLevel(stack);
            if (breachHere > breach) {
                breach = breachHere;
                maceSlot = i;
            }
        }
        if (!BreachSwapPolicy.applies(melee, items, swordInHand || kind == ItemPickupPolicy.WeaponCategory.AXE,
                carriesSword, breach, target.getArmorValue())) {
            return;
        }
        ItemStack found = pack.getItem(maceSlot);
        if (!BreachSwapPolicy.hitsHarder(expectedDamage(level, target, found), expectedDamage(level, target, held))) {
            return;
        }
        mace = found;
        weapon = held;
        slot = maceSlot;
        ticksLeft = BreachSwapPolicy.HOLD_TICKS;
        pack.setItem(slot, weapon);
        mob.setItemSlot(EquipmentSlot.MAINHAND, mace);
    }

    /** Server, every tick: put the sword back once the mace has been shown. */
    void tick() {
        if (ticksLeft <= 0 || --ticksLeft > 0) return;
        if (mob.isAlive() && undisturbed()) {
            mob.getInventory().setItem(slot, mace);
            mob.setItemSlot(EquipmentSlot.MAINHAND, weapon);
        }
        mace = ItemStack.EMPTY;
        weapon = ItemStack.EMPTY;
        slot = -1;
    }

    /** True while the mace is in hand for a swap; the mob's weapon choice waits until it is over. */
    boolean holding() {
        return ticksLeft > 0 && undisturbed();
    }

    /** Both items are still where the swap put them (the very same stacks, not look-alikes). */
    private boolean undisturbed() {
        return !mace.isEmpty() && mob.getMainHandItem() == mace && mob.getInventory().getItem(slot) == weapon;
    }

    /** What this mob's next hit does through the target's armour if {@code inHand} is what it holds. */
    private float expectedDamage(ServerLevel level, LivingEntity target, ItemStack inHand) {
        float base = (float) mob.getAttributeValue(Attributes.ATTACK_DAMAGE);
        //? if >=1.21.1 {
        var source = mob.damageSources().mobAttack(mob);
        float damage = net.minecraft.world.item.enchantment.EnchantmentHelper.modifyDamage(
            level, inHand, target, source, base);
        float armor = BreachSwapPolicy.armorFraction(damage, target.getArmorValue(),
            (float) target.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
        return BreachSwapPolicy.afterArmor(damage,
            net.minecraft.world.item.enchantment.EnchantmentHelper.modifyArmorEffectiveness(
                level, inHand, target, source, armor));
        //?} else {
        /*return base;*/
        //?}
    }
}
