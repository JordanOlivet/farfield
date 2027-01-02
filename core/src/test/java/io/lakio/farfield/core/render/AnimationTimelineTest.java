package io.lakio.farfield.core.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AnimationTimelineTest {

    /** The game keeps a step and the ticks spent in it, and moves one tick at a time. */
    @Test
    void followsTheGamesOwnCountTickByTick() {
        int[] times = {2, 1, 5, 3};
        AnimationTimeline timeline = new AnimationTimeline(new int[] {0, 2, 1, 2}, times, true);
        int step = 0;
        int spent = 0;
        for (int tick = 0; tick < 100; tick++) {
            assertEquals(step, timeline.step(tick), "step at tick " + tick);
            assertEquals(spent / (float) times[step], timeline.fade(tick), 1e-6f, "fade at tick " + tick);
            if (++spent >= times[step]) {
                step = (step + 1) % times.length;
                spent = 0;
            }
        }
    }

    @Test
    void theLastStepLeadsToTheFirstAndNothingFadesUnasked() {
        AnimationTimeline timeline = new AnimationTimeline(new int[] {4, 7}, new int[] {3, 3}, false);
        assertEquals(1, timeline.next(0));
        assertEquals(0, timeline.next(1));
        assertEquals(0, timeline.fade(2));
    }
}
