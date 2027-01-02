package io.lakio.farfield.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

/** The steps of a sprite's animation. */
@Mixin(targets = "net.minecraft.client.renderer.texture.SpriteContents$AnimatedTexture")
public interface AnimatedTextureAccessor {

    @Accessor("frames")
    List<?> farfield$frames();

    @Accessor("interpolateFrames")
    boolean farfield$interpolated();
}
