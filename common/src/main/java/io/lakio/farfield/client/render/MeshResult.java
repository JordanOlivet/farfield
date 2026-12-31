package io.lakio.farfield.client.render;

import io.lakio.farfield.core.mesh.Quad;

/**
 * A mesh as a mesher thread hands it to the render thread.
 *
 * @param generation  the world it was asked for ({@link MeshRequests} counts them)
 * @param groups      start of each quad group ({@link Resident#GROUPS}), then the quad count
 * @param provisional {@code cutout} was guessed for materials whose looks were not built yet
 * @param octants     the octants its quads draw in ({@link Quad#octants})
 */
record MeshResult(int generation, long key, long[] quads, int[] groups, boolean cutout, boolean provisional,
                  int[] occupancy, int[] biomeColumns, int maxMaterial, int[] materials, int borderFaces,
                  int octants, long[] columns, long[] borders) {

    private static final int[] NO_GROUPS = new int[Resident.GROUPS + 1];
    private static final int[] NO_MATERIALS = new int[0];

    /** The mesh of a section with nothing to draw. */
    static MeshResult empty(int generation, long key) {
        return new MeshResult(generation, key, new long[0], NO_GROUPS, false, false, null, null, -1, NO_MATERIALS, 0, 0,
                null, null);
    }
}
