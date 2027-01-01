package io.lakio.farfield.core.mesh;

/**
 * The cloth of a banner as one {@link ShapeBoxes box} (ADR-205). The game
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

    private BannerBoxes() {
    }

    /**
     * A standing banner's cloth, which rises into the block above.
     *
     * @param rotation the block's rotation in sixteenths of a turn, 0 facing
     *                 south, then west; boxes follow the axes, so a rotation
     *                 in between takes the nearest side
     */
    public static int standing(int rotation) {
        int direction = switch ((rotation + 2) >> 2 & 3) {
            case 0 -> Quad.POS_Z;
            case 1 -> Quad.NEG_X;
            case 2 -> Quad.NEG_Z;
            default -> Quad.POS_X;
        };
        return cloth(direction, 9, 3, 29);
    }

    /**
     * A wall banner's cloth, which hangs into the block below.
     *
     * @param direction the side it faces, away from its wall (see {@link Quad})
     */
    public static int wall(int direction) {
        return ShapeBoxes.lower(cloth(direction, 2, 3, 30));
    }

    /** @param depth from the block's side behind the cloth to the cloth's back */
    private static int cloth(int direction, int depth, int minY, int maxY) {
        int back = Quad.positive(direction) ? depth : 15 - depth;
        return Quad.axis(direction) == 0
                ? ShapeBoxes.pack(back, minY, LEFT, back + 1, maxY, RIGHT)
                : ShapeBoxes.pack(LEFT, minY, back, RIGHT, maxY, back + 1);
    }
}
