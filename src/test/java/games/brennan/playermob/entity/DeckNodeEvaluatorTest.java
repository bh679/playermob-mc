package games.brennan.playermob.entity;

import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DeckNodeEvaluatorTest {

    @Test
    void aMobLeaningOverAnEdgeStartsOnTheSideItCameFrom() {
        // In from the east edge by 0.15 of a block, half way across it.
        assertEquals(Direction.EAST, DeckNodeEvaluator.nearestSides(0.85, 0.5).get(0));
        assertEquals(Direction.WEST, DeckNodeEvaluator.nearestSides(0.15, 0.5).get(0));
        assertEquals(Direction.NORTH, DeckNodeEvaluator.nearestSides(0.5, 0.2).get(0));
        assertEquals(Direction.SOUTH, DeckNodeEvaluator.nearestSides(0.5, 0.8).get(0));
    }

    @Test
    void theOtherSidesFollowNearestFirst() {
        assertEquals(List.of(Direction.EAST, Direction.SOUTH, Direction.NORTH, Direction.WEST),
            DeckNodeEvaluator.nearestSides(0.9, 0.7));
    }
}
