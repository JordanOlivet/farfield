package io.lakio.farfield.core.preview;

import io.lakio.farfield.core.lod.LodSection;

/**
 * Turns the tiles of a dimension under a ceiling into LOD sections of any
 * level (ADR-204), as {@link PreviewVoxels} does for the others.
 *
 * <p>On the finest level a voxel is the block the density gives there. On
 * the others it is solid when two at least of its eight parts are, each read
 * at one block: the real mip rule's two children of eight. A solid voxel
 * under a free one shows the floor's block and stands at the height of its
 * highest solid block; the next {@link PreviewTile#FILLER_DEPTH} blocks are
 * the filler, a voxel over a free one is the ceiling's block, the rest the
 * tile's ground. Free blocks under the sea's level are its fluid.
 *
 * <p>The rock is built whole, unlike the height tiles' skin: a section of
 * rock alone is never asked for ({@link CaveSlices}).
 *
 * <p>Chunks with real data are left empty, without the materials that stand
 * for the real ground on the surface: a cave has no single height to hide
 * behind, and the faces on a section's border are drawn all the same.
 *
 * <p>No sky light. A fluid that gives light, lava, lights the free blocks
 * straight above it, one level less a block; what it throws sideways is left
 * out.
 */
public final class CaveVoxels {

    /** The stored tile to read over a block column, as stored, of any level; null where there is none. */
    @FunctionalInterface
    public interface Source {
        PreviewTile tile(int bx, int bz);
    }

    private static final int S = LodSection.SIZE;
    /** Voxels read above the section: enough of them to tell how deep its top ones lie under a floor. */
    private static final int ABOVE = PreviewTile.FILLER_DEPTH + 1;
    /** Rows of a column: one under the section, its own, those above. */
    private static final int ROWS = 1 + S + ABOVE;

    private final int level;
    private final int s;
    private final int oy;
    /** The tile the rows below were laid for. */
    private CaveTile rowsOf;
    /** Per row: whether the world reaches it, its lower and upper part's height, and where each lies in the layers. */
    private final boolean[] inside = new boolean[ROWS];
    private final int[] partY = new int[ROWS * 2];
    private final int[] partBox = new int[ROWS * 2];
    private final float[] partAt = new float[ROWS * 2];
    /** Per part of the column's base, its density by layer. */
    private final float[][] columns;
    private final boolean[] solid = new boolean[ROWS];

    private CaveVoxels(int level, int oy) {
        this.level = level;
        this.s = 1 << level;
        this.oy = oy;
        this.columns = new float[level == 0 ? 1 : 4][];
    }

    /**
     * The section at level {@code level} and section coordinates (sx, sy,
     * sz), or null when it holds nothing. {@code layerAxis} and {@code
     * layerIndex} as in {@link PreviewVoxels#build}.
     */
    public static LodSection build(int level, int sx, int sy, int sz, Source source, PreviewVoxels.Mask mask, int air,
                                   int layerAxis, int layerIndex) {
        int s = 1 << level;
        CaveVoxels build = new CaveVoxels(level, sy * S * s);
        LodSection section = null;
        for (int k = 0; k < S; k++) {
            if (layerAxis == 2 && k != layerIndex) {
                continue;
            }
            for (int i = 0; i < S; i++) {
                if (layerAxis == 0 && i != layerIndex) {
                    continue;
                }
                int bx = (sx * S + i) * s;
                int bz = (sz * S + k) * s;
                if (mask != null && mask.real(bx >> 4, bz >> 4)) {
                    continue;
                }
                PreviewTile tile = source.tile(bx, bz);
                if (tile != null && tile.cave() != null) {
                    section = build.column(section, air, i, k, bx, bz, tile, layerAxis == 1 ? layerIndex : -1);
                }
            }
        }
        if (section != null) {
            biomes(section, level, sx, sy, sz, source);
        }
        return section;
    }

    private LodSection column(LodSection section, int air, int i, int k, int bx, int bz, PreviewTile tile, int onlyY) {
        CaveTile cave = tile.cave();
        layRows(cave);
        int size = PreviewTile.BLOCKS << tile.level();
        int spacing = PreviewTile.GRID << tile.level();
        int x = Math.floorMod(bx, size);
        int z = Math.floorMod(bz, size);
        for (int c = 0; c < columns.length; c++) {
            if (columns[c] == null || columns[c].length != cave.layers()) {
                columns[c] = new float[cave.layers()];
            }
            cave.column(tile.level(), partX(x, c), partZ(z, c), columns[c]);
        }
        for (int row = 0; row < ROWS; row++) {
            solid[row] = solid(row);
        }
        int water = tile.water();
        int sea = water >= 0 ? tile.seaLevel() : Integer.MIN_VALUE;
        // From the top down: how many blocks of rock stand over each voxel, from the floor above it.
        int depth = 0;
        for (int row = ROWS - 1; row >= 1; row--) {
            int vy = row - 1;
            if (!solid[row]) {
                depth = 0;
            }
            boolean floor = solid[row] && depth == 0 && row < ROWS - 1;
            if (vy < S && (onlyY < 0 || vy == onlyY)) {
                int bottom = oy + vy * s;
                int material = air;
                int blocks = s;
                if (solid[row]) {
                    int part = topPart(row);
                    int cx = partX(x, part >> 1) / spacing;
                    int cz = partZ(z, part >> 1) / spacing;
                    int box = partBox[row * 2 + (part & 1)];
                    if (floor) {
                        int height = height(cave, row, bottom);
                        blocks = height - bottom;
                        material = blocks < s && height < sea && bottom + s >= sea && solid[row - 1]
                                ? water : floorBlock(tile, cx, cz, box);
                        blocks = material == water ? sea - bottom : blocks;
                    } else if (depth <= PreviewTile.FILLER_DEPTH && solid[row - 1]) {
                        material = fillerBlock(tile, cx, cz, box);
                    } else {
                        material = solid[row - 1] ? tile.below() : ceilingBlock(tile, cx, cz, box);
                    }
                } else if (bottom < sea && inside[row]) {
                    material = water;
                    blocks = Math.min(s, sea - bottom);
                }
                if (material != air) {
                    if (section == null) {
                        section = new LodSection(air);
                        section.skyLight().fill(0);
                    }
                    section.set(i, vy, k, material);
                    if (level > 0) {
                        section.fill().set(i, vy, k, Math.max(0, Math.min(15, (blocks * 16 + s - 1) / s - 1)));
                    }
                }
            }
            if (solid[row]) {
                depth += s;
            }
        }
        if (section != null && sea != Integer.MIN_VALUE) {
            light(section, i, k, sea, onlyY);
        }
        return section;
    }

    /** Lays the rows over a tile's layers: once a build, but where a finer and a coarser tile meet. */
    private void layRows(CaveTile cave) {
        if (rowsOf == cave) {
            return;
        }
        rowsOf = cave;
        for (int row = 0; row < ROWS; row++) {
            int bottom = oy + (row - 1) * s;
            int from = Math.max(bottom, cave.bottom());
            int to = Math.min(bottom + s, cave.top());
            inside[row] = from < to;
            if (!inside[row]) {
                // Nothing under the world is ever seen: rock, so the lowest voxel is no ceiling.
                solid[row] = bottom < cave.bottom();
                continue;
            }
            for (int part = 0; part < 2; part++) {
                int y = from + (to - from) * (1 + 2 * part) / 4;
                int box = cave.box(y);
                partY[row * 2 + part] = y;
                partBox[row * 2 + part] = box;
                partAt[row * 2 + part] = (float) (y - cave.layer(box)) / (cave.layer(box + 1) - cave.layer(box));
            }
        }
    }

    private int partX(int x, int c) {
        return x + (s * (1 + 2 * (c & 1)) >> 2);
    }

    private int partZ(int z, int c) {
        return z + (s * (1 + 2 * (c >> 1)) >> 2);
    }

    private boolean solidPart(int c, int rowPart) {
        float[] column = columns[c];
        int box = partBox[rowPart];
        return column[box] + partAt[rowPart] * (column[box + 1] - column[box]) > 0;
    }

    private boolean solid(int row) {
        if (!inside[row]) {
            return solid[row];
        }
        if (level == 0) {
            return solidPart(0, row * 2);
        }
        int count = 0;
        for (int c = 0; c < columns.length; c++) {
            count += solidPart(c, row * 2) ? 1 : 0;
            count += solidPart(c, row * 2 + 1) ? 1 : 0;
        }
        return count >= 2;
    }

    /** The part a solid voxel's blocks are read at: its highest solid one, {@code column * 2 + upper}. */
    private int topPart(int row) {
        for (int upper = level == 0 ? 0 : 1; upper >= 0; upper--) {
            for (int c = 0; c < columns.length; c++) {
                if (solidPart(c, row * 2 + upper)) {
                    return c * 2 + upper;
                }
            }
        }
        return 0; // under the world
    }

    /** The first free block over the ground of a floor's voxel: its highest column's. */
    private int height(CaveTile cave, int row, int bottom) {
        if (level == 0) {
            return bottom + 1;
        }
        int to = Math.min(bottom + s, cave.top());
        int step = Math.max(1, s / 16); // a sixteenth of the voxel is what it can show
        int highest = bottom + 1;
        for (int c = 0; c < columns.length; c++) {
            int part = solidPart(c, row * 2 + 1) ? 1 : 0;
            if (part == 0 && !solidPart(c, row * 2)) {
                continue;
            }
            int y = partY[row * 2 + part] + step;
            while (y < to && solidAt(cave, columns[c], y)) {
                y += step;
            }
            highest = Math.max(highest, Math.min(y, to));
        }
        return highest;
    }

    private static boolean solidAt(CaveTile cave, float[] column, int y) {
        int box = cave.box(y);
        int from = cave.layer(box);
        return column[box] + (column[box + 1] - column[box]) * (y - from) / (cave.layer(box + 1) - from) > 0;
    }

    private static int floorBlock(PreviewTile tile, int cx, int cz, int box) {
        CaveTile.Ground ground = tile.cave().groundFrom(cx, cz, box, 1);
        return ground == null ? tile.below() : ground.floor();
    }

    private static int fillerBlock(PreviewTile tile, int cx, int cz, int box) {
        CaveTile.Ground ground = tile.cave().groundFrom(cx, cz, box, 1);
        return ground == null ? tile.below() : ground.filler();
    }

    private static int ceilingBlock(PreviewTile tile, int cx, int cz, int box) {
        CaveTile.Ground ground = tile.cave().groundFrom(cx, cz, box, -1);
        return ground == null ? tile.below() : ground.ceiling();
    }

    /**
     * Lights the column's free voxels from its fluid: full in it, one level
     * less a block above it, up to the first rock.
     */
    private void light(LodSection section, int i, int k, int sea, int onlyY) {
        int light = rowsOf.fluidLight;
        if (light == 0 || oy >= sea + light || solidAt(rowsOf, columns[0], sea - 1)) {
            return;
        }
        int lit = sea; // the first block the light does not reach
        while (lit < sea + light - 1 && !(lit < rowsOf.top() && solidAt(rowsOf, columns[0], lit))) {
            lit++;
        }
        for (int vy = 0; vy < S; vy++) {
            int bottom = oy + vy * s;
            if (bottom >= lit) {
                break;
            }
            if (!solid[vy + 1] && inside[vy + 1] && (onlyY < 0 || vy == onlyY)) {
                section.blockLight().set(i, vy, k, light - Math.max(0, bottom - (sea - 1)));
            }
        }
    }

    private static void biomes(LodSection section, int level, int sx, int sy, int sz, Source source) {
        int cells = LodSection.BIOME_CELLS_PER_AXIS;
        int s = 1 << level;
        int voxels = S / cells;
        for (int cz = 0; cz < cells; cz++) {
            for (int cx = 0; cx < cells; cx++) {
                int bx = (sx * S + cx * voxels + voxels / 2) * s;
                int bz = (sz * S + cz * voxels + voxels / 2) * s;
                PreviewTile tile = source.tile(bx, bz);
                if (tile == null || tile.cave() == null) {
                    continue;
                }
                int size = PreviewTile.BLOCKS << tile.level();
                int chunk = size / PreviewTile.CHUNKS;
                for (int cy = 0; cy < cells; cy++) {
                    section.setBiome(cx, cy, cz, tile.cave().biome(Math.floorMod(bx, size) / chunk,
                            Math.floorMod(bz, size) / chunk, (sy * S + cy * voxels + voxels / 2) * s));
                }
            }
        }
    }
}
