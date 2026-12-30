package games.brennan.playermob.compat;

import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Stateless gate the PlayerMob AI consults to decide whether a candidate
 * target (mob or block) is allowed, plus the set-once holder for the active
 * {@link TrainEnvironment}.
 *
 * <p><b>Confinement rule:</b> when a PlayerMob is <em>not</em> on a train, every
 * predicate returns {@code true} — the mob behaves exactly as it does in a build
 * without any train integration. When the mob <em>is</em> on a train, a candidate
 * is only allowed if it sits on the <em>same</em> train. This is what keeps a
 * PlayerMob from chasing a mob, or pathing to a chest, that has left the train.</p>
 *
 * <p>The active environment defaults to {@link TrainEnvironment#ABSENT} and is
 * replaced exactly once, at boot, by the loader that detects a train mod — see
 * {@link #install}. On Fabric/Forge, and on NeoForge without Dungeon Train, it is
 * never replaced, so {@link #isConfined} is always {@code false} and every
 * {@code allowsTarget} call short-circuits to {@code true} at zero cost.</p>
 */
public final class TrainConfinement {

    private static volatile TrainEnvironment environment = TrainEnvironment.ABSENT;

    private TrainConfinement() {}

    /**
     * Install the active train environment. Called once during loader boot by the
     * NeoForge entrypoint when {@code dungeontrain} is present; never called on
     * loaders or runs without a train mod (the holder stays {@link
     * TrainEnvironment#ABSENT}).
     */
    public static void install(TrainEnvironment env) {
        environment = env;
    }

    /** True only while {@code self} is actually standing on a train. */
    public static boolean isConfined(Entity self) {
        return environment.isOnTrain(self);
    }

    /**
     * Whether {@code self} may target/pursue the entity {@code candidate}.
     * Allowed unless {@code self} is confined to a train and {@code candidate}
     * is not on that same train.
     */
    public static boolean allowsTarget(Entity self, Entity candidate) {
        TrainEnvironment env = environment;
        return !env.isOnTrain(self) || env.sameTrain(self, candidate);
    }

    /**
     * Whether {@code self} may target/path to the block at {@code pos}.
     * Allowed unless {@code self} is confined to a train and {@code pos} is not
     * part of that same train.
     */
    public static boolean allowsTarget(Entity self, BlockPos pos) {
        TrainEnvironment env = environment;
        return !env.isOnTrain(self) || env.sameTrain(self, pos);
    }

    /**
     * The carriage nearest {@code self} within {@code radius}, or {@code null} if
     * none is loaded in range (always {@code null} without a train mod). Used by
     * the recovery AI to find where to re-board after a fall; see
     * {@link TrainEnvironment#nearestCarriage}.
     */
    public static TrainEnvironment.ReboardTarget nearestCarriage(Entity self, double radius) {
        return environment.nearestCarriage(self, radius);
    }

    /**
     * A world-space deck point the mob can board right now (an opening with floor under
     * it), or {@code null} if the carriage is walled where the mob is — in which case
     * recovery waits beside the moving train for an open carriage. Always {@code null}
     * without a train mod; see {@link TrainEnvironment#boardingSpot}.
     */
    public static Vec3 boardingSpot(Entity self, AABB carriageBox) {
        return environment.boardingSpot(self, carriageBox);
    }

    /** The way out of a hole in the carriage's floor, or {@code null}; see {@link TrainEnvironment#holeExit}. */
    public static TrainEnvironment.HoleExit holeExit(Entity self, AABB carriageBox) {
        return environment.holeExit(self, carriageBox);
    }

    /** The hole in the floor barring the way in {@code dir}, or {@code null}; see {@link TrainEnvironment#holeAhead}. */
    public static DeckHole holeAhead(Entity self, int dir) {
        return environment.holeAhead(self, dir);
    }

    /** A block on this carriage to break for a bridge, or {@code null}; see {@link TrainEnvironment#bridgeBlockSource}. */
    public static BridgeBlockFinder.Source bridgeBlockSource(Entity self, java.util.function.IntPredicate allowedX,
                                                             TrainEnvironment.BlockRank rank) {
        return environment.bridgeBlockSource(self, allowedX, rank);
    }

    /** A block to break from down in a hole in the floor, or {@code null}; see {@link TrainEnvironment#holeBlockSource}. */
    public static BlockPos holeBlockSource(Entity self, AABB carriageBox, TrainEnvironment.BlockRank rank) {
        return environment.holeBlockSource(self, carriageBox, rank);
    }

    /** The way out under the side of the train, or {@code null}; see {@link TrainEnvironment#holeSideWay}. */
    public static TrainEnvironment.SideWay holeSideWay(Entity self, java.util.function.Predicate<BlockPos> mayBreak) {
        return environment.holeSideWay(self, mayBreak);
    }

    /** Where that block is now, or {@code null} once out of reach; see {@link TrainEnvironment#holeBlockInReach}. */
    public static Vec3 holeBlockInReach(Entity self, AABB carriageBox, BlockPos block) {
        return environment.holeBlockInReach(self, carriageBox, block);
    }

    /**
     * The middle of the deck straight across from {@code self}, or {@code null} if it can't walk there;
     * see {@link TrainEnvironment#deckMiddle}.
     */
    public static Vec3 deckMiddle(Entity self, AABB carriageBox) {
        return environment.deckMiddle(self, carriageBox);
    }

    // ---- Carriage exploration (behaviour #3) -----------------------------

    /** Re-export of {@link TrainEnvironment#NO_CARRIAGE} for AI-side callers. */
    public static final int NO_CARRIAGE = TrainEnvironment.NO_CARRIAGE;

    /**
     * The signed carriage index {@code self} is standing in, or {@link #NO_CARRIAGE}
     * if it isn't on a train. Always {@code NO_CARRIAGE} without a train mod.
     */
    public static int carriageIndex(Entity self) {
        return environment.carriageIndex(self);
    }

    /**
     * The carriage {@code pIdx} for a just-spawned mob that may still be at a carriage's
     * sub-level coordinates (e.g. inside {@code finalizeSpawn}); {@link #NO_CARRIAGE} without
     * a train mod or if it can't be resolved. See {@link TrainEnvironment#spawnCarriageIndex}.
     */
    public static int spawnCarriageIndex(Entity self) {
        return environment.spawnCarriageIndex(self);
    }

    /**
     * World-space waypoint at the centre of the next carriage room in step
     * direction {@code dir} within the same group, or {@code null} if not on a
     * train or at the group boundary. Always {@code null} without a train mod.
     */
    public static Vec3 nextCarriageTarget(Entity self, int dir) {
        return environment.nextCarriageTarget(self, dir);
    }

    /**
     * World-space waypoint at the centre of the nearest room of the adjacent
     * same-train group in step direction {@code dir}, or {@code null} if not on a
     * train or there is no further group that way. Always {@code null} without a
     * train mod. Used by {@code CrossGroupGapGoal} to aim the cross-gap leap once
     * {@link #nextCarriageTarget} runs out of rooms in the current group.
     */
    public static Vec3 nextGroupTarget(Entity self, int dir) {
        return environment.nextGroupTarget(self, dir);
    }

    /** Re-export of {@link TrainEnvironment#UNKNOWN_GAP} for AI-side callers. */
    public static final double UNKNOWN_GAP = TrainEnvironment.UNKNOWN_GAP;

    /**
     * The world-X clearance in blocks to the adjacent same-train group in march direction
     * {@code dir}, or {@link #UNKNOWN_GAP} if it can't be measured (always {@code UNKNOWN_GAP}
     * without a train mod). Used by {@code GapLeap} to size the hop to the actual gap; see
     * {@link TrainEnvironment#groupGapWidth}. A one-tick snapshot — query it at launch.
     */
    public static double groupGapWidth(Entity self, int dir) {
        return environment.groupGapWidth(self, dir);
    }

    /** The group {@code self} rides; see {@link TrainEnvironment#groupBox}. */
    public static TrainEnvironment.GroupBox groupBox(Entity self) {
        return environment.groupBox(self);
    }

    /** The group exactly under {@code self} (null over a seam); see {@link TrainEnvironment#groupBoxUnder}. */
    public static TrainEnvironment.GroupBox groupBoxUnder(Entity self) {
        return environment.groupBoxUnder(self);
    }

    /** The adjacent group in {@code dir}; see {@link TrainEnvironment#adjacentGroupBox}. */
    public static TrainEnvironment.GroupBox adjacentGroupBox(Entity self, int dir) {
        return environment.adjacentGroupBox(self, dir);
    }

    /**
     * Blocks from {@code self} to its own group's edge in march direction {@code dir}, or
     * {@link #UNKNOWN_GAP} off a train. Negative once the mob is past that edge.
     */
    public static double ownEdgeDistance(Entity self, int dir) {
        TrainEnvironment.GroupBox own = groupBox(self);
        return own == null ? UNKNOWN_GAP : edgeDistance(own, self.getX(), dir);
    }

    /**
     * Blocks from {@code self} to the near edge of the adjacent group in {@code dir}, or
     * {@link #UNKNOWN_GAP} if there is none.
     */
    public static double farEdgeDistance(Entity self, int dir) {
        TrainEnvironment.GroupBox far = adjacentGroupBox(self, dir);
        if (far == null) {
            return UNKNOWN_GAP;
        }
        // The adjacent group's near edge is its max-X face marching down, its min-X face marching up.
        return dir < 0 ? self.getX() - far.maxX() : far.minX() - self.getX();
    }

    /** Distance from world-X {@code x} to {@code box}'s edge in direction {@code dir}. Pure. */
    public static double edgeDistance(TrainEnvironment.GroupBox box, double x, int dir) {
        return dir < 0 ? x - box.minX() : box.maxX() - x;
    }

    /**
     * World point {@code inset} blocks inside {@code self}'s own group edge in {@code dir}, on the
     * group's Z centreline at the mob's height, or {@code null} off a train. Where a mob closes in
     * on a gap before hopping it.
     */
    public static Vec3 ownEdgePoint(Entity self, int dir, double inset) {
        TrainEnvironment.GroupBox own = groupBox(self);
        if (own == null) {
            return null;
        }
        double x = dir < 0 ? own.minX() + inset : own.maxX() - inset;
        return new Vec3(x, self.getY(), (own.minZ() + own.maxZ()) / 2.0);
    }

    /**
     * Open a closed door {@code self} is standing against on a train (wooden
     * directly, iron/copper via its control). No-op off a train / without a train
     * mod — see {@link TrainEnvironment#openBlockingDoor}.
     */
    public static void openBlockingDoor(Entity self) {
        environment.openBlockingDoor(self);
    }

    /**
     * If {@code self} is on a train and stuck against soft fill (ice/dirt/mud/moss/snow/log) blocking
     * its march, mine that block to pass — returning {@code true} while doing so. No-op (returns
     * {@code false}) off a train / without a train mod; see
     * {@link TrainEnvironment#digObstructingBlock}.
     */
    public static boolean digObstructingBlock(Entity self) {
        return environment.digObstructingBlock(self);
    }

    /** {@code world} in {@code self}'s block frame; see {@link TrainEnvironment#toBlockFrame}. */
    public static Vec3 toBlockFrame(Entity self, Vec3 world) {
        return environment.toBlockFrame(self, world);
    }

    /** {@code frame} (in {@code self}'s block frame) in world space; see {@link TrainEnvironment#fromBlockFrame}. */
    public static Vec3 fromBlockFrame(Entity self, Vec3 frame) {
        return environment.fromBlockFrame(self, frame);
    }

    /** Whether {@code other} shares {@code self}'s block frame; see {@link TrainEnvironment#sharesBlockFrame}. */
    public static boolean sharesBlockFrame(Entity self, Entity other) {
        return environment.sharesBlockFrame(self, other);
    }

    /**
     * The fixed march direction for a mob that boarded at {@code carriageIndex}:
     * march toward carriage 0 and continue past it. Negative side marches up
     * ({@code +1}); the centre and positive side march down ({@code -1}). Chosen
     * once on boarding and kept thereafter, so the mob keeps going after crossing
     * 0. Pure function of the index — the unit-tested core of the boarding rule.
     */
    public static int boardingDirection(int carriageIndex) {
        return carriageIndex < 0 ? +1 : -1;
    }

    /**
     * Override {@code mob}'s fixed train march direction to the sign of {@code dir}, bypassing the
     * boarding latch. The stable seam a consuming mod (Dungeon Train) calls right after spawning a
     * PlayerMob it wants to march a specific way — e.g. a behind-the-player spawn set to follow the
     * player's own travel direction. No-op when {@code mob} is not a PlayerMob, so callers need no
     * reference to PlayerMob's entity class. See {@link PlayerMobEntity#setTrainExploreDir}.
     */
    public static void setMarchDirection(Mob mob, int dir) {
        if (mob instanceof PlayerMobEntity pm) {
            pm.setTrainExploreDir(dir);
        }
    }
}
