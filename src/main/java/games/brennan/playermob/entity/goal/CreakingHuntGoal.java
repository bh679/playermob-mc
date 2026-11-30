package games.brennan.playermob.entity.goal;

import games.brennan.playermob.PlayerMobConfig;
import games.brennan.playermob.compat.GameRuleCompat;
import games.brennan.playermob.compat.TrainConfinement;
import games.brennan.playermob.entity.CreakingHuntPolicy;
import games.brennan.playermob.entity.CreakingHuntPolicy.Action;
import games.brennan.playermob.entity.CreakingHuntPolicy.Tier;
import games.brennan.playermob.entity.CreakingSense;
import games.brennan.playermob.entity.PlayerMobEntity;
import games.brennan.playermob.entity.ReachPolicy;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Kill a Creaking the only way it dies: break its heart. How cleverly is the mob's reaction speed
 * ({@link CreakingHuntPolicy}): a middling mob breaks the pale oak logs it can see until the heart turns
 * up, a quick one goes straight for the heart and digs to it, a slow one never runs this goal and just
 * fights or flees as before.
 *
 * <p><b>Priority 1</b>, registered ahead of {@link FleeFromCategoryGoal}: it has to preempt the
 * priority-2 attack goal, which would otherwise swing at an invulnerable Creaking forever. It only runs
 * while the mob isn't busy with some other target.</p>
 *
 * <p><b>Block frame.</b> Every block read, sight line and break goes through
 * {@link TrainConfinement#toBlockFrame}, so a heart stamped into a Dungeon-Train carriage is hunted in the
 * carriage's sub-level, where it actually is. Gated on {@code creakingHunt} and {@code mobGriefing}.</p>
 */
public final class CreakingHuntGoal extends Goal implements DescribableGoal {

    /** Re-check for a Creaking this often while idle (a block scan is not free). */
    private static final int SCAN_INTERVAL = 10;
    /** Re-pick the block to go for this often while running. */
    private static final int REPLAN_INTERVAL = 10;
    /** Ticks spent failing to get a chosen log in reach before writing it off. */
    private static final int LOG_PATIENCE = 100;
    /** Consecutive "no possible step" ticks digging to the heart before giving up. */
    private static final int STUCK_GIVE_UP = 40;
    /** How far around the Creaking to look for its heart when it can't say where that is. */
    private static final int HEART_SCAN_RADIUS = 12;
    /** Most visible-log sight lines traced per re-plan. */
    private static final int MAX_SIGHT_CHECKS = 16;

    private final PlayerMobEntity mob;
    private final double speed;
    private final ReachDriver driver;

    private Entity creaking;
    private Tier tier = Tier.FIGHT_OR_FLEE;
    private BlockPos heart;
    private boolean heartLooked;
    private Action action = Action.GIVE_UP;
    private BlockPos goal;
    private int goalTicks;
    private int runTicks;
    private int stuckTicks;
    private final Set<BlockPos> writtenOff = new HashSet<>();

    public CreakingHuntGoal(PlayerMobEntity mob, double speed) {
        this.mob = mob;
        this.speed = speed;
        this.driver = new ReachDriver(mob, speed);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
    }

    @Override
    public String objective() {
        return tier == Tier.GO_FOR_HEART ? "Going for the heart" : "Searching for the heart";
    }

    @Override
    public String subObjective() {
        return switch (action) {
            case MINE_HEART -> "breaking the heart";
            case DIG_TO_HEART -> "digging";
            case MINE_LOG -> "breaking logs";
            case GIVE_UP -> null;
        };
    }

    @Override
    public boolean canUse() {
        if (mob.tickCount % SCAN_INTERVAL != 0 || !enabled() || mob.isRecovering()) return false;
        Tier t = CreakingHuntPolicy.tierFor(mob.reactionSpeed());
        if (t == Tier.FIGHT_OR_FLEE) return false;
        LivingEntity target = mob.getTarget();
        if (target != null && !CreakingSense.isCreaking(target)) return false;   // busy with a real fight
        Entity found = CreakingSense.isCreaking(target) ? target : nearestCreaking();
        if (found == null || !TrainConfinement.sharesBlockFrame(mob, found)) return false;

        creaking = found;
        tier = t;
        heart = null;
        heartLooked = false;
        writtenOff.clear();
        if (!(mob.level() instanceof ServerLevel level)) return false;
        replan(level);
        return action != Action.GIVE_UP;
    }

    @Override
    public boolean canContinueToUse() {
        return enabled() && creaking != null && creaking.isAlive() && !creaking.isRemoved()
            && runTicks < CreakingHuntPolicy.MAX_TICKS && stuckTicks < STUCK_GIVE_UP
            && action != Action.GIVE_UP
            && TrainConfinement.sharesBlockFrame(mob, creaking);
    }

    @Override
    public void start() {
        runTicks = 0;
        stuckTicks = 0;
        goalTicks = 0;
        driver.reset();
        mob.getNavigation().stop();
    }

    @Override
    public void stop() {
        driver.reset();
        creaking = null;
        goal = null;
        action = Action.GIVE_UP;
        mob.getNavigation().stop();
        mob.equipBestMeleeInHand();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        if (!(mob.level() instanceof ServerLevel level)) return;
        runTicks++;
        goalTicks++;
        // Re-plan on a timer, or the moment the current block is gone.
        if (runTicks % REPLAN_INTERVAL == 0 || goal == null || level.getBlockState(goal).isAir()) {
            replan(level);
        }
        if (goal == null) return;

        switch (action) {
            case MINE_HEART, MINE_LOG -> tickMineVisible(level);
            case DIG_TO_HEART -> tickDigToHeart(level);
            case GIVE_UP -> driver.holdStill();
        }
    }

    // ---- Planning ---------------------------------------------------------

    private void replan(ServerLevel level) {
        Vec3 eye = eyeFrame();
        if (tier == Tier.GO_FOR_HEART) {
            locateHeart(level);
        }
        BlockPos visibleHeart = heart != null && CreakingSense.canSee(level, mob, eye, heart) ? heart : null;
        BlockPos log = null;
        if (visibleHeart == null) {
            Nearby nearby = scanNearby(level, eye);
            // A searcher only knows where the heart is once it sees it.
            visibleHeart = nearby.heart();
            log = visibleHeart == null ? nearby.log() : null;
        }
        Action next = CreakingHuntPolicy.choose(tier, heart != null, visibleHeart != null, log != null);
        BlockPos nextGoal = switch (next) {
            case MINE_HEART -> visibleHeart;
            case DIG_TO_HEART -> heart;
            case MINE_LOG -> log;
            case GIVE_UP -> null;
        };
        if (nextGoal == null || !nextGoal.equals(goal)) {
            goalTicks = 0;
            driver.clearBreak();
        }
        action = next;
        goal = nextGoal;
    }

    /** High tier: where the heart is, asked of the Creaking once and checked it's still a heart. */
    private void locateHeart(ServerLevel level) {
        if (heart != null && CreakingSense.isHeart(level.getBlockState(heart))) return;
        heart = null;
        if (heartLooked) return;
        heartLooked = true;
        BlockPos home = CreakingSense.homePos(creaking);
        if (home == null) {
            home = CreakingSense.scanForHeart(level, BlockPos.containing(frame(creaking.position())), HEART_SCAN_RADIUS);
        }
        if (home != null && CreakingSense.isHeart(level.getBlockState(home)) && TrainConfinement.allowsTarget(mob, home)) {
            heart = home;
        }
    }

    /** A heart and the nearest pale oak log in clear sight around the mob (either may be null). */
    private record Nearby(BlockPos heart, BlockPos log) {}

    /** One pass over the blocks around the mob: hearts in sight, and logs it hasn't written off. */
    private Nearby scanNearby(ServerLevel level, Vec3 eye) {
        BlockPos centre = BlockPos.containing(eye);
        int r = CreakingHuntPolicy.LOG_SEARCH_RADIUS;
        List<BlockPos> logs = new ArrayList<>();
        List<BlockPos> hearts = new ArrayList<>();
        for (BlockPos p : BlockPos.betweenClosed(centre.offset(-r, -r, -r), centre.offset(r, r, r))) {
            var state = level.getBlockState(p);
            if (CreakingSense.isHeart(state)) {
                hearts.add(p.immutable());
            } else if (!writtenOff.contains(p) && CreakingSense.isHeartHolder(state)) {
                logs.add(p.immutable());
            }
        }
        for (BlockPos h : hearts) {
            if (TrainConfinement.allowsTarget(mob, h) && CreakingSense.canSee(level, mob, eye, h)) {
                return new Nearby(h, null);
            }
        }
        logs.sort(Comparator.comparingDouble(p -> Vec3.atCenterOf(p).distanceToSqr(eye)));
        int checks = 0;
        for (BlockPos p : logs) {
            if (checks++ >= MAX_SIGHT_CHECKS) break;
            if (TrainConfinement.allowsTarget(mob, p) && CreakingSense.canSee(level, mob, eye, p)) {
                return new Nearby(null, p);
            }
        }
        return new Nearby(null, null);
    }

    private Entity nearestCreaking() {
        AABB box = mob.getBoundingBox().inflate(CreakingHuntPolicy.ENGAGE_RANGE);
        Entity best = null;
        double bestDist = Double.MAX_VALUE;
        for (Entity e : mob.level().getEntities(mob, box, CreakingSense::isCreaking)) {
            double d = e.distanceToSqr(mob);
            if (e.isAlive() && d < bestDist && mob.hasLineOfSight(e)) {
                best = e;
                bestDist = d;
            }
        }
        return best;
    }

    // ---- Acting -----------------------------------------------------------

    /** Walk up to a block in sight and mine it. Never digs through anything else (the searcher's rule). */
    private void tickMineVisible(ServerLevel level) {
        if (inMineReach(goal)) {
            if (driver.mine(level, goal)) {
                goal = null;   // broken: re-plan next tick
            }
            return;
        }
        driver.lookAtCell(goal);
        walkToward(goal);
        if (goalTicks > LOG_PATIENCE) {
            writtenOff.add(goal);   // can't get to it (up a tree, across a gap): look for another
            goal = null;
        }
    }

    /** High tier: make for the heart, mining whatever is between it and the mob. */
    private void tickDigToHeart(ServerLevel level) {
        if (inMineReach(goal)) {
            BlockPos blocker = CreakingSense.firstBlocker(level, mob, eyeFrame(), goal);
            BlockPos target = blocker != null && driver.cells(level).mineable(blocker) ? blocker : goal;
            if (driver.mine(level, target) && target.equals(goal)) {
                goal = null;
            }
            return;
        }
        ReachPolicy.Step step = driver.step(level, Vec3.atBottomCenterOf(goal));
        if (step != null) {
            stuckTicks = step.kind() == ReachPolicy.Kind.STUCK ? stuckTicks + 1 : 0;
        }
    }

    private void walkToward(BlockPos cell) {
        if (TrainConfinement.isConfined(mob)) {
            driver.moveToward(cell);   // carriage blocks aren't where the pathfinder looks
        } else {
            Vec3 w = TrainConfinement.fromBlockFrame(mob, Vec3.atBottomCenterOf(cell));
            mob.getNavigation().moveTo(w.x, w.y, w.z, speed);
        }
    }

    // ---- Helpers ----------------------------------------------------------

    private boolean inMineReach(BlockPos cell) {
        return eyeFrame().distanceTo(Vec3.atCenterOf(cell)) <= CreakingHuntPolicy.MINE_REACH;
    }

    private boolean enabled() {
        return PlayerMobConfig.creakingHunt()
            && mob.level() instanceof ServerLevel level && GameRuleCompat.mobGriefing(level);
    }

    private Vec3 eyeFrame() {
        return frame(mob.getEyePosition());
    }

    private Vec3 frame(Vec3 world) {
        return TrainConfinement.toBlockFrame(mob, world);
    }
}
