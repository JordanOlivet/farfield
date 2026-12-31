package io.lakio.farfield.core.preview;

import io.lakio.farfield.core.lod.LodSection;

/**
 * The voxel columns of a preview section, read from its tiles: the height
 * each stands at, the underside of floating ground (ADR-159, ADR-180), the
 * lakes the features dug (ADR-118), and the arrays a build keeps them in.
 */
final class PreviewColumns {

    private static final int S = LodSection.SIZE;
    private static final int NONE = Integer.MIN_VALUE;

    private PreviewColumns() {
    }

    /** Per thread, the arrays of a build's columns; a nested build takes new ones. */
    static final class Scratch {
        private static final int N = (S + 2) * (S + 2);
        private static final ThreadLocal<Scratch> MINE = ThreadLocal.withInitial(Scratch::new);
        final int[] h = new int[N];
        final int[] low = new int[N];
        /** Per column, the underside of floating ground (ADR-159); NONE where it goes down solid. */
        final int[] under = new int[N];
        final int[] cells = new int[N];
        final boolean[] real = new boolean[N];
        final int[] ground = new int[N];
        final int[] fluid = new int[N];
        final int[] lake = new int[N];
        final int[] lakeTop = new int[N];
        final boolean[] dug = new boolean[N];
        final int[] seas = new int[S * S];
        private boolean taken;
        private boolean shared;
        /**
         * The columns of this thread's last whole build (all 34 x 34 of its
         * grid: a section, or its layer along Y), and where: a layer along Y
         * at the same place reads the same columns, whatever its height. The
         * neighbors' layers of a mesh job follow its section's build on the
         * same thread, so they read the tiles as that build did.
         */
        private Kept kept;

        private static final class Kept {
            final int[] h = new int[N];
            final int[] low = new int[N];
            final int[] under = new int[N];
            final int[] cells = new int[N];
            final boolean[] real = new boolean[N];
            final int[] ground = new int[N];
            final int[] fluid = new int[N];
            final int[] lake = new int[N];
            final int[] lakeTop = new int[N];
            final boolean[] dug = new boolean[N];
            int level;
            int ox;
            int oz;
            boolean far;
            boolean masked;
            boolean valid;
        }

        /** Whether the columns kept are those of a build at this place; copied into the arrays if so. */
        boolean reuse(int level, int ox, int oz, boolean far, PreviewVoxels.Mask mask) {
            Kept k = kept;
            // The mask is made per build (the same world's): only whether there is one is compared.
            if (!shared || k == null || !k.valid || k.level != level || k.ox != ox || k.oz != oz || k.far != far
                    || k.masked != (mask != null)) {
                return false;
            }
            System.arraycopy(k.h, 0, h, 0, N);
            System.arraycopy(k.low, 0, low, 0, N);
            System.arraycopy(k.under, 0, under, 0, N);
            System.arraycopy(k.cells, 0, cells, 0, N);
            System.arraycopy(k.real, 0, real, 0, N);
            System.arraycopy(k.ground, 0, ground, 0, N);
            System.arraycopy(k.fluid, 0, fluid, 0, N);
            System.arraycopy(k.lake, 0, lake, 0, N);
            System.arraycopy(k.lakeTop, 0, lakeTop, 0, N);
            System.arraycopy(k.dug, 0, dug, 0, N);
            return true;
        }

        /** Keeps the columns of a whole build at this place, or forgets the kept ones. */
        void keep(boolean whole, int level, int ox, int oz, boolean far, PreviewVoxels.Mask mask) {
            if (!shared) {
                return;
            }
            if (!whole) {
                return; // a layer along X or Z fills only its own rows: the kept columns stay
            }
            Kept k = kept;
            if (k == null) {
                k = new Kept();
                kept = k;
            }
            System.arraycopy(h, 0, k.h, 0, N);
            System.arraycopy(low, 0, k.low, 0, N);
            System.arraycopy(under, 0, k.under, 0, N);
            System.arraycopy(cells, 0, k.cells, 0, N);
            System.arraycopy(real, 0, k.real, 0, N);
            System.arraycopy(ground, 0, k.ground, 0, N);
            System.arraycopy(fluid, 0, k.fluid, 0, N);
            System.arraycopy(lake, 0, k.lake, 0, N);
            System.arraycopy(lakeTop, 0, k.lakeTop, 0, N);
            System.arraycopy(dug, 0, k.dug, 0, N);
            k.level = level;
            k.ox = ox;
            k.oz = oz;
            k.far = far;
            k.masked = mask != null;
            k.valid = true;
        }

        static Scratch take() {
            Scratch t = MINE.get();
            Scratch s = t.taken ? new Scratch() : t;
            s.taken = true;
            s.shared = s == t;
            java.util.Arrays.fill(s.h, 0);
            java.util.Arrays.fill(s.low, 0);
            java.util.Arrays.fill(s.cells, 0);
            java.util.Arrays.fill(s.real, false);
            java.util.Arrays.fill(s.ground, 0);
            java.util.Arrays.fill(s.fluid, 0);
            java.util.Arrays.fill(s.lake, -1); // per column, a dug lake's fluid (ADR-118); -1 for none
            java.util.Arrays.fill(s.lakeTop, 0);
            java.util.Arrays.fill(s.dug, false);
            return s;
        }

        void give() {
            if (shared) {
                taken = false;
            }
        }
    }

    /**
     * Applies the lakes the features dug (ADR-118) to column {@code c}. On
     * the finest level the column's ground goes down to the lake's bottom
     * (its neighbors then reach down beside it, the lake's banks) and the
     * fluid fills it from there. On coarser levels, where the fluid covers
     * half the footprint's columns or more (read on a 4 x 4 grid of them),
     * the top voxel shows it, as the real mip rule's view from above; the
     * column keeps its height. Returns whether the finest level lowered it.
     */
    static boolean dig(PreviewVoxels.Tiles tiles, int bx, int bz, int s, int c, int[] h, int[] low, int[] lake, int[] lakeTop,
                            int[] pit) {
        if (s == 1) {
            if (!pitAt(tiles, bx, bz, pit)) {
                return false;
            }
            int surface = h[c];
            int bottom = Math.min(pit[0], surface);
            int top = Math.min(pit[1], surface);
            h[c] = bottom;
            low[c] = Math.min(low[c], bottom);
            if (pit[2] >= 0 && top > bottom) {
                lake[c] = pit[2];
                lakeTop[c] = top;
            }
            return true;
        }
        if (!pitsNear(tiles, bx, bz, s)) {
            return false;
        }
        // Four by four columns at most: enough to tell half the footprint, at 16 reads.
        int step = Math.max(1, s / 4);
        int covered = 0;
        int samples = 0;
        int material = -1;
        for (int dz = step / 2; dz < s; dz += step) {
            for (int dx = step / 2; dx < s; dx += step) {
                samples++;
                if (pitAt(tiles, bx + dx, bz + dz, pit) && pit[2] >= 0 && pit[1] > pit[0]) {
                    covered++;
                    material = pit[2];
                }
            }
        }
        if (covered * 2 >= samples) {
            lake[c] = material;
        }
        return false;
    }

    /** Whether any tile whose features may reach the s-block footprint at (bx, bz) dug a column. */
    private static boolean pitsNear(PreviewVoxels.Tiles tiles, int bx, int bz, int s) {
        int m = PreviewTile.FEATURE_MARGIN;
        for (int tz = Math.floorDiv(bz - m, PreviewTile.BLOCKS); tz <= Math.floorDiv(bz + s - 1 + m, PreviewTile.BLOCKS); tz++) {
            for (int tx = Math.floorDiv(bx - m, PreviewTile.BLOCKS); tx <= Math.floorDiv(bx + s - 1 + m, PreviewTile.BLOCKS); tx++) {
                PreviewTile tile = tiles.tile(tx, tz);
                if (tile != null && tile.pits().length > 0) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * The dug column at block (bx, bz), from its own tile or, within the
     * features' margin of a tile edge, from the tile beside whose features
     * reached it: {@code pit} receives its bottom, fluid top and fluid
     * material. False where nothing was dug.
     */
    static boolean pitAt(PreviewVoxels.Tiles tiles, int bx, int bz, int[] pit) {
        int m = PreviewTile.FEATURE_MARGIN;
        int b = PreviewTile.BLOCKS;
        for (int tz = Math.floorDiv(bz - m, b); tz <= Math.floorDiv(bz + m, b); tz++) {
            for (int tx = Math.floorDiv(bx - m, b); tx <= Math.floorDiv(bx + m, b); tx++) {
                PreviewTile tile = tiles.tile(tx, tz);
                if (tile == null || tile.pits().length == 0) {
                    continue;
                }
                int i = tile.pit(bx - tx * b, bz - tz * b);
                if (i >= 0) {
                    int[] pits = tile.pits();
                    pit[0] = pits[i + 1];
                    pit[1] = pits[i + 2];
                    pit[2] = pits[i + 3];
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * The surface a voxel column stands at: below 4 blocks, the highest
     * interpolated block of its footprint; from 4 blocks, the highest sample
     * on or inside its footprint. {@link #NONE} without a tile. {@code cell}
     * receives the tile cell of that highest point, {@code z * CELLS + x},
     * then the lowest point of the footprint.
     */
    static int columnHeight(TileCache cache, int bx, int bz, int s, int[] cell) {
        PreviewTile tile = cache.tile(Math.floorDiv(bx, PreviewTile.BLOCKS), Math.floorDiv(bz, PreviewTile.BLOCKS));
        if (cell.length > 2) {
            cell[2] = NONE;
        }
        if (tile == null) {
            cell[1] = NONE;
            return NONE;
        }
        int lowest = Integer.MAX_VALUE;
        // The lowest underside of the footprint's floating ground (ADR-159); samples without ground (the void
        // around islands) count for nothing, and a column of them only holds nothing. Any sample going down
        // solid makes the column go down solid. Of two layers, an island over another, the column is the
        // higher one's alone (ADR-180): bestUnder is the underside of the highest point.
        boolean floats = tile.hasUndersides();
        boolean solidDown = !floats;
        int under = Integer.MAX_VALUE;
        int bestUnder = Integer.MAX_VALUE;
        // A tile as stored covers 512 << level blocks with the same samples (a far section's, E.3b; a view: level 0).
        int t = tile.level();
        int lx = Math.floorMod(bx, PreviewTile.BLOCKS << t) >> t;
        int lz = Math.floorMod(bz, PreviewTile.BLOCKS << t) >> t;
        s = Math.max(1, s >> t);
        int best = NONE;
        int last = PreviewTile.CELLS - 1;
        if (s < PreviewTile.GRID) {
            for (int dz = 0; dz < s; dz++) {
                for (int dx = 0; dx < s; dx++) {
                    int v = tile.height(lx + dx, lz + dz);
                    int u = PreviewTile.SOLID_DOWN;
                    if (floats) {
                        u = tile.blockUnderside(lx + dx, lz + dz);
                        if (u == PreviewTile.SOLID_DOWN) {
                            solidDown = true;
                        } else if (u >= v) {
                            continue;
                        } else {
                            under = Math.min(under, u);
                        }
                    }
                    lowest = Math.min(lowest, v);
                    if (v > best) {
                        best = v;
                        bestUnder = u;
                        cell[0] = (lz + dz) / PreviewTile.GRID * PreviewTile.CELLS + (lx + dx) / PreviewTile.GRID;
                    }
                }
            }
            if (floats && !solidDown && under < bestUnder) {
                // Ground lower than the highest point's own: of its layer, or of an island under it.
                int gap = tile.layerGap();
                under = bestUnder;
                for (boolean grown = true; grown;) {
                    grown = false;
                    for (int dz = 0; dz < s; dz++) {
                        for (int dx = 0; dx < s; dx++) {
                            int u = tile.blockUnderside(lx + dx, lz + dz);
                            if (u < under && u < tile.height(lx + dx, lz + dz)
                                    && tile.height(lx + dx, lz + dz) >= under - gap) {
                                under = u;
                                grown = true;
                            }
                        }
                    }
                }
            }
        } else {
            for (int k = lz / PreviewTile.GRID; k <= (lz + s) / PreviewTile.GRID; k++) {
                for (int i = lx / PreviewTile.GRID; i <= (lx + s) / PreviewTile.GRID; i++) {
                    int v = tile.sample(i, k);
                    int u = PreviewTile.SOLID_DOWN;
                    if (floats) {
                        u = tile.underside(i, k);
                        if (u == PreviewTile.SOLID_DOWN) {
                            solidDown = true;
                        } else if (u >= v) {
                            continue;
                        } else {
                            under = Math.min(under, u);
                        }
                    }
                    lowest = Math.min(lowest, v);
                    if (v > best) {
                        best = v;
                        bestUnder = u;
                        // A sample on the far edge belongs to the next tile's cell: keep the last one.
                        cell[0] = Math.min(k, last) * PreviewTile.CELLS + Math.min(i, last);
                    }
                }
            }
            if (floats && !solidDown && under < bestUnder) {
                // As above, on the samples themselves.
                int gap = tile.layerGap();
                under = bestUnder;
                for (boolean grown = true; grown;) {
                    grown = false;
                    for (int k = lz / PreviewTile.GRID; k <= (lz + s) / PreviewTile.GRID; k++) {
                        for (int i = lx / PreviewTile.GRID; i <= (lx + s) / PreviewTile.GRID; i++) {
                            int u = tile.underside(i, k);
                            if (u < under && u < tile.sample(i, k) && tile.sample(i, k) >= under - gap) {
                                under = u;
                                grown = true;
                            }
                        }
                    }
                }
            }
        }
        cell[1] = best == NONE ? NONE : lowest;
        if (cell.length > 2 && !solidDown && under != Integer.MAX_VALUE) {
            cell[2] = under;
        }
        return best;
    }

    /**
     * The tiles of a block area, each looked up from the source once, on
     * first use (ADR-118: a section reads its lakes per column, and the
     * client's store takes a shared lock on every read). PreviewVoxels.Tiles outside the
     * area go to the source.
     */
    static final class NearTiles implements PreviewVoxels.Tiles {
        private final PreviewVoxels.Tiles tiles;
        private final int minX;
        private final int minZ;
        private final int width;
        private final int depth;
        private final PreviewTile[] near;
        private final boolean[] read;

        NearTiles(PreviewVoxels.Tiles tiles, int minBlockX, int minBlockZ, int maxBlockX, int maxBlockZ) {
            this.tiles = tiles;
            minX = Math.floorDiv(minBlockX, PreviewTile.BLOCKS);
            minZ = Math.floorDiv(minBlockZ, PreviewTile.BLOCKS);
            width = Math.floorDiv(maxBlockX, PreviewTile.BLOCKS) - minX + 1;
            depth = Math.floorDiv(maxBlockZ, PreviewTile.BLOCKS) - minZ + 1;
            near = new PreviewTile[width * depth];
            read = new boolean[width * depth];
        }

        @Override
        public PreviewTile tile(int tileX, int tileZ) {
            int x = tileX - minX;
            int z = tileZ - minZ;
            if (x < 0 || z < 0 || x >= width || z >= depth) {
                return tiles.tile(tileX, tileZ);
            }
            int i = z * width + x;
            if (!read[i]) {
                near[i] = tiles.tile(tileX, tileZ);
                read[i] = true;
            }
            return near[i];
        }
    }

    /** Remembers the last tile asked for: columns come in runs over one tile. */
    static final class TileCache {
        private final PreviewVoxels.Tiles tiles;
        private int lastX = Integer.MIN_VALUE;
        private int lastZ;
        private PreviewTile last;

        TileCache(PreviewVoxels.Tiles tiles) {
            this.tiles = tiles;
        }

        PreviewTile tile(int x, int z) {
            if (x != lastX || z != lastZ) {
                lastX = x;
                lastZ = z;
                last = tiles.tile(x, z);
            }
            return last;
        }
    }
}
