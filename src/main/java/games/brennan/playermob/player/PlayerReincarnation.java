package games.brennan.playermob.player;

import com.mojang.authlib.minecraft.MinecraftProfileTexture;
import com.mojang.logging.LogUtils;
import games.brennan.playermob.PlayerMobConfig;
import games.brennan.playermob.PlayerMobRegistry;
import games.brennan.playermob.compat.PlayerMobSpawnHooks;
import games.brennan.playermob.compat.FreePlayQuery;
import games.brennan.playermob.compat.ReincarnationCaptureGate;
import games.brennan.playermob.compat.ReincarnationDifficulty;
import games.brennan.playermob.compat.ReincarnationQuery;
import games.brennan.playermob.compat.ReincarnationRecord;
import games.brennan.playermob.compat.ReincarnationSources;
import games.brennan.playermob.compat.ItemDataCompat;
import games.brennan.playermob.compat.PetSnapshots;
import games.brennan.playermob.compat.RegistryCompat;
import games.brennan.playermob.compat.TrainConfinement;
import games.brennan.playermob.entity.DispositionResolver;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ServerLevelAccessor;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Turns a dying player into a reincarnation snapshot, and a stored snapshot into
 * a spawn egg. The bridge between {@link PlayerLifeStore} (what the player did and
 * carried) and the {@link PlayerMobEntity} that is later summoned to embody it.
 *
 * <p>The snapshot is built by populating a throwaway "ghost" PlayerMobEntity and
 * serialising it with the entity's own {@code addAdditionalSaveData} — so the NBT
 * keys (traits, equipment, backpack, skin) are guaranteed to match what the entity
 * reads back, with no hand-assembled tags. The egg carries that snapshot in its
 * {@code ENTITY_DATA} component, which vanilla merges onto the spawned mob.</p>
 */
public final class PlayerReincarnation {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * Separate per-spawn chances that a Dungeon-Train ({@link net.minecraft.world.entity.MobSpawnType#EVENT})
     * PlayerMob embodies a stored past life instead of a fresh mob: one slice for a <em>local</em>
     * life (the player's own death log) and an equal, independent slice for a <em>remote</em> life
     * supplied by an integrating mod. They partition the spawn roll ({@code SELF} + {@code REMOTE}
     * + fresh = 1), so a remote pool never erodes the local self-reincarnation chance. Named
     * constants in the mod's convention (cf. {@code PlayerMobConfig.customSkinChance}); compose on
     * top of Dungeon Train's own "1-in-N" decision to spawn a group at all.
     */
    public static final float SELF_REINCARNATION_CHANCE = 0.25F;   // 1-in-4 EVENT spawns try a LOCAL past life (self allowed)
    public static final float REMOTE_REINCARNATION_CHANCE = 0.25F; // a further 1-in-4 try a REMOTE past life (never the live player)

    /** Slots copied verbatim from the dead player onto the reincarnated mob. */
    private static final EquipmentSlot[] WORN_SLOTS = {
        EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET,
        EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND
    };

    /**
     * Radius, in blocks, scanned around a dying player for the loved-one PlayerMobs whose snapshots
     * become friend-echoes (see {@link #captureFriendSnapshots}). Generous enough to span a few
     * Dungeon-Train carriages, since loving mobs travel with the player; only loaded mobs are seen.
     */
    private static final double FRIEND_SCAN_RADIUS = 64.0;

    /** Most loved-one snapshots kept per death — bounds {@code lives.dat} growth (most-loved first). */
    private static final int FRIEND_SNAPSHOT_CAP = 4;

    /**
     * Radius, in blocks, scanned around a dying player for loaded animals they had tamed that the
     * life's {@link PetLedger} does not already hold (see {@link #capturePetSnapshots}) — pets tamed
     * before lives kept a ledger. The same reach as {@link #FRIEND_SCAN_RADIUS}.
     */
    private static final double PET_SCAN_RADIUS = FRIEND_SCAN_RADIUS;

    /**
     * Most pet snapshots kept per death. A tamed animal's NBT is not small — a horse carries its
     * inventory and attributes — so the log keeps only the three the life is most likely to be
     * remembered by.
     */
    private static final int PET_SNAPSHOT_CAP = 3;

    private PlayerReincarnation() {}

    /**
     * The player's profile name. authlib 9 (MC 26.x) made {@code GameProfile} record-style,
     * renaming {@code getName()} → {@code name()}.
     */
    private static String profileName(ServerPlayer player) {
        //? if >=1.21.11 {
        /*return player.getGameProfile().name();
        *///?} else {
        return player.getGameProfile().getName();
        //?}
    }

    private static ServerLevel levelOf(ServerPlayer player) {
        //? if >=1.21.11 {
        /*return player.level(); // 26.x: ServerPlayer.serverLevel() → level()
        *///?} else {
        return player.serverLevel();
        //?}
    }

    /** {@link #onDeath}'s result when no record was written (capture vetoed, or it failed). */
    public static final long NO_RECORD = 0L;

    /**
     * Called from the player-death mixin at the HEAD of {@code die()} (inventory still intact).
     * Snapshots this life into the global death log and returns the new record's id, or
     * {@link #NO_RECORD}. The death is not final yet: a mod may still cancel it (on NeoForge/Forge the
     * death event fires inside {@code die()}, after this). The mixin then calls {@link #confirmDeath}
     * once the death goes through, or {@link #cancelledDeath} when it does not, so a totem that saves
     * through the death event leaves no echo. Never throws into the death flow.
     */
    public static long onDeath(ServerPlayer player) {
        try {
            // Settle the reflex windows still open (actions, pace, unresolved first hits) into the
            // live record before it is read, and forget this life's timers.
            ReflexHooks.onPlayerDeath(player);
            //? if >=1.21.11 {
            /*ServerLevel level = player.level(); // 26.x: ServerPlayer.serverLevel() → level()
            *///?} else {
            ServerLevel level = player.serverLevel();
            //?}
            PlayerLifeStore store = PlayerLifeStore.get(level);
            PlayerLifeRecord record = store.current(player.getUUID());
            // A consuming mod may veto capturing this death into the reincarnation pool — e.g.
            // Dungeon Train excludes "Free Play" (sandbox) deaths so a consequence-free run never
            // spawns echoes of itself. Default (no consumer) captures every death.
            if (ReincarnationCaptureGate.shouldCapture(player)) {
                CompoundTag snapshot = buildSnapshot(level, player, record);
                // Stamp the life's Free Play provenance into the snapshot so it rides through the
                // relay verbatim (remote echoes) and gates spawning: a Free Play life reincarnates
                // only for Free Play players, a legit life only for legit players (see
                // maybeReincarnateOnSpawn / ReincarnationSources.liveCandidates).
                snapshot.putBoolean(FreePlayQuery.SNAPSHOT_TAG, FreePlayQuery.isFreePlay(player));
                // Record the carriage they died in so Dungeon-Train echoes can match depth.
                int carriage = TrainConfinement.carriageIndex(player);
                // Snapshot the PlayerMobs that loved this player so an echo of them can later return
                // alongside a friend-echo of one of those loved ones (with its last-seen gear).
                List<CompoundTag> friends = captureFriendSnapshots(level, player);
                // …and the animals they had tamed, so an echo of this life comes back with its pets.
                List<CompoundTag> pets = capturePetSnapshots(level, player);
                // …and the unsigned books they were still writing, so a LOCAL echo of this life can
                // hand the drafts back (kept beside the snapshot, never inside it — see DraftBooks).
                List<CompoundTag> drafts = captureDrafts(player);
                // The completed snapshot is appended to the GLOBAL death log (cross-world).
                GlobalLifeStore global = GlobalLifeStore.get(level.getServer());
                // File the life under the difficulty it was lived on, so it is only ever offered back
                // there (see ReincarnationDifficulty).
                return global.append(player.getUUID(), profileName(player), carriage,
                    ReincarnationDifficulty.keyFor(level), snapshot, friends, pets, drafts);
            }
        } catch (RuntimeException e) {
            LOGGER.error("[playermob] failed to snapshot reincarnation for {}", profileName(player), e);
        }
        return NO_RECORD;
    }

    /**
     * The death {@link #onDeath} snapshotted went through. A new life begins on respawn whether or not
     * the death was captured: the in-progress tally is world-scoped, so reset it (a skipped life must
     * not taint a later snapshot), and clear which past lives this player has met, so the whole
     * reincarnation pool is available to meet again. Never throws into the death flow.
     */
    public static void confirmDeath(ServerPlayer player) {
        try {
            PlayerLifeStore.get(levelOf(player)).resetCurrent(player.getUUID());
            ReincarnationSources.resetSession(player.getUUID());
        } catch (RuntimeException e) {
            LOGGER.error("[playermob] failed to reset the life of {}", profileName(player), e);
        }
    }

    /**
     * The death {@link #onDeath} snapshotted was cancelled (the player lives on): drop the record it
     * wrote, so no echo is ever made of a death that did not happen. The life tally and met-set were
     * never reset, so the life simply continues. Never throws into the death flow.
     */
    public static void cancelledDeath(ServerPlayer player, long recordId) {
        if (recordId == NO_RECORD) {
            return;
        }
        try {
            boolean removed = GlobalLifeStore.get(levelOf(player).getServer()).remove(recordId);
            LOGGER.debug("[playermob] death of {} was cancelled; death record {} {}", profileName(player),
                recordId, removed ? "dropped" : "already gone");
        } catch (RuntimeException e) {
            LOGGER.error("[playermob] failed to drop the cancelled death of {}", profileName(player), e);
        }
    }

    /**
     * Build a spawn egg stamped with the player's last-life snapshot, or
     * {@link ItemStack#EMPTY} if that player has no recorded past life.
     */
    public static ItemStack reincarnationEgg(ServerLevel level, UUID playerId) {
        GlobalLifeStore store = GlobalLifeStore.get(level.getServer());
        CompoundTag snapshot = store.mostRecentForPlayer(playerId);
        if (snapshot == null) {
            return ItemStack.EMPTY;
        }
        // An outdated life gets random reaction speeds baked into this egg (EchoReactionUpgrade).
        snapshot = EchoReactionUpgrade.upgrade(snapshot.copy(), level.getRandom());
        ItemStack egg = new ItemStack(PlayerMobRegistry.PLAYER_MOB_SPAWN_EGG);
        RegistryCompat.applyEntityData(egg, snapshot);
        String name = store.mostRecentNameForPlayer(playerId);
        ItemDataCompat.setCustomName(egg,
            Component.literal("Echo of " + (name != null ? name : "a Lost Soul")));
        return egg;
    }

    /**
     * Turn a freshly-created Dungeon-Train PlayerMob into a stored past life; returns the embodied
     * {@link ReincarnationRecord} (whose {@code friendSnapshots} the caller may replay as a
     * friend-echo), or {@code null} if it stayed a fresh mob.
     * Called from {@link PlayerMobEntity#finalizeSpawn} for {@code EVENT} spawns,
     * <em>before</em> the default skin/trait rolls — applying the snapshot via
     * {@code readAdditionalSaveData} pins the skin and traits explicit so those rolls
     * become no-ops (the same mechanism the reincarnation egg relies on).
     *
     * <p>The spawn roll is partitioned into two independent slices so the pools never compete: with
     * probability {@link #SELF_REINCARNATION_CHANCE} the mob embodies a <em>local</em> life (the
     * player's own death log, self included), else with probability {@link #REMOTE_REINCARNATION_CHANCE}
     * a <em>remote</em> life supplied by an integrating mod (never the live player themselves), else
     * it stays a fresh mob. Within the chosen pool the life is drawn for this spawn's carriage depth —
     * deaths within {@link GlobalLifeStore#CARRIAGE_RADIUS} carriages that the nearest player hasn't
     * met this life, weighted toward newer deaths and nearer carriages. An empty chosen pool returns
     * {@code null} (no cross-pool borrow) so the spawn falls back to a fresh PlayerMob. Never throws
     * into the spawn flow.</p>
     */
    public static ReincarnationRecord maybeReincarnateOnSpawn(PlayerMobEntity mob, ServerLevelAccessor world) {
        try {
            ServerLevel level = world.getLevel();
            int spawnCarriage = TrainConfinement.spawnCarriageIndex(mob);
            // The nearest player owns the "met this life" set that gates reuse (singleplayer = the player).
            Player nearest = level.getNearestPlayer(mob, -1.0);
            UUID owner = nearest == null ? null : nearest.getUUID();
            ReincarnationQuery query = ReincarnationQuery.byCarriage(spawnCarriage, owner);
            // Difficulty partition: draw only from lives lived on THIS difficulty (config, default on),
            // so each difficulty's echoes stay inside its own isolated profile.
            query = query.withDifficulty(ReincarnationDifficulty.filterFor(level));
            // Provenance match: unless a consumer disables it (dev builds), a life reincarnates only
            // for a player whose Free Play state matches the life's — Free Play echoes stay in Free
            // Play, legit in legit. Only applied when the nearby player is a real ServerPlayer; with
            // no consumer installed isFreePlay() is always false, so this narrows to legit-only.
            if (FreePlayQuery.enforceMatch() && nearest instanceof ServerPlayer sp) {
                query = query.withMatchFreePlay(FreePlayQuery.isFreePlay(sp));
            }
            // Two separate slices — [0,SELF) a local life, [SELF,SELF+REMOTE) a remote one — so a
            // remote pool never eats into the local self-reincarnation chance; the rest stays fresh.
            float roll = world.getRandom().nextFloat();
            ReincarnationRecord echo;
            boolean remote;
            if (roll < SELF_REINCARNATION_CHANCE) {
                remote = false;
                echo = ReincarnationSources.pick(level.getServer(), query, world.getRandom(), false).orElse(null);
            } else if (roll < SELF_REINCARNATION_CHANCE + REMOTE_REINCARNATION_CHANCE) {
                remote = true;
                echo = ReincarnationSources.pick(level.getServer(), query, world.getRandom(), true).orElse(null);
            } else {
                return null;
            }
            if (echo == null) {
                return null; // the chosen pool had no eligible life — stay a fresh mob
            }
            // A life captured before per-skill reaction speeds rolls them fresh (EchoReactionUpgrade);
            // upgrade() copies when it changes anything, and the stored record stays as it was.
            mob.applyCustomData(EchoReactionUpgrade.upgrade(echo.snapshot().copy(), world.getRandom()));
            // A local echo shelves the drafts its life died holding (remote picks arrive stripped —
            // ReincarnationSources.pick — so this is only ever the author's own server's log).
            if (!remote && PlayerMobConfig.echoDraftBooks() && !echo.draftBooks().isEmpty()) {
                mob.addDraftBooks(DraftBooks.load(DraftBooks.toListTag(echo.draftBooks()), mob),
                    GlobalLifeReincarnationSource.recordId(echo));
            }
            // Name the echo after the past life so it reads as a returning soul — and,
            // because AdventureItemNames skips mobs that already carry a CustomName, so AIN
            // doesn't overwrite it with a random PlayerMob name. AIN's finalizeSpawn naming
            // runs when super.finalizeSpawn returns (after this), so setting the name here
            // wins. Mirrors the reincarnation egg's "Echo of X" label.
            mob.setCustomName(Component.literal("Echo of " + echo.name()));
            mob.setCustomNameVisible(true);
            // Announce the spawn to any integrating mod (e.g. Dungeon Train's remote-echo encounter
            // journal). The dispatcher swallows observer faults, so this never disrupts the spawn.
            PlayerMobSpawnHooks.onEchoSpawned(mob, echo, remote);
            return echo;
        } catch (RuntimeException e) {
            LOGGER.error("[playermob] failed to apply a reincarnation on spawn", e);
            return null;
        }
    }

    // ---- snapshot building ------------------------------------------------

    private static CompoundTag buildSnapshot(ServerLevel level, ServerPlayer player, PlayerLifeRecord record) {
        //? if >=1.21.11 {
        /*PlayerMobEntity ghost = PlayerMobRegistry.PLAYER_MOB.create(
            level, net.minecraft.world.entity.EntitySpawnReason.MOB_SUMMONED);
        *///?} else {
        PlayerMobEntity ghost = PlayerMobRegistry.PLAYER_MOB.create(level);
        //?}
        if (ghost == null) {
            // Entity type is always registered by the time a player can die; this is
            // pure defensiveness. Fall back to a traits-only snapshot.
            CompoundTag tag = new CompoundTag();
            record.toTraits().save(tag);
            tag.putInt(ReadingTally.TRAIT_TAG, record.reading().chanceScore());
            tag.putInt(ReadingTally.FOCUS_TAG, record.reading().focusScore());
            tag.putInt(WritingTally.TRAIT_TAG, record.writing().score());
            saveShopping(level, player, tag);
            return tag;
        }

        applySkin(ghost, player);
        applyGear(ghost, player);

        CompoundTag snapshot = ghost.captureCustomData();
        // Overwrite the ghost's default 5/5/5 traits with the life-derived ones. The
        // entity already wrote the trait keys, so this is the single authoritative
        // write of FightFlight/Friendliness/ReactionSpeed.
        record.toTraits().save(snapshot);
        // The two reading traits ride beside the disposition traits under their own keys (0–10):
        // how likely the echo is to open a book, and how long it stays with one.
        snapshot.putInt(ReadingTally.TRAIT_TAG, record.reading().chanceScore());
        snapshot.putInt(ReadingTally.FOCUS_TAG, record.reading().focusScore());
        snapshot.putInt(WritingTally.TRAIT_TAG, record.writing().score());
        // …and the shopping score, from its own tally (kept apart from the conduct record).
        saveShopping(level, player, snapshot);
        // A spawn egg's ENTITY_DATA must name its entity type, or ItemStack encoding
        // throws "Missing id for entity" the moment the egg is saved in an inventory.
        snapshot.putString("id", PlayerMobRegistry.PLAYER_MOB_ID.toString());

        ghost.discard();
        return snapshot;
    }

    /**
     * Write the life's {@code Shopping} score (0–10, see {@link ShoppingTally}) and its
     * {@code ShoppingSeconds}. The score is always written, so a life that never traded makes an echo
     * with 0 rather than one that rolls a random score.
     */
    private static void saveShopping(ServerLevel level, ServerPlayer player, CompoundTag snapshot) {
        ShoppingTally tally = PlayerLifeStore.get(level).shopping(player.getUUID());
        snapshot.putInt(PlayerMobEntity.TAG_SHOPPING, tally.score());
        // How long they kept a trading screen open, on average — 0 when they never opened one,
        // which the echo reads as "unknown" and rolls its own.
        snapshot.putInt(PlayerMobEntity.TAG_SHOPPING_SECONDS, (int) Math.round(tally.averageVisitSeconds()));
    }

    /**
     * Tag the mob as a reincarnation of this player and capture the player's current skin.
     *
     * <p>We read the skin texture URL + arm model already present on the dying player's
     * authenticated {@code GameProfile} (no network download — the server populated it at login)
     * and store the URL in the reincarnation ref plus the model in the synched slim flag. The
     * renderer then draws it through the normal Mojang-URL skin path. We capture rather than
     * resolve live because vanilla {@code SkinManager} can't turn a bare uuid into a skin (see
     * {@link SourceProfileSkin}). When no textures are available (offline/dev, or a pure-offline
     * server) the ref carries no URL and the mob falls back to the default skin — and capture
     * never throws into the death snapshot.</p>
     */
    private static void applySkin(PlayerMobEntity ghost, ServerPlayer player) {
        String url = "";
        try {
            //? if >=1.21.11 {
            /*// 26.x: Entity.getServer() removed (reach it via level().getServer()), and
            // MinecraftServer.getSessionService() moved to services().sessionService().
            MinecraftProfileTexture skin = player.level().getServer().services().sessionService()
                .getTextures(player.getGameProfile()).skin();
            *///?} else if >=1.21.1 {
            MinecraftProfileTexture skin = player.getServer().getSessionService()
                .getTextures(player.getGameProfile()).skin();
            //?} else {
            /*// 1.20.1 authlib returns a Type->texture Map (no MinecraftProfileTextures record).
            MinecraftProfileTexture skin = player.getServer().getSessionService()
                .getTextures(player.getGameProfile(), false)
                .get(MinecraftProfileTexture.Type.SKIN);*/
            //?}
            if (skin != null) {
                url = skin.getUrl();
                ghost.setSkinSlim("slim".equals(skin.getMetadata("model")));
            }
        } catch (RuntimeException e) {
            // Skin capture must never break snapshot building — fall back to a url-less ref
            // (renders the default skin, exactly as before capture existed).
            LOGGER.warn("[playermob] could not capture skin for reincarnation of {}",
                profileName(player), e);
        }
        ghost.setSkinTextureUrl(
            SourceProfileSkin.encode(player.getUUID(), profileName(player), url));
    }

    /**
     * Copy the gear the player died with onto the mob: worn armor + held weapon +
     * offhand into the matching slots, then the rest of their pack into the mob's
     * backpack until it's full. Food goes in first (so the mob can eat); the rest
     * follows in inventory order — hotbar first, which naturally favours the tools
     * a player keeps to hand over deep-storage clutter. Curse of Vanishing items are
     * left behind: vanilla destroys them on the player's death, so the echo must not
     * carry a copy forward.
     */
    private static void applyGear(PlayerMobEntity ghost, ServerPlayer player) {
        for (EquipmentSlot slot : WORN_SLOTS) {
            ItemStack worn = player.getItemBySlot(slot);
            // A draft in hand rides the shelf (captureDrafts), not the echo's hand — never both.
            if (!worn.isEmpty() && !isShelvedDraft(worn) && !ItemDataCompat.hasVanishingCurse(worn)) {
                ghost.setItemSlot(slot, worn.copy());
            }
        }

        Inventory inv = player.getInventory();
        List<ItemStack> foods = new ArrayList<>();
        List<ItemStack> other = new ArrayList<>();
        //? if >=1.21.11 {
        /*// 26.x made Inventory.items / selected private; the main inventory list is
        // getNonEquipmentItems() and the held slot is getSelectedSlot().
        net.minecraft.core.NonNullList<ItemStack> items = inv.getNonEquipmentItems();
        int selected = inv.getSelectedSlot();
        *///?} else {
        net.minecraft.core.NonNullList<ItemStack> items = inv.items;
        int selected = inv.selected;
        //?}
        for (int i = 0; i < items.size(); i++) {
            if (i == selected) {
                continue; // the held item already went to MAINHAND
            }
            ItemStack stack = items.get(i);
            if (stack.isEmpty() || isShelvedDraft(stack)) {
                continue; // drafts ride the shelf, not the backpack (see captureDrafts)
            }
            if (ItemDataCompat.hasVanishingCurse(stack)) {
                continue; // vanished with the player's death, so the echo never inherits it
            }
            (ItemDataCompat.isFood(stack) ? foods : other).add(stack.copy());
        }

        SimpleContainer backpack = ghost.getInventory();
        fill(backpack, other, fill(backpack, foods, 0));
    }

    /** True when {@code stack} is a draft that {@link #captureDrafts} shelves (config on). */
    private static boolean isShelvedDraft(ItemStack stack) {
        return PlayerMobConfig.echoDraftBooks() && DraftBooks.isDraft(stack);
    }

    /**
     * The unsigned-but-written books the player died holding, as vanilla item-stack NBT for the death
     * log ({@link GlobalLifeStore.DeathRecord#drafts}). Empty when the feature is off. These stay out
     * of the snapshot's gear ({@link #applyGear}) so a draft is never duplicated.
     */
    private static List<CompoundTag> captureDrafts(ServerPlayer player) {
        if (!PlayerMobConfig.echoDraftBooks()) {
            return List.of();
        }
        List<ItemStack> drafts = DraftBooks.collect(player);
        if (drafts.isEmpty()) {
            return List.of();
        }
        return DraftBooks.toCompounds(DraftBooks.save(drafts, player));
    }

    /** Drop {@code stacks} into the backpack from {@code startSlot}; returns the next free slot. */
    private static int fill(SimpleContainer backpack, List<ItemStack> stacks, int startSlot) {
        int slot = startSlot;
        for (ItemStack stack : stacks) {
            if (slot >= backpack.getContainerSize()) {
                break;
            }
            backpack.setItem(slot++, stack);
        }
        return slot;
    }

    // ---- friend capture (loved-one snapshots for friend-echoes) -----------

    /**
     * Snapshot the PlayerMobs that loved {@code player} at death — those within
     * {@link #FRIEND_SCAN_RADIUS} whose feeling is {@link DispositionResolver#FEELING_LOVE} or more —
     * keeping the {@link #FRIEND_SNAPSHOT_CAP} most-loved. Each snapshot is the mob's own
     * {@code addAdditionalSaveData} (skin/identity, gear, traits, feelings), the same form
     * {@link #buildSnapshot} captures, plus a {@code FriendLabel} for its friend-echo's title. Only
     * loaded mobs are visible; a loved one elsewhere on the train simply isn't logged this death.
     */
    private static List<CompoundTag> captureFriendSnapshots(ServerLevel level, ServerPlayer player) {
        List<PlayerMobEntity> lovers = new ArrayList<>();
        List<Float> feelings = new ArrayList<>();
        for (PlayerMobEntity mob : level.getEntitiesOfClass(
                PlayerMobEntity.class, player.getBoundingBox().inflate(FRIEND_SCAN_RADIUS))) {
            float feeling = mob.feelingToward(player);
            if (feeling >= DispositionResolver.FEELING_LOVE) {
                lovers.add(mob);
                feelings.add(feeling);
            }
        }
        if (lovers.isEmpty()) {
            return List.of();
        }
        float[] scores = new float[feelings.size()];
        for (int i = 0; i < scores.length; i++) {
            scores[i] = feelings.get(i);
        }
        List<CompoundTag> out = new ArrayList<>();
        for (int idx : topIndices(scores, FRIEND_SNAPSHOT_CAP)) {
            out.add(snapshotFriend(lovers.get(idx)));
        }
        return out;
    }

    // ---- pet capture (tamed animals replayed beside an echo) --------------

    /**
     * Snapshot the animals {@code player}'s life had tamed — keeping at most {@link #PET_SNAPSHOT_CAP},
     * named pets first, then the living before the dead, then the most recently seen, then nearest.
     *
     * <p>The pool is every pet in the life's {@link PetLedger} — wherever it is now, and whether or not
     * it outlived the player (a pet that died returns too, ranked behind the living) — plus any pet
     * of theirs loaded within {@link #PET_SCAN_RADIUS}, which covers animals tamed before lives kept a
     * ledger. A ledger pet still loaded somewhere is captured fresh; one that isn't returns as it was
     * last seen. A pet given away since is skipped.</p>
     *
     * <p><b>Unnamed mounts are skipped.</b> A horse you rode and never named is transport, not a
     * companion, and bringing every stabled mount back with an echo would crowd the train; naming
     * one is the player saying otherwise, so a named horse returns like any other pet.</p>
     */
    private static List<CompoundTag> capturePetSnapshots(ServerLevel level, ServerPlayer player) {
        UUID owner = player.getUUID();
        Map<UUID, PetLedger.Entry> pool = new LinkedHashMap<>();
        Map<UUID, Double> distanceSqr = new HashMap<>();
        for (PetLedger.Entry remembered : PlayerLifeStore.get(level).pets(owner).entries()) {
            Entity live = findLoaded(level.getServer(), remembered.pet());
            if (live == null) {
                pool.put(remembered.pet(), remembered);
                continue;
            }
            if (!owner.equals(PetSnapshots.ownerUuid(live))) {
                continue; // given away since — no longer this life's
            }
            pool.put(remembered.pet(), PlayerLifeStore.entryOf(live, live.isAlive()));
            if (live.level() == level) {
                distanceSqr.put(remembered.pet(), live.distanceToSqr(player));
            }
        }
        for (Mob mob : level.getEntitiesOfClass(
                Mob.class, player.getBoundingBox().inflate(PET_SCAN_RADIUS))) {
            if (owner.equals(PetSnapshots.ownerUuid(mob)) && !pool.containsKey(mob.getUUID())) {
                pool.put(mob.getUUID(), PlayerLifeStore.entryOf(mob, mob.isAlive()));
                distanceSqr.put(mob.getUUID(), mob.distanceToSqr(player));
            }
        }
        List<PetLedger.Entry> pets = new ArrayList<>();
        for (PetLedger.Entry e : pool.values()) {
            if (returnsWithEcho(e.mount(), e.named())) {
                pets.add(e);
            }
        }
        if (pets.isEmpty()) {
            return List.of();
        }
        int n = pets.size();
        boolean[] named = new boolean[n];
        boolean[] alive = new boolean[n];
        long[] lastSeen = new long[n];
        double[] distance = new double[n];
        for (int i = 0; i < n; i++) {
            PetLedger.Entry e = pets.get(i);
            named[i] = e.named();
            alive[i] = e.alive();
            lastSeen[i] = e.lastSeen();
            distance[i] = distanceSqr.getOrDefault(e.pet(), Double.MAX_VALUE);
        }
        List<CompoundTag> out = new ArrayList<>();
        for (int idx : petOrder(named, alive, lastSeen, distance, PET_SNAPSHOT_CAP)) {
            out.add(pets.get(idx).snapshot().copy());
        }
        LOGGER.info("[playermob] {} remembered {} pet(s) this life; {} will return with an echo",
            profileName(player), n, out.size());
        return out;
    }

    /** The entity with {@code id} loaded in any of the server's levels, or {@code null}. */
    private static Entity findLoaded(MinecraftServer server, UUID id) {
        for (ServerLevel l : server.getAllLevels()) {
            Entity e = l.getEntity(id);
            if (e != null) {
                return e;
            }
        }
        return null;
    }

    /**
     * Whether an animal owned by the dying player is one an echo brings back: everything except an
     * unnamed mount. Pure, so the rule is unit-tested directly.
     */
    static boolean returnsWithEcho(boolean mount, boolean named) {
        return named || !mount;
    }

    /**
     * Indices of the (up to) {@code cap} pets an echo returns with: named ones first — a name is the
     * player saying this one mattered — then the living before the dead, then the most recently
     * seen, then the nearest, ties keeping ascending index order. Pure (no world) so the selection
     * is unit-tested directly, like {@link #topIndices}.
     */
    static int[] petOrder(boolean[] named, boolean[] alive, long[] lastSeen, double[] distanceSqr,
                          int cap) {
        Integer[] order = new Integer[named.length];
        for (int i = 0; i < order.length; i++) {
            order[i] = i;
        }
        Arrays.sort(order, Comparator.comparing((Integer i) -> !named[i])
            .thenComparing(i -> !alive[i])
            .thenComparingLong(i -> -lastSeen[i])
            .thenComparingDouble(i -> distanceSqr[i])); // stable on ties
        int k = Math.min(cap, named.length);
        int[] out = new int[k];
        for (int i = 0; i < k; i++) {
            out[i] = order[i];
        }
        return out;
    }

    /** Serialise one loved-one mob into a friend snapshot: its full state plus its friend-echo label. */
    private static CompoundTag snapshotFriend(PlayerMobEntity mob) {
        CompoundTag tag = mob.captureCustomData();
        // Egg/ItemStack encoding needs an "id"; harmless for the direct create()+readAdditionalSaveData path.
        tag.putString("id", PlayerMobRegistry.PLAYER_MOB_ID.toString());
        tag.putString(GlobalLifeStore.FRIEND_LABEL_KEY, friendLabel(mob));
        return tag;
    }

    /**
     * The name a loved one's friend-echo is titled with. A friend that is itself an echo carries its
     * source player's name in its skin ref — use that, so the result reads "Echo of &lt;player&gt;"
     * rather than "Echo of Echo of …"; otherwise fall back to the mob's display name.
     */
    private static String friendLabel(PlayerMobEntity mob) {
        return SourceProfileSkin.decode(mob.getSkinTextureUrl())
            .map(SourceProfileSkin.Ref::name)
            .filter(name -> !name.isBlank())
            .orElse(mob.getName().getString());
    }

    /**
     * Indices of the (up to) {@code cap} highest values in {@code scores}, highest first; ties keep
     * ascending index order. Pure (no world) so the most-loved selection is unit-tested directly.
     */
    static int[] topIndices(float[] scores, int cap) {
        Integer[] order = new Integer[scores.length];
        for (int i = 0; i < order.length; i++) {
            order[i] = i;
        }
        Arrays.sort(order, (a, b) -> Float.compare(scores[b], scores[a])); // highest first, stable on ties
        int k = Math.min(cap, scores.length);
        int[] out = new int[k];
        for (int i = 0; i < k; i++) {
            out[i] = order[i];
        }
        return out;
    }
}
