package games.brennan.playermob.entity.goal;

import games.brennan.playermob.compat.TrainConfinement;
import games.brennan.playermob.entity.CombatConsumablePolicy;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.phys.Vec3;

/**
 * Backs a mob off from its foe to open a gap, for {@link CombatConsumableGoal}. On a train it only ever
 * runs along its own carriage group, to a point short of the end, so it can't leave the train or leap a
 * gap; with no room left that way it is cornered.
 */
final class SpaceMaker {

    /** The flee goal's panic speed. */
    private static final double SPRINT_SPEED = 1.3;
    private static final int RETREAT_RADIUS = 12;
    private static final int RETREAT_VERTICAL = 7;
    /** Ticks between searches for a way out while there is none. */
    private static final int SEARCH_INTERVAL_TICKS = 5;
    /** How far (blocks) short of its carriage group's end a mob stops. */
    private static final double EDGE_INSET = 1.5;
    /** Less room (blocks) than this toward the end is not worth running for. */
    private static final double MIN_ROOM = 1.0;
    /** Getting this much (blocks) further away counts as still gaining. */
    private static final double GAIN = 0.5;

    private final PlayerMobEntity mob;
    private int ticks;
    private int noGainTicks;
    private int noPathTicks;
    private double farthest;

    SpaceMaker(PlayerMobEntity mob) {
        this.mob = mob;
    }

    void begin(LivingEntity foe) {
        ticks = 0;
        noGainTicks = 0;
        noPathTicks = 0;
        farthest = mob.distanceTo(foe);
        mob.setFleeing(true); // no shield reflex while running
        mob.getNavigation().stop();
    }

    CombatConsumablePolicy.Space tick(LivingEntity foe) {
        double distance = mob.distanceTo(foe);
        if (distance >= farthest + GAIN) {
            farthest = distance;
            noGainTicks = 0;
        }
        CombatConsumablePolicy.Space space = CombatConsumablePolicy.space(distance, ticks, noGainTicks, noPathTicks);
        if (space != CombatConsumablePolicy.Space.KEEP_GOING) return space;
        if (!mob.getNavigation().isDone()) {
            noPathTicks = 0;
        } else {
            if (noPathTicks % SEARCH_INTERVAL_TICKS == 0) runFrom(foe);
            noPathTicks++;
        }
        ticks++;
        noGainTicks++;
        return space;
    }

    void end() {
        mob.setFleeing(false);
        mob.getNavigation().stop();
    }

    private void runFrom(LivingEntity foe) {
        Vec3 to = TrainConfinement.isConfined(mob) ? alongTrain(foe) : overGround(foe);
        if (to != null) mob.getNavigation().moveTo(to.x, to.y, to.z, SPRINT_SPEED);
    }

    private Vec3 overGround(LivingEntity foe) {
        Vec3 to = DefaultRandomPos.getPosAway(mob, RETREAT_RADIUS, RETREAT_VERTICAL, foe.position());
        return to != null && foe.distanceToSqr(to) > foe.distanceToSqr(mob) ? to : null;
    }

    /** Toward the end of the mob's own carriage group on the side away from {@code foe}, or null. */
    private Vec3 alongTrain(LivingEntity foe) {
        int dir = mob.getX() >= foe.getX() ? 1 : -1;
        double room = TrainConfinement.ownEdgeDistance(mob, dir);
        if (room == TrainConfinement.UNKNOWN_GAP || room - EDGE_INSET < MIN_ROOM) return null;
        return TrainConfinement.ownEdgePoint(mob, dir, EDGE_INSET);
    }
}
