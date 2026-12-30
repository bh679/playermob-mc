package games.brennan.playermob.compat;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import java.util.function.IntPredicate;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Optional-mod integration seam describing the "train" a PlayerMob may be
 * standing on. The only mod that currently supplies one is
 * <a href="https://modrinth.com/mod/dungeon-train">Dungeon Train</a>
 * ({@code dungeontrain}), whose carriages are moving Sable physics sub-levels.
 *
 * <p>This interface lives in {@code common} and references only vanilla types,
 * so it compiles on every loader. The real, Dungeon-Train-backed implementation
 * lives in the NeoForge module (the only loader DT can ever load on) and is
 * installed at boot via {@link TrainConfinement#install} — exactly mirroring the
 * {@code PlayerMobRegistry.MENU_OPENER} loader-backfill pattern.</p>
 *
 * <p>When no train mod is present (always on Fabric/Forge, and on NeoForge when
 * Dungeon Train isn't installed) the active environment stays {@link #ABSENT},
 * whose every method reports "not on a train" — so all
 * {@link TrainConfinement} predicates allow everything and behaviour is
 * identical to a build without this seam.</p>
 *
 * <p>All queries are server-authoritative: implementations resolve the train via
 * server-only physics state and must return {@code false} when handed a
 * client-side entity.</p>
 */
public interface TrainEnvironment {

    /** True if {@code self} is currently standing on a train carriage. */
    boolean isOnTrain(Entity self);

    /**
     * True if {@code candidate} is on the <em>same</em> train as {@code self}.
     * Any carriage of the same train counts — the comparison is train-wide, not
     * per-carriage. Returns {@code false} if {@code self} is not on a train, if
     * {@code candidate} is on a different (or no) train, or if the two are in
     * different levels.
     */
    boolean sameTrain(Entity self, Entity candidate);

    /**
     * Block-position variant of {@link #sameTrain(Entity, Entity)} for
     * block-based targets (chests, crops, dropped items, armor stands). The
     * position is interpreted in {@code self}'s level.
     */
    boolean sameTrain(Entity self, BlockPos candidatePos);

    /**
     * The carriage nearest to {@code self} within {@code radius} blocks as a
     * {@link ReboardTarget} (its current world AABB + world velocity), or
     * {@code null} if no carriage is loaded in range (always {@code null} without
     * a train mod). Server-authoritative; unlike {@link #isOnTrain}/{@link #sameTrain}
     * this resolves a carriage the entity is <em>not</em> on — the "where do I
     * re-board?" query the recovery AI ({@code TrainRecoveryGoal}) uses after
     * falling onto the track bed. The carriage moves, so the result is a one-tick
     * snapshot; re-query each tick while chasing it.
     */
    ReboardTarget nearestCarriage(Entity self, double radius);

    /**
     * Where a fallen PlayerMob should head to climb back aboard: the nearest
     * carriage's current world-space bounding box and its world velocity
     * (blocks/tick). Vanilla types only, so this seam compiles on every loader;
     * the Dungeon-Train impl fills it from {@code ManagedShip.worldAABB()} and
     * {@code TrainTransformProvider.getTargetVelocity()}.
     */
    record ReboardTarget(AABB worldBox, Vec3 velocity) {}

    /**
     * Sentinel returned by {@link #carriageIndex(Entity)} when {@code self} is
     * not on a train (or its carriage can't be resolved). Distinct from any
     * real signed carriage index, which is small and centred on 0.
     */
    int NO_CARRIAGE = Integer.MIN_VALUE;

    /**
     * The signed carriage (room) index — Dungeon Train's {@code pIdx} — of the
     * carriage {@code self} is currently standing in, or {@link #NO_CARRIAGE} if
     * {@code self} is not on a train. The train runs along world-X with carriage
     * {@code 0} at the origin, so the sign tells you which side of centre the mob
     * is on. Used once, on boarding, to fix the mob's march direction (see
     * {@link TrainConfinement#boardingDirection(int)}).
     */
    int carriageIndex(Entity self);

    /**
     * The carriage (room) {@code pIdx} of a mob that may have just been spawned at a
     * carriage's <em>sub-level</em> coordinates rather than its world position — the case
     * for a Dungeon-Train-spawned mob inside {@code finalizeSpawn}, before it is grounded
     * and tracked at world coords. Implementations try the world-space {@link #carriageIndex}
     * first and fall back to a sub-level lookup; {@link #NO_CARRIAGE} if neither resolves.
     * Used to choose a depth-appropriate reincarnation echo. A no-op default off-train.
     */
    default int spawnCarriageIndex(Entity self) { return NO_CARRIAGE; }

    /**
     * A current world-space waypoint at the centre of the next carriage room in
     * step direction {@code dir} ({@code -1} toward decreasing index, {@code +1}
     * toward increasing) <em>within the same carriage group</em>, or {@code null}
     * if {@code self} is not on a train or the step would leave the group (a
     * physical gap to the next group — crossing it is behaviour #2, deferred).
     *
     * <p>Carriages move every tick, so the returned point is only valid for the
     * tick it was queried — callers re-query each tick while pathing to it.</p>
     */
    Vec3 nextCarriageTarget(Entity self, int dir);

    /**
     * A current world-space waypoint at the centre of the <em>nearest room of the
     * adjacent carriage group</em> in march direction {@code dir} — the next group
     * of the <em>same</em> train beyond this group's boundary — or {@code null} if
     * {@code self} is not on a train or there is no further group that way (the
     * genuine end of the train).
     *
     * <p>This is the cross-group analogue of {@link #nextCarriageTarget}: it is
     * resolved once {@code nextCarriageTarget} has run out of rooms within the
     * current group (a physical gap to the next group). The returned room is the one
     * facing the gap, so a mob that crosses lands at the near edge of the next group
     * and resumes within-group marching in the same direction. Crossing the gap
     * itself is {@code CrossGroupGapGoal}'s job.</p>
     *
     * <p>Like {@link #nextCarriageTarget}, the carriages move, so the point is only
     * valid for the tick it was queried.</p>
     */
    Vec3 nextGroupTarget(Entity self, int dir);

    /**
     * Sentinel returned by {@link #groupGapWidth} when the gap can't be measured —
     * off-train, without a train mod, or when either carriage AABB is unresolvable.
     * Negative so it can never be confused with a real (clamped non-negative) gap;
     * callers fall back to the full sprint jump, the behaviour that shipped before
     * hops became gap-proportionate.
     */
    double UNKNOWN_GAP = -1.0;

    /**
     * The world-X clearance in blocks between this carriage group's bounding box and
     * the adjacent same-train group's in march direction {@code dir} — the physical gap a
     * mob must clear to cross — or {@link #UNKNOWN_GAP} if it can't be measured.
     *
     * <p>This is the same quantity Dungeon Train's own {@code CarriageGroupGap} debug HUD
     * displays, computed the same way, so the two agree on screen. DT targets ~0.4 blocks
     * (min 0.3, max 0.5) since its v0.471.0 seam tightening.</p>
     *
     * <p>Used by {@code GapLeap} to size the hop to the gap rather than always firing a full
     * sprint jump. Like {@link #nextGroupTarget} the carriages move, so this is a one-tick
     * snapshot — query it at the moment of launch (it is deliberately <em>not</em> re-queried
     * mid-flight; see {@code GapLeap#tickFlight}).</p>
     *
     * <p>A no-op default reporting {@link #UNKNOWN_GAP}, so {@link #ABSENT} and every
     * non-Dungeon-Train environment inherit the pre-existing full-jump behaviour unchanged.</p>
     */
    default double groupGapWidth(Entity self, int dir) { return UNKNOWN_GAP; }

    /**
     * If {@code self} is on a train and standing against a closed door, open it —
     * wooden doors directly, power-operated (iron/copper) doors by operating their
     * adjacent control. A no-op default (off-train environments do nothing); the
     * Dungeon-Train impl resolves the carriage's block-coordinate space, which is a
     * moving Sable sub-level whose blocks don't sit at the mob's world position.
     *
     * <p>Run as a per-tick reflex rather than a goal, because vanilla
     * {@code DoorInteractGoal}'s path-node + collision mechanism doesn't fire on a
     * moving sub-level — so doors on a carriage otherwise never open.</p>
     */
    default void openBlockingDoor(Entity self) {}

    /**
     * If {@code self} is on a train, stuck, and a soft fill block (ice/dirt/mud/moss/snow/log)
     * directly blocks its forward march, mine that block to clear the way and return
     * {@code true} (still mid-dig, or just broke one). A no-op default returning {@code false}
     * (off-train environments never dig); the Dungeon-Train impl resolves the carriage's
     * sub-level coordinate space — the blocks don't sit at the mob's world position — and paces
     * a realistic, tool-scaled break, exactly as {@link #openBlockingDoor} reaches for a door there.
     *
     * <p>Run as a per-tick reflex (after the goal selector), not a goal, for the same reason
     * doors are: an ordinary block-breaking goal can't see the moving sub-level's blocks.</p>
     */
    default boolean digObstructingBlock(Entity self) { return false; }

    /**
     * Map a world-space point into the coordinate frame {@code self}'s surrounding blocks live in, so
     * a goal can read, break and place them: the carriage's sub-level frame while {@code self} rides
     * a train (its blocks are not at the mob's world position), the world itself otherwise. Identity
     * by default. Dungeon Train locks carriage rotation, so directions are the same in both frames.
     */
    default Vec3 toBlockFrame(Entity self, Vec3 world) { return world; }

    /** Inverse of {@link #toBlockFrame}: a point in {@code self}'s block frame back in world space. */
    default Vec3 fromBlockFrame(Entity self, Vec3 frame) { return frame; }

    /**
     * Whether {@code other} stands among the same blocks as {@code self} (the same carriage group on a
     * train, always off one), so {@code other}'s position means something in {@code self}'s
     * {@link #toBlockFrame block frame}. {@code true} by default.
     */
    default boolean sharesBlockFrame(Entity self, Entity other) { return true; }

    /**
     * A world-space deck point on the carriage the mob can actually board <em>right
     * now</em> — an opening it can step/hop into (a flatbed section, or a gap in the
     * wall at least the mob's height) with solid floor beneath — or {@code null} when
     * the carriage is walled at the mob's position and no opening is currently
     * alongside. In that null case the recovery goal holds beside the moving train and
     * waits for an open carriage (flatbed / hole) to slide into reach rather than
     * bonking the wall.
     *
     * <p>Resolves the carriage's real blocks in its sub-level coordinate space (the
     * far-offset shipyard region, not the mob's apparent world position), so only the
     * Dungeon-Train impl returns non-null; every other environment keeps the
     * {@code null} default and the goal just hops straight on (no walls to clear).</p>
     *
     * @param self        the recovering mob, positioned beside the carriage at ~deck height
     * @param carriageBox the carriage's current world AABB (from {@link ReboardTarget#worldBox()})
     */
    default Vec3 boardingSpot(Entity self, AABB carriageBox) { return null; }

    /**
     * The way out of a hole in a carriage's floor.
     *
     * @param deck   the nearest deck point the mob can hop to
     * @param placeX middle of the open column, in the hole and clear of the rails, to put a block in
     * @param placeZ as {@code placeX}, across the train
     */
    record HoleExit(Vec3 deck, double placeX, double placeZ) {}

    /**
     * The way out if {@code self} is down in a hole in the carriage's floor: below the deck, inside the
     * train's sides, with an opening in reach along the track. {@code null} otherwise, and always without a
     * train mod.
     */
    default HoleExit holeExit(Entity self, AABB carriageBox) { return null; }

    /**
     * The hole in the carriage's floor that bars {@code self}'s way along the train, or {@code null} if there
     * is none near or there is a way round it. Always {@code null} without a train mod.
     *
     * @param dir which way along the train, {@code -1} or {@code +1}
     */
    default DeckHole holeAhead(Entity self, int dir) { return null; }

    /**
     * A block on {@code self}'s carriage group worth breaking for a bridge, or {@code null}, in its block frame
     * ({@link #toBlockFrame}). Never a floor, a roof, a door, or a wall block that would leave a gap to fall
     * out of. Always {@code null} without a train mod.
     *
     * @param allowedX which X, in the block frame, to look at
     * @param rank     how much a block is wanted: lower is better, negative is not at all
     */
    default BridgeBlockFinder.Source bridgeBlockSource(Entity self, IntPredicate allowedX, BlockRank rank) { return null; }

    /**
     * A block of the carriage that {@code self}, down in a hole in its floor, can reach and break to climb out
     * on, in the carriage's block frame, or {@code null}. A wall or something inside first; failing that a floor
     * block at the hole's edge, as long as there is still floor behind it. Always {@code null} without a train mod.
     */
    default BlockPos holeBlockSource(Entity self, AABB carriageBox, BlockRank rank) { return null; }

    /** The middle of {@code block} in the world, or {@code null} if {@code self} can't reach it from the hole. */
    default Vec3 holeBlockInReach(Entity self, AABB carriageBox, BlockPos block) { return null; }

    /**
     * The way out under the side of the train for {@code self}, down in a hole in the floor with no block to
     * climb on: {@code next} is the floor block to clear next, in the carriage's block frame, or {@code null}
     * once the way is open.
     *
     * @param to the point in the world to make for: the middle of the next cell, or beyond the train's side
     */
    record SideWay(BlockPos next, Vec3 to) {}

    /**
     * The way out sideways from a hole, on the side with less to clear, or {@code null} if there is none.
     * Always {@code null} without a train mod.
     *
     * @param mayBreak which blocks this mob may break
     */
    default SideWay holeSideWay(Entity self, java.util.function.Predicate<BlockPos> mayBreak) { return null; }

    /** See {@link #bridgeBlockSource}. */
    @FunctionalInterface
    interface BlockRank {
        int of(BlockState state, BlockPos pos);
    }

    /**
     * The middle of the deck straight across from where {@code self} stands on it, in world space, or
     * {@code null} if there isn't floor and open space all the way there. {@code null} by default.
     *
     * @param self        a mob that has just landed on the carriage
     * @param carriageBox the carriage's current world AABB (from {@link ReboardTarget#worldBox()})
     */
    default Vec3 deckMiddle(Entity self, AABB carriageBox) { return null; }

    /**
     * A carriage group's current world box plus its room range, for train-motion diagnostics and
     * edge-relative hop sizing. Vanilla types only, so the seam compiles on every loader.
     *
     * @param lowPIdx  the group's lowest room index (stable identity while the group exists)
     * @param highPIdx the group's highest room index
     */
    record GroupBox(int lowPIdx, int highPIdx, double minX, double maxX,
                    double minY, double minZ, double maxZ) {
        public int rooms() {
            return highPIdx - lowPIdx + 1;
        }
    }

    /** The group {@code self} rides (same resolution as {@link #isOnTrain}), or {@code null}. */
    default GroupBox groupBox(Entity self) { return null; }

    /**
     * The group whose world-X span <em>exactly</em> holds {@code self} (no X margin; Y/Z keep the
     * ride margin), or {@code null} — e.g. while the mob is over the seam between two groups.
     * Unlike {@link #groupBox} it tells adjacent groups apart at a tight seam.
     */
    default GroupBox groupBoxUnder(Entity self) { return null; }

    /** The adjacent same-train group in step direction {@code dir}, or {@code null}. */
    default GroupBox adjacentGroupBox(Entity self, int dir) { return null; }

    /**
     * No-op environment used whenever no train mod is active. Reports every
     * entity as not on a train, so confinement never engages.
     */
    TrainEnvironment ABSENT = new TrainEnvironment() {
        @Override public boolean isOnTrain(Entity self) { return false; }
        @Override public boolean sameTrain(Entity self, Entity candidate) { return false; }
        @Override public boolean sameTrain(Entity self, BlockPos candidatePos) { return false; }
        @Override public int carriageIndex(Entity self) { return NO_CARRIAGE; }
        @Override public Vec3 nextCarriageTarget(Entity self, int dir) { return null; }
        @Override public Vec3 nextGroupTarget(Entity self, int dir) { return null; }
        @Override public ReboardTarget nearestCarriage(Entity self, double radius) { return null; }
    };
}
