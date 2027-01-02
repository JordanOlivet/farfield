package io.lakio.farfield.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** One step of a sprite's animation: the frame it shows and its ticks. */
@Mixin(targets = "net.minecraft.client.renderer.texture.SpriteContents$FrameInfo")
public interface SpriteFrameAccessor {

    @Accessor("index")
    int farfield$index();

    @Accessor("time")
    int farfield$time();
}
