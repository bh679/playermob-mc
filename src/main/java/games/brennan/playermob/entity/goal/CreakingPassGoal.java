package games.brennan.playermob.entity.goal;

import com.mojang.logging.LogUtils;
import games.brennan.playermob.PlayerMobConfig;
import games.brennan.playermob.compat.GameRuleCompat;
import games.brennan.playermob.compat.TrainConfinement;
import games.brennan.playermob.entity.BlockSourcePolicy;
import games.brennan.playermob.entity.CreakingHuntPolicy;
import games.brennan.playermob.entity.CreakingHuntPolicy.Stance;
import games.brennan.playermob.entity.CreakingSense;
import games.brennan.playermob.entity.PlayerMobEntity;
import games.brennan.playermob.entity.ReachPolicy;
import games.brennan.playermob.entity.ReactionChannel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

import java.util.EnumSet;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Getting past a Creaking on a Dungeon Train without fighting it — what a PlayerMob that isn't
 * aggressive enough to {@link CreakingHuntGoal take it on} does ({@link CreakingHuntPolicy#stanceFor}):
 * <ul>
 *   <li><b>Run past</b> (Fight/Flight 3–5): sprint through its room into the next carriage.</li>
 *   <li><b>Avoid</b> (0–2): back off into the carriage before its room and hide, watching it. Slip past
 *       only when the way through stays well clear of it ({@link CreakingHuntPolicy#routeClear}). If no
 *       opening comes and the mob is handy at building ({@link CreakingHuntPolicy#mayGoOverTop}) and
 *       carries enough blocks to tower with, go over the top instead: dig up through the ceiling, pillar onto the roof, walk it past the
 *       Creaking's room and break back in through the roof.</li>
 * </ul>
 *
 * <p>Train only, and only for a Creaking ahead of the mob in its march direction (or in its own room).
 * Off a train an unaggressive mob just flees or fights as it always has. <b>Priority 1</b>, ahead of the
 * hunt and flee goals; {@link FleeFromCategoryGoal} stands aside for it via {@link #wouldPass}. All block
 * work is in the carriage's block frame and goes through the shared {@link ReachDriver}.</p>
 */
public final class CreakingPassGoal extends Goal implements DescribableGoal {

    private enum Phase { RUN, HIDE, CLIMB, ROOF, DROP }

    private static final int SCAN_INTERVAL = 5;
    /** Sprint speed through the Creaking's room. */
    private static final double RUN_SPEED = 1.3;
    /** Re-issue the run/retreat path this often. */
    private static final int REPATH_TICKS = 10;
    /** An avoiding mob closer than this to the Creaking mid-run turns back to hide. */
    private static final double ABORT_DIST = 2.5;
    /** An avoiding mob closer than this backs further off before hiding. */
    private static final double HIDE_DIST = 6.0;
    /** Longest an avoiding mob spends backing out of the Creaking's room before hiding where it is (5 s). */
    private static final int RETREAT_TICKS = 100;
    /** How long an avoiding mob waits for an opening before going over the top (10 s). */
    private static final int WAIT_TICKS = 200;
    /** Give up a run that hasn't got past in this long (15 s). */
    private static final int RUN_TICKS = 300;
    /** Give up the roof route after this long (45 s). */
    private static final int ROOF_TICKS = 900;
    /** Give up hiding after this long (60 s); it re-evaluates afresh after the pause. */
    private static final int HIDE_TICKS = 1200;
    /** Consecutive "no possible step" ticks on the roof route before giving up. */
    private static final int STUCK_GIVE_UP = 40;
    /** How far past the Creaking (blocks, along the march) the clear-route check looks. */
    private static final double ROOF_PAST = 7.0;
    /** How far into the room after the Creaking's the roof walk goes before dropping in. */
    private static final double DROP_INSET = 3.0;
    /** How far down from the roof a drop-in looks for the room's floor. */
    private static final int DROP_SCAN = 6;
    /** How far (blocks) around its hiding spot it looks for a column with a roof to climb onto. */
    private static final int CLIMB_SEARCH = 3;
    /** Roof walk aims this far above its feet, so a one-block rise reads as a step up. */
    private static final double ROOF_STEP_AIM = 1.2;
    /** How long the goal stands aside at a group boundary so the gap goal can leap it. */
    private static final int BOUNDARY_PAUSE = 100;
    /** Ticks without getting higher (climbing) or further along (on the roof) before giving up. */
    private static final int NO_PROGRESS_TICKS = 100;
    /** After a pass ends without getting by, leave the Creaking to fight-or-flight for this long. */
    private static final int GIVE_UP_COOLDOWN = 200;

    private static final Map<Entity, Long> PAUSED_UNTIL = new WeakHashMap<>();
    private static final Logger LOGGER = LogUtils.getLogger();

    private final PlayerMobEntity mob;
    private final ReachDriver driver;

    private Entity creaking;
    private Stance stance = Stance.ENGAGE;
    private Phase phase = Phase.RUN;
    private int dir;
    private int scanCountdown;
    private int phaseTicks;
    private int stuckTicks;
    private int retreatTicks;
    private double bestProgress;
    private int sinceProgress;
    private boolean roofTried;
    private boolean passed;
    private Integer roofY;
    private BlockPos dropColumn;
    private Double pastWallX;
    private BlockPos climbColumn;
    private BlockPos climbTarget;
    private double climbFloorY;
    private ReachPolicy.Kind lastStep;
    private BlockPos lastCell;

    public CreakingPassGoal(PlayerMobEntity mob) {
        this.mob = mob;
        this.driver = new ReachDriver(mob, 1.0);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
    }

    @Override
    public String objective() {
        return switch (phase) {
            case RUN -> "Running past the Creaking";
            case HIDE -> "Hiding from the Creaking";
            case CLIMB, ROOF, DROP -> "Going over the top";
        };
    }

    @Override
    public String subObjective() {
        return switch (phase) {
            case HIDE -> "waiting for a way past";
            case CLIMB -> "climbing";
            case ROOF -> "on the roof";
            case DROP -> "dropping in";
            case RUN -> null;
        };
    }

    // ---- When -------------------------------------------------------------

    /**
     * Whether {@code mob} would rather get past {@code creaking} than deal with it: it's a Creaking
     * ahead of the mob on its train, and the mob isn't aggressive enough to take it on. Lets
     * {@link FleeFromCategoryGoal} stand aside for it.
     */
    public static boolean wouldPass(PlayerMobEntity mob, Entity creaking) {
        return CreakingSense.isCreaking(creaking) && mayPass(mob) && isAhead(mob, creaking);
    }

    private static boolean mayPass(PlayerMobEntity mob) {
        return PlayerMobConfig.creakingHunt()
            && CreakingHuntPolicy.stanceFor(mob.fightFlight()) != Stance.ENGAGE
            && TrainConfinement.isConfined(mob)
            && mob.effectiveTrainMarchDir() != 0
            && mob.level().getGameTime() >= PAUSED_UNTIL.getOrDefault(mob, 0L)
            && aboard(mob);
    }

    /**
     * Whether the mob is really in the carriage: in the air, or standing on one of its blocks. A mob that
     * slipped out beside the train still counts as riding it, but stands on the world, with nothing of the
     * carriage under or over it; hiding there does nothing, and getting back aboard is the recovery goal's job.
     */
    private static boolean aboard(PlayerMobEntity mob) {
        if (!mob.onGround()) return true;
        Vec3 me = TrainConfinement.toBlockFrame(mob, mob.position());
        BlockPos under = BlockPos.containing(me.x, me.y - 0.2, me.z);
        if (!CreakingSense.areaLoaded(mob.level(), under, under)) return false;
        return !mob.level().getBlockState(under).getCollisionShape(mob.level(), under).isEmpty();
    }

    /** In the mob's frame, in its own room or a room ahead along its march, and near enough to matter. */
    private static boolean isAhead(PlayerMobEntity mob, Entity creaking) {
        if (!creaking.isAlive() || !TrainConfinement.sharesBlockFrame(mob, creaking)) return false;
        if (creaking.distanceToSqr(mob) > CreakingHuntPolicy.ENGAGE_RANGE * CreakingHuntPolicy.ENGAGE_RANGE) {
            return false;
        }
        int mine = TrainConfinement.carriageIndex(mob);
        int theirs = TrainConfinement.carriageIndex(creaking);
        if (mine == TrainConfinement.NO_CARRIAGE || theirs == TrainConfinement.NO_CARRIAGE) return false;
        return (theirs - mine) * mob.effectiveTrainMarchDir() >= 0;
    }

    @Override
    public boolean canUse() {
        if (--scanCountdown > 0 || mob.isRecovering()) return false;
        scanCountdown = SCAN_INTERVAL;
        if (!mayPass(mob)) return false;
        Entity found = nearestAhead();
        if (found == null) return false;
        creaking = found;
        stance = CreakingHuntPolicy.stanceFor(mob.fightFlight());
        dir = mob.effectiveTrainMarchDir();
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        if (passed || creaking == null || !creaking.isAlive() || creaking.isRemoved()) return false;
        if (!PlayerMobConfig.creakingHunt() || !TrainConfinement.isConfined(mob)) return false;
        if (phase == Phase.HIDE && !aboard(mob)) return false;   // slipped out of the carriage
        if (!TrainConfinement.sharesBlockFrame(mob, creaking)) return false;
        return switch (phase) {
            case RUN -> phaseTicks < RUN_TICKS;
            case HIDE -> phaseTicks < HIDE_TICKS;
            case CLIMB, ROOF, DROP -> phaseTicks < ROOF_TICKS && stuckTicks < STUCK_GIVE_UP;
        };
    }

    @Override
    public void start() {
        passed = false;
        roofTried = false;
        roofY = null;
        climbTarget = null;
        dropColumn = null;
        pastWallX = null;
        stuckTicks = 0;
        driver.reset();
        dropCreakingTarget();
        Vec3 c = frame(creaking.position());
        boolean clear = CreakingHuntPolicy.routeClear(frame(mob.position()).x, c.x + dir * ROOF_PAST, laneZ(), c.x, c.z);
        enter(stance == Stance.RUN_PAST || clear ? Phase.RUN : Phase.HIDE);
        trace("start stance={} phase={} creakingRoom={} myRoom={}", stance, phase,
            TrainConfinement.carriageIndex(creaking), TrainConfinement.carriageIndex(mob));
    }

    @Override
    public void stop() {
        trace("stop passed={} phase={} ticks={} myRoom={} creakingRoom={}", passed, phase, phaseTicks,
            TrainConfinement.carriageIndex(mob), creaking == null ? null : TrainConfinement.carriageIndex(creaking));
        if (!passed && creaking != null && creaking.isAlive()) {
            PAUSED_UNTIL.put(mob, mob.level().getGameTime() + GIVE_UP_COOLDOWN);
        }
        mob.setCrouching(false);
        mob.setSprinting(false);
        mob.getNavigation().stop();
        driver.reset();
        creaking = null;
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    // ---- Acting -----------------------------------------------------------

    @Override
    public void tick() {
        if (!(mob.level() instanceof ServerLevel level)) return;
        phaseTicks++;
        dropCreakingTarget();
        // It only stops while it is watched: run past it or back off from it with eyes on it.
        if (phase == Phase.RUN || phase == Phase.HIDE) mob.keepEyesOn(creaking);
        switch (phase) {
            case RUN -> tickRun();
            case HIDE -> tickHide(level);
            case CLIMB -> tickClimb(level);
            case ROOF -> tickRoof(level);
            case DROP -> tickDrop(level);
        }
    }

    /** Sprint room to room until one room past the Creaking's. */
    private void tickRun() {
        if (roomsPast() >= 1) {
            passed = true;
            return;
        }
        if (stance == Stance.AVOID && mob.distanceTo(creaking) < ABORT_DIST) {
            enter(Phase.HIDE);   // it's in the way after all: back off
            return;
        }
        Vec3 next = TrainConfinement.nextCarriageTarget(mob, dir);
        if (next == null) {
            // Group boundary: the gap goal takes it across. Stand aside long enough for it to.
            passed = true;
            PAUSED_UNTIL.put(mob, mob.level().getGameTime() + BOUNDARY_PAUSE);
            return;
        }
        if (phaseTicks % REPATH_TICKS == 1 || mob.getNavigation().isDone()) {
            mob.getNavigation().moveTo(next.x, next.y, next.z, RUN_SPEED);
        }
    }

    /** Back off into the room before the Creaking's, crouch, watch it, and wait for an opening. */
    private void tickHide(ServerLevel level) {
        boolean inItsRoom = roomsPast() >= 0;
        Vec3 back = TrainConfinement.nextCarriageTarget(mob, -dir);
        // Back off into the carriage before its room; if that can't be done (no carriage behind, a door it
        // can't get through), give up retreating after a while and hide where it is.
        if ((inItsRoom || mob.distanceTo(creaking) < HIDE_DIST) && back != null && retreatTicks < RETREAT_TICKS) {
            retreatTicks++;
            mob.setCrouching(false);
            if (phaseTicks % REPATH_TICKS == 1 || mob.getNavigation().isDone()) {
                mob.getNavigation().moveTo(back.x, back.y, back.z, RUN_SPEED);
            }
            return;
        }
        mob.getNavigation().stop();
        mob.setCrouching(true);
        if (phaseTicks % REPATH_TICKS != 0) return;
        Vec3 c = frame(creaking.position());
        if (CreakingHuntPolicy.routeClear(frame(mob.position()).x, c.x + dir * ROOF_PAST, laneZ(), c.x, c.z)) {
            mob.setCrouching(false);
            enter(Phase.RUN);
            return;
        }
        if (phaseTicks >= WAIT_TICKS && !roofTried
                && CreakingHuntPolicy.mayGoOverTop(mob.reactionSpeed(ReactionChannel.BUILDING))
                && GameRuleCompat.mobGriefing(level)) {
            roofTried = true;
            climbTarget = climbableColumnNear(level);
            roofY = climbTarget == null ? null : roofAbove(level, climbTarget.above());
            int needed = roofY == null ? 0 : roofY - driver.feet(level).getY();
            int have = BlockSourcePolicy.bridgeBlockCount(mob.getInventory());
            if (roofY == null) {
                // climbableColumnNear has said why
            } else if (TrainConfinement.nextCarriageTarget(creaking, dir) == null) {
                // Its room is the last in this carriage group: there is no roof past it to drop through
                // without leaping the gap up there. Stay hidden.
                trace("no room past the Creaking in this group: staying hidden");
            } else if (have < needed) {
                // Towering takes a block per step up; without them it stays hidden.
                trace("not enough blocks to tower onto the roof: have {} need {}", have, needed);
            } else {
                mob.setCrouching(false);
                climbColumn = null;
                if (!climbTarget.equals(driver.feet(level))) trace("climbing from {} instead", climbTarget);
                climbFloorY = frame(mob.position()).y;
                enter(Phase.CLIMB);
            }
        }
    }

    /** Dig up through the ceiling and pillar onto the roof. */
    private void tickClimb(ServerLevel level) {
        Vec3 me = frame(mob.position());
        if (mob.onGround() && me.y >= roofY - 0.2) {
            enter(Phase.ROOF);
            return;
        }
        if (climbTarget != null) {
            // Walk to the column chosen to climb from (the spot it hid on may have no roof over it).
            BlockPos here = BlockPos.containing(me.x, me.y + 0.2, me.z);
            if (here.getX() != climbTarget.getX() || here.getZ() != climbTarget.getZ()) {
                if (phaseTicks > NO_PROGRESS_TICKS) {
                    trace("couldn't reach {} to climb from: giving up the roof route", climbTarget);
                    stuckTicks = STUCK_GIVE_UP;
                } else {
                    driver.moveToward(climbTarget);
                }
                return;
            }
            climbTarget = null;
            climbFloorY = me.y;
        }
        if (stalled(me.y)) return;
        if (mob.onGround() && !clearFloorToPillarFrom(level, me)) return;
        BlockPos feet = driver.feet(level);
        driver.allowShellAbove(feet.getY() + 1);   // the ceiling and roof over its head, nothing lower
        // Aim a block above the roof: the planner calls anything within 1.5 blocks "in reach" and would
        // stop in the hole it dug through the roof instead of stepping up onto it.
        countStuck(driver.step(level, new Vec3(feet.getX() + 0.5, roofY + 1, feet.getZ() + 0.5)));
    }

    /**
     * A pillar jump can't clear a partial floor (a carpet, a slab): standing in one, the leg cell reads a
     * block higher than the jump reaches, and the planner tries a stair instead. Clear the partial block
     * if it may, else step to a neighbouring cell with a full floor. Returns true when the mob stands on a
     * full floor and can pillar from here.
     */
    private boolean clearFloorToPillarFrom(ServerLevel level, Vec3 me) {
        var cells = driver.cells(level);
        BlockPos body = BlockPos.containing(me.x, me.y + 0.2, me.z);
        if (!cells.solid(body)) {
            if (!body.equals(climbColumn)) {
                climbColumn = body;
                if (me.y < climbFloorY + 0.5) {
                    // A new column at floor level: its roof may sit at another height.
                    Integer roof = roofAbove(level, BlockPos.containing(frame(mob.getEyePosition())));
                    if (roof == null) {
                        traceOnce("no roof over " + body + ": giving up the roof route");
                        stuckTicks = STUCK_GIVE_UP;
                        return false;
                    }
                    roofY = roof;
                }
            }
            return true;
        }
        if (cells.mineable(body)) {
            traceOnce("clearing the partial floor at " + body + " (" + level.getBlockState(body).getBlock() + ")");
            driver.mine(level, body);
            return false;
        }
        for (BlockPos side : new BlockPos[] {body.relative(net.minecraft.core.Direction.EAST), body.relative(net.minecraft.core.Direction.WEST),
                body.relative(net.minecraft.core.Direction.SOUTH), body.relative(net.minecraft.core.Direction.NORTH)}) {
            if (!cells.solid(side) && !cells.solid(side.above()) && cells.solid(side.below())) {
                traceOnce("partial floor at " + body + " (" + level.getBlockState(body).getBlock() + "): moving to " + side);
                driver.moveToward(side);
                return false;
            }
        }
        traceOnce("nowhere to pillar from at " + body + ": giving up the roof route");
        stuckTicks = STUCK_GIVE_UP;
        return false;
    }

    /**
     * Walk the roof until over the room after the Creaking's, a few blocks in from its wall, then drop in.
     * Rooms are told apart by the train's own room index under the mob, not by distance from the Creaking.
     */
    private void tickRoof(ServerLevel level) {
        Vec3 me = frame(mob.position());
        if (roomsPast() >= 1 && mob.onGround()) {
            if (pastWallX == null) pastWallX = me.x;
            if ((me.x - pastWallX) * dir >= DROP_INSET) {
                dropColumn = null;
                roofY = driver.feet(level).getY();   // the roof here, not over the hiding place
                enter(Phase.DROP);
                return;
            }
        }
        if (stalled(me.x * dir)) return;
        walkRoof(level, me);
    }

    /**
     * One step along the roof. Aimed a little above its feet so a one-block rise is a step up rather than
     * something to dig through; anything taller may be mined at head height, never at or below its feet
     * (that would tunnel back down into the Creaking's room).
     */
    private void walkRoof(ServerLevel level, Vec3 me) {
        driver.allowShellAbove(driver.feet(level).getY());
        countStuck(driver.step(level, new Vec3(me.x + dir * 4.0, me.y + ROOF_STEP_AIM, me.z)));
    }

    /** Break down through the roof into the room below, then carry on from there. */
    private void tickDrop(ServerLevel level) {
        Vec3 me = frame(mob.position());
        if (me.y < roofY - 1.5) {
            passed = true;       // landed inside, past the Creaking
            return;
        }
        // Getting further along or further down both count as progress.
        if (stalled(me.x * dir + (roofY - me.y) * 4.0)) return;
        BlockPos feet = driver.feet(level);
        if (dropColumn == null || dropColumn.getX() != feet.getX() || dropColumn.getZ() != feet.getZ()) {
            dropColumn = interiorBelow(level, feet) ? feet : null;
            if (dropColumn == null) {
                // Nothing to drop into here (a gap, an open deck): carry on along the roof until there is.
                traceOnce("no room below " + feet + ": walking on");
                walkRoof(level, me);
                return;
            }
        }
        BlockPos below = feet.below();
        // Only the roof under its feet: the room below was checked to have its own floor (interiorBelow).
        driver.allowShellAbove(below.getY() - 1);
        if (!driver.cells(level).solid(below)) {
            traceOnce("open below " + below + ": falling");
            driver.moveToward(feet);   // centre over the hole: a mob on its rim never falls in
            return;
        }
        if (driver.cells(level).mineable(below)) {
            traceOnce("breaking through the roof at " + below + " (" + level.getBlockState(below).getBlock() + ")");
            driver.mine(level, below);
            stuckTicks = 0;
        } else {
            traceOnce("can't break " + below + " (" + level.getBlockState(below).getBlock() + ")");
            stuckTicks++;
        }
    }

    // ---- Helpers ----------------------------------------------------------

    private void enter(Phase next) {
        driver.allowShellAbove(Integer.MAX_VALUE);
        phase = next;
        phaseTicks = 0;
        retreatTicks = 0;
        bestProgress = -Double.MAX_VALUE;
        sinceProgress = 0;
        stuckTicks = 0;
        driver.clearBreak();
        mob.getNavigation().stop();
        trace("phase {}", next);
    }

    /**
     * Progress watchdog for the roof route: {@code progress} must beat its best by a quarter block within
     * {@link #NO_PROGRESS_TICKS}, or the route is given up (a pillar block that won't place, a roof that
     * can't be crossed). The planner's own STUCK only covers "no move at all", not a move that never lands.
     */
    private boolean stalled(double progress) {
        if (progress > bestProgress + 0.25) {
            bestProgress = progress;
            sinceProgress = 0;
            return false;
        }
        if (++sinceProgress < NO_PROGRESS_TICKS) return false;
        trace("{} made no progress for {} ticks: giving up the roof route", phase, NO_PROGRESS_TICKS);
        stuckTicks = STUCK_GIVE_UP;
        return true;
    }

    private String lastNote;

    /** {@link #trace} a line only when it differs from the last one. */
    private void traceOnce(String note) {
        if (!note.equals(lastNote)) {
            lastNote = note;
            trace("{}", note);
        }
    }

    private void countStuck(ReachPolicy.Step step) {
        if (step == null) return;
        stuckTicks = step.kind() == ReachPolicy.Kind.STUCK ? stuckTicks + 1 : 0;
        if (step.kind() != lastStep || (step.cell() != null && !step.cell().equals(lastCell))) {
            Vec3 me = frame(mob.position());
            BlockPos under = BlockPos.containing(me.x, me.y - 0.01, me.z);
            trace("{} step {} cell={} y={} legs={} under={} roofY={}", phase, step.kind(), step.cell(),
                String.format("%.3f", me.y), driver.feet((ServerLevel) mob.level()),
                mob.level().getBlockState(under).getBlock(), roofY);
            lastStep = step.kind();
            lastCell = step.cell();
        }
    }

    /** How many rooms the mob is past the Creaking's along its march (negative: still before it). */
    private int roomsPast() {
        return (TrainConfinement.carriageIndex(mob) - TrainConfinement.carriageIndex(creaking)) * dir;
    }

    /** A Creaking-facing mob never keeps it as a target here: it isn't fighting it. */
    private void dropCreakingTarget() {
        if (creaking != null && mob.getTarget() == creaking) mob.setTarget(null);
    }

    private Entity nearestAhead() {
        AABB box = mob.getBoundingBox().inflate(CreakingHuntPolicy.ENGAGE_RANGE);
        Entity best = null;
        double bestDist = Double.MAX_VALUE;
        for (Entity e : mob.level().getEntities(mob, box, CreakingSense::isCreaking)) {
            double d = e.distanceToSqr(mob);
            if (d < bestDist && isAhead(mob, e)) {
                best = e;
                bestDist = d;
            }
        }
        return best;
    }

    /**
     * A floor cell near the mob (its own first, then out to {@link #CLIMB_SEARCH} blocks) with room to
     * stand and a roof over it to climb onto, in the block frame, or null. Where it hid may be a doorway
     * or a gap with open sky above.
     */
    private BlockPos climbableColumnNear(ServerLevel level) {
        var cells = driver.cells(level);
        BlockPos feet = driver.feet(level);
        BlockPos best = null;
        int bestDist = Integer.MAX_VALUE;
        for (int dx = -CLIMB_SEARCH; dx <= CLIMB_SEARCH; dx++) {
            for (int dz = -CLIMB_SEARCH; dz <= CLIMB_SEARCH; dz++) {
                int d = dx * dx + dz * dz;
                if (d >= bestDist) continue;
                BlockPos c = feet.offset(dx, 0, dz);
                if (!CreakingSense.areaLoaded(level, c, c)) continue;
                boolean partial = cells.solid(c) && cells.mineable(c);   // a carpet it can clear
                if ((cells.solid(c) && !partial) || cells.solid(c.above()) || !cells.solid(c.below())) continue;
                if (roofAbove(level, c.above()) == null) continue;
                best = c;
                bestDist = d;
            }
        }
        if (best == null) {
            trace("no roof to climb onto near {}", feet);
        }
        return best;
    }

    /** The roof's standing height above {@code head} (a block-frame cell), or null. */
    private Integer roofAbove(ServerLevel level, BlockPos head) {
        if (!CreakingSense.areaLoaded(level, head, head)) return null;
        return CreakingHuntPolicy.roofStandY(head.getY(), y -> {
            BlockPos p = new BlockPos(head.getX(), y, head.getZ());
            return !level.getBlockState(p).getCollisionShape(level, p).isEmpty();
        });
    }

    /**
     * Whether breaking down from {@code feet} lands in a room: somewhere below the roof there are two
     * clear cells with a floor under them, within {@link #DROP_SCAN}. Never true over a gap or the track.
     */
    private boolean interiorBelow(ServerLevel level, BlockPos feet) {
        if (!CreakingSense.areaLoaded(level, feet, feet)) return false;
        var cells = driver.cells(level);
        for (int d = 2; d <= DROP_SCAN; d++) {
            BlockPos p = feet.below(d);
            if (!cells.solid(p) && !cells.solid(p.above()) && cells.solid(p.below())) return true;
        }
        return false;
    }

    /** The Z of the room's centre line, in the block frame. */
    private double laneZ() {
        Vec3 next = TrainConfinement.nextCarriageTarget(mob, dir);
        return next != null ? frame(next).z : frame(mob.position()).z;
    }

    private Vec3 frame(Vec3 world) {
        return TrainConfinement.toBlockFrame(mob, world);
    }

    private void trace(String fmt, Object... args) {
        if (PlayerMobConfig.debugSpawnLog()) {
            Object[] all = new Object[args.length + 1];
            all[0] = mob.getName().getString();
            System.arraycopy(args, 0, all, 1, args.length);
            LOGGER.info("[CreakingPass " + "{}] " + fmt, all);
        }
    }
}
