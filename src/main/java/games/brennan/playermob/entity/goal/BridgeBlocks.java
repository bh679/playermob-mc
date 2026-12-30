package games.brennan.playermob.entity.goal;

import games.brennan.playermob.compat.GameRuleCompat;
import games.brennan.playermob.compat.PlayerMobContainerHooks;
import games.brennan.playermob.entity.BlockSourcePolicy;
import games.brennan.playermob.entity.EquipmentEvaluator;
import games.brennan.playermob.entity.MiningMath;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/** The blocks a mob carries to build its way with. Shared by {@link TrainRecoveryGoal} and {@link DeckHoleCrossing}. */
final class BridgeBlocks {

    private static final int PLANKS_PER_LOG = 4;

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

    /** True for a block a bridge can be made of, as it is or as planks. */
    static boolean isUsable(ItemStack stack) {
        return BlockSourcePolicy.isBridgeBlock(stack) && !BlockSourcePolicy.isGravityBlock(blockOf(stack));
    }

    /** How many blocks of bridge the backpack is good for, a log being four. */
    static int supply(Container backpack) {
        int total = 0;
        for (int i = 0; i < backpack.getContainerSize(); i++) {
            ItemStack stack = backpack.getItem(i);
            if (isUsable(stack)) {
                total += stack.getCount() * (BlockSourcePolicy.isCraftableLog(stack) ? PLANKS_PER_LOG : 1);
            }
        }
        return total;
    }

    /** False if the backpack is too full to take even one more block for a bridge. */
    static boolean hasRoomForMore(Container backpack) {
        for (int i = 0; i < backpack.getContainerSize(); i++) {
            ItemStack stack = backpack.getItem(i);
            if (stack.isEmpty() || (isUsable(stack) && stack.getCount() < stack.getMaxStackSize())) {
                return true;
            }
        }
        return false;
    }

    /** Makes one log into planks. False if there is no log, or no room for the planks. */
    static boolean makePlanks(Container backpack) {
        for (int i = 0; i < backpack.getContainerSize(); i++) {
            ItemStack log = backpack.getItem(i);
            ItemStack planks = BlockSourcePolicy.planksFromLog(log);
            if (planks.isEmpty() || (log.getCount() > 1 && !EquipmentEvaluator.hasRoomFor(backpack, planks))) {
                continue;
            }
            log.shrink(1);
            if (log.isEmpty()) {
                backpack.setItem(i, ItemStack.EMPTY);
            }
            EquipmentEvaluator.addToContainer(backpack, planks);
            return true;
        }
        return false;
    }

    private static BlockState blockOf(ItemStack stack) {
        return ((BlockItem) stack.getItem()).getBlock().defaultBlockState();
    }

    private static int slot(Container backpack, boolean falling) {
        for (int i = 0; i < backpack.getContainerSize(); i++) {
            ItemStack stack = backpack.getItem(i);
            if (BlockSourcePolicy.isBridgeBlock(stack) && !BlockSourcePolicy.isCraftableLog(stack)
                    && BlockSourcePolicy.isGravityBlock(blockOf(stack)) == falling) {
                return i;
            }
        }
        return -1;
    }

    /** What breaking this block with {@code tool} leaves: nothing if the tool is no good for it. */
    static List<ItemStack> drops(PlayerMobEntity mob, ServerLevel level, BlockState state, BlockPos pos, ItemStack tool) {
        return MiningMath.canHarvest(state, tool) ? Block.getDrops(state, level, pos, null, mob, tool) : List.of();
    }

    /**
     * Breaks a block of the train into the mob's backpack; what doesn't fit drops at its feet. False if it may
     * not. The block breaks far away in the train's own space, so its sound is played where the mob is.
     */
    static boolean take(PlayerMobEntity mob, ServerLevel level, BlockPos pos) {
        if (!GameRuleCompat.mobGriefing(level) || !PlayerMobContainerHooks.mayBreak(mob, level, pos)) {
            return false;
        }
        BlockState state = level.getBlockState(pos);
        List<ItemStack> drops = drops(mob, level, state, pos, mob.getMainHandItem());
        level.playSound(null, mob.blockPosition(), state.getSoundType().getBreakSound(), SoundSource.BLOCKS,
                1.0F, 0.85F + mob.getRandom().nextFloat() * 0.1F);
        if (!level.destroyBlock(pos, false, mob)) {
            return false;
        }
        for (ItemStack drop : drops) {
            ItemStack left = EquipmentEvaluator.addToContainer(mob.getInventory(), drop);
            if (!left.isEmpty()) {
                mob.dropAtLocation(left);
            }
        }
        return true;
    }
}
