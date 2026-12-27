package io.lakio.farfield.core.preview;

import java.util.function.IntPredicate;

/** Tells ground that floats from ground that goes down, in a column a generator answers (ADR-199). */
public final class FloatingGround {

    private FloatingGround() {
    }

    /**
     * The lowest solid block of the ground whose first free block is
     * {@code surface}, when that ground floats: nothing solid lies under it,
     * or it hangs above the sea. {@link PreviewTile#SOLID_DOWN} when it goes
     * down to {@code minY}, or when only a cave or an overhang under the sea's
     * level parts it from the ground below. {@code surface} itself where the
     * column has no ground, as the tiles store a void (ADR-159).
     *
     * @param solid whether the column's block at a height is ground
     * @param sea   the first free block above the sea; {@code minY} without one
     */
    public static int underside(IntPredicate solid, int surface, int minY, int sea) {
        if (surface <= minY) {
            return surface;
        }
        int y = surface - 1;
        while (y > minY && solid.test(y - 1)) {
            y--;
        }
        if (y == minY) {
            return PreviewTile.SOLID_DOWN;
        }
        if (y > sea) {
            return y;
        }
        for (int below = y - 2; below >= minY; below--) {
            if (solid.test(below)) {
                return PreviewTile.SOLID_DOWN;
            }
        }
        return y;
    }
}
