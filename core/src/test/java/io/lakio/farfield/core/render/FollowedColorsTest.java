package io.lakio.farfield.core.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class FollowedColorsTest {

    private static final long PERIOD_NANOS = 1_000;

    /**
     * A look may have been baked in another season (the looks cache), so the
     * first read gives every followed id to be baked again.
     */
    @Test
    void theFirstReadGivesEveryFollowedId() {
        FollowedColors colors = new FollowedColors(PERIOD_NANOS);
        colors.follow(4);
        colors.follow(9);
        assertArrayEquals(new int[] {4, 9}, colors.changed(id -> 0x80A755, 0));
        colors.follow(12);
        assertArrayEquals(new int[] {12}, colors.changed(id -> id == 12 ? 0 : 0x80A755, PERIOD_NANOS),
                "even a color that equals no color read yet");
    }

    @Test
    void withinThePeriodNothingIsReadAgain() {
        FollowedColors colors = new FollowedColors(PERIOD_NANOS);
        colors.follow(4);
        colors.changed(id -> 0x80A755, 0);
        assertArrayEquals(new int[0], colors.changed(id -> {
            throw new AssertionError("read again");
        }, PERIOD_NANOS - 1));
    }

    /** Ecliptic Seasons moves the birch's color with the season: only the ids whose color moved go again. */
    @Test
    void afterThePeriodOnlyTheChangedColorsGoAgain() {
        FollowedColors colors = new FollowedColors(PERIOD_NANOS);
        colors.follow(4);
        colors.follow(9);
        colors.changed(id -> 0x80A755, 0);
        assertArrayEquals(new int[0], colors.changed(id -> 0x80A755, PERIOD_NANOS));
        assertArrayEquals(new int[] {9}, colors.changed(id -> id == 9 ? 0xC07030 : 0x80A755, 2 * PERIOD_NANOS));
        assertArrayEquals(new int[0], colors.changed(id -> id == 9 ? 0xC07030 : 0x80A755, 3 * PERIOD_NANOS));
    }

    @Test
    void anIdIsFollowedOnceAndClearForgetsThem() {
        FollowedColors colors = new FollowedColors(PERIOD_NANOS);
        colors.follow(4);
        colors.follow(4);
        assertEquals(1, colors.size());
        colors.changed(id -> 1, 0);
        colors.clear();
        assertEquals(0, colors.size());
        colors.follow(7);
        assertArrayEquals(new int[] {7}, colors.changed(id -> 1, 1), "read at once after clear");
    }

    /** Ids followed between two reads wait for the next one, read in full. */
    @Test
    void anIdFollowedLaterGoesAgainAtTheNextRead() {
        FollowedColors colors = new FollowedColors(PERIOD_NANOS);
        colors.follow(4);
        colors.changed(id -> 1, 0);
        colors.follow(5);
        assertArrayEquals(new int[0], colors.changed(id -> 1, 1));
        assertArrayEquals(new int[] {5}, colors.changed(id -> 1, PERIOD_NANOS));
    }
}
