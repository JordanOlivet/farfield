package io.lakio.farfield.mixin.client;

import io.lakio.farfield.client.render.LodRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * {@link BannerRendererMixin} for the flags of Supplementaries, which it
 * stops drawing at 128 blocks. Skipped without that mod; without its method,
 * the flags keep that distance. The method is the game's, so a mod's jar
 * holds it under the name its loader runs: NeoForge and 26.x, Fabric, Forge.
 */
@Pseudo
@Mixin(targets = "net.mehvahdjukaar.supplementaries.client.renderers.tiles.FlagBlockTileRenderer", remap = false)
public abstract class FlagRendererMixin {

    /** As in {@link BannerRendererMixin}. */
    private static final int WHOLE_TERRAIN = 1024;

    @Inject(method = {"getViewDistance", "method_33893", "m_142163_"}, at = @At("HEAD"), cancellable = true,
            require = 0)
    private void farfield$wholeTerrain(CallbackInfoReturnable<Integer> cir) {
        if (LodRenderer.drawsBeyondVanilla()) {
            cir.setReturnValue(WHOLE_TERRAIN);
        }
    }
}
