package games.brennan.playermob.mixin;

import games.brennan.playermob.player.ReadingHooks;
import games.brennan.playermob.player.ReflexHooks;
import games.brennan.playermob.player.ReflexTracker.ActionKind;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Reaction-speed signal: actions per second. Each deliberate input the server receives — a
 * swing, a hotbar swap, a sneak/sprint toggle, an item use, a use on a block, a dig/drop/swap
 * action — counts once ({@link ReflexHooks#onAction}); a held button's auto-repeat swings and
 * uses are filtered out by the tracker. Injected at {@code RETURN}: a packet
 * handler first runs on the network thread and throws to re-queue itself onto the server
 * thread, so {@code RETURN} is reached exactly once, on the server thread.
 *
 * <p>Also the Quickswap signal (the echo's Items reaction speed): a hotbar change or F swap opens a
 * swap that the next swing or use resolves, and clicks while a container is open are timed
 * ({@link ReflexHooks#onSlotSelected}, {@link ReflexHooks#onItemUse},
 * {@link ReflexHooks#onContainerClick}).</p>
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketReflexMixin {

    @Shadow public ServerPlayer player;

    @Inject(method = "handleAnimate", at = @At("RETURN"))
    private void playermob$countSwing(CallbackInfo ci) {
        ReflexHooks.onAction(player, ActionKind.SWING);
        ReflexHooks.onItemUse(player);
    }

    /**
     * A use in the air — the only packet that opens a held book's screen. Counted like any use, then
     * offered to the Reading signal as a possible book open (after, so the count closes any book that
     * was already open first).
     */
    @Inject(method = "handleUseItem", at = @At("RETURN"))
    private void playermob$countUseItem(CallbackInfo ci) {
        ReflexHooks.onAction(player, ActionKind.USE);
        ReflexHooks.onItemUse(player);
        ReadingHooks.onUseItem(player);
    }

    /** A use on a block — a chest, a door, a lectern — never opens the book in hand. */
    @Inject(method = "handleUseItemOn", at = @At("RETURN"))
    private void playermob$countUseOn(CallbackInfo ci) {
        ReflexHooks.onAction(player, ActionKind.USE);
        ReflexHooks.onItemUse(player);
    }

    @Inject(method = {"handleSetCarriedItem", "handlePlayerCommand", "handlePlayerAction"},
        at = @At("RETURN"))
    private void playermob$countOther(CallbackInfo ci) {
        ReflexHooks.onAction(player, ActionKind.OTHER);
    }

    @Inject(method = "handleSetCarriedItem", at = @At("RETURN"))
    private void playermob$slotSelected(ServerboundSetCarriedItemPacket packet, CallbackInfo ci) {
        ReflexHooks.onSlotSelected(player, packet.getSlot());
    }

    @Inject(method = "handlePlayerAction", at = @At("RETURN"))
    private void playermob$offhandSwap(ServerboundPlayerActionPacket packet, CallbackInfo ci) {
        if (packet.getAction() == ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND) {
            ReflexHooks.onOffhandSwap(player);
        }
    }

    @Inject(method = "handleContainerClick", at = @At("RETURN"))
    private void playermob$containerClick(CallbackInfo ci) {
        ReflexHooks.onContainerClick(player);
    }

    @Inject(method = "handleContainerClose", at = @At("RETURN"))
    private void playermob$containerClose(CallbackInfo ci) {
        ReflexHooks.onContainerClose(player);
    }
}
