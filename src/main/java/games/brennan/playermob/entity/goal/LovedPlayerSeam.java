package games.brennan.playermob.entity.goal;

import games.brennan.playermob.PlayerMobConfig;
import games.brennan.playermob.compat.TrainConfinement;
import games.brennan.playermob.compat.TrainEnvironment;
import games.brennan.playermob.entity.DispositionResolver;
import games.brennan.playermob.entity.FollowLovedOnePolicy;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/**
 * Reads the train for the two seam rules in {@link FollowLovedOnePolicy}: is a player this mob loves
 * on the other side of a gap between carriage groups, and is jumping it the next step toward them?
 *
 * <p>Only {@link CrossGroupGapGoal} can jump a seam. {@link FollowLovedOneGoal} and
 * {@link FriendlyGreetGoal} outrank the normal march and only walk, so without these rules they held
 * a mob at the edge for as long as the player stood beyond it.</p>
 */
final class LovedPlayerSeam {

    private LovedPlayerSeam() {}

    /** A loved player rides another group of this train, across a gap the mob can jump. */
    static boolean separates(PlayerMobEntity mob, LivingEntity other) {
        if (!(other instanceof Player) || !PlayerMobConfig.trainFollowLovedPlayer()
                || mob.feelingToward(other) < DispositionResolver.FEELING_LOVE) {
            return false;
        }
        TrainEnvironment.GroupBox mine = TrainConfinement.groupBox(mob);
        TrainEnvironment.GroupBox theirs = TrainConfinement.groupBox(other);
        if (mine == null || theirs == null || !TrainConfinement.allowsTarget(mob, other)) {
            return false;
        }
        int dir = FollowLovedOnePolicy.marchDirectionToward(mine.lowPIdx(), theirs.lowPIdx());
        return dir != 0 && TrainConfinement.nextGroupTarget(mob, dir) != null
            && GapLeap.isLeapable(TrainConfinement.groupGapWidth(mob, dir));
    }

    /**
     * The mob has walked as far as its own group goes toward {@code loved}: the jump is next. Only for
     * the player the march is heading to, so the goal that jumps goes the same way.
     */
    static boolean jumpIsNext(PlayerMobEntity mob, LivingEntity loved) {
        if (loved == null || loved != mob.lovedMarchPlayer() || !separates(mob, loved)) {
            return false;
        }
        int dir = mob.effectiveTrainMarchDir();
        return dir != 0 && TrainConfinement.nextCarriageTarget(mob, dir) == null;
    }

    /** {@link #jumpIsNext}, for a loved player far enough away to be worth dropping everything for. */
    static boolean shouldCatchUp(PlayerMobEntity mob) {
        Player loved = mob.lovedMarchPlayer();
        if (loved == null) {
            return false;
        }
        int mine = TrainConfinement.carriageIndex(mob);
        int theirs = TrainConfinement.carriageIndex(loved);
        boolean known = mine != TrainConfinement.NO_CARRIAGE && theirs != TrainConfinement.NO_CARRIAGE;
        return known && FollowLovedOnePolicy.catchUpAcrossSeam(Math.abs(mine - theirs), jumpIsNext(mob, loved));
    }
}
