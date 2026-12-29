package games.brennan.playermob.entity;

import games.brennan.playermob.compat.TrainConfinement;
import games.brennan.playermob.compat.TrainEnvironment.GroupBox;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.Vec3;

import java.util.function.Predicate;

//? if >=1.21.1 {
import net.minecraft.world.level.pathfinder.PathType;
//?} else {
/*import net.minecraft.world.level.pathfinder.BlockPathTypes;
*///?}

/**
 * Ground that hurts whoever stands on or in it: fire, magma, lit campfires, berry bushes, wither
 * roses, pointed dripstone, powder snow. A mob goes round it when it can, runs across when it
 * can't, and never stays on it.
 *
 * <p>Which blocks hurt is Minecraft's own call: the route search already labels every step, and
 * this reads those labels instead of keeping a list of blocks.</p>
 *
 * <ul>
 *   <li><b>Going round.</b> A hurtful step costs {@link #COST}, so any safe way round within that
 *       many blocks wins, and a crossing is as short as it can be.</li>
 *   <li><b>Running across.</b> While it travels over hurtful ground the mob sprints.</li>
 *   <li><b>Stepping off.</b> A mob that stops on hurtful ground is moved off by
 *       {@code LeaveHurtfulGroundGoal}.</li>
 * </ul>
 *
 * <p>Ground that can't hurt this mob doesn't count: fire, magma and campfires with fire
 * resistance, magma with Frost Walker.</p>
 *
 * <p>One per mob. Every block is read in the mob's block frame
 * ({@link TrainConfinement#toBlockFrame}), so it works on a moving carriage.</p>
 */
public final class HurtfulGround {

    /** What standing in a cell does to a mob. */
    public enum Ground {
        /** Somewhere to stand, unharmed. */
        SAFE,
        /** Burns: fire, magma, a lit campfire. Fire resistance stops it. */
        FIRE,
        /** Hurts some other way: thorns, wither, spikes, frost. */
        OTHER,
        /** Nothing to stand on, or no room to stand in. */
        NO_FOOTING
    }

    /**
     * What one hurtful step costs a route, in blocks of safe walking. Vanilla charges 16 for fire
     * and nothing for a wither rose, and 8 more for each step beside a fire. Going round one
     * campfire in a room passes two or three such steps, so at 16 walking over it came out about
     * as cheap as going round. Still not a wall: a route with no way round crosses.
     */
    public static final float COST = 48.0F;
    /** Moving less than this in a tick, against the floor, is standing still. */
    static final double STILL_STEP = 0.03;
    /** Ticks of standing still on hurtful ground before the mob is moved off. */
    static final int STILL_TICKS = 3;
    /** How far the mob looks for safe floor to step to, in blocks. */
    static final int REACH = 2;
    /** A mob on a moving train sinks into its floor by up to 0.1, so its feet are read this much higher. */
    private static final double FEET_LIFT = 0.2;
    private static final int COST_CHECK_TICKS = 20;

    // The route search's labels for ground that hurts. Their names differ between versions.
    //? if >=26 {
    /*private static final PathType FLOOR = PathType.WALKABLE, BURNS = PathType.FIRE,
        BESIDE_BURNS = PathType.FIRE_IN_NEIGHBOR, STINGS = PathType.DAMAGING,
        BESIDE_STINGS = PathType.DAMAGING_IN_NEIGHBOR, WITHERS = PathType.DAMAGE_CAUTIOUS,
        FREEZES = PathType.POWDER_SNOW;
    *///?}
    //? if <26 && >=1.21.1 {
    private static final PathType FLOOR = PathType.WALKABLE, BURNS = PathType.DAMAGE_FIRE,
        BESIDE_BURNS = PathType.DANGER_FIRE, STINGS = PathType.DAMAGE_OTHER,
        BESIDE_STINGS = PathType.DANGER_OTHER, WITHERS = PathType.DAMAGE_CAUTIOUS,
        FREEZES = PathType.POWDER_SNOW;
    //?}
    //? if <1.21.1 {
    /*private static final BlockPathTypes FLOOR = BlockPathTypes.WALKABLE, BURNS = BlockPathTypes.DAMAGE_FIRE,
        BESIDE_BURNS = BlockPathTypes.DANGER_FIRE, STINGS = BlockPathTypes.DAMAGE_OTHER,
        BESIDE_STINGS = BlockPathTypes.DANGER_OTHER, WITHERS = BlockPathTypes.DAMAGE_CAUTIOUS,
        FREEZES = BlockPathTypes.POWDER_SNOW;
    *///?}

    private final PlayerMobEntity mob;
    /** The immunity the route costs were last set for, or {@code null} before the first time. */
    private Boolean costedFireProof;
    private Vec3 lastFramePos;
    private int stillTicks;
    private boolean onIt;
    /** Whether the sprint the mob has now was started here. */
    private boolean hurrying;

    HurtfulGround(PlayerMobEntity mob) {
        this.mob = mob;
    }

    // ---- Rules ------------------------------------------------------------

    /** Whether {@code ground} hurts a mob that is, or isn't, safe from fire. */
    public static boolean hurts(Ground ground, boolean fireProof) {
        return ground == Ground.OTHER || (ground == Ground.FIRE && !fireProof);
    }

    /** What a route pays to step on {@code ground}. */
    public static float cost(Ground ground, boolean fireProof) {
        return hurts(ground, fireProof) ? COST : 0.0F;
    }

    /** One more tick on hurtful ground: the new count of ticks spent standing still on it. */
    static int stillTicks(int soFar, boolean onHurtful, double stepX, double stepZ) {
        boolean still = stepX * stepX + stepZ * stepZ < STILL_STEP * STILL_STEP;
        return onHurtful && still ? soFar + 1 : 0;
    }

    /**
     * The closest cell to {@code feet} that {@code safe} accepts, within {@link #REACH} blocks
     * sideways and one block up or down, or {@code null} if there is none. Among cells equally
     * close, the one on the mob's own level wins.
     */
    public static BlockPos nearestSafe(Vec3 feet, Predicate<BlockPos> safe) {
        BlockPos origin = BlockPos.containing(feet);
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        for (int dx = -REACH; dx <= REACH; dx++) {
            for (int dz = -REACH; dz <= REACH; dz++) {
                for (int dy = -1; dy <= 1; dy++) {
                    BlockPos cell = origin.offset(dx, dy, dz);
                    double offX = cell.getX() + 0.5 - feet.x;
                    double offZ = cell.getZ() + 0.5 - feet.z;
                    double score = offX * offX + offZ * offZ + Math.abs(dy) * 0.5;
                    if (score < bestScore && safe.test(cell)) {
                        best = cell;
                        bestScore = score;
                    }
                }
            }
        }
        return best;
    }

    // ---- The mob ----------------------------------------------------------

    /** Once a server tick, after the goals ran. */
    void tick() {
        if (costedFireProof == null || mob.tickCount % COST_CHECK_TICKS == 0) {
            priceRoutes(fireProof());
        }
        Vec3 framePos = TrainConfinement.toBlockFrame(mob, mob.position());
        Vec3 step = lastFramePos == null ? Vec3.ZERO : framePos.subtract(lastFramePos);
        lastFramePos = framePos;
        onIt = hurtsAt(feetCell(framePos));
        stillTicks = stillTicks(stillTicks, onIt, step.x, step.z);
        hurry(onIt && !mob.getNavigation().isDone());
    }

    /** Whether the mob is on ground that hurts it. */
    public boolean onIt() {
        return onIt;
    }

    /** Whether the mob has stopped on ground that hurts it. */
    public boolean stoppedOnIt() {
        return stillTicks >= STILL_TICKS;
    }

    /**
     * The nearest safe floor the mob can step to, as a cell in its block frame, or {@code null}.
     * On a train only floor of its own carriage group counts.
     *
     * @param tried cells already tried and not reached
     */
    public BlockPos nearestSafeCell(Predicate<BlockPos> tried) {
        Vec3 framePos = TrainConfinement.toBlockFrame(mob, mob.position());
        GroupBox box = mob.mayLeaveTrain() ? null : TrainConfinement.groupBox(mob);
        return nearestSafe(framePos.add(0.0, FEET_LIFT, 0.0),
            cell -> !tried.test(cell) && groundAt(cell) == Ground.SAFE && aboard(box, cell));
    }

    /** The middle of a block-frame cell's floor, in world space. */
    public Vec3 worldCentre(BlockPos cell) {
        return TrainConfinement.fromBlockFrame(mob, Vec3.atBottomCenterOf(cell));
    }

    private boolean aboard(GroupBox box, BlockPos cell) {
        if (box == null) {
            return true;
        }
        Vec3 world = worldCentre(cell);
        return world.x >= box.minX() && world.x <= box.maxX()
            && world.z >= box.minZ() && world.z <= box.maxZ() && world.y >= box.minY() - 0.5;
    }

    private void hurry(boolean crossing) {
        if (crossing && !mob.isSprinting()) {
            mob.setSprinting(true);
            hurrying = true;
        } else if (!crossing && hurrying) {
            mob.setSprinting(false);
            hurrying = false;
        }
    }

    private boolean fireProof() {
        return mob.fireImmune() || mob.hasEffect(MobEffects.FIRE_RESISTANCE);
    }

    /** Magma is the one fire that Frost Walker also stops. */
    private boolean magmaProof() {
        //? if >=1.21.1 {
        return mob.level() instanceof ServerLevel level
            && EnchantmentHelper.isImmuneToDamage(level, mob, mob.damageSources().hotFloor());
        //?} else {
        /*return EnchantmentHelper.hasFrostWalker(mob);
        *///?}
    }

    private BlockPos feetCell(Vec3 framePos) {
        return BlockPos.containing(framePos.x, framePos.y + FEET_LIFT, framePos.z);
    }

    private boolean hurtsAt(BlockPos cell) {
        Ground ground = groundAt(cell);
        if (!hurts(ground, fireProof())) {
            return false;
        }
        boolean onlyMagma = ground == Ground.FIRE && mob.level().getBlockState(cell).isAir()
            && mob.level().getBlockState(cell.below()).is(Blocks.MAGMA_BLOCK);
        return !(onlyMagma && magmaProof());
    }

    private Ground groundAt(BlockPos cell) {
        //? if >=1.21.1 {
        var type = WalkNodeEvaluator.getPathTypeStatic(mob, cell);
        //?} else {
        /*var type = WalkNodeEvaluator.getBlockPathTypeStatic(mob.level(), cell.mutable());
        *///?}
        if (type == FLOOR || type == BESIDE_BURNS || type == BESIDE_STINGS) {
            return Ground.SAFE;
        }
        if (type == BURNS) {
            return Ground.FIRE;
        }
        return type == STINGS || type == WITHERS || type == FREEZES ? Ground.OTHER : Ground.NO_FOOTING;
    }

    // ---- Routes -----------------------------------------------------------

    private void priceRoutes(boolean fireProof) {
        if (costedFireProof != null && costedFireProof == fireProof) {
            return;
        }
        costedFireProof = fireProof;
        mob.setPathfindingMalus(BURNS, cost(Ground.FIRE, fireProof));
        // Beside a fire: vanilla's own cost, or nothing for a mob fire can't hurt.
        mob.setPathfindingMalus(BESIDE_BURNS, fireProof ? 0.0F : BESIDE_BURNS.getMalus());
        mob.setPathfindingMalus(STINGS, cost(Ground.OTHER, fireProof));
        mob.setPathfindingMalus(WITHERS, cost(Ground.OTHER, fireProof));
        mob.setPathfindingMalus(FREEZES, cost(Ground.OTHER, fireProof));
    }

    /**
     * Drops the steps a mob can't take from a route search's choices: a cactus hurts like a berry
     * bush, but it is solid, so there is no walking through it at any price.
     *
     * @return how many of {@code steps} are left, packed at the front
     */
    static int withoutSolidHazards(net.minecraft.world.entity.Mob mob, Node[] steps, int count) {
        int kept = 0;
        for (int i = 0; i < count; i++) {
            Node step = steps[i];
            if (step.type == STINGS && isSolid(mob, new BlockPos(step.x, step.y, step.z))) {
                continue;
            }
            steps[kept++] = step;
        }
        return kept;
    }

    private static boolean isSolid(net.minecraft.world.entity.Mob mob, BlockPos pos) {
        return !mob.level().getBlockState(pos).getCollisionShape(mob.level(), pos).isEmpty();
    }
}
