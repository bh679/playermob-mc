package games.brennan.playermob.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;

import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Decides <em>where the bridge blocks come from</em> and <em>where the next one
 * goes</em> when a {@link PlayerMobEntity} is recovering back onto a Dungeon
 * Train carriage (see {@code TrainRecoveryGoal}).
 *
 * <p>Stateless and {@code Mob}-agnostic — every method is static and operates
 * purely on {@link Container}/{@link BlockState}/{@link BlockPos}/{@link AABB},
 * so the interesting logic is unit-testable without a live server (mirrors
 * {@link ItemPickupPolicy}). The side effects it informs — actually breaking,
 * placing, and crafting blocks — live on the goal/entity because they need a
 * {@code ServerLevel} and mutate the mob.</p>
 *
 * <h2>Acquisition order</h2>
 * <ol>
 *   <li><b>Backpack</b> — {@link #firstPlaceableSlot} returns a placeable
 *       {@link net.minecraft.world.item.BlockItem} stack the mob already carries
 *       ({@link #isBridgeBlock}: a full-cube, single-part block with no block entity).</li>
 *   <li><b>Harvest nearby</b> — {@link #isEasyBlock} marks cheap, placeable
 *       blocks worth breaking for materials: hand-breakable dirt/sand/gravel/clay
 *       and {@link BlockTags#LOGS}, plus stone-class blocks <em>only</em> when the
 *       mob holds a pickaxe. {@link #isProtectedTrackBlock} excludes the train's
 *       own bed/rails so recovery never griefs the track.</li>
 *   <li><b>Craft</b> — logs harvested in step 2 become planks via the shared
 *       {@code CraftingLadder} (handled in the goal, not here).</li>
 * </ol>
 */
public final class BlockSourcePolicy {

    private BlockSourcePolicy() {}

    // ---- Backpack placeable blocks ---------------------------------------

    /**
     * True if {@code stack} is a block the mob may put down as a bridge/stair step: a
     * {@link ItemPickupPolicy#isBuildingBlock building block} whose default state is a full-cube
     * collision shape, that is a single block (not one half of a bed/door/tall plant), carries no
     * block entity, and isn't TNT.
     *
     * <p>Recovery places {@code defaultBlockState()} straight into the world, so anything else
     * goes wrong: a bed lands as a lone foot half, a door as a bottom half, a chest/furnace as an
     * empty shell, and torches, slabs, carpets or panes give no footing to climb. Those stay
     * pick-up-able ({@link ItemPickupPolicy#isBuildingBlock} still hoards them); they just never
     * become steps. Same context-free full-cube test as {@link EndCrystalCombatPolicy#isCoverBlock}.</p>
     */
    public static boolean isBridgeBlock(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !ItemPickupPolicy.isBuildingBlock(stack)) {
            return false;
        }
        Block block = ((BlockItem) stack.getItem()).getBlock();
        if (block instanceof EntityBlock || block == Blocks.TNT) {
            return false;
        }
        BlockState state = block.defaultBlockState();
        if (state.hasProperty(BlockStateProperties.BED_PART)
                || state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
            return false;
        }
        return state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
    }

    /** True if the backpack holds any placeable bridge block. */
    public static boolean hasPlaceableBlock(Container backpack) {
        return firstPlaceableSlot(backpack) >= 0;
    }

    /**
     * Slot index of the first placeable bridge block in {@code backpack}, or
     * {@code -1} if it holds none (see {@link #isBridgeBlock}).
     */
    public static int firstPlaceableSlot(Container backpack) {
        for (int i = 0; i < backpack.getContainerSize(); i++) {
            if (isBridgeBlock(backpack.getItem(i))) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Effective number of bridge blocks {@code backpack} can supply: each placeable
     * bridge block counts once, and each craftable log counts as 4 (it crafts into
     * 4 planks). Lets recovery work out whether it has gathered enough to climb back
     * on before it stops collecting.
     */
    public static int bridgeBlockCount(Container backpack) {
        int total = 0;
        for (int i = 0; i < backpack.getContainerSize(); i++) {
            ItemStack stack = backpack.getItem(i);
            if (isCraftableLog(stack)) {
                total += stack.getCount() * 4;
            } else if (isBridgeBlock(stack)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    // ---- Logs → planks (recovery's craft step) ---------------------------

    /**
     * Each log, stem, wood and hyphae, stripped or not, and the planks it makes without a table. A mob prefers
     * planks to placing the log as it is: a 4× yield, and more player-like.
     */
    private static final Map<Item, Item> LOG_TO_PLANKS = Stream.of(
        planksFrom(Items.OAK_PLANKS, Items.OAK_LOG, Items.OAK_WOOD, Items.STRIPPED_OAK_LOG, Items.STRIPPED_OAK_WOOD),
        planksFrom(Items.SPRUCE_PLANKS, Items.SPRUCE_LOG, Items.SPRUCE_WOOD, Items.STRIPPED_SPRUCE_LOG, Items.STRIPPED_SPRUCE_WOOD),
        planksFrom(Items.BIRCH_PLANKS, Items.BIRCH_LOG, Items.BIRCH_WOOD, Items.STRIPPED_BIRCH_LOG, Items.STRIPPED_BIRCH_WOOD),
        planksFrom(Items.JUNGLE_PLANKS, Items.JUNGLE_LOG, Items.JUNGLE_WOOD, Items.STRIPPED_JUNGLE_LOG, Items.STRIPPED_JUNGLE_WOOD),
        planksFrom(Items.ACACIA_PLANKS, Items.ACACIA_LOG, Items.ACACIA_WOOD, Items.STRIPPED_ACACIA_LOG, Items.STRIPPED_ACACIA_WOOD),
        planksFrom(Items.DARK_OAK_PLANKS, Items.DARK_OAK_LOG, Items.DARK_OAK_WOOD, Items.STRIPPED_DARK_OAK_LOG, Items.STRIPPED_DARK_OAK_WOOD),
        planksFrom(Items.MANGROVE_PLANKS, Items.MANGROVE_LOG, Items.MANGROVE_WOOD, Items.STRIPPED_MANGROVE_LOG, Items.STRIPPED_MANGROVE_WOOD),
        planksFrom(Items.CHERRY_PLANKS, Items.CHERRY_LOG, Items.CHERRY_WOOD, Items.STRIPPED_CHERRY_LOG, Items.STRIPPED_CHERRY_WOOD),
        planksFrom(Items.CRIMSON_PLANKS, Items.CRIMSON_STEM, Items.CRIMSON_HYPHAE, Items.STRIPPED_CRIMSON_STEM, Items.STRIPPED_CRIMSON_HYPHAE),
        planksFrom(Items.WARPED_PLANKS, Items.WARPED_STEM, Items.WARPED_HYPHAE, Items.STRIPPED_WARPED_STEM, Items.STRIPPED_WARPED_HYPHAE))
        .flatMap(m -> m.entrySet().stream()).collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));

    private static Map<Item, Item> planksFrom(Item planks, Item log, Item wood, Item strippedLog, Item strippedWood) {
        return Map.of(log, planks, wood, planks, strippedLog, planks, strippedWood, planks);
    }

    /** True if {@code stack} is a log/stem {@link #planksFromLog} can convert. */
    public static boolean isCraftableLog(ItemStack stack) {
        return LOG_TO_PLANKS.containsKey(stack.getItem());
    }

    /**
     * The 4 planks a single log/stem crafts into (no table needed), or
     * {@link ItemStack#EMPTY} if {@code stack} isn't a mappable log — mirrors the
     * vanilla 1-log → 4-planks recipe per wood type.
     */
    public static ItemStack planksFromLog(ItemStack stack) {
        Item planks = LOG_TO_PLANKS.get(stack.getItem());
        return planks == null ? ItemStack.EMPTY : new ItemStack(planks, 4);
    }

    // ---- Gather candidates -----------------------------------------------

    /**
     * Cheap blocks the mob can break by hand and place straight back down. Kept
     * deliberately small — recovery wants a quick block, not a quarry. Logs are
     * covered separately via {@link BlockTags#LOGS} (so every wood type counts)
     * and double as the crafting feedstock for planks.
     */
    private static final Set<Block> HAND_BREAKABLE = Set.of(
        Blocks.DIRT, Blocks.GRASS_BLOCK, Blocks.COARSE_DIRT, Blocks.PODZOL,
        Blocks.ROOTED_DIRT, Blocks.DIRT_PATH, Blocks.SAND, Blocks.RED_SAND,
        Blocks.GRAVEL, Blocks.CLAY, Blocks.MUD);

    /**
     * Placeable stone-class blocks — only worth targeting when the mob holds a
     * pickaxe (otherwise they drop nothing). See {@link #isEasyBlock}.
     */
    private static final Set<Block> STONE_CLASS = Set.of(
        Blocks.STONE, Blocks.COBBLESTONE, Blocks.DEEPSLATE, Blocks.COBBLED_DEEPSLATE,
        Blocks.ANDESITE, Blocks.DIORITE, Blocks.GRANITE, Blocks.TUFF,
        Blocks.NETHERRACK, Blocks.SANDSTONE, Blocks.RED_SANDSTONE);

    /** Hand-breakable, directly-placeable blocks (dirt/sand/gravel/clay family + any log). */
    public static boolean isHandBreakable(BlockState state) {
        return HAND_BREAKABLE.contains(state.getBlock()) || state.is(BlockTags.LOGS);
    }

    /** Stone-class placeable blocks (need a pickaxe to drop). */
    public static boolean isStoneClass(BlockState state) {
        return STONE_CLASS.contains(state.getBlock());
    }

    /**
     * A soft, <em>non-structural</em> block worth breaking just to clear the way up: tree
     * leaves and replaceable plants (grass/ferns/vines/snow). A recovering mob that climbs
     * into a tree must punch through the foliage rather than stall against it.
     *
     * <p>Deliberately excludes the hand-breakable solids (dirt/sand/cobble/planks): those are
     * the mob's own bridge/stair blocks and real footing — flagging them would make the mob
     * break the very step it just placed (an infinite place-then-rebreak loop). The caller
     * also excludes the protected track separately.</p>
     */
    public static boolean isClearableObstruction(BlockState state) {
        return state.is(BlockTags.LEAVES) || state.is(BlockTags.REPLACEABLE);
    }

    /**
     * Whether {@code state} is worth harvesting for a bridge block: always for
     * hand-breakable blocks, and for stone-class blocks only when the mob holds
     * a pickaxe ({@code hasPickaxe}).
     */
    public static boolean isEasyBlock(BlockState state, boolean hasPickaxe) {
        return isHandBreakable(state) || (hasPickaxe && isStoneClass(state));
    }

    /**
     * The train's own structure — the stone-brick bed and any rail — which
     * recovery must never break (gather) or overwrite (place). Keeps a recovering
     * mob from chewing up the track it's trying to climb back onto.
     */
    public static boolean isProtectedTrackBlock(BlockState state) {
        return state.is(BlockTags.RAILS)
            || state.is(Blocks.STONE_BRICKS)
            || state.is(Blocks.STONE_BRICK_STAIRS)
            || state.is(Blocks.STONE_BRICK_SLAB);
    }

    /**
     * True if {@code state}'s block falls under gravity (sand, gravel, concrete
     * powder, anvils…). Recovery bridges with these by jump-stacking a pillar
     * <em>under</em> the mob rather than building a staircase out into the air,
     * which a falling block can't form.
     */
    public static boolean isGravityBlock(BlockState state) {
        return state.getBlock() instanceof FallingBlock;
    }

    // ---- Staircase math --------------------------------------------------

    /**
     * The next block position to place so the mob climbs one step toward the
     * carriage, or {@code null} if its footing is already level with the
     * carriage's base layer (the final block-high gap is jumped, not bridged).
     *
     * <p>Heuristic "staircase up": the mob stands with feet at {@code foot}
     * (walking surface {@code foot.getY()}); placing a block in the adjacent
     * column toward the carriage at {@code foot.getY()} yields a surface one
     * block higher to step onto. Re-called each tick as the mob climbs, so the
     * placement rises with it. The carriage is moving (~0.1 block/tick at the
     * 2 m/s default), so the caller re-resolves {@code carriageBox} every tick.
     * The caller validates the returned position (replaceable, not inside the
     * carriage box or the protected track, unoccupied) before placing.</p>
     */
    public static BlockPos nextBridgePos(BlockPos foot, AABB carriageBox) {
        int lipY = Mth.floor(carriageBox.minY);
        if (foot.getY() >= lipY) {
            return null;
        }
        return foot.relative(horizontalDirToward(foot, carriageBox));
    }

    /**
     * The horizontal {@link Direction} a mob beside the track should step to get <em>onto</em>
     * {@code box} — i.e. across the carriage's near Z face.
     *
     * <p><b>Always a Z step, never X.</b> This used to pick the dominant axis toward the box centre,
     * which is wrong for a train: carriages are long in X and the line runs along X, so for any mob
     * not near the carriage's X-centre — the common case — {@code |dx| > |dz|} and it returned
     * EAST/WEST, <em>parallel to the rails</em>. Bridging then built a staircase running alongside
     * the track that never got closer to the deck, and because the train slides in +X the chosen
     * direction flipped sign as it passed, so the mob twitched between two cells and appeared to
     * stall on its own stairs. The way aboard is across the near face, which is purely a Z move —
     * the same reasoning {@code approachPoint} and {@code offBedColumn} already use.</p>
     */
    public static Direction horizontalDirToward(BlockPos foot, AABB box) {
        double z = foot.getZ() + 0.5;
        if (z < box.minZ) return Direction.SOUTH;      // outside the −Z face → step +Z toward it
        if (z > box.maxZ) return Direction.NORTH;      // outside the +Z face → step −Z toward it
        // Already within the carriage's Z-span (on the bed): head for the nearer face so the caller
        // still gets a sensible, stable direction rather than an arbitrary one.
        return z - box.minZ <= box.maxZ - z ? Direction.NORTH : Direction.SOUTH;
    }
}
