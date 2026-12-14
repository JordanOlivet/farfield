package io.lakio.farfield.core.render;

import java.util.function.IntPredicate;

/**
 * A biome's snow on the LODs, as the shader reads it from one int per biome
 * slot: a top face is snow when it stands at or above the snow line, or when
 * the cover (0 to 100) is above a draw fixed by its block position (0 to 99).
 * Bits 0-7 the cover, bits 16-31 the snow line plus {@value #LINE_OFFSET}, or
 * {@value #NO_LINE_BITS} for none, so that an entry never written (0) means no
 * snow at all. The rule is a seasons mod's for far
 * terrain (Ecliptic Seasons), fed by the mod through the API or by the game's
 * precipitation (ADR-195).
 */
public final class SnowCover {

    /** No snow line: no height is snowy for that alone; the API's {@code SnowProvider.NO_LINE}. */
    public static final int NO_LINE = Integer.MAX_VALUE;
    /** Added to a snow line so that it packs into 16 bits above 0: lines from -32768 to 32766. */
    public static final int LINE_OFFSET = 32769;
    /** The packed bits of {@link #NO_LINE}. */
    public static final int NO_LINE_BITS = 0;
    /** A biome without snow. */
    public static final int NONE = pack(0, NO_LINE);

    private SnowCover() {
    }

    /**
     * @param cover    0 to 100, clamped
     * @param snowLine a block height, or {@link #NO_LINE}; clamped to what 16 bits hold
     */
    public static int pack(int cover, int snowLine) {
        int c = Math.max(0, Math.min(100, cover));
        int line = snowLine == NO_LINE ? NO_LINE_BITS
                : (int) Math.max(1, Math.min(0xFFFF, (long) snowLine + LINE_OFFSET));
        return c | line << 16;
    }

    public static int cover(int packed) {
        return packed & 0xFF;
    }

    /** The snow line, or {@link #NO_LINE}. */
    public static int snowLine(int packed) {
        int line = packed >>> 16;
        return line == NO_LINE_BITS ? NO_LINE : line - LINE_OFFSET;
    }

    /**
     * The fallback from the game's precipitation, which a seasons mod turns to
     * snow while its season may snow in a biome: snow at sea level covers it all;
     * else the snow line is the lowest height where it snows, found by halving
     * between sea level and the top (it snows higher up, never lower down, in the
     * game's rule); else none.
     *
     * @param snowsAt whether it snows at a block height
     */
    public static int fromPrecipitation(IntPredicate snowsAt, int seaLevel, int top) {
        if (snowsAt.test(seaLevel)) {
            return pack(100, NO_LINE);
        }
        if (!snowsAt.test(top)) {
            return NONE;
        }
        int low = seaLevel; // never snows here
        int high = top;     // snows here
        while (high - low > 1) {
            int mid = (low + high) >>> 1;
            if (snowsAt.test(mid)) {
                high = mid;
            } else {
                low = mid;
            }
        }
        return pack(0, high);
    }
}
