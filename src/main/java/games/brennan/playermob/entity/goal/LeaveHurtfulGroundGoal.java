package games.brennan.playermob.entity.goal;

import games.brennan.playermob.entity.HurtfulGround;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;

/**
 * Gets a mob off ground that hurts it. A mob that has stopped on magma, a campfire, a berry bush
 * and the like, to fight, eat, wait or for any other reason, runs to the nearest safe floor first.
 *
 * <p>Priority 0 with MOVE, beside {@link FireBucketGoal}: whatever the mob was doing, it does it
 * somewhere that doesn't hurt. A mob crossing such ground on its way somewhere is left alone; it
 * is already running ({@link HurtfulGround}).</p>
 */
public final class LeaveHurtfulGroundGoal extends Goal implements DescribableGoal {

    private static final double RUN_SPEED = 1.3;
    /** Ticks to reach one spot before trying the next nearest. */
    private static final int SPOT_TICKS = 15;
    /** Ticks before giving up for now; the goal starts again if the mob is still stuck there. */
    private static final int GIVE_UP_TICKS = 60;

    private final PlayerMobEntity mob;
    private final Set<BlockPos> tried = new HashSet<>();
    private BlockPos spot;
    private int spotTicks;
    private int ticks;

    public LeaveHurtfulGroundGoal(PlayerMobEntity mob) {
        this.mob = mob;
        setFlags(EnumSet.of(Flag.MOVE));
    }

    @Override
    public boolean canUse() {
        if (!mob.hurtfulGround().stoppedOnIt()) {
            return false;
        }
        tried.clear();
        spot = mob.hurtfulGround().nearestSafeCell(tried::contains);
        return spot != null;
    }

    @Override
    public boolean canContinueToUse() {
        return spot != null && mob.hurtfulGround().onIt() && ticks < GIVE_UP_TICKS;
    }

    @Override
    public void start() {
        ticks = 0;
        spotTicks = 0;
        mob.getNavigation().stop();
        mob.setSprinting(true);
    }

    @Override
    public void stop() {
        mob.setSprinting(false);
        spot = null;
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        ticks++;
        if (++spotTicks > SPOT_TICKS) {
            tried.add(spot);
            spot = mob.hurtfulGround().nearestSafeCell(tried::contains);
            spotTicks = 0;
            if (spot == null) {
                return;
            }
        }
        // Each tick: on a train the spot moves with the floor.
        Vec3 to = mob.hurtfulGround().worldCentre(spot);
        mob.getMoveControl().setWantedPosition(to.x, to.y, to.z, RUN_SPEED);
    }

    @Override
    public String objective() {
        return "Getting off hurtful ground";
    }
}
