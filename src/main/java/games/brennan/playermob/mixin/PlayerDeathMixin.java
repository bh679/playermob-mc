package games.brennan.playermob.mixin;

import games.brennan.playermob.player.PlayerReincarnation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Snapshots a player's "life" the instant they die, so it can later be reincarnated
 * as a PlayerMob, and takes it back if the death never happens.
 *
 * <ol>
 *   <li><b>HEAD</b> of {@link ServerPlayer#die}: <em>before</em> vanilla drops the inventory, so the
 *       gear they died with is still intact, and before the loader's death event, so a consumer
 *       reading the death log from that event finds this death's record.</li>
 *   <li><b>Confirm</b>, at {@code removeEntitiesOnShoulder()}: a vanilla call {@code die()} only
 *       reaches once the loader's death hook let the death through (NeoForge/Forge cancel it with an
 *       early return; Fabric has no hook there). The life's tally is reset here.</li>
 *   <li><b>RETURN</b>: still pending means the death was cancelled, for example by a totem that saves
 *       through the death event, so the record is dropped and no echo is ever made of it.</li>
 * </ol>
 *
 * <p>Targets {@link ServerPlayer} (the server-authoritative player), so it runs on
 * the dedicated server and the integrated server alike. Lives in the common
 * {@code mixins} array (not {@code server}) precisely so single-player — whose
 * integrated server runs on the physical client — is covered too. All real work is
 * delegated to {@link PlayerReincarnation}, which is failure-isolated.</p>
 */
@Mixin(ServerPlayer.class)
public abstract class PlayerDeathMixin {

    /** A death snapshotted at HEAD that has not yet been confirmed or cancelled. */
    @Unique
    private boolean playermob$deathPending;

    /** The record that death wrote ({@link PlayerReincarnation#NO_RECORD} when none). */
    @Unique
    private long playermob$pendingRecord = PlayerReincarnation.NO_RECORD;

    @Inject(method = "die", at = @At("HEAD"))
    private void playermob$snapshotReincarnation(DamageSource source, CallbackInfo ci) {
        playermob$pendingRecord = PlayerReincarnation.onDeath((ServerPlayer) (Object) this);
        playermob$deathPending = true;
    }

    @Inject(method = "die", require = 1,
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerPlayer;removeEntitiesOnShoulder()V"))
    private void playermob$confirmDeath(DamageSource source, CallbackInfo ci) {
        if (!playermob$deathPending) {
            return;
        }
        playermob$deathPending = false;
        playermob$pendingRecord = PlayerReincarnation.NO_RECORD;
        PlayerReincarnation.confirmDeath((ServerPlayer) (Object) this);
    }

    @Inject(method = "die", at = @At("RETURN"))
    private void playermob$dropCancelledDeath(DamageSource source, CallbackInfo ci) {
        if (!playermob$deathPending) {
            return;
        }
        long record = playermob$pendingRecord;
        playermob$deathPending = false;
        playermob$pendingRecord = PlayerReincarnation.NO_RECORD;
        PlayerReincarnation.cancelledDeath((ServerPlayer) (Object) this, record);
    }
}
