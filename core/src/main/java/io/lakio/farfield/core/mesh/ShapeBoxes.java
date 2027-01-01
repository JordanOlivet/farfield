package io.lakio.farfield.core.mesh;

/**
 * Boxes of a {@link MaterialClassifier#SHAPED} block in its voxel, each packed
 * in one {@code int}: min and max corners in sixteenths of a block, five bits
 * per coordinate. They lie in 0..16, but for a box that leaves its voxel: up to
 * 31 past its positive sides, or past a negative one once moved {@link #back}.
 *
 * <pre>
 *   bits  0-14  min x, y, z
 *   bits 15-29  max x, y, z
 *   bits 30-31  the axis plus one along which the box is drawn one block back, or 0
 * </pre>
 *
 * <p>A valid box is never 0 (its max is above its min on every axis).
 */
public final class ShapeBoxes {

    /** Most boxes a block keeps: level-0 quads carry the box index in three bits. */
    public static final int MAX = 8;

    private static final int BACK_SHIFT = 30;

    private ShapeBoxes() {
    }

    public static int pack(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        return minX | minY << 5 | minZ << 10 | maxX << 15 | maxY << 20 | maxZ << 25;
    }

    /**
     * The box drawn one block back along an axis (0 X, 1 Y, 2 Z): what hangs into the block
     * below, or reaches the one to the west or the north. Its coordinates stay as packed.
     */
    public static int back(int box, int axis) {
        return box | axis + 1 << BACK_SHIFT;
    }

    /** The axis along which the box is drawn one block {@link #back}, -1 for none. */
    public static int backAxis(int box) {
        return (box >>> BACK_SHIFT) - 1;
    }

    /** Min coordinate along an axis (0 X, 1 Y, 2 Z), in sixteenths. */
    public static int min(int box, int axis) {
        return box >> (axis * 5) & 31;
    }

    private static boolean leavesVoxel(int box) {
        return backAxis(box) >= 0 || max(box, 0) > 16 || max(box, 1) > 16 || max(box, 2) > 16;
    }

    /** Max coordinate along an axis (0 X, 1 Y, 2 Z), in sixteenths. */
    public static int max(int box, int axis) {
        return box >> (15 + axis * 5) & 31;
    }

    /**
     * Whether the box reaches its voxel's side facing {@code direction} (see {@link Quad}), so
     * that the block there may hide that face. Never for a box that leaves its voxel: the face
     * goes on past that block.
     */
    public static boolean touches(int box, int direction) {
        if (leavesVoxel(box)) {
            return false;
        }
        int axis = Quad.axis(direction);
        return Quad.positive(direction) ? max(box, axis) == 16 : min(box, axis) == 0;
    }
}
