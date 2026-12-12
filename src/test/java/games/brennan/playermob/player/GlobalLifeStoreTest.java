package games.brennan.playermob.player;

import games.brennan.playermob.compat.NbtCompat;
import games.brennan.playermob.compat.TrainConfinement;
import games.brennan.playermob.player.GlobalLifeStore.DeathRecord;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pure-logic oracle for {@link GlobalLifeStore}: the death-log NBT round-trip, the carriage-band
 * eligibility filter, and the query accessors the reincarnation source registry consumes. No
 * Minecraft world (only {@link CompoundTag}/{@link UUID}), like {@code PlayerLifeRecordTest}; the
 * filesystem path is exercised in-game. The recency/proximity-weighted pick and the
 * one-echo-per-life session behaviour now live in the registry — see {@code ReincarnationWeightingTest}
 * and {@code ReincarnationSourcesTest}.
 */
class GlobalLifeStoreTest {

    private static final int NONE = TrainConfinement.NO_CARRIAGE;

    private static UUID uuid(int n) {
        return new UUID(0L, n);
    }

    private static CompoundTag snap(String marker) {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", "playermob:player_mob");
        tag.putString("Marker", marker);
        return tag;
    }

    private static DeathRecord rec(long id, int player, int carriage, String marker) {
        return new DeathRecord(id, uuid(player), "P" + player, carriage, snap(marker));
    }

    // ---- NBT round-trip ----

    @Test
    void writeReadRoundTrip() {
        List<DeathRecord> history = List.of(
            rec(1, 1, 0, "a"), rec(2, 2, 25, "b"), rec(3, 3, -40, "c"));
        CompoundTag tag = new CompoundTag();
        GlobalLifeStore.write(tag, history, 4L);

        List<DeathRecord> back = new ArrayList<>();
        long nextId = GlobalLifeStore.read(tag, back);

        assertEquals(3, back.size());
        assertEquals(4L, nextId);
        assertEquals(2L, back.get(1).id());
        assertEquals(uuid(2), back.get(1).uuid());
        assertEquals("P2", back.get(1).name());
        assertEquals(25, back.get(1).carriage());
        assertEquals("b", NbtCompat.getStringOr(back.get(1).snapshot(), "Marker", ""));
        assertEquals(-40, back.get(2).carriage());
    }

    @Test
    void writeReadRoundTripPreservesFriendSnapshots() {
        CompoundTag alice = snap("alice");
        alice.putString(GlobalLifeStore.FRIEND_LABEL_KEY, "Alice");
        CompoundTag bob = snap("bob");
        bob.putString(GlobalLifeStore.FRIEND_LABEL_KEY, "Bob");
        DeathRecord hosted = new DeathRecord(1, uuid(1), "P1", 0, snap("host"), List.of(alice, bob));
        DeathRecord lonely = new DeathRecord(2, uuid(2), "P2", 3, snap("solo")); // 5-arg ctor -> no friends

        CompoundTag tag = new CompoundTag();
        GlobalLifeStore.write(tag, List.of(hosted, lonely), 3L);
        List<DeathRecord> back = new ArrayList<>();
        GlobalLifeStore.read(tag, back);

        List<CompoundTag> friends = back.get(0).friendSnapshots();
        assertEquals(2, friends.size());
        assertEquals("Alice", NbtCompat.getStringOr(friends.get(0), GlobalLifeStore.FRIEND_LABEL_KEY, ""));
        assertEquals("bob", NbtCompat.getStringOr(friends.get(1), "Marker", ""));
        // No friends -> no "Friends" tag written -> reads back empty (the path an older lives.dat takes).
        assertTrue(back.get(1).friendSnapshots().isEmpty());
    }

    @Test
    void writeReadRoundTripPreservesDrafts() {
        CompoundTag book = new CompoundTag();
        book.putString("id", "minecraft:writable_book");
        book.putInt("count", 1);
        DeathRecord writer = new DeathRecord(1, uuid(1), "P1", 0, "normal", snap("w"),
            List.of(), List.of(), List.of(book));
        DeathRecord reader = new DeathRecord(2, uuid(2), "P2", 3, snap("r")); // 5-arg ctor -> no drafts

        CompoundTag tag = new CompoundTag();
        GlobalLifeStore.write(tag, List.of(writer, reader), 3L);
        List<DeathRecord> back = new ArrayList<>();
        GlobalLifeStore.read(tag, back);

        assertEquals(List.of(book), back.get(0).drafts());
        assertTrue(back.get(1).drafts().isEmpty());
        // A record with no drafts writes no Drafts key at all (byte-identical to a pre-draft build).
        ListTag deaths = NbtCompat.getListOfType(tag, "Deaths", net.minecraft.nbt.Tag.TAG_COMPOUND);
        assertTrue(NbtCompat.compoundAt(deaths, 0).contains("Drafts"));
        assertFalse(NbtCompat.compoundAt(deaths, 1).contains("Drafts"));
    }

    @Test
    void appendStoresDefensiveCopiesOfDrafts() {
        GlobalLifeStore store = new GlobalLifeStore();
        CompoundTag book = new CompoundTag();
        book.putString("id", "minecraft:writable_book");
        List<CompoundTag> drafts = new ArrayList<>(List.of(book));
        store.append(uuid(1), "P1", 0, "normal", snap("a"), List.of(), List.of(), drafts);
        book.putString("id", "mutated");
        drafts.clear();
        assertEquals("minecraft:writable_book",
            NbtCompat.getStringOr(store.allRecords().get(0).drafts().get(0), "id", ""));
    }

    @Test
    void claimDraftConsumesItOnceAcrossEchoes() {
        GlobalLifeStore store = new GlobalLifeStore();
        CompoundTag a = new CompoundTag();
        a.putString("id", "minecraft:writable_book");
        a.putString("marker", "a");
        CompoundTag b = a.copy();
        b.putString("marker", "b");
        store.append(uuid(1), "P1", 0, "normal", snap("w"), List.of(), List.of(), List.of(a, b));
        long id = store.allRecords().get(0).id();

        assertTrue(store.claimDraft(id, b), "first hand-back of b is owed");
        assertEquals(List.of(a), store.allRecords().get(0).drafts(), "b is gone, a remains");
        // A second echo of the same life still holding b claims it: exact match is gone, so the
        // fallback consumes the remaining draft (a) — one release per stored draft, never more.
        assertTrue(store.claimDraft(id, b));
        assertTrue(store.allRecords().get(0).drafts().isEmpty());
        assertFalse(store.claimDraft(id, a), "nothing left to owe");
        assertFalse(store.claimDraft(id + 99, a), "unknown record");
    }

    // ---- cancelled deaths ----

    @Test
    void appendReturnsTheNewRecordsId() {
        GlobalLifeStore store = new GlobalLifeStore();
        long first = store.append(uuid(1), "P1", 0, "normal", snap("a"), List.of(), List.of(), List.of());
        long second = store.append(uuid(1), "P1", 3, "normal", snap("b"), List.of(), List.of(), List.of());
        assertEquals(first, store.allRecords().get(0).id());
        assertEquals(second, store.allRecords().get(1).id());
        assertTrue(second > first);
    }

    @Test
    void removeDropsOnlyThatRecordAndIdsAreNotReused() {
        GlobalLifeStore store = new GlobalLifeStore();
        long a = store.append(uuid(1), "P1", 0, "normal", snap("a"), List.of(), List.of(), List.of());
        long saved = store.append(uuid(1), "P1", 5, "normal", snap("saved"), List.of(), List.of(), List.of());
        long c = store.append(uuid(2), "P2", 9, "normal", snap("c"), List.of(), List.of(), List.of());

        assertTrue(store.remove(saved), "a cancelled death's record is dropped");
        assertEquals(List.of(a, c), store.allRecords().stream().map(DeathRecord::id).toList());
        assertEquals("a", NbtCompat.getStringOr(store.mostRecentForPlayer(uuid(1)), "Marker", ""),
            "the player's newest life is the real one again");

        long next = store.append(uuid(1), "P1", 6, "normal", snap("d"), List.of(), List.of(), List.of());
        assertTrue(next > c, "a removed id is never handed out again");

        CompoundTag tag = new CompoundTag();
        GlobalLifeStore.write(tag, store.allRecords(), next + 1);
        List<DeathRecord> back = new ArrayList<>();
        GlobalLifeStore.read(tag, back);
        assertEquals(List.of(a, c, next), back.stream().map(DeathRecord::id).toList());
    }

    @Test
    void removeOfAnUnknownIdIsANoOp() {
        GlobalLifeStore store = new GlobalLifeStore();
        long a = store.append(uuid(1), "P1", 0, "normal", snap("a"), List.of(), List.of(), List.of());
        assertFalse(store.remove(a + 99));
        assertTrue(store.remove(a));
        assertFalse(store.remove(a), "already gone");
        assertTrue(store.isEmpty());
    }

    @Test
    void readLegacyLivesFormatMigratesWithUnknownCarriage() {
        // Pre-death-log global format: one snapshot per player under "Lives", no ids/carriage.
        CompoundTag tag = new CompoundTag();
        ListTag lives = new ListTag();
        CompoundTag e = new CompoundTag();
        NbtCompat.putUUID(e, "UUID", uuid(7));
        e.putString("Name", "Old");
        e.put("Snapshot", snap("legacy"));
        lives.add(e);
        tag.put("Lives", lives);

        List<DeathRecord> back = new ArrayList<>();
        long nextId = GlobalLifeStore.read(tag, back);

        assertEquals(1, back.size());
        assertEquals(NONE, back.get(0).carriage());
        assertEquals("legacy", NbtCompat.getStringOr(back.get(0).snapshot(), "Marker", ""));
        assertTrue(back.get(0).id() >= 1L);
        assertTrue(nextId > back.get(0).id());
    }

    // ---- carriage-band eligibility (pure filter; the weighted pick lives in the registry) ----

    @Test
    void eligibleFiltersByBandAndUnknownCarriage() {
        List<DeathRecord> history = List.of(
            rec(1, 1, 0, "here"),
            rec(2, 2, 25, "near"),
            rec(3, 3, 31, "tooFar"),      // |31-0| = 31 > 30
            rec(4, 4, -30, "edge"),       // |-30-0| = 30 == radius -> in
            rec(5, 5, NONE, "offTrain")); // unknown carriage -> excluded

        List<DeathRecord> band = GlobalLifeStore.eligible(history, 0, 30);
        assertEquals(List.of(1L, 2L, 4L), band.stream().map(DeathRecord::id).toList());
    }

    // ---- difficulty partition (each vanilla difficulty keeps its own echoes) ----

    @Test
    void partitionOfTreatsAnUntaggedLifeAsTheLegacyDifficulty() {
        assertEquals("normal", GlobalLifeStore.LEGACY_DIFFICULTY);
        assertEquals("normal", GlobalLifeStore.partitionOf(rec(1, 1, 0, "old")));       // no difficulty
        assertEquals("normal", GlobalLifeStore.partitionOf(
            new DeathRecord(2, uuid(2), "P2", 0, "", snap("blank"), List.of())));
        assertEquals("hard", GlobalLifeStore.partitionOf(
            new DeathRecord(3, uuid(3), "P3", 0, "hard", snap("h"), List.of())));
    }

    @Test
    void writeReadRoundTripPreservesTheDifficulty() {
        DeathRecord onHard = new DeathRecord(1, uuid(1), "P1", 0, "hard", snap("h"), List.of());
        DeathRecord untagged = rec(2, 2, 5, "old"); // the shape a pre-partition lives.dat holds

        CompoundTag tag = new CompoundTag();
        GlobalLifeStore.write(tag, List.of(onHard, untagged), 3L);
        List<DeathRecord> back = new ArrayList<>();
        GlobalLifeStore.read(tag, back);

        assertEquals("hard", back.get(0).difficulty());
        assertEquals("", back.get(1).difficulty(), "an unknown difficulty round-trips as unknown");
        // Unknown is written as an ABSENT key, so the record is byte-identical to a pre-partition one.
        assertTrue(NbtCompat.getListOfType(tag, "Deaths", 10).size() == 2);
        assertEquals("", NbtCompat.getStringOr(NbtCompat.compoundAt(
            NbtCompat.getListOfType(tag, "Deaths", 10), 1), "Difficulty", ""));
    }

    @Test
    void eligibleRestrictsToOnePartition() {
        List<DeathRecord> history = List.of(
            rec(1, 1, 0, "untagged"),                                                    // -> normal
            new DeathRecord(2, uuid(2), "P2", 0, "normal", snap("normal"), List.of()),
            new DeathRecord(3, uuid(3), "P3", 0, "hard", snap("hard"), List.of()),
            new DeathRecord(4, uuid(4), "P4", 0, "peaceful", snap("peaceful"), List.of()));

        assertEquals(List.of(1L, 2L),
            GlobalLifeStore.eligible(history, 0, 30, "normal").stream().map(DeathRecord::id).toList(),
            "the untagged history is reachable on Normal");
        assertEquals(List.of(3L),
            GlobalLifeStore.eligible(history, 0, 30, "hard").stream().map(DeathRecord::id).toList());
        assertEquals(List.of(),
            GlobalLifeStore.eligible(history, 0, 30, "easy").stream().map(DeathRecord::id).toList());
        assertEquals(List.of(1L, 2L, 3L, 4L),
            GlobalLifeStore.eligible(history, 0, 30, null).stream().map(DeathRecord::id).toList(),
            "no partition requested -> no partition filter");
    }

    @Test
    void recordsInBandRestrictsToOnePartition() {
        GlobalLifeStore store = new GlobalLifeStore();
        store.append(uuid(1), "A", 0, "hard", snap("onHard"), List.of());
        store.append(uuid(2), "B", 0, "peaceful", snap("onPeaceful"), List.of());
        store.append(uuid(3), "C", 0, snap("untagged")); // legacy append -> normal

        assertEquals(List.of("onHard"), markers(store.recordsInBand(0, "hard")));
        assertEquals(List.of("untagged"), markers(store.recordsInBand(0, "normal")));
        assertEquals(List.of("onHard", "onPeaceful", "untagged"), markers(store.recordsInBand(0)));
    }

    private static List<String> markers(List<DeathRecord> records) {
        return records.stream().map(r -> NbtCompat.getStringOr(r.snapshot(), "Marker", "")).toList();
    }

    // ---- query accessors consumed by the reincarnation source registry ----

    @Test
    void recordsInBandUsesTheDepthBandAndExcludesUnknownCarriage() {
        GlobalLifeStore store = new GlobalLifeStore();
        store.append(uuid(1), "A", 0, snap("here"));
        store.append(uuid(2), "B", 30, snap("edge"));   // |30-0| == radius -> in
        store.append(uuid(3), "C", 31, snap("tooFar")); // out of band
        store.append(uuid(4), "D", NONE, snap("offTrain"));

        assertEquals(List.of("here", "edge"),
            store.recordsInBand(0).stream().map(r -> NbtCompat.getStringOr(r.snapshot(), "Marker", "")).toList());
        // No spawn carriage -> nothing to compare depth against.
        assertTrue(store.recordsInBand(NONE).isEmpty());
    }

    @Test
    void recordsForPlayerReturnsThatPlayersLivesOldestFirst() {
        GlobalLifeStore store = new GlobalLifeStore();
        store.append(uuid(1), "A", 0, snap("a1"));
        store.append(uuid(2), "B", 0, snap("b"));
        store.append(uuid(1), "A", 0, snap("a2"));

        assertEquals(List.of("a1", "a2"),
            store.recordsForPlayer(uuid(1)).stream().map(r -> NbtCompat.getStringOr(r.snapshot(), "Marker", "")).toList());
        assertTrue(store.recordsForPlayer(uuid(42)).isEmpty());
    }

    @Test
    void allRecordsAndRecentExposeTheLogOldestAndNewestFirst() {
        GlobalLifeStore store = new GlobalLifeStore();
        store.append(uuid(1), "A", 0, snap("a"));
        store.append(uuid(2), "B", 0, snap("b"));
        store.append(uuid(3), "C", 0, snap("c"));

        assertEquals(List.of("a", "b", "c"),
            store.allRecords().stream().map(r -> NbtCompat.getStringOr(r.snapshot(), "Marker", "")).toList());
        assertEquals(List.of("c", "b"),
            store.recent(2).stream().map(r -> NbtCompat.getStringOr(r.snapshot(), "Marker", "")).toList());
        assertEquals(3, store.recent(10).size()); // limit beyond size -> whole log
    }

    @Test
    void mostRecentForPlayerReturnsLatestDeath() {
        GlobalLifeStore store = new GlobalLifeStore();
        store.append(uuid(1), "A", 0, snap("first"));
        store.append(uuid(2), "B", 0, snap("other"));
        store.append(uuid(1), "A", 0, snap("second"));
        assertEquals("second", NbtCompat.getStringOr(store.mostRecentForPlayer(uuid(1)), "Marker", ""));
        assertTrue(store.hasAnyForPlayer(uuid(1)));
        assertNull(store.mostRecentForPlayer(uuid(42)));
    }

    // ---- persistence hand-off: O(1) snapshot on the server thread, NBT built on the IO thread ----

    /** Queues tasks instead of running them; the test decides when the "IO thread" runs. */
    private static final class FakeExecutor implements Executor {
        final Deque<Runnable> queue = new ArrayDeque<>();

        @Override
        public void execute(Runnable task) {
            queue.add(task);
        }

        void runAll() {
            while (!queue.isEmpty()) {
                queue.poll().run();
            }
        }
    }

    private static CompoundTag book(String marker) {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", "minecraft:writable_book");
        tag.putString("marker", marker);
        return tag;
    }

    @Test
    void savesReachDiskOnlyThroughTheIoSinkAndReloadIdentically(@TempDir Path dir) {
        Path file = dir.resolve("playermob").resolve("lives.dat");
        FakeExecutor io = new FakeExecutor();
        GlobalLifeStore store = new GlobalLifeStore(file, new CoalescingWriter<>(io, GlobalLifeStore::writeAtomically));
        store.append(uuid(1), "A", 4, "hard", snap("a"), List.of(snap("friend")), List.of(snap("pet")),
            List.of(book("d")));
        store.append(uuid(2), "B", NONE, snap("b"));

        assertFalse(Files.exists(file), "nothing is written on the appending (server) thread");
        io.runAll();
        assertTrue(Files.exists(file));
        assertFalse(Files.exists(dir.resolve("playermob").resolve("lives.dat.tmp")), "temp file renamed away");

        GlobalLifeStore reloaded = new GlobalLifeStore(file, new CoalescingWriter<>(new FakeExecutor(), s -> { }))
            .loadForTest();
        assertEquals(store.allRecords(), reloaded.allRecords());
        reloaded.append(uuid(3), "C", 0, snap("c"));
        assertEquals(3L, reloaded.allRecords().get(2).id(), "nextId survives the round-trip");
    }

    @Test
    void aQueuedSnapshotIsUnaffectedByLaterAppendsAndDraftClaims() {
        FakeExecutor io = new FakeExecutor();
        List<GlobalLifeStore.PendingSave> taken = new ArrayList<>();
        GlobalLifeStore store = new GlobalLifeStore(Path.of("unused", "lives.dat"),
            new CoalescingWriter<>(io, taken::add));
        CompoundTag a = book("a");
        CompoundTag b = book("b");
        store.append(uuid(1), "A", 0, "normal", snap("w"), List.of(), List.of(), List.of(a, b));
        io.runAll();
        GlobalLifeStore.PendingSave first = taken.get(0);

        long id = store.allRecords().get(0).id();
        assertTrue(store.claimDraft(id, a));
        store.append(uuid(2), "B", 0, snap("later"));

        assertEquals(1, first.records().size(), "later appends are invisible to the queued snapshot");
        assertEquals(List.of(a, b), first.records().get(0).drafts(), "claimDraft is copy-on-write");
        assertEquals(2L, first.nextId());

        io.runAll(); // the claim + append coalesce into one newer save
        GlobalLifeStore.PendingSave latest = taken.get(taken.size() - 1);
        assertEquals(2, latest.records().size());
        assertEquals(List.of(b), latest.records().get(0).drafts());
        assertEquals(3L, latest.nextId());
    }

    /**
     * Benchmark-style guard for the per-death server-thread cost: with the IO executor never run (no
     * disk), the median {@code append} on a 60,000-life store must be within a small factor of the same
     * append on a 100-life store. Before the O(1) snapshot, every append rebuilt and deep-copied the whole
     * log's NBT, so the large store was hundreds of times slower.
     */
    @Test
    void appendCostDoesNotScaleWithHistorySize() {
        long small = medianAppendNanos(100);
        long large = medianAppendNanos(60_000);
        System.out.printf("[GlobalLifeStore append] median %.1f us @ 100 lives, %.1f us @ 60,000 lives%n",
            small / 1_000.0, large / 1_000.0);
        assertTrue(large < 5 * small + 500_000,
            "append at 60k lives took " + large + " ns vs " + small + " ns at 100 lives");
    }

    private static long medianAppendNanos(int historySize) {
        GlobalLifeStore store = new GlobalLifeStore(Path.of("unused", "lives.dat"),
            new CoalescingWriter<>(new FakeExecutor(), s -> { })); // IO never runs
        CompoundTag snapshot = benchSnapshot();
        for (int i = 0; i < historySize; i++) {
            store.append(uuid(i % 50), "P", i % 200, "normal", snapshot, List.of());
        }
        for (int i = 0; i < 300; i++) { // warm-up
            store.append(uuid(1), "P", 0, "normal", snapshot, List.of());
        }
        long[] samples = new long[201];
        for (int i = 0; i < samples.length; i++) {
            long t0 = System.nanoTime();
            store.append(uuid(1), "P", 0, "normal", snapshot, List.of());
            samples[i] = System.nanoTime() - t0;
        }
        Arrays.sort(samples);
        return samples[samples.length / 2];
    }

    /** A modest stand-in for a real reincarnation snapshot (~a dozen fields + a nested compound). */
    private static CompoundTag benchSnapshot() {
        CompoundTag tag = snap("bench");
        for (int i = 0; i < 10; i++) {
            tag.putString("Field" + i, "value-" + i);
        }
        CompoundTag nested = new CompoundTag();
        nested.putInt("Health", 20);
        tag.put("Attributes", nested);
        return tag;
    }
}
