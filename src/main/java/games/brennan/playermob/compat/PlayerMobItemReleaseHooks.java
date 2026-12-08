package games.brennan.playermob.compat;

import com.mojang.logging.LogUtils;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

/**
 * Optional-mod integration seam that lets an integrating mod hold back an item a PlayerMob would
 * otherwise let go of: dropped on death, dropped while alive, thrown as a gift, paid to a villager or
 * taken out of the mob's menu. Dungeon Train uses it so a flagged item copied into many echoes can
 * leave an echo only under its own rules.
 *
 * <p>Mirrors {@link PlayerMobPickupHooks}: one gate, installed once at boot by a consuming mod from
 * inside its {@code ModList.isLoaded("playermob")} guard, defaulting to "let everything go". With no
 * consumer installed every check is a no-op {@link Decision#ALLOW}.</p>
 *
 * <p>Called on the server thread (the menu check also runs client-side, where a consumer should
 * answer {@link Decision#ALLOW}). A consumer fault is logged and answered with {@link Decision#ALLOW},
 * so a bug in a consumer can never cost players their ordinary drops; a consumer that must fail
 * closed for some items catches its own faults.</p>
 */
public final class PlayerMobItemReleaseHooks {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** The way an item is about to leave the mob. */
    public enum Exit {
        /** Dropped from the mob's equipment or backpack as it dies. */
        DEATH,
        /** Dropped at the mob's feet while it lives (a swapped-out piece, an overflowing pack). */
        DROP,
        /** Chosen as a gift to throw to someone. */
        GIFT,
        /** Offered to a villager as payment. */
        TRADE,
        /** Taken out of the mob's equipment or backpack menu. */
        MENU
    }

    /** What the mob does with the item. */
    public enum Decision {
        /** Let it go as usual. */
        ALLOW,
        /**
         * Hold on to it. A living mob keeps the item where it is (a gift or trade picks something else,
         * a menu slot refuses the take, a dropped item goes back into the pack). At {@link Exit#DEATH}
         * there is nowhere to keep it, so the item is destroyed with the mob.
         */
        KEEP,
        /**
         * The consumer has taken the stack and now owns it (it may drop it itself later). The mob
         * neither drops nor keeps it. Only meaningful at {@link Exit#DEATH} and {@link Exit#DROP};
         * elsewhere it is treated as {@link #KEEP}.
         */
        HANDED_OFF
    }

    /** Decides whether {@code stack} may leave {@code mob} by {@code exit}. {@code mob} is null for {@link Exit#TRADE}. */
    @FunctionalInterface
    public interface ReleaseGate {
        Decision decide(PlayerMobEntity mob, ItemStack stack, Exit exit);
    }

    private static final ReleaseGate ALLOW_ALL = (mob, stack, exit) -> Decision.ALLOW;

    private static volatile ReleaseGate gate = ALLOW_ALL;

    private PlayerMobItemReleaseHooks() {}

    /** Install the gate. Called once during loader boot by a consuming mod; {@code null} restores the default. */
    public static void install(ReleaseGate newGate) {
        gate = newGate == null ? ALLOW_ALL : newGate;
    }

    /**
     * Ask the installed gate about {@code stack}. Empty or null stacks are always {@link Decision#ALLOW}
     * (nothing to hold back); a consumer fault answers {@link Decision#ALLOW}; a {@code null} answer
     * counts as {@link Decision#ALLOW}.
     */
    public static Decision decide(PlayerMobEntity mob, ItemStack stack, Exit exit) {
        if (stack == null || stack.isEmpty() || exit == null) {
            return Decision.ALLOW;
        }
        try {
            Decision d = gate.decide(mob, stack, exit);
            return d == null ? Decision.ALLOW : d;
        } catch (Throwable t) {
            LOGGER.warn("[playermob] item-release gate threw; letting the item go", t);
            return Decision.ALLOW;
        }
    }

    /** Shorthand: true when {@code stack} may leave {@code mob} by {@code exit}. */
    public static boolean mayLeave(PlayerMobEntity mob, ItemStack stack, Exit exit) {
        return decide(mob, stack, exit) == Decision.ALLOW;
    }
}
