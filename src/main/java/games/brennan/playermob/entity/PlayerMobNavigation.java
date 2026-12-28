package games.brennan.playermob.entity;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.PathFinder;

/** Vanilla ground navigation whose searches stay aboard a Dungeon Train ({@link DeckNodeEvaluator}). */
final class PlayerMobNavigation extends GroundPathNavigation {

    PlayerMobNavigation(Mob mob, Level level) {
        super(mob, level);
    }

    @Override
    protected PathFinder createPathFinder(int maxVisitedNodes) {
        this.nodeEvaluator = new DeckNodeEvaluator();
        this.nodeEvaluator.setCanPassDoors(true); // as vanilla's GroundPathNavigation
        return new PathFinder(this.nodeEvaluator, maxVisitedNodes);
    }
}
