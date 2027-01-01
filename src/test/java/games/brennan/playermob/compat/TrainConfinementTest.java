package games.brennan.playermob.compat;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pure-logic tests for the {@link TrainConfinement} gate. The interesting
 * behaviour is the confinement rule — "unconfined unless actually on a train,
 * then same-train only" — which is independent of any real {@link Entity}, so we
 * drive it with a {@link FakeTrain} and pass {@code null} entities (the fake
 * never dereferences them). The live Dungeon-Train resolution in {@code
 * DungeonTrainEnvironment} needs a running server and is covered by the in-game
 * Gate 2 smoke test instead.
 */
class TrainConfinementTest {

    private static final BlockPos POS = new BlockPos(0, 0, 0);

    /** Reset the global holder so one test's install never leaks into the next. */
    @AfterEach
    void resetEnvironment() {
        TrainConfinement.install(TrainEnvironment.ABSENT);
    }

    @Test
    void probesPastTheWrongGroupAtASeam() {
        // Groups 0..37 and 37.4..74.4, margin 1: x = 36.8 is inside both grown boxes.
        assertEquals(35.8, TrainConfinement.neighbourProbeX(37.4, 74.4, 36.8, 1.0), 1e-9);
        assertEquals(38.5, TrainConfinement.neighbourProbeX(0.0, 37.0, 37.5, 1.0), 1e-9);
        // The far group's grown box starts at 36.4, so the probe is clear of it.
        assertTrue(TrainConfinement.neighbourProbeX(37.4, 74.4, 36.8, 1.0) < 37.4 - 1.0);
        // Really inside: no second look.
        assertEquals(20.0, TrainConfinement.neighbourProbeX(0.0, 37.0, 20.0, 1.0), 0.0);
        assertEquals(37.0, TrainConfinement.neighbourProbeX(0.0, 37.0, 37.0, 1.0), 0.0);
    }

    @Test
    void absentEnvironmentAllowsEverything() {
        TrainConfinement.install(TrainEnvironment.ABSENT);
        assertFalse(TrainConfinement.isConfined(null), "ABSENT means never confined");
        assertTrue(TrainConfinement.allowsTarget(null, (Entity) null), "ABSENT allows any entity target");
        assertTrue(TrainConfinement.allowsTarget(null, POS), "ABSENT allows any block target");
    }

    @Test
    void notOnTrainIsUnconfinedEvenWhenCandidateIsOffTrain() {
        // selfOnTrain=false: the mob isn't on a train, so confinement must not
        // engage — every candidate is allowed regardless of sameTrain.
        TrainConfinement.install(new FakeTrain(false, false));
        assertFalse(TrainConfinement.isConfined(null));
        assertTrue(TrainConfinement.allowsTarget(null, (Entity) null));
        assertTrue(TrainConfinement.allowsTarget(null, POS));
    }

    @Test
    void onTrainBlocksOffTrainTargets() {
        // selfOnTrain=true, candidate not on the same train → blocked.
        TrainConfinement.install(new FakeTrain(true, false));
        assertTrue(TrainConfinement.isConfined(null));
        assertFalse(TrainConfinement.allowsTarget(null, (Entity) null), "off-train entity is blocked");
        assertFalse(TrainConfinement.allowsTarget(null, POS), "off-train block is blocked");
    }

    @Test
    void onTrainAllowsSameTrainTargets() {
        // selfOnTrain=true, candidate on the same train → allowed.
        TrainConfinement.install(new FakeTrain(true, true));
        assertTrue(TrainConfinement.isConfined(null));
        assertTrue(TrainConfinement.allowsTarget(null, (Entity) null), "same-train entity is allowed");
        assertTrue(TrainConfinement.allowsTarget(null, POS), "same-train block is allowed");
    }

    @Test
    void absentEnvironmentHasNoCarriage() {
        TrainConfinement.install(TrainEnvironment.ABSENT);
        assertEquals(TrainConfinement.NO_CARRIAGE, TrainConfinement.carriageIndex(null),
            "ABSENT reports no carriage");
        assertNull(TrainConfinement.nextCarriageTarget(null, -1),
            "ABSENT has no next-carriage waypoint");
        assertNull(TrainConfinement.nextGroupTarget(null, -1),
            "ABSENT has no next-group waypoint");
        assertEquals(TrainConfinement.UNKNOWN_GAP, TrainConfinement.groupGapWidth(null, -1),
            "ABSENT can't measure a gap, so GapLeap falls back to the full sprint jump");
    }

    @Test
    void noTrainModHasNoCrossGroupTarget() {
        // A train env that reports "on a train" but no geometry still yields no
        // cross-group waypoint — the AdvanceCarriage/CrossGroupGap goals then no-op.
        // FakeTrain deliberately doesn't override groupGapWidth: the seam is additive,
        // so every existing environment inherits the safe UNKNOWN_GAP default.
        TrainConfinement.install(new FakeTrain(true, true));
        assertNull(TrainConfinement.nextGroupTarget(null, -1));
        assertNull(TrainConfinement.nextGroupTarget(null, +1));
        assertEquals(TrainConfinement.UNKNOWN_GAP, TrainConfinement.groupGapWidth(null, -1));
    }

    @Test
    void boardingDirectionMarchesTowardZero() {
        // Negative side marches up (+1) toward 0; the centre and the positive side
        // march down (-1) through 0. The direction is latched once and kept, so a
        // mob that boarded negative keeps +1 even after its index turns positive.
        assertEquals(+1, TrainConfinement.boardingDirection(-5), "deep negative → up");
        assertEquals(+1, TrainConfinement.boardingDirection(-1), "just below 0 → up");
        assertEquals(-1, TrainConfinement.boardingDirection(0), "at 0 → down (default)");
        assertEquals(-1, TrainConfinement.boardingDirection(1), "just above 0 → down");
        assertEquals(-1, TrainConfinement.boardingDirection(5), "deep positive → down");
    }

    @Test
    void setMarchDirectionIgnoresNonPlayerMob() {
        // The seam casts to PlayerMobEntity, so a null / non-PlayerMob mob is a safe no-op —
        // callers (Dungeon Train) need no reference to PlayerMob's entity class. The real
        // behaviour on a live PlayerMobEntity (sign stored, boarding latch keeps it) is covered
        // by the in-game Gate 2 smoke test, not unit-testable here.
        assertDoesNotThrow(() -> TrainConfinement.setMarchDirection((Mob) null, +1));
    }

    /**
     * Configurable stand-in for a train mod's environment. The carriage-geometry
     * methods are stubbed (NO_CARRIAGE / null) — their real behaviour is DT-backed
     * geometry covered by the in-game Gate 2 test, not unit-testable here.
     */
    private record FakeTrain(boolean selfOnTrain, boolean sameTrainResult) implements TrainEnvironment {
        @Override public boolean isOnTrain(Entity self) { return selfOnTrain; }
        @Override public boolean sameTrain(Entity self, Entity candidate) { return sameTrainResult; }
        @Override public boolean sameTrain(Entity self, BlockPos candidatePos) { return sameTrainResult; }
        @Override public int carriageIndex(Entity self) { return NO_CARRIAGE; }
        @Override public Vec3 nextCarriageTarget(Entity self, int dir) { return null; }
        @Override public Vec3 nextGroupTarget(Entity self, int dir) { return null; }
        @Override public ReboardTarget nearestCarriage(Entity self, double radius) { return null; }
    }
    @Test
    void edgeDistanceIsMeasuredTowardTheMarchDirection() {
        TrainEnvironment.GroupBox box = new TrainEnvironment.GroupBox(0, 2, 100.0, 137.0, 78.0, -3.5, 3.5);
        assertEquals(1.0, TrainConfinement.edgeDistance(box, 101.0, -1), 1e-9);
        assertEquals(36.0, TrainConfinement.edgeDistance(box, 101.0, +1), 1e-9);
        assertEquals(-0.5, TrainConfinement.edgeDistance(box, 137.5, +1), 1e-9, "past the edge reads negative");
        assertEquals(3, box.rooms());
    }

    @Test
    void edgeHelpersAreUnknownOffATrain() {
        Entity e = null;
        assertEquals(TrainConfinement.UNKNOWN_GAP, TrainConfinement.ownEdgeDistance(e, 1));
        assertEquals(TrainConfinement.UNKNOWN_GAP, TrainConfinement.farEdgeDistance(e, 1));
        assertNull(TrainConfinement.ownEdgePoint(e, 1, 0.4));
    }
}
