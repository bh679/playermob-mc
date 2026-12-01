package games.brennan.playermob.entity.goal;

import games.brennan.playermob.PlayerMobConfig;
import games.brennan.playermob.compat.GameRuleCompat;
import games.brennan.playermob.compat.TrainConfinement;
import games.brennan.playermob.entity.CreakingHuntPolicy;
import games.brennan.playermob.entity.CreakingHuntPolicy.Action;
import games.brennan.playermob.entity.CreakingHuntPolicy.Tier;
import games.brennan.playermob.entity.CreakingSense;
import games.brennan.playermob.entity.PlayerMobEntity;
import games.brennan.playermob.entity.Reaction;
import games.brennan.playermob.entity.ReachPolicy;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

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

    /**
     * Look for a Creaking on every this-many {@code canUse} calls while idle (a block scan is not free).
     * A counter, not {@code tickCount %}: the selector only calls {@code canUse} on alternate ticks
     * offset by entity id, so a tick-modulo gate would never open for half the mobs.
     */
    private static final int SCAN_INTERVAL = 5;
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
    /** Farthest (blocks, in the mob's frame) a heart can be and still be hunted. */
    private static final double MAX_HEART_DIST = 40.0;
    /** After a hunt ends without a kill, leave the Creaking to fight-or-flight for this long (10 s). */
    private static final int GIVE_UP_COOLDOWN = 200;

    /** Game time until which each mob's hunting is paused after giving up. Server thread only. */
    private static final Map<Entity, Long> PAUSED_UNTIL = new WeakHashMap<>();

    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();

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
    private int scanCountdown;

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

    /**
     * Whether {@code mob} would go after {@code threat}'s heart rather than run from it right now: it's
     * a Creaking, the feature is on, the mob is quick enough, and it hasn't just given up. Lets
     * {@link FleeFromCategoryGoal} (same priority, and running goals only yield to a higher one) stand
     * aside for the hunt.
     */
    public static boolean wouldHunt(PlayerMobEntity mob, Entity threat) {
        return CreakingSense.isCreaking(threat) && mayHunt(mob)
            && TrainConfinement.sharesBlockFrame(mob, threat);
    }

    /** The mob-only half of {@link #wouldHunt}: feature on, quick enough, not paused. Cheap. */
    private static boolean mayHunt(PlayerMobEntity mob) {
        return PlayerMobConfig.creakingHunt()
            // Only a mob aggressive enough to take a Creaking on (CreakingPassGoal handles the rest).
            && CreakingHuntPolicy.stanceFor(mob.fightFlight()) == CreakingHuntPolicy.Stance.ENGAGE
            && mob.level() instanceof ServerLevel level && GameRuleCompat.mobGriefing(level)
            && CreakingHuntPolicy.tierFor(mob.reactionSpeed()) != Tier.FIGHT_OR_FLEE
            && level.getGameTime() >= PAUSED_UNTIL.getOrDefault(mob, 0L);
    }

    @Override
    public boolean canUse() {
        if (--scanCountdown > 0 || mob.isRecovering()) return false;
        scanCountdown = SCAN_INTERVAL;
        if (!mayHunt(mob)) return false;   // before any entity query: slow mobs pay nothing
        LivingEntity target = mob.getTarget();
        if (target != null && !CreakingSense.isCreaking(target)) return false;   // busy with a real fight
        Entity found = CreakingSense.isCreaking(target) ? target : threateningCreaking();
        if (found == null) return false;
        if (!TrainConfinement.sharesBlockFrame(mob, found)) {
            trace("skip: Creaking not in this mob's block frame");
            return false;
        }

        creaking = found;
        tier = CreakingHuntPolicy.tierFor(mob.reactionSpeed());
        heart = null;
        heartLooked = false;
        writtenOff.clear();
        if (!(mob.level() instanceof ServerLevel level)) return false;
        replan(level);
        if (action == Action.GIVE_UP) {
            trace("skip: nothing to do tier={} home={} heart={} eye={}", tier,
                CreakingSense.homePos(creaking), heart, BlockPos.containing(eyeFrame()));
            // Nothing it can do about this one from here: let fight-or-flight have it for a while.
            PAUSED_UNTIL.put(mob, level.getGameTime() + GIVE_UP_COOLDOWN);
            return false;
        }
        trace("start tier={} heart={} action={} goal={}", tier, heart, action, goal);
        return true;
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
        boolean killed = creaking == null || !creaking.isAlive() || creaking.isRemoved();
        trace("stop killed={} action={} ticks={}", killed, action, runTicks);
        if (!killed) {
            PAUSED_UNTIL.put(mob, mob.level().getGameTime() + GIVE_UP_COOLDOWN);
        }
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
        // Keep chipping at the block already started on while it's still there and in sight; switching
        // to a slightly nearer one every re-plan throws the half-done break away.
        if (visibleHeart == null && action == Action.MINE_LOG && goal != null && log != null && !log.equals(goal)
                && !writtenOff.contains(goal) && stillWood(level, goal) && CreakingSense.canSee(level, mob, eye, goal)) {
            log = goal;
        }
        Action next = CreakingHuntPolicy.choose(tier, heart != null, visibleHeart != null, log != null);
        BlockPos nextGoal = switch (next) {
            case MINE_HEART -> visibleHeart;
            case DIG_TO_HEART -> heart;
            case MINE_LOG -> log;
            case GIVE_UP -> null;
        };
        if (nextGoal == null || !nextGoal.equals(goal)) {
            if (action != next || nextGoal != null) trace("plan {} goal={}", next, nextGoal);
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
        if (home == null || !isLoadedHeart(level, home)) {
            home = CreakingSense.scanForHeart(level, BlockPos.containing(frame(creaking.position())), HEART_SCAN_RADIUS);
        }
        // A heart from another frame (a Creaking that fell off its carriage still points into the
        // carriage's plot) is somewhere else entirely: only a heart near the mob, in its frame, counts.
        if (home != null && isLoadedHeart(level, home)
                && Vec3.atCenterOf(home).distanceToSqr(frame(mob.position())) <= MAX_HEART_DIST * MAX_HEART_DIST) {
            heart = home;
        }
    }

    /** A heart and the nearest pale oak log in clear sight around the mob (either may be null). */
    private record Nearby(BlockPos heart, BlockPos log) {}

    /** One pass over the blocks around the mob: hearts in sight, and logs it hasn't written off. */
    private Nearby scanNearby(ServerLevel level, Vec3 eye) {
        BlockPos centre = BlockPos.containing(eye);
        int r = CreakingHuntPolicy.LOG_SEARCH_RADIUS;
        BlockPos min = centre.offset(-r, -r, -r);
        BlockPos max = centre.offset(r, r, r);
        List<BlockPos> logs = new ArrayList<>();
        List<BlockPos> leaves = new ArrayList<>();
        List<BlockPos> hearts = new ArrayList<>();
        CreakingSense.forLoaded(level, min, max, (p, state) -> {
            if (CreakingSense.isHeart(state)) {
                hearts.add(p.immutable());
            } else if (!writtenOff.contains(p) && CreakingSense.isHeartHolder(state)) {
                logs.add(p.immutable());
            } else if (!writtenOff.contains(p) && CreakingSense.isHidingLeaves(level, p, state)) {
                leaves.add(p.immutable());
            }
        });
        for (BlockPos h : hearts) {
            if (CreakingSense.canSee(level, mob, eye, h)) {
                return new Nearby(h, null);
            }
        }
        // Wood first; failing that, the pale oak leaves wrapped round it, to uncover more wood.
        BlockPos log = nearestVisible(level, eye, logs);
        return new Nearby(null, log != null ? log : nearestVisible(level, eye, leaves));
    }

    private BlockPos nearestVisible(ServerLevel level, Vec3 eye, List<BlockPos> cells) {
        cells.sort(Comparator.comparingDouble(p -> Vec3.atCenterOf(p).distanceToSqr(eye)));
        int checks = 0;
        for (BlockPos p : cells) {
            if (checks++ >= MAX_SIGHT_CHECKS) break;
            if (CreakingSense.canSee(level, mob, eye, p)) return p;
        }
        return null;
    }

    /**
     * The nearest Creaking in sight that is a threat here: one the mob would flee from, or one going
     * after someone (the mob, or a player it's with). A Creaking just standing in its garden is left alone.
     */
    private Entity threateningCreaking() {
        AABB box = mob.getBoundingBox().inflate(CreakingHuntPolicy.ENGAGE_RANGE);
        Entity best = null;
        double bestDist = Double.MAX_VALUE;
        for (Entity e : mob.level().getEntities(mob, box, CreakingSense::isCreaking)) {
            double d = e.distanceToSqr(mob);
            if (e.isAlive() && d < bestDist && isThreat(e) && mob.hasLineOfSight(e)) {
                best = e;
                bestDist = d;
            }
        }
        return best;
    }

    private boolean isThreat(Entity creaking) {
        if (creaking instanceof LivingEntity living && mob.reactionToward(living) == Reaction.FLEE) return true;
        if (mob.getLastHurtByMob() == creaking) return true;
        return creaking instanceof Mob m && m.getTarget() != null && m.getTarget().isAlive()
            && m.getTarget().distanceToSqr(mob) <= CreakingHuntPolicy.ENGAGE_RANGE * CreakingHuntPolicy.ENGAGE_RANGE;
    }

    // ---- Acting -----------------------------------------------------------

    /** Walk up to a block in sight and mine it. Never digs through anything else (the searcher's rule). */
    private void tickMineVisible(ServerLevel level) {
        if (inMineReach(goal)) {
            if (driver.mine(level, goal)) {
                trace("broke {} at {}", action == Action.MINE_HEART ? "heart" : "wood", goal);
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
            if (blocker == null) {
                if (driver.mine(level, goal)) goal = null;
                return;
            }
            // Never the floor it stands on when that holds a carriage up, nor anything it can't break.
            boolean floor = TrainConfinement.isConfined(mob) && blocker.getY() < driver.feet(level).getY();
            if (!floor && driver.cells(level).mineable(blocker)) {
                driver.mine(level, blocker);
                return;
            }
        }
        // Head for the floor beside the heart, not the heart's own cell: a heart up in a wall would
        // otherwise read as "pillar up to it", and with no blocks to pillar with that is stuck. Once
        // close, the heart is in mining reach from the floor.
        double floorY = Math.min(goal.getY(), frame(mob.position()).y);
        ReachPolicy.Step step = driver.step(level, new Vec3(goal.getX() + 0.5, floorY, goal.getZ() + 0.5));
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

    private boolean stillWood(ServerLevel level, BlockPos pos) {
        var state = level.getBlockState(pos);
        return CreakingSense.isHeartHolder(state) || CreakingSense.isPaleLeaves(state);
    }

    private static boolean isLoadedHeart(ServerLevel level, BlockPos pos) {
        return CreakingSense.areaLoaded(level, pos, pos) && CreakingSense.isHeart(level.getBlockState(pos));
    }

    /** Debug trace, gated on {@code debugSpawnLog} like the other goals' traces. */
    private void trace(String fmt, Object... args) {
        if (PlayerMobConfig.debugSpawnLog()) {
            Object[] all = new Object[args.length + 1];
            all[0] = mob.getName().getString();
            System.arraycopy(args, 0, all, 1, args.length);
            LOGGER.info("[CreakingHunt {}] " + fmt, all);
        }
    }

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
