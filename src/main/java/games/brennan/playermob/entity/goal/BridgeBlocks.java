package games.brennan.playermob.entity.goal;

import games.brennan.playermob.entity.BlockSourcePolicy;
import games.brennan.playermob.entity.EquipmentEvaluator;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.world.Container;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** The blocks a mob carries to build its way with. Shared by {@link TrainRecoveryGoal} and {@link DeckHoleCrossing}. */
final class BridgeBlocks {

    private BridgeBlocks() {}

    /**
     * Backpack slot of a block that can go down as it is and stays put, or {@code -1}. Logs don't count: they
     * are made into planks first.
     */
    static int firmSlot(Container backpack) {
        return slot(backpack, false);
    }

    /** Like {@link #firmSlot}, but sand and the like will do if there is nothing better. */
    static int anySlot(Container backpack) {
        int firm = firmSlot(backpack);
        return firm >= 0 ? firm : slot(backpack, true);
    }

    private static int slot(Container backpack, boolean falling) {
        for (int i = 0; i < backpack.getContainerSize(); i++) {
            ItemStack stack = backpack.getItem(i);
            if (BlockSourcePolicy.isBridgeBlock(stack) && !BlockSourcePolicy.isCraftableLog(stack)
                    && BlockSourcePolicy.isGravityBlock(((BlockItem) stack.getItem()).getBlock().defaultBlockState()) == falling) {
                return i;
            }
        }
        return -1;
    }

    static void grantPlanks(PlayerMobEntity mob, int count) {
        EquipmentEvaluator.addToContainer(mob.getInventory(), new ItemStack(Items.OAK_PLANKS, count));
    }
}
