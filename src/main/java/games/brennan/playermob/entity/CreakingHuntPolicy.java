package games.brennan.playermob.entity;

/**
 * How a {@link PlayerMobEntity} deals with a Creaking — pure decisions, no world, so they unit-test.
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

    private CreakingHuntPolicy() {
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
