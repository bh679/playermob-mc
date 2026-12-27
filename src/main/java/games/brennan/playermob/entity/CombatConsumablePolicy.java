package games.brennan.playermob.entity;

/**
 * When a {@link PlayerMobEntity} uses something from its backpack (a golden apple, a potion) in or
 * just before a fight, and how well it goes about it. Pure decisions on primitives, no world, so they
 * unit-test. What is particular to one kind of item lives with that item ({@link GoldenApplePolicy},
 * {@link PotionPolicy}).
 *
 * <p>As with a Creaking ({@link CreakingHuntPolicy}), {@link DispositionTraits#reactionSpeed() reaction
 * speed} stands for how quick-witted the mob is:</p>
 * <ul>
 *   <li><b>0–3 {@link Tier#NEVER}</b>: doesn't think of it.</li>
 *   <li><b>4–5 {@link Tier#OUTMATCHED}</b>: only as the fight opens, and only against a stronger foe.</li>
 *   <li><b>6–7 {@link Tier#STEADY}</b>: as the fight opens against a near equal or stronger foe, and again
 *       when it is losing. Stands its ground to do it.</li>
 *   <li><b>8–10 {@link Tier#TACTICAL}</b>: the same, but the moment it sees the foe, a little earlier when
 *       losing, and it backs off to make space first.</li>
 * </ul>
 */
public final class CombatConsumablePolicy {

    /** Lowest reaction speed that prepares for a foe stronger than itself. */
    static final int OUTMATCHED_FROM = 4;
    /** Lowest reaction speed that prepares for a near equal and tops up mid-fight. */
    static final int STEADY_FROM = 6;
    /** Lowest reaction speed that prepares on sight and makes space first. */
    static final int TACTICAL_FROM = 8;

    /** Foe-to-mob strength above which the foe is the stronger one. */
    public static final double STRONGER_RATIO = 1.0;
    /** Foe-to-mob strength from which the foe counts as near equal. */
    public static final double NEAR_EQUAL_RATIO = 0.9;

    /**
     * How far (blocks) outside its own reach a foe already counts as in melee range, so the mob sizes it
     * up before landing a first blow that would make an even match look like a weak one.
     */
    static final double MELEE_MARGIN = 1.0;

    /** Share of full health at or below which a steady mob tops up mid-fight. */
    static final float STEADY_HEALTH = 0.5F;
    /** Share of full health at or below which a tactical mob tops up mid-fight. */
    static final float TACTICAL_HEALTH = 0.6F;

    /**
     * The pause before use at reaction 5, in ticks. Fed to {@link ReactionSpeed#reflexWindowTicks}, which
     * runs down to nothing at 10: 30 ticks at 4, 20 at 6, 10 at 8, 0 at 10.
     */
    static final int PAUSE_AT_NEUTRAL_TICKS = 25;

    /** How far (blocks) from the foe a mob making space wants to be before it uses the item. */
    public static final double SPACE_WANTED = 8.0;
    /** Longest a mob backs off before it settles for where it stands (5 s). */
    static final int SPACE_MAX_TICKS = 100;
    /** Longest it backs off without getting any further from the foe (2 s). */
    static final int SPACE_NO_GAIN_TICKS = 40;
    /** Longest it looks for a way out without finding one (half a second). */
    static final int SPACE_NO_PATH_TICKS = 10;

    /** With no target seen for this long (10 s) the fight is over, and the same foe is sized up afresh. */
    static final int FIGHT_OVER_TICKS = 200;
    /** After using something, a losing mob fights on for this long (5 s) before it uses more. */
    static final int USE_GAP_TICKS = 100;
    /** A foe this many hits from dead is finished off; stopping to use something takes about as long. */
    static final int FINISHING_HITS = 3;

    /** What the item is wanted for. */
    public enum Moment {
        /** The fight with this foe is opening. */
        OPENING,
        /** The mob is losing. */
        LOSING,
        /** Something else is wrong (on fire, drowning), foe or not. */
        SITUATION
    }

    public enum Tier { NEVER, OUTMATCHED, STEADY, TACTICAL }

    /** What a mob that is backing off does this tick. */
    public enum Space {
        /** Still too close, and still getting away. */
        KEEP_GOING,
        /** Far enough: use the item. */
        CLEAR,
        /** Cornered or run down: use the item here. */
        CORNERED
    }

    private CombatConsumablePolicy() {
    }

    public static Tier tierFor(int reactionSpeed) {
        int rs = DispositionTraits.clamp(reactionSpeed);
        if (rs >= TACTICAL_FROM) return Tier.TACTICAL;
        if (rs >= STEADY_FROM) return Tier.STEADY;
        if (rs >= OUTMATCHED_FROM) return Tier.OUTMATCHED;
        return Tier.NEVER;
    }

    /** Whether a foe of {@code foeStrength} (see {@link DispositionResolver#foeStrength}) beats the mob. */
    public static boolean isStronger(double foeStrength) {
        return foeStrength > STRONGER_RATIO;
    }

    /** Whether a foe at this reach ({@link MeleeSpacing#reach}) has closed to melee range. */
    public static boolean inMeleeRange(double reach) {
        return reach <= MeleeSpacing.PLAYER_REACH + MELEE_MARGIN;
    }

    /**
     * Whether now is the moment the mob sizes up a new foe: on sight for a tactical mob, once the foe is
     * in melee range for the others. It does so once per foe, whatever it then decides.
     */
    public static boolean sizesUpNow(Tier tier, boolean foeInMeleeRange) {
        return switch (tier) {
            case NEVER -> false;
            case OUTMATCHED, STEADY -> foeInMeleeRange;
            case TACTICAL -> true;
        };
    }

    /** Whether a foe of this strength is worth preparing for as the fight opens. */
    public static boolean preparesFor(Tier tier, double foeStrength) {
        return switch (tier) {
            case NEVER -> false;
            case OUTMATCHED -> isStronger(foeStrength);
            case STEADY, TACTICAL -> foeStrength >= NEAR_EQUAL_RATIO;
        };
    }

    /** Whether a mob already fighting is losing badly enough to stop and use something. */
    public static boolean topsUpMidFight(Tier tier, float health, float maxHealth, float foeHealth) {
        if (foeHealth <= health) return false;
        return switch (tier) {
            case NEVER, OUTMATCHED -> false;
            case STEADY -> health <= maxHealth * STEADY_HEALTH;
            case TACTICAL -> health <= maxHealth * TACTICAL_HEALTH;
        };
    }

    /** Whether the foe is so nearly dead that a mob of this tier fights on, however hurt it is itself. */
    public static boolean finishesOff(Tier tier, float foeHealth, double attackDamage) {
        return (tier == Tier.STEADY || tier == Tier.TACTICAL) && foeHealth <= attackDamage * FINISHING_HITS;
    }

    /** Whether the last use, {@code ticksSince} ago, is too recent for another. */
    public static boolean tooSoon(int ticksSince) {
        return ticksSince < USE_GAP_TICKS;
    }

    /** How long the mob hesitates before it starts. */
    public static int pauseTicks(int reactionSpeed) {
        return ReactionSpeed.reflexWindowTicks(reactionSpeed, PAUSE_AT_NEUTRAL_TICKS);
    }

    /** Whether the mob backs off from its foe first. */
    public static boolean makesSpace(Tier tier) {
        return tier == Tier.TACTICAL;
    }

    /**
     * @param distance    blocks to the foe
     * @param ticks       how long it has been backing off
     * @param noGainTicks how long since it last got further from the foe
     * @param noPathTicks how long it has had no way to go
     */
    public static Space space(double distance, int ticks, int noGainTicks, int noPathTicks) {
        if (distance >= SPACE_WANTED) return Space.CLEAR;
        if (ticks >= SPACE_MAX_TICKS || noGainTicks >= SPACE_NO_GAIN_TICKS || noPathTicks >= SPACE_NO_PATH_TICKS) {
            return Space.CORNERED;
        }
        return Space.KEEP_GOING;
    }
}
