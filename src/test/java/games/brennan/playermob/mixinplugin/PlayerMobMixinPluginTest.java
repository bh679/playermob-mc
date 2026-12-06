package games.brennan.playermob.mixinplugin;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerMobMixinPluginTest {

    @Test
    void forge1201MixinGetsNoInterfaceInjectors() {
        assertTrue(PlayerMobMixinPlugin.extraMixins("0.8.5").isEmpty());
    }

    @Test
    void modernMixinRegistersOwnableEntityOwnerMixin() {
        for (String v : new String[] {"0.8.7", "0.9.0", "1.0"}) {
            assertTrue(PlayerMobMixinPlugin.extraMixins(v).contains("OwnableEntityOwnerMixin"), v);
        }
    }

    @Test
    void ownableMixinIsNotStaticallyListed() throws Exception {
        try (var in = getClass().getResourceAsStream("/playermob.mixins.json")) {
            String json = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            assertFalse(json.contains("OwnableEntityOwnerMixin"),
                "must only be registered via PlayerMobMixinPlugin.getMixins — Mixin 0.8.5 rejects it");
            assertTrue(json.contains("PlayerMobMixinPlugin"));
        }
    }

    @Test
    void versionParsing() {
        assertFalse(PlayerMobMixinPlugin.supportsInterfaceInjectors("0.8.6"));
        assertFalse(PlayerMobMixinPlugin.supportsInterfaceInjectors("0.8"));
        assertTrue(PlayerMobMixinPlugin.supportsInterfaceInjectors("0.8.7+mixin"));
        assertTrue(PlayerMobMixinPlugin.supportsInterfaceInjectors("0.8.10"));
        assertTrue(PlayerMobMixinPlugin.supportsInterfaceInjectors(null));
        assertTrue(PlayerMobMixinPlugin.supportsInterfaceInjectors("weird"));
    }
}
