package io.lakio.farfield.mixin.client;

import io.lakio.farfield.client.render.LodRenderer;
import net.minecraft.client.renderer.blockentity.BannerRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Lets the game draw its banners as far as its own terrain while the LODs go
 * on past it (ADR-205). It stops at 64 blocks, as for any block entity, and
 * the LODs start where its terrain ends: a banner seen from afar vanished on
 * the way and came back at 64. Raw type: the interface gained a second type
 * parameter after 1.21.1.
 */
@SuppressWarnings("rawtypes")
@Mixin(BannerRenderer.class)
public abstract class BannerRendererMixin implements BlockEntityRenderer {

    /** In blocks, past the corners of the longest render distance: the game asks for its own chunks only. */
    private static final int WHOLE_TERRAIN = 1024;
    /** The interface's own answer. */
    private static final int GAME_DISTANCE = 64;

    @Override
    public int getViewDistance() {
        return LodRenderer.drawsBeyondVanilla() ? WHOLE_TERRAIN : GAME_DISTANCE;
    }
}
