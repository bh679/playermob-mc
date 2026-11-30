package games.brennan.playermob.entity.goal;

import com.mojang.logging.LogUtils;
import games.brennan.playermob.PlayerMobConfig;
import games.brennan.playermob.compat.GameRuleCompat;
import games.brennan.playermob.compat.TrainConfinement;
import games.brennan.playermob.entity.BlockSourcePolicy;
import games.brennan.playermob.entity.EquipmentEvaluator;
import games.brennan.playermob.entity.MeleeSpacing;
import games.brennan.playermob.entity.MiningMath;
import games.brennan.playermob.entity.PlayerMobEntity;
import games.brennan.playermob.entity.ReachPolicy;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import org.slf4j.Logger;

import java.util.EnumSet;

/**
 * Mid-fight, when the target is out of reach — up a pillar, on a roof, sealed in a hole — mine and
 * build a way to it the way a player would: pillar up, lay a staircase, tunnel through walls, dig
 * down. {@link ReachPolicy} picks each step; this goal carries it out (tool swap, a hardness-paced
 * break with the cracking overlay, placing blocks from the backpack, jumping).
 *
 * <p><b>When.</b> Only once the fight has <em>stalled</em>: the mob has a live target, isn't in melee
 * reach, and hasn't closed the distance for {@link #STALL_TICKS} — and, off a train, the pathfinder
 * confirms there is no way there. An echo that can still shoot (a ranged weapon with ammo and line
 * of sight) keeps shooting instead. Gated on {@code combatReach} and {@code mobGriefing}.</p>
 *
 * <p><b>Priority 1</b>, above the priority-2 attack goal, for the same reason
 * {@link FlintAndSteelIgniteGoal} sits there: the trigger fires mid-fight while the attack goal
 * already holds MOVE, and only a strictly higher-priority goal can preempt a running one. Its
 * {@code canUse} is narrow (stalled + unreachable), so ordinary fights never see it.</p>
 *
 * <p><b>Block frame.</b> All block reads and writes go through {@link TrainConfinement#toBlockFrame}:
 * on a Dungeon-Train carriage the blocks live in the carriage's sub-level, not at the mob's world
 * position (the same reason the train dig reflex is frame-aware). On a train it never digs down —
 * the floor holds the carriage — and only chases targets on its own carriage group.</p>
 */
public final class ReachTargetGoal extends Goal implements DescribableGoal {

    /** Ticks without getting closer (while out of reach) before the mob starts mining/building. 2 s. */
    private static final int STALL_TICKS = 40;
    /** Getting this much closer counts as progress for the stall timer. */
    private static final double PROGRESS = 0.5;
    /** Only targets this close (blocks) are worth digging toward. */
    private static final double MAX_RANGE = 16.0;
    /** Hard cap on one reach attempt (30 s); the stall timer must fire again before the next. */
    private static final int MAX_TICKS = 600;
    /** Give up after this many consecutive ticks with no possible step (no blocks / unbreakable). */
    private static final int STUCK_GIVE_UP = 40;
    /** Re-ask the pathfinder (off a train) this often while running: a path opening up ends the dig. */
    private static final int PATH_RECHECK_TICKS = 20;

    private static final Logger LOGGER = LogUtils.getLogger();

    private final PlayerMobEntity mob;
    private final ReachDriver driver;

    // Stall tracking (fed from canUse while the goal is idle).
    private LivingEntity watched;
    private double bestDist = Double.MAX_VALUE;
    private int lastProgressTick;

    // Running state.
    private int runTicks;
    private int stuckTicks;
    private ReachPolicy.Kind phase = ReachPolicy.Kind.WALK;
    private BlockPos lastMineCell;

    public ReachTargetGoal(PlayerMobEntity mob, double speed) {
        this.mob = mob;
        this.driver = new ReachDriver(mob, speed);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
    }

    @Override
    public String objective() {
        return "Reaching";
    }

    @Override
    public String subObjective() {
        String what = switch (phase) {
            case MINE -> "mining";
            case PILLAR -> "pillaring";
            case PLACE, STEP_UP -> "building";
            default -> "moving";
        };
        LivingEntity target = mob.getTarget();
        return target != null ? what + " → " + target.getName().getString() : what;
    }

    @Override
    public boolean canUse() {
        LivingEntity target = mob.getTarget();
        if (!enabled() || target == null || !target.isAlive() || mob.isRecovering()
                || !TrainConfinement.sharesBlockFrame(mob, target)) {
            resetStall(null);
            return false;
        }
        if (target != watched) {
            resetStall(target);
        }
        Vec3 me = frame(mob.position());
        Vec3 them = frame(target.position());
        double dist = me.distanceTo(them);
        if (dist > MAX_RANGE || ReachPolicy.inReach(them.x - me.x, them.y - me.y, them.z - me.z)
                || canSwingAt(target)) {
            resetStall(target);
            return false;
        }
        if (dist < bestDist - PROGRESS) {
            bestDist = dist;
            lastProgressTick = mob.tickCount;
            return false;
        }
        if (mob.tickCount - lastProgressTick < STALL_TICKS || !mob.onGround()) {
            return false;
        }
        boolean shoot = canStillShoot(target);
        boolean path = !shoot && pathReaches(target);
        trace("stalled dist={} shoot={} pathReaches={}", String.format("%.1f", dist), shoot, path);
        if (shoot || path) {
            resetStall(target);
            return false;
        }
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        LivingEntity target = mob.getTarget();
        if (!enabled() || target == null || !target.isAlive() || target != watched
                || runTicks >= MAX_TICKS || stuckTicks >= STUCK_GIVE_UP
                || !TrainConfinement.sharesBlockFrame(mob, target)) {
            return false;
        }
        if (runTicks > 0 && runTicks % PATH_RECHECK_TICKS == 0 && (canStillShoot(target) || pathReaches(target))) {
            return false;
        }
        return phase != ReachPolicy.Kind.IN_REACH && !canSwingAt(target);
    }

    /**
     * True if a melee swing would land right now: in a player's reach and in sight. A mob holding its
     * fighting distance ({@link MeleeSpacing}) stands still beyond {@link ReachPolicy#MELEE_RANGE}, which
     * would otherwise read as stalled out of reach and start block-work mid-fight.
     */
    private boolean canSwingAt(LivingEntity target) {
        return MeleeSpacing.inSwingReach(MeleeSpacing.reach(mob, target)) && mob.getSensing().hasLineOfSight(target);
    }

    @Override
    public void start() {
        runTicks = 0;
        stuckTicks = 0;
        phase = ReachPolicy.Kind.WALK;
        lastMineCell = null;
        driver.reset();
        mob.getNavigation().stop();
    }

    @Override
    public void stop() {
        driver.reset();
        phase = ReachPolicy.Kind.WALK;
        resetStall(mob.getTarget());
        mob.equipBestMeleeInHand();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        LivingEntity target = mob.getTarget();
        if (target == null || !(mob.level() instanceof ServerLevel level)) {
            return;
        }
        runTicks++;
        mob.getLookControl().setLookAt(target, 30.0F, 30.0F);

        ReachPolicy.Step step = driver.step(level, frame(target.position()));
        if (step == null) {
            return;   // mid-pillar or mid-air: nothing re-planned this tick
        }
        if (step.kind() != phase || (step.kind() == ReachPolicy.Kind.MINE && !step.cell().equals(lastMineCell))) {
            trace("step {} cell={} feet={}", step.kind(), step.cell(), driver.feet(level));
        }
        phase = step.kind();
        lastMineCell = step.kind() == ReachPolicy.Kind.MINE ? step.cell() : null;
        stuckTicks = step.kind() == ReachPolicy.Kind.STUCK ? stuckTicks + 1 : 0;
    }

    // ---- Helpers ---------------------------------------------------------

    /** An echo with a loaded ranged weapon that can see its target fights from where it stands. */
    private boolean canStillShoot(LivingEntity target) {
        ItemStack ranged = mob.bestRangedWeaponStack();
        return !ranged.isEmpty() && mob.hasRangedAmmo(ranged) && mob.hasLineOfSight(target);
    }

    /**
     * Off a train, whether the pathfinder has a route that actually arrives. On a train the carriage's
     * sub-level paths can't answer this for a riding target, so the stall alone decides.
     */
    private boolean pathReaches(LivingEntity target) {
        if (TrainConfinement.isConfined(mob)) return false;
        Path path = mob.getNavigation().createPath(target, 0);
        return path != null && path.canReach();
    }

    /** Debug trace, gated on {@code debugSpawnLog} like the other goals' traces. */
    private void trace(String fmt, Object... args) {
        if (PlayerMobConfig.debugSpawnLog()) {
            Object[] all = new Object[args.length + 1];
            all[0] = mob.getName().getString();
            System.arraycopy(args, 0, all, 1, args.length);
            LOGGER.info("[ReachTarget {}] " + fmt, all);
        }
    }

    private boolean enabled() {
        return PlayerMobConfig.combatReach()
            && mob.level() instanceof ServerLevel level && mobGriefing(level);
    }

    private static boolean mobGriefing(ServerLevel level) {
        return GameRuleCompat.mobGriefing(level);
    }

    private Vec3 frame(Vec3 world) {
        return TrainConfinement.toBlockFrame(mob, world);
    }

    private void resetStall(LivingEntity target) {
        watched = target;
        bestDist = Double.MAX_VALUE;
        lastProgressTick = mob.tickCount;
    }

}
