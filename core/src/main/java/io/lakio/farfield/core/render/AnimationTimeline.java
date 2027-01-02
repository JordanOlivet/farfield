package io.lakio.farfield.core.render;

/**
 * When each frame of an animated texture shows, as the game plays it: the
 * steps in order, over and over, from the tick its atlas was made.
 *
 * @param frames       the frame each step shows
 * @param times        the ticks each step lasts, 1 or more
 * @param interpolated whether a step fades into the next one
 */
public record AnimationTimeline(int[] frames, int[] times, boolean interpolated) {

    public int ticks() {
        int sum = 0;
        for (int time : times) {
            sum += time;
        }
        return sum;
    }

    /** The step playing at a tick. */
    public int step(int tick) {
        int left = Math.floorMod(tick, ticks());
        int step = 0;
        while (left >= times[step]) {
            left -= times[step++];
        }
        return step;
    }

    /** How far the step at a tick has faded into the next one: 0 to 1 excluded, always 0 without a fade. */
    public float fade(int tick) {
        if (!interpolated) {
            return 0;
        }
        int step = step(tick);
        int spent = Math.floorMod(tick, ticks());
        for (int i = 0; i < step; i++) {
            spent -= times[i];
        }
        return spent / (float) times[step];
    }

    public int next(int step) {
        return (step + 1) % frames.length;
    }
}
