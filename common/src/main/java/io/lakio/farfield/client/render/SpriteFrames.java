package io.lakio.farfield.client.render;

import io.lakio.farfield.core.render.AnimationTimeline;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * The sprites' pixels for a bake: an animated one by its typical frame, or by
 * the frame set for it. Render thread.
 */
final class SpriteFrames {
    private static final SpritePixels NOTHING = new SpritePixels(0, 0, new float[0], new float[0]);

    private final Map<TextureAtlasSprite, SpritePixels> typical = new IdentityHashMap<>();
    private TextureAtlasSprite animated;
    private TextureAtlasSprite set;
    private SpritePixels frame;
    private boolean scanning;

    SpritePixels get(TextureAtlasSprite sprite) {
        if (sprite == set) {
            return frame;
        }
        if (animated == null && timeline(sprite) != null) {
            animated = sprite;
        }
        return scanning ? NOTHING : typical.computeIfAbsent(sprite, SpritePixels::load);
    }

    /** The first animated sprite read since {@link #scan}, null if none. */
    TextureAtlasSprite animated() {
        return animated;
    }

    /** From now on no pixel is read: a bake only tells which sprites it takes. */
    void scan() {
        scanning = true;
        animated = null;
        set = null;
        frame = null;
    }

    /** One sprite by this frame from now on. */
    void set(TextureAtlasSprite sprite, int index) {
        scanning = false;
        set = sprite;
        frame = SpritePixels.load(sprite, index);
    }

    void reset() {
        scanning = false;
        animated = null;
        set = null;
        frame = null;
        typical.clear();
    }

    /** A sprite's animation, null for a still one. */
    static AnimationTimeline timeline(TextureAtlasSprite sprite) {
        return ((SpriteAnimation) (Object) sprite.contents()).farfield$timeline();
    }
}
