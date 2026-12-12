package games.brennan.playermob.entity;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.monster.Enemy;
//? if >=1.21.11 {
/*import net.minecraft.world.entity.npc.villager.AbstractVillager;
*///?} else {
import net.minecraft.world.entity.npc.AbstractVillager;
//?}
import net.minecraft.world.entity.player.Player;

import java.util.Set;

/**
 * The groups of entities a {@link PlayerMobEntity} reacts to. The mob's numeric
 * disposition ({@link DispositionResolver}) branches on the category:
 * players/PlayerMobs carry per-individual {@link FeelingLedger} feelings; hostile
 * mobs are driven by the fight/flight trait; animals and villagers are left alone
 * unless the mob is friendly.
 *
 * <p>{@link #classify(LivingEntity)} maps a live entity to its category (or
 * {@code null} when it belongs to none — including creative/spectator players,
 * which every behaviour path then ignores).</p>
 */
public enum TargetCategory {

    /** Human players — and other PlayerMobs, which are player-shaped. */
    PLAYERS,

    /** Vanilla hostile mobs ({@link Enemy} — zombies, skeletons, creepers, …). */
    HOSTILE_MOBS,

    /**
     * Vanilla neutral mobs ({@link NeutralMob} — zombified piglins, endermen,
     * piglins, iron golems, …): harmless until provoked, so never proactively
     * attacked. Retaliation still applies once one actually turns hostile — see
     * {@link DispositionResolver#resolve} and {@code PlayerMobEntity.reactionToward}.
     */
    NEUTRAL_MOBS,

    /**
     * Traders whose class is a hostile mob ({@link #TRADER_MOB_IDS} — Piglin Proliferation's
     * Piglin Traveler): they never attack unless hit, so only the most aggressive mob picks a
     * fight with one and only the most timid watches it warily; the rest treat it like a villager. See
     * {@link DispositionResolver#resolve}.
     */
    TRADER_MOBS,

    /** Passive farm/wild animals ({@link Animal}). */
    ANIMALS,

    /** Villagers + wandering traders ({@link AbstractVillager}). */
    VILLAGERS;

    /**
     * Entity ids of {@link #TRADER_MOBS}. Matched by registry id, so the owning mod is not a
     * dependency — an id that isn't installed simply never matches.
     */
    public static final Set<String> TRADER_MOB_IDS = Set.of("piglinproliferation:piglin_traveler");

    /**
     * Dungeon Totems' Zombified curse, by effect id so that mod is not a dependency. A Zombified
     * player is a zombie to a PlayerMob: a {@link #HOSTILE_MOBS} target it fights or flees, never
     * greets, gifts or befriends.
     */
    public static final String ZOMBIFIED_EFFECT_ID = "dungeontotems:zombified";
    /** That effect's description id, which every supported Minecraft version exposes the same way. */
    private static final String ZOMBIFIED_DESCRIPTION_ID = "effect.dungeontotems.zombified";

    /** Whether {@code player} carries the {@link #ZOMBIFIED_EFFECT_ID} curse. */
    public static boolean isZombified(Player player) {
        return player.getActiveEffects().stream().anyMatch(effect -> ZOMBIFIED_DESCRIPTION_ID.equals(effect.getDescriptionId()));
    }

    /** Whether {@code entity} is one of the {@link #TRADER_MOB_IDS}. */
    public static boolean isTraderMob(LivingEntity entity) {
        return TRADER_MOB_IDS.contains(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString());
    }

    /**
     * Classify a candidate entity into a category, or {@code null} if it belongs
     * to none. Other {@link PlayerMobEntity}s classify as {@link #PLAYERS} —
     * they're player-shaped, so the mob treats its own kind like players (self is
     * excluded by the goal/target scans, not here). Real players in Creative or
     * Spectator mode return {@code null}, so the mob holds no disposition toward
     * them and every path (attack, flee, greet, watch) ignores them — mirroring
     * vanilla's {@code EntitySelector.NO_CREATIVE_OR_SPECTATOR}. Order matters:
     * the PlayerMob check is first (it's also an {@code Enemy}); villagers before
     * animals; the {@link NeutralMob} check sits after animals (so neutral-but-passive
     * mobs like wolves/bees, which are {@code Animal}, stay {@link #ANIMALS}) and
     * before the {@code Enemy} check (so a neutral {@code Enemy} like a zombified
     * piglin classifies as {@link #NEUTRAL_MOBS}, not {@link #HOSTILE_MOBS}); the
     * hostile check last so a future hostile animal still classifies as an animal. Trader mobs
     * are checked ahead of the neutral/hostile checks, since their class is a hostile one. A Zombified
     * player ({@link #isZombified}) classifies as {@link #HOSTILE_MOBS}.
     */
    public static TargetCategory classify(LivingEntity entity) {
        if (entity instanceof PlayerMobEntity) return PLAYERS; // own kind — never creative/spectator
        if (entity instanceof Player player) {
            // Players in Creative or Spectator are treated as not present.
            if (player.isCreative() || player.isSpectator()) return null;
            return isZombified(player) ? HOSTILE_MOBS : PLAYERS;
        }
        if (entity instanceof AbstractVillager) return VILLAGERS;
        if (entity instanceof Animal) return ANIMALS;
        if (isTraderMob(entity)) return TRADER_MOBS;
        if (entity instanceof NeutralMob) return NEUTRAL_MOBS;
        if (entity instanceof Enemy) return HOSTILE_MOBS;
        return null;
    }
}
