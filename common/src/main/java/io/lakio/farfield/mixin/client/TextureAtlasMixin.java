package io.lakio.farfield.mixin.client;

import io.lakio.farfield.client.render.AnimationClock;
import net.minecraft.client.renderer.texture.TextureAtlas;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Counts the ticks the block atlas plays ({@link AnimationClock}). */
@Mixin(TextureAtlas.class)
public class TextureAtlasMixin {

    @Shadow
    @Final
    private net.minecraft.resources.ResourceLocation location;

    @Inject(method = "upload", at = @At("HEAD"), require = 0)
    private void farfield$restart(CallbackInfo ci) {
        if (farfield$isBlocks()) {
            AnimationClock.restart();
        }
    }

    @Inject(method = "cycleAnimationFrames", at = @At("HEAD"), require = 0)
    private void farfield$tick(CallbackInfo ci) {
        if (farfield$isBlocks()) {
            AnimationClock.tick();
        }
    }

    @Unique
    private boolean farfield$isBlocks() {
        return TextureAtlas.LOCATION_BLOCKS.equals(location);
    }
}
