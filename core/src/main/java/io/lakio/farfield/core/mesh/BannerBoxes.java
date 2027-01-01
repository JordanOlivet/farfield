package io.lakio.farfield.core.mesh;

/**
 * The cloth of a banner as {@link ShapeBoxes boxes} (ADR-205). The game
 * draws banners with a renderer of their own, so neither their model nor
 * their outline shape gives it: the numbers are those of the game's banner
 * model at its two thirds scale, rounded to sixteenths. The pole and the bar
 * are left out: a block's boxes share one look, and they would take the
 * cloth's color.
 */
public final class BannerBoxes {

    /** The cloth's sides across its face. */
    private static final int LEFT = 1;
    private static final int RIGHT = 15;
    /** The height of a standing cloth. */
    private static final int BOTTOM = 3;
    private static final int TOP = 29;
    /** A cloth along a diagonal: this many boxes of this width, corner to corner from this side. */
    private static final int STEPS = 5;
    private static final int STEP = 2;
    private static final int FIRST_STEP = 3;

    private BannerBoxes() {
    }

    /**
     * A standing banner's cloth, which rises into the block above.
     *
     * @param rotation the block's rotation in sixteenths of a turn, 0 facing
     *                 south, then west; the boxes stand on the nearest of
     *                 the four sides and the two diagonals
     */
    public static int[] standing(int rotation) {
        if ((rotation & 3) == 2) {
            // On one side, a cloth half way between two would be seen edge-on from the other.
            return diagonal((rotation & 4) == 0);
        }
        int direction = switch ((rotation + 2) >> 2 & 3) {
            case 0 -> Quad.POS_Z;
            case 1 -> Quad.NEG_X;
            case 2 -> Quad.NEG_Z;
            default -> Quad.POS_X;
        };
        return new int[] {cloth(direction, 9, BOTTOM, TOP)};
    }

    /** @param rising whether Z grows with X along the cloth (facing south-west or north-east) */
    private static int[] diagonal(boolean rising) {
        int[] boxes = new int[STEPS];
        for (int i = 0; i < STEPS; i++) {
            int x = FIRST_STEP + i * STEP;
            int z = FIRST_STEP + (rising ? i : STEPS - 1 - i) * STEP;
            boxes[i] = ShapeBoxes.pack(x, BOTTOM, z, x + STEP, TOP, z + STEP);
        }
        return boxes;
    }

    /**
     * A wall banner's cloth, which hangs into the block below.
     *
     * @param direction the side it faces, away from its wall (see {@link Quad})
     */
    public static int wall(int direction) {
        return ShapeBoxes.back(cloth(direction, 2, 3, 30), 1);
    }

    /** @param depth from the block's side behind the cloth to the cloth's back */
    private static int cloth(int direction, int depth, int minY, int maxY) {
        int back = Quad.positive(direction) ? depth : 15 - depth;
        return Quad.axis(direction) == 0
                ? ShapeBoxes.pack(back, minY, LEFT, back + 1, maxY, RIGHT)
                : ShapeBoxes.pack(LEFT, minY, back, RIGHT, maxY, back + 1);
    }
}
