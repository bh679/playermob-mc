package games.brennan.playermob.player;

import com.mojang.logging.LogUtils;
import games.brennan.playermob.compat.NbtCompat;
import games.brennan.playermob.compat.TrainConfinement;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;

/**
 * Global, cross-world log of <em>every</em> completed player life — the
 * reincarnation snapshots — kept in one file outside any world folder so a
 * player's past lives follow them between saves.
 *
 * <p>Append-only: each death is recorded with the carriage (Dungeon-Train room
 * index) it happened in, so Dungeon-Train echo spawns can prefer lives that ended
 * at a similar depth. Selection for a DT echo at carriage {@code C} draws from the
 * deaths within {@link #CARRIAGE_RADIUS} carriages of {@code C} that the live
 * player hasn't already met this life, weighted toward more recent deaths.</p>
 *
 * <p>Stored at {@code <serverDir>/playermob/lives.dat}. For singleplayer that is the
 * {@code .minecraft} (dev {@code run}) directory — shared across every save.</p>
 *
 * <p><b>Lifecycle.</b> Lazy-load on first {@link #get(MinecraftServer)}, single-slot
 * cache keyed by the running server (a new world/restart reloads the same file).
 * Mutations update memory immediately and queue a coalesced, atomic (temp + rename) write
 * on a background IO thread; {@link #flushPendingWrites()} forces it out on every server
 * world save and shutdown (see {@code MinecraftServerSaveMixin}). The per-player "used this life" sessions are
 * transient (held on the per-server instance) so a new world resets them; a death
 * also clears that player's session. Server-thread only.</p>
 */
public final class GlobalLifeStore {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Half-width, in carriages, of the depth band an echo is drawn from around its spawn carriage. */
    public static final int CARRIAGE_RADIUS = 30;

    private static final int NO_CARRIAGE = TrainConfinement.NO_CARRIAGE;

    private static final String DIR = "playermob";
    private static final String FILE = "lives.dat";

    private static final String TAG_DEATHS = "Deaths";
    private static final String TAG_LEGACY_LIVES = "Lives"; // pre-death-log global format
    private static final String TAG_NEXT_ID = "NextId";
    private static final String TAG_ID = "Id";
    private static final String TAG_UUID = "UUID";
    private static final String TAG_NAME = "Name";
    private static final String TAG_CARRIAGE = "Carriage";
    private static final String TAG_SNAPSHOT = "Snapshot";
    private static final String TAG_FRIENDS = "Friends";
    private static final String TAG_PETS = "Pets";
    private static final String TAG_DRAFTS = "Drafts";
    private static final String TAG_DIFFICULTY = "Difficulty";

    /** NBT key, inside a friend snapshot, holding the label its friend-echo is titled with ("Echo of &lt;label&gt;"). */
    public static final String FRIEND_LABEL_KEY = "FriendLabel";

    /**
     * The partition every record written before the difficulty partition existed belongs to — see
     * {@link #partitionOf}. Deliberately not "no partition": an unreachable history is worse than one
     * attributed to the difficulty essentially all of it was actually played on.
     */
    public static final String LEGACY_DIFFICULTY = "normal";

    /**
     * One recorded death: the player's own reincarnation snapshot, where/when it happened, the
     * difficulty it happened on, and snapshots of the PlayerMobs that loved them at death
     * ({@code friendSnapshots}) — replayed as "friend-echoes" beside an echo of this life. Friends are
     * empty when no loved one was nearby, and for every pre-friend-pair record.
     *
     * <p>{@code difficulty} is the vanilla difficulty's serialized name at the moment of death
     * ({@code peaceful}/{@code easy}/{@code normal}/{@code hard}), or {@code ""} for a record written
     * before it was captured. A consumer that isolates its echoes by difficulty (Dungeon Train does)
     * only draws lives from the matching partition; read it through {@link #partitionOf} so the
     * untagged history keeps a home.</p>
     *
     * <p><b>Read-only.</b> Records handed out by the store are shared with the background save thread,
     * which serializes them; copy a tag before mutating it (every caller already does).</p>
     */
    public record DeathRecord(long id, UUID uuid, String name, int carriage, String difficulty,
                              CompoundTag snapshot, List<CompoundTag> friendSnapshots,
                              List<CompoundTag> petSnapshots, List<CompoundTag> drafts) {
        /** A death with no logged friends — keeps the legacy/test call-sites that predate friend capture. */
        public DeathRecord(long id, UUID uuid, String name, int carriage, CompoundTag snapshot) {
            this(id, uuid, name, carriage, "", snapshot, List.of(), List.of(), List.of());
        }

        /** A death with no draft books — every call-site that predates draft capture. */
        public DeathRecord(long id, UUID uuid, String name, int carriage, String difficulty,
                           CompoundTag snapshot, List<CompoundTag> friendSnapshots,
                           List<CompoundTag> petSnapshots) {
            this(id, uuid, name, carriage, difficulty, snapshot, friendSnapshots, petSnapshots, List.of());
        }

        /** A death with friends but no captured difficulty — the call-sites that predate the partition. */
        public DeathRecord(long id, UUID uuid, String name, int carriage, CompoundTag snapshot,
                           List<CompoundTag> friendSnapshots) {
            this(id, uuid, name, carriage, "", snapshot, friendSnapshots, List.of());
        }

        /** A death logged before pets were captured — every record written by a pre-pet build. */
        public DeathRecord(long id, UUID uuid, String name, int carriage, String difficulty,
                           CompoundTag snapshot, List<CompoundTag> friendSnapshots) {
            this(id, uuid, name, carriage, difficulty, snapshot, friendSnapshots, List.of());
        }
    }

    /** A record's effective partition: an untagged (or null) difficulty is {@link #LEGACY_DIFFICULTY}. */
    public static String partitionOf(DeathRecord r) {
        String d = r.difficulty();
        return d == null || d.isEmpty() ? LEGACY_DIFFICULTY : d;
    }

    private static final String TMP_SUFFIX = ".tmp";

    /**
     * An immutable snapshot of the log bound for {@code path} — handed to the IO thread, which builds the
     * NBT from it. Taking it is O(1) (see {@link SnapshotLog}); records and their tags are never mutated
     * once stored, so the worker can read them while the server thread keeps appending.
     */
    record PendingSave(Path path, List<DeathRecord> records, long nextId) {}

    /** One daemon IO thread for every store save; bursts of deaths coalesce into one write of the latest log. */
    private static final CoalescingWriter<PendingSave> WRITER = new CoalescingWriter<>(
        Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "PlayerMob-life-store-io");
            t.setDaemon(true);
            return t;
        }),
        GlobalLifeStore::writeAtomically);

    private static MinecraftServer cachedServer;
    private static GlobalLifeStore cached;

    private final Path path;
    private final CoalescingWriter<PendingSave> writer;
    private final SnapshotLog<DeathRecord> history = new SnapshotLog<>(); // oldest -> newest
    private long nextId = 1L;

    private GlobalLifeStore(Path path) {
        this(path, WRITER);
    }

    /** Test seam: a store at {@code path} whose saves go through {@code writer} (e.g. a hand-run executor). */
    GlobalLifeStore(Path path, CoalescingWriter<PendingSave> writer) {
        this.path = path;
        this.writer = writer;
    }

    /** Test seam: an in-memory store with no backing file (load/save are no-ops). */
    GlobalLifeStore() {
        this(null);
    }

    /** Test seam: load {@code path} into this store, as {@link #get(MinecraftServer)} does. */
    GlobalLifeStore loadForTest() {
        load();
        return this;
    }

    public static GlobalLifeStore get(MinecraftServer server) {
        if (cached != null && cachedServer == server) {
            return cached;
        }
        // The previous server's last save may still be queued — land it before re-reading the file.
        flushPendingWrites();
        //? if >=1.21.1 {
        GlobalLifeStore store = new GlobalLifeStore(server.getServerDirectory().resolve(DIR).resolve(FILE));
        //?} else {
        /*GlobalLifeStore store = new GlobalLifeStore(server.getServerDirectory().toPath().resolve(DIR).resolve(FILE));*/
        //?}
        store.load();
        cachedServer = server;
        cached = store;
        store.migrateFromWorld(server);
        return store;
    }

    // ---- reads ------------------------------------------------------------

    /** The most recent death recorded for {@code id} (defensive copy), or {@code null}. */
    public CompoundTag mostRecentForPlayer(UUID id) {
        for (int i = history.size() - 1; i >= 0; i--) {
            DeathRecord r = history.get(i);
            if (r.uuid().equals(id)) {
                return r.snapshot().copy();
            }
        }
        return null;
    }

    /** The display name of {@code id}'s most recent death, or {@code null}. */
    public String mostRecentNameForPlayer(UUID id) {
        for (int i = history.size() - 1; i >= 0; i--) {
            DeathRecord r = history.get(i);
            if (r.uuid().equals(id)) {
                return r.name();
            }
        }
        return null;
    }

    public boolean hasAnyForPlayer(UUID id) {
        for (DeathRecord r : history.snapshot()) {
            if (r.uuid().equals(id)) {
                return true;
            }
        }
        return false;
    }

    public boolean isEmpty() {
        return history.isEmpty();
    }

    public int size() {
        return history.size();
    }

    // ---- writes -----------------------------------------------------------

    /** Append a death with no logged friends. {@code carriage} is the room it happened in (or {@code NO_CARRIAGE}). */
    public void append(UUID id, String name, int carriage, CompoundTag snapshot) {
        append(id, name, carriage, snapshot, List.of());
    }

    /**
     * Append a death to the log and persist, together with snapshots of the PlayerMobs that loved
     * this player at death ({@code friends}) for later friend-echo replay. All tags are
     * defensively copied so the caller can't mutate the stored record.
     *
     * <p>Records the death as untagged — it lands in the {@link #LEGACY_DIFFICULTY} partition. Prefer
     * {@link #append(UUID, String, int, String, CompoundTag, List)} so the life is filed under the
     * difficulty it was actually lived on.</p>
     */
    public void append(UUID id, String name, int carriage, CompoundTag snapshot, List<CompoundTag> friends) {
        append(id, name, carriage, "", snapshot, friends);
    }

    /**
     * Append a death recorded on {@code difficulty} (a vanilla difficulty's serialized name; {@code ""}
     * for unknown). All tags are defensively copied so the caller can't mutate the stored record.
     */
    public void append(UUID id, String name, int carriage, String difficulty, CompoundTag snapshot,
                       List<CompoundTag> friends) {
        append(id, name, carriage, difficulty, snapshot, friends, List.of());
    }

    /**
     * As {@link #append(UUID, String, int, String, CompoundTag, List)}, also logging snapshots of the
     * animals this life had tamed ({@code pets}) — replayed beside an echo of this life, tamed to it.
     */
    public void append(UUID id, String name, int carriage, String difficulty, CompoundTag snapshot,
                       List<CompoundTag> friends, List<CompoundTag> pets) {
        append(id, name, carriage, difficulty, snapshot, friends, pets, List.of());
    }

    /**
     * As {@link #append(UUID, String, int, String, CompoundTag, List, List)}, also logging the
     * unsigned-but-written books this life died holding ({@code drafts}, vanilla item-stack NBT — see
     * {@link DraftBooks}). Kept <em>beside</em> the snapshot, never inside it: a local echo of this life
     * is handed them, a relay shipping the snapshot never sees them.
     */
    public long append(UUID id, String name, int carriage, String difficulty, CompoundTag snapshot,
                       List<CompoundTag> friends, List<CompoundTag> pets, List<CompoundTag> drafts) {
        long recordId = nextId++;
        history.append(new DeathRecord(recordId, id, name, carriage, difficulty == null ? "" : difficulty,
            snapshot.copy(), copyAll(friends), copyAll(pets), copyAll(drafts)));
        save();
        return recordId;
    }

    /**
     * Forget record {@code id}: the death it was appended for did not happen after all (a mod cancelled
     * it, e.g. a totem that saves through the death event — see {@code PlayerReincarnation#cancelledDeath}).
     * Returns whether a record was removed; an unknown id is a no-op. Ids are never reused.
     */
    public boolean remove(long id) {
        for (int i = history.size() - 1; i >= 0; i--) {
            if (history.get(i).id() == id) {
                history.removeAt(i);
                save();
                return true;
            }
        }
        return false;
    }

    /**
     * Consume one draft off record {@code id}: an echo is about to hand {@code draft} (its vanilla
     * item-stack NBT) back to the world — as a gift to its author or dropped on its death — so the
     * death log forgets it and no later echo of that life carries it again. Returns {@code false}
     * when the record no longer holds it (another echo of the same life already handed it over, or
     * the log was reset), in which case the caller must not release it. Matches the exact NBT
     * first; failing that, any remaining draft of the record (a codec that didn't round-trip
     * byte-identically still consumes one).
     */
    public boolean claimDraft(long id, CompoundTag draft) {
        for (int i = 0; i < history.size(); i++) {
            DeathRecord r = history.get(i);
            if (r.id() != id) {
                continue;
            }
            if (r.drafts().isEmpty()) {
                return false;
            }
            List<CompoundTag> left = new ArrayList<>(r.drafts());
            int at = left.indexOf(draft);
            left.remove(at < 0 ? 0 : at);
            history.set(i, new DeathRecord(r.id(), r.uuid(), r.name(), r.carriage(), r.difficulty(),
                r.snapshot(), r.friendSnapshots(), r.petSnapshots(), List.copyOf(left)));
            save();
            return true;
        }
        return false;
    }

    private static List<CompoundTag> copyAll(List<CompoundTag> tags) {
        if (tags.isEmpty()) {
            return List.of();
        }
        List<CompoundTag> out = new ArrayList<>(tags.size());
        for (CompoundTag t : tags) {
            out.add(t.copy());
        }
        return out;
    }

    // ---- candidate sets (consumed by the reincarnation source registry) ---

    /**
     * Deaths within {@link #CARRIAGE_RADIUS} carriages of {@code carriage}, oldest→newest — the
     * depth band a Dungeon-Train echo is drawn from. Empty when {@code carriage} is
     * {@link #NO_CARRIAGE} (no depth to compare against). The weighted pick over these is the
     * registry's job; this is just the eligible set.
     */
    public List<DeathRecord> recordsInBand(int carriage) {
        return recordsInBand(carriage, null);
    }

    /**
     * As {@link #recordsInBand(int)}, restricted to the {@code difficulty} partition — the deaths this
     * difficulty's echoes may be drawn from. {@code null} (or {@code ""}) means "every partition", the
     * behaviour before difficulty isolation existed.
     */
    public List<DeathRecord> recordsInBand(int carriage, String difficulty) {
        if (carriage == NO_CARRIAGE) {
            return List.of();
        }
        return eligible(history.snapshot(), carriage, CARRIAGE_RADIUS, difficulty);
    }

    /** Every death belonging to {@code id}, oldest→newest (a fresh list; records are shared). */
    public List<DeathRecord> recordsForPlayer(UUID id) {
        List<DeathRecord> out = new ArrayList<>();
        for (DeathRecord r : history.snapshot()) {
            if (r.uuid().equals(id)) {
                out.add(r);
            }
        }
        return out;
    }

    /** Every recorded death, oldest→newest (a fresh list; records are shared). */
    public List<DeathRecord> allRecords() {
        return new ArrayList<>(history.snapshot());
    }

    /** The newest {@code limit} deaths, newest first (a fresh list; records are shared). */
    public List<DeathRecord> recent(int limit) {
        List<DeathRecord> out = new ArrayList<>();
        for (int i = history.size() - 1; i >= 0 && out.size() < limit; i--) {
            out.add(history.get(i));
        }
        return out;
    }

    // ---- pure helpers (unit-tested; no world / no filesystem) -------------

    /**
     * Deaths within {@code radius} carriages of {@code spawnCarriage} that have a known carriage,
     * preserving oldest→newest order (so the last element is the most recent). Just the depth-band
     * filter — the recency/proximity-weighted pick over the result lives in the registry.
     */
    static List<DeathRecord> eligible(List<DeathRecord> historyOldestFirst, int spawnCarriage, int radius) {
        return eligible(historyOldestFirst, spawnCarriage, radius, null);
    }

    /**
     * As {@link #eligible(List, int, int)}, also restricted to the {@code difficulty} partition
     * (compared through {@link #partitionOf}, so untagged records answer to
     * {@link #LEGACY_DIFFICULTY}). A null/blank {@code difficulty} filters nothing.
     */
    static List<DeathRecord> eligible(List<DeathRecord> historyOldestFirst, int spawnCarriage, int radius,
                                      String difficulty) {
        boolean byPartition = difficulty != null && !difficulty.isEmpty();
        List<DeathRecord> out = new ArrayList<>();
        for (DeathRecord r : historyOldestFirst) {
            if (r.carriage() == NO_CARRIAGE) {
                continue; // died off a train — no depth to compare
            }
            if (Math.abs((long) r.carriage() - spawnCarriage) > radius) {
                continue;
            }
            if (byPartition && !partitionOf(r).equals(difficulty)) {
                continue; // a life from another difficulty's isolated profile
            }
            out.add(r);
        }
        return out;
    }

    // ---- persistence ------------------------------------------------------

    static void write(CompoundTag tag, List<DeathRecord> history, long nextId) {
        ListTag deaths = new ListTag();
        for (DeathRecord r : history) {
            CompoundTag entry = new CompoundTag();
            entry.putLong(TAG_ID, r.id());
            NbtCompat.putUUID(entry, TAG_UUID, r.uuid());
            if (r.name() != null) {
                entry.putString(TAG_NAME, r.name());
            }
            entry.putInt(TAG_CARRIAGE, r.carriage());
            // Omitted when unknown, so a record written by a pre-partition build and one written now
            // with no difficulty available round-trip to the same bytes.
            if (r.difficulty() != null && !r.difficulty().isEmpty()) {
                entry.putString(TAG_DIFFICULTY, r.difficulty());
            }
            entry.put(TAG_SNAPSHOT, r.snapshot().copy());
            writeTagList(entry, TAG_FRIENDS, r.friendSnapshots());
            writeTagList(entry, TAG_PETS, r.petSnapshots());
            writeTagList(entry, TAG_DRAFTS, r.drafts());
            deaths.add(entry);
        }
        tag.put(TAG_DEATHS, deaths);
        tag.putLong(TAG_NEXT_ID, nextId);
    }

    /** Read the death log into {@code out} (cleared first); returns the next free id. */
    static long read(CompoundTag tag, List<DeathRecord> out) {
        out.clear();
        long maxId = 0L;
        long fallbackId = 1L;
        // Current format.
        ListTag deaths = NbtCompat.getListOfType(tag, TAG_DEATHS, Tag.TAG_COMPOUND);
        for (int i = 0; i < deaths.size(); i++) {
            CompoundTag entry = NbtCompat.compoundAt(deaths, i);
            if (!NbtCompat.hasUUID(entry, TAG_UUID)) {
                continue;
            }
            long id = NbtCompat.getLongOr(entry, TAG_ID, fallbackId);
            fallbackId = Math.max(fallbackId, id) + 1;
            maxId = Math.max(maxId, id);
            int carriage = NbtCompat.getIntOr(entry, TAG_CARRIAGE, NO_CARRIAGE);
            String name = NbtCompat.getStringOr(entry, TAG_NAME, null);
            String difficulty = NbtCompat.getStringOr(entry, TAG_DIFFICULTY, "");
            out.add(new DeathRecord(id, NbtCompat.getUUID(entry, TAG_UUID), name, carriage, difficulty,
                NbtCompat.getCompoundOrEmpty(entry, TAG_SNAPSHOT),
                readTagList(entry, TAG_FRIENDS), readTagList(entry, TAG_PETS),
                readTagList(entry, TAG_DRAFTS)));
        }
        // Back-compat: the pre-death-log global format stored one snapshot per player under "Lives".
        if (out.isEmpty() && NbtCompat.containsOfType(tag, TAG_LEGACY_LIVES, Tag.TAG_LIST)) {
            ListTag lives = NbtCompat.getListOfType(tag, TAG_LEGACY_LIVES, Tag.TAG_COMPOUND);
            for (int i = 0; i < lives.size(); i++) {
                CompoundTag entry = NbtCompat.compoundAt(lives, i);
                if (!NbtCompat.hasUUID(entry, TAG_UUID)) {
                    continue;
                }
                long id = fallbackId++;
                maxId = Math.max(maxId, id);
                String name = NbtCompat.getStringOr(entry, TAG_NAME, null);
                out.add(new DeathRecord(id, NbtCompat.getUUID(entry, TAG_UUID), name, NO_CARRIAGE,
                    NbtCompat.getCompoundOrEmpty(entry, TAG_SNAPSHOT)));
            }
        }
        long storedNext = NbtCompat.getLongOr(tag, TAG_NEXT_ID, 0L);
        return Math.max(storedNext, maxId + 1);
    }

    /** Friend snapshots stored under {@code entry}, or empty — a missing key (every older record) reads as none. */
    /**
     * Write {@code tags} under {@code key}, omitting the key entirely when empty — so a record with no
     * friends (or no pets) round-trips to the same bytes a pre-friend / pre-pet build would write.
     */
    private static void writeTagList(CompoundTag entry, String key, List<CompoundTag> tags) {
        if (tags.isEmpty()) {
            return;
        }
        ListTag out = new ListTag();
        for (CompoundTag t : tags) {
            out.add(t.copy());
        }
        entry.put(key, out);
    }

    /** Read a compound list written by {@link #writeTagList}; a missing key reads as empty. */
    private static List<CompoundTag> readTagList(CompoundTag entry, String key) {
        if (!NbtCompat.containsOfType(entry, key, Tag.TAG_LIST)) {
            return List.of();
        }
        ListTag list = NbtCompat.getListOfType(entry, key, Tag.TAG_COMPOUND);
        List<CompoundTag> out = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            out.add(NbtCompat.compoundAt(list, i));
        }
        return List.copyOf(out);
    }

    private void load() {
        if (path == null || !Files.exists(path)) {
            return;
        }
        try {
            //? if >=1.21.1 {
            CompoundTag tag = NbtIo.readCompressed(path, NbtAccounter.unlimitedHeap());
            //?} else {
            /*CompoundTag tag = NbtIo.readCompressed(path.toFile());*/
            //?}
            if (tag != null) {
                List<DeathRecord> loaded = new ArrayList<>();
                nextId = read(tag, loaded);
                loaded.forEach(history::append);
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.error("[playermob] failed to load global lives from {}", path, e);
        }
    }

    /**
     * Queue an O(1) snapshot of the log for the IO thread. Everything that grows with the history — the
     * NBT build ({@link #write}), gzip and disk IO — runs on the worker, so a death costs the server
     * thread the same on a 60,000-life log as on an empty one. The snapshot never changes after this
     * (see {@link SnapshotLog}) and stored records are never mutated, so the worker can read it while the
     * server thread keeps appending.
     */
    private void save() {
        if (path == null) {
            return;
        }
        writer.submit(new PendingSave(path, history.snapshot(), nextId));
    }

    /**
     * Block until every queued save has reached disk. Called when the server saves its worlds (autosave,
     * {@code /save-all}, shutdown) so a quit or crash after that point loses nothing.
     */
    public static void flushPendingWrites() {
        WRITER.flush();
    }

    /**
     * IO-thread sink: build the NBT from the snapshot, write it to a sibling temp file, then rename over
     * the store so a crash mid-write can't corrupt it.
     */
    static void writeAtomically(PendingSave save) {
        Path target = save.path();
        Path tmp = target.resolveSibling(target.getFileName() + TMP_SUFFIX);
        try {
            CompoundTag tag = new CompoundTag();
            write(tag, save.records(), save.nextId());
            Files.createDirectories(target.getParent());
            //? if >=1.21.1 {
            NbtIo.writeCompressed(tag, tmp);
            //?} else {
            /*NbtIo.writeCompressed(tag, tmp.toFile());*/
            //?}
            try {
                Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.error("[playermob] failed to save global lives to {}", target, e);
        }
    }

    /**
     * One-time import of legacy per-world {@code lastLife} data (from builds before this
     * store existed) into the log, with an unknown carriage. Drained from the overworld's
     * {@link PlayerLifeStore} so it never re-imports.
     */
    private void migrateFromWorld(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        if (overworld == null) {
            return;
        }
        Map<UUID, CompoundTag> legacyLife = new HashMap<>();
        Map<UUID, String> legacyName = new HashMap<>();
        PlayerLifeStore.get(overworld).drainLegacyLastLives(legacyLife, legacyName);
        if (legacyLife.isEmpty()) {
            return;
        }
        for (Map.Entry<UUID, CompoundTag> e : legacyLife.entrySet()) {
            history.append(new DeathRecord(nextId++, e.getKey(), legacyName.get(e.getKey()), NO_CARRIAGE, e.getValue()));
        }
        save();
        LOGGER.info("[playermob] imported {} legacy past life/lives into the global death log", legacyLife.size());
    }
}
