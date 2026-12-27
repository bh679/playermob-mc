package games.brennan.playermob;

import org.junit.jupiter.api.Test;

import games.brennan.playermob.entity.AutoNameMode;
import games.brennan.playermob.entity.ScavengeMode;

import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pure-logic oracle for {@link PlayerMobConfig#parse} — the defaults / clamp / lenient-parse rules.
 * No filesystem (the read/write-default path is exercised in-game).
 */
class PlayerMobConfigTest {

    private static Properties props(String... kv) {
        Properties p = new Properties();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            p.setProperty(kv[i], kv[i + 1]);
        }
        return p;
    }

    @Test
    void missingKeysUseDefaults() {
        var v = PlayerMobConfig.parse(new Properties());
        assertEquals(PlayerMobConfig.DEFAULT_ECHO_FRIEND_CHANCE, v.echoFriendChance(), 1e-6);
        assertEquals(PlayerMobConfig.DEFAULT_DEBUG_SPAWN_LOG, v.debugSpawnLog());
        assertEquals(PlayerMobConfig.DEFAULT_TRAIN_DIG_THROUGH, v.trainDigThrough());
        assertEquals(PlayerMobConfig.DEFAULT_TRAIN_FOLLOW_LOVED_PLAYER, v.trainFollowLovedPlayer());
        assertEquals(PlayerMobConfig.DEFAULT_ECHO_DRAFT_BOOKS, v.echoDraftBooks());
    }

    @Test
    void echoDraftBooksParses() {
        assertTrue(PlayerMobConfig.parse(props("echoDraftBooks", "true")).echoDraftBooks());
        assertFalse(PlayerMobConfig.parse(props("echoDraftBooks", "false")).echoDraftBooks());
        assertEquals(PlayerMobConfig.DEFAULT_ECHO_DRAFT_BOOKS,
            PlayerMobConfig.parse(props("echoDraftBooks", "maybe")).echoDraftBooks());
    }

    @Test
    void breachSwapCombatParses() {
        assertTrue(PlayerMobConfig.parse(new Properties()).breachSwapCombat(), "on by default");
        assertFalse(PlayerMobConfig.parse(props("breachSwapCombat", "false")).breachSwapCombat());
    }

    @Test
    void scavengeModesDefaultToEnabled() {
        var v = PlayerMobConfig.parse(new Properties());
        assertEquals(ScavengeMode.ENABLED, v.searchContainers());
        assertEquals(ScavengeMode.ENABLED, v.searchArmorStands());
        assertEquals(ScavengeMode.ENABLED, v.collectFloorItems());
    }

    @Test
    void scavengeModesParseIndependently() {
        var v = PlayerMobConfig.parse(props(
            "searchContainers", "onlynaturallyspawning",
            "searchArmorStands", "disabled"));
        assertEquals(ScavengeMode.ONLY_NATURALLY_SPAWNING, v.searchContainers());
        assertEquals(ScavengeMode.DISABLED, v.searchArmorStands());
        assertEquals(ScavengeMode.ENABLED, v.collectFloorItems());
    }

    @Test
    void unparseableScavengeModeFallsBackToDefault() {
        var v = PlayerMobConfig.parse(props("collectFloorItems", "sometimes"));
        assertEquals(PlayerMobConfig.DEFAULT_COLLECT_FLOOR_ITEMS, v.collectFloorItems());
    }

    @Test
    void trainDigThroughParsedAndDefaultsOn() {
        assertTrue(PlayerMobConfig.DEFAULT_TRAIN_DIG_THROUGH, "ships on by default");
        assertFalse(PlayerMobConfig.parse(props("trainDigThrough", "false")).trainDigThrough());
        assertTrue(PlayerMobConfig.parse(props("trainDigThrough", "true")).trainDigThrough());
        // Unrecognised value → default (true), like the other boolean key.
        assertTrue(PlayerMobConfig.parse(props("trainDigThrough", "maybe")).trainDigThrough());
    }

    @Test
    void trainFollowLovedPlayerParsedAndDefaultsOn() {
        assertTrue(PlayerMobConfig.DEFAULT_TRAIN_FOLLOW_LOVED_PLAYER, "ships on by default");
        assertFalse(PlayerMobConfig.parse(props("trainFollowLovedPlayer", "false")).trainFollowLovedPlayer());
        assertTrue(PlayerMobConfig.parse(props("trainFollowLovedPlayer", "true")).trainFollowLovedPlayer());
        // Unrecognised value → default (true), like the other boolean key.
        assertTrue(PlayerMobConfig.parse(props("trainFollowLovedPlayer", "maybe")).trainFollowLovedPlayer());
    }

    @Test
    void autoNameModeDefaultsOffAndParses() {
        assertEquals(AutoNameMode.OFF, PlayerMobConfig.DEFAULT_AUTO_NAME_MODE);
        assertEquals(AutoNameMode.OFF, PlayerMobConfig.parse(new Properties()).autoNameMode(), "missing key → off");
        assertEquals(AutoNameMode.NATURAL, PlayerMobConfig.parse(props("autoNameMode", "natural")).autoNameMode());
        assertEquals(AutoNameMode.EGG, PlayerMobConfig.parse(props("autoNameMode", "EGG")).autoNameMode());
        assertEquals(AutoNameMode.ALL, PlayerMobConfig.parse(props("autoNameMode", "all")).autoNameMode());
        // Unrecognised value → default (off).
        assertEquals(AutoNameMode.OFF, PlayerMobConfig.parse(props("autoNameMode", "sometimes")).autoNameMode());
    }

    @Test
    void autoNameModeHonoursLegacyBooleanKey() {
        // A v0.65.0 config with the old boolean key and no autoNameMode maps true → NATURAL, false → OFF.
        assertEquals(AutoNameMode.NATURAL,
            PlayerMobConfig.parse(props("autoNameNaturalSpawns", "true")).autoNameMode());
        assertEquals(AutoNameMode.OFF,
            PlayerMobConfig.parse(props("autoNameNaturalSpawns", "false")).autoNameMode());
        // The explicit new key always wins over the legacy one.
        assertEquals(AutoNameMode.ALL,
            PlayerMobConfig.parse(props("autoNameMode", "all", "autoNameNaturalSpawns", "true")).autoNameMode());
    }

    @Test
    void skinSourcesDefaultOnAndParse() {
        var def = PlayerMobConfig.parse(new Properties());
        assertTrue(def.skinSourceBundled(), "bundled source ships on");
        assertTrue(def.skinSourceOnline(), "online source ships on");
        assertTrue(def.skinSourceLocal(), "local source ships on");
        assertTrue(PlayerMobConfig.DEFAULT_SKIN_SOURCE_BUNDLED);
        assertTrue(PlayerMobConfig.DEFAULT_SKIN_SOURCE_ONLINE);
        assertTrue(PlayerMobConfig.DEFAULT_SKIN_SOURCE_LOCAL);
        var v = PlayerMobConfig.parse(props(
            "skinSourceBundled", "false", "skinSourceOnline", "true", "skinSourceLocal", "nonsense"));
        assertFalse(v.skinSourceBundled());
        assertTrue(v.skinSourceOnline());
        assertTrue(v.skinSourceLocal(), "unrecognised value falls back to default (true)");
    }

    @Test
    void goldenAppleCombatDefaultsOnAndParses() {
        assertTrue(PlayerMobConfig.parse(new Properties()).goldenAppleCombat());
        assertFalse(PlayerMobConfig.parse(props("goldenAppleCombat", "false")).goldenAppleCombat());
    }

    @Test
    void potionCombatDefaultsOnAndParses() {
        assertTrue(PlayerMobConfig.parse(new Properties()).potionCombat());
        assertFalse(PlayerMobConfig.parse(props("potionCombat", "false")).potionCombat());
    }

    @Test
    void validValuesParsed() {
        var v = PlayerMobConfig.parse(props("echoFriendChance", "0.4", "debugSpawnLog", "true"));
        assertEquals(0.4F, v.echoFriendChance(), 1e-6);
        assertTrue(v.debugSpawnLog());
    }

    @Test
    void chanceClampedToUnitRange() {
        assertEquals(1.0F, PlayerMobConfig.parse(props("echoFriendChance", "5")).echoFriendChance(), 1e-6);
        assertEquals(0.0F, PlayerMobConfig.parse(props("echoFriendChance", "-2")).echoFriendChance(), 1e-6);
    }

    @Test
    void invalidValuesFallBackToDefaults() {
        var v = PlayerMobConfig.parse(props("echoFriendChance", "abc", "debugSpawnLog", "yes"));
        assertEquals(PlayerMobConfig.DEFAULT_ECHO_FRIEND_CHANCE, v.echoFriendChance(), 1e-6);
        assertFalse(v.debugSpawnLog()); // "yes" is neither true nor false -> default (false)
    }

    @Test
    void naturalSpawnDefaultsOff() {
        var v = PlayerMobConfig.parse(new Properties());
        assertFalse(v.naturalSpawnEnabled(), "natural spawning ships off");
        assertFalse(PlayerMobConfig.DEFAULT_NATURAL_SPAWN_ENABLED);
        assertTrue(v.naturalSpawnScales().isEmpty(), "no per-mob overrides parsed from an empty file");
    }

    @Test
    void groupDefaultsAppliedByResolveScale() {
        Map<String, Float> none = Map.of();
        assertEquals(0.0F, PlayerMobConfig.resolveScale(true, none, "minecraft:zombie"), 1e-6);   // hostile
        assertEquals(0.05F, PlayerMobConfig.resolveScale(true, none, "minecraft:blaze"), 1e-6);   // nether
        assertEquals(0.15F, PlayerMobConfig.resolveScale(true, none, "minecraft:cow"), 1e-6);     // animals
        assertEquals(0.15F, PlayerMobConfig.resolveScale(true, none, "minecraft:wolf"), 1e-6);    // friendly
        assertEquals(0.0F, PlayerMobConfig.resolveScale(true, none, "minecraft:cod"), 1e-6);      // water
        assertEquals(0.25F, PlayerMobConfig.resolveScale(true, none, "minecraft:villager"), 1e-6); // villager
        assertEquals(0.25F, PlayerMobConfig.resolveScale(true, none, "minecraft:iron_golem"), 1e-6);
        assertEquals(0.0F, PlayerMobConfig.resolveScale(true, none, "minecraft:warden"), 1e-6);   // ungrouped
    }

    @Test
    void resolveScaleHonoursMasterAndOverride() {
        Map<String, Float> overrides = Map.of("minecraft:zombie", 0.5F);
        // master off -> always 0, even for an explicit override
        assertEquals(0.0F, PlayerMobConfig.resolveScale(false, overrides, "minecraft:zombie"), 1e-6);
        // explicit override wins over the group default
        assertEquals(0.5F, PlayerMobConfig.resolveScale(true, overrides, "minecraft:zombie"), 1e-6);
        // grouped mob without override falls back to its group default (animals 0.15)
        assertEquals(0.15F, PlayerMobConfig.resolveScale(true, overrides, "minecraft:cow"), 1e-6);
    }

    @Test
    void naturalSpawnScaleOverridesParsedAndClamped() {
        var v = PlayerMobConfig.parse(props(
            "naturalSpawnEnabled", "true",
            "naturalSpawnScale.minecraft:zombie", "0.5",
            "naturalSpawnScale.minecraft:creeper", "5",      // clamps to 1.0
            "naturalSpawnScale.minecraft:cow", "-1",         // clamps to 0.0
            "naturalSpawnScale.minecraft:pig", "abc",        // unparseable -> dropped
            "naturalSpawnScale.", "0.9"));                   // blank id -> dropped
        assertTrue(v.naturalSpawnEnabled());
        Map<String, Float> scales = v.naturalSpawnScales();
        assertEquals(0.5F, scales.get("minecraft:zombie"), 1e-6);
        assertEquals(1.0F, scales.get("minecraft:creeper"), 1e-6);
        assertEquals(0.0F, scales.get("minecraft:cow"), 1e-6);
        assertFalse(scales.containsKey("minecraft:pig"), "unparseable value is dropped");
        assertEquals(3, scales.size(), "only zombie, creeper, cow survive (pig + blank-id dropped)");
    }

    // --- file-text parsing (parseProperties) — the path the props() helper above bypasses ---

    @Test
    void parsePropertiesRoundTripsColonKeys_regressionForDroppedOverrides() {
        // Regression for the reported bug: java.util.Properties.load() treats ':' as a separator,
        // so it mis-parsed every "naturalSpawnScale.minecraft:<mob>=x" line into the junk key
        // "naturalSpawnScale.minecraft" and silently dropped the override (always "0 per-mob override(s)").
        Properties props = PlayerMobConfig.parseProperties(List.of(
            "naturalSpawnEnabled=true",
            "naturalSpawnScale.minecraft:zombie=1.0",
            "naturalSpawnScale.minecraft:cow=0.15"));
        assertEquals("1.0", props.getProperty("naturalSpawnScale.minecraft:zombie"), "colon key survives intact");
        assertEquals("true", props.getProperty("naturalSpawnEnabled"));
        assertNull(props.getProperty("naturalSpawnScale.minecraft"), "must NOT collapse to a junk key");
        // and the override actually reaches the parsed config (end-to-end of the load() path)
        var v = PlayerMobConfig.parse(props);
        assertEquals(1.0F, v.naturalSpawnScales().get("minecraft:zombie"), 1e-6);
        assertEquals(0.15F, v.naturalSpawnScales().get("minecraft:cow"), 1e-6);
        assertEquals(2, v.naturalSpawnScales().size());
    }

    @Test
    void parsePropertiesSkipsCommentsBlanksAndKeylessLines() {
        Properties props = PlayerMobConfig.parseProperties(List.of(
            "# a comment",
            "! also a comment",
            "",
            "   ",
            "noEqualsHere",
            "naturalSpawnEnabled=true"));
        assertEquals(1, props.stringPropertyNames().size(), "only the real entry is kept");
        assertEquals("true", props.getProperty("naturalSpawnEnabled"));
    }

    @Test
    void parsePropertiesTrimsAndSplitsOnFirstEquals() {
        Properties props = PlayerMobConfig.parseProperties(List.of(
            "  naturalSpawnScale.minecraft:zombie  =  0.5  ", // surrounding + inner whitespace trimmed
            "k=a=b"));                                         // split on the FIRST '=' only
        assertEquals("0.5", props.getProperty("naturalSpawnScale.minecraft:zombie"));
        assertEquals("a=b", props.getProperty("k"));
    }

    @Test
    void spawnGroupByNameIsCaseInsensitive() {
        assertEquals(PlayerMobConfig.SpawnGroup.HOSTILE, PlayerMobConfig.SpawnGroup.byName("hostile"));
        assertEquals(PlayerMobConfig.SpawnGroup.VILLAGER, PlayerMobConfig.SpawnGroup.byName("Villager"));
        assertEquals(PlayerMobConfig.SpawnGroup.WATER, PlayerMobConfig.SpawnGroup.byName("WATER"));
        assertEquals(null, PlayerMobConfig.SpawnGroup.byName("nope"));
    }

    @Test
    void everyMobMapsToExactlyOneGroupAndIsNamespaced() {
        assertFalse(PlayerMobConfig.NATURAL_SPAWN_MOBS.isEmpty());
        for (String id : PlayerMobConfig.NATURAL_SPAWN_MOBS) {
            assertTrue(id.contains(":"), id + " is fully namespaced");
            assertTrue(PlayerMobConfig.groupOf(id) != null, id + " belongs to a group");
        }
        // villager group carries villager + iron golem
        assertEquals(PlayerMobConfig.SpawnGroup.VILLAGER, PlayerMobConfig.groupOf("minecraft:villager"));
        assertEquals(PlayerMobConfig.SpawnGroup.VILLAGER, PlayerMobConfig.groupOf("minecraft:iron_golem"));
    }

    @Test
    void setGroupScaleSetsEveryMember() {
        try {
            PlayerMobConfig.setNaturalSpawnEnabled(true);
            PlayerMobConfig.setGroupScale(PlayerMobConfig.SpawnGroup.HOSTILE, 1.0F);
            assertEquals(1.0F, PlayerMobConfig.naturalSpawnScale("minecraft:zombie"), 1e-6);
            assertEquals(1.0F, PlayerMobConfig.naturalSpawnScale("minecraft:creeper"), 1e-6);
            // a different group is untouched (still its default)
            assertEquals(0.15F, PlayerMobConfig.naturalSpawnScale("minecraft:cow"), 1e-6);
        } finally {
            PlayerMobConfig.setGroupScale(PlayerMobConfig.SpawnGroup.HOSTILE,
                PlayerMobConfig.SpawnGroup.HOSTILE.defaultScale);
            PlayerMobConfig.setNaturalSpawnEnabled(PlayerMobConfig.DEFAULT_NATURAL_SPAWN_ENABLED);
        }
    }

    @Test
    void setNaturalSpawnEnabledTogglesAtRuntime() {
        try {
            PlayerMobConfig.setNaturalSpawnEnabled(true);
            assertTrue(PlayerMobConfig.naturalSpawnEnabled());
            PlayerMobConfig.setNaturalSpawnEnabled(false);
            assertFalse(PlayerMobConfig.naturalSpawnEnabled());
        } finally {
            PlayerMobConfig.setNaturalSpawnEnabled(PlayerMobConfig.DEFAULT_NATURAL_SPAWN_ENABLED);
        }
    }

    @Test
    void setNaturalSpawnScaleOverridesLookupAndClamps() {
        try {
            PlayerMobConfig.setNaturalSpawnEnabled(true);
            PlayerMobConfig.setNaturalSpawnScale("minecraft:zombie", 0.5F);
            assertEquals(0.5F, PlayerMobConfig.naturalSpawnScale("minecraft:zombie"), 1e-6);
            // a command can enable a mob not in the default list — the explicit override wins
            PlayerMobConfig.setNaturalSpawnScale("minecraft:warden", 1.0F);
            assertEquals(1.0F, PlayerMobConfig.naturalSpawnScale("minecraft:warden"), 1e-6);
            // off -> 0, and out-of-range clamps
            PlayerMobConfig.setNaturalSpawnScale("minecraft:zombie", 0.0F);
            assertEquals(0.0F, PlayerMobConfig.naturalSpawnScale("minecraft:zombie"), 1e-6);
            PlayerMobConfig.setNaturalSpawnScale("minecraft:zombie", 9.0F);
            assertEquals(1.0F, PlayerMobConfig.naturalSpawnScale("minecraft:zombie"), 1e-6);
        } finally {
            // reset session state so it can't leak into other tests
            PlayerMobConfig.setNaturalSpawnScale("minecraft:zombie",
                PlayerMobConfig.SpawnGroup.HOSTILE.defaultScale);
            PlayerMobConfig.setNaturalSpawnScale("minecraft:warden", 0.0F);
            PlayerMobConfig.setNaturalSpawnEnabled(PlayerMobConfig.DEFAULT_NATURAL_SPAWN_ENABLED);
        }
    }

    @Test
    void setDebugSpawnLogTogglesAtRuntime() {
        try {
            PlayerMobConfig.setDebugSpawnLog(true);
            assertTrue(PlayerMobConfig.debugSpawnLog());
            PlayerMobConfig.setDebugSpawnLog(false);
            assertFalse(PlayerMobConfig.debugSpawnLog());
        } finally {
            PlayerMobConfig.setDebugSpawnLog(PlayerMobConfig.DEFAULT_DEBUG_SPAWN_LOG); // don't leak into other tests
        }
    }

    @Test
    void extraPickupItemsDefaultsEmptyAndParses() {
        assertEquals("", PlayerMobConfig.DEFAULT_EXTRA_PICKUP_ITEMS);
        assertTrue(PlayerMobConfig.parse(new Properties()).extraPickups().isEmpty(),
            "missing key → empty list");
        assertTrue(PlayerMobConfig.parse(props("extraPickupItems", "   ")).extraPickups().isEmpty(),
            "blank value → empty list");
        // A real id + a tag → a non-empty list (membership detail is covered in WantedItemListTest).
        assertFalse(PlayerMobConfig.parse(props("extraPickupItems", "minecraft:diamond, #minecraft:logs"))
            .extraPickups().isEmpty());
    }

    @Test
    void requireArrowsDefaultsOnAndTogglesAtRuntime() {
        assertTrue(PlayerMobConfig.DEFAULT_REQUIRE_ARROWS, "inventory ammo is the default");
        assertTrue(PlayerMobConfig.parse(new Properties()).requireArrows(), "missing key → default true");
        assertFalse(PlayerMobConfig.parse(props("requireArrows", "false")).requireArrows());
        try {
            // /playermob unlimitedammo on → setRequireArrows(false); off → setRequireArrows(true)
            PlayerMobConfig.setRequireArrows(false);
            assertFalse(PlayerMobConfig.requireArrows(), "unlimited ammo on");
            PlayerMobConfig.setRequireArrows(true);
            assertTrue(PlayerMobConfig.requireArrows(), "back to inventory ammo");
        } finally {
            PlayerMobConfig.setRequireArrows(PlayerMobConfig.DEFAULT_REQUIRE_ARROWS); // don't leak into other tests
        }
    }

    @Test
    void extinguishWithBucketDefaultsOnAndTogglesAtRuntime() {
        assertTrue(PlayerMobConfig.DEFAULT_EXTINGUISH_WITH_BUCKET, "bucket self-extinguish is on by default");
        assertTrue(PlayerMobConfig.parse(new Properties()).extinguishWithBucket(), "missing key → default true");
        assertFalse(PlayerMobConfig.parse(props("extinguishWithBucket", "false")).extinguishWithBucket());
        try {
            PlayerMobConfig.setExtinguishWithBucket(false);
            assertFalse(PlayerMobConfig.extinguishWithBucket());
            PlayerMobConfig.setExtinguishWithBucket(true);
            assertTrue(PlayerMobConfig.extinguishWithBucket());
        } finally {
            PlayerMobConfig.setExtinguishWithBucket(PlayerMobConfig.DEFAULT_EXTINGUISH_WITH_BUCKET); // don't leak
        }
    }

    @Test
    void naturalSpawnGearDefaultsOnAndTogglesAtRuntime() {
        assertTrue(PlayerMobConfig.DEFAULT_NATURAL_SPAWN_GEAR, "wild-spawn items are on by default");
        assertTrue(PlayerMobConfig.parse(new Properties()).naturalSpawnGear(), "missing key → default true");
        assertFalse(PlayerMobConfig.parse(props("naturalSpawnGear", "false")).naturalSpawnGear());
        try {
            PlayerMobConfig.setNaturalSpawnGear(false);
            assertFalse(PlayerMobConfig.naturalSpawnGear());
            PlayerMobConfig.setNaturalSpawnGear(true);
            assertTrue(PlayerMobConfig.naturalSpawnGear());
        } finally {
            PlayerMobConfig.setNaturalSpawnGear(PlayerMobConfig.DEFAULT_NATURAL_SPAWN_GEAR);
        }
    }

    @Test
    void huntForFoodDefaultsOnAndTogglesAtRuntime() {
        assertTrue(PlayerMobConfig.DEFAULT_HUNT_FOR_FOOD, "animal-hunting is on by default");
        assertTrue(PlayerMobConfig.parse(new Properties()).huntForFood(), "missing key → default true");
        assertFalse(PlayerMobConfig.parse(props("huntForFood", "false")).huntForFood());
        try {
            PlayerMobConfig.setHuntForFood(false);
            assertFalse(PlayerMobConfig.huntForFood());
            PlayerMobConfig.setHuntForFood(true);
            assertTrue(PlayerMobConfig.huntForFood());
        } finally {
            PlayerMobConfig.setHuntForFood(PlayerMobConfig.DEFAULT_HUNT_FOR_FOOD); // don't leak into other tests
        }
    }

    @Test
    void activityAnimationsDefaultOnAndToggleAtRuntime() {
        assertTrue(PlayerMobConfig.DEFAULT_ACTIVITY_ANIMATIONS, "activity visuals are on by default");
        assertTrue(PlayerMobConfig.parse(new Properties()).activityAnimations(), "missing key → default true");
        assertFalse(PlayerMobConfig.parse(props("activityAnimations", "false")).activityAnimations());
        try {
            PlayerMobConfig.setActivityAnimations(false);
            assertFalse(PlayerMobConfig.activityAnimations());
            PlayerMobConfig.setActivityAnimations(true);
            assertTrue(PlayerMobConfig.activityAnimations());
        } finally {
            PlayerMobConfig.setActivityAnimations(PlayerMobConfig.DEFAULT_ACTIVITY_ANIMATIONS); // don't leak
        }
    }

    @Test
    void objectiveLabelsDefaultOnAndToggleAtRuntime() {
        assertTrue(PlayerMobConfig.DEFAULT_OBJECTIVE_LABELS, "Creative objective labels are on by default");
        assertTrue(PlayerMobConfig.parse(new Properties()).objectiveLabels(), "missing key → default true");
        assertFalse(PlayerMobConfig.parse(props("objectiveLabels", "false")).objectiveLabels());
        try {
            PlayerMobConfig.setObjectiveLabels(false);
            assertFalse(PlayerMobConfig.objectiveLabels());
            PlayerMobConfig.setObjectiveLabels(true);
            assertTrue(PlayerMobConfig.objectiveLabels());
        } finally {
            PlayerMobConfig.setObjectiveLabels(PlayerMobConfig.DEFAULT_OBJECTIVE_LABELS); // don't leak
        }
    }

    @Test
    void carriedGearDefaultOnAndToggleAtRuntime() {
        assertTrue(PlayerMobConfig.DEFAULT_CARRIED_GEAR, "carried gear shows by default");
        assertTrue(PlayerMobConfig.parse(new Properties()).carriedGear(), "missing key → default true");
        assertFalse(PlayerMobConfig.parse(props("carriedGear", "false")).carriedGear());
        try {
            PlayerMobConfig.setCarriedGear(false);
            assertFalse(PlayerMobConfig.carriedGear());
            PlayerMobConfig.setCarriedGear(true);
            assertTrue(PlayerMobConfig.carriedGear());
        } finally {
            PlayerMobConfig.setCarriedGear(PlayerMobConfig.DEFAULT_CARRIED_GEAR); // don't leak
        }
    }

    @Test
    void idleInventorySecondsDefaultsParsesAndClamps() {
        assertEquals(45, PlayerMobConfig.DEFAULT_IDLE_INVENTORY_SECONDS);
        assertEquals(45, PlayerMobConfig.parse(new Properties()).idleInventorySeconds(), "missing key → default");
        assertEquals(10, PlayerMobConfig.parse(props("idleInventorySeconds", "10")).idleInventorySeconds());
        assertEquals(0, PlayerMobConfig.parse(props("idleInventorySeconds", "0")).idleInventorySeconds(), "0 = never");
        assertEquals(0, PlayerMobConfig.parse(props("idleInventorySeconds", "-5")).idleInventorySeconds());
        assertEquals(PlayerMobConfig.MAX_IDLE_INVENTORY_SECONDS,
            PlayerMobConfig.parse(props("idleInventorySeconds", "999999")).idleInventorySeconds());
        assertEquals(45, PlayerMobConfig.parse(props("idleInventorySeconds", "soon")).idleInventorySeconds(),
            "garbage → default");
        try {
            PlayerMobConfig.setIdleInventorySeconds(5);
            assertEquals(5, PlayerMobConfig.idleInventorySeconds());
            PlayerMobConfig.setIdleInventorySeconds(-1);
            assertEquals(0, PlayerMobConfig.idleInventorySeconds());
        } finally {
            PlayerMobConfig.setIdleInventorySeconds(PlayerMobConfig.DEFAULT_IDLE_INVENTORY_SECONDS); // don't leak
        }
    }

    @Test
    void exactNamesDefaultsOffAndTogglesAtRuntime() {
        assertFalse(PlayerMobConfig.DEFAULT_EXACT_NAMES, "exact names is off by default");
        assertFalse(PlayerMobConfig.parse(new Properties()).exactNames(), "missing key → default false");
        assertTrue(PlayerMobConfig.parse(props("exactNames", "true")).exactNames());
        assertFalse(PlayerMobConfig.parse(props("exactNames", "false")).exactNames());
        assertFalse(PlayerMobConfig.parse(props("exactNames", "yes please")).exactNames(),
            "unparseable value → default false");
        try {
            PlayerMobConfig.setExactNames(true);
            assertTrue(PlayerMobConfig.exactNames());
            PlayerMobConfig.setExactNames(false);
            assertFalse(PlayerMobConfig.exactNames());
        } finally {
            PlayerMobConfig.setExactNames(PlayerMobConfig.DEFAULT_EXACT_NAMES); // don't leak into other tests
        }
    }

    @Test
    void orderFailureMessagesDefaultOnAndToggleAtRuntime() {
        assertTrue(PlayerMobConfig.DEFAULT_ORDER_FAILURE_MESSAGES, "order failure messages are on by default");
        assertTrue(PlayerMobConfig.parse(new Properties()).orderFailureMessages(), "missing key → default true");
        assertFalse(PlayerMobConfig.parse(props("orderFailureMessages", "false")).orderFailureMessages());
        assertTrue(PlayerMobConfig.parse(props("orderFailureMessages", "true")).orderFailureMessages());
        assertTrue(PlayerMobConfig.parse(props("orderFailureMessages", "quiet")).orderFailureMessages(),
            "unparseable value → default true");
        try {
            PlayerMobConfig.setOrderFailureMessages(false);
            assertFalse(PlayerMobConfig.orderFailureMessages());
            PlayerMobConfig.setOrderFailureMessages(true);
            assertTrue(PlayerMobConfig.orderFailureMessages());
        } finally {
            // don't leak into other tests
            PlayerMobConfig.setOrderFailureMessages(PlayerMobConfig.DEFAULT_ORDER_FAILURE_MESSAGES);
        }
    }

    @Test
    void customSkinChanceDefaultsAndParsesAndClamps() {
        assertEquals(0.40F, PlayerMobConfig.DEFAULT_CUSTOM_SKIN_CHANCE, 1e-6);
        assertEquals(0.40F, PlayerMobConfig.parse(new Properties()).customSkinChance(), 1e-6,
            "missing key → default 0.40");
        assertEquals(0.7F, PlayerMobConfig.parse(props("customSkinChance", "0.7")).customSkinChance(), 1e-6);
        // out-of-range clamps to the unit interval
        assertEquals(1.0F, PlayerMobConfig.parse(props("customSkinChance", "5")).customSkinChance(), 1e-6);
        assertEquals(0.0F, PlayerMobConfig.parse(props("customSkinChance", "-1")).customSkinChance(), 1e-6);
        // unparseable → default
        assertEquals(0.40F, PlayerMobConfig.parse(props("customSkinChance", "abc")).customSkinChance(), 1e-6);
    }

    @Test
    void setCustomSkinChanceUpdatesAndClampsAtRuntime() {
        try {
            PlayerMobConfig.setCustomSkinChance(0.25F);
            assertEquals(0.25F, PlayerMobConfig.customSkinChance(), 1e-6);
            PlayerMobConfig.setCustomSkinChance(9.0F);
            assertEquals(1.0F, PlayerMobConfig.customSkinChance(), 1e-6, "clamps above 1");
            PlayerMobConfig.setCustomSkinChance(-3.0F);
            assertEquals(0.0F, PlayerMobConfig.customSkinChance(), 1e-6, "clamps below 0");
        } finally {
            PlayerMobConfig.setCustomSkinChance(PlayerMobConfig.DEFAULT_CUSTOM_SKIN_CHANCE); // don't leak
        }
    }
}
