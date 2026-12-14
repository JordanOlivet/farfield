package io.lakio.farfield.core.render;

import org.junit.jupiter.api.Test;

import java.util.function.IntPredicate;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FollowedColorsTest {

    private static final long PERIOD_NANOS = 1_000;
    private static final int SLICE = 100;
    private static final IntPredicate ALL_READY = id -> true;

    /**
     * A look may have been baked in another season (the looks cache), so the
     * first read gives every followed id to be baked again.
     */
    @Test
    void theFirstReadGivesEveryFollowedId() {
        FollowedColors colors = new FollowedColors(PERIOD_NANOS, SLICE);
        colors.follow(4);
        colors.follow(9);
        assertArrayEquals(new int[] {4, 9}, colors.changed(id -> 0x80A755, ALL_READY, 0));
        colors.follow(12);
        assertArrayEquals(new int[] {12}, colors.changed(id -> id == 12 ? 0 : 0x80A755, ALL_READY, PERIOD_NANOS),
                "even a color that equals no color read yet");
        assertEquals(0, colors.takeMoved(), "first reads are no change");
    }

    @Test
    void withinThePeriodNothingIsReadAgain() {
        FollowedColors colors = new FollowedColors(PERIOD_NANOS, SLICE);
        colors.follow(4);
        colors.changed(id -> 0x80A755, ALL_READY, 0);
        assertFalse(colors.due(PERIOD_NANOS - 1));
        assertArrayEquals(new int[0], colors.changed(id -> {
            throw new AssertionError("read again");
        }, ALL_READY, PERIOD_NANOS - 1));
    }

    /** Ecliptic Seasons moves the birch's color with the season: only the ids whose color moved go again. */
    @Test
    void afterThePeriodOnlyTheChangedColorsGoAgain() {
        FollowedColors colors = new FollowedColors(PERIOD_NANOS, SLICE);
        colors.follow(4);
        colors.follow(9);
        colors.changed(id -> 0x80A755, ALL_READY, 0);
        assertArrayEquals(new int[0], colors.changed(id -> 0x80A755, ALL_READY, PERIOD_NANOS));
        assertArrayEquals(new int[] {9},
                colors.changed(id -> id == 9 ? 0xC07030 : 0x80A755, ALL_READY, 2 * PERIOD_NANOS));
        assertEquals(1, colors.takeMoved());
        assertEquals(0, colors.takeMoved(), "taken once");
        assertArrayEquals(new int[0],
                colors.changed(id -> id == 9 ? 0xC07030 : 0x80A755, ALL_READY, 3 * PERIOD_NANOS));
    }

    @Test
    void anIdIsFollowedOnceAndClearForgetsThem() {
        FollowedColors colors = new FollowedColors(PERIOD_NANOS, SLICE);
        colors.follow(4);
        colors.follow(4);
        assertEquals(1, colors.size());
        colors.changed(id -> 1, ALL_READY, 0);
        colors.clear();
        assertEquals(0, colors.size());
        colors.follow(7);
        assertArrayEquals(new int[] {7}, colors.changed(id -> 1, ALL_READY, 1), "read at once after clear");
    }

    /** Ids followed between two reads wait for the next one, read in full. */
    @Test
    void anIdFollowedLaterGoesAgainAtTheNextRead() {
        FollowedColors colors = new FollowedColors(PERIOD_NANOS, SLICE);
        colors.follow(4);
        colors.changed(id -> 1, ALL_READY, 0);
        colors.follow(5);
        assertArrayEquals(new int[0], colors.changed(id -> 1, ALL_READY, 1));
        assertArrayEquals(new int[] {5}, colors.changed(id -> 1, ALL_READY, PERIOD_NANOS));
    }

    /**
     * An id whose look is not built yet may get it from the looks cache, baked in
     * another season: it stays unread, so a later read gives it once it is built.
     */
    @Test
    void anIdNotReadyStaysUnreadUntilItIs() {
        FollowedColors colors = new FollowedColors(PERIOD_NANOS, SLICE);
        colors.follow(4);
        colors.follow(9);
        boolean[] built = {false};
        IntPredicate ready = id -> id != 9 || built[0];
        assertArrayEquals(new int[] {4}, colors.changed(id -> 1, ready, 0));
        assertArrayEquals(new int[0], colors.changed(id -> 1, ready, PERIOD_NANOS));
        built[0] = true;
        assertArrayEquals(new int[] {9}, colors.changed(id -> 1, ready, 2 * PERIOD_NANOS));
    }

    /** Many followed colors: a read is spread over calls, the next starts a period after the first slice. */
    @Test
    void aReadIsSpreadOverCallsBySlices() {
        FollowedColors colors = new FollowedColors(PERIOD_NANOS, 2);
        for (int id = 0; id < 40; id++) {
            colors.follow(id);
        }
        assertEquals(40, colors.size(), "grown past its first capacity");
        int[] asked = {0};
        FollowedColors.Source source = id -> {
            asked[0]++;
            return 7;
        };
        assertArrayEquals(new int[] {0, 1}, colors.changed(source, ALL_READY, 0));
        assertTrue(colors.reading());
        for (int call = 1; call < 20; call++) {
            assertEquals(2, colors.changed(source, ALL_READY, call).length, "call " + call);
        }
        assertFalse(colors.reading());
        assertEquals(40, asked[0], "each id read once");
        assertFalse(colors.due(PERIOD_NANOS - 1));
        assertTrue(colors.due(PERIOD_NANOS));
    }
}
