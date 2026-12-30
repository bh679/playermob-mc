package games.brennan.playermob.entity;

import games.brennan.playermob.compat.TrainConfinement;
import games.brennan.playermob.compat.TrainEnvironment.GroupBox;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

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
        return band != null && isOverHole(start.x, start.y, start.z) ? besideHole(start) : start;
    }

    /**
     * A mob at the edge of a hole can lean out over it, so that the cell it is in has no floor. A route
     * begins with a step to the middle of its first cell, so it has to begin on the floor beside the hole.
     */
    private Node besideHole(Node start) {
        Vec3 at = mob.position();
        if (Math.abs(start.x + 0.5 - at.x) > DeckBand.START_SLACK) {
            at = TrainConfinement.toBlockFrame(mob, at);   // the search runs in the carriage's blocks
        }
        for (Direction side : nearestSides(Mth.frac(at.x), Mth.frac(at.z))) {
            BlockPos beside = start.asBlockPos().relative(side);
            if (band.holds(beside.getY(), beside.getZ()) && !isOverHole(beside.getX(), beside.getY(), beside.getZ())) {
                Node node = getStartNode(beside);
                if (node.costMalus >= 0.0F) {
                    return node;
                }
            }
        }
        return start;
    }

    /** The four sides of a cell, nearest first, for a mob at ({@code x}, {@code z}) within it. Pure. */
    static List<Direction> nearestSides(double x, double z) {
        return Stream.of(Direction.WEST, Direction.EAST, Direction.NORTH, Direction.SOUTH)
            .sorted(Comparator.comparingDouble((Direction side) -> switch (side) {
                case WEST -> x;
                case EAST -> 1.0 - x;
                case NORTH -> z;
                default -> 1.0 - z;
            })).toList();
    }

    private boolean isOverHole(int x, int y, int z) {
        return band.isFloorLevel(y - 1) && blockAt(new BlockPos(x, y - 1, z)).isAir()
            && blockAt(new BlockPos(x, y, z)).isAir();
    }

    @Override
    public int getNeighbors(Node[] out, Node from) {
        int found = HurtfulGround.withoutSolidHazards(mob, out, super.getNeighbors(out, from));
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
