package games.brennan.playermob.entity;

/**
 * Which golden apple a {@link PlayerMobEntity} eats in a fight. When it eats one at all is
 * {@link CombatConsumablePolicy}. Pure, so it unit-tests.
 */
public final class GoldenApplePolicy {

    public enum Apple { NONE, PLAIN, ENCHANTED }

    private GoldenApplePolicy() {
    }

    /**
     * A plain apple first; the enchanted one is kept for a stronger foe, or for when there is no plain
     * one left. An apple whose effects are still on the mob would be wasted, so it is never picked.
     *
     * @param foeStrength     the foe's strength against the mob's ({@link DispositionResolver#foeStrength})
     * @param plainActive     some effect a plain apple gives is still on the mob
     * @param enchantedActive some effect an enchanted apple gives is still on the mob
     */
    public static Apple choose(boolean hasPlain, boolean hasEnchanted, double foeStrength,
                               boolean plainActive, boolean enchantedActive) {
        boolean enchantedUsable = hasEnchanted && !enchantedActive;
        if (enchantedUsable && (!hasPlain || CombatConsumablePolicy.isStronger(foeStrength))) {
            return Apple.ENCHANTED;
        }
        return hasPlain && !plainActive ? Apple.PLAIN : Apple.NONE;
    }
}
