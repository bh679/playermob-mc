package games.brennan.playermob.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Shared mining-duration math: how many ticks a mob takes to break a block, scaled by the
 * block's hardness and the held tool's speed — the same realistic timing the recovery
 * gather ({@code TrainRecoveryGoal}) and the Dungeon-Train dig-through reflex
 * ({@code DungeonTrainEnvironment#digObstructingBlock}) both pace their breaks with.
 *
 * <p>Stateless, vanilla-types-only (compiles on every loader) and unit-tested, so the
 * timing rule lives in one place rather than being copied per call site.</p>
 */
public final class MiningMath {

    private MiningMath() {}

    /** Floor on a break: even an instant-break block takes a beat, so it still reads as mining. */
    public static final int MIN_BREAK_TICKS = 5;
    /** Ceiling on a break: a very hard block with a poor tool still finishes in ~6s. */
    public static final int MAX_BREAK_TICKS = 120;

    /**
     * Realistic break duration (ticks) for {@code state} with {@code tool} in hand. Vanilla
     * mining time ≈ hardness × 30 ÷ tool-speed ticks for a harvestable block, clamped to
     * [{@link #MIN_BREAK_TICKS}, {@link #MAX_BREAK_TICKS}]. A non-positive hardness
     * (instant-break) returns the floor.
     */
    public static int breakTicks(BlockState state, BlockGetter level, BlockPos pos, ItemStack tool) {
        float hardness = state.getDestroySpeed(level, pos);
        if (hardness <= 0.0f) {
            return MIN_BREAK_TICKS;   // instabreak-ish
        }
        float toolSpeed = Math.max(1.0f, tool.getDestroySpeed(state));
        int ticks = Math.round(hardness * 30.0f / toolSpeed);
        return Mth.clamp(ticks, MIN_BREAK_TICKS, MAX_BREAK_TICKS);
    }

    /**
     * Whether a player holding {@code tool} would get {@code state}'s drops: always for a block
     * that needs no tool, otherwise only with the right one (stone needs a pickaxe, snow a shovel).
     */
    public static boolean canHarvest(BlockState state, ItemStack tool) {
        return !state.requiresCorrectToolForDrops() || tool.isCorrectToolForDrops(state);
    }

    /**
     * Break the block at {@code pos} as {@code mob}, dropping what a player with the mob's main-hand
     * tool would get: nothing when that tool can't harvest it, and loot rolled with the tool (Silk
     * Touch, Fortune) when it can. {@code destroyBlock}'s own drops ignore the tool entirely.
     * Returns whether a block was broken.
     */
    public static boolean breakLikePlayer(ServerLevel level, BlockPos pos, Mob mob) {
        if (!games.brennan.playermob.compat.PlayerMobContainerHooks.mayBreak(mob, level, pos)) return false;
        BlockState state = level.getBlockState(pos);
        BlockEntity blockEntity = state.hasBlockEntity() ? level.getBlockEntity(pos) : null;
        ItemStack tool = mob.getMainHandItem();
        if (!level.destroyBlock(pos, false, mob)) return false;
        if (canHarvest(state, tool)) {
            Block.dropResources(state, level, pos, blockEntity, mob, tool);
        }
        return true;
    }
}
