package de.lordmeep.meepedia.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import de.lordmeep.meepedia.SoundPlayer;

import net.minecraft.client.sounds.SoundEngine;

/**
 * Das Spiel setzt beim Zurückkommen (Fenster wieder im Vordergrund, Pausemenü zu) alle Töne fort – auch eine Schallplatte,
 * die man in Meepedia pausiert hat. Danach gleich wieder anhalten.
 */
@Mixin(SoundEngine.class)
public abstract class SoundEngineMixin {

    @Inject(method = "resume", at = @At("TAIL"))
    private void meepedia$keepPaused(CallbackInfo ci) {
        SoundPlayer.keepPaused();
    }
}
