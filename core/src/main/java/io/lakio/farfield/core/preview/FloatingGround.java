package io.lakio.farfield.core.preview;

import java.util.function.IntPredicate;

/**
 * Ground that floats: told from ground that goes down, in a column a
 * generator answers (ADR-199), and read between four samples of a tile.
 */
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

    /**
     * Makes four heights and four undersides (00, 10, 01, 11) those of one
     * piece of floating ground, in place; false when an underside is {@link
     * PreviewTile#SOLID_DOWN}.
     * <p>
     * Where some corners have ground and some none (the void beside an
     * island), those without take the middle level of those with, height
     * and underside alike (ADR-159): between them the ground thins toward
     * that level instead of sloping down to the bottom of the world.
     * <p>
     * Corners whose slabs lie more than {@code gap} blocks apart in height
     * are two layers, an island over another (ADR-180): a place takes the
     * layer of the corner nearest to it ({@code near}; where that one has no
     * ground, the layer of the corner beside it with the higher top, else of
     * the opposite one), and the corners of the other layers count as
     * having no ground. Joined, they stood as a wall from one island to the
     * other.
     */
    static boolean corners(int[] c, int near, int gap) {
        int ground = 0;
        for (int j = 0; j < 4; j++) {
            if (c[4 + j] == PreviewTile.SOLID_DOWN) {
                return false;
            }
            if (c[4 + j] < c[j]) {
                ground |= 1 << j;
            }
        }
        if (ground == 0) {
            return true;
        }
        int seed = near;
        if ((ground >> near & 1) == 0) {
            int a = near ^ 1;
            int b = near ^ 2;
            boolean hasA = (ground >> a & 1) != 0;
            boolean hasB = (ground >> b & 1) != 0;
            seed = hasA && hasB ? (c[a] >= c[b] ? a : b) : hasA ? a : hasB ? b : near ^ 3;
        }
        // The layer: the corners within the gap of one already in it, from the seed on.
        int layer = 1 << seed;
        for (boolean grown = true; grown && layer != ground;) {
            grown = false;
            for (int j = 0; j < 4; j++) {
                if ((ground & ~layer & 1 << j) == 0) {
                    continue;
                }
                for (int m = 0; m < 4; m++) {
                    if ((layer & 1 << m) != 0 && c[4 + j] - c[m] <= gap && c[4 + m] - c[j] <= gap) {
                        layer |= 1 << j;
                        grown = true;
                        break;
                    }
                }
            }
        }
        if (layer == 0xF) {
            return true;
        }
        long mids = 0;
        int members = 0;
        for (int j = 0; j < 4; j++) {
            if ((layer & 1 << j) != 0) {
                mids += c[j] + c[4 + j];
                members++;
            }
        }
        int mid = (int) Math.floorDiv(mids, 2L * members);
        for (int j = 0; j < 4; j++) {
            if ((layer & 1 << j) == 0) {
                c[j] = mid;
                c[4 + j] = mid;
            }
        }
        return true;
    }
}
