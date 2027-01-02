package io.lakio.farfield.mixin.client;

import io.lakio.farfield.client.render.SpriteAnimation;
import io.lakio.farfield.core.render.AnimationTimeline;
import net.minecraft.client.renderer.texture.SpriteContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/** Keeps a sprite's animation as the game made it: its class is not open to others, so no accessor reads it. */
@Mixin(SpriteContents.class)
public class SpriteContentsMixin implements SpriteAnimation {

    /** No initial value: the constructor calls the method below before it would be set. */
    @Unique
    private Object farfield$animation;

    @Inject(method = "createAnimatedTexture", at = @At("RETURN"), require = 0)
    private void farfield$keepAnimation(CallbackInfoReturnable<?> cir) {
        farfield$animation = cir.getReturnValue();
    }

    @Override
    public AnimationTimeline farfield$timeline() {
        if (!(farfield$animation instanceof AnimatedTextureAccessor animation)) {
            return null;
        }
        List<?> steps = animation.farfield$frames();
        int[] frames = new int[steps.size()];
        int[] times = new int[steps.size()];
        for (int i = 0; i < frames.length; i++) {
            SpriteFrameAccessor step = (SpriteFrameAccessor) steps.get(i);
            frames[i] = step.farfield$index();
            times[i] = Math.max(1, step.farfield$time());
        }
        return new AnimationTimeline(frames, times, animation.farfield$interpolated());
    }
}
