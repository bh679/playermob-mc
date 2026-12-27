package games.brennan.playermob.entity;

import games.brennan.playermob.entity.CombatConsumablePolicy.Tier;

import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Set;

/**
 * What a potion is good for, judged by its effects so that modded and custom potions work too, and how well
 * a {@link PlayerMobEntity} uses it. When it uses one at all is {@link CombatConsumablePolicy}. Pure, so it
 * unit-tests.
 */
public final class PotionPolicy {

    /**
     * One effect of a potion, seen by whoever it is meant for.
     *
     * @param id     the effect's description id
     * @param nature whether the effect is good or bad for a living creature
     * @param lands  whether it would do anything to them: not immune, and not already under it at the same
     *               or a higher level
     */
    public record Effect(String id, Nature nature, boolean lands) {}

    public enum Nature { HELPFUL, HARMFUL, NEUTRAL }

    public enum Kind {
        /** Nothing, mixed, or of no use in a fight: left alone. */
        NONE,
        HEALING,
        BUFF,
        FIRE_RESISTANCE,
        WATER_BREATHING,
        HARMFUL
    }

    private static final String VANILLA = "effect.minecraft.";
    static final String INSTANT_HEALTH = VANILLA + "instant_health";
    static final String INSTANT_DAMAGE = VANILLA + "instant_damage";
    static final String REGENERATION = VANILLA + "regeneration";
    static final String FIRE_RESISTANCE = VANILLA + "fire_resistance";
    static final String WATER_BREATHING = VANILLA + "water_breathing";

    /** Effects that don't help win a fight, or only do something when the victim dies. */
    private static final Set<String> IGNORED = Set.of(
        VANILLA + "night_vision", VANILLA + "invisibility", VANILLA + "luck", VANILLA + "jump_boost",
        VANILLA + "slow_falling", VANILLA + "conduit_power", VANILLA + "dolphins_grace",
        VANILLA + "hero_of_the_village",
        VANILLA + "oozing", VANILLA + "infested", VANILLA + "weaving", VANILLA + "wind_charged");

    /** Share of its full air below which an underwater mob drinks to breathe. */
    private static final double LOW_AIR = 0.5;

    /** Farthest (blocks) a potion is thrown. A witch throws as far. */
    public static final double THROW_RANGE = 10.0;
    /** A splash reaches 4 blocks, and the foe closes in while the arm goes back; nearer than this is too near. */
    static final double SELF_SAFE_DISTANCE = 6.0;
    /** A careful mob never aims at a spot nearer to itself than this. */
    static final double SAFE_LANDING = 4.75;
    /** How fast (blocks a tick) a thrown potion covers the ground; a witch's throw. */
    public static final double THROW_SPEED = 0.75;
    /** A careful mob throws harder, up to a player's full throw or so, to get under a door frame. */
    public static final List<Double> THROW_SPEEDS = List.of(THROW_SPEED, 1.0, 1.3);
    /** How far (blocks) a splash reaches, with a little to spare. */
    private static final double SPLASH_REACH = 4.25;
    /** What a thrown potion falls each tick, and the share of its speed it keeps. */
    static final double POTION_GRAVITY = 0.05;
    static final double POTION_DRAG = 0.99;
    /** Farthest (blocks) ahead of a moving foe a throw is aimed. */
    private static final double MAX_LEAD = 3.0;
    /** Aim error per point of reaction speed short of 10; 8 at reaction 6, as a witch's always is. */
    private static final float AIM_ERROR_PER_POINT = 2.0F;

    private PotionPolicy() {
    }

    public static Kind classify(List<Effect> effects) {
        List<Effect> useful = effects.stream().filter(e -> !IGNORED.contains(e.id())).toList();
        if (useful.isEmpty()) return Kind.NONE;
        if (useful.stream().allMatch(e -> e.nature() == Nature.HARMFUL)) return Kind.HARMFUL;
        if (!useful.stream().allMatch(e -> e.nature() == Nature.HELPFUL)) return Kind.NONE;
        if (has(useful, INSTANT_HEALTH) || has(useful, REGENERATION)) return Kind.HEALING;
        if (useful.stream().anyMatch(e -> !e.id().equals(FIRE_RESISTANCE) && !e.id().equals(WATER_BREATHING))) {
            return Kind.BUFF;
        }
        return has(useful, FIRE_RESISTANCE) ? Kind.FIRE_RESISTANCE : Kind.WATER_BREATHING;
    }

    /** Whether using the potion would do anything new. */
    public static boolean worthUsing(List<Effect> effects) {
        return effects.stream().anyMatch(e -> !IGNORED.contains(e.id()) && e.lands());
    }

    /** Of two healing potions, the one that works at once is better. */
    public static boolean healsAtOnce(List<Effect> effects) {
        return has(effects, INSTANT_HEALTH);
    }

    /**
     * Whether throwing the potion at a foe hurts it. Healing and harming are the other way round for the
     * undead ({@code inverted}).
     *
     * @param effects as they would land on the foe
     */
    public static boolean hurtsFoe(List<Effect> effects, boolean inverted) {
        if (inverted) {
            if (has(effects, INSTANT_DAMAGE)) return false;
            if (classify(effects) == Kind.HEALING && has(effects, INSTANT_HEALTH)) return true;
        }
        return classify(effects) == Kind.HARMFUL && worthUsing(effects);
    }

    /** Whether a mob of this tier throws potions at all. */
    public static boolean throwsPotions(Tier tier) {
        return tier == Tier.STEADY || tier == Tier.TACTICAL;
    }

    /** Whether a mob of this tier minds itself and bystanders, not only those it likes, when it throws. */
    public static boolean throwsWithCare(Tier tier) {
        return tier == Tier.TACTICAL;
    }

    /** Whether a careful mob is too close to its foe to throw something harmful at it. */
    public static boolean wouldCatchSelf(double distanceToFoe) {
        return distanceToFoe < SELF_SAFE_DISTANCE;
    }

    /** Whether a foe this far away, closing in this fast (blocks a tick), would meet the potion near the thrower. */
    public static boolean burstsTooNear(double distance, double closing, double speed) {
        return distance - Math.max(0, closing) * flightTicks(distance, speed) < SPLASH_REACH;
    }

    /**
     * The launch velocity that lands a potion on a foe.
     *
     * @param toFoe    from the thrower's hand to the point to hit
     * @param foeStep  how far the foe moved in the last tick
     * @param selfStep how far the thrower did, standing still on a train for one
     * @param careful  whether to keep the splash off the thrower: never lead a charging foe to its own feet
     * @param speed    blocks a tick over the ground; a harder throw flies flatter
     */
    public static Vec3 throwVelocity(Vec3 toFoe, Vec3 foeStep, Vec3 selfStep, boolean careful, double speed) {
        double flight = flightTicks(toFoe.horizontalDistance(), speed);
        Vec3 lead = level(foeStep.subtract(selfStep)).scale(flight);
        if (lead.length() > MAX_LEAD) lead = lead.normalize().scale(MAX_LEAD);
        Vec3 landing = toFoe.add(lead);
        if (careful && landing.horizontalDistance() < SAFE_LANDING) landing = keptClear(toFoe);
        Vec3 aim = landing.add(level(selfStep).scale(flight));
        double distance = aim.horizontalDistance();
        double ticks = Math.max(1, flightTicks(distance, speed));
        double up = (aim.y + POTION_GRAVITY * ticks * (ticks - 1) / 2) / ticks;
        double level = distance < 1.0E-6 ? 0 : speed / distance;
        return new Vec3(aim.x * level, up, aim.z * level);
    }

    private static Vec3 level(Vec3 v) {
        return new Vec3(v.x, 0, v.z);
    }

    /** The spot toward the foe, pushed out to {@link #SAFE_LANDING} if it is nearer than that. */
    private static Vec3 keptClear(Vec3 toFoe) {
        double distance = toFoe.horizontalDistance();
        if (distance < 1.0E-6) return toFoe;
        double out = SAFE_LANDING / distance;
        return new Vec3(toFoe.x * out, toFoe.y, toFoe.z * out);
    }

    /** How fast a potion flying at {@code velocity} goes the next tick. */
    public static Vec3 slowed(Vec3 velocity) {
        return velocity.scale(POTION_DRAG).subtract(0, POTION_GRAVITY, 0);
    }

    /** Ticks until a potion thrown at something this far (blocks) away has landed. */
    public static int landsWithin(double distance, double speed) {
        return (int) Math.ceil(flightTicks(distance, speed)) + 1;
    }

    /** Ticks a potion takes to cover {@code distance}, slowing down as it goes. */
    private static double flightTicks(double distance, double speed) {
        return Math.log(1 - distance * (1 - POTION_DRAG) / speed) / Math.log(POTION_DRAG);
    }

    /** How far off the throw may go, as {@code Projectile.shoot}'s inaccuracy. */
    public static float aimError(int reactionSpeed) {
        return (DispositionTraits.MAX - DispositionTraits.clamp(reactionSpeed)) * AIM_ERROR_PER_POINT;
    }

    /**
     * Whether a mob already fighting heals. As for any consumable, but an outmatched-only mob also heals, at
     * the same health as a steady one, against a stronger foe.
     */
    public static boolean healsMidFight(Tier tier, float health, float maxHealth, float foeHealth, double foeStrength) {
        if (tier == Tier.OUTMATCHED) {
            return CombatConsumablePolicy.isStronger(foeStrength)
                && health <= maxHealth * CombatConsumablePolicy.STEADY_HEALTH;
        }
        return CombatConsumablePolicy.topsUpMidFight(tier, health, maxHealth, foeHealth);
    }

    /** Whether a mob underwater is running out of air. */
    public static boolean lowOnAir(int air, int maxAir) {
        return air < maxAir * LOW_AIR;
    }

    private static boolean has(List<Effect> effects, String id) {
        return effects.stream().anyMatch(e -> e.id().equals(id));
    }
}
