package io.lakio.farfield.client.render;

import io.lakio.farfield.core.mesh.BinaryGreedyMesher;
import io.lakio.farfield.core.mesh.FaceDirections;
import io.lakio.farfield.core.mesh.Quad;
import io.lakio.farfield.core.select.MeshJobs;

/** A section whose mesh is on the GPU: its slot, its quads' range, and what the renderer asks of its mesh. */
final class Resident {

    /**
     * Quad groups of a section, in range order: opaque quads by direction,
     * then translucent ones by direction, so a pass draws only the directions
     * that can face the camera ({@link FaceDirections}); then the plants'
     * diagonals ({@link #PLANT_GROUP}), drawn whatever the direction.
     */
    static final int GROUPS = 2 * Quad.DIRECTIONS + 1;
    /** The group of the plants' diagonals: opaque with holes, turned toward the camera by the shader. */
    static final int PLANT_GROUP = 2 * Quad.DIRECTIONS;
    /** The coarsest draw level whose sections keep their chunk columns (8 KB a section at most). */
    static final int MAX_COLUMNS_LEVEL = 7;

    final int slot;
    long start;
    int quadCount;
    /** The first quads of the range are opaque, then translucent ones, then plants. */
    int opaqueCount;
    /** Start of each quad group in the range ({@link #GROUPS}), then {@link #quadCount}. */
    int[] groups = new int[GROUPS + 1];
    /** Some opaque faces have holes to cut out (or were meshed before their colors were built). */
    boolean cutout;
    /** Highest material of its quads (-1 for none). */
    int maxMaterial = -1;
    /** The materials of its quads: drawn once all their looks are built (ADR-078). */
    int[] materials = new int[0];
    /** {@link MaterialLooks#version} {@link #looksReady} was found at. */
    int looksVersion = -1;
    boolean looksReady;
    /** Its opaque voxels are in the occupancy buffer (ambient occlusion). */
    boolean occluders;
    /** Its columns' surface biomes as uploaded, for blending it and its neighbors. */
    int[] biomeColumns;
    /** Directions whose neighbor lights some of its faces ({@link BinaryGreedyMesher#borderFaces}). */
    int borderFaces;
    /** The octants its quads draw in: a parent showing a new child's octant covers it until it is meshed. */
    int octants;
    /** Its current mesh was drawn by a selection at least once ({@link MeshJobs#replacedUndrawn}). */
    boolean drawnOnce;
    /** The chunk columns its quads draw in ({@link Quad#markColumns}); null without quads. */
    long[] columns;
    /** Per direction, a hash of its layer a neighbor there reads; null before its first mesh. */
    long[] borders;

    Resident(int slot) {
        this.slot = slot;
    }

    /** Whether every material of the section has its look, so it is drawn. */
    boolean looksReady(MaterialLooks looks) {
        int version = looks.version();
        if (looksVersion != version) {
            looksVersion = version;
            boolean ready = true;
            for (int m : materials) {
                if (!looks.built(m)) {
                    ready = false;
                    break;
                }
            }
            looksReady = ready;
        }
        return looksReady;
    }
}
