package games.brennan.playermob.mixin;

import games.brennan.playermob.player.ReflexHooks;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Reaction-speed signal: once a second, sample the player's pace along the train and expire
 * stale reflex timers; every {@code FLUSH_TICKS}, flush the action and pace windows into the
 * live record ({@link ReflexHooks#onPlayerTick}). Also notes each container screen that opens, so
 * the Quickswap signal can time the first click ({@link ReflexHooks#onContainerOpen}).
 */
@Mixin(ServerPlayer.class)
public abstract class ServerPlayerTickReflexMixin {

    @Inject(method = "tick", at = @At("TAIL"))
    private void playermob$reflexTick(CallbackInfo ci) {
        ReflexHooks.onPlayerTick((ServerPlayer) (Object) this);
    }

    /**
     * {@code initMenu} runs for every menu the server opens — chests, furnaces, traders, modded
     * screens, on every loader — and once for the player's own inventory, which is skipped.
     */
    @Inject(method = "initMenu", at = @At("HEAD"))
    private void playermob$containerOpened(AbstractContainerMenu menu, CallbackInfo ci) {
        ServerPlayer self = (ServerPlayer) (Object) this;
        if (menu != self.inventoryMenu) {
            ReflexHooks.onContainerOpen(self);
        }
    }
}
