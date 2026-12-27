package io.lakio.farfield.core.preview;

import io.lakio.farfield.core.lod.LodSection;

/** The sea of the preview's voxel columns ({@link PreviewVoxels}): its surface and its light. */
final class PreviewSea {

    private static final int S = LodSection.SIZE;
    /** A column without a preview sea. */
    static final int NONE = Integer.MIN_VALUE;

    private PreviewSea() {
    }

    /**
     * Whether the voxel from {@code bottom} up {@code s} blocks shows the sea
     * over the top of a ground {@code height} blocks high: it holds the sea's
     * surface, and the ground ends under it. The real mip rule's view from
     * above ({@link io.lakio.farfield.core.lod.MipBuilder}). Shown as ground,
     * it stood lower than the water beside it, whose side the mesher hides
     * against a voxel filled only partly: the view went through that gap to
     * the unlit sea floor. A column built down to {@code
     * floor} keeps the ground of its lowest voxel: the sea would have no floor.
     */
    static boolean coversGround(int height, int floor, int sea, int bottom, int s) {
        return bottom > floor && height < sea && bottom + s >= sea;
    }

    /**
     * Gives every voxel under a preview sea, ground and the hollows under it
     * included, the light of the water at its depth. Ground and hollows are
     * never meant to be seen, but a face beside them still takes their light:
     * left at full light, the side of a coarse column standing over the finer
     * terrain beside it, on the seam between two levels, lit far brighter
     * than the sea floor around (light specks along the seam, coming and going
     * as the camera moves).
     */
    static void light(LodSection section, int[] seas, int oy, int s, int layerAxis, int layerIndex) {
        for (int k = 0; k < S; k++) {
            if (layerAxis == 2 && k != layerIndex) {
                continue;
            }
            for (int i = 0; i < S; i++) {
                int sea = seas[k * S + i];
                if (sea == NONE || layerAxis == 0 && i != layerIndex) {
                    continue;
                }
                for (int vy = 0; vy < S; vy++) {
                    int bottom = oy + vy * s;
                    if (bottom >= sea) {
                        break;
                    }
                    if (layerAxis == 1 && vy != layerIndex) {
                        continue;
                    }
                    section.skyLight().set(i, vy, k, skyLight(Math.min(bottom + s, sea) - 1, sea, bottom + s > sea));
                }
            }
        }
    }

    /**
     * Sky light of block {@code y} of a sea whose first free block is {@code
     * sea}: 14 in the top block, one less per block down. {@code withAir}: the
     * voxel also holds air above the sea, whose full light the mip rule keeps.
     */
    static int skyLight(int y, int sea, boolean withAir) {
        return withAir ? 15 : Math.max(0, 15 - (sea - y));
    }
}
