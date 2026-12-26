package games.brennan.playermob.entity;

/**
 * When a {@link PlayerMobEntity} breach swaps: pure decisions, no world, so they unit-test. The swap
 * itself is {@link BreachSwap}.
 *
 * <p>Breach swapping is a player technique: switch from the sword to a Breach mace in the instant before
 * the hit. The hit keeps the sword's attack damage (attributes only refresh on the next tick) but reads
 * its enchantments, Breach included, from the mace now in hand. So the foe's armour counts for less, and
 * the sword's own enchantments (Sharpness) don't count at all.</p>
 *
 * <p>Only a mob at the very top of both skills does it: {@link ReactionChannel#MELEE} for the fighting
 * and {@link ReactionChannel#ITEMS} for the quick hands.</p>
 */
public final class BreachSwapPolicy {

    /** The reaction speed needed on both channels. */
    static final int REQUIRED_SKILL = DispositionTraits.MAX;
    /** How long (ticks, counting the hit's own) the mace stays in hand: one arm swing, so it can be seen. */
    public static final int HOLD_TICKS = 6;

    // Vanilla CombatRules.getDamageAfterAbsorb.
    private static final float MAX_ARMOR = 20.0F;
    private static final float ARMOR_DIVIDER = 25.0F;
    private static final float BASE_TOUGHNESS = 2.0F;
    private static final float TOUGHNESS_DIVIDER = 4.0F;
    private static final float MIN_ARMOR_RATIO = 0.2F;

    private BreachSwapPolicy() {
    }

    /** Whether a mob with these reaction speeds knows the technique. */
    public static boolean skilled(int meleeReaction, int itemsReaction) {
        return meleeReaction >= REQUIRED_SKILL && itemsReaction >= REQUIRED_SKILL;
    }

    /**
     * Whether the mob has what it takes and the foe is worth it.
     *
     * @param holdsSwordOrAxe the weapon in hand is one it can swap from
     * @param carriesSword    a sword is in hand or in the backpack
     * @param breachLevel     Breach level of the best mace in the backpack, 0 for none
     * @param foeArmor        the foe's armour points
     */
    public static boolean applies(int meleeReaction, int itemsReaction, boolean holdsSwordOrAxe,
                                  boolean carriesSword, int breachLevel, int foeArmor) {
        return skilled(meleeReaction, itemsReaction) && holdsSwordOrAxe && carriesSword
            && breachLevel > 0 && foeArmor > 0;
    }

    /** The share of a hit armour stops before any Breach, as vanilla works it out. */
    public static float armorFraction(float damage, float armor, float toughness) {
        float softening = BASE_TOUGHNESS + toughness / TOUGHNESS_DIVIDER;
        float effective = Math.min(MAX_ARMOR, Math.max(armor * MIN_ARMOR_RATIO, armor - damage / softening));
        return effective / ARMOR_DIVIDER;
    }

    /** What is left of {@code damage} once armour stops {@code fraction} of it (clamped to 0 to 1). */
    public static float afterArmor(float damage, float fraction) {
        return damage * (1.0F - Math.max(0.0F, Math.min(1.0F, fraction)));
    }

    /** Whether the swapped hit beats the plain one (a Sharpness sword can win against light armour). */
    public static boolean hitsHarder(float swapped, float plain) {
        return swapped > plain;
    }
}
