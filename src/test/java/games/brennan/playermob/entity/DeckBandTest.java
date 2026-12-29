package games.brennan.playermob.entity;

import games.brennan.playermob.compat.TrainEnvironment.GroupBox;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Numbers from live-train logs: deck surface y 79, box from y 78, train z 0 to 7. */
class DeckBandTest {

    private static final GroupBox BOX = box(78.0);
    private static final Vec3 WORLD = new Vec3(3079.08, 79.0, 3.5);
    /** The same spot in its carriage's plot. */
    private static final Vec3 FRAME = new Vec3(20481050.08, 126.0, 20534280.5);

    private static GroupBox box(double minY) {
        return new GroupBox(87, 89, 3042.3, 3079.3, minY, 0.0, 7.0);
    }

    private static DeckBand live() {
        return DeckBand.forSearch(BOX, WORLD, FRAME, 126, 20534280);
    }

    @Test
    void theRouteThatDroppedAMobIsRefusedAtItsFirstOffDeckStep() {
        assertTrue(live().holds(126, 20534280));  // where it landed
        assertTrue(live().holds(126, 20534281));  // edge of the three-wide end
        assertFalse(live().holds(124, 20534282)); // down on the track
        assertFalse(live().holds(124, 20534284)); // beside the train
    }

    @Test
    void theWholeWidthOfACarriageIsAllowedAndNoMore() {
        for (int z = 20534277; z <= 20534283; z++) {
            assertTrue(live().holds(126, z), "z " + z);
        }
        assertFalse(live().holds(126, 20534276));
        assertFalse(live().holds(126, 20534284));
    }

    @Test
    void groundLevelWithTheDeckIsStillBesideTheTrain() {
        assertFalse(live().holds(127, 20534285));
    }

    @Test
    void onlyTheFloorsOwnLevelCanBeAHole() {
        assertFalse(live().isFloorLevel(126)); // standing on the deck
        assertTrue(live().isFloorLevel(125));  // where a missing floor block was
        assertFalse(live().isFloorLevel(124));
    }

    @Test
    void upperFloorsAreAllowed() {
        assertTrue(live().holds(131, 20534280));
    }

    @Test
    void betweenGroupsTheBandFollowsTheSearchToTheOtherPlot() {
        // The carriage lookup still names the old group while the search runs in the new one.
        Vec3 oldGroup = new Vec3(20481010.0, 126.0, 20483080.5);
        assertEquals(live(), DeckBand.forSearch(BOX, WORLD, oldGroup, 126, 20534280));
    }

    @Test
    void aSearchInWorldSpaceUsesTheBoxAsItIs() {
        assertEquals(new DeckBand(78, 0, 6), DeckBand.forSearch(BOX, WORLD, FRAME, 79, 3));
    }

    @Test
    void aMobAlreadyOnTheGroundIsNotHeldBack() {
        assertNull(DeckBand.forSearch(BOX, new Vec3(3079.0, 77.0, 5.5), FRAME, 77, 5));
        assertNull(DeckBand.forSearch(BOX, new Vec3(3079.0, 79.0, 7.5), FRAME, 79, 7));
    }

    @Test
    void boxHeightWobbleDoesNotMatter() {
        DeckBand expected = new DeckBand(78, 0, 6);
        assertEquals(expected, DeckBand.forSearch(box(77.99), WORLD, FRAME, 79, 3));
        assertEquals(expected, DeckBand.forSearch(box(78.01), WORLD, FRAME, 79, 3));
    }
}
