package games.brennan.playermob.entity.goal;

import games.brennan.playermob.compat.DeckHole;

/**
 * A mob's errand to find blocks for a hole it is too short of blocks to bridge. {@link DeckHoleCrossing}
 * starts it and {@link GatherBridgeBlocksGoal} runs it. While it lasts it also decides which way the mob
 * travels along the train. Not saved: after a reload the mob simply meets the hole again.
 */
public final class BridgeErrand {

    /** Longest a mob looks for blocks before it goes back to what it was doing. */
    static final int LONGEST_TICKS = 2400;
    /** After an errand that found too little, leave it this long before trying again. */
    static final int RETRY_TICKS = 1200;
    /** Two holes with their edges this near each other, in blocks, are one hole being filled. */
    private static final int SAME_HOLE = 8;

    private DeckHole hole;
    private int endsAt;
    private int retryAt = Integer.MIN_VALUE;
    private boolean turnedBack;

    boolean mayStart(int now) {
        return hole == null && now >= retryAt;
    }

    void start(DeckHole forHole, int now) {
        hole = forHole;
        endsAt = now + LONGEST_TICKS;
        turnedBack = false;
    }

    public boolean isActive() {
        return hole != null;
    }

    DeckHole hole() {
        return hole;
    }

    boolean isFor(DeckHole other) {
        return hole != null && hole.dir() == other.dir() && hole.first().distManhattan(other.first()) <= SAME_HOLE;
    }

    boolean isOutOfTime(int now) {
        return now >= endsAt;
    }

    /** Nothing useful on this side of the hole within reach: go back through the train. */
    void turnBack() {
        turnedBack = true;
    }

    boolean hasTurnedBack() {
        return turnedBack;
    }

    void finish() {
        hole = null;
        turnedBack = false;
    }

    void giveUp(int now) {
        finish();
        retryAt = now + RETRY_TICKS;
    }

    /** Which way to travel along the train: back, or nowhere while looking here. {@code usual} without an errand. */
    public int marchDir(int usual) {
        return hole == null ? usual : turnedBack ? -hole.dir() : 0;
    }

    /** Which way the mob faces the train: only turned round once it goes back. */
    public int facingDir(int usual) {
        return turnedBack ? -hole.dir() : usual;
    }
}
