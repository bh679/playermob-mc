package games.brennan.playermob.mixinplugin;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * Mixin config plugin for {@code playermob.mixins.json}: registers mixins that need a newer Mixin
 * library only when the running one supports them, instead of letting them break the game.
 *
 * <p><b>Interface injectors.</b> {@code OwnableEntityOwnerMixin} is an {@code @Inject} inside an
 * interface mixin. Mixin 0.8.7+ supports that (Fabric's sponge-mixin, NeoForge, Forge 52 / MC
 * 1.21.1), but Forge 47 / MC 1.20.1 ships Mixin 0.8.5, which rejects it — a private handler is
 * dropped with an error, a public one is a fatal apply failure. So it is NOT listed in the json;
 * {@link #getMixins} adds it on Mixin 0.8.7+ only (0.8.5 never even validates it). On Forge
 * 1.20.1, PlayerMob-owned pets therefore fall back to vanilla owner lookup.
 *
 * <p>Lives outside the {@code mixin} package on purpose: Mixin forbids referencing classes in a
 * config's mixin package from normal code.
 */
public final class PlayerMobMixinPlugin implements IMixinConfigPlugin {

    /** Mixins (relative to the config package) that need injectors in interface mixins (Mixin 0.8.7+). */
    static final List<String> INTERFACE_INJECTOR_MIXINS = List.of("OwnableEntityOwnerMixin");
    private static final int[] MIN_INTERFACE_INJECTOR_VERSION = {0, 8, 7};

    @Override
    public List<String> getMixins() {
        return extraMixins(runtimeMixinVersion());
    }

    /**
     * The version of the Mixin library actually running. Read reflectively: {@code MixinBootstrap.VERSION}
     * is a compile-time constant, so a direct reference is inlined from the compile classpath (Fabric's
     * 0.8.7) and would report 0.8.7 even on Forge 1.20.1's 0.8.5.
     */
    private static String runtimeMixinVersion() {
        try {
            return (String) MixinBootstrap.class.getField("VERSION").get(null);
        } catch (ReflectiveOperationException | ClassCastException e) {
            return null;
        }
    }

    /** Pure decision, unit-tested: the extra mixins to register for this Mixin version. */
    static List<String> extraMixins(String mixinVersion) {
        return supportsInterfaceInjectors(mixinVersion) ? INTERFACE_INJECTOR_MIXINS : List.of();
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return true;
    }

    /**
     * Whether {@code version} (e.g. {@code "0.8.5"}, {@code "0.8.7"}) is at least 0.8.7. An unparseable
     * version is treated as supported, since every Mixin build we ship against except Forge 1.20.1's is.
     */
    static boolean supportsInterfaceInjectors(String version) {
        if (version == null) {
            return true;
        }
        String[] parts = version.split("[.+-]");
        try {
            for (int i = 0; i < MIN_INTERFACE_INJECTOR_VERSION.length; i++) {
                int have = i < parts.length ? Integer.parseInt(parts[i]) : 0;
                if (have != MIN_INTERFACE_INJECTOR_VERSION[i]) {
                    return have > MIN_INTERFACE_INJECTOR_VERSION[i];
                }
            }
            return true;
        } catch (NumberFormatException e) {
            return true;
        }
    }

    @Override
    public void onLoad(String mixinPackage) {}

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
