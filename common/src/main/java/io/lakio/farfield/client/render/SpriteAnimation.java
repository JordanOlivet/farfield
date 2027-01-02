package io.lakio.farfield.client.render;

import io.lakio.farfield.core.render.AnimationTimeline;

/** What a mixin adds to the contents of a sprite. */
public interface SpriteAnimation {

    /** The animation's steps, null for a still sprite. */
    AnimationTimeline farfield$timeline();
}
