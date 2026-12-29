package games.brennan.playermob.entity.goal;

import games.brennan.playermob.compat.GameRuleCompat;
import games.brennan.playermob.compat.TrainConfinement;
import games.brennan.playermob.entity.BlockSourcePolicy;
import games.brennan.playermob.entity.EquipmentEvaluator;
import games.brennan.playermob.entity.MiningMath;
import games.brennan.playermob.entity.PlayerMobEntity;
import games.brennan.playermob.entity.ReachPolicy;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The hands and feet of "mine and build a way there": carries out one {@link ReachPolicy} step per
 * tick toward a point — tool swap, a hardness-paced break with the cracking overlay, placing blocks
 * from the backpack, pillaring, jumping. Shared by {@link ReachTargetGoal} (toward a fight target) and
 * {@link CreakingHuntGoal} (toward a Creaking's heart, or a log to break).
 *
 * <p>Every block read and write is in the mob's <b>block frame</b> ({@link TrainConfinement#toBlockFrame}):
 * on a Dungeon-Train carriage the blocks live in the carriage's sub-level, not at the mob's world
 * position. On a train it never digs down — the floor holds the carriage up.</p>
 */
final class ReachDriver {

    /** Added to the mob's Y before flooring to find its leg cell; covers frame jitter (see {@link #step}). */
    private static final double FEET_PROBE = 0.2;
    /** Swing the arm this often while mining, so the break reads as deliberate. */
    private static final int SWING_INTERVAL = 5;
    /** Ticks between placing blocks, so building reads as deliberate rather than instant. */
    private static final int PLACE_INTERVAL = 6;
    /** How far (squared) off its column's centre a mob may be and still jump-stack straight up. */
    private static final double PILLAR_CENTRE_SQR = 0.2 * 0.2;

    private final PlayerMobEntity mob;
    private final double speed;

    private int placeCooldown;
    private BlockPos breakPos;
    private int breakTicks;
    private int breakTotal;
    private BlockPos pillarColumn;
    /** Shell blocks above this block-frame Y may be mined (roof route); MAX_VALUE = never. */
    private int shellAboveFeet = Integer.MAX_VALUE;

    ReachDriver(PlayerMobEntity mob, double speed) {
        this.mob = mob;
        this.speed = speed;
    }

    /** Forget any half-done break or pillar (goal start/stop). */
    void reset() {
        shellAboveFeet = Integer.MAX_VALUE;
        clearBreak();
        pillarColumn = null;
        placeCooldown = 0;
    }

    /** The cell currently being broken, or {@code null}. */
    BlockPos breakPos() {
        return breakPos;
    }

    /** The cell the mob's legs are in, in its block frame. */
    BlockPos feet(ServerLevel level) {
        Vec3 me = frame(mob.position());
        // Leg cell: the cell just above the feet, or the one over it when the feet are inside a partial
        // floor block (a slab deck). Chosen by collision rather than by rounding the Y, because on a moving
        // carriage the frame conversion jitters the Y by more than a slab's height tolerance, which flipped
        // the cell between two rows tick to tick (placing a tread, then mining it as a wall).
        BlockPos feet = BlockPos.containing(me.x, me.y + FEET_PROBE, me.z);
        return cells(level).solid(feet) ? feet.above() : feet;
    }

    /**
     * One tick toward {@code dest} (the destination's feet point, in the block frame). Returns the step
     * taken; {@code null} while mid-pillar or mid-air (no new step was planned this tick).
     */
    ReachPolicy.Step step(ServerLevel level, Vec3 dest) {
        if (placeCooldown > 0) placeCooldown--;

        // Mid-pillar: keep jumping and filling the column under us until it's done.
        if (pillarColumn != null) {
            tickPillar(level);
            return null;
        }
        // Mid-air (dropping into the hole it just dug, or off a step): wait to land before re-planning.
        if (!mob.onGround() && !mob.isInWater()) {
            return null;
        }

        Vec3 me = frame(mob.position());
        BlockPos feet = feet(level);
        ReachPolicy.Step step = ReachPolicy.next(feet, me.x, me.y, me.z, dest.x, dest.y, dest.z,
            cells(level), BlockSourcePolicy.hasPlaceableBlock(mob.getInventory()),
            /* canDigDown */ !TrainConfinement.isConfined(mob));
        // Standing on a carpet (or anything as thin) the leg cell reads one too high and a pillar block
        // could only go in at a height a jump never reaches: clear it first.
        BlockPos underfoot = BlockPos.containing(me.x, me.y, me.z);
        boolean clearThinFloor = step.kind() == ReachPolicy.Kind.PILLAR
            && isThinFloor(level, underfoot) && cells(level).mineable(underfoot);
        // A pressure plate, torch or button in the leg cell has no collision but can't be built over:
        // every pillar block would be refused. Break it first.
        if (step.kind() == ReachPolicy.Kind.PILLAR && !clearThinFloor
                && !level.getBlockState(feet).canBeReplaced() && cells(level).mineable(feet)) {
            underfoot = feet;
            clearThinFloor = true;
        }
        if (step.kind() != ReachPolicy.Kind.MINE && !clearThinFloor) {
            clearBreak();
        }

        switch (step.kind()) {
            case MINE -> mine(level, step.cell());
            case PILLAR -> {
                if (clearThinFloor) {
                    mine(level, underfoot);
                    break;
                }
                // Centre on the column first: half over the next cell, the head catches the ceiling beside
                // a one-wide shaft and the jump never leaves the ground.
                double ox = me.x - (feet.getX() + 0.5);
                double oz = me.z - (feet.getZ() + 0.5);
                if (ox * ox + oz * oz > PILLAR_CENTRE_SQR) {
                    moveToward(feet);
                    break;
                }
                holdStill();
                // Look down before leaving the ground: the top of a jump is too short to turn the head in.
                if (aimAt(level, feet) && mob.onGround()) {
                    pillarColumn = feet;
                    mob.getNavigation().stop();
                    mob.getJumpControl().jump();
                }
            }
            case PLACE -> {
                holdStill();
                if (aimAt(level, step.cell()) && placeCooldown == 0 && placeBlock(level, step.cell())) {
                    placeCooldown = PLACE_INTERVAL;
                }
            }
            case STEP_UP -> {
                moveToward(step.cell().above());
                if (mob.onGround()) mob.getJumpControl().jump();
            }
            case WALK -> moveToward(step.cell());
            case STUCK, IN_REACH -> holdStill();
        }
        return step;
    }

    /** Entities a block can't be put on top of; dropped items and XP orbs just get pushed out, as for a player. */
    private static boolean blocksPlacing(net.minecraft.world.entity.Entity e) {
        return !(e instanceof net.minecraft.world.entity.item.ItemEntity)
            && !(e instanceof net.minecraft.world.entity.ExperienceOrb)
            && !e.isSpectator();
    }

    /** A block with collision no taller than a quarter block (carpets, snow layers, pressure plates). */
    private static boolean isThinFloor(ServerLevel level, BlockPos pos) {
        var shape = level.getBlockState(pos).getCollisionShape(level, pos);
        return !shape.isEmpty() && shape.max(net.minecraft.core.Direction.Axis.Y) <= 0.25;
    }

    /** Jump-stack: at the apex of the jump, fill the cell we just left so we land on it. */
    private void tickPillar(ServerLevel level) {
        holdStill();
        Vec3 me = frame(mob.position());
        double dx = me.x - (pillarColumn.getX() + 0.5);
        double dz = me.z - (pillarColumn.getZ() + 0.5);
        if (dx * dx + dz * dz > 0.6 * 0.6 || (mob.onGround() && me.y < pillarColumn.getY() + 0.5)) {
            debug("pillar abandoned col={} me=({},{},{}) drift={} onGround={}", pillarColumn,
                String.format("%.2f", me.x), String.format("%.2f", me.y), String.format("%.2f", me.z),
                String.format("%.2f", Math.sqrt(dx * dx + dz * dz)), mob.onGround());
            pillarColumn = null;                   // shoved off the column, or landed without placing
            return;
        }
        if (aimAt(level, pillarColumn) && me.y >= pillarColumn.getY() + 1.0 && mob.getDeltaMovement().y <= 0.0) {
            boolean placed = placeBlock(level, pillarColumn);
            if (!placed) {
                debug("pillar place refused col={} state={} entities={}", pillarColumn,
                    level.getBlockState(pillarColumn).getBlock(),
                    level.getEntities(mob, new AABB(TrainConfinement.fromBlockFrame(mob, Vec3.atLowerCornerOf(pillarColumn)),
                        TrainConfinement.fromBlockFrame(mob, Vec3.atLowerCornerOf(pillarColumn)).add(1, 1, 1)),
                        ReachDriver::blocksPlacing).stream().map(e -> e.getType().toString()).toList());
            }
            pillarColumn = null;                   // placed or not, the next tick re-plans
        }
    }

    /**
     * Break {@code pos} (block frame) over a realistic, tool-scaled time, then put its drops in the
     * backpack. Call every tick while standing in reach; returns {@code true} on the tick it breaks.
     */
    boolean mine(ServerLevel level, BlockPos pos) {
        if (!games.brennan.playermob.compat.PlayerMobContainerHooks.mayBreak(mob, level, pos)) {
            clearBreak();
            return false;   // a container an add-on keeps it out of: never broken
        }
        holdStill();
        lookAtCell(pos);
        BlockState state = level.getBlockState(pos);
        if (!pos.equals(breakPos)) {
            clearBreak();
            breakPos = pos;
            mob.equipBetterToolFor(state);
            breakTotal = MiningMath.breakTicks(state, level, pos, mob.getMainHandItem());
        }
        if (breakTicks % SWING_INTERVAL == 0) {
            mob.swing(InteractionHand.MAIN_HAND);
        }
        breakTicks++;
        level.destroyBlockProgress(mob.getId(), pos, Math.min(9, (int) (breakTicks / (double) breakTotal * 10.0)));
        if (breakTicks < breakTotal) {
            return false;
        }
        boolean broke = false;
        if (GameRuleCompat.mobGriefing(level)) {
            ItemStack tool = mob.getMainHandItem();
            for (ItemStack drop : Block.getDrops(state, level, pos, level.getBlockEntity(pos), mob, tool)) {
                ItemStack leftover = EquipmentEvaluator.addToContainer(mob.getInventory(), drop);
                if (!leftover.isEmpty()) mob.dropAtLocation(leftover);
            }
            // Sound at the mob's world position: on a carriage the block's own effects play at its
            // far-off sub-level coordinates, where nobody hears them.
            level.playSound(null, mob.blockPosition(), state.getSoundType().getBreakSound(),
                SoundSource.BLOCKS, 1.0F, 0.85F + mob.getRandom().nextFloat() * 0.1F);
            broke = level.destroyBlock(pos, /* dropBlock */ false, mob);
        }
        clearBreak();
        return broke;
    }

    /**
     * Put a backpack block at {@code pos} if the cell is free: replaceable, not the track, and with no
     * entity in it (never entomb the target, or anything else). Re-checks {@code mobGriefing}.
     */
    private boolean placeBlock(ServerLevel level, BlockPos pos) {
        if (!GameRuleCompat.mobGriefing(level)) return false;
        int slot = BlockSourcePolicy.firstPlaceableSlot(mob.getInventory());
        if (slot < 0) return false;
        BlockState existing = level.getBlockState(pos);
        if (!existing.canBeReplaced() || BlockSourcePolicy.isProtectedTrackBlock(existing)) return false;
        Vec3 lo = TrainConfinement.fromBlockFrame(mob, Vec3.atLowerCornerOf(pos));
        if (!level.getEntities(mob, new AABB(lo, lo.add(1.0, 1.0, 1.0)), ReachDriver::blocksPlacing).isEmpty()) return false;

        ItemStack stack = mob.getInventory().getItem(slot);
        BlockState state = ((BlockItem) stack.getItem()).getBlock().defaultBlockState();
        level.setBlock(pos, state, Block.UPDATE_ALL);
        stack.shrink(1);
        if (stack.isEmpty()) mob.getInventory().setItem(slot, ItemStack.EMPTY);
        mob.swing(InteractionHand.MAIN_HAND);
        mob.placementAim().placed("reach " + pos.toShortString());
        level.playSound(null, mob.blockPosition(), state.getSoundType().getPlaceSound(),
            SoundSource.BLOCKS, 1.0F, 0.9F + mob.getRandom().nextFloat() * 0.1F);
        return true;
    }

    /** {@link ReachPolicy.Cells} over the live level, in the block frame. */
    ReachPolicy.Cells cells(ServerLevel level) {
        return new ReachPolicy.Cells() {
            @Override
            public boolean solid(BlockPos pos) {
                return !level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
            }

            @Override
            public boolean mineable(BlockPos pos) {
                BlockState state = level.getBlockState(pos);
                if (ReachPolicy.isMineable(state, state.getDestroySpeed(level, pos),
                        state.hasBlockEntity(), ownsCorrectTool(state))) {
                    return true;
                }
                // The roof route may break a carriage's stone-brick shell, but only overhead of the mob
                // (its ceiling and roof) — never level with or below its feet, where the track bed is.
                return shellAboveFeet != Integer.MAX_VALUE && pos.getY() > shellAboveFeet
                    && !state.is(net.minecraft.tags.BlockTags.RAILS)
                    && BlockSourcePolicy.isProtectedTrackBlock(state)
                    && ReachPolicy.isMineable(net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),
                        state.getDestroySpeed(level, pos), state.hasBlockEntity(), true);
            }
        };
    }

    /**
     * Let {@link #cells} count the carriage's stone-brick shell as mineable above block-frame height
     * {@code y} (exclusive), for going over a carriage roof. {@link Integer#MAX_VALUE} (the default)
     * keeps every shell block protected.
     */
    void allowShellAbove(int y) {
        shellAboveFeet = y;
    }

    /** True if the mob holds or carries a tool that harvests {@code state}. */
    boolean ownsCorrectTool(BlockState state) {
        if (mob.getMainHandItem().isCorrectToolForDrops(state)) return true;
        var inv = mob.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (inv.getItem(i).isCorrectToolForDrops(state)) return true;
        }
        return false;
    }

    /** Walk to the centre of {@code cell} (a block-frame cell). */
    void moveToward(BlockPos cell) {
        Vec3 w = TrainConfinement.fromBlockFrame(mob, Vec3.atBottomCenterOf(cell));
        mob.getNavigation().stop();
        mob.getMoveControl().setWantedPosition(w.x, w.y, w.z, speed);
    }

    /**
     * Stop walking (keep falling/jumping) so it stays on the column it's building or mining from. On a
     * carriage the horizontal motion is left alone: the train carries the mob, and zeroing it would fight
     * that carry.
     */
    void holdStill() {
        mob.getNavigation().stop();
        mob.getMoveControl().setWantedPosition(mob.getX(), mob.getY(), mob.getZ(), 0.0);
        if (!TrainConfinement.isConfined(mob)) {
            Vec3 dm = mob.getDeltaMovement();
            mob.setDeltaMovement(0.0, dm.y, 0.0);
        }
    }

    void lookAtCell(BlockPos cell) {
        Vec3 w = TrainConfinement.fromBlockFrame(mob, Vec3.atCenterOf(cell));
        mob.getLookControl().setLookAt(w.x, w.y, w.z);
    }

    /** Look where a block is about to go in; {@code true} once it may. */
    private boolean aimAt(ServerLevel level, BlockPos cell) {
        return mob.placementAim().aimAtCell(cell, pos -> !level.getBlockState(pos).canBeReplaced(),
            local -> TrainConfinement.fromBlockFrame(mob, local));
    }

    void clearBreak() {
        if (breakPos != null) {
            mob.level().destroyBlockProgress(mob.getId(), breakPos, -1);
        }
        breakPos = null;
        breakTicks = 0;
        breakTotal = 0;
    }

    private Vec3 frame(Vec3 world) {
        return TrainConfinement.toBlockFrame(mob, world);
    }

    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();

    private void debug(String fmt, Object... args) {
        if (games.brennan.playermob.PlayerMobConfig.debugSpawnLog()) {
            LOGGER.info("[ReachDriver " + mob.getName().getString() + "] " + fmt, args);
        }
    }
}
