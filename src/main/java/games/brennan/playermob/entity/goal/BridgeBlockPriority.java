package games.brennan.playermob.entity.goal;

import games.brennan.playermob.entity.BlockSourcePolicy;
import games.brennan.playermob.entity.EquipmentEvaluator;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/** Which blocks a mob breaks first when it is short of blocks for a bridge. Pure. */
final class BridgeBlockPriority {

    static final int NOT_WANTED = -1;
    /** One log makes four planks. */
    static final int LOG = 0;
    /** More of a block it already carries. */
    static final int SAME_AS_CARRIED = 1;
    static final int OTHER = 2;
    /** Beside the track: ground that stays where it is put, then sand and gravel, then what somebody built. */
    static final int GROUND = 2;
    static final int LOOSE_GROUND = 3;
    static final int BUILT = 4;

    private BridgeBlockPriority() {}

    /** Rank of a block that leaves {@code drops} when this mob breaks it; lower is broken first. */
    static int rank(List<ItemStack> drops, Container backpack) {
        return best(drops, backpack, BridgeBlocks::isUsable, drop -> OTHER);
    }

    /**
     * The same for a mob beside the track, which stacks blocks under itself, so that sand will do too.
     *
     * @param natural whether the block is part of the land and not something built
     */
    static int rankBeside(List<ItemStack> drops, Container backpack, boolean natural) {
        return best(drops, backpack, BlockSourcePolicy::isBridgeBlock,
                drop -> !natural ? BUILT : BridgeBlocks.isUsable(drop) ? GROUND : LOOSE_GROUND);
    }

    private static int best(List<ItemStack> drops, Container backpack, Predicate<ItemStack> usable, ToIntFunction<ItemStack> other) {
        return drops.stream()
                .filter(drop -> usable.test(drop) && EquipmentEvaluator.hasRoomFor(backpack, drop))
                .mapToInt(drop -> BlockSourcePolicy.isCraftableLog(drop) ? LOG
                        : isCarried(drop, backpack) ? SAME_AS_CARRIED : other.applyAsInt(drop))
                .min().orElse(NOT_WANTED);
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
