package games.brennan.playermob.entity;

import com.mojang.logging.LogUtils;
import games.brennan.playermob.compat.RegistryCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What a PlayerMob can sense about a Creaking and its heart, with no compile dependency on the mod
 * that adds them (VanillaBackport on 1.21.1, vanilla from 1.21.4 — both use the {@code minecraft}
 * namespace): the Creaking by entity id, the heart by block id, the logs by
 * {@code #minecraft:pale_oak_logs} (vanilla's tag from 1.21.4; VanillaBackport ships the same one).
 *
 * <p>All positions here are in the caller's <b>block frame</b> (see
 * {@link games.brennan.playermob.compat.TrainConfinement#toBlockFrame}): on a Dungeon-Train carriage the
 * heart and its logs live in the carriage's sub-level, so sight lines are traced there too.</p>
 */
public final class CreakingSense {

    private static final Logger LOGGER = LogUtils.getLogger();

    // Ids compared as strings so this compiles across ResourceLocation (≤1.21) and Identifier (26.x).
    private static final String CREAKING = "minecraft:creaking";
    private static final String HEART = "minecraft:creaking_heart";
    private static final String PALE_LEAVES = "minecraft:pale_oak_leaves";
    private static final TagKey<Block> HEART_HOLDERS =
        TagKey.create(Registries.BLOCK, RegistryCompat.id("minecraft", "pale_oak_logs"));

    /** Per Creaking class, its public {@code getHomePos()} — empty if it has none. */
    private static final Map<Class<?>, Optional<Method>> HOME_POS = new ConcurrentHashMap<>();

    private CreakingSense() {
    }

    public static boolean isCreaking(Entity entity) {
        return entity != null && CREAKING.equals(String.valueOf(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType())));
    }

    public static boolean isHeart(BlockState state) {
        return HEART.equals(String.valueOf(BuiltInRegistries.BLOCK.getKey(state.getBlock())));
    }

    /** Pale oak leaves — what wraps the wood of a pale oak (and a carriage's Creaking room). */
    public static boolean isPaleLeaves(BlockState state) {
        return PALE_LEAVES.equals(String.valueOf(BuiltInRegistries.BLOCK.getKey(state.getBlock())));
    }

    /** Pale oak leaves touching a pale oak log or a heart: foliage that may be hiding the heart. */
    public static boolean isHidingLeaves(Level level, BlockPos pos, BlockState state) {
        if (!isPaleLeaves(state)) return false;
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
            BlockPos np = pos.relative(d);
            if (!areaLoaded(level, np, np)) continue;
            BlockState n = level.getBlockState(np);
            if (isHeartHolder(n) || isHeart(n)) return true;
        }
        return false;
    }

    /** A pale oak log (or wood) — what a heart hides in. */
    public static boolean isHeartHolder(BlockState state) {
        return state.is(HEART_HOLDERS);
    }

    /**
     * Where {@code creaking}'s heart is, in the Creaking's own block coordinates (a carriage heart's
     * sub-level position), or {@code null} if it isn't heart-bound or the heart is gone. Read from the
     * Creaking's {@code getHomePos()}; when that can't be reached the caller scans instead.
     */
    public static BlockPos homePos(Entity creaking) {
        Optional<Method> getter = HOME_POS.computeIfAbsent(creaking.getClass(), CreakingSense::findHomePos);
        if (getter.isEmpty()) return null;
        try {
            Object pos = getter.get().invoke(creaking);
            if (pos instanceof BlockPos bp) return bp;
            if (pos instanceof Optional<?> opt && opt.orElse(null) instanceof BlockPos bp) return bp;
            return null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOGGER.warn("PlayerMob: could not read a Creaking's heart position ({}); scanning instead", e.toString());
            HOME_POS.put(creaking.getClass(), Optional.empty());
            return null;
        }
    }

    private static Optional<Method> findHomePos(Class<?> type) {
        try {
            return Optional.of(type.getMethod("getHomePos"));
        } catch (NoSuchMethodException e) {
            LOGGER.info("PlayerMob: {} has no getHomePos(); finding Creaking hearts by scanning", type.getName());
            return Optional.empty();
        }
    }

    /**
     * True if every chunk the box {@code [min, max]} touches is already loaded. Scans check this first,
     * so they never make the server load (or generate) a chunk mid-tick — the 57 s stall of PMOB #237.
     */
    public static boolean areaLoaded(Level level, BlockPos min, BlockPos max) {
        for (int cx = SectionPos.blockToSectionCoord(min.getX()); cx <= SectionPos.blockToSectionCoord(max.getX()); cx++) {
            for (int cz = SectionPos.blockToSectionCoord(min.getZ()); cz <= SectionPos.blockToSectionCoord(max.getZ()); cz++) {
                if (level.getChunkSource().getChunkNow(cx, cz) == null) return false;
            }
        }
        return true;
    }

    /**
     * Visit every block in {@code [min, max]} whose chunk is already loaded; unloaded chunks are skipped,
     * never loaded. A carriage's plot only has chunks where the carriage is, so a box around a mob on a
     * train routinely pokes into chunks that don't exist.
     */
    public static void forLoaded(Level level, BlockPos min, BlockPos max,
                                 java.util.function.BiConsumer<BlockPos, BlockState> visit) {
        for (int cx = SectionPos.blockToSectionCoord(min.getX()); cx <= SectionPos.blockToSectionCoord(max.getX()); cx++) {
            for (int cz = SectionPos.blockToSectionCoord(min.getZ()); cz <= SectionPos.blockToSectionCoord(max.getZ()); cz++) {
                if (level.getChunkSource().getChunkNow(cx, cz) == null) continue;
                int x0 = Math.max(min.getX(), SectionPos.sectionToBlockCoord(cx));
                int x1 = Math.min(max.getX(), SectionPos.sectionToBlockCoord(cx) + 15);
                int z0 = Math.max(min.getZ(), SectionPos.sectionToBlockCoord(cz));
                int z1 = Math.min(max.getZ(), SectionPos.sectionToBlockCoord(cz) + 15);
                for (BlockPos p : BlockPos.betweenClosed(x0, min.getY(), z0, x1, max.getY(), z1)) {
                    visit.accept(p, level.getBlockState(p));
                }
            }
        }
    }

    /** The nearest heart block within {@code radius} of {@code centre}, or {@code null}. Loaded chunks only. */
    public static BlockPos scanForHeart(Level level, BlockPos centre, int radius) {
        BlockPos min = centre.offset(-radius, -radius, -radius);
        BlockPos max = centre.offset(radius, radius, radius);
        BlockPos[] best = {null};
        double[] bestDist = {Double.MAX_VALUE};
        forLoaded(level, min, max, (p, state) -> {
            if (isHeart(state)) {
                double d = p.distSqr(centre);
                if (d < bestDist[0]) {
                    bestDist[0] = d;
                    best[0] = p.immutable();
                }
            }
        });
        return best[0];
    }

    /**
     * The first solid block on the sight line from {@code eye} to the centre of {@code cell}, or
     * {@code null} if nothing is in the way (the cell itself doesn't count as in the way). A line through
     * an unloaded chunk is never traced: it answers {@code cell}, i.e. not in sight.
     */
    public static BlockPos firstBlocker(Level level, Entity viewer, Vec3 eye, BlockPos cell) {
        BlockPos from = BlockPos.containing(eye);
        BlockPos lo = new BlockPos(Math.min(from.getX(), cell.getX()), 0, Math.min(from.getZ(), cell.getZ()));
        BlockPos hi = new BlockPos(Math.max(from.getX(), cell.getX()), 0, Math.max(from.getZ(), cell.getZ()));
        if (!areaLoaded(level, lo, hi)) return cell;   // can't trace it without loading a chunk: not in sight
        BlockHitResult hit = level.clip(new ClipContext(eye, Vec3.atCenterOf(cell),
            ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, viewer));
        if (hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(cell)) return null;
        return hit.getBlockPos();
    }

    /** True if {@code cell} is in clear sight from {@code eye}. */
    public static boolean canSee(Level level, Entity viewer, Vec3 eye, BlockPos cell) {
        return firstBlocker(level, viewer, eye, cell) == null;
    }
}
