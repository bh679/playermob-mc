package games.brennan.playermob.entity.goal;

import games.brennan.playermob.entity.BlockSourcePolicy;
import games.brennan.playermob.entity.EquipmentEvaluator;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/** Which blocks a mob breaks first when it is short of blocks for a bridge. Pure. */
final class BridgeBlockPriority {

    static final int NOT_WANTED = -1;
    /** One log makes four planks. */
    static final int LOG = 0;
    /** More of a block it already carries. */
    static final int SAME_AS_CARRIED = 1;
    static final int OTHER = 2;

    private BridgeBlockPriority() {}

    /** Rank of a block that leaves {@code drops} when this mob breaks it; lower is broken first. */
    static int rank(List<ItemStack> drops, Container backpack) {
        int best = NOT_WANTED;
        for (ItemStack drop : drops) {
            if (!BridgeBlocks.isUsable(drop) || !EquipmentEvaluator.hasRoomFor(backpack, drop)) {
                continue;
            }
            int rank = BlockSourcePolicy.isCraftableLog(drop) ? LOG : isCarried(drop, backpack) ? SAME_AS_CARRIED : OTHER;
            best = best == NOT_WANTED ? rank : Math.min(best, rank);
        }
        return best;
    }

    private static boolean isCarried(ItemStack drop, Container backpack) {
        for (int i = 0; i < backpack.getContainerSize(); i++) {
            if (backpack.getItem(i).is(drop.getItem())) {
                return true;
            }
        }
        return false;
    }
}
