package games.brennan.playermob.player;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * One player's live, tick-timed reflex bookkeeping — the part of the reaction-speed signal that
 * needs a clock and so can't live in the saved {@link ReflexTally}. Each finished sample is handed
 * to {@code sink} as a tally update; nothing here is persisted (a restart loses at most the open
 * windows of the last {@value #FLUSH_TICKS} ticks).
 *
 * <p>Pure: every input is a primitive or a UUID and the game tick is passed in, so the timing
 * rules unit-test without a world — see {@code ReflexTrackerTest}. {@link ReflexHooks} feeds it
 * from the game.</p>
 *
 * <p>Block placements are judged only by the placed blocks' positions and timing, never by the
 * player's position or speed: on a moving Sable carriage blocks land in the carriage's own
 * coordinates while the player is in world space, so only block-to-block geometry is reliable.</p>
 */
public final class ReflexTracker {

    /** A hit not answered within this many ticks yields no strike-back sample (that was flight). */
    static final int STRIKE_WINDOW_TICKS = 100;
    /** A mob that hurt the player this recently can't be "first hit" — the player isn't first. */
    static final int FIRST_HIT_QUIET_TICKS = 200;
    /** An open first hit unresolved after this long settles as a plain (not clean) first hit. */
    static final int FIRST_HIT_EXPIRE_TICKS = 600;

    /** Max ticks between two blocks of a speed-bridge run, and the run length that counts. */
    static final int BRIDGE_GAP_TICKS = 8;
    static final int BRIDGE_MIN_RUN = 4;
    /** Max ticks between two jump-placed blocks, and the pillar height that counts. */
    static final int JUMP_GAP_TICKS = 12;
    static final int JUMP_MIN_RUN = 3;

    /** A gap between actions longer than this many seconds is idle, not active time. */
    static final int ACTIVE_GAP_SECONDS = 3;
    /**
     * A swing this soon after the last is a held button, not a press: the client swings every
     * tick while mining. A deliberate click can't come one tick apart.
     */
    static final int SWING_REPEAT_TICKS = 1;
    /** Likewise for use: a held right-click re-sends its use every 4 ticks. */
    static final int USE_REPEAT_TICKS = 4;

    /** The kind of input, for filtering a held button's auto-repeat out of the count. */
    public enum ActionKind { SWING, USE, OTHER }

    /** Consecutive off-train pace samples after which re-boarding doesn't count as progress. */
    static final int OFF_TRAIN_ABSORB_SAMPLES = 5;
    /** Pace sentinel for "not on a train" (matches {@code TrainEnvironment.NO_CARRIAGE}). */
    public static final int NO_CARRIAGE = Integer.MIN_VALUE;

    /** How often {@link ReflexHooks} flushes the action and pace windows. */
    public static final int FLUSH_TICKS = 400;

    /**
     * A swap whose item isn't used within this many ticks was put away for later, not swapped to
     * use: no Quickswap sample, so readying a sword ahead of a fight costs nothing.
     */
    static final int SWAP_WINDOW_TICKS = 40;
    /** A container left this long before the first click was being read, not handled: no sample. */
    static final int CONTAINER_OPEN_WINDOW_TICKS = 100;
    /** A pause between two container clicks longer than this is deciding, not handling: no gap. */
    static final int CONTAINER_GAP_WINDOW_TICKS = 40;

    /** Closest pass, in blocks, at which a mob projectile that missed counts as dodged. */
    static final double DODGE_RADIUS = 1.5;

    private final Consumer<UnaryOperator<ReflexTally>> sink;

    // Strike back / first hit.
    private final Map<UUID, Integer> struckAt = new HashMap<>();
    private final Map<UUID, Integer> lastHurtByAt = new HashMap<>();
    /** Open first hits: when each was landed and whether by the player's own blow (melee). */
    private final Map<UUID, Opener> openFirstHits = new HashMap<>();

    private record Opener(int tick, boolean melee) {}

    // Block placement.
    private boolean hasLastBlock;
    private long lastX, lastY, lastZ;
    private int lastBlockTick;
    private int bridgeRun;
    private int jumpRun;
    /** Ticks summed over the gaps inside the current run (one fewer gap than blocks). */
    private int bridgeRunGapTicks;
    private int jumpRunGapTicks;

    // Actions.
    private int windowActions;
    private int windowActiveSeconds;
    private int lastActionSecond = Integer.MIN_VALUE;
    private int lastSwingTick = Integer.MIN_VALUE;
    private int lastUseTick = Integer.MIN_VALUE;

    // Quickswap: the open swap (first slot change of a burst) and the open container.
    private static final int NONE = Integer.MIN_VALUE;
    private int lastSlot = NONE;
    private int swapAt = NONE;
    private int containerOpenAt = NONE;
    private int lastContainerClickAt = NONE;

    // Pace.
    private boolean paceAnchored;
    private int paceMin, paceMax;
    private int offTrainSamples;
    private int windowCarriages;
    private int windowPaceSeconds;

    public ReflexTracker(Consumer<UnaryOperator<ReflexTally>> sink) {
        this.sink = sink;
    }

    // ---- Combat -----------------------------------------------------------

    /** A hostile mob {@code attacker} just damaged the player. */
    public void onStruckBy(UUID attacker, int tick) {
        struckAt.putIfAbsent(attacker, tick);   // latency runs from the first unanswered hit
        lastHurtByAt.put(attacker, tick);
        // It hit back before the player finished it: the first hit was not clean.
        Opener opener = openFirstHits.remove(attacker);
        if (opener != null) {
            sink.accept(t -> t.withFirstHit(false, opener.melee()));
        }
    }

    /** As {@link #onHitMob(UUID, boolean, boolean, int)} for a melee blow. */
    public void onHitMob(UUID mob, boolean mobTargetsPlayer, int tick) {
        onHitMob(mob, mobTargetsPlayer, true, tick);
    }

    /**
     * The player just landed a hit on hostile mob {@code mob}. {@code mobTargetsPlayer} says the
     * mob was already coming for them — hitting an idle mob first is not a reflex. {@code melee}
     * says it was the player's own blow rather than a projectile; only melee feeds the echo's
     * melee reaction speed (ranged is scored from the player's own arrows instead).
     */
    public void onHitMob(UUID mob, boolean mobTargetsPlayer, boolean melee, int tick) {
        Integer struck = struckAt.remove(mob);
        if (struck != null) {
            int latency = tick - struck;
            if (latency >= 0 && latency <= STRIKE_WINDOW_TICKS) {
                sink.accept(t -> t.withStrikeBack(latency, melee));
            }
            return;
        }
        if (!mobTargetsPlayer || openFirstHits.containsKey(mob)) {
            return;
        }
        Integer hurtBy = lastHurtByAt.get(mob);
        if (hurtBy == null || tick - hurtBy > FIRST_HIT_QUIET_TICKS) {
            openFirstHits.put(mob, new Opener(tick, melee));
        }
    }

    /** {@code mob} died; {@code killedByPlayer} when this tracker's player got the kill. */
    public void onMobDied(UUID mob, boolean killedByPlayer) {
        struckAt.remove(mob);
        lastHurtByAt.remove(mob);
        Opener opener = openFirstHits.remove(mob);
        if (opener != null) {
            sink.accept(t -> t.withFirstHit(killedByPlayer, opener.melee()));
        }
    }

    /**
     * One of the player's own arrows landed: {@code hit} if it struck a living target other than
     * them. {@code crit} is whether it left a bow fully drawn, {@code null} when that can't be told
     * (crossbow bolts are always critical, tridents never).
     */
    public void onOwnArrow(boolean hit, Boolean crit) {
        sink.accept(t -> t.withArrow(hit, crit));
    }

    /** One mob projectile aimed at the player has resolved. */
    public void onProjectile(boolean dodged) {
        sink.accept(t -> t.withProjectile(dodged));
    }

    /**
     * Whether a resolved mob projectile counts as dodged: it never hit its target and passed
     * within {@link #DODGE_RADIUS} of them. A wild miss is no dodge — there was nothing to avoid.
     */
    public static boolean isDodge(double closestPass, boolean hitTarget) {
        return !hitTarget && closestPass <= DODGE_RADIUS;
    }

    /** True when the projectile came close enough to be judged at all (hit or dodge). */
    public static boolean isThreat(double closestPass, boolean hitTarget) {
        return hitTarget || closestPass <= DODGE_RADIUS;
    }

    // ---- Block placement --------------------------------------------------

    /**
     * The player placed a block at {@code (x, y, z)} (in whatever space the block lives in).
     * Crouching is not checked: shift-tapping at the edge is how most players speed-bridge, and
     * the {@value #BRIDGE_GAP_TICKS}-tick gap already rules out a slow, held-shift bridge.
     */
    public void onBlockPlaced(long x, long y, long z, boolean airborne, int tick) {
        if (hasLastBlock) {
            int gap = tick - lastBlockTick;
            long dx = x - lastX, dy = y - lastY, dz = z - lastZ;
            boolean beside = dy == 0 && Math.abs(dx) + Math.abs(dz) == 1;
            boolean above = dx == 0 && dz == 0 && dy == 1;

            if (beside && gap >= 0 && gap <= BRIDGE_GAP_TICKS) {
                bridgeRun++;
                bridgeRunGapTicks += gap;
            } else {
                bridgeRun = 1;
                bridgeRunGapTicks = 0;
            }
            if (above && airborne && gap >= 0 && gap <= JUMP_GAP_TICKS) {
                jumpRun++;
                jumpRunGapTicks += gap;
            } else {
                jumpRun = 1;
                jumpRunGapTicks = 0;
            }
            creditRun(bridgeRun, BRIDGE_MIN_RUN, true, gap);
            creditRun(jumpRun, JUMP_MIN_RUN, false, gap);
        } else {
            bridgeRun = 1;
            jumpRun = 1;
            bridgeRunGapTicks = 0;
            jumpRunGapTicks = 0;
        }
        hasLastBlock = true;
        lastX = x;
        lastY = y;
        lastZ = z;
        lastBlockTick = tick;
    }

    /**
     * At the threshold credit the whole run so far (its blocks and the gaps between them); past it,
     * one block and the gap that led to it. The gaps are how the echo's building speed is scored.
     */
    private void creditRun(int run, int minRun, boolean bridge, int lastGap) {
        int count;
        int gaps;
        int gapTicks;
        if (run == minRun) {
            count = minRun;
            gaps = minRun - 1;
            gapTicks = bridge ? bridgeRunGapTicks : jumpRunGapTicks;
        } else if (run > minRun) {
            count = 1;
            gaps = 1;
            gapTicks = lastGap;
        } else {
            return;
        }
        sink.accept(bridge ? t -> t.withBridgeBlocks(count, gaps, gapTicks)
                           : t -> t.withJumpBlocks(count, gaps, gapTicks));
    }

    // ---- Actions ----------------------------------------------------------

    /**
     * One input (swing, hotbar swap, sneak/sprint toggle, jump, use, break). A swing or use that
     * repeats as fast as a held button auto-repeats is dropped, so holding a button down reads as
     * one press, not twenty a second.
     */
    public void onAction(ActionKind kind, int tick) {
        if (kind == ActionKind.SWING) {
            boolean repeat = isRepeat(lastSwingTick, tick, SWING_REPEAT_TICKS);
            lastSwingTick = tick;
            if (repeat) return;
        } else if (kind == ActionKind.USE) {
            boolean repeat = isRepeat(lastUseTick, tick, USE_REPEAT_TICKS);
            lastUseTick = tick;
            if (repeat) return;
        }
        int second = Math.floorDiv(tick, 20);
        windowActions++;
        if (lastActionSecond == Integer.MIN_VALUE) {
            windowActiveSeconds += 1;
        } else if (second > lastActionSecond) {
            int gap = second - lastActionSecond;
            // A short pause between inputs is still active play; a long one is idle time.
            windowActiveSeconds += gap <= ACTIVE_GAP_SECONDS ? gap : 1;
        }
        lastActionSecond = Math.max(lastActionSecond, second);
    }

    private static boolean isRepeat(int last, int tick, int within) {
        return last != Integer.MIN_VALUE && tick >= last && tick - last <= within;
    }

    // ---- Quickswap (items) ------------------------------------------------

    /**
     * The player selected hotbar {@code slot}. A real change opens a swap that the next use of the
     * new item resolves; scrolling through several slots keeps the swap open from its FIRST step,
     * so a slow scroll scores slower than a number key. The very first slot seen only sets the
     * baseline (the slot the player joined holding).
     */
    public void onSlotSelected(int slot, int tick) {
        boolean changed = lastSlot != NONE && slot != lastSlot;
        lastSlot = slot;
        if (changed) {
            openSwap(tick);
        }
    }

    /** The player swapped main hand and offhand (the F key): a swap like a hotbar change. */
    public void onOffhandSwap(int tick) {
        openSwap(tick);
    }

    private void openSwap(int tick) {
        if (swapAt == NONE || tick < swapAt || tick - swapAt > SWAP_WINDOW_TICKS) {
            swapAt = tick;
        }
    }

    /**
     * The player used what is in hand — a swing, a use in the air or on a block. Resolves an open
     * swap into one Quickswap sample when it came within {@value #SWAP_WINDOW_TICKS} ticks.
     */
    public void onItemUse(int tick) {
        if (swapAt == NONE) {
            return;
        }
        int latency = tick - swapAt;
        swapAt = NONE;
        if (latency >= 0 && latency <= SWAP_WINDOW_TICKS) {
            sink.accept(t -> t.withSwapToUse(latency));
        }
    }

    /** A container screen opened (a chest, barrel, furnace, a trader — anything but the inventory). */
    public void onContainerOpen(int tick) {
        containerOpenAt = tick;
        lastContainerClickAt = NONE;
    }

    /**
     * One click in an open container screen. The first click is timed from the opening; each later
     * one from the click before. Clicks in the same tick (a double-click collect, a drag) are one
     * gesture, and a pause past the window is the player deciding, so neither is a sample.
     */
    public void onContainerClick(int tick) {
        if (containerOpenAt == NONE) {
            return;
        }
        if (lastContainerClickAt == NONE) {
            int latency = tick - containerOpenAt;
            if (latency >= 0 && latency <= CONTAINER_OPEN_WINDOW_TICKS) {
                sink.accept(t -> t.withContainerOpen(latency));
            }
        } else {
            int gap = tick - lastContainerClickAt;
            if (gap <= 0) {
                return;   // same gesture: keep timing from the gesture's first packet
            }
            if (gap <= CONTAINER_GAP_WINDOW_TICKS) {
                sink.accept(t -> t.withContainerGap(gap));
            }
        }
        lastContainerClickAt = tick;
    }

    /** The container screen closed. */
    public void onContainerClose() {
        containerOpenAt = NONE;
        lastContainerClickAt = NONE;
    }

    // ---- Pace -------------------------------------------------------------

    /**
     * One-second pace sample. {@code carriage} is the carriage index the player stands in, or
     * {@link #NO_CARRIAGE} off the train; {@code excluded} is elytra, creative flight or riding —
     * any progress then is absorbed without credit.
     */
    public void onPaceSample(int carriage, boolean excluded) {
        if (carriage == NO_CARRIAGE) {
            offTrainSamples++;
            return;
        }
        boolean absorb = excluded || !paceAnchored || offTrainSamples > OFF_TRAIN_ABSORB_SAMPLES;
        offTrainSamples = 0;
        if (!paceAnchored) {
            paceMin = carriage;
            paceMax = carriage;
            paceAnchored = true;
        }
        int gained = 0;
        if (carriage > paceMax) {
            gained += carriage - paceMax;
            paceMax = carriage;
        }
        if (carriage < paceMin) {
            gained += paceMin - carriage;
            paceMin = carriage;
        }
        if (!absorb) {
            windowCarriages += gained;
            windowPaceSeconds++;
        }
    }

    // ---- Housekeeping -----------------------------------------------------

    /** Drop stale strike/hurt timers and settle first hits that never resolved. */
    public void expire(int tick) {
        struckAt.values().removeIf(t -> tick - t > STRIKE_WINDOW_TICKS || tick < t);
        lastHurtByAt.values().removeIf(t -> tick - t > FIRST_HIT_QUIET_TICKS || tick < t);
        if (swapAt != NONE && (tick - swapAt > SWAP_WINDOW_TICKS || tick < swapAt)) {
            swapAt = NONE;
        }
        Iterator<Opener> open = openFirstHits.values().iterator();
        while (open.hasNext()) {
            Opener opener = open.next();
            if (tick - opener.tick() > FIRST_HIT_EXPIRE_TICKS || tick < opener.tick()) {
                open.remove();
                sink.accept(t -> t.withFirstHit(false, opener.melee()));
            }
        }
    }

    /** Hand the open action and pace windows to the sink and start fresh ones. */
    public void flush() {
        if (windowActions > 0 || windowActiveSeconds > 0) {
            int actions = windowActions;
            int seconds = windowActiveSeconds;
            sink.accept(t -> t.withActions(actions, seconds));
        }
        if (windowPaceSeconds > 0) {
            int carriages = windowCarriages;
            int seconds = windowPaceSeconds;
            sink.accept(t -> t.withPace(carriages, seconds));
        }
        windowActions = 0;
        windowActiveSeconds = 0;
        windowCarriages = 0;
        windowPaceSeconds = 0;
    }

    /** True if this player still has a combat engagement open with {@code mob}. */
    public boolean tracks(UUID mob) {
        return struckAt.containsKey(mob) || openFirstHits.containsKey(mob)
            || lastHurtByAt.containsKey(mob);
    }
}
