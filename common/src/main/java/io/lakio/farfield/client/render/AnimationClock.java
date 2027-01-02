package io.lakio.farfield.client.render;

/**
 * The ticks the block atlas has played since it was made, counted beside the
 * game's own animations so that the LODs show the same frame. Render thread.
 */
public final class AnimationClock {
    private static int ticks;

    private AnimationClock() {
    }

    public static void tick() {
        ticks++;
    }

    public static void restart() {
        ticks = 0;
    }

    static int ticks() {
        return ticks;
    }
}
