package games.brennan.playermob.entity.goal;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a mob counts as bridge blocks, and which it breaks first. */
class BridgeBlocksTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static int rank(SimpleContainer pack, ItemStack... drops) {
        return BridgeBlockPriority.rank(List.of(drops), pack);
    }

    @Test
    void aLogCountsAsFourPlanksAndSandAsNothing() {
        SimpleContainer pack = new SimpleContainer(new ItemStack(Items.OAK_LOG, 2), new ItemStack(Items.COBBLESTONE, 3),
                new ItemStack(Items.SAND, 9), new ItemStack(Items.TORCH, 5));
        assertEquals(11, BridgeBlocks.supply(pack));
    }

    @Test
    void oneLogBecomesFourPlanksInItsOwnSlot() {
        SimpleContainer pack = new SimpleContainer(new ItemStack(Items.SPRUCE_LOG, 1));
        assertTrue(BridgeBlocks.makePlanks(pack));
        assertTrue(pack.getItem(0).is(Items.SPRUCE_PLANKS));
        assertEquals(4, pack.getItem(0).getCount());
        assertFalse(BridgeBlocks.makePlanks(pack));
    }

    @Test
    void noLogIsLostWhenThereIsNoRoomForPlanks() {
        SimpleContainer pack = new SimpleContainer(new ItemStack(Items.OAK_LOG, 2));
        assertFalse(BridgeBlocks.makePlanks(pack));
        assertEquals(2, pack.getItem(0).getCount());
    }

    @Test
    void aBackpackFullOfOtherThingsHasNoRoomForBlocks() {
        assertFalse(BridgeBlocks.hasRoomForMore(new SimpleContainer(new ItemStack(Items.STICK, 1), new ItemStack(Items.OAK_LOG, 64))));
        assertTrue(BridgeBlocks.hasRoomForMore(new SimpleContainer(new ItemStack(Items.STICK, 64), new ItemStack(Items.COBBLESTONE, 63))));
        assertTrue(BridgeBlocks.hasRoomForMore(new SimpleContainer(new ItemStack(Items.STICK, 64), ItemStack.EMPTY)));
    }

    @Test
    void logsComeFirstThenMoreOfTheSameThenTheRest() {
        SimpleContainer pack = new SimpleContainer(new ItemStack(Items.COBBLESTONE, 2), ItemStack.EMPTY);
        assertEquals(BridgeBlockPriority.LOG, rank(pack, new ItemStack(Items.BIRCH_LOG)));
        assertEquals(BridgeBlockPriority.SAME_AS_CARRIED, rank(pack, new ItemStack(Items.COBBLESTONE)));
        assertEquals(BridgeBlockPriority.OTHER, rank(pack, new ItemStack(Items.OAK_PLANKS)));
    }

    @Test
    void nothingIsBrokenForWhatCannotBeUsedOrCarried() {
        SimpleContainer pack = new SimpleContainer(new ItemStack(Items.COBBLESTONE, 2));
        assertEquals(BridgeBlockPriority.NOT_WANTED, rank(pack));                                    // glass, or stone by hand
        assertEquals(BridgeBlockPriority.NOT_WANTED, rank(pack, new ItemStack(Items.SAND)));
        assertEquals(BridgeBlockPriority.NOT_WANTED, rank(pack, new ItemStack(Items.STICK)));
        assertEquals(BridgeBlockPriority.NOT_WANTED, rank(pack, new ItemStack(Items.OAK_LOG)));      // no room
    }

    @Test
    void besideTheTrackGroundComesBeforeSandAndSandBeforeWhatSomebodyBuilt() {
        SimpleContainer pack = new SimpleContainer(new ItemStack(Items.COBBLESTONE, 2), ItemStack.EMPTY);
        assertEquals(BridgeBlockPriority.LOG, BridgeBlockPriority.rankBeside(List.of(new ItemStack(Items.OAK_LOG)), pack, true));
        assertEquals(BridgeBlockPriority.SAME_AS_CARRIED,
                BridgeBlockPriority.rankBeside(List.of(new ItemStack(Items.COBBLESTONE)), pack, false));
        int dirt = BridgeBlockPriority.rankBeside(List.of(new ItemStack(Items.DIRT)), pack, true);
        int sand = BridgeBlockPriority.rankBeside(List.of(new ItemStack(Items.SAND)), pack, true);
        int planks = BridgeBlockPriority.rankBeside(List.of(new ItemStack(Items.OAK_PLANKS)), pack, false);
        assertTrue(BridgeBlockPriority.SAME_AS_CARRIED < dirt && dirt < sand && sand < planks);
        assertEquals(BridgeBlockPriority.NOT_WANTED, BridgeBlockPriority.rankBeside(List.of(new ItemStack(Items.TORCH)), pack, false));
        assertEquals(BridgeBlockPriority.NOT_WANTED, BridgeBlockPriority.rankBeside(List.of(), pack, true), "stone without a pickaxe");
    }
}
