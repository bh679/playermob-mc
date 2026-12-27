package games.brennan.playermob.entity;

import games.brennan.playermob.compat.ItemDataCompat;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

/**
 * The one item a PlayerMob has taken out of its backpack to eat, drink or otherwise use up, and whatever
 * that hand held before. Owned by the entity, not the goal (like {@link ReadingHands}), so every way a
 * use can end (finished, interrupted, death, a player opening the backpack) restores the hand the same
 * way, and a save mid-use records the mob as if it had not started ({@link #presentForSave}).
 */
public final class HeldConsumable {

    private boolean active;
    private EquipmentSlot hand = EquipmentSlot.OFFHAND;
    /** The exact stack placed in the hand, compared by identity to spot interference. */
    private ItemStack held = ItemStack.EMPTY;
    /** What the hand held before. */
    private ItemStack stash = ItemStack.EMPTY;

    public boolean isActive() {
        return active;
    }

    /** The item being used, or empty. */
    public ItemStack item() {
        return held;
    }

    /**
     * Take a single item from backpack {@code slot} into {@code hand}, setting the item there aside.
     * Returns false, changing nothing, when the slot is empty.
     */
    public boolean begin(PlayerMobEntity mob, int slot, EquipmentSlot hand) {
        settle(mob);
        SimpleContainer pack = mob.getInventory();
        if (slot < 0 || slot >= pack.getContainerSize() || pack.getItem(slot).isEmpty()) return false;
        mob.lowerShield();
        this.held = pack.removeItem(slot, 1);
        this.stash = mob.getItemBySlot(hand).copy();
        this.hand = hand;
        this.active = true;
        mob.setItemSlot(hand, held);
        return true;
    }

    /** True while the mob still holds the very item {@link #begin} gave it. */
    public boolean stillHeld(PlayerMobEntity mob) {
        return active && !held.isEmpty() && mob.getItemBySlot(hand) == held;
    }

    /**
     * The item is used up: restore the hand and return a copy of what was used, or
     * {@link ItemStack#EMPTY} when it was no longer in hand.
     */
    public ItemStack finish(PlayerMobEntity mob) {
        if (!stillHeld(mob)) {
            settle(mob);
            return ItemStack.EMPTY;
        }
        ItemStack used = held.copy();
        ItemStack restore = stash;
        clear();
        mob.setItemSlot(hand, restore);
        return used;
    }

    /**
     * Stop without using it up: the item goes back to the backpack (the ground, if full) and the hand is
     * restored. If something else took the hand meanwhile that item stays, and the set-aside one goes to
     * the backpack. No-op when nothing is held.
     */
    public void settle(PlayerMobEntity mob) {
        if (!active) return;
        ItemStack inHand = mob.getItemBySlot(hand);
        ItemStack unused = inHand == held ? held : ItemStack.EMPTY;
        ItemStack restore = stash;
        clear();
        if (!unused.isEmpty() || inHand.isEmpty()) {
            mob.setItemSlot(hand, restore);
        } else {
            stow(mob, restore);
        }
        stow(mob, unused);
    }

    /**
     * Make the mob look, to a save, as if it had not started, without ending the use (see
     * {@link ReadingHands#presentForSave}). Run the returned action right after the save. With no room in
     * the backpack the unused item is left out of the save, never the shield or totem set aside for it.
     */
    public Runnable presentForSave(PlayerMobEntity mob) {
        if (!stillHeld(mob)) return () -> { };
        SimpleContainer pack = mob.getInventory();
        int slot = roomFor(pack, held);
        ItemStack before = slot < 0 ? ItemStack.EMPTY : pack.getItem(slot);
        if (slot >= 0) {
            pack.setItem(slot, before.isEmpty() ? held.copy() : before.copyWithCount(before.getCount() + 1));
        }
        ItemStack using = held;
        mob.setItemSlot(hand, stash);
        return () -> {
            if (slot >= 0) pack.setItem(slot, before);
            mob.setItemSlot(hand, using);
        };
    }

    /** A slot one more {@code item} fits in: a matching stack with room, else an empty slot, else -1. */
    private static int roomFor(SimpleContainer pack, ItemStack item) {
        int empty = -1;
        for (int i = 0; i < pack.getContainerSize(); i++) {
            ItemStack stack = pack.getItem(i);
            if (stack.isEmpty()) {
                if (empty < 0) empty = i;
            } else if (stack.getCount() < stack.getMaxStackSize() && ItemDataCompat.isSameItemSameData(stack, item)) {
                return i;
            }
        }
        return empty;
    }

    private void clear() {
        active = false;
        held = ItemStack.EMPTY;
        stash = ItemStack.EMPTY;
    }

    /** Put {@code stack} in the backpack, or on the ground if it is full. */
    public static void stow(PlayerMobEntity mob, ItemStack stack) {
        if (stack.isEmpty()) return;
        ItemStack left = mob.getInventory().addItem(stack);
        if (!left.isEmpty()) mob.dropAtLocation(left);
    }
}
