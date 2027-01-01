package io.lakio.farfield.client.render;

import io.lakio.farfield.core.LodKey;
import io.lakio.farfield.core.lod.LodSection;
import io.lakio.farfield.core.mesh.MaterialClassifier;
import io.lakio.farfield.core.preview.CaveSlices;
import io.lakio.farfield.core.preview.PreviewStore;
import io.lakio.farfield.core.preview.PreviewTile;
import io.lakio.farfield.core.preview.RealGround;
import io.lakio.farfield.core.world.LodWorld;

import java.io.IOException;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongFunction;

/**
 * Reads from the stored sections which chunks of a preview tile have real
 * data, with their ground and fluid top: from level 4, and from level 0 for
 * the chunks level 4 does not show yet. {@link PreviewMasks} says when, and
 * which mask is in use.
 */
final class MaskReader {

    private static final int TILE_LEVEL = PreviewLayer.TILE_LEVEL;
    /** Mask layout: 32 rows of real-chunk bits (z, bit x), then per chunk (z * 32 + x) the ground, then the fluid top. */
    static final int GROUND = PreviewTile.CHUNKS;
    static final int FLUID = GROUND + PreviewTile.CHUNKS * PreviewTile.CHUNKS;
    private static final int MASK_INTS = FLUID + PreviewTile.CHUNKS * PreviewTile.CHUNKS;
    /** A mask with no real chunk, shared by the tiles without real data (most of them, far away); never written. */
    private static final int[] EMPTY_MASK = emptyMask();

    /** The mask in use of a tile (its key), null while it has none. */
    private final LongFunction<int[]> inUse;
    /**
     * Per chunk, {@link RealGround#lowest} with the count of real writes over
     * the chunk it was read at, and the epoch of these maps: a tile's mask is
     * read again whenever real data changes in it, and each chunk on its
     * border with the preview was scanned again (about 23 times in 10 s at a
     * generation front, 2026-11-16).
     */
    private final Map<Long, long[]> realGrounds = new ConcurrentHashMap<>();
    /** Per chunk, the real sections of levels under {@link #TILE_LEVEL} written over it. */
    private final Map<Long, Integer> realGroundWrites = new ConcurrentHashMap<>();
    private final java.util.concurrent.atomic.AtomicLong realGroundEpoch = new java.util.concurrent.atomic.AtomicLong();
    /**
     * Per tile, the chunks the real level 0 shows before level 4 does, with
     * their ground and fluid top (the mask's layout, ints at MIN_VALUE for
     * none): level 4 is built after level 0, so the preview stayed drawn
     * over new real chunks until it came (ADR-089). Merged into the masks
     * read; dropped chunk by chunk once level 4 has them. Lock: the array.
     */
    private final Map<Long, int[]> fineMasks = new ConcurrentHashMap<>();
    /** Chunks a level-0 read left to level 4 for want of their top, since the last report. */
    private final java.util.concurrent.atomic.AtomicLong fineShort = new java.util.concurrent.atomic.AtomicLong();
    private volatile int minY;
    private volatile int maxY;

    MaskReader(LongFunction<int[]> inUse) {
        this.inUse = inUse;
    }

    /** The world's heights; the grounds read within others are dropped. */
    void heights(int levelMinY, int levelMaxY) {
        boolean heights = minY != levelMinY || maxY != levelMaxY;
        minY = levelMinY;
        maxY = levelMaxY;
        if (heights) {
            // Read within the old heights; after them, so a ground read in the new epoch uses the new ones.
            forgetRealGrounds();
        }
    }

    /** Another world: everything read is dropped. */
    void clear() {
        forgetRealGrounds();
        fineMasks.clear();
    }

    /** A real section of a level {@link RealGround} reads was written: its chunks are read again. */
    void written(long key) {
        int span = 2 << LodKey.level(key);
        int cx0 = LodKey.x(key) * span;
        int cz0 = LodKey.z(key) * span;
        for (int dz = 0; dz < span; dz++) {
            for (int dx = 0; dx < span; dx++) {
                realGroundWrites.merge(chunkKey(cx0 + dx, cz0 + dz), 1, Integer::sum);
            }
        }
    }

    /**
     * The four chunks of a level-0 section column, from all its sections:
     * real where any voxel is, their ground the lowest column top of solid
     * voxels (preview columns beside go down to it), their fluid top the
     * highest translucent top above the ground. Into {@link #fineMasks}.
     */
    void readFine(LodWorld w, int sx, int sz, long tile) throws IOException {
        CaveSlices caves = caves(w, tile);
        if (caves != null) {
            readFineCaves(w, sx, sz, tile, caves);
            return;
        }
        int n = LodSection.SIZE;
        int[] ground = new int[n * n];
        int[] fluid = new int[n * n];
        Arrays.fill(ground, Integer.MIN_VALUE);
        Arrays.fill(fluid, Integer.MIN_VALUE);
        int air = w.air();
        MaterialClassifier classes = w.materials();
        for (int y = Math.floorDiv(maxY - 1, n); y >= Math.floorDiv(minY, n); y--) {
            long key = LodKey.pack(0, sx, y, sz);
            LodSection real = w.exists(key) ? w.read(key) : null;
            if (real == null) {
                continue;
            }
            for (int z = 0; z < n; z++) {
                for (int x = 0; x < n; x++) {
                    int c = z * n + x;
                    if (ground[c] != Integer.MIN_VALUE) {
                        continue;
                    }
                    for (int cy = n - 1; cy >= 0; cy--) {
                        int material = real.material(x, cy, z);
                        if (material == air) {
                            continue;
                        }
                        int top = y * n + cy + 1;
                        if (classes.classOf(material) == MaterialClassifier.TRANSLUCENT) {
                            if (fluid[c] == Integer.MIN_VALUE) {
                                fluid[c] = top;
                            }
                        } else {
                            ground[c] = top;
                            break;
                        }
                    }
                }
            }
        }
        PreviewTile previewTile = w.preview().read(PreviewStore.tileX(tile), PreviewStore.tileZ(tile));
        int[] fine = fineMask(tile);
        for (int q = 0; q < 4; q++) {
            int qx = (q & 1) * 16;
            int qz = (q >> 1) * 16;
            boolean any = false;
            boolean floorless = false;
            int low = Integer.MAX_VALUE;
            int high = Integer.MIN_VALUE;
            for (int z = qz; z < qz + 16; z++) {
                for (int x = qx; x < qx + 16; x++) {
                    int c = z * n + x;
                    if (ground[c] != Integer.MIN_VALUE) {
                        any = true;
                        low = Math.min(low, ground[c]);
                    }
                    if (fluid[c] != Integer.MIN_VALUE) {
                        any = true;
                        high = Math.max(high, fluid[c]);
                        // Water with nothing under it in the store: its floor's section is not here yet.
                        floorless |= ground[c] == Integer.MIN_VALUE;
                    }
                }
            }
            if (!any) {
                continue;
            }
            int g = low == Integer.MAX_VALUE ? minY : low;
            int cx = Math.floorMod(sx * 2 + (q & 1), PreviewTile.CHUNKS);
            int cz = Math.floorMod(sz * 2 + (q >> 1), PreviewTile.CHUNKS);
            int c = cz * PreviewTile.CHUNKS + cx;
            // Only a column that reaches the surface the preview expects there: its sections come one
            // by one, and the sea floor alone hid the preview over a sea without its top (dark pits
            // with straight walls, ADR-090). Short of it, level 4 shows the chunk real later.
            int realTop = Math.max(high, maxGround(ground, qx, qz));
            if (floorless || previewTile != null && realTop < expectedTop(previewTile, cx * 16, cz * 16) - SURFACE_SLACK) {
                fineShort.incrementAndGet();
                continue;
            }
            synchronized (fine) {
                fine[cz] |= 1 << cx;
                fine[GROUND + c] = g;
                fine[FLUID + c] = Math.max(g, high);
            }
        }
    }

    private int[] fineMask(long tile) {
        return fineMasks.computeIfAbsent(tile, t -> emptyMask());
    }

    /** The caves of a preview tile, null for one of heights or none. */
    private static CaveSlices caves(LodWorld w, long tile) {
        PreviewTile.Summary summary = !w.preview().holdsCaves() ? null
                : w.preview().summary(PreviewStore.tileX(tile), PreviewStore.tileZ(tile));
        return summary == null ? null : summary.caves();
    }

    /**
     * As {@link #readFine} under a ceiling: a chunk counts as whole once
     * every section its tile has a surface in holds one of its blocks. The
     * sections come one by one, and a cave without its floor would be a hole.
     */
    private void readFineCaves(LodWorld w, int sx, int sz, long tile, CaveSlices caves) throws IOException {
        int n = LodSection.SIZE;
        int whole = 0xF;
        int any = 0;
        for (int y = Math.floorDiv(minY, n); y <= Math.floorDiv(maxY - 1, n); y++) {
            long key = LodKey.pack(0, sx, y, sz);
            LodSection real = w.exists(key) ? w.read(key) : null;
            int held = real == null ? 0 : quartersHeld(real, w.air());
            any |= held;
            for (int q = 0; q < 4; q++) {
                int cx = Math.floorMod(sx * 2 + (q & 1), PreviewTile.CHUNKS);
                int cz = Math.floorMod(sz * 2 + (q >> 1), PreviewTile.CHUNKS);
                if ((held >> q & 1) == 0 && caves.surface(cx, cz, y * n, y * n + n)) {
                    whole &= ~(1 << q);
                }
            }
        }
        fineShort.addAndGet(Integer.bitCount(any & ~whole));
        whole &= any;
        if (whole == 0) {
            return;
        }
        int[] fine = fineMask(tile);
        synchronized (fine) {
            for (int q = 0; q < 4; q++) {
                if ((whole >> q & 1) != 0) {
                    int cx = Math.floorMod(sx * 2 + (q & 1), PreviewTile.CHUNKS);
                    int cz = Math.floorMod(sz * 2 + (q >> 1), PreviewTile.CHUNKS);
                    fine[cz] |= 1 << cx;
                    fine[GROUND + cz * PreviewTile.CHUNKS + cx] = minY;
                    fine[FLUID + cz * PreviewTile.CHUNKS + cx] = minY;
                }
            }
        }
    }

    /** The chunks of a level-0 section (x, then z) that hold a block. */
    private static int quartersHeld(LodSection section, int air) {
        int held = 0;
        for (int y = 0; y < LodSection.SIZE && held != 0xF; y++) {
            for (int z = 0; z < LodSection.SIZE; z++) {
                for (int x = 0; x < LodSection.SIZE; x++) {
                    if (section.material(x, y, z) != air) {
                        held |= 1 << ((z >> 4) * 2 + (x >> 4));
                    }
                }
            }
        }
        return held;
    }

    /** Blocks a real column may stay under the preview's surface and still count as complete. */
    private static final int SURFACE_SLACK = 4;

    /** The highest column top of solid voxels in a chunk quarter of a level-0 column; MIN_VALUE for none. */
    private static int maxGround(int[] ground, int qx, int qz) {
        int high = Integer.MIN_VALUE;
        for (int z = qz; z < qz + 16; z++) {
            for (int x = qx; x < qx + 16; x++) {
                high = Math.max(high, ground[z * LodSection.SIZE + x]);
            }
        }
        return high;
    }

    /**
     * The lowest first free block the preview expects over a chunk (block
     * {@code bx, bz} of its tile, its corner): its corners and center, the
     * sea's top where the tile has a sea.
     */
    private static int expectedTop(PreviewTile tile, int bx, int bz) {
        int low = Integer.MAX_VALUE;
        int[][] at = {{0, 0}, {15, 0}, {0, 15}, {15, 15}, {8, 8}};
        for (int[] p : at) {
            low = Math.min(low, tile.height(bx + p[0], bz + p[1]));
        }
        return tile.water() >= 0 ? Math.max(low, tile.seaLevel()) : low;
    }

    /**
     * Adds to a mask read from level 4 the chunks only level 0 shows real
     * yet, and forgets those level 4 has caught up with.
     */
    private void mergeFine(long tile, int[] mask) {
        int[] fine = fineMasks.get(tile);
        if (fine == null) {
            return;
        }
        synchronized (fine) {
            boolean left = false;
            for (int z = 0; z < PreviewTile.CHUNKS; z++) {
                int only = fine[z] & ~mask[z];
                fine[z] &= ~mask[z];
                left |= fine[z] != 0;
                while (only != 0) {
                    int x = Integer.numberOfTrailingZeros(only);
                    only &= only - 1;
                    int c = z * PreviewTile.CHUNKS + x;
                    mask[z] |= 1 << x;
                    mask[GROUND + c] = fine[GROUND + c];
                    mask[FLUID + c] = fine[FLUID + c];
                }
            }
            if (!left) {
                fineMasks.remove(tile, fine);
            }
        }
    }

    private static int[] emptyMask() {
        int[] mask = new int[MASK_INTS];
        Arrays.fill(mask, GROUND, MASK_INTS, Integer.MIN_VALUE);
        return mask;
    }

    private static long chunkKey(int chunkX, int chunkZ) {
        return (long) chunkX << 32 | (chunkZ & 0xFFFFFFFFL);
    }

    /**
     * {@link RealGround#lowest} of a chunk, kept until a real section over it
     * is written ({@link #written}). The write count is read before the
     * store: a write meanwhile counts after its data is stored, so the value
     * kept is read again at the next call. Any thread.
     */
    private int realGround(LodWorld w, int chunkX, int chunkZ) throws IOException {
        long chunk = chunkKey(chunkX, chunkZ);
        long epoch = realGroundEpoch.get();
        int writes = realGroundWrites.getOrDefault(chunk, 0);
        long[] known = realGrounds.get(chunk);
        if (known != null && known[0] == writes && known[2] == epoch) {
            return (int) known[1];
        }
        int low = RealGround.lowest(w, chunkX, chunkZ, minY, maxY, TILE_LEVEL);
        if (realGrounds.size() > 1 << 18 || realGroundWrites.size() > 1 << 20) {
            forgetRealGrounds();
        } else {
            realGrounds.put(chunk, new long[]{writes, low, epoch});
        }
        return low;
    }

    /** Drops the kept grounds; the epoch moves first, so a value read before is never kept. */
    private void forgetRealGrounds() {
        realGroundEpoch.incrementAndGet();
        realGrounds.clear();
        realGroundWrites.clear();
    }

    /**
     * The chunks of a tile whose real level-4 column holds a voxel, with
     * their ground (the first block above the highest solid voxel's fill)
     * and fluid top (the same for the highest translucent voxel above it).
     * Any thread.
     */
    int[] readMask(LodWorld w, long tile) throws IOException {
        int x = PreviewStore.tileX(tile);
        int z = PreviewStore.tileZ(tile);
        int size = LodSection.SIZE << TILE_LEVEL;
        int voxel = 1 << TILE_LEVEL;
        // No real data and no level-0 chunk waiting: the shared empty mask (most tiles far away, E.3b).
        boolean any = fineMasks.containsKey(tile);
        for (int y = Math.floorDiv(maxY - 1, size); y >= Math.floorDiv(minY, size) && !any; y--) {
            any = w.exists(LodKey.pack(TILE_LEVEL, x, y, z));
        }
        if (!any) {
            return EMPTY_MASK;
        }
        int[] mask = new int[MASK_INTS];
        java.util.Arrays.fill(mask, GROUND, MASK_INTS, Integer.MIN_VALUE);
        int air = w.air();
        MaterialClassifier classes = w.materials();
        // From the top down: the first fluid and the first ground seen in each column.
        for (int y = Math.floorDiv(maxY - 1, size); y >= Math.floorDiv(minY, size); y--) {
            long key = LodKey.pack(TILE_LEVEL, x, y, z);
            LodSection real = w.exists(key) ? w.read(key) : null;
            if (real == null) {
                continue;
            }
            for (int cz = 0; cz < LodSection.SIZE; cz++) {
                for (int cx = 0; cx < LodSection.SIZE; cx++) {
                    int c = cz * PreviewTile.CHUNKS + cx;
                    if (mask[GROUND + c] != Integer.MIN_VALUE) {
                        continue;
                    }
                    for (int cy = LodSection.SIZE - 1; cy >= 0; cy--) {
                        int material = real.material(cx, cy, cz);
                        if (material == air) {
                            continue;
                        }
                        mask[cz] |= 1 << cx;
                        int top = (y * LodSection.SIZE + cy) * voxel + real.fill().get(cx, cy, cz) + 1;
                        if (classes.classOf(material) == MaterialClassifier.TRANSLUCENT) {
                            if (mask[FLUID + c] == Integer.MIN_VALUE) {
                                mask[FLUID + c] = top;
                            }
                        } else {
                            mask[GROUND + c] = top;
                            break;
                        }
                    }
                }
            }
        }
        mergeFine(tile, mask);
        // A level-4 ground stands near the chunk's highest columns: on the border with the
        // preview, the lowest one, else the view passed over a low real pit into the hollow
        // under the preview column beside it, the sky showing (ADR-109).
        // Under a ceiling no preview column goes down beside it.
        int rows = caves(w, tile) != null ? 0 : PreviewTile.CHUNKS;
        for (int cz = 0; cz < rows; cz++) {
            for (int cx = 0; cx < PreviewTile.CHUNKS; cx++) {
                if ((mask[cz] >>> cx & 1) == 0 || !bordersPreview(mask, x, z, cx, cz)) {
                    continue;
                }
                int c = cz * PreviewTile.CHUNKS + cx;
                int low = realGround(w, x * PreviewTile.CHUNKS + cx, z * PreviewTile.CHUNKS + cz);
                if (low != Integer.MIN_VALUE && (mask[GROUND + c] == Integer.MIN_VALUE || low < mask[GROUND + c])) {
                    mask[GROUND + c] = low;
                }
            }
        }
        // Fluid without ground under it in the store: its bottom stands for the ground.
        for (int c = 0; c < PreviewTile.CHUNKS * PreviewTile.CHUNKS; c++) {
            if (mask[GROUND + c] == Integer.MIN_VALUE && mask[FLUID + c] != Integer.MIN_VALUE) {
                mask[GROUND + c] = minY;
            }
            if (mask[FLUID + c] == Integer.MIN_VALUE) {
                mask[FLUID + c] = mask[GROUND + c];
            }
        }
        return mask;
    }

    /**
     * Whether a real chunk of a mask touches a preview chunk, diagonals
     * included (a preview column goes down to under its eight neighbors).
     * Across the tile's edge the neighbor tile's mask in use decides; none
     * yet counts as preview.
     */
    private boolean bordersPreview(int[] mask, int tileX, int tileZ, int cx, int cz) {
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                int nx = cx + dx;
                int nz = cz + dz;
                int[] m = mask;
                if (nx < 0 || nz < 0 || nx >= PreviewTile.CHUNKS || nz >= PreviewTile.CHUNKS) {
                    m = inUse.apply(PreviewStore.key(tileX + Math.floorDiv(nx, PreviewTile.CHUNKS),
                            tileZ + Math.floorDiv(nz, PreviewTile.CHUNKS)));
                    nx = Math.floorMod(nx, PreviewTile.CHUNKS);
                    nz = Math.floorMod(nz, PreviewTile.CHUNKS);
                }
                if (m == null || (m[nz] >>> nx & 1) == 0) {
                    return true;
                }
            }
        }
        return false;
    }

    /** A chunk's index in its tile's mask, {@code z * 32 + x}. */
    static int chunk(int chunkX, int chunkZ) {
        return Math.floorMod(chunkZ, PreviewTile.CHUNKS) * PreviewTile.CHUNKS + Math.floorMod(chunkX, PreviewTile.CHUNKS);
    }

    /** Chunks a level-0 read left to level 4 since the last call. */
    long takeFineShort() {
        return fineShort.getAndSet(0);
    }
}
