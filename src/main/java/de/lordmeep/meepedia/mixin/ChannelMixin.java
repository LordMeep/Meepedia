package de.lordmeep.meepedia.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import de.lordmeep.meepedia.SoundPlayer;

import com.mojang.blaze3d.audio.Channel;

/**
 * Eine in Meepedia pausierte Schallplatte bleibt pausiert, egal wer sie fortsetzen will: das Spiel setzt Töne z. B. beim
 * Wechsel des Fensterfokus fort. Nur Meepedias eigener Play-Knopf (der {@link SoundPlayer#held} vorher leert) darf das.
 */
@Mixin(Channel.class)
public abstract class ChannelMixin {

    @Inject(method = "unpause", at = @At("HEAD"), cancellable = true)
    private void meepedia$stayPaused(CallbackInfo ci) {
        if ((Object) this == SoundPlayer.held) ci.cancel();
    }

    /** „play“ setzt eine angehaltene OpenAL-Quelle ebenfalls fort */
    @Inject(method = "play", at = @At("HEAD"), cancellable = true)
    private void meepedia$noRestart(CallbackInfo ci) {
        if ((Object) this == SoundPlayer.held) ci.cancel();
    }
}
