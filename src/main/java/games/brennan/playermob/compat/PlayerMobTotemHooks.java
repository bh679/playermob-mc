package games.brennan.playermob.compat;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.slf4j.Logger;

import java.util.function.ToIntFunction;

/**
 * Optional-mod integration seam for totems. PlayerMob knows only the Totem of Undying; an integrating
 * mod (Dungeon Train, for Dungeon Totems) can rank other items as totems, say when one may be held,
 * and hear what a mob does that a totem's rule cares about.
 *
 * <ul>
 *   <li><b>{@link #rank}</b>: 0 for "not a totem", otherwise lower is better. The mob keeps its
 *       best-ranked totem in the offhand (see {@code PlayerMobEntity#equipBestTotem}), hoards totems,
 *       never sells them and gifts the best-ranked spare. Default: the Totem of Undying is 1.</li>
 *   <li><b>{@link #mayHold}</b>: whether the mob may hold this totem right now, told whether it already
 *       holds it (so a consumer can make the mob let go at one point and take it back at another).
 *       Default: always.</li>
 *   <li><b>{@link TotemObserver}</b>: the mob gave a gift, opened a container, or finished eating
 *       (PlayerMob eats without {@code startUsingItem}, so the vanilla use-item events never fire).</li>
 *   <li><b>{@link RuleKeeper}</b>: a rule the mob is under (from a totem it holds, say) that it keeps:
 *       food it won't eat, chests it won't open, a vow not to hurt anything. Default: no rules.</li>
 * </ul>
 *
 * <p>Same shape as {@link PlayerMobPickupHooks}: replaced once at boot from inside the consumer's
 * {@code ModList.isLoaded("playermob")} guard, null resets to the default, and every dispatcher
 * swallows consumer faults so a bad hook never breaks the mob's tick.</p>
 */
public final class PlayerMobTotemHooks {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** The Totem of Undying's rank under the default ranking (the best). */
    public static final int UNDYING_RANK = 1;

    private static final ToIntFunction<ItemStack> DEFAULT_RANK =
        stack -> stack.is(Items.TOTEM_OF_UNDYING) ? UNDYING_RANK : 0;

    /** Whether {@code mob} may hold {@code totem} now; {@code held} says it already does. */
    @FunctionalInterface
    public interface HoldRule {
        boolean mayHold(LivingEntity mob, ItemStack totem, boolean held);
    }

    /** What a mob does that a totem's rule may care about. Every method defaults to doing nothing. */
    public interface TotemObserver {
        default void onGave(LivingEntity mob, LivingEntity recipient) {}

        default void onOpenedContainer(LivingEntity mob, BlockPos pos) {}

        default void onAte(LivingEntity mob, ItemStack food) {}
    }

    /** Rules the mob keeps. Each answers whether it may; every method defaults to yes. */
    public interface RuleKeeper {
        default boolean mayEat(LivingEntity mob, ItemStack food) { return true; }

        default boolean mayOpenContainers(LivingEntity mob) { return true; }

        default boolean mayHurt(LivingEntity mob) { return true; }
    }

    private static final RuleKeeper NO_RULES = new RuleKeeper() {};
    private static volatile RuleKeeper ruleKeeper = NO_RULES;

    /** Install the rule keeper. Called once during loader boot by a consuming mod. */
    public static void installRuleKeeper(RuleKeeper newKeeper) {
        ruleKeeper = newKeeper == null ? NO_RULES : newKeeper;
    }

    public static boolean mayEat(LivingEntity mob, ItemStack food) {
        try {
            return ruleKeeper.mayEat(mob, food);
        } catch (Throwable t) {
            LOGGER.warn("[playermob] rule keeper threw on eating; allowing", t);
            return true;
        }
    }

    public static boolean mayOpenContainers(LivingEntity mob) {
        try {
            return ruleKeeper.mayOpenContainers(mob);
        } catch (Throwable t) {
            LOGGER.warn("[playermob] rule keeper threw on containers; allowing", t);
            return true;
        }
    }

    public static boolean mayHurt(LivingEntity mob) {
        try {
            return ruleKeeper.mayHurt(mob);
        } catch (Throwable t) {
            LOGGER.warn("[playermob] rule keeper threw on hurting; allowing", t);
            return true;
        }
    }

    private static final HoldRule ALWAYS = (mob, totem, held) -> true;
    private static final TotemObserver NONE = new TotemObserver() {};

    private static volatile ToIntFunction<ItemStack> rank = DEFAULT_RANK;
    private static volatile HoldRule holdRule = ALWAYS;
    private static volatile TotemObserver observer = NONE;

    private PlayerMobTotemHooks() {}

    /** Install the totem ranking. Called once during loader boot by a consuming mod. */
    public static void installRank(ToIntFunction<ItemStack> newRank) {
        rank = newRank == null ? DEFAULT_RANK : newRank;
    }

    /** Install the hold rule. Called once during loader boot by a consuming mod. */
    public static void installHoldRule(HoldRule newRule) {
        holdRule = newRule == null ? ALWAYS : newRule;
    }

    /** Install the observer. Called once during loader boot by a consuming mod. */
    public static void installObserver(TotemObserver newObserver) {
        observer = newObserver == null ? NONE : newObserver;
    }

    /** {@code stack}'s totem rank: 0 when it is not a totem (or empty), else lower is better. */
    public static int rank(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return 0;
        try {
            return Math.max(0, rank.applyAsInt(stack));
        } catch (Throwable t) {
            LOGGER.warn("[playermob] totem rank threw; treating as not a totem", t);
            return stack.is(Items.TOTEM_OF_UNDYING) ? UNDYING_RANK : 0;
        }
    }

    /** Whether {@code stack} is a totem. */
    public static boolean isTotem(ItemStack stack) {
        return rank(stack) > 0;
    }

    /** Whether {@code mob} may hold {@code totem} now. */
    public static boolean mayHold(LivingEntity mob, ItemStack totem, boolean held) {
        try {
            return holdRule.mayHold(mob, totem, held);
        } catch (Throwable t) {
            LOGGER.warn("[playermob] totem hold rule threw; allowing", t);
            return true;
        }
    }

    public static void onGave(LivingEntity mob, LivingEntity recipient) {
        try {
            observer.onGave(mob, recipient);
        } catch (Throwable t) {
            LOGGER.warn("[playermob] totem observer threw on a gift", t);
        }
    }

    public static void onOpenedContainer(LivingEntity mob, BlockPos pos) {
        try {
            observer.onOpenedContainer(mob, pos);
        } catch (Throwable t) {
            LOGGER.warn("[playermob] totem observer threw on a container", t);
        }
    }

    public static void onAte(LivingEntity mob, ItemStack food) {
        try {
            observer.onAte(mob, food);
        } catch (Throwable t) {
            LOGGER.warn("[playermob] totem observer threw on eating", t);
        }
    }
}
