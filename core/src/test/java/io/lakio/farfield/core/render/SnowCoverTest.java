package io.lakio.farfield.core.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SnowCoverTest {

    @Test
    void coverAndLinePackAndUnpack() {
        int packed = SnowCover.pack(37, 112);
        assertEquals(37, SnowCover.cover(packed));
        assertEquals(112, SnowCover.snowLine(packed));
        assertEquals(-64, SnowCover.snowLine(SnowCover.pack(0, -64)), "below zero, as the world's bottom");
        assertEquals(SnowCover.NO_LINE, SnowCover.snowLine(SnowCover.pack(50, SnowCover.NO_LINE)));
        assertEquals(0, SnowCover.cover(SnowCover.NONE));
        assertEquals(SnowCover.NO_LINE, SnowCover.snowLine(SnowCover.NONE));
    }

    /** A mod's values out of range are clamped, never spilled into the other field. */
    @Test
    void outOfRangeValuesAreClamped() {
        assertEquals(100, SnowCover.cover(SnowCover.pack(250, 0)));
        assertEquals(0, SnowCover.cover(SnowCover.pack(-5, 0)));
        assertEquals(0, SnowCover.snowLine(SnowCover.pack(-5, 0)));
        assertEquals(SnowCover.NO_LINE_BITS - 1 - SnowCover.LINE_OFFSET,
                SnowCover.snowLine(SnowCover.pack(0, 1_000_000)), "the highest line, not none");
        assertEquals(-SnowCover.LINE_OFFSET, SnowCover.snowLine(SnowCover.pack(0, -1_000_000)));
    }

    /** A seasons mod's winter turns a temperate biome's precipitation to snow at every height. */
    @Test
    void snowAtSeaLevelCoversTheBiome() {
        int packed = SnowCover.fromPrecipitation(y -> true, 63, 320);
        assertEquals(100, SnowCover.cover(packed));
        assertEquals(SnowCover.NO_LINE, SnowCover.snowLine(packed));
    }

    /** The game's mountains: rain below a height, snow above it. */
    @Test
    void snowAboveAHeightGivesItsLine() {
        int[] asked = {0};
        int packed = SnowCover.fromPrecipitation(y -> {
            asked[0]++;
            return y >= 157;
        }, 63, 320);
        assertEquals(0, SnowCover.cover(packed));
        assertEquals(157, SnowCover.snowLine(packed));
        assertTrue(asked[0] <= 12, "halved, not every height: " + asked[0]);
    }

    @Test
    void noSnowAtAnyHeightGivesNone() {
        assertEquals(SnowCover.NONE, SnowCover.fromPrecipitation(y -> false, 63, 320));
        assertEquals(SnowCover.pack(0, 320), SnowCover.fromPrecipitation(y -> y >= 320, 63, 320));
    }
}
