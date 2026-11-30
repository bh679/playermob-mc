package games.brennan.playermob.entity;

/**
 * How a {@link PlayerMobEntity} deals with a Creaking — pure decisions, no world, so they unit-test.
 *
 * <p>Aggression (Fight/Flight) decides first ({@link #stanceFor}): only an {@link Stance#ENGAGE
 * engaging} mob (6–10) takes the Creaking on, as below; the rest get past it on a train instead
 * ({@code CreakingPassGoal}).</p>
 *
 * <p>A Creaking can't be hurt; it dies when its Creaking Heart, hidden among pale oak logs, is broken.
 * How well a mob knows that is its {@link DispositionTraits#reactionSpeed() reaction speed}:</p>
 * <ul>
 *   <li><b>0–3 {@link Tier#FIGHT_OR_FLEE}</b> — no idea: it fights or runs like from any hostile.</li>
 *   <li><b>4–7 {@link Tier#SEARCH_LOGS}</b> — knows the heart is in the wood, not where: it breaks the
 *       pale oak logs it can see, one by one (and the pale oak leaves wrapped round them, when no
 *       wood is in view), and the heart as soon as it sees it. It never digs through other blocks
 *       to get at one. The neutral default 5 lands here.</li>
 *   <li><b>8–10 {@link Tier#GO_FOR_HEART}</b> — knows exactly: heads straight for the heart and mines
 *       through whatever is in the way.</li>
 * </ul>
 */
public final class CreakingHuntPolicy {

    /** Lowest reaction speed that searches the logs. */
    static final int SEARCH_FROM = 4;
    /** Lowest reaction speed that goes straight for the heart. */
    static final int HEART_FROM = 8;

    /** How far (blocks) a Creaking is noticed as one worth hunting the heart of. */
    public static final double ENGAGE_RANGE = 16.0;
    /** How far (blocks) from the mob a mid-tier mob looks for logs to break. */
    public static final int LOG_SEARCH_RADIUS = 10;
    /** Eye-to-block-centre distance (blocks) within which a block can be mined from where it stands. */
    public static final double MINE_REACH = 4.5;
    /** Hard cap on one hunt (45 s); the Creaking has to be noticed afresh after. */
    public static final int MAX_TICKS = 900;

    public enum Tier { FIGHT_OR_FLEE, SEARCH_LOGS, GO_FOR_HEART }

    /** What to do this tick. */
    public enum Action {
        /** The heart is in sight: mine it. */
        MINE_HEART,
        /** Make for the heart, digging through anything in the way (high tier). */
        DIG_TO_HEART,
        /** Mine the nearest pale oak log in sight (or, with none in view, leaves wrapped round one). */
        MINE_LOG,
        /** Nothing to do here: hand back to fight or flight. */
        GIVE_UP
    }

    /** Highest Fight/Flight that avoids a Creaking altogether (hide, slip past, or go over the top). */
    static final int AVOID_UP_TO = 2;
    /** Highest Fight/Flight that just runs past a Creaking into the next carriage. */
    static final int RUN_PAST_UP_TO = 5;
    /** Lowest Building reaction speed that will tower or dig its way over a carriage. */
    static final int OVER_TOP_FROM = 4;
    /** How far (blocks) an avoiding mob wants the Creaking from its line through the room. */
    public static final double CLEARANCE = 3.0;
    /** Farthest a roof is looked for above a mob's head. */
    public static final int ROOF_SCAN = 8;

    /**
     * How a PlayerMob meets a Creaking, by its Fight/Flight (aggression), before reaction speed counts.
     * Only an {@link #ENGAGE engaging} mob gets a {@link Tier}; the others never fight it.
     */
    public enum Stance {
        /** 0–2: hide, slip past when the way is clear, or go over the carriage roof. */
        AVOID,
        /** 3–5: sprint through its room into the next carriage. */
        RUN_PAST,
        /** 6–10: deal with it, as cleverly as reaction speed allows ({@link #tierFor}). */
        ENGAGE
    }

    private CreakingHuntPolicy() {
    }

    public static Stance stanceFor(int fightFlight) {
        int ff = DispositionTraits.clamp(fightFlight);
        if (ff <= AVOID_UP_TO) return Stance.AVOID;
        if (ff <= RUN_PAST_UP_TO) return Stance.RUN_PAST;
        return Stance.ENGAGE;
    }

    /** Whether an avoiding mob is handy enough at building to go over the carriage (Building above 3). */
    public static boolean mayGoOverTop(int buildingReaction) {
        return DispositionTraits.clamp(buildingReaction) >= OVER_TOP_FROM;
    }

    /**
     * Whether the straight run from {@code (fromX, z)} to {@code (toX, z)} stays at least
     * {@link #CLEARANCE} from a Creaking at {@code (cx, cz)} — the way through its room an avoiding mob
     * would take. Horizontal only, block frame.
     */
    public static boolean routeClear(double fromX, double toX, double z, double cx, double cz) {
        double lo = Math.min(fromX, toX);
        double hi = Math.max(fromX, toX);
        double nx = Math.max(lo, Math.min(hi, cx));
        double dx = cx - nx;
        double dz = cz - z;
        return dx * dx + dz * dz >= CLEARANCE * CLEARANCE;
    }

    /**
     * The Y a mob would stand at on the roof above it: scanning up from {@code headY}, the first solid
     * cell is the ceiling; above it, the first cell with solid under it and two clear cells is the roof
     * top. {@code null} when there is no ceiling within {@link #ROOF_SCAN} (already open sky) or no room
     * to stand on top.
     */
    public static Integer roofStandY(int headY, java.util.function.IntPredicate solidAt) {
        int y = headY + 1;
        int limit = headY + ROOF_SCAN;
        while (y <= limit && !solidAt.test(y)) y++;
        if (y > limit) return null;                       // no ceiling overhead
        for (int top = y + 1; top <= limit + 2; top++) {
            if (solidAt.test(top - 1) && !solidAt.test(top) && !solidAt.test(top + 1)) return top;
        }
        return null;
    }

    public static Tier tierFor(int reactionSpeed) {
        int rs = DispositionTraits.clamp(reactionSpeed);
        if (rs >= HEART_FROM) return Tier.GO_FOR_HEART;
        if (rs >= SEARCH_FROM) return Tier.SEARCH_LOGS;
        return Tier.FIGHT_OR_FLEE;
    }

    /**
     * @param heartKnown   the mob knows where the heart is (only ever asked of the high tier)
     * @param heartVisible the heart is in clear sight from the mob's eyes
     * @param logVisible   some pale oak log is in clear sight within {@link #LOG_SEARCH_RADIUS}
     */
    public static Action choose(Tier tier, boolean heartKnown, boolean heartVisible, boolean logVisible) {
        return switch (tier) {
            case FIGHT_OR_FLEE -> Action.GIVE_UP;
            case SEARCH_LOGS -> heartVisible ? Action.MINE_HEART
                : logVisible ? Action.MINE_LOG : Action.GIVE_UP;
            case GO_FOR_HEART -> heartVisible ? Action.MINE_HEART
                : heartKnown ? Action.DIG_TO_HEART
                : logVisible ? Action.MINE_LOG : Action.GIVE_UP;
        };
    }
}
