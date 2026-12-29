package games.brennan.playermob.entity;

import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tests for {@link PickupEquipDelay}: the pause between picking gear up and putting it on. */
class PickupEquipDelayTest {

    private static final int SLOW = 1;
    private static final int FAST = 10;
    private static final int ROLLS = 2000;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static double meanRoll(int reactionSpeed) {
        RandomSource random = RandomSource.create(42L);
        long total = 0;
        for (int i = 0; i < ROLLS; i++) {
            int roll = ReactionSpeed.roll(reactionSpeed,
                PickupEquipDelay.MIN_DELAY_TICKS, PickupEquipDelay.MAX_DELAY_TICKS, random);
            assertTrue(roll >= PickupEquipDelay.MIN_DELAY_TICKS && roll <= PickupEquipDelay.MAX_DELAY_TICKS,
                "roll " + roll + " outside the window");
            total += roll;
        }
        return (double) total / ROLLS;
    }

    @Test
    void fastQuickswapEquipsSoonerThanSlow() {
        assertTrue(meanRoll(FAST) < meanRoll(SLOW),
            "a fast mob should take less time to put gear on than a slow one");
    }

    @Test
    void pauseEndsAfterTheGivenTicks() {
        PickupEquipDelay delay = new PickupEquipDelay();
        ItemStack helmet = new ItemStack(Items.IRON_HELMET);
        delay.queueEquip(helmet, 3);

        assertTrue(delay.isPending());
        assertFalse(delay.tick());
        assertFalse(delay.tick());
        assertTrue(delay.tick(), "due on the third tick");
        assertFalse(delay.isPending());
        assertFalse(delay.tick(), "due only once");
        assertEquals(List.of(helmet), delay.drainEquips());
        assertTrue(delay.drainEquips().isEmpty(), "draining empties the queue");
    }

    @Test
    void secondPickupJoinsThePauseWithoutRestartingIt() {
        PickupEquipDelay delay = new PickupEquipDelay();
        ItemStack helmet = new ItemStack(Items.IRON_HELMET);
        ItemStack boots = new ItemStack(Items.IRON_BOOTS);
        delay.queueEquip(helmet, 2);
        assertFalse(delay.tick());
        delay.queueEquip(boots, 40);

        assertTrue(delay.tick(), "the first pause still ends on time");
        assertEquals(List.of(helmet, boots), delay.drainEquips());
    }

    @Test
    void nothingQueuedNeverComesDue() {
        PickupEquipDelay delay = new PickupEquipDelay();
        assertFalse(delay.isPending());
        assertFalse(delay.tick());
    }

    @Test
    void stacksAreFoundByIdentityNotByKind() {
        SimpleContainer backpack = new SimpleContainer(4);
        ItemStack mine = new ItemStack(Items.IRON_HELMET);
        backpack.setItem(0, new ItemStack(Items.IRON_HELMET));
        backpack.setItem(2, mine);

        assertEquals(2, PickupEquipDelay.slotOf(backpack, mine));
        assertEquals(PickupEquipDelay.NOT_FOUND,
            PickupEquipDelay.slotOf(backpack, new ItemStack(Items.IRON_HELMET)));
        assertEquals(1, PickupEquipDelay.firstEmptySlot(backpack));
    }

    @Test
    void fullBackpackHasNoEmptySlot() {
        SimpleContainer backpack = new SimpleContainer(2);
        backpack.setItem(0, new ItemStack(Items.BREAD));
        backpack.setItem(1, new ItemStack(Items.BREAD));
        assertEquals(PickupEquipDelay.NOT_FOUND, PickupEquipDelay.firstEmptySlot(backpack));
    }

    @Test
    void pauseSurvivesSaveAndLoad() {
        SimpleContainer backpack = new SimpleContainer(4);
        ItemStack oldSword = new ItemStack(Items.STONE_SWORD);
        ItemStack newSword = new ItemStack(Items.IRON_SWORD);
        backpack.setItem(1, oldSword);
        backpack.setItem(3, newSword);

        PickupEquipDelay saved = new PickupEquipDelay();
        saved.queueReplaced(oldSword);
        saved.queueEquip(newSword, 20);
        CompoundTag tag = new CompoundTag();
        saved.save(tag, backpack);

        PickupEquipDelay loaded = new PickupEquipDelay();
        loaded.load(tag);
        assertTrue(loaded.hasLoadedSlots());
        assertFalse(loaded.isPending(), "not running until the backpack has loaded");
        loaded.resolveLoaded(backpack, 1);

        assertFalse(loaded.hasLoadedSlots());
        assertTrue(loaded.tick());
        assertSame(newSword, loaded.drainEquips().get(0));
        assertSame(oldSword, loaded.drainReplaced().get(0));
    }

    @Test
    void idleMobSavesNothing() {
        CompoundTag tag = new CompoundTag();
        new PickupEquipDelay().save(tag, new SimpleContainer(4));
        assertTrue(tag.isEmpty());

        PickupEquipDelay loaded = new PickupEquipDelay();
        loaded.load(tag);
        assertFalse(loaded.hasLoadedSlots());
    }

    @Test
    void loadIgnoresSlotsThatNoLongerHoldAnything() {
        SimpleContainer backpack = new SimpleContainer(2);
        ItemStack helmet = new ItemStack(Items.IRON_HELMET);
        backpack.setItem(0, helmet);
        PickupEquipDelay saved = new PickupEquipDelay();
        saved.queueEquip(helmet, 20);
        CompoundTag tag = new CompoundTag();
        saved.save(tag, backpack);

        PickupEquipDelay loaded = new PickupEquipDelay();
        loaded.load(tag);
        loaded.resolveLoaded(new SimpleContainer(2), 5);
        assertFalse(loaded.isPending(), "an emptied slot leaves nothing to wait for");
    }
}
