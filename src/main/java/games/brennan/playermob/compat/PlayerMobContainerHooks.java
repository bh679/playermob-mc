package games.brennan.playermob.compat;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;

/**
 * Optional-mod integration seam: containers a PlayerMob must leave alone because of where they are.
 * Dungeon Train uses it so mobs never raid, or break, the chests in a player's tribute room.
 *
 * <p>{@link PlayerMobTotemHooks.RuleKeeper#mayOpenContainers} is the mob-side twin (a rule the mob keeps,
 * whatever the chest); this one judges the spot. Same shape as the other seams: replaced once at boot from
 * inside the consumer's {@code ModList.isLoaded("playermob")} guard, null resets to the default (forbids
 * nothing), and the dispatcher swallows consumer faults so a bad hook never breaks the mob's tick.</p>
 */
public final class PlayerMobContainerHooks {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Says whether {@code mob} must leave the container at {@code pos} alone. Server thread. */
    @FunctionalInterface
    public interface ContainerVeto {
        boolean forbids(LivingEntity mob, BlockPos pos);
    }

    private static final ContainerVeto NONE = (mob, pos) -> false;

    private static volatile ContainerVeto veto = NONE;

    private PlayerMobContainerHooks() {}

    /** Install the veto. Called once during loader boot by a consuming mod. */
    public static void installVeto(ContainerVeto newVeto) {
        veto = newVeto == null ? NONE : newVeto;
    }

    /** True unless the installed veto forbids {@code mob} the container at {@code pos}. */
    public static boolean mayRaid(LivingEntity mob, BlockPos pos) {
        if (pos == null) return true;
        try {
            return !veto.forbids(mob, pos);
        } catch (Throwable t) {
            LOGGER.warn("[playermob] container veto threw; allowing", t);
            return true;
        }
    }

    /**
     * True unless the block at {@code pos} is a container the veto forbids {@code mob}: a mob never breaks
     * a container it may not raid, since breaking it would spill the same items.
     */
    public static boolean mayBreak(LivingEntity mob, Level level, BlockPos pos) {
        if (level == null || pos == null) return true;
        if (!(level.getBlockEntity(pos) instanceof Container)) return true;
        return mayRaid(mob, pos);
    }
}
