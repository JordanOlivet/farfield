package io.lakio.farfield.core.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AnimationFramesTest {

    /** Lava's first frame is its brightest: the LODs showed it lighter than the game's lava. */
    @Test
    void theFirstFrameDoesNotStandForAnAnimationThatDarkensAfterIt() {
        float[] lava = {0.70f, 0.16f, 0.012f, 0.68f, 0.13f, 0.007f, 0.66f, 0.11f, 0.004f, 0.65f, 0.09f, 0.002f};
        assertEquals(1, AnimationFrames.typical(lava));
    }

    @Test
    void framesOfOneColorKeepTheFirst() {
        assertEquals(0, AnimationFrames.typical(new float[] {0.4f, 0.4f, 0.4f, 0.4f, 0.4f, 0.4f, 0.4f, 0.4f, 0.4f}));
        assertEquals(0, AnimationFrames.typical(new float[] {0.1f, 0.2f, 0.3f}));
    }

    /** A flash in one frame does not stand for the texture. */
    @Test
    void aFlashIsNotPicked() {
        assertEquals(1, AnimationFrames.typical(new float[] {1f, 1f, 1f, 0.2f, 0.2f, 0.2f, 0.2f, 0.2f, 0.2f}));
    }
}
