package games.brennan.playermob.entity;

import games.brennan.playermob.compat.NbtCompat;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * The moment a mob takes between picking gear up off the ground and putting it on.
 *
 * <p>A picked-up piece goes into the backpack first. This class remembers which backpack stacks
 * are waiting to be worn or wielded, which older stacks they will replace, and counts the pause
 * down. The pause is rolled by the caller from the mob's Quickswap ({@link ReactionChannel#ITEMS})
 * reaction speed over the same window a chest or armour-stand swap uses, so pickups read like every
 * other item swap. {@link PlayerMobEntity} applies the result when {@link #tick()} says it is due.</p>
 *
 * <p>Stacks are tracked by identity, so a piece something else moved, used or dropped in the
 * meantime is simply skipped. A save mid-pause stores backpack slot numbers instead and
 * {@link #resolveLoaded} turns them back into stacks after the inventory has loaded.</p>
 */
final class PickupEquipDelay {

    /** Shortest pause before equipping: 0.3 s, matching {@code RaidContainersGoal}'s swap. */
    static final int MIN_DELAY_TICKS = 6;
    /** Longest pause before equipping: 2 s, matching {@code RaidContainersGoal}'s swap. */
    static final int MAX_DELAY_TICKS = 40;

    /** Slot number {@link #slotOf} reports for a stack that is not in the container. */
    static final int NOT_FOUND = -1;

    private static final String TAG_EQUIP_SLOTS = "PickupEquipSlots";
    private static final String TAG_REPLACED_SLOTS = "PickupReplacedSlots";
    private static final int[] NO_SLOTS = new int[0];

    private final List<ItemStack> toEquip = new ArrayList<>();
    private final List<ItemStack> replaced = new ArrayList<>();
    private int ticksLeft;
    private int[] loadedEquipSlots = NO_SLOTS;
    private int[] loadedReplacedSlots = NO_SLOTS;

    /**
     * Queue a backpack stack to be equipped once the pause ends. The pause starts with the first
     * queued piece; a piece queued while it runs joins it without restarting it.
     *
     * @param delayTicks the pause to start if none is running
     */
    void queueEquip(ItemStack inBackpack, int delayTicks) {
        toEquip.add(inBackpack);
        if (ticksLeft <= 0) {
            ticksLeft = Math.max(1, delayTicks);
        }
    }

    /** Remember an older stack the queued piece will replace; it is let go when the pause ends. */
    void queueReplaced(ItemStack older) {
        replaced.add(older);
    }

    boolean isPending() {
        return ticksLeft > 0;
    }

    /** Count the pause down one tick. True on the tick it ends, when the queued gear is due. */
    boolean tick() {
        if (ticksLeft <= 0) return false;
        ticksLeft--;
        return ticksLeft == 0;
    }

    /** The stacks waiting to be equipped, in pickup order. Empties the queue. */
    List<ItemStack> drainEquips() {
        List<ItemStack> due = List.copyOf(toEquip);
        toEquip.clear();
        return due;
    }

    /** The older stacks waiting to be let go. Empties the queue. */
    List<ItemStack> drainReplaced() {
        List<ItemStack> due = List.copyOf(replaced);
        replaced.clear();
        return due;
    }

    /** True if {@code stack} itself (same instance) is waiting to be equipped. */
    boolean isQueuedEquip(ItemStack stack) {
        return containsSame(toEquip, stack);
    }

    /** The stacks waiting to be equipped, without emptying the queue. */
    List<ItemStack> queuedEquips() {
        return List.copyOf(toEquip);
    }

    /** The slot holding {@code stack} itself (same instance), or {@link #NOT_FOUND}. */
    static int slotOf(Container container, ItemStack stack) {
        for (int i = 0; i < container.getContainerSize(); i++) {
            if (container.getItem(i) == stack) return i;
        }
        return NOT_FOUND;
    }

    /** The first empty slot, or {@link #NOT_FOUND} when the container is full. */
    static int firstEmptySlot(Container container) {
        for (int i = 0; i < container.getContainerSize(); i++) {
            if (container.getItem(i).isEmpty()) return i;
        }
        return NOT_FOUND;
    }

    /** Store a running pause as backpack slot numbers. Writes nothing when no pause is running. */
    void save(CompoundTag tag, Container backpack) {
        if (!isPending()) return;
        tag.putIntArray(TAG_EQUIP_SLOTS, slotsOf(backpack, toEquip));
        tag.putIntArray(TAG_REPLACED_SLOTS, slotsOf(backpack, replaced));
    }

    /** Read a saved pause. The backpack loads later, so the slots are resolved in {@link #resolveLoaded}. */
    void load(CompoundTag tag) {
        toEquip.clear();
        replaced.clear();
        ticksLeft = 0;
        loadedEquipSlots = NbtCompat.getIntArrayOrEmpty(tag, TAG_EQUIP_SLOTS);
        loadedReplacedSlots = NbtCompat.getIntArrayOrEmpty(tag, TAG_REPLACED_SLOTS);
    }

    boolean hasLoadedSlots() {
        return loadedEquipSlots.length > 0;
    }

    /**
     * Turn the slot numbers read by {@link #load} back into a running pause, once the backpack
     * has loaded. A slot number outside the backpack, or one that is now empty, is ignored.
     *
     * @param delayTicks the fresh pause to run
     */
    void resolveLoaded(Container backpack, int delayTicks) {
        int[] equipSlots = loadedEquipSlots;
        int[] replacedSlots = loadedReplacedSlots;
        loadedEquipSlots = NO_SLOTS;
        loadedReplacedSlots = NO_SLOTS;
        for (int slot : equipSlots) {
            ItemStack stack = stackAt(backpack, slot);
            if (!stack.isEmpty()) queueEquip(stack, delayTicks);
        }
        if (!isPending()) return;
        for (int slot : replacedSlots) {
            ItemStack stack = stackAt(backpack, slot);
            if (!stack.isEmpty()) queueReplaced(stack);
        }
    }

    private static ItemStack stackAt(Container container, int slot) {
        if (slot < 0 || slot >= container.getContainerSize()) return ItemStack.EMPTY;
        return container.getItem(slot);
    }

    private static int[] slotsOf(Container container, List<ItemStack> stacks) {
        return stacks.stream()
            .mapToInt(stack -> slotOf(container, stack))
            .filter(slot -> slot != NOT_FOUND)
            .toArray();
    }

    private static boolean containsSame(List<ItemStack> stacks, ItemStack stack) {
        for (ItemStack queued : stacks) {
            if (queued == stack) return true;
        }
        return false;
    }
}
