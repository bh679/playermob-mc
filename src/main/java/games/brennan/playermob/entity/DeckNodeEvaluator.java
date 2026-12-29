package games.brennan.playermob.entity;

import games.brennan.playermob.compat.TrainConfinement;
import games.brennan.playermob.compat.TrainEnvironment.GroupBox;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;

/**
 * Vanilla walking, except that a mob riding a Dungeon Train is never routed off it.
 *
 * <p>The ground beside a train is walkable to a route search. With a carriage door shut, the
 * shortest "way round" is off the open end of a carriage group, down to the track and along the
 * outside of the train. The ground does not move with the train, so the mob is left behind. Here
 * those steps are not offered, so the search ends at the door instead.</p>
 *
 * <p>Nor is a hole in the carriage's floor, where the rails below look like floor one step down.</p>
 */
final class DeckNodeEvaluator extends WalkNodeEvaluator {

    /** The cells allowed in this search, or {@code null} for no limit. */
    private DeckBand band;

    @Override
    public Node getStart() {
        Node start = super.getStart();
        band = bandFor(start);
        return start;
    }

    @Override
    public int getNeighbors(Node[] out, Node from) {
        int found = super.getNeighbors(out, from);
        if (band == null) {
            return found;
        }
        int kept = 0;
        for (int i = 0; i < found; i++) {
            if (band.holds(out[i].y, out[i].z) && !isHoleInFloor(out[i])) {
                out[kept++] = out[i];
            }
        }
        return kept;
    }

    @Override
    public void done() {
        band = null;
        super.done();
    }

    /** Water, a hatch and the like at floor level are still ways to go; only an empty cell is a hole. */
    private boolean isHoleInFloor(Node node) {
        return band.isFloorLevel(node.y) && blockAt(node.asBlockPos()).isAir();
    }

    private BlockState blockAt(BlockPos pos) {
        //? if >=1.21.1 {
        return currentContext.getBlockState(pos);
        //?} else {
        /*return level.getBlockState(pos);
        *///?}
    }

    private DeckBand bandFor(Node start) {
        if (start == null || !(mob instanceof PlayerMobEntity rider) || rider.mayLeaveTrain()) {
            return null;
        }
        GroupBox box = TrainConfinement.groupBox(rider);
        return box == null ? null : DeckBand.forSearch(box, rider.position(),
            TrainConfinement.toBlockFrame(rider, rider.position()), start.y, start.z);
    }
}
