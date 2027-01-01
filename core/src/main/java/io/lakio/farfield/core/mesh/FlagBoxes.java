package io.lakio.farfield.core.mesh;

/**
 * The cloth of a flag that flies sideways from its pole, as a
 * {@link ShapeBoxes box} (ADR-206): Supplementaries' flags, whose own
 * renderer draws a cloth as high as the block and one and a half long, from
 * the pole in the block's middle. At rest: the waves are left out, and the
 * pole too, which would take the cloth's color.
 */
public final class FlagBoxes {

    /** The cloth's side by the pole, from the block's side behind it. */
    private static final int START = 9;
    /** Two sixteenths short of the cloth's own end: a coordinate stops at 31. */
    private static final int END = 31;
    /** The cloth's sides across its length: one sixteenth of the two around the middle. */
    private static final int SIDE = 7;

    private FlagBoxes() {
    }

    /** @param direction the horizontal side the cloth flies to (see {@link Quad}) */
    public static int cloth(int direction) {
        boolean forward = Quad.positive(direction);
        int axis = Quad.axis(direction);
        // Toward a negative side: the same cloth mirrored in its block, then packed one block forward.
        int from = forward ? START : 32 - END;
        int to = forward ? END : 32 - START;
        int box = axis == 0
                ? ShapeBoxes.pack(from, 0, SIDE, to, 16, SIDE + 1)
                : ShapeBoxes.pack(SIDE, 0, from, SIDE + 1, 16, to);
        return forward ? box : ShapeBoxes.back(box, axis);
    }
}
