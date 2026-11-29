package games.brennan.playermob.entity;

import java.util.List;

/**
 * Which totem a player mob keeps in its offhand, and when. Pure: the entity
 * ({@code PlayerMobEntity#equipBestTotem}) gathers the facts and does the swapping.
 *
 * <p>Only a totem held in a hand saves anyone, so the mob holds its best one: the lowest rank
 * (see {@code PlayerMobTotemHooks#rank}) among those it may hold right now; between equal ranks, the
 * kind it carries most of, so its rarer totems are kept. A shield keeps the offhand while the mob is
 * above half health, as a player keeps blocking until a fight turns; at half or below the totem goes
 * in, and the shield comes back only once healed past three quarters. The gap keeps a totem that
 * lowers max health while held (Heartbreak) from flipping the two every check.</p>
 */
public final class TotemOffhandPolicy {

    /** At or below this share of max health the totem beats the shield. */
    public static final float TOTEM_OVER_SHIELD_AT = 0.5F;
    /** Above this share of max health the shield comes back over a held totem. */
    public static final float SHIELD_BACK_ABOVE = 0.75F;

    /** A totem the mob carries: where it is, its rank, how many of its kind it carries, and whether it may be held now. */
    public record Candidate(int slot, int rank, int carried, boolean allowed) {}

    /** What is in the offhand now. */
    public enum Offhand { EMPTY, SHIELD, TOTEM, OTHER }

    private TotemOffhandPolicy() {}

    /** Whether the health share calls for a totem over a shield. */
    public static boolean lowHealth(float health, float maxHealth) {
        return maxHealth <= 0.0F || health <= maxHealth * TOTEM_OVER_SHIELD_AT;
    }

    /**
     * The best candidate, or null when none may be held: lowest rank, then most carried, then the
     * earliest slot.
     */
    public static Candidate best(List<Candidate> candidates) {
        Candidate best = null;
        for (Candidate c : candidates) {
            if (!c.allowed() || c.rank() <= 0) continue;
            if (best == null || c.rank() < best.rank()
                || (c.rank() == best.rank() && c.carried() > best.carried())) {
                best = c;
            }
        }
        return best;
    }

    /**
     * Whether to put {@code best} into an offhand holding {@code offhand}. {@code held} is the totem in the
     * offhand when it holds one (its rank, count and whether it may still be held), else null.
     */
    public static boolean shouldEquip(Candidate best, Offhand offhand, Candidate held, boolean lowHealth) {
        if (best == null) return false;
        return switch (offhand) {
            case EMPTY -> true;
            case SHIELD -> lowHealth;
            case TOTEM -> held == null || !held.allowed() || best.rank() < held.rank();
            case OTHER -> false; // a cartridge, a torch, a book: not ours to move
        };
    }

    /** Whether a held totem should go back to the backpack: it may no longer be held. */
    public static boolean shouldStow(Candidate held) {
        return held != null && !held.allowed();
    }

    /** Whether health is high enough for the shield to come back over a held totem. */
    public static boolean healed(float health, float maxHealth) {
        return maxHealth > 0.0F && health > maxHealth * SHIELD_BACK_ABOVE;
    }

    /** Whether the shield should come back over a held totem: health is back above three quarters. */
    public static boolean shieldBack(boolean holdingTotem, boolean carriesShield, boolean healed) {
        return holdingTotem && carriesShield && healed;
    }

    /**
     * Which of the carried totems to give away, keeping {@code kept} for the mob: candidates sorted
     * best first (rank, then backpack order), the mob keeps the best {@code kept} units and gives the
     * next one. {@code unitsBestFirst} holds how many of each kind. Returns the index of the kind to give from, or -1 when it keeps them all.
     */
    public static int giftIndex(List<Integer> unitsBestFirst, int kept) {
        int seen = 0;
        for (int i = 0; i < unitsBestFirst.size(); i++) {
            seen += unitsBestFirst.get(i);
            if (seen > kept) return i;
        }
        return -1;
    }
}
