package io.lakio.farfield.core.render;

import java.util.OptionalInt;

/**
 * How many blocks Sodium grows a chunk section by in its render distance
 * test (ADR-189), read from the calls to the helper that takes a section's
 * nearest point to the camera on one axis: each call passes the section's
 * offset minus the grow, and the offset plus 16 plus the grow. The caller
 * reads, for each call, the constant added to the offset for that upper
 * bound: 16 in Sodium 0.5 and 0.6 and in Embeddium 0.3, 17 in Sodium 0.8 and
 * 0.9 (read in their jars).
 */
public final class SodiumSectionGrow {

    /** A call whose upper bound did not end with a constant added to the offset. */
    public static final int UNREAD = Integer.MIN_VALUE;

    private static final int SECTION_SIZE = 16;

    private SodiumSectionGrow() {
    }

    /**
     * The grow, when every call adds the same constant, of 16 plus a grow
     * smaller than a section; empty when there is no call, a call was not
     * read, the calls disagree, or the constant is not of that form.
     */
    public static OptionalInt fromUpperBounds(int[] upperBoundConstants) {
        if (upperBoundConstants.length == 0) {
            return OptionalInt.empty();
        }
        int constant = upperBoundConstants[0];
        for (int c : upperBoundConstants) {
            if (c != constant) {
                return OptionalInt.empty();
            }
        }
        int grow = constant - SECTION_SIZE;
        return grow >= 0 && grow < SECTION_SIZE ? OptionalInt.of(grow) : OptionalInt.empty();
    }
}
