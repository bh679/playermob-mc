package games.brennan.playermob.neoforge.compat;

//? if >=26 {
/*// Dungeon Train ({@code dungeontrain}) is a NeoForge-1.21.1-only optional compile dependency
// (see neoforge/build.gradle.kts: the modCompileOnly + JOML deps attach on `mc == "1.21.1"` only).
// It does not exist for MC 26.x, so the real DT-backed environment below cannot compile there.
// On >=26 this becomes a harmless, never-instantiated stub: PlayerMobNeoForge.installDungeonTrain()
// is itself guarded to <26 (DT can never load on 26 anyway), so nothing references this class at
// runtime on 26. It still has to be a compilable TrainEnvironment in the source set, so the full
// interface is implemented with "not on a train" answers — identical behaviour to TrainEnvironment.ABSENT.
// Line comments only inside this >=26 block (no block comments — they cannot nest).
import games.brennan.playermob.compat.TrainEnvironment;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class DungeonTrainEnvironment implements TrainEnvironment {
    @Override public boolean isOnTrain(Entity self) { return false; }
    @Override public boolean sameTrain(Entity self, Entity candidate) { return false; }
    @Override public boolean sameTrain(Entity self, BlockPos candidatePos) { return false; }
    @Override public ReboardTarget nearestCarriage(Entity self, double radius) { return null; }
    @Override public int carriageIndex(Entity self) { return NO_CARRIAGE; }
    @Override public int spawnCarriageIndex(Entity self) { return NO_CARRIAGE; }
    @Override public Vec3 nextCarriageTarget(Entity self, int dir) { return null; }
    @Override public Vec3 nextGroupTarget(Entity self, int dir) { return null; }
    @Override public void openBlockingDoor(Entity self) {}
    @Override public boolean digObstructingBlock(Entity self) { return false; }
    @Override public Vec3 boardingSpot(Entity self, AABB carriageBox) { return null; }
}
*///?} else {
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.ship.ManagedShip;
import games.brennan.dungeontrain.ship.Shipyards;
import games.brennan.dungeontrain.train.Trains;
import games.brennan.playermob.PlayerMobConfig;
import games.brennan.playermob.compat.BridgeBlockFinder;
import games.brennan.playermob.compat.DeckHole;
import games.brennan.playermob.compat.DeckHoleFinder;
import games.brennan.playermob.compat.HoleSideWay;
import games.brennan.playermob.compat.PositionMemo;
import games.brennan.playermob.compat.TrainEnvironment;
import games.brennan.playermob.entity.goal.BoardingLeap;
import net.minecraft.world.phys.shapes.VoxelShape;
import games.brennan.playermob.entity.BlockSourcePolicy;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.DoorBlock;
import games.brennan.playermob.entity.StuckLadder;
import games.brennan.playermob.entity.DoorObstruction;
import games.brennan.playermob.entity.DoorStuckMonitor;
import games.brennan.playermob.entity.MiningMath;
import games.brennan.playermob.entity.PlayerMobEntity;
import games.brennan.playermob.entity.TrainDigPolicy;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.primitives.AABBdc;
import org.slf4j.Logger;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.IntPredicate;

/**
 * Dungeon Train-backed {@link TrainEnvironment}. The only class in PlayerMob that
 * references Dungeon Train ({@code dungeontrain}) symbols; instantiated solely from
 * inside the {@code ModList.isLoaded("dungeontrain")} guard in
 * {@code PlayerMobNeoForge}, so the JVM never classloads it (or the DT/JOML types it
 * imports) when Dungeon Train is absent.
 *
 * <p><b>Matching a mob to its carriage.</b> A carriage group is a moving Sable
 * sub-level, but a mob riding it stays in the <em>parent</em> {@link ServerLevel}
 * (Sable's "entities stick to sub-levels" model), so its {@code level()} is the
 * overworld and {@code getX/Y/Z} are world-space. {@code Shipyards.findAt} keys off
 * sub-level-local block storage and does not see a riding mob's world position, so we
 * instead test that position against each group's current world bounding box
 * ({@link games.brennan.dungeontrain.ship.ManagedShip#worldAABB()}) over
 * {@link Trains#allCarriages(ServerLevel)}. (This also fixes behaviour #1's
 * confinement, which used the non-working {@code findAt} path.)</p>
 *
 * <p><b>Room index.</b> One {@link games.brennan.dungeontrain.train.TrainTransformProvider}
 * exists per group and reports the group's pIdx range
 * ({@code getPIdx()}..{@code getGroupHighestPIdx()}). The train runs along world-X
 * with rooms laid head-to-tail, so a mob's signed carriage index is read by mapping
 * its world-X across that AABB onto the pIdx range. (Assumes the group is axis-aligned
 * along X, which Dungeon Train guarantees for a rigid group.)</p>
 *
 * <p><b>Doors.</b> A carriage's blocks live in the sub-level's coordinate space (the
 * same far-offset space the navigation paths in), not at the mob's apparent world
 * position — so door-opening converts the mob's position via
 * {@link games.brennan.dungeontrain.ship.ManagedShip#worldToShip}. Wooden and copper
 * doors are hand-openable and handled by {@link TrainDoorReflex} (path-aware toggling that
 * assumes the train's axis while marching, plus a try-a-door probe once the mob is wedged);
 * iron doors are redstone-only, so the mob
 * turns to a reachable button/lever it has line of sight to and swings to operate it. The
 * group-boundary door is left shut
 * (opening it would march the mob into the inter-group gap — behaviour #2), and
 * pressure-plate-controlled doors rely on the mob walking onto the plate.</p>
 *
 * <p>All queries are server-authoritative: every method first checks the entity is on
 * a {@link ServerLevel} and returns the "not on a train" answer otherwise.</p>
 */
public final class DungeonTrainEnvironment implements TrainEnvironment {

    /**
     * Inflate a carriage's world AABB by this many blocks when testing whether a mob
     * is "on" it — a mob on the floor or brushing a wall should still resolve. Small
     * enough not to claim a mob standing in the gap between groups.
     */
    private static final double RIDE_MARGIN = 1.0;

    /** Diagnostics for why a boarding spot could not be found (gated on debugSpawnLog). */
    private static final Logger LOGGER = LogUtils.getLogger();

    /** How far from an iron door to look for its button/lever control. */
    private static final int CONTROL_REACH = 3;

    /** Max eye-to-control distance for the mob to operate a control (≈ a player's block reach). */
    private static final double INTERACT_REACH = 4.5;
    private static final double INTERACT_REACH_SQR = INTERACT_REACH * INTERACT_REACH;

    /** Ticks the mob keeps facing — and punching at — a control it just operated, so it reads as deliberate. */
    private static final int CONTROL_GAZE_TICKS = 16;

    /**
     * Per-mob "keep looking at / swinging at the control I just operated" hint:
     * {@code {ticksLeft, dx, dy, dz}} where {@code (dx,dy,dz)} is the control's offset from the
     * mob's eyes. Stored mob-relative so the look tracks both the moving carriage and the mob's
     * own drift. Server-thread only; weak keys so entries vanish with the mob.
     */
    private static final Map<Entity, double[]> CONTROL_GAZE = new WeakHashMap<>();

    @Override
    public boolean isOnTrain(Entity self) {
        return carriageAt(self) != null;
    }

    @Override
    public boolean sameTrain(Entity self, Entity candidate) {
        if (self.level() != candidate.level()) {
            return false;
        }
        UUID mine = trainIdAt(self);
        return mine != null && mine.equals(trainIdAt(candidate));
    }

    @Override
    public boolean sameTrain(Entity self, BlockPos candidatePos) {
        if (!(self.level() instanceof ServerLevel level)) {
            return false;
        }
        UUID mine = trainIdAt(self);
        if (mine == null) {
            return false;
        }
        Trains.Carriage at = carriageAtPos(level,
            candidatePos.getX() + 0.5, candidatePos.getY() + 0.5, candidatePos.getZ() + 0.5);
        return at != null && mine.equals(at.provider().getTrainId());
    }

    // ---- Recovery (behaviour #2) -----------------------------------------

    @Override
    public TrainEnvironment.ReboardTarget nearestCarriage(Entity self, double radius) {
        if (!(self.level() instanceof ServerLevel level)) {
            return null;
        }
        double px = self.getX();
        double py = self.getY();
        double pz = self.getZ();
        double radiusSq = radius * radius;
        Trains.Carriage best = null;
        AABBdc bestBox = null;
        double bestDistSq = Double.MAX_VALUE;
        for (Trains.Carriage c : Trains.allCarriages(level)) {
            AABBdc bb = c.ship().worldAABB();
            // Skip a sub-level Sable hasn't ticked yet (null / zero-volume AABB) —
            // no resolvable world position to path toward.
            if (bb == null
                    || bb.maxX() <= bb.minX() || bb.maxY() <= bb.minY() || bb.maxZ() <= bb.minZ()) {
                continue;
            }
            double distSq = distanceSqToBox(px, py, pz, bb);
            if (distSq < bestDistSq && distSq <= radiusSq) {
                bestDistSq = distSq;
                best = c;
                bestBox = bb;
            }
        }
        if (best == null) {
            return null;
        }
        AABB worldBox = new AABB(
            bestBox.minX(), bestBox.minY(), bestBox.minZ(),
            bestBox.maxX(), bestBox.maxY(), bestBox.maxZ());
        // DT's target velocity is blocks/second (the m/s speed knob); the recovery
        // goal reasons in ticks, so convert to blocks/tick (20 tps).
        Vector3dc v = best.provider().getTargetVelocity();
        Vec3 velocity = new Vec3(v.x() / 20.0, v.y() / 20.0, v.z() / 20.0);
        return new TrainEnvironment.ReboardTarget(worldBox, velocity);
    }

    /** Columns to scan either side of the mob for a landing spot within {@link BoardingLeap#MAX_REACH}. */
    private static final int BOARD_SCAN = Mth.ceil(BoardingLeap.MAX_REACH);
    /** How much farther (blocks) a mob will leap to land away from the deck's open sides. */
    private static final double EDGE_LANDING_COST = 1.5;
    /** Floor needed (blocks) either side of a landing spot, along the train. */
    private static final double LANDING_MARGIN = 0.5;
    /** How far below a whole block a mob standing on the deck may read, as the carriage's box wobbles. */
    private static final double DECK_WOBBLE = 0.1;
    /** How far (blocks) a mob may step down on its way in: off the posts at a group's ends. */
    private static final int STEP_IN_DROP = 2;
    /** How finely the way in is checked: the corner of a frame is easy to step over. */
    private static final double CORRIDOR_SAMPLES_PER_BLOCK = 4.0;

    /**
     * How far ABOVE {@code deckY} to look for a carriage's standable floor. {@code deckY} is
     * {@code floor(carriage.minY)} — the TRACK level, the underside of the carriage — while the
     * deck a mob actually stands on sits a couple of blocks higher (floor blocks at deckY+1, walking
     * surface deckY+2 on a typical carriage). Scanning only deckY+1 found the common case and
     * reported "no floor" for anything with a raised deck, which is why every in-reach column was
     * being rejected.
     *
     * <p>Kept at 2, not higher: the scan takes the HIGHEST solid it finds, so reaching further up
     * starts returning wall tops as "floor" and would aim the mob at the top of a wall instead of
     * the deck inside it.</p>
     */
    private static final int FLOOR_SCAN_ABOVE_DECK = 2;

    @Override
    public Vec3 boardingSpot(Entity self, AABB carriageWorldBox) {
        if (!(self.level() instanceof ServerLevel level)) {
            return null;
        }
        Trains.Carriage c = nearestCarriageHandle(level, self.getX(), self.getY(), self.getZ());
        if (c == null) {
            return null;
        }
        AABBdc bb = c.ship().worldAABB();
        if (bb == null) {
            return null;
        }
        ManagedShip ship = c.ship();
        double mx = self.getX();
        double my = self.getY();
        double mz = self.getZ();
        int mobFootY = Mth.floor(my);
        int deckY = (int) Math.round(bb.minY()) - 1;   // rounded: minY wobbles around a whole block
        // From atop its tower the mob can drop into ANY carriage column it now sits above and
        // can reach in a leap: a flatbed / open-top section, a low or half wall, an opening
        // that clears its height, or an open group-end. Scan the interior columns within jump
        // reach and pick the nearest such landing spot whose approach corridor is also clear.
        int loX = Math.max(Mth.floor(bb.minX()), Mth.floor(mx) - BOARD_SCAN);
        int hiX = Math.min(Mth.ceil(bb.maxX()) - 1, Mth.floor(mx) + BOARD_SCAN);
        // Rounded: a face at -0.0000002 is column 0, not a phantom column -1 outside the train.
        int loZ = (int) Math.round(bb.minZ());
        int hiZ = (int) Math.round(bb.maxZ()) - 1;
        Vec3 best = null;
        double bestCost = Double.MAX_VALUE;
        int scanned = 0, rejReach = 0, rejNoFloor = 0, rejTooHigh = 0, rejMargin = 0, rejCorridor = 0;
        for (int xi = loX; xi <= hiX; xi++) {
            for (int zi = loZ; zi <= hiZ; zi++) {
                double wx = xi + 0.5;
                double wz = zi + 0.5;
                double hdx = wx - mx;
                double hdz = wz - mz;
                double horizSq = hdx * hdx + hdz * hdz;
                scanned++;
                if (horizSq > BoardingLeap.MAX_REACH * BoardingLeap.MAX_REACH) {
                    rejReach++;
                    continue;                               // out of jump reach
                }
                Double footY = dropInFootY(ship, level, wx, wz, deckY, mobFootY);
                if (footY == null) {
                    rejNoFloor++;
                    continue;
                }
                if (footY > mobFootY + 1) {
                    rejTooHigh++;
                    continue;                               // landing is higher than the mob can hop up to
                }
                // Require a FLOOR a little either side along the travel axis, so the mob doesn't come
                // down on the lip of a gap (carriage seam, open flatbed edge) and drop through. The
                // leap follows the train, so a small margin is enough; a whole block ruled out the end
                // platforms, the only way into a closed carriage. Only the floor matters here: asking
                // for headroom over the neighbours too would reject any landing beside a wall.
                if (!hasFloorNear(ship, level, wx - LANDING_MARGIN, wz, deckY)
                        || !hasFloorNear(ship, level, wx + LANDING_MARGIN, wz, deckY)) {
                    rejMargin++;
                    continue;
                }
                if (!corridorClear(ship, level, mx, mz, wx, wz, mobFootY,
                        footY > mobFootY ? 3 : 2, self.getBbWidth() / 2.0)) {
                    rejCorridor++;
                    continue;                               // a too-tall wall blocks the leap
                }
                double dy = footY - my;
                // The outermost columns are the deck's lip, where a landing mob slides straight off again.
                boolean lip = zi == loZ || zi == hiZ;
                double cost = Math.sqrt(horizSq + dy * dy) + (lip ? EDGE_LANDING_COST : 0.0);
                if (cost < bestCost) {
                    bestCost = cost;
                    best = new Vec3(wx, footY, wz);
                }
            }
        }
        if (best == null && PlayerMobConfig.debugSpawnLog() && self.tickCount % 20 == 0) {
            LOGGER.info("[BoardScan #{}] NO SPOT mobFootY={} deckY={} scanned={} reject: reach={} noFloor={} tooHigh={} margin={} corridor={}",
                self.getId(), mobFootY, deckY, scanned, rejReach, rejNoFloor, rejTooHigh, rejMargin, rejCorridor);
        }
        return best;
    }

    @Override
    public Vec3 deckMiddle(Entity self, AABB carriageWorldBox) {
        if (!(self.level() instanceof ServerLevel level)) {
            return null;
        }
        Trains.Carriage c = nearestCarriageHandle(level, self.getX(), self.getY(), self.getZ());
        if (c == null || c.ship().worldAABB() == null) {
            return null;
        }
        ManagedShip ship = c.ship();
        double x = self.getX();
        double z = self.getZ();
        double middleZ = (ship.worldAABB().minZ() + ship.worldAABB().maxZ()) / 2.0;
        int footY = Mth.floor(self.getY() + DECK_WOBBLE);
        double halfWidth = self.getBbWidth() / 2.0;
        int steps = Math.max(1, Mth.ceil(Math.abs(middleZ - z) * CORRIDOR_SAMPLES_PER_BLOCK));
        for (int i = 1; i <= steps; i++) {
            double stepZ = Mth.lerp(i / (double) steps, z, middleZ);
            if (!deckHolds(ship, level, x, stepZ, footY, halfWidth) || !roomToStand(ship, level, x, stepZ, footY, halfWidth)) {
                return null;
            }
        }
        return new Vec3(x, self.getY(), middleZ);
    }

    /**
     * True if there is floor under some part of a mob at {@code (wx, wz)}, no more than {@link #STEP_IN_DROP}
     * below its feet. Blocks are read at their middle: read at their bottom, the box's wobble makes a block
     * come out as the one below it.
     */
    private static boolean deckHolds(ManagedShip ship, ServerLevel level, double wx, double wz, int footY, double halfWidth) {
        for (int down = 0; down <= STEP_IN_DROP; down++) {
            double wy = footY - down - 0.5;
            if (shipSolid(ship, level, wx, wy, wz) || shipSolid(ship, level, wx - halfWidth, wy, wz)
                    || shipSolid(ship, level, wx + halfWidth, wy, wz)) {
                return true;
            }
        }
        return false;
    }

    /** True if a mob at {@code (wx, wz)} with its feet in block {@code footY} touches nothing solid. Read as in {@link #deckHolds}. */
    private static boolean roomToStand(ManagedShip ship, ServerLevel level, double wx, double wz, int footY, double halfWidth) {
        for (int up = 0; up < 2; up++) {
            double wy = footY + up + 0.5;
            if (shipSolid(ship, level, wx - halfWidth, wy, wz - halfWidth) || shipSolid(ship, level, wx - halfWidth, wy, wz + halfWidth)
                    || shipSolid(ship, level, wx + halfWidth, wy, wz - halfWidth) || shipSolid(ship, level, wx + halfWidth, wy, wz + halfWidth)) {
                return false;
            }
        }
        return true;
    }

    /** Columns each way along the train to look for the edge of a hole in the floor. */
    private static final int HOLE_SCAN_LENGTH = 9;
    /** The same across it. */
    private static final int HOLE_SCAN_WIDTH = 5;
    /** Columns from the deck to jump from: near enough to leap across. */
    private static final int HOLE_REACH = 2;
    /** How far from its eyes a mob in a hole breaks a block, squared. */
    private static final double BREAK_REACH_SQR = 3.5 * 3.5;
    /** How far below the floor of the train the ground may be for a mob to drop off beside it. */
    private static final int SIDE_DROP = 6;
    /** Half a block and half a mob, and a little for the block going down ahead of its owner. */
    private static final double TAKEN_DISTANCE = 0.95;
    /** A mob on a moving train sinks into what it stands on by up to 0.1. */
    private static final double SINK_DEPTH = 0.15;
    /** Deepest below the deck's surface a mob in a hole stands: on the track, two blocks down. */
    private static final double HOLE_DEPTH = 2.75;

    @Override
    public TrainEnvironment.HoleExit holeExit(Entity self, AABB carriageWorldBox) {
        if (!(self.level() instanceof ServerLevel level)) {
            return null;
        }
        double mx = self.getX();
        double mz = self.getZ();
        // Cheap checks first: this runs every tick of every recovery.
        // Rounded: minY wobbles around a whole block. For the same reason the carriage is sampled half a
        // block up, never on the boundary, where a carriage at 78.00004 reads one cell too low.
        int floorY = (int) Math.round(carriageWorldBox.minY);
        double depth = floorY + 1 - self.getY();
        if (depth < 0.05 || depth > HOLE_DEPTH
                || mx < carriageWorldBox.minX || mx > carriageWorldBox.maxX
                || mz < carriageWorldBox.minZ || mz > carriageWorldBox.maxZ) {
            if (logsHoleScan(self)) {
                LOGGER.info("[HoleScan #{}] not under the train: pos={} box={}", self.getId(), self.position(), carriageWorldBox);
            }
            return null;
        }
        Trains.Carriage c = nearestCarriageHandle(level, mx, self.getY(), mz);
        AABBdc bb = c == null ? null : c.ship().worldAABB();
        if (bb == null) {
            return null;
        }
        ManagedShip ship = c.ship();
        // Columns of the carriage's own grid, which slides through the world's along X.
        double gridX = bb.minX() + Mth.floor(mx - bb.minX()) + 0.5;
        double gridZ = Math.round(bb.minZ()) + Mth.floor(mz - Math.round(bb.minZ())) + 0.5;
        // The nearest open track with deck in reach, not just the way out from where the mob stands: a blast
        // clears more floor than a leap covers, and leaves bits of wall that shut a corner of the hole off.
        List<Entity> ahead = aheadInHole(self, level, carriageWorldBox, floorY);
        double half = self.getBbWidth() / 2.0;
        if (isOnBlockInHole(self, ship, level, floorY)) {
            // Up on its block already, so the way out is from right here. The search below would skip this
            // spot, as its track is taken now, and send the mob leaping along a path checked for another.
            Vec3 fromHere = deckInReach(ship, level, bb, gridX, gridZ, mx, floorY, mz, half);
            if (fromHere != null) {
                return new TrainEnvironment.HoleExit(fromHere, mx, mz);
            }
        }
        Vec3 deck = null;
        Vec3 place = null;
        double placeCost = Double.MAX_VALUE;
        for (int dx = -HOLE_SCAN_LENGTH; dx <= HOLE_SCAN_LENGTH; dx++) {
            for (int dz = -HOLE_SCAN_WIDTH; dz <= HOLE_SCAN_WIDTH; dz++) {
                double wx = gridX + dx;
                double wz = gridZ + dz;
                double cost = Math.hypot(wx - mx, wz - mz);
                if (cost >= placeCost || !isInside(bb, wx, wz) || !isOpenOverTrack(ship, level, wx, floorY, wz)
                        || isTaken(ahead, wx, wz)) {
                    continue;
                }
                Vec3 spot = deckInReach(ship, level, bb, wx, wz, wx, floorY, wz, half);
                if (spot != null) {
                    placeCost = cost;
                    place = new Vec3(wx, floorY, wz);
                    deck = spot;
                }
            }
        }
        if (logsHoleScan(self)) {
            LOGGER.info("[HoleScan #{}] pos={} box={} deck={} place={}", self.getId(), self.position(),
                    carriageWorldBox, deck, place);
        }
        return deck == null || place == null ? null : new TrainEnvironment.HoleExit(deck, place.x, place.z);
    }

    @Override
    public DeckHole holeAhead(Entity self, int dir) {
        Trains.Carriage c = carriageAt(self);
        AABBdc bb = c == null ? null : c.ship().worldAABB();
        if (bb == null || !(self.level() instanceof ServerLevel level)) {
            return null;
        }
        ManagedShip ship = c.ship();
        Vector3d at = ship.worldToShip(new Vector3d(self.getX(), self.getY() + DECK_WOBBLE, self.getZ()));
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        return DeckHoleFinder.find((x, y, z) -> heightOf(level, cell.set(x, y, z)),
                deckOf(ship, bb),
                BlockPos.containing(at.x, at.y, at.z), dir);
    }

    @Override
    public BridgeBlockFinder.Source bridgeBlockSource(Entity self, IntPredicate allowedX, BlockRank rank) {
        Trains.Carriage c = carriageAt(self);
        AABBdc bb = c == null ? null : c.ship().worldAABB();
        if (bb == null || !(self.level() instanceof ServerLevel level)) {
            return null;
        }
        BridgeBlockFinder.Room room = roomOf(c, bb);
        if (room == null) {
            return null;
        }
        Vector3d at = c.ship().worldToShip(new Vector3d(self.getX(), self.getY() + DECK_WOBBLE, self.getZ()));
        return BridgeBlockFinder.find(cellsOf(level, rank), room, BlockPos.containing(at.x, at.y, at.z), allowedX);
    }

    @Override
    public BlockPos holeBlockSource(Entity self, AABB carriageWorldBox, BlockRank rank) {
        if (!(self.level() instanceof ServerLevel level)) {
            return null;
        }
        Trains.Carriage c = nearestCarriageHandle(level, self.getX(), self.getY(), self.getZ());
        AABBdc bb = c == null ? null : c.ship().worldAABB();
        BridgeBlockFinder.Room room = bb == null ? null : roomOf(c, bb);
        if (room == null) {
            return null;
        }
        ManagedShip ship = c.ship();
        Vec3 eye = inShip(ship, self.getEyePosition());
        return BridgeBlockFinder.findFromHole(cellsOf(level, rank), room, BlockPos.containing(eye),
                pos -> reaches(self, level, eye, pos), pos -> isClearOfMobs(self, level, ship, pos));
    }

    @Override
    public Vec3 holeBlockInReach(Entity self, AABB carriageWorldBox, BlockPos block) {
        if (!(self.level() instanceof ServerLevel level) || level.getBlockState(block).isAir()) {
            return null;
        }
        Trains.Carriage c = nearestCarriageHandle(level, self.getX(), self.getY(), self.getZ());
        if (c == null || !reaches(self, level, inShip(c.ship(), self.getEyePosition()), block)) {
            return null;
        }
        Vector3d middle = c.ship().shipToWorld(new Vector3d(block.getX() + 0.5, block.getY() + 0.5, block.getZ() + 0.5));
        return new Vec3(middle.x, middle.y, middle.z);
    }

    @Override
    public TrainEnvironment.SideWay holeSideWay(Entity self, java.util.function.Predicate<BlockPos> mayBreak) {
        if (!(self.level() instanceof ServerLevel level)) {
            return null;
        }
        Trains.Carriage c = nearestCarriageHandle(level, self.getX(), self.getY(), self.getZ());
        AABBdc bb = c == null ? null : c.ship().worldAABB();
        if (bb == null) {
            return null;
        }
        ManagedShip ship = c.ship();
        DeckHoleFinder.Deck deck = deckOf(ship, bb);
        Vec3 at = inShip(ship, self.position());
        BlockPos feet = new BlockPos(Mth.floor(at.x), deck.floorY(), Mth.floor(at.z));
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        HoleSideWay.Way way = HoleSideWay.find(
                (x, y, z) -> !level.getBlockState(cell.set(x, y, z)).getCollisionShape(level, cell).isEmpty(),
                deck, feet, pos -> level.getBlockState(pos).getDestroySpeed(level, pos) >= 0 && mayBreak.test(pos),
                pos -> !isClearOfMobs(self, level, ship, pos),
                z -> hasGroundUnder(level, ship.shipToWorld(new Vector3d(feet.getX() + 0.5, deck.floorY(), z + 0.5))));
        if (way == null) {
            return null;
        }
        Vector3d to = ship.shipToWorld(new Vector3d(feet.getX() + 0.5, deck.floorY(), way.toZ() + 0.5));
        return new TrainEnvironment.SideWay(way.next(), new Vec3(to.x, to.y, to.z));
    }

    /** Ground near enough below to climb back from; the track also runs over deep valleys and the void. */
    private static boolean hasGroundUnder(ServerLevel level, Vector3d at) {
        BlockPos.MutableBlockPos cell = BlockPos.containing(at.x, at.y, at.z).mutable();
        for (int i = 0; i < SIDE_DROP; i++, cell.move(0, -1, 0)) {
            if (!level.getBlockState(cell).getCollisionShape(level, cell).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static Vec3 inShip(ManagedShip ship, Vec3 world) {
        Vector3d at = ship.worldToShip(new Vector3d(world.x, world.y, world.z));
        return new Vec3(at.x, at.y, at.z);
    }

    /** Near enough to {@code eye}, with nothing in between. All in the carriage's block frame. */
    private static boolean reaches(Entity self, ServerLevel level, Vec3 eye, BlockPos block) {
        Vec3 middle = Vec3.atCenterOf(block);
        return eye.distanceToSqr(middle) <= BREAK_REACH_SQR
                && level.clip(new ClipContext(eye, middle, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, self))
                        .getBlockPos().equals(block);
    }

    /** True if nobody but {@code self} stands on this block of the floor, or next to it. */
    private static boolean isClearOfMobs(Entity self, ServerLevel level, ManagedShip ship, BlockPos floor) {
        Vector3d top = ship.shipToWorld(new Vector3d(floor.getX() + 0.5, floor.getY() + 1.0, floor.getZ() + 0.5));
        AABB above = new AABB(top.x - 0.8, top.y - 0.2, top.z - 0.8, top.x + 0.8, top.y + 1.5, top.z + 0.8);
        return level.getEntities(self, above, e -> e.blocksBuilding && e.isAlive()).isEmpty();
    }

    /** The inside of a carriage group, or {@code null} if its layout is unknown: then no wall may be lost. */
    private static BridgeBlockFinder.Room roomOf(Trains.Carriage c, AABBdc bb) {
        int length = c.provider().dims().length();
        Integer startX = carriagesStartX(c, length);
        if (startX == null) {
            return null;
        }
        DeckHoleFinder.Deck deck = deckOf(c.ship(), bb);
        return new BridgeBlockFinder.Room(deck, deck.floorY() + c.provider().dims().height() - 1, x -> {
            int column = Math.floorMod(x - startX, length);
            return column == 0 || column == length - 1;
        });
    }

    private static BridgeBlockFinder.Cells cellsOf(ServerLevel level, BlockRank rank) {
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        return new BridgeBlockFinder.Cells() {
            @Override
            public boolean isSolid(int x, int y, int z) {
                BlockState state = level.getBlockState(cell.set(x, y, z));
                return state.getBlock() instanceof DoorBlock || heightOf(level, cell) > 0.5;
            }

            @Override
            public int rank(BlockPos pos) {
                BlockState state = level.getBlockState(pos);
                return state.hasBlockEntity() || state.getDestroySpeed(level, pos) < 0 ? -1 : rank.of(state, pos);
            }
        };
    }

    /** The extent of a carriage group in its own block frame. */
    private static DeckHoleFinder.Deck deckOf(ManagedShip ship, AABBdc bb) {
        // Read half a block in, never on a boundary, which the train's wobble moves about.
        Vector3d low = ship.worldToShip(new Vector3d(bb.minX() + 0.5, Math.round(bb.minY()) + 0.5, bb.minZ() + 0.5));
        Vector3d high = ship.worldToShip(new Vector3d(bb.maxX() - 0.5, bb.minY() + 0.5, bb.maxZ() - 0.5));
        return new DeckHoleFinder.Deck(Mth.floor(low.y), Mth.floor(low.x), Mth.floor(high.x), Mth.floor(low.z), Mth.floor(high.z));
    }

    /** How high the block in this cell stands, as something to walk on or into. A door counts as open: mobs open them. */
    private static double heightOf(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || state.getBlock() instanceof DoorBlock) {
            return 0.0;
        }
        if (!state.getFluidState().isEmpty()) {
            return 1.0;   // water in a floor is swum across, not fallen through
        }
        VoxelShape shape = state.getCollisionShape(level, pos);
        return shape.isEmpty() ? 0.0 : shape.max(Direction.Axis.Y);
    }

    /** True if the mob is level with the top of a full block on the track, with no carriage floor above it. */
    private static boolean isOnBlockInHole(Entity self, ManagedShip ship, ServerLevel level, int floorY) {
        BlockPos under = BlockPos.containing(self.getX(), floorY - 1, self.getZ());
        return self.getY() >= floorY - SINK_DEPTH
                && level.getBlockState(under).isFaceSturdy(level, under, Direction.UP)
                && shipPassable(ship, level, self.getX(), floorY + 0.5, self.getZ());
    }

    /**
     * The nearest deck a mob on a block at {@code (fromX, fromZ)} can leap to, or null. {@code gridX} and
     * {@code gridZ} are the middle of the carriage column that point is in.
     */
    private static Vec3 deckInReach(ManagedShip ship, ServerLevel level, AABBdc bb, double gridX, double gridZ,
                                    double fromX, int floorY, double fromZ, double halfWidth) {
        Vec3 deck = null;
        double deckCost = Double.MAX_VALUE;
        for (int dx = -HOLE_REACH; dx <= HOLE_REACH; dx++) {
            for (int dz = -HOLE_REACH; dz <= HOLE_REACH; dz++) {
                double wx = gridX + dx;
                double wz = gridZ + dz;
                double cost = Math.hypot(wx - fromX, wz - fromZ);
                if (cost < deckCost && isInside(bb, wx, wz) && isDeckBeside(ship, level, wx, floorY, wz)
                        && corridorClear(ship, level, fromX, fromZ, wx, wz, floorY + 1.5, 2, halfWidth)) {
                    deckCost = cost;
                    deck = new Vec3(wx, floorY + 1.0, wz);
                }
            }
        }
        return deck;
    }

    /**
     * Everything down there that {@code self} gives way to. A block can't go where something stands, and mobs
     * keeping pace with the train on the same spot would block each other for good; of two player mobs, the
     * one with the lower id stays.
     */
    private static List<Entity> aheadInHole(Entity self, ServerLevel level, AABB box, int floorY) {
        AABB under = new AABB(Math.max(box.minX, self.getX() - HOLE_SCAN_LENGTH), floorY - 2.0, box.minZ,
                Math.min(box.maxX, self.getX() + HOLE_SCAN_LENGTH), floorY, box.maxZ);
        return level.getEntities(self, under, e -> e.blocksBuilding && e.isAlive()
                && !(e instanceof PlayerMobEntity && e.getId() > self.getId()));
    }

    /** True if one of {@code others} is close enough to be in the way of a block in this column. */
    private static boolean isTaken(List<Entity> others, double wx, double wz) {
        for (Entity e : others) {
            if (Math.abs(e.getX() - wx) < TAKEN_DISTANCE && Math.abs(e.getZ() - wz) < TAKEN_DISTANCE) {
                return true;
            }
        }
        return false;
    }

    private static boolean logsHoleScan(Entity self) {
        return PlayerMobConfig.debugSpawnLog() && self.tickCount % 20 == 0;
    }

    private static boolean isInside(AABBdc bb, double wx, double wz) {
        return wx >= bb.minX() && wx <= bb.maxX() && wz >= bb.minZ() && wz <= bb.maxZ();
    }

    /** True if the carriage has no floor here and the track below has room for a block (rails do not). */
    private static boolean isOpenOverTrack(ManagedShip ship, ServerLevel level, double wx, int floorY, double wz) {
        return shipPassable(ship, level, wx, floorY + 0.5, wz)
            && level.getBlockState(BlockPos.containing(wx, floorY - 1, wz)).canBeReplaced();
    }

    /** True if a mob can stand on the deck's floor in this column. */
    private static boolean isDeckBeside(ManagedShip ship, ServerLevel level, double wx, int floorY, double wz) {
        return shipSolid(ship, level, wx, floorY + 0.5, wz) && !shipTall(ship, level, wx, floorY + 0.5, wz)
            && columnClear(ship, level, wx, wz, floorY + 1.5, 2);
    }

    /**
     * Feet Y to land if the mob — standing at {@code mobFootY} atop its tower — can drop into
     * the carriage column at world {@code (wx, wz)}: a standable floor near the deck, with the
     * whole column OPEN (no collision) from that floor up through the mob's height, so nothing
     * (roof, full-height wall) blocks the drop. Covers flatbeds, open tops, low/half walls, an
     * opening that clears the mob's height, and open group-ends. {@code null} if the column is
     * roofed/walled above the mob. Reads go through {@link ManagedShip#worldToShip} — the
     * carriage's blocks live in its sub-level coordinate space.
     */
    /**
     * True if the carriage column at world {@code (wx, wz)} has something solid to stand on near
     * deck level. Floor only — no headroom requirement — so it can be used to check that the cells
     * either side of a landing are also ground, without demanding they be open above.
     */
    private static boolean hasFloorNear(ManagedShip ship, ServerLevel level,
                                        double wx, double wz, int deckY) {
        for (int fy = deckY + FLOOR_SCAN_ABOVE_DECK; fy >= deckY - 1; fy--) {
            if (shipSolid(ship, level, wx, fy, wz)) {
                return true;
            }
        }
        return false;
    }

    private static Double dropInFootY(ManagedShip ship, ServerLevel level,
                                      double wx, double wz, int deckY, int mobFootY) {
        Integer floorY = null;
        for (int fy = deckY + FLOOR_SCAN_ABOVE_DECK; fy >= deckY - 1; fy--) {
            if (shipSolid(ship, level, wx, fy, wz)) {
                floorY = fy;
                break;
            }
        }
        if (floorY == null || shipTall(ship, level, wx, floorY, wz)) {
            return null;                                    // nothing to land on, or only a railing
        }
        int footY = floorY + 1;
        // Clear for the MOB'S OWN HEIGHT at the landing — enough that it can stand there. This
        // used to scan all the way up to the mob's current feet, which made every extra block of
        // tower STRICTER: a taller tower demanded a taller clear column and rejected landings that
        // were perfectly fine to stand in, so climbing higher actively hurt the odds of boarding.
        // The approach itself is corridorClear's job — it tests the way in at the mob's height, so
        // a roof between the mob and the column is still caught there.
        int top = footY + 1;
        for (int y = footY; y <= top; y++) {
            if (shipSolid(ship, level, wx, y, wz)) {
                return null;
            }
        }
        return (double) footY;
    }

    /**
     * The straight horizontal corridor from {@code (fromX,fromZ)} to {@code (toX,toZ)} is open for
     * {@code height} cells up from {@code y}, for all four corners of the mob — so it can move in at its
     * tower height without catching a wall/roof on the way to the landing column. The corners matter on a
     * slanted leap: the middle clears a door frame that the shoulder hits. It must also come in through
     * this carriage's own side: past its end is the next carriage, whose walls are not in {@code ship}.
     */
    private static boolean corridorClear(ManagedShip ship, ServerLevel level, double fromX, double fromZ,
                                         double toX, double toZ, double y, int height, double halfWidth) {
        double dx = toX - fromX;
        double dz = toZ - fromZ;
        AABBdc bb = ship.worldAABB();
        int steps = Math.max(1, (int) Math.ceil(Math.sqrt(dx * dx + dz * dz) * CORRIDOR_SAMPLES_PER_BLOCK));
        for (int i = 1; i <= steps; i++) {
            double t = i / (double) steps;
            double cx = fromX + dx * t;
            double cz = fromZ + dz * t;
            boolean overTrain = cz + halfWidth > bb.minZ() && cz - halfWidth < bb.maxZ();
            if (!overTrain) {
                continue;
            }
            if (cx - halfWidth < bb.minX() || cx + halfWidth > bb.maxX()
                    || !columnClear(ship, level, cx - halfWidth, cz - halfWidth, y, height)
                    || !columnClear(ship, level, cx - halfWidth, cz + halfWidth, y, height)
                    || !columnClear(ship, level, cx + halfWidth, cz - halfWidth, y, height)
                    || !columnClear(ship, level, cx + halfWidth, cz + halfWidth, y, height)) {
                return false;
            }
        }
        return true;
    }

    /** {@code height} open cells up from {@code y}, and one more over a railing, for the top of the jump. */
    private static boolean columnClear(ManagedShip ship, ServerLevel level,
                                       double wx, double wz, double y, int height) {
        int needed = shipTall(ship, level, wx, y - 1, wz) ? height + 1 : height;
        for (int up = 0; up < needed; up++) {
            if (shipSolid(ship, level, wx, y + up, wz)) {
                return false;
            }
        }
        return true;
    }

    /** True if the carriage has no collision at world cell {@code (wx,wy,wz)} (air / passable). */
    private static boolean shipPassable(ManagedShip ship, ServerLevel level, double wx, double wy, double wz) {
        Vector3d s = ship.worldToShip(new Vector3d(wx, wy, wz));
        BlockPos p = BlockPos.containing(s.x, s.y, s.z);
        return level.getBlockState(p).getCollisionShape(level, p).isEmpty();
    }

    /** True if the block at world cell {@code (wx,wy,wz)} stands taller than its cell: a fence or wall. */
    private static boolean shipTall(ManagedShip ship, ServerLevel level, double wx, double wy, double wz) {
        Vector3d s = ship.worldToShip(new Vector3d(wx, wy, wz));
        BlockPos p = BlockPos.containing(s.x, s.y, s.z);
        VoxelShape shape = level.getBlockState(p).getCollisionShape(level, p);
        return !shape.isEmpty() && shape.max(Direction.Axis.Y) > 1.0;
    }

    /** True if the carriage has a standable (collidable) block at world cell {@code (wx,wy,wz)}. */
    private static boolean shipSolid(ManagedShip ship, ServerLevel level, double wx, double wy, double wz) {
        return !shipPassable(ship, level, wx, wy, wz);
    }

    /** Nearest carriage to {@code (px,py,pz)} with a valid world box (no radius bound), or null. */
    private static Trains.Carriage nearestCarriageHandle(ServerLevel level, double px, double py, double pz) {
        Trains.Carriage best = null;
        double bestDistSq = Double.MAX_VALUE;
        for (Trains.Carriage c : Trains.allCarriages(level)) {
            AABBdc bb = c.ship().worldAABB();
            if (bb == null
                    || bb.maxX() <= bb.minX() || bb.maxY() <= bb.minY() || bb.maxZ() <= bb.minZ()) {
                continue;
            }
            double distSq = distanceSqToBox(px, py, pz, bb);
            if (distSq < bestDistSq) {
                bestDistSq = distSq;
                best = c;
            }
        }
        return best;
    }

    // ---- Carriage exploration (behaviour #3) -----------------------------

    @Override
    public int carriageIndex(Entity self) {
        Trains.Carriage c = carriageAt(self);
        return c == null ? NO_CARRIAGE : roomPidx(c, self.getX());
    }

    @Override
    public int spawnCarriageIndex(Entity self) {
        if (!(self.level() instanceof ServerLevel level)) {
            return NO_CARRIAGE;
        }
        // A mob already riding sits at world coords — the normal world-AABB path resolves it.
        int worldIdx = carriageIndex(self);
        if (worldIdx != NO_CARRIAGE) {
            return worldIdx;
        }
        // A just-spawned mob (Dungeon Train moveTo's it before finalizeSpawn) sits at the
        // carriage's sub-level / shipyard coordinates, not its world position. Resolve the
        // owning ship there and read its group's base pIdx — precise enough for a wide depth
        // band, and it avoids re-deriving room geometry in sub-level space.
        ManagedShip ship = Shipyards.of(level).findAt(self.blockPosition());
        if (ship == null) {
            return NO_CARRIAGE;
        }
        for (Trains.Carriage c : Trains.allCarriages(level)) {
            if (ship.equals(c.ship())) {
                return c.provider().getPIdx();
            }
        }
        return NO_CARRIAGE;
    }

    @Override
    public Vec3 nextCarriageTarget(Entity self, int dir) {
        Trains.Carriage c = carriageAt(self);
        if (c == null) {
            return null;
        }
        AABBdc bb = c.ship().worldAABB();
        if (bb == null) {
            return null;
        }
        int low = c.provider().getPIdx();
        int high = c.provider().getGroupHighestPIdx();
        int target = roomPidx(c, self.getX()) + dir;
        if (target < low || target > high) {
            return null; // next room is in another group — physical gap, behaviour #2
        }
        double roomLen = (bb.maxX() - bb.minX()) / (high - low + 1);
        // Centre of the target room in the carriage's *current* world position;
        // recomputed each tick by the caller, so it tracks the moving carriage.
        double targetX = bb.minX() + (target - low + 0.5) * roomLen;
        double centerZ = (bb.minZ() + bb.maxZ()) / 2.0;
        return new Vec3(targetX, self.getY(), centerZ);
    }

    /**
     * The adjacent group of the <em>same</em> train, just beyond {@code current}'s boundary in
     * {@code dir}: marching down ({@code dir < 0}) the same-train group whose rooms sit entirely
     * below ours, nearest to the gap; marching up ({@code dir > 0}), the nearest one above.
     * pIdx is monotonic along world-X across the whole train, so the current group is excluded
     * automatically by these range tests. {@code null} at the genuine end of the train.
     *
     * <p>Shared by {@link #nextGroupTarget} (which aims at a room in it) and
     * {@link #groupGapWidth} (which measures the clearance to it), so the two can never
     * disagree about <em>which</em> group is being crossed to.</p>
     */
    private static Trains.Carriage adjacentGroup(ServerLevel level, Trains.Carriage current, int dir) {
        UUID trainId = current.provider().getTrainId();
        int myLow = current.provider().getPIdx();
        int myHigh = current.provider().getGroupHighestPIdx();

        Trains.Carriage best = null;
        for (Trains.Carriage c : Trains.allCarriages(level)) {
            if (c == current || !trainId.equals(c.provider().getTrainId())) {
                continue;
            }
            int cLow = c.provider().getPIdx();
            int cHigh = c.provider().getGroupHighestPIdx();
            if (dir < 0) {
                if (cHigh < myLow && (best == null || cHigh > best.provider().getGroupHighestPIdx())) {
                    best = c;
                }
            } else {
                if (cLow > myHigh && (best == null || cLow < best.provider().getPIdx())) {
                    best = c;
                }
            }
        }
        return best;
    }

    @Override
    public double groupGapWidth(Entity self, int dir) {
        if (!(self.level() instanceof ServerLevel level)) {
            return UNKNOWN_GAP;
        }
        Trains.Carriage current = carriageAt(self);
        if (current == null) {
            return UNKNOWN_GAP;
        }
        Trains.Carriage best = adjacentGroup(level, current, dir);
        if (best == null) {
            return UNKNOWN_GAP; // genuine end of the train this way
        }
        AABBdc mine = current.ship().worldAABB();
        AABBdc theirs = best.ship().worldAABB();
        if (mine == null || theirs == null) {
            return UNKNOWN_GAP;
        }
        // Marching down we sit above them, so the clearance is our min minus their max;
        // marching up, the reverse. The same minX/maxX subtraction Dungeon Train's own
        // CarriageGroupGap debug HUD uses, so the two agree on screen.
        double gap = dir < 0 ? mine.minX() - theirs.maxX()
                             : theirs.minX() - mine.maxX();
        // Clamp: overlapping or jittering AABBs must not yield a negative, which would read
        // as UNKNOWN_GAP and silently restore the full sprint jump.
        return Math.max(0.0, gap);
    }

    @Override
    public Vec3 nextGroupTarget(Entity self, int dir) {
        if (!(self.level() instanceof ServerLevel level)) {
            return null;
        }
        Trains.Carriage current = carriageAt(self);
        if (current == null) {
            return null;
        }
        Trains.Carriage best = adjacentGroup(level, current, dir);
        if (best == null) {
            return null; // genuine end of the train this way
        }
        AABBdc bb = best.ship().worldAABB();
        if (bb == null) {
            return null;
        }
        int bLow = best.provider().getPIdx();
        int bHigh = best.provider().getGroupHighestPIdx();
        int rooms = bHigh - bLow + 1;
        if (rooms <= 0) {
            return null;
        }
        // The room facing the gap: the high-pIdx (max-X) room when we approach from
        // above (dir < 0), the low-pIdx (min-X) room when we approach from below.
        int room = dir < 0 ? bHigh : bLow;
        double roomLen = (bb.maxX() - bb.minX()) / rooms;
        double targetX = bb.minX() + (room - bLow + 0.5) * roomLen;
        double centerZ = (bb.minZ() + bb.maxZ()) / 2.0;
        return new Vec3(targetX, self.getY(), centerZ);
    }

    @Override
    public GroupBox groupBox(Entity self) {
        return toGroupBox(carriageAt(self));
    }

    @Override
    public GroupBox groupBoxUnder(Entity self) {
        if (!(self.level() instanceof ServerLevel level)) {
            return null;
        }
        double x = self.getX(), y = self.getY(), z = self.getZ();
        for (Trains.Carriage c : Trains.allCarriages(level)) {
            AABBdc bb = c.ship().worldAABB();
            if (bb != null && x >= bb.minX() && x <= bb.maxX()
                && y >= bb.minY() - RIDE_MARGIN && y <= bb.maxY() + RIDE_MARGIN
                && z >= bb.minZ() - RIDE_MARGIN && z <= bb.maxZ() + RIDE_MARGIN) {
                return toGroupBox(c);
            }
        }
        return null;
    }

    @Override
    public GroupBox adjacentGroupBox(Entity self, int dir) {
        if (!(self.level() instanceof ServerLevel level)) {
            return null;
        }
        Trains.Carriage current = carriageAt(self);
        return current == null ? null : toGroupBox(adjacentGroup(level, current, dir));
    }

    private static GroupBox toGroupBox(Trains.Carriage c) {
        if (c == null) {
            return null;
        }
        AABBdc bb = c.ship().worldAABB();
        if (bb == null) {
            return null;
        }
        return new GroupBox(c.provider().getPIdx(), c.provider().getGroupHighestPIdx(),
            bb.minX(), bb.maxX(), bb.minY(), bb.minZ(), bb.maxZ());
    }

    @Override
    public void openBlockingDoor(Entity self) {
        if (!(self.level() instanceof ServerLevel level)) {
            return;
        }
        Trains.Carriage c = carriageAt(self);
        if (c == null) {
            return; // not on a train — leave doors to PlayerMobDoorGoal
        }
        if (self instanceof Mob gazer) {
            applyControlGaze(gazer); // keep facing + punching a just-operated control — a deliberate look
        }
        if (!(self instanceof PlayerMobEntity playerMob)) {
            return;
        }
        // The carriage's blocks live in the sub-level coordinate space (where the navigation
        // paths), not at the mob's apparent world position — convert there to find the door, and
        // measure the heading there too so the carriage's carry-along drift is stripped out.
        Vector3d sub = c.ship().worldToShip(new Vector3d(self.getX(), self.getY(), self.getZ()));
        Vector3d subEye = c.ship().worldToShip(new Vector3d(self.getX(), self.getEyeY(), self.getZ()));

        // Hand-openable doors (wooden/copper): the path-aware reflex + stuck probe. At the forward
        // group boundary the only door ahead opens onto the inter-group gap — the mob is waiting
        // to leap (CrossGroupGapGoal), not wedged — so the probe is withheld there. Handled (or
        // deliberately silent) ⇒ done for this tick.
        boolean atBoundary = atForwardBoundary(self);
        if (TrainDoorReflex.tick(playerMob, level,
                new Vec3(sub.x, sub.y, sub.z), new Vec3(subEye.x, subEye.y, subEye.z), !atBoundary)) {
            return;
        }

        // Iron doors are redstone-only — open a closed one that's blocking us via its button/lever.
        // Needs a known heading; and never the group-boundary door: opening it would walk the mob
        // into the inter-group gap (crossing it is behaviour #2). nextCarriageTarget is null there.
        Direction.Axis travelAxis = TrainDoorReflex.currentAxis(playerMob);
        if (travelAxis == null || atBoundary) {
            return;
        }
        BlockPos subPos = BlockPos.containing(sub.x, sub.y, sub.z);
        DoorObstruction.Obstruction iron = DoorObstruction.nearestObstructing(
            level, subPos, TrainDoorReflex.DOOR_REACH, travelAxis, DoorObstruction.CLOSED_IRON_DOOR);
        if (iron != null && operateControlNear(playerMob, level, c, iron.pos())) {
            playerMob.interruptForDoorOperation(); // pause combat/movement for the control press too
        }
    }

    /**
     * Operate the nearest unpowered button/lever the mob can actually reach and see within
     * {@link #CONTROL_REACH} of {@code doorPos}; returns true if one was operated. The mob must
     * be within {@link #INTERACT_REACH} of the control and have a clear line of sight to it — it
     * never powers a control through a wall — and it turns to face the control and swings its
     * arm, so the press is a visible interaction rather than a remote toggle.
     *
     * <p>Only OFF controls are touched: a lever already holding a door open is left alone, and an
     * auto-unpressing button is re-pressed on a later tick (this reflex runs every tick), keeping
     * the iron door open until the mob has passed through.</p>
     */
    private static boolean operateControlNear(Mob mob, ServerLevel level, Trains.Carriage c, BlockPos doorPos) {
        Vector3d eyeShip = c.ship().worldToShip(new Vector3d(mob.getX(), mob.getEyeY(), mob.getZ()));
        Vec3 eye = new Vec3(eyeShip.x, eyeShip.y, eyeShip.z);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        BlockState bestState = null;
        BlockPos bestPos = null;
        Vec3 bestCenter = null;
        double bestDistSq = Double.MAX_VALUE;
        for (int dy = -CONTROL_REACH; dy <= CONTROL_REACH; dy++) {
            for (int dx = -CONTROL_REACH; dx <= CONTROL_REACH; dx++) {
                for (int dz = -CONTROL_REACH; dz <= CONTROL_REACH; dz++) {
                    cursor.set(doorPos.getX() + dx, doorPos.getY() + dy, doorPos.getZ() + dz);
                    BlockState state = level.getBlockState(cursor);
                    if (!isOffControl(state)) {
                        continue;
                    }
                    Vec3 center = Vec3.atCenterOf(cursor);
                    double distSq = eye.distanceToSqr(center);
                    if (distSq > INTERACT_REACH_SQR || distSq >= bestDistSq) {
                        continue; // out of arm's reach, or farther than a candidate we have
                    }
                    if (!hasLineOfSight(level, mob, eye, center, cursor.immutable())) {
                        continue; // can't see it — don't power it through a wall
                    }
                    bestDistSq = distSq;
                    bestPos = cursor.immutable();
                    bestState = state;
                    bestCenter = center;
                }
            }
        }
        if (bestState == null) {
            return false;
        }
        // Turn to face the control and swing, then hold the gaze + repeated swing for a short
        // window so the look and punch read deliberately. Carriage rotation is locked to identity,
        // so the sub-frame eye→control offset is the world-frame offset.
        Vec3 offset = bestCenter.subtract(eye);
        mob.getLookControl().setLookAt(mob.getX() + offset.x, mob.getEyeY() + offset.y, mob.getZ() + offset.z);
        CONTROL_GAZE.put(mob, new double[]{CONTROL_GAZE_TICKS, offset.x, offset.y, offset.z});
        mob.swing(InteractionHand.MAIN_HAND);
        if (bestState.getBlock() instanceof LeverBlock lever) {
            lever.pull(bestState, level, bestPos, null);
        } else if (bestState.getBlock() instanceof ButtonBlock button) {
            button.press(bestState, level, bestPos, null);
        }
        return true;
    }

    /**
     * Keep {@code mob} looking at — and swinging its arm at — the control it most recently
     * operated, for a short window, so the interaction reads as a deliberate "look at it and
     * punch it" rather than a one-tick glance the movement goal immediately overrides. Runs every
     * tick from {@link #openBlockingDoor} (called after the goal selector), so this look wins.
     * {@link Mob#swing} self-gates to a punch roughly every half-swing, so calling it each tick
     * yields a visible repeated arm-swing. The stored offset is mob-relative, so it tracks the
     * moving carriage and the mob's own drift.
     */
    private static void applyControlGaze(Mob mob) {
        double[] g = CONTROL_GAZE.get(mob);
        if (g == null) {
            return;
        }
        if (g[0] <= 0) {
            CONTROL_GAZE.remove(mob);
            return;
        }
        g[0] -= 1;
        mob.getLookControl().setLookAt(mob.getX() + g[1], mob.getEyeY() + g[2], mob.getZ() + g[3]);
        mob.swing(InteractionHand.MAIN_HAND);
    }

    /**
     * True if {@code mob} has a clear line of sight from {@code eye} to the control at
     * {@code targetPos} (centre {@code target}), both in sub-level coordinates. Buttons and
     * levers have little or no collision, so a clear shot registers as a MISS or as a hit
     * at/after the control's distance (e.g. the wall it's mounted on); only a solid block
     * strictly in front of the control counts as blocked.
     */
    private static boolean hasLineOfSight(ServerLevel level, Mob mob, Vec3 eye, Vec3 target, BlockPos targetPos) {
        BlockHitResult hit = level.clip(
            new ClipContext(eye, target, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mob));
        return hit.getType() == HitResult.Type.MISS
            || hit.getBlockPos().equals(targetPos)
            || hit.getLocation().distanceToSqr(eye) + 1.0e-4 >= target.distanceToSqr(eye);
    }

    /** True for an unpowered (OFF) button or lever — a control that turns power on when operated. */
    private static boolean isOffControl(BlockState state) {
        if (state.getBlock() instanceof ButtonBlock) {
            return !state.getValue(ButtonBlock.POWERED);
        }
        if (state.getBlock() instanceof LeverBlock) {
            return !state.getValue(LeverBlock.POWERED);
        }
        return false;
    }

    /**
     * True if {@code self} is at the forward (march-direction) edge of its carriage group,
     * where the only door ahead is the boundary door into the inter-group gap. Read from
     * the mob's latched explore direction; {@link #nextCarriageTarget} is {@code null} when
     * no further room exists in that direction within the group.
     */
    private boolean atForwardBoundary(Entity self) {
        if (!(self instanceof PlayerMobEntity mob)) {
            return false;
        }
        int dir = mob.getTrainExploreDir();
        return dir != 0 && nextCarriageTarget(self, dir) == null;
    }

    // ---- Dig through a blocked carriage (pass through ice/dirt/mud/moss/snow/log fill) ----

    /** Swing the arm roughly this often (ticks) while mining, so it reads as repeated digging. */
    private static final int DIG_SWING_INTERVAL = 4;

    /**
     * Keep a dig episode alive this long (ticks) after the way ahead clears, so the mob can step
     * into the next slice of a thick fill before the episode ends rather than re-waiting the full
     * stuck window per block. ~1s.
     */
    private static final int EPISODE_CLEAR_GRACE = 20;

    /**
     * Per-mob dig progress: a stuck detector (fed the carriage's sub-level coords so the
     * carry-along drift is stripped out), whether a stuck-triggered episode is active, and the
     * current target block + break timing. Server-thread only; weak keys so entries vanish with the
     * mob, exactly like {@link #CONTROL_GAZE}.
     */
    private static final class DigState {
        final DoorStuckMonitor stuck = new DoorStuckMonitor();
        boolean episode;        // true once stuck-triggered, until the way ahead stays clear
        int clearTicks;         // consecutive ticks with nothing diggable ahead (mob stepping through)
        BlockPos target;        // sub-level block being mined, or null
        int breakTicks;         // ticks spent on the current target
        int breakTotal;         // ticks the current target needs (0 = not sized yet)
        boolean swappedTool;    // best tool already equipped for the current target
        int firings;            // consecutive stuck firings at one spot (the ladder's patience)
        boolean fired;          // a firing has been recorded (fireX/fireZ are valid)
        double fireX;
        double fireZ;
        StuckLadder.Rung rung;  // rung that chose the current target (null: tunnelling inside the carriage)
    }

    /** Sub-frame distance within which a new stuck firing counts as "the same spot". */
    private static final double SAME_SPOT_DIST_SQR = 1.0;

    private static final Map<Entity, DigState> DIG_STATE = new WeakHashMap<>();

    /**
     * Per-tick reflex: if the mob is stuck against soft fill (ice/dirt/mud/moss/snow/log) packing the
     * carriage directly ahead of its march, mine it — auto-swapping to the best tool it owns and
     * pacing a realistic, hardness-scaled break — so it can pass through. Returns {@code true}
     * while digging. The carriage's blocks live in its sub-level coordinate space (not at the mob's
     * world position), so this reads/destroys through {@link ManagedShip#worldToShip}, the same way
     * {@link #openBlockingDoor} reaches a door — which is why it's a reflex, not a goal.
     */
    @Override
    public boolean digObstructingBlock(Entity self) {
        if (!(self.level() instanceof ServerLevel level) || !(self instanceof PlayerMobEntity mob)) {
            return false;
        }
        // Feature + world-mutation gates, matching the recovery/raid goals.
        if (!PlayerMobConfig.trainDigThrough()
                || !level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING)) {
            endDig(level, mob);
            return false;
        }
        Trains.Carriage c = carriageAt(self);
        int dir = mob.getTrainExploreDir();
        // Off a train or no latched heading ⇒ never dig.
        if (c == null || dir == 0) {
            endDig(level, mob);
            return false;
        }
        // At the forward group boundary the wall ahead is the inter-group gap door — crossing it is
        // CrossGroupGapGoal's job, so the forward scan is off there. A snow drift underfoot still
        // counts: one at that door lifts the mob into the lintel, and it can never step out to leap.
        boolean atBoundary = atForwardBoundary(self);
        ManagedShip ship = c.ship();
        DigState st = DIG_STATE.computeIfAbsent(self, k -> new DigState());

        // "Only when stuck": progress is measured in the carriage's own frame (the train carries the
        // mob's world position forward even while it's wedged), so feed the monitor the sub-level x/z.
        // The mob is "trying to move" whenever it isn't busy fighting — a confined mob always wants to
        // march on. The fill-ahead check below is the real safety, so an eager stuck reading is benign.
        Vector3d sub = ship.worldToShip(new Vector3d(self.getX(), self.getY(), self.getZ()));
        if (st.stuck.tick(sub.x, sub.z, mob.getTarget() == null)) {
            st.episode = true;
            double dx = sub.x - st.fireX;
            double dz = sub.z - st.fireZ;
            st.firings = st.fired && dx * dx + dz * dz < SAME_SPOT_DIST_SQR ? st.firings + 1 : 1;
            st.fired = true;
            st.fireX = sub.x;
            st.fireZ = sub.z;
        }
        if (!st.episode) {
            endDig(level, mob);
            return false;
        }

        // The diggable fill block directly ahead along the march axis (foot cell first, then head —
        // a 2-high passage). None ⇒ the immediate slice is clear.
        BlockPos targetSub = atBoundary ? null : ladderTarget(c, level, mob, sub, dir, st);
        boolean underfoot = false;
        if (targetSub == null) {
            targetSub = snowUnderfoot(ship, level, mob, dir);   // a drift lifting the mob into the lintel
            underfoot = targetSub != null;
        }
        if (targetSub == null) {
            // For a thick fill the mob now steps forward into the next slice, so hold the episode
            // briefly rather than re-waiting the full stuck window per block; only once the way has
            // stayed clear (the mob walked out the far side) is the dig genuinely done.
            // Keep the half-done break (target + progress) through the grace: a mob shuffling across a
            // threshold sees its target vanish and come back tick to tick, and resetting each time would
            // mean it never finishes. endDig clears it once the way has stayed clear.
            mob.setDigging(false);
            if (++st.clearTicks >= EPISODE_CLEAR_GRACE) {
                endDig(level, mob);
            }
            return false;
        }
        if (!underfoot) {
            // Only forward fill proves the way is still blocked. An underfoot hit must not keep the
            // episode alive, or a mob walking on snow would plough it all.
            st.clearTicks = 0;
        }

        BlockState state = level.getBlockState(targetSub);
        if (!targetSub.equals(st.target)) {            // a new block to mine — reset the break
            clearCrack(level, mob, st.target);
            if (PlayerMobConfig.debugSpawnLog()) {
                LOGGER.info("[DigStart] mob={} target {} at sub={} mob=({}, {}, {}) rung={} firings={}",
                    mob.getId(), level.getBlockState(targetSub).getBlock().getDescriptionId(),
                    targetSub.toShortString(), String.format(java.util.Locale.ROOT, "%.2f", sub.x),
                    String.format(java.util.Locale.ROOT, "%.2f", sub.y), String.format(java.util.Locale.ROOT, "%.2f", sub.z),
                    underfoot ? "SNOW_UNDERFOOT" : st.rung == null ? "TUNNEL" : st.rung, st.firings);
            }
            st.target = targetSub;
            st.breakTicks = 0;
            st.breakTotal = 0;
            st.swappedTool = false;
        }
        if (!st.swappedTool) {
            mob.equipBetterToolFor(state);             // auto-swap to the best tool the mob carries
            st.swappedTool = true;
        }
        if (st.breakTotal == 0) {
            st.breakTotal = MiningMath.breakTicks(state, level, targetSub, mob.getMainHandItem());
        }

        mob.setDigging(true);
        // Look at the block (post-selector, so this look wins, like applyControlGaze). Rotation is
        // identity, so its world position is the mob's plus the sub-level offset to the block.
        mob.getLookControl().setLookAt(self.getX() + (targetSub.getX() + 0.5 - sub.x),
            self.getEyeY() - 0.2, self.getZ() + (targetSub.getZ() + 0.5 - sub.z));
        if (st.breakTicks % DIG_SWING_INTERVAL == 0) {
            mob.swing(InteractionHand.MAIN_HAND);
        }
        st.breakTicks++;
        level.destroyBlockProgress(mob.getId(), targetSub,
            Math.min(9, (int) (st.breakTicks / (double) st.breakTotal * 10.0)));   // cracking overlay
        if (st.breakTicks >= st.breakTotal) {
            // Break sound at the mob's WORLD position — reliable feedback even though the block's own
            // break particles fire at its (far-offset) sub-level coords and may not be visible.
            level.playSound(null, self.blockPosition(), state.getSoundType().getBreakSound(),
                SoundSource.BLOCKS, 1.0F, 0.85F + mob.getRandom().nextFloat() * 0.1F);
            if (PlayerMobConfig.debugSpawnLog()) {
                LOGGER.info("[Dig] mob={} broke {} at sub={} boundary={} rung={} firings={} roomOffset={}",
                    mob.getId(), state.getBlock().getDescriptionId(), targetSub.toShortString(), atBoundary,
                    underfoot ? "SNOW_UNDERFOOT" : st.rung == null ? "TUNNEL" : st.rung, st.firings, roomOffset(c, targetSub));
            }
            MiningMath.breakLikePlayer(level, targetSub, mob);   // drops on the floor, as its tool would get them
            clearCrack(level, mob, targetSub);
            st.target = null;
            st.breakTicks = 0;
            st.breakTotal = 0;
            st.swappedTool = false;
            // Stay in the episode: next tick re-scans the next column of fill, or clears.
        }
        return true;
    }

    /**
     * What the stuck mob digs this tick, door first and wall last ({@link StuckLadder}), or
     * {@code null} to leave it to the door reflex. Inside a carriage (the cell ahead is not a wall
     * column) this is the plain fill tunnel ({@link #diggableAhead}); {@code st.rung} is then null.
     * Wall columns come from the carriage grid: where the group's first carriage starts, and the
     * carriage length.
     * Against a carriage's end wall:
     * find the door in that wall, then dig the fill on the way to it, break the door once the probe
     * has tried it both ways, or break the wall when there is no door or the way to it is blocked.
     */
    private BlockPos ladderTarget(Trains.Carriage c, ServerLevel level, PlayerMobEntity mob,
                                  Vector3d sub, int dir, DigState st) {
        int length = c.provider().dims().length();
        Integer startX = carriagesStartX(c, length);
        if (startX == null) {
            return null;                                          // unknown layout: never lose a wall
        }
        int mx = Mth.floor(sub.x);
        int mz = Mth.floor(sub.z);
        int legY = Mth.floor(sub.y + 0.5);
        int aheadX = mx + dir;
        if (!StuckLadder.isCarriageEndWall(aheadX, startX, length)) {
            // Tunnelling inside the carriage. Standing in a doorway (the mob's own column is a wall),
            // snow just past the threshold is "unblock the door": even a 2-layer drift there wedges a
            // mob stepping out of the door cell, so it counts.
            boolean inDoorway = StuckLadder.isCarriageEndWall(mx, startX, length);
            st.rung = inDoorway ? StuckLadder.Rung.UNBLOCK_DOOR : null;
            BlockPos fill = diggableAhead(c.ship(), level, mob, dir);
            if (fill == null && inDoorway) {
                BlockPos past = new BlockPos(aheadX, legY, mz);
                if (TrainDigPolicy.isSnowUnderfoot(level.getBlockState(past))) {   // snow with collision
                    fill = past;
                }
            }
            return fill;
        }
        BlockPos door = doorInColumn(level, aheadX, legY, mz);
        boolean atDoor = door != null && door.getZ() == mz;
        BlockPos fillOnWay = null;
        boolean wayBlocked = false;
        if (door != null && !atDoor) {
            // The next cell toward the door's row, legs then head.
            int stepZ = mz + Integer.signum(door.getZ() - mz);
            for (int dy = 0; dy <= 1 && fillOnWay == null; dy++) {
                BlockPos cell = new BlockPos(mx, legY + dy, stepZ);
                BlockState state = level.getBlockState(cell);
                if (state.getCollisionShape(level, cell).isEmpty() || state.getBlock() instanceof DoorBlock) {
                    continue;
                }
                if (!BlockSourcePolicy.isProtectedTrackBlock(state) && TrainDigPolicy.isDiggableObstruction(state)) {
                    fillOnWay = cell;
                } else {
                    wayBlocked = true;
                }
            }
        }
        st.rung = StuckLadder.rung(door != null, atDoor, TrainDoorReflex.probeStrikes(mob),
            fillOnWay != null, wayBlocked, st.firings);
        return switch (st.rung) {
            case USE_DOOR -> null;
            case UNBLOCK_DOOR -> fillOnWay;
            case BREAK_DOOR -> door;
            case BREAK_WALL -> wallBlockAhead(level, aheadX, legY, mz);
        };
    }

    /**
     * The lower half of the door nearest the mob's row in wall column {@code wallX} (within the
     * carriage's width, at leg or head height), or {@code null} if that wall has no door.
     */
    private static BlockPos doorInColumn(ServerLevel level, int wallX, int legY, int mz) {
        for (int dz = 0; dz <= 3; dz++) {
            for (int sign = 1; sign >= -1; sign -= 2) {
                for (int dy = 0; dy <= 1; dy++) {
                    BlockPos pos = new BlockPos(wallX, legY + dy, mz + sign * dz);
                    BlockState state = level.getBlockState(pos);
                    if (state.getBlock() instanceof DoorBlock) {
                        return state.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER ? pos.below() : pos;
                    }
                }
                if (dz == 0) {
                    break;
                }
            }
        }
        return null;
    }

    /**
     * The wall block straight ahead to break through (legs then head), or {@code null}: one with
     * collision that a player could mine (not unbreakable), never a door (doors are their own rung)
     * and never the protected bed or rails.
     */
    private static BlockPos wallBlockAhead(ServerLevel level, int wallX, int legY, int mz) {
        for (int dy = 0; dy <= 1; dy++) {
            BlockPos pos = new BlockPos(wallX, legY + dy, mz);
            BlockState state = level.getBlockState(pos);
            if (state.getCollisionShape(level, pos).isEmpty()
                    || state.getBlock() instanceof DoorBlock
                    || BlockSourcePolicy.isProtectedTrackBlock(state)
                    || state.getDestroySpeed(level, pos) < 0) {
                continue;
            }
            return pos;
        }
        return null;
    }

    /**
     * The sub-level X of the west wall of the group's first carriage, or {@code null} if unknown. A
     * group's shipyard origin is its back pad's corner, and a multi-carriage group is padded at both
     * ends (Dungeon Train assembles {@code rooms * length + 2 * pad} blocks), so the pad falls out of
     * the group's width; a lone carriage has none. Measured from the world box, whose width matches
     * the sub-level span because carriage rotation is identity.
     */
    private static Integer carriagesStartX(Trains.Carriage c, int length) {
        AABBdc bb = c.ship().worldAABB();
        if (bb == null || length < 3) {
            return null;
        }
        int rooms = c.provider().getGroupHighestPIdx() - c.provider().getPIdx() + 1;
        int pad = Math.max(0, (int) Math.round((bb.maxX() - bb.minX() - rooms * length) / 2.0));
        return c.provider().getShipyardOrigin().getX() + pad;
    }

    /** The target's column offset into its carriage, for the {@code [Dig]} trace (proves wall alignment). */
    private static String roomOffset(Trains.Carriage c, BlockPos target) {
        int length = c.provider().dims().length();
        Integer startX = carriagesStartX(c, length);
        return startX == null ? "?" : Math.floorMod(target.getX() - startX, length) + "/" + length + " start=" + startX;
    }

    /**
     * The sub-level position of the diggable fill block directly ahead of {@code mob} along its
     * march axis (leg cell first, then head — a 2-high passage), or {@code null} if the way ahead
     * is clear / not soft fill. Reads in the carriage's sub-level frame ({@link ManagedShip#worldToShip}):
     * the blocks live there, not at the mob's world position, and Dungeon Train locks carriage
     * rotation to identity, so world ±X equals sub ±X.
     *
     * <p><b>Never the bottom layer.</b> The scan starts at the <em>leg</em> row — the block whose
     * bottom sits at the walking surface, taken as {@code round(feetY)} so a hair of collision sink
     * or a half-height (slab) floor can't drop it onto the floor block — and only goes up from there.
     * Nothing at or below the floor (deck) is ever a target, so a packed carriage's bottom layer is
     * never mined out from under the train (themed DT floors can themselves be dirt/moss/slab fill).
     * Also requires real collision so passable decoration (e.g. moss carpet) isn't treated as a wall,
     * and excludes the protected stone-brick bed / rails.</p>
     */
    private static BlockPos diggableAhead(ManagedShip ship, ServerLevel level, PlayerMobEntity mob, int dir) {
        Vector3d feet = ship.worldToShip(new Vector3d(mob.getX(), mob.getY(), mob.getZ()));
        int aheadX = Mth.floor(feet.x) + dir;
        int subZ = Mth.floor(feet.z);
        // Leg row, rounded so it's always the block ABOVE the floor — never the floor/deck itself.
        int legY = Mth.floor(feet.y + 0.5);
        for (int dy = 0; dy <= 1; dy++) {                       // legs then head — a 2-high passage
            BlockPos subPos = new BlockPos(aheadX, legY + dy, subZ);
            BlockState state = level.getBlockState(subPos);
            if (state.getCollisionShape(level, subPos).isEmpty()) {
                continue;                                       // passable — not actually blocking
            }
            if (BlockSourcePolicy.isProtectedTrackBlock(state)) {
                continue;                                       // never the bed/rails
            }
            if (TrainDigPolicy.isDiggableObstruction(state)) {
                return subPos;
            }
        }
        return null;
    }

    /**
     * The sub-level position of a snow drift the mob is standing in, or {@code null}: only when the
     * drift lifts the mob so high that the solid lintel one cell ahead stops it, which is exactly a
     * drift at a 2-high doorway. Out in a room (no lintel ahead) it never fires, so a mob walking on
     * snow leaves it alone. The cell is the one holding the feet ({@code floor(feetY)}, with a hair of
     * tolerance for collision sink), never the floor below; and only
     * {@link TrainDigPolicy#isSnowUnderfoot snow layers} are ever taken from under the feet.
     */
    private static BlockPos snowUnderfoot(ManagedShip ship, ServerLevel level, PlayerMobEntity mob, int dir) {
        Vector3d feet = ship.worldToShip(new Vector3d(mob.getX(), mob.getY(), mob.getZ()));
        int cellY = Mth.floor(feet.y + 1.0e-3);
        BlockPos own = new BlockPos(Mth.floor(feet.x), cellY, Mth.floor(feet.z));
        if (!TrainDigPolicy.isSnowUnderfoot(level.getBlockState(own))) {
            return null;
        }
        BlockPos lintel = new BlockPos(own.getX() + dir, cellY + 2, own.getZ());
        boolean lintelAhead = !level.getBlockState(lintel).getCollisionShape(level, lintel).isEmpty();
        return lintelAhead && TrainDigPolicy.liftedIntoLintel(feet.y, cellY, mob.getBbHeight()) ? own : null;
    }

    /** Clear the cracking overlay for {@code pos} (if any) on {@code mob}'s break channel. */
    private static void clearCrack(ServerLevel level, PlayerMobEntity mob, BlockPos pos) {
        if (pos != null) {
            level.destroyBlockProgress(mob.getId(), pos, -1);
        }
    }

    /** Stop any in-progress dig: clear the overlay, drop the target + episode, and lower the flag. */
    private static void endDig(ServerLevel level, PlayerMobEntity mob) {
        DigState st = DIG_STATE.get(mob);
        if (st != null) {
            clearCrack(level, mob, st.target);
            st.episode = false;
            st.clearTicks = 0;
            st.target = null;
            st.breakTicks = 0;
            st.breakTotal = 0;
            st.swappedTool = false;
        }
        mob.setDigging(false);
    }

    // ---- Block frame (combat reach) ---------------------------------------

    @Override
    public Vec3 toBlockFrame(Entity self, Vec3 world) {
        Trains.Carriage c = carriageAt(self);
        if (c == null) {
            return world;
        }
        Vector3d sub = c.ship().worldToShip(new Vector3d(world.x, world.y, world.z));
        return new Vec3(sub.x, sub.y, sub.z);
    }

    @Override
    public Vec3 fromBlockFrame(Entity self, Vec3 frame) {
        Trains.Carriage c = carriageAt(self);
        if (c == null) {
            return frame;
        }
        Vector3d w = c.ship().shipToWorld(new Vector3d(frame.x, frame.y, frame.z));
        return new Vec3(w.x, w.y, w.z);
    }

    @Override
    public boolean sharesBlockFrame(Entity self, Entity other) {
        Trains.Carriage mine = carriageAt(self);
        Trains.Carriage theirs = carriageAt(other);
        if (mine == null || theirs == null) {
            return mine == null && theirs == null;   // both off a train ⇒ both in the world frame
        }
        return mine.ship() == theirs.ship();         // same carriage group ⇒ same sub-level
    }

    // ---- Resolution ------------------------------------------------------

    /** The train id of the carriage {@code self} is riding, or {@code null}. */
    private static UUID trainIdAt(Entity self) {
        Trains.Carriage c = carriageAt(self);
        return c == null ? null : c.provider().getTrainId();
    }

    /**
     * Answers "which carriage holds this point?" for {@link #carriageAtPos}. Dungeon Train installs
     * one at boot that reads its per-tick carriage index, so a lookup no longer walks every carriage
     * (it is asked several times per mob per tick, which made the walk cost mobs x carriages).
     * With none installed (an older Dungeon Train), the built-in walk answers, as before.
     */
    @FunctionalInterface
    public interface CarriageLocator {
        /**
         * The carriage whose world box, grown by {@code margin} on every side, holds the point, or
         * {@code null}. Where two overlap, the first in shipyard order.
         */
        Trains.Carriage at(ServerLevel level, double x, double y, double z, double margin);
    }

    /** Set once at boot by Dungeon Train; null means the built-in walk. */
    private static volatile CarriageLocator locator;

    /** Same mob, same tick, same spot: one lookup however many times a goal pass asks. */
    private static final PositionMemo<Trains.Carriage> CARRIAGE_AT = new PositionMemo<>();

    /**
     * Install the carriage lookup {@link #carriageAtPos} uses, or {@code null} for the built-in walk.
     * Called by Dungeon Train from its own {@code ModList.isLoaded("playermob")} guard.
     */
    public static void installCarriageLocator(CarriageLocator carriageLocator) {
        locator = carriageLocator;
        CARRIAGE_AT.clear();
        LOGGER.info("[PlayerMob] Dungeon Train carriage lookups: {}",
            carriageLocator == null ? "built-in walk" : "installed locator");
    }

    /** The carriage group {@code self} is currently riding, or {@code null} if not on a train. */
    private static Trains.Carriage carriageAt(Entity self) {
        if (!(self.level() instanceof ServerLevel level)) {
            return null;
        }
        if (!level.getServer().isSameThread()) {
            return carriageAtPos(level, self.getX(), self.getY(), self.getZ());
        }
        double x = self.getX(), y = self.getY(), z = self.getZ();
        long tick = level.getGameTime();
        Object hit = CARRIAGE_AT.lookup(self, tick, x, y, z);
        if (hit != PositionMemo.MISS) {
            return (Trains.Carriage) hit;
        }
        Trains.Carriage c = carriageAtPos(level, x, y, z);
        CARRIAGE_AT.put(self, tick, x, y, z, c);
        return c;
    }

    /** The carriage whose current world box contains {@code (x,y,z)} (inflated by {@link #RIDE_MARGIN}). */
    private static Trains.Carriage carriageAtPos(ServerLevel level, double x, double y, double z) {
        CarriageLocator installed = locator;
        if (installed != null) {
            return installed.at(level, x, y, z, RIDE_MARGIN);
        }
        for (Trains.Carriage c : Trains.allCarriages(level)) {
            AABBdc bb = c.ship().worldAABB();
            if (bb != null && contains(bb, x, y, z)) {
                return c;
            }
        }
        return null;
    }

    private static boolean contains(AABBdc bb, double x, double y, double z) {
        return x >= bb.minX() - RIDE_MARGIN && x <= bb.maxX() + RIDE_MARGIN
            && y >= bb.minY() - RIDE_MARGIN && y <= bb.maxY() + RIDE_MARGIN
            && z >= bb.minZ() - RIDE_MARGIN && z <= bb.maxZ() + RIDE_MARGIN;
    }

    /** Squared distance from {@code (px,py,pz)} to the nearest point on {@code bb}. */
    private static double distanceSqToBox(double px, double py, double pz, AABBdc bb) {
        double dx = Math.max(Math.max(bb.minX() - px, 0.0), px - bb.maxX());
        double dy = Math.max(Math.max(bb.minY() - py, 0.0), py - bb.maxY());
        double dz = Math.max(Math.max(bb.minZ() - pz, 0.0), pz - bb.maxZ());
        return dx * dx + dy * dy + dz * dz;
    }

    /**
     * The mob's signed carriage index: map its world-X across the group's world AABB
     * onto the group's pIdx range, clamped into {@code [low, high]} (the mob is inside
     * this group's box, so its index must lie within the range).
     */
    private static int roomPidx(Trains.Carriage c, double worldX) {
        int low = c.provider().getPIdx();
        int high = c.provider().getGroupHighestPIdx();
        AABBdc bb = c.ship().worldAABB();
        int rooms = high - low + 1;
        if (bb == null || rooms <= 0) {
            return low;
        }
        double roomLen = (bb.maxX() - bb.minX()) / rooms;
        if (roomLen <= 0) {
            return low;
        }
        int p = low + (int) Math.round((worldX - bb.minX()) / roomLen - 0.5);
        return Math.max(low, Math.min(high, p));
    }
}
//?}
