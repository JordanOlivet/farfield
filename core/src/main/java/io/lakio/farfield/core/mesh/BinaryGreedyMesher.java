package io.lakio.farfield.core.mesh;

import io.lakio.farfield.core.lod.LodSection;
import io.lakio.farfield.core.lod.NibbleBricks;
import io.lakio.farfield.core.util.Bits;

import java.util.Arrays;
import java.util.function.IntPredicate;

/**
 * Meshes a {@link LodSection} into packed quads with binary greedy meshing:
 *
 * <ol>
 *   <li>Occupancy as bit columns: for each axis, one 32-bit column per (U, V)
 *       position, built from X rows and 32x32 bit transposes, for opaque and
 *       translucent voxels.</li>
 *   <li>Face culling 32 voxels at a time: a face is visible where a voxel's
 *       neighbor along the axis is not opaque (translucent voxels also hide
 *       translucent neighbors of their kind, fluid or not: ice over water
 *       shows the ice's bottom and the water's top, as vanilla; a fluid
 *       face against a partial voxel is hidden too, as on a section border,
 *       since above its fill a coarse voxel under water holds that fluid:
 *       the face would be a water layer inside the water). Neighbor
 *       sections contribute their border
 *       layer as one bit per column: opaque voxels for every face, and
 *       optionally solid (opaque or translucent) voxels for translucent
 *       faces only, so water bodies spanning sections show no inner walls
 *       while opaque borders stay closed. Optionally
 *       ({@link #setEmptyColumnsUnknown}), a vertical column empty over the
 *       whole section counts as solid for horizontal translucent faces: in
 *       stored terrain it is a chunk without data, not a pit beside the
 *       water, so the water draws no wall into it.</li>
 *   <li>Face columns are transposed into one 32x32 plane per depth, split by
 *       material, and each plane is merged greedily with bit operations:
 *       take the lowest run of set bits in a row, extend it over the next
 *       rows while they contain the whole run.</li>
 * </ol>
 *
 * <p>Quads only merge faces of the same material and light, and for
 * materials whose color depends on the biome (grass, leaves, water) of the
 * same biome cell (4x4x4 voxels); those quads carry their biome. A face's
 * light is the sky and block light of the voxel in front of it; its fill
 * (coarse levels) is its voxel's, in eighths, and opaque voxels that are
 * not full mesh as {@link MaterialClassifier#PARTIAL}; in front of
 * a section border, the light of the neighbor section's touching voxel
 * when the caller gives it, else the face voxel's own light when it is
 * translucent (water), else for side faces the light of the first open
 * voxel above the face voxel (water over a sea floor), else full sky light
 * (open terrain at section tops). Ambient occlusion is not part of the merge key.
 *
 * <p>{@link MaterialClassifier#SHAPED} voxels do not merge: each box of
 * their material gives one unit quad per face, its box index in the fill
 * bits, lit like the voxel in front when the face reaches the voxel's side
 * and like the shaped voxel itself otherwise.
 *
 * <p>{@link MaterialClassifier#PLANT} voxels hide nothing and are hidden by
 * nothing: each gives its two diagonals ({@link Quad#DIAGONAL_A},
 * {@link Quad#DIAGONAL_B}) in the {@link MeshBuffer#PLANTS} list, lit like
 * the plant's own voxel. A translucent fluid that
 * {@link MaterialClassifier#hasPlant} (kelp) gives the faces of its fluid
 * and the diagonals of its plant.
 *
 * <p>Not thread-safe: one instance per worker; all buffers are reused.
 */
public final class BinaryGreedyMesher {

    private static final int S = LodSection.SIZE;
    private static final int PLANE = S * S;

    private int[] opaque = new int[64];
    private int[] translucent = new int[64];
    private int[] partial = new int[64];
    private int[] shaped = new int[64];
    private int[] fluid = new int[64];
    /** Translucent voxels that hide every translucent neighbor ({@link MaterialClassifier#hidesTranslucent}). */
    private int[] hidesAll = new int[64];
    private int[] plant = new int[64];
    /** Material of the faces per palette index: {@link MaterialClassifier#fluidOf} for translucent ones. */
    private int[] faceMaterial = new int[64];
    private boolean anyShaped;
    private boolean anyPlant;
    /** The section holds both fluid and other translucent voxels: their faces between them show. */
    private boolean mixedTranslucent;
    /** Every translucent voxel of the section is a fluid: partial voxels hide their faces. */
    private boolean onlyFluid;
    /** A {@link #mixedTranslucent} section holds voxels that hide both kinds (ADR-175). */
    private boolean anyHidesAll;

    /** Opaque, translucent and partial X rows, index {@code y * 32 + z}, bit x. */
    private final int[] rowsOpaque = new int[PLANE];
    private final int[] rowsTranslucent = new int[PLANE];
    private final int[] rowsPartial = new int[PLANE];
    /** Shaped X rows, same layout; they take no part in the greedy passes. */
    private final int[] rowsShaped = new int[PLANE];
    /** The fluid voxels among the translucent rows, same layout; only for {@link #mixedTranslucent}. */
    private final int[] rowsFluid = new int[PLANE];
    /** Plant X rows, same layout; they take no part in the greedy passes. */
    private final int[] rowsPlant = new int[PLANE];
    /** Columns of the current axis, index {@code u * 32 + v}, bit = depth. */
    private final int[] colOpaque = new int[PLANE];
    private final int[] colTranslucent = new int[PLANE];
    private final int[] colPartial = new int[PLANE];
    private final int[] colFluid = new int[PLANE];
    /** The voxels that hide both translucent kinds, rows then columns; only for {@link #anyHidesAll}. */
    private final int[] rowsHidesAll = new int[PLANE];
    private final int[] colHidesAll = new int[PLANE];
    /** Opaque or partial X rows before {@link #splitPartialFill} moves voxels. */
    private final int[] solidRows = new int[PLANE];
    /** Visible faces of the current direction, same layout as the columns. */
    private final int[] faces = new int[PLANE];
    /** Per z, bit x: the vertical column (x, z) holds nothing in the section. */
    private final int[] emptyAlongX = new int[S];
    /** Per x, bit z: the same columns, transposed. */
    private final int[] emptyAlongZ = new int[S];
    private boolean emptyColumnsUnknown;
    /** Faces of the current direction per depth: index {@code depth * 32 + u}, bit v. */
    private final int[] planes = new int[PLANE];
    private final int[] scratch = new int[S];

    private int[] slotIndex = new int[16];
    private int[] slotBiome = new int[16];
    /** Per slot: light (sky << 4 | block) | fill in eighths << 8. */
    private int[] slotLight = new int[16];
    private int[] slotRows = new int[16 * S];
    private boolean[] tintedIndex = new boolean[64];
    private boolean anyTinted;
    /** Tinted faces split by biome cell (the section's cells differ). */
    private boolean splitBiomes;
    /** The section's biome when all its cells share one. */
    private int sectionBiome;
    private int slotCount;

    private long facesEmitted;
    /** Per direction, the light of the neighbor layer (see {@link #borderLight}); null entries unknown. */
    private byte[][] neighborLight;
    /** Bit per direction: some face of the last mesh lies on that border and took its light from there. */
    private int borderFaces;
    /** Blocks along a voxel of the sections meshed: 1 on the finest level ({@link #waterSky}). */
    private int voxelBlocks = 1;

    /**
     * Whether what is missing is unknown (stored terrain), not open air (the preview, the default): a column
     * empty over the whole section then counts as solid for horizontal translucent faces (see the class
     * comment), and water at a section's top, without the one above, keeps its own light, not the open sky's.
     */
    public void setEmptyColumnsUnknown(boolean value) {
        emptyColumnsUnknown = value;
    }

    /**
     * Meshes a section.
     *
     * @param neighborOpaque per direction (see {@link Quad}), the opacity of
     *                       the adjacent layer of the neighbor section, as 32
     *                       rows indexed by U with bits along V in that
     *                       direction's plane axes (see {@link #borderPlane});
     *                       null, or a null entry, means no opaque neighbor
     */
    public void mesh(LodSection section, MaterialClassifier classifier, int[][] neighborOpaque, MeshBuffer out) {
        mesh(section, classifier, null, neighborOpaque, null, out);
    }

    /**
     * Meshes a section; the quads of the materials {@code tinted} accepts
     * carry their biome.
     *
     * @param tinted        materials whose color depends on the biome; null for none
     * @param neighborSolid like {@code neighborOpaque}, the solid (opaque or
     *                      translucent) voxels of the neighbor layers; they
     *                      only hide translucent faces. Null, or a null
     *                      entry, culls translucent faces against
     *                      {@code neighborOpaque} only
     */
    public void mesh(LodSection section, MaterialClassifier classifier, IntPredicate tinted, int[][] neighborOpaque,
                     int[][] neighborSolid, MeshBuffer out) {
        mesh(section, classifier, tinted, neighborOpaque, neighborSolid, null, out);
    }

    /**
     * Like {@link #mesh(LodSection, MaterialClassifier, IntPredicate, int[][], int[][], MeshBuffer)};
     * faces on a section border take their light from {@code neighborLight}.
     *
     * @param neighborLight per direction, the light of the neighbor layer as
     *                      {@link #borderLight} returns it; null, or a null
     *                      entry, falls back to the rule of the class comment
     */
    public void mesh(LodSection section, MaterialClassifier classifier, IntPredicate tinted, int[][] neighborOpaque,
                     int[][] neighborSolid, byte[][] neighborLight, MeshBuffer out) {
        this.neighborLight = neighborLight;
        out.clear();
        facesEmitted = 0;
        borderFaces = 0;
        rowsBuilt = false;
        if (!classify(section, classifier)) {
            return;
        }
        classifyTints(section, tinted);
        buildRows(section);
        rowsBuilt = true;
        emptyColumns();
        splitPartialFill(section);

        for (int axis = 0; axis < 3; axis++) {
            buildColumns(axis);
            for (int sign = 0; sign < 2; sign++) {
                int direction = axis * 2 + sign;
                int[] minus = neighborOpaque == null ? null : neighborOpaque[axis * 2];
                int[] plus = neighborOpaque == null ? null : neighborOpaque[axis * 2 + 1];
                int[] minusSolid = neighborSolid == null ? null : neighborSolid[axis * 2];
                int[] plusSolid = neighborSolid == null ? null : neighborSolid[axis * 2 + 1];
                if (cullFaces(axis, sign == 1, minus, plus, minusSolid, plusSolid)) {
                    buildPlanes();
                    mergePlanes(section, direction, out);
                }
            }
        }
        if (anyShaped) {
            meshShaped(section, classifier, neighborOpaque, out);
        }
        if (anyPlant) {
            meshPlants(section, out);
        }
    }

    /** Whether the last mesh built its rows: false when its section held no voxel other than air. */
    private boolean rowsBuilt;

    /**
     * Whether the last meshed section holds a voxel other than air in the
     * cube of {@code size} voxels (at most 8, within one byte of a row) at
     * (x0, y0, z0), from the rows the mesh built: every class but air has
     * its rows, a partial fill's lowered voxels included. False when the
     * last mesh stopped at its classes: its section held only air.
     */
    public boolean hasMatter(int x0, int y0, int z0, int size) {
        if (!rowsBuilt) {
            return false;
        }
        int bits = ((1 << size) - 1) << x0;
        for (int y = y0; y < y0 + size; y++) {
            for (int z = z0; z < z0 + size; z++) {
                int i = y * S + z;
                int any = rowsOpaque[i] | rowsTranslucent[i] | rowsPartial[i] | rowsShaped[i]
                        | (anyPlant ? rowsPlant[i] : 0);
                if ((any & bits) != 0) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Copies the opaque voxels of the last meshed section into {@code out}
     * (1024 ints): index {@code y * 32 + z}, bit x. Only valid when the last
     * mesh produced quads. Renderers use it for ambient occlusion.
     */
    public void copyOpaqueRows(int[] out) {
        System.arraycopy(rowsOpaque, 0, out, 0, PLANE);
    }

    /** Faces covered by the last mesh's quads (before merging, for statistics). */
    public long facesEmitted() {
        return facesEmitted;
    }

    /** Fills the per-palette-index class tables; returns false if the section has nothing to draw. */
    private boolean classify(LodSection section, MaterialClassifier classifier) {
        int n = section.paletteSize();
        if (opaque.length < n) {
            opaque = new int[Math.max(n, opaque.length * 2)];
            translucent = new int[opaque.length];
            partial = new int[opaque.length];
            shaped = new int[opaque.length];
            fluid = new int[opaque.length];
            hidesAll = new int[opaque.length];
            plant = new int[opaque.length];
            faceMaterial = new int[opaque.length];
        }
        boolean anyVisible = false;
        boolean anyFluid = false;
        boolean anyOtherTranslucent = false;
        boolean anyHides = false;
        anyShaped = false;
        anyPlant = false;
        for (int i = 0; i < n; i++) {
            int m = section.paletteEntry(i);
            int c = classifier.classOf(m);
            opaque[i] = c == MaterialClassifier.OPAQUE ? 1 : 0;
            translucent[i] = c == MaterialClassifier.TRANSLUCENT ? 1 : 0;
            partial[i] = c == MaterialClassifier.PARTIAL ? 1 : 0;
            shaped[i] = c == MaterialClassifier.SHAPED ? 1 : 0;
            fluid[i] = c == MaterialClassifier.TRANSLUCENT && classifier.isFluid(section.paletteEntry(i)) ? 1 : 0;
            hidesAll[i] = c == MaterialClassifier.TRANSLUCENT && classifier.hidesTranslucent(m) ? 1 : 0;
            anyHides |= hidesAll[i] != 0;
            // Kelp and seagrass: the water's faces, and their own crossed quads (ADR-065).
            boolean submerged = c == MaterialClassifier.TRANSLUCENT && classifier.hasPlant(m);
            plant[i] = c == MaterialClassifier.PLANT || submerged ? 1 : 0;
            faceMaterial[i] = c == MaterialClassifier.TRANSLUCENT ? classifier.fluidOf(m) : m;
            anyVisible |= c != MaterialClassifier.AIR;
            anyShaped |= c == MaterialClassifier.SHAPED;
            anyPlant |= plant[i] != 0;
            anyFluid |= fluid[i] != 0;
            anyOtherTranslucent |= c == MaterialClassifier.TRANSLUCENT && fluid[i] == 0;
        }
        mixedTranslucent = anyFluid && anyOtherTranslucent;
        onlyFluid = anyFluid && !anyOtherTranslucent;
        anyHidesAll = anyHides && mixedTranslucent;
        if (!anyVisible) {
            return false;
        }
        // All bricks uniform air (palette entries may be unused): nothing to draw.
        for (int b = 0; b < LodSection.BRICK_COUNT; b++) {
            if (!section.isUniform(b)) {
                return true;
            }
            int i = section.uniformIndex(b);
            if (opaque[i] != 0 || translucent[i] != 0 || partial[i] != 0 || shaped[i] != 0 || plant[i] != 0) {
                return true;
            }
        }
        return false;
    }

    private void classifyTints(LodSection section, IntPredicate tinted) {
        int n = section.paletteSize();
        if (tintedIndex.length < n) {
            tintedIndex = new boolean[Math.max(n, tintedIndex.length * 2)];
        }
        anyTinted = false;
        for (int i = 0; i < n; i++) {
            boolean t = tinted != null && tinted.test(faceMaterial[i]);
            tintedIndex[i] = t;
            anyTinted |= t;
        }
        splitBiomes = anyTinted && section.biomeCells() != null;
        sectionBiome = section.uniformBiome();
    }

    private void buildRows(LodSection section) {
        Arrays.fill(rowsOpaque, 0);
        Arrays.fill(rowsTranslucent, 0);
        Arrays.fill(rowsPartial, 0);
        Arrays.fill(rowsShaped, 0);
        if (mixedTranslucent) {
            Arrays.fill(rowsFluid, 0);
        }
        if (anyHidesAll) {
            Arrays.fill(rowsHidesAll, 0);
        }
        if (anyPlant) {
            Arrays.fill(rowsPlant, 0);
        }
        int bits = section.bits();
        int perLong = 64 / bits;
        long mask = (1L << bits) - 1;
        for (int by = 0; by < LodSection.BRICKS_PER_AXIS; by++) {
            for (int bz = 0; bz < LodSection.BRICKS_PER_AXIS; bz++) {
                for (int bx = 0; bx < LodSection.BRICKS_PER_AXIS; bx++) {
                    int b = LodSection.brickIndex(bx, by, bz);
                    int xShift = bx * 8;
                    long[] data = section.brickData(b);
                    if (data == null) {
                        int i = section.uniformIndex(b);
                        int[] target = opaque[i] != 0 ? rowsOpaque : translucent[i] != 0 ? rowsTranslucent
                                : partial[i] != 0 ? rowsPartial : shaped[i] != 0 ? rowsShaped
                                : plant[i] != 0 ? rowsPlant : null;
                        if (target == null) {
                            continue;
                        }
                        int byteMask = 0xFF << xShift;
                        boolean fluidBrick = fluid[i] != 0 && mixedTranslucent;
                        boolean hidesBrick = hidesAll[i] != 0 && anyHidesAll;
                        boolean submergedBrick = plant[i] != 0 && target != rowsPlant;
                        for (int ly = 0; ly < 8; ly++) {
                            int row = (by * 8 + ly) * S + bz * 8;
                            for (int lz = 0; lz < 8; lz++) {
                                target[row + lz] |= byteMask;
                                if (fluidBrick) {
                                    rowsFluid[row + lz] |= byteMask;
                                }
                                if (hidesBrick) {
                                    rowsHidesAll[row + lz] |= byteMask;
                                }
                                if (submergedBrick) {
                                    rowsPlant[row + lz] |= byteMask;
                                }
                            }
                        }
                        continue;
                    }
                    // Sequential unpack: 8 voxels make one byte of an X row.
                    int word = 0;
                    long current = data[0];
                    int left = perLong;
                    for (int ly = 0; ly < 8; ly++) {
                        int row = (by * 8 + ly) * S + bz * 8;
                        for (int lz = 0; lz < 8; lz++) {
                            int op = 0;
                            int tr = 0;
                            int pa = 0;
                            int sh = 0;
                            int fl = 0;
                            int ha = 0;
                            int pl = 0;
                            for (int lx = 0; lx < 8; lx++) {
                                if (left == 0) {
                                    current = data[++word];
                                    left = perLong;
                                }
                                int i = (int) (current & mask);
                                current >>>= bits;
                                left--;
                                op |= opaque[i] << lx;
                                tr |= translucent[i] << lx;
                                pa |= partial[i] << lx;
                                sh |= shaped[i] << lx;
                                fl |= fluid[i] << lx;
                                ha |= hidesAll[i] << lx;
                                pl |= plant[i] << lx;
                            }
                            rowsOpaque[row + lz] |= op << xShift;
                            rowsTranslucent[row + lz] |= tr << xShift;
                            rowsPartial[row + lz] |= pa << xShift;
                            rowsShaped[row + lz] |= sh << xShift;
                            if (mixedTranslucent) {
                                rowsFluid[row + lz] |= fl << xShift;
                            }
                            if (anyHidesAll) {
                                rowsHidesAll[row + lz] |= ha << xShift;
                            }
                            if (anyPlant) {
                                rowsPlant[row + lz] |= pl << xShift;
                            }
                        }
                    }
                }
            }
        }
    }

    /** Fills {@link #emptyAlongX} and {@link #emptyAlongZ} from the rows. */
    private void emptyColumns() {
        if (!emptyColumnsUnknown) {
            return;
        }
        for (int z = 0; z < S; z++) {
            int any = 0;
            for (int y = 0; y < S; y++) {
                int i = y * S + z;
                any |= rowsOpaque[i] | rowsTranslucent[i] | rowsPartial[i] | rowsShaped[i];
            }
            emptyAlongX[z] = ~any;
        }
        System.arraycopy(emptyAlongX, 0, emptyAlongZ, 0, S);
        Bits.transpose32(emptyAlongZ, 0);
    }

    /**
     * Adds to a neighbor's border plane (as {@link #borderPlane} returns it,
     * with {@code solid}) the columns of the neighbor's touching layer that
     * are empty over the whole neighbor section, for horizontal directions:
     * see {@link #setEmptyColumnsUnknown}.
     */
    public static void addEmptyColumns(LodSection neighbor, int direction, MaterialClassifier classifier,
                                       int[] plane) {
        int axis = direction >> 1;
        if (axis == 1) {
            return;
        }
        int layer = (direction & 1) != 0 ? 0 : S - 1;
        // X faces span (U, V) = (Y, Z): column z empty sets bit z in every row.
        // Z faces span (X, Y): column x empty sets the whole row x.
        int emptyZ = 0;
        for (int w = 0; w < S; w++) {
            boolean empty = true;
            for (int y = 0; y < S && empty; y++) {
                int material = axis == 0 ? neighbor.material(layer, y, w) : neighbor.material(w, y, layer);
                empty = classifier.classOf(material) == MaterialClassifier.AIR;
            }
            if (!empty) {
                continue;
            }
            if (axis == 0) {
                emptyZ |= 1 << w;
            } else {
                plane[w] = -1;
            }
        }
        if (emptyZ != 0) {
            for (int u = 0; u < S; u++) {
                plane[u] |= emptyZ;
            }
        }
    }

    /**
     * Opaque voxels whose fill is below full (coarse levels) mesh as partial
     * ones: they hide only the top of the voxel below and stand at their fill.
     * Only surface voxels: under an opaque or partial voxel the top is hidden,
     * and a lowered body would open a slit showing the unlit inside of the
     * terrain (dark dashes on steep cliffs).
     */
    private void splitPartialFill(LodSection section) {
        NibbleBricks fill = section.fill();
        for (int i = 0; i < PLANE; i++) {
            solidRows[i] = rowsOpaque[i] | rowsPartial[i];
        }
        for (int b = 0; b < LodSection.BRICK_COUNT; b++) {
            if (fill.isUniform(b) && fill.uniformValue(b) == 15) {
                continue;
            }
            int bx = b % LodSection.BRICKS_PER_AXIS;
            int bz = (b / LodSection.BRICKS_PER_AXIS) % LodSection.BRICKS_PER_AXIS;
            int by = b / (LodSection.BRICKS_PER_AXIS * LodSection.BRICKS_PER_AXIS);
            for (int ly = 0; ly < 8; ly++) {
                for (int lz = 0; lz < 8; lz++) {
                    int row = (by * 8 + ly) * S + bz * 8 + lz;
                    int opaqueBits = rowsOpaque[row] >>> (bx * 8) & 0xFF;
                    if (opaqueBits == 0) {
                        continue;
                    }
                    int y = by * 8 + ly;
                    int covered = y + 1 < S ? solidRows[row + S] >>> (bx * 8) & 0xFF : 0;
                    opaqueBits &= ~covered;
                    int lowered = 0;
                    for (int lx = 0; lx < 8; lx++) {
                        if ((opaqueBits >> lx & 1) != 0 && fill.get(bx * 8 + lx, y, bz * 8 + lz) < 15) {
                            lowered |= 1 << lx;
                        }
                    }
                    rowsOpaque[row] &= ~(lowered << (bx * 8));
                    rowsPartial[row] |= lowered << (bx * 8);
                }
            }
        }
    }

    /** Fills the column arrays of an axis from the X rows. */
    private void buildColumns(int axis) {
        switch (axis) {
            case 0 -> {
                // X columns at (u = y, v = z) are the rows themselves.
                System.arraycopy(rowsOpaque, 0, colOpaque, 0, PLANE);
                System.arraycopy(rowsTranslucent, 0, colTranslucent, 0, PLANE);
                System.arraycopy(rowsPartial, 0, colPartial, 0, PLANE);
                if (mixedTranslucent) {
                    System.arraycopy(rowsFluid, 0, colFluid, 0, PLANE);
                }
                if (anyHidesAll) {
                    System.arraycopy(rowsHidesAll, 0, colHidesAll, 0, PLANE);
                }
            }
            case 1 -> {
                // Y columns at (u = z, v = x): for each z, transpose the (y, x) matrix.
                transposeGather(rowsOpaque, colOpaque, true);
                transposeGather(rowsTranslucent, colTranslucent, true);
                transposeGather(rowsPartial, colPartial, true);
                if (mixedTranslucent) {
                    transposeGather(rowsFluid, colFluid, true);
                }
                if (anyHidesAll) {
                    transposeGather(rowsHidesAll, colHidesAll, true);
                }
            }
            default -> {
                // Z columns at (u = x, v = y): for each y, transpose the (z, x) matrix.
                transposeGather(rowsOpaque, colOpaque, false);
                transposeGather(rowsTranslucent, colTranslucent, false);
                transposeGather(rowsPartial, colPartial, false);
                if (mixedTranslucent) {
                    transposeGather(rowsFluid, colFluid, false);
                }
                if (anyHidesAll) {
                    transposeGather(rowsHidesAll, colHidesAll, false);
                }
            }
        }
    }

    private void transposeGather(int[] rows, int[] columns, boolean yAxis) {
        int[] m = scratch;
        for (int outer = 0; outer < S; outer++) {
            int any = 0;
            for (int inner = 0; inner < S; inner++) {
                // Y axis: outer = z, inner = y. Z axis: outer = y, inner = z.
                int v = yAxis ? rows[inner * S + outer] : rows[outer * S + inner];
                m[inner] = v;
                any |= v;
            }
            if (any != 0) {
                Bits.transpose32(m, 0);
            }
            for (int x = 0; x < S; x++) {
                int v = any == 0 ? 0 : m[x];
                if (yAxis) {
                    columns[outer * S + x] = v;      // u = z, v = x
                } else {
                    columns[x * S + outer] = v;      // u = x, v = y
                }
            }
        }
    }

    /** Computes the visible faces of one direction; returns false if there are none. */
    private boolean cullFaces(int axis, boolean positive, int[] minusNeighbor, int[] plusNeighbor,
                              int[] minusSolid,
                              int[] plusSolid) {
        boolean yAxis = axis == 1;
        int any = 0;
        for (int u = 0; u < S; u++) {
            int minusRow = minusNeighbor == null ? 0 : minusNeighbor[u];
            int plusRow = plusNeighbor == null ? 0 : plusNeighbor[u];
            int minusSolidRow = minusSolid == null ? 0 : minusSolid[u];
            int plusSolidRow = plusSolid == null ? 0 : plusSolid[u];
            for (int v = 0; v < S; v++) {
                int i = u * S + v;
                int op = colOpaque[i];
                int tr = colTranslucent[i];
                int pa = colPartial[i];
                if ((op | tr | pa) == 0) {
                    faces[i] = 0;
                    continue;
                }
                // Bit k + 1 holds the voxel at depth k; bits 0 and 33 the neighbors.
                long c = (op & 0xFFFFFFFFL) << 1
                        | (minusRow >>> v & 1L)
                        | (plusRow >>> v & 1L) << 33;
                // Neighbor solid bits only enter the translucent test; bits 0
                // and 33 never survive the shift back, so they emit nothing.
                long t = (tr & 0xFFFFFFFFL) << 1
                        | (minusSolidRow >>> v & 1L)
                        | (plusSolidRow >>> v & 1L) << 33;
                // Empty columns read as unknown: they hide horizontal translucent faces only.
                int unknown = !emptyColumnsUnknown || yAxis ? 0 : axis == 0 ? emptyAlongX[v] : emptyAlongZ[u];
                long solid = c | t | (unknown & 0xFFFFFFFFL) << 1;
                // Partial voxels hide only the top face of the voxel below them,
                // and only full opaque voxels hide their faces.
                long p = (pa & 0xFFFFFFFFL) << 1;
                long hidesOpaque = yAxis && positive ? c | p : c;
                long visible;
                if (mixedTranslucent) {
                    // Translucent voxels hide only their own kind inside the section;
                    // neighbor sections' solid bits (0 and 33) hide both kinds.
                    long f = (colFluid[i] & 0xFFFFFFFFL) << 1;
                    long other = t & ~f & 0x1FFFFFFFEL;
                    long hidesFluid = (solid | p) & ~other;
                    // A voxel that hides both kinds (the preview's fluid mask) hides the other kind too.
                    long hidesOther = anyHidesAll ? solid & (~f | (colHidesAll[i] & 0xFFFFFFFFL) << 1) : solid & ~f;
                    visible = positive
                            ? (c & ~(hidesOpaque >>> 1)) | (f & ~(hidesFluid >>> 1)) | (other & ~(hidesOther >>> 1))
                                    | (p & ~(c >>> 1))
                            : (c & ~(c << 1)) | (f & ~(hidesFluid << 1)) | (other & ~(hidesOther << 1))
                                    | (p & ~(c << 1));
                } else {
                    long hidesTranslucent = onlyFluid ? solid | p : solid;
                    visible = positive
                            ? (c & ~(hidesOpaque >>> 1)) | (t & ~(hidesTranslucent >>> 1)) | (p & ~(c >>> 1))
                            : (c & ~(c << 1)) | (t & ~(hidesTranslucent << 1)) | (p & ~(c << 1));
                }
                int f = (int) (visible >>> 1);
                faces[i] = f;
                any |= f;
            }
        }
        return any != 0;
    }

    /** Transposes the face columns into one plane per depth. */
    private void buildPlanes() {
        int[] m = scratch;
        for (int u = 0; u < S; u++) {
            int any = 0;
            for (int v = 0; v < S; v++) {
                int f = faces[u * S + v];
                m[v] = f;
                any |= f;
            }
            if (any != 0) {
                Bits.transpose32(m, 0);
                for (int depth = 0; depth < S; depth++) {
                    planes[depth * S + u] = m[depth];
                }
            } else {
                for (int depth = 0; depth < S; depth++) {
                    planes[depth * S + u] = 0;
                }
            }
        }
    }

    private void mergePlanes(LodSection section, int direction, MeshBuffer out) {
        int axis = direction >> 1;
        for (int depth = 0; depth < S; depth++) {
            int base = depth * S;
            int any = 0;
            for (int u = 0; u < S; u++) {
                any |= planes[base + u];
            }
            if (any == 0) {
                continue;
            }
            splitByMaterial(section, axis, (direction & 1) != 0 ? 1 : -1, depth, base);
            for (int slot = 0; slot < slotCount; slot++) {
                int index = slotIndex[slot];
                int biome = !tintedIndex[index] ? -1 : splitBiomes ? slotBiome[slot] : sectionBiome;
                greedy(slotRows, slot * S, direction, axis, depth, faceMaterial[index], biome,
                        slotLight[slot], out);
            }
        }
    }

    /**
     * Sorts the face bits of one plane into per-palette-index planes (slots);
     * tinted materials get one slot per biome when the section's cells differ.
     */
    private void splitByMaterial(LodSection section, int axis, int depthStep, int depth, int base) {
        slotCount = 0;
        int lastIndex = -1;
        int lastSlot = -1;
        for (int u = 0; u < S; u++) {
            int row = planes[base + u];
            while (row != 0) {
                int v = Integer.numberOfTrailingZeros(row);
                row &= row - 1;
                int x;
                int y;
                int z;
                switch (axis) {
                    case 0 -> {
                        x = depth;
                        y = u;
                        z = v;
                    }
                    case 1 -> {
                        x = v;
                        y = depth;
                        z = u;
                    }
                    default -> {
                        x = u;
                        y = v;
                        z = depth;
                    }
                }
                int index = section.paletteIndex(x, y, z);
                int biome = splitBiomes && tintedIndex[index] ? section.biome(x >> 2, y >> 2, z >> 2) : -1;
                // Voxels kept opaque are full whatever their stored fill.
                boolean full = (rowsOpaque[y * S + z] >>> x & 1) != 0;
                int fillEighths = full ? Quad.FULL_FILL : (section.fill().get(x, y, z) + 2) >> 1;
                int light = light(section, x, y, z, index, axis, depthStep) | fillEighths << 8;
                int slot;
                // By face material: water over kelp merges with the water around it.
                int material = faceMaterial[index];
                if (index == lastIndex && slotBiome[lastSlot] == biome && slotLight[lastSlot] == light) {
                    slot = lastSlot;
                } else {
                    slot = -1;
                    for (int s = 0; s < slotCount; s++) {
                        if (faceMaterial[slotIndex[s]] == material && slotBiome[s] == biome && slotLight[s] == light) {
                            slot = s;
                            break;
                        }
                    }
                    if (slot < 0) {
                        slot = newSlot(index, biome, light);
                    }
                    lastIndex = index;
                    lastSlot = slot;
                }
                slotRows[slot * S + u] |= 1 << v;
            }
        }
    }

    /** Sky light << 4 | block light in front of a face (see the class comment). */
    private int light(LodSection section, int x, int y, int z, int index, int axis, int step) {
        int nx = x;
        int ny = y;
        int nz = z;
        switch (axis) {
            case 0 -> nx += step;
            case 1 -> ny += step;
            default -> nz += step;
        }
        if (nx >= 0 && ny >= 0 && nz >= 0 && nx < S && ny < S && nz < S) {
            int sky = section.skyLight().get(nx, ny, nz);
            if (voxelBlocks > 1 && fluid[section.paletteIndex(nx, ny, nz)] != 0) {
                sky = waterSky(sky, section.fill().get(nx, ny, nz), voxelBlocks, axis * 2 + (step > 0 ? 1 : 0));
            }
            return sky << 4 | section.blockLight().get(nx, ny, nz);
        }
        borderFaces |= 1 << axis * 2 + (step > 0 ? 1 : 0);
        byte[] border = neighborLight == null ? null : neighborLight[axis * 2 + (step > 0 ? 1 : 0)];
        if (border != null) {
            // Same plane layout as borderPlane: U then V of the direction's axes.
            int uv = switch (axis) {
                case 0 -> y * S + z;
                case 1 -> z * S + x;
                default -> x * S + y;
            };
            return border[uv] & 0xFF;
        }
        if (translucent[index] != 0 || partial[index] != 0 || shaped[index] != 0) {
            int sky = axis == 1 && step > 0 && !emptyColumnsUnknown ? 15 : section.skyLight().get(x, y, z);
            return sky << 4 | section.blockLight().get(x, y, z);
        }
        // An opaque side face toward a section without data (not generated yet): the light of
        // the first open voxel above it, as the face would see beside it; full light at the top.
        // Full light everywhere lit sea floors on that border as white bands.
        for (int above = axis == 1 ? S : y + 1; above < S; above++) {
            if (opaque[section.paletteIndex(x, above, z)] == 0) {
                return section.skyLight().get(x, above, z) << 4 | section.blockLight().get(x, above, z);
            }
        }
        return 15 << 4;
    }

    /**
     * Blocks along a voxel of the sections meshed next: {@code 1 << level},
     * stored terrain or noise preview (both keep a water voxel's highest
     * block's light); 1 on the finest level.
     */
    public void setVoxelBlocks(int blocks) {
        voxelBlocks = Math.max(1, blocks);
    }

    /**
     * The sky light a face sees when the voxel in front of it, on a coarse
     * level, is water filled to {@code fill} (sixteenths minus one). A coarse
     * voxel keeps the brightest light of its blocks ({@code MipBuilder}),
     * in water its top block's, while light falls by one per block of water:
     * a sea floor under a 16-block voxel took the light of the water 15
     * blocks above it (white squares along ridges under the sea, on coarse
     * levels only). A face looking up sees the bottom of that water, a side
     * face its middle, a face looking down its top.
     *
     * @param direction the face's direction ({@link Quad#POS_Y} looks up)
     */
    public static int waterSky(int sky, int fill, int voxelBlocks, int direction) {
        int water = Math.max(1, (fill + 1) * voxelBlocks / 16);
        int drop = direction == Quad.POS_Y ? water - 1 : direction == Quad.NEG_Y ? 0 : (water - 1) / 2;
        return Math.max(0, sky - drop);
    }

    /**
     * Bit {@code d} (a direction, {@code axis * 2 + positive}) is set when a
     * face of the last mesh lies on that border: its light came from the
     * neighbor there, or from a guess when that neighbor was missing, so the
     * section must be meshed again when that neighbor is written.
     */
    public int borderFaces() {
        return borderFaces;
    }

    /** Unit quads of the boxes of the shaped voxels (see the class comment). */
    private void meshShaped(LodSection section, MaterialClassifier classifier, int[][] neighborOpaque,
                            MeshBuffer out) {
        for (int row = 0; row < PLANE; row++) {
            int bits = rowsShaped[row];
            int y = row / S;
            int z = row % S;
            while (bits != 0) {
                int x = Integer.numberOfTrailingZeros(bits);
                bits &= bits - 1;
                int index = section.paletteIndex(x, y, z);
                int material = section.paletteEntry(index);
                int biome = !tintedIndex[index] ? -1 : splitBiomes ? section.biome(x >> 2, y >> 2, z >> 2)
                        : sectionBiome;
                int own = section.skyLight().get(x, y, z) << 4 | section.blockLight().get(x, y, z);
                int boxes = Math.min(classifier.boxCount(material), ShapeBoxes.MAX);
                for (int b = 0; b < boxes; b++) {
                    int box = classifier.box(material, b);
                    for (int d = 0; d < Quad.DIRECTIONS; d++) {
                        int light = own;
                        if (ShapeBoxes.touches(box, d)) {
                            if (opaqueNeighbor(x, y, z, d, neighborOpaque)) {
                                continue;
                            }
                            light = light(section, x, y, z, index, Quad.axis(d), Quad.positive(d) ? 1 : -1);
                        }
                        out.add(d, Quad.pack(x, y, z, 1, 1, d, material, biome, light >> 4 & 15, light & 15,
                                b + 1));
                        facesEmitted++;
                    }
                }
            }
        }
    }

    /** The two diagonals of each plant voxel (see the class comment). */
    private void meshPlants(LodSection section, MeshBuffer out) {
        for (int row = 0; row < PLANE; row++) {
            int bits = rowsPlant[row];
            int y = row / S;
            int z = row % S;
            while (bits != 0) {
                int x = Integer.numberOfTrailingZeros(bits);
                bits &= bits - 1;
                int index = section.paletteIndex(x, y, z);
                int material = section.paletteEntry(index);
                int biome = !tintedIndex[index] ? -1 : splitBiomes ? section.biome(x >> 2, y >> 2, z >> 2)
                        : sectionBiome;
                int sky = section.skyLight().get(x, y, z);
                int block = section.blockLight().get(x, y, z);
                out.add(MeshBuffer.PLANTS, Quad.pack(x, y, z, 1, 1, Quad.DIAGONAL_A, material, biome, sky, block,
                        Quad.FULL_FILL));
                out.add(MeshBuffer.PLANTS, Quad.pack(x, y, z, 1, 1, Quad.DIAGONAL_B, material, biome, sky, block,
                        Quad.FULL_FILL));
                facesEmitted += 2;
            }
        }
    }

    /** Whether the voxel next to (x, y, z) across {@code direction} is a full opaque one. */
    private boolean opaqueNeighbor(int x, int y, int z, int direction, int[][] neighborOpaque) {
        int step = Quad.positive(direction) ? 1 : -1;
        int nx = x;
        int ny = y;
        int nz = z;
        switch (Quad.axis(direction)) {
            case 0 -> nx += step;
            case 1 -> ny += step;
            default -> nz += step;
        }
        if (nx >= 0 && ny >= 0 && nz >= 0 && nx < S && ny < S && nz < S) {
            return (rowsOpaque[ny * S + nz] >>> nx & 1) != 0;
        }
        int[] plane = neighborOpaque == null ? null : neighborOpaque[direction];
        if (plane == null) {
            return false;
        }
        // The plane axes of borderPlane: U then V of the direction's axis.
        return switch (Quad.axis(direction)) {
            case 0 -> (plane[y] >>> z & 1) != 0;
            case 1 -> (plane[z] >>> x & 1) != 0;
            default -> (plane[x] >>> y & 1) != 0;
        };
    }

    private int newSlot(int index, int biome, int light) {
        if (slotCount == slotIndex.length) {
            slotIndex = Arrays.copyOf(slotIndex, slotCount * 2);
            slotBiome = Arrays.copyOf(slotBiome, slotCount * 2);
            slotLight = Arrays.copyOf(slotLight, slotCount * 2);
            slotRows = Arrays.copyOf(slotRows, slotCount * 2 * S);
        }
        int slot = slotCount++;
        slotIndex[slot] = index;
        slotBiome[slot] = biome;
        slotLight[slot] = light;
        Arrays.fill(slotRows, slot * S, slot * S + S, 0);
        return slot;
    }

    /** Greedy merge of one 32x32 plane (rows by U, bits by V), consuming it. */
    private void greedy(int[] rows, int off, int direction, int axis, int depth, int material, int biome,
                        int light, MeshBuffer out) {
        for (int u = 0; u < S; u++) {
            int row = rows[off + u];
            while (row != 0) {
                int v = Integer.numberOfTrailingZeros(row);
                int width = Integer.numberOfTrailingZeros(~(row >>> v));
                int runMask = width == 32 ? -1 : ((1 << width) - 1) << v;
                row &= ~runMask;
                int height = 1;
                while (u + height < S && (rows[off + u + height] & runMask) == runMask) {
                    rows[off + u + height] &= ~runMask;
                    height++;
                }
                facesEmitted += (long) width * height;
                long quad = switch (axis) {
                    case 0 -> Quad.pack(depth, u, v, height, width, direction, material, biome, light >> 4 & 15,
                            light & 15, light >> 8);
                    case 1 -> Quad.pack(v, depth, u, height, width, direction, material, biome, light >> 4 & 15,
                            light & 15, light >> 8);
                    default -> Quad.pack(u, v, depth, height, width, direction, material, biome, light >> 4 & 15,
                            light & 15, light >> 8);
                };
                out.add(direction, quad);
            }
        }
    }

    /**
     * Light of the layer of {@code neighbor} that touches a section across
     * {@code direction}, for {@link #mesh(LodSection, MaterialClassifier, IntPredicate, int[][], int[][], byte[][], MeshBuffer)}:
     * 1024 entries {@code u * 32 + v}, each sky light << 4 | block light.
     */
    public static byte[] borderLight(LodSection neighbor, int direction, byte[] out) {
        return borderLight(neighbor, direction, out, null, 1);
    }

    /**
     * {@link #borderLight(LodSection, int, byte[])}, with the light of the
     * neighbor's water voxels as a face in {@code direction} sees it on a
     * coarse level ({@link #waterSky}); {@code classifier} null or
     * {@code voxelBlocks} 1 leaves it as stored.
     */
    public static byte[] borderLight(LodSection neighbor, int direction, byte[] out, MaterialClassifier classifier,
                                     int voxelBlocks) {
        byte[] plane = out != null ? out : new byte[PLANE];
        boolean[] water = null;
        if (classifier != null && voxelBlocks > 1) {
            water = new boolean[neighbor.paletteSize()];
            for (int i = 0; i < water.length; i++) {
                int m = neighbor.paletteEntry(i);
                water[i] = classifier.classOf(m) == MaterialClassifier.TRANSLUCENT && classifier.isFluid(m);
            }
        }
        int axis = direction >> 1;
        int layer = (direction & 1) != 0 ? 0 : S - 1;
        NibbleBricks sky = neighbor.skyLight();
        NibbleBricks block = neighbor.blockLight();
        for (int u = 0; u < S; u++) {
            for (int v = 0; v < S; v++) {
                int x;
                int y;
                int z;
                switch (axis) {
                    case 0 -> {
                        x = layer;
                        y = u;
                        z = v;
                    }
                    case 1 -> {
                        x = v;
                        y = layer;
                        z = u;
                    }
                    default -> {
                        x = u;
                        y = v;
                        z = layer;
                    }
                }
                int s = sky.get(x, y, z);
                if (water != null && water[neighbor.paletteIndex(x, y, z)]) {
                    s = waterSky(s, neighbor.fill().get(x, y, z), voxelBlocks, direction);
                }
                plane[u * S + v] = (byte) (s << 4 | block.get(x, y, z));
            }
        }
        return plane;
    }

    /**
     * Opacity of the layer of {@code neighbor} that touches a section across
     * {@code direction} (the direction from the meshed section to the
     * neighbor), in the layout {@link #mesh} expects: 32 rows by U, bits by V.
     */
    public static int[] borderPlane(LodSection neighbor, int direction, MaterialClassifier classifier, int[] out) {
        return borderPlane(neighbor, direction, classifier, false, out);
    }

    /**
     * Like {@link #borderPlane(LodSection, int, MaterialClassifier, int[])};
     * with {@code solid}, translucent voxels count as well.
     */
    public static int[] borderPlane(LodSection neighbor, int direction, MaterialClassifier classifier, boolean solid,
                                    int[] out) {
        int[] plane = out != null ? out : new int[S];
        Arrays.fill(plane, 0);
        int axis = direction >> 1;
        // The neighbor in the + direction touches with its layer 0, the other with layer 31.
        int layer = (direction & 1) != 0 ? 0 : S - 1;
        for (int u = 0; u < S; u++) {
            int row = 0;
            for (int v = 0; v < S; v++) {
                int material = switch (axis) {
                    case 0 -> neighbor.material(layer, u, v);
                    case 1 -> neighbor.material(v, layer, u);
                    default -> neighbor.material(u, v, layer);
                };
                int c = classifier.classOf(material);
                if (c == MaterialClassifier.OPAQUE || solid && c == MaterialClassifier.TRANSLUCENT) {
                    row |= 1 << v;
                }
            }
            plane[u] = row;
        }
        return plane;
    }
}
