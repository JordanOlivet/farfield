package io.lakio.farfield.client.render;

import io.lakio.farfield.core.LodKey;
import io.lakio.farfield.core.lod.LodSection;
import io.lakio.farfield.core.mesh.BinaryGreedyMesher;
import io.lakio.farfield.lod.RenderSettings;
import io.lakio.farfield.core.mesh.MaterialClassifier;
import io.lakio.farfield.core.preview.PreviewStore;
import io.lakio.farfield.core.preview.PreviewTile;
import io.lakio.farfield.core.preview.PreviewVoxels;
import io.lakio.farfield.core.preview.RealGround;
import io.lakio.farfield.core.select.LodSelector;
import io.lakio.farfield.core.world.LodWorld;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.function.LongConsumer;
import java.util.function.LongPredicate;

/**
 * The noise preview's side of the renderer (ADR-039): its own octree
 * selection over the preview tiles, with sections of every level built on
 * demand from the tiles ({@link PreviewVoxels}). Preview sections use the
 * renderer's keys with {@link #KEY_LEVEL_OFFSET} added to their level, so
 * they live beside the real ones in the mesh cache. Chunks with real LOD
 * data are masked out: per tile, the chunks whose real level-4 column holds
 * a voxel; a tile's sections exist for the selection only once its mask is
 * known. The mask also holds each real chunk's ground and fluid top (from
 * the real level-4 voxels and their fill): preview columns beside a real
 * sea go down to its floor, and the real column's mask materials hide only
 * what the real terrain covers. A real write in a tile refreshes its mask in the background while
 * the old one stays in use (dropping it made the tile vanish for a frame on
 * every write: flicker, and holes next to explored land); only a mask that
 * changed meshes the tile again.
 */
final class PreviewLayer {

    static final int KEY_LEVEL_OFFSET = 16;
    private static final byte EXISTS = 1;
    private static final byte ABSENT = 2;
    /**
     * The level whose section is one level-0 tile (512 blocks): the real
     * level-4 sections the masks are read from, the views the near sections
     * are built from.
     */
    private static final int TILE_LEVEL = 4;
    /**
     * Draw levels of the preview, 0 to {@code LEVELS - 1} (E.3b, E.3d): above
     * {@link #TILE_LEVEL} a far section reads the coarse tile of level
     * {@code drawLevel - 2} or coarser as stored ({@link PreviewVoxels#buildFar}).
     * 15 at most: preview keys add {@link #KEY_LEVEL_OFFSET} to 5 bits of level.
     */
    static final int LEVELS = 16;
    /** Mask layout: 32 rows of real-chunk bits (z, bit x), then per chunk (z * 32 + x) the ground, then the fluid top. */
    private static final int GROUND = PreviewTile.CHUNKS;
    private static final int FLUID = GROUND + PreviewTile.CHUNKS * PreviewTile.CHUNKS;
    private static final int MASK_INTS = FLUID + PreviewTile.CHUNKS * PreviewTile.CHUNKS;
    /** A mask with no real chunk, shared by the tiles without real data (most of them, far away); never written. */
    private static final int[] EMPTY_MASK = emptyMask();
    private static final int[][] STEP = {{-1, 0, 0}, {1, 0, 0}, {0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}};

    private final LodSelector selector = new LodSelector(LEVELS, 4.0);
    private final Executor executor;
    /**
     * Selection existence of plain keys. The preview's selection runs on its
     * own thread (ADR-143), which alone touches this map: the render thread
     * queues what to forget ({@link #existenceOps}), applied before each
     * selection.
     */
    private final Long2ByteOpenHashMap existence = new Long2ByteOpenHashMap();
    /** What the selection forgets before it runs: null for everything, else {drained tiles, drained coarse}. */
    private final ConcurrentLinkedQueue<long[][]> existenceOps = new ConcurrentLinkedQueue<>();
    /** Per tile, its chunks with real data: 32 rows (z) of bits (x). */
    /** Under {@link PreviewStore#spread} keys (ADR-141): tile keys collide along diagonals. */
    private final Map<Long, int[]> masks = new ConcurrentHashMap<>();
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
    private final Set<Long> maskPending = ConcurrentHashMap.newKeySet();
    /** Tiles whose real data changed since their mask was last read. */
    private final Set<Long> maskDirty = ConcurrentHashMap.newKeySet();
    /**
     * Masks that hide the preview over more chunks, waiting until the real
     * terrain drawn there is meshed from its current data (ADR-076); with the
     * time they were read.
     */
    private final ConcurrentHashMap<Long, int[]> heldMasks = new ConcurrentHashMap<>();
    private final Map<Long, Long> heldSince = new ConcurrentHashMap<>();
    /** A held mask goes in after this long anyway: real terrain the selection does not draw there. */
    private static final long HOLD_NANOS = 2_000_000_000L;
    /** Tiles whose sections must be meshed again: written again, or their real data changed. */
    private final ConcurrentLinkedQueue<Long> changedTiles = new ConcurrentLinkedQueue<>();
    /**
     * Per changed tile, its chunks whose preview sections must be meshed
     * again (32 rows of bits), or null for all of them: a mask change only
     * reaches the chunks it changed and those beside them (ADR-077).
     */
    private final Map<Long, int[]> changedChunks = new ConcurrentHashMap<>();
    private static final int[] ALL_CHUNKS = filledRows();
    private final LongConsumer tileListener = tile -> changed(tile, ALL_CHUNKS);
    /**
     * Coarse tiles written, by their raw keys, for the far sections reading
     * them as stored (E.3d): a level-15 tile spans a billion level-0 places,
     * which the view listener above no longer hears one by one.
     */
    private final ConcurrentLinkedQueue<Long> changedCoarse = new ConcurrentLinkedQueue<>();
    private final LongConsumer coarseListener = raw -> {
        if (PreviewStore.level(raw) > 0) {
            changedCoarse.add(raw);
        }
    };
    /** The coarse tiles drained by the last {@link #drainChanges}, for {@link #touched}. Render thread. */
    private final java.util.List<Long> drainedCoarse = new java.util.ArrayList<>();
    /** Per tile of {@link #drainedCoarse}, the quarters its write changed (bits 0 to 3). Render thread. */
    private final it.unimi.dsi.fastutil.ints.IntArrayList drainedQuarters = new it.unimi.dsi.fastutil.ints.IntArrayList();
    /**
     * Per coarse tile heard once, the quarters its summary showed (built and
     * complete bits): the next write changed those that differ (ADR-155).
     * Render thread.
     */
    private final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap coarseQuarters =
            new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();

    {
        coarseQuarters.defaultReturnValue(-1);
    }
    /** The level-0 tiles drained by the last {@link #drainChanges}: their sections' existence is forgotten. */
    private final LongOpenHashSet drainedTiles = new LongOpenHashSet();
    /**
     * The far sections over a changed tile, as {@code LodKey.pack(drawLevel,
     * x, 0, z)}, built once per {@link #touched} batch ({@link
     * #prepareTouched}): checking every changed tile per resident section
     * took 9 % of the render thread in flight (ADR-140). Render thread.
     */
    private final LongOpenHashSet farTouched = new LongOpenHashSet();
    private volatile boolean masksChanged;
    private volatile LodWorld world;
    private volatile int minY;
    private volatile int maxY;

    PreviewLayer(Executor executor) {
        this.executor = executor;
    }

    static boolean isPreview(long key) {
        return LodKey.level(key) >= KEY_LEVEL_OFFSET;
    }

    static long toPreview(long plain) {
        return LodKey.pack(LodKey.level(plain) + KEY_LEVEL_OFFSET, LodKey.x(plain), LodKey.y(plain), LodKey.z(plain));
    }

    static long toPlain(long key) {
        return LodKey.pack(LodKey.level(key) - KEY_LEVEL_OFFSET, LodKey.x(key), LodKey.y(key), LodKey.z(key));
    }

    /** The level a section is drawn at. */
    static int drawLevel(long key) {
        int level = LodKey.level(key);
        return level >= KEY_LEVEL_OFFSET ? level - KEY_LEVEL_OFFSET : level;
    }

    /** Follows another world's tiles; everything known is dropped. Render thread. */
    void attach(LodWorld next) {
        LodWorld previous = world;
        if (previous != null) {
            previous.preview().removeListener(tileListener);
            previous.preview().removeTileListener(coarseListener);
        }
        world = next;
        existenceOps.add(new long[][]{null});
        masks.clear();
        forgetRealGrounds();
        maskPending.clear();
        maskDirty.clear();
        heldMasks.clear();
        heldSince.clear();
        fineMasks.clear();
        finePending.clear();
        fineDirty.clear();
        fineSince.clear();
        changedTiles.clear();
        changedChunks.clear();
        changedCoarse.clear();
        drainedCoarse.clear();
        drainedQuarters.clear();
        coarseQuarters.clear();
        if (next != null) {
            next.preview().addListener(tileListener);
            next.preview().addTileListener(coarseListener);
        }
    }

    void setDetail(double detail) {
        selector.setDetail(detail);
    }

    /** See {@link LodSelector#setHoleFloor} (ADR-153). */
    void setHoleFloor(double blocks) {
        selector.setHoleFloor(blocks);
    }

    /** See {@link LodSelector#setPendingHoles} (ADR-153). */
    void setPendingHoles(boolean on) {
        selector.setPendingHoles(on);
    }

    private volatile double borderMinX = -Double.MAX_VALUE;
    private volatile double borderMaxX = Double.MAX_VALUE;
    private volatile double borderMinZ = -Double.MAX_VALUE;
    private volatile double borderMaxZ = Double.MAX_VALUE;

    /** The world border, set before each selection: past it nothing is pending (ADR-153). */
    void setBorder(double minX, double maxX, double minZ, double maxZ) {
        borderMinX = minX;
        borderMaxX = maxX;
        borderMinZ = minZ;
        borderMaxZ = maxZ;
    }

    /**
     * Whether a section's existence is not known yet (ADR-153): no tile over
     * it is built, or its tile's mask is not read yet. Selection thread.
     */
    private boolean sectionPending(long plain) {
        LodWorld w = world;
        if (w == null) {
            return false;
        }
        int level = LodKey.level(plain);
        int size = LodSection.SIZE << level;
        int bx = LodKey.x(plain) * size;
        int bz = LodKey.z(plain) * size;
        if (bx >= borderMaxX || bx + size <= borderMinX || bz >= borderMaxZ || bz + size <= borderMinZ) {
            return false; // past the world border: no tile is ever built there
        }
        if (level > TILE_LEVEL) {
            return w.preview().coarseSource(level - 2, bx, bz) < 0;
        }
        int tileX = Math.floorDiv(bx, PreviewTile.BLOCKS);
        int tileZ = Math.floorDiv(bz, PreviewTile.BLOCKS);
        return w.preview().summary(tileX, tileZ) == null
                || !masks.containsKey(PreviewStore.spread(PreviewStore.key(tileX, tileZ)));
    }

    /** See {@link LodSelector#nearestHole} (ADR-153). */
    double nearestHole() {
        return selector.nearestHole();
    }

    String nearestHoleWhy() {
        return selector.nearestHoleWhy();
    }

    /** See {@link LodSelector#setForcedLevel}: the level lock applies to the preview too. */
    void setForcedLevel(int level) {
        selector.setForcedLevel(level);
    }

    /** See {@link LodSelector#setOutsideView}; {@code inView} takes plain keys (their level is the draw level). */
    void setOutsideView(LongPredicate inView, double detail) {
        selector.setOutsideView(inView, detail);
    }

    /**
     * Selects preview sections like the real ones; {@code draw} and
     * {@code want} receive preview keys. The preview's selection thread
     * (ADR-143): one selection at a time, its settings set before it starts.
     */
    void select(double camX, double camY, double camZ, int levelMinY, int levelMaxY, double distance,
                LongPredicate ready, LongConsumer draw, LongConsumer want) {
        applyExistenceOps();
        if (world == null) {
            return;
        }
        boolean heights = minY != levelMinY || maxY != levelMaxY;
        minY = levelMinY;
        maxY = levelMaxY;
        if (heights) {
            // Read within the old heights; after them, so a ground read in the new epoch uses the new ones.
            forgetRealGrounds();
        }
        selector.select(camX, camY, camZ, levelMinY, levelMaxY, distance, new LodSelector.Sections() {
            @Override
            public boolean exists(long plain) {
                return sectionExists(plain);
            }

            @Override
            public boolean pending(long plain) {
                return sectionPending(plain);
            }

            @Override
            public boolean ready(long plain) {
                return ready.test(toPreview(plain));
            }
        }, plain -> draw.accept(toPreview(plain)), plain -> want.accept(toPreview(plain)));
    }

    /**
     * A real section was written: a level-4 one may change its tile's mask,
     * a level-0 one shows its chunks real before level 4 does (ADR-089).
     * Render thread.
     */
    void realWritten(long key) {
        LodWorld w = world;
        if (w == null) {
            return;
        }
        if (LodKey.level(key) < TILE_LEVEL) {
            // The levels RealGround reads: its chunks are read again.
            int span = 2 << LodKey.level(key);
            int cx0 = LodKey.x(key) * span;
            int cz0 = LodKey.z(key) * span;
            for (int dz = 0; dz < span; dz++) {
                for (int dx = 0; dx < span; dx++) {
                    realGroundWrites.merge(chunkKey(cx0 + dx, cz0 + dz), 1, Integer::sum);
                }
            }
        }
        if (LodKey.level(key) == TILE_LEVEL) {
            long tile = PreviewStore.key(LodKey.x(key), LodKey.z(key));
            if (masks.containsKey(PreviewStore.spread(tile))) {
                maskDirty.add(tile);
                requestMask(w, tile);
            }
        } else if (LodKey.level(key) == 0) {
            int sx = LodKey.x(key);
            int sz = LodKey.z(key);
            long tile = PreviewStore.key(Math.floorDiv(sx, SECTIONS_PER_TILE), Math.floorDiv(sz, SECTIONS_PER_TILE));
            int[] mask = masks.get(PreviewStore.spread(tile));
            if (mask == null) {
                return; // read whole with the tile's mask
            }
            long now = System.nanoTime();
            for (int q = 0; q < 4; q++) {
                int chunkX = sx * 2 + (q & 1);
                int chunkZ = sz * 2 + (q >> 1);
                if ((mask[Math.floorMod(chunkZ, PreviewTile.CHUNKS)] >>> Math.floorMod(chunkX, PreviewTile.CHUNKS) & 1) == 0) {
                    fineSince.putIfAbsent((long) chunkX << 32 | (chunkZ & 0xFFFFFFFFL), now);
                }
            }
            long column = LodKey.pack(0, sx, 0, sz);
            fineDirty.add(column);
            requestFine(w, column, tile);
        }
    }

    /** Level-0 sections a side of a tile. */
    private static final int SECTIONS_PER_TILE = PreviewTile.BLOCKS / LodSection.SIZE;

    /** Reads the chunks of a level-0 section column in the background, then the tile's mask again. */
    private void requestFine(LodWorld w, long column, long tile) {
        if (!finePending.add(column)) {
            return;
        }
        executor.execute(() -> {
            try {
                do {
                    fineDirty.remove(column);
                    readFine(w, LodKey.x(column), LodKey.z(column), tile);
                } while (fineDirty.contains(column) && world == w);
                maskDirty.add(tile);
                requestMask(w, tile);
            } catch (IOException | RuntimeException e) {
                // Level 4 shows these chunks later anyway.
            } finally {
                finePending.remove(column);
            }
            if (fineDirty.contains(column) && world == w) {
                requestFine(w, column, tile);
            }
        });
    }

    /**
     * The four chunks of a level-0 section column, from all its sections:
     * real where any voxel is, their ground the lowest column top of solid
     * voxels (preview columns beside go down to it), their fluid top the
     * highest translucent top above the ground. Into {@link #fineMasks}.
     */
    private void readFine(LodWorld w, int sx, int sz, long tile) throws IOException {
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
        int[] fine = fineMasks.computeIfAbsent(tile, t -> {
            int[] m = new int[MASK_INTS];
            Arrays.fill(m, GROUND, MASK_INTS, Integer.MIN_VALUE);
            return m;
        });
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

    /** Blocks a real column may stay under the preview's surface and still count as complete. */
    private static final int SURFACE_SLACK = 4;
    /** Chunks a level-0 read left to level 4 for want of their top, since the last report. */
    private final java.util.concurrent.atomic.AtomicLong fineShort = new java.util.concurrent.atomic.AtomicLong();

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

    /**
     * Counts the chunks {@code to} hides that {@code from} did not with the
     * time since their first real level-0 write, for the report. Render
     * thread or a mask thread.
     */
    private synchronized void countHidden(long tile, int[] from, int[] to, long now) {
        int baseX = PreviewStore.tileX(tile) * PreviewTile.CHUNKS;
        int baseZ = PreviewStore.tileZ(tile) * PreviewTile.CHUNKS;
        for (int z = 0; z < PreviewTile.CHUNKS; z++) {
            int added = to[z] & ~from[z];
            while (added != 0) {
                int x = Integer.numberOfTrailingZeros(added);
                added &= added - 1;
                Long since = fineSince.remove((long) (baseX + x) << 32 | ((baseZ + z) & 0xFFFFFFFFL));
                if (since != null) {
                    long took = now - since;
                    hiddenChunks++;
                    hiddenNanos += took;
                    hiddenMaxNanos = Math.max(hiddenMaxNanos, took);
                }
            }
        }
    }

    /**
     * The tiles whose resident preview sections must be meshed again, since
     * the last call; also tells whether the selection must run again. Render thread.
     */
    /** Whether the last {@link #drainChanges} drained coarse tiles written. Render thread. */
    boolean coarseChanged() {
        return !drainedCoarse.isEmpty();
    }

    boolean drainChanges(Map<Long, int[]> tiles) {
        boolean changed = masksChanged;
        masksChanged = false;
        drainedCoarse.clear();
        drainedQuarters.clear();
        drainedTiles.clear();
        LodWorld w = world;
        Long raw;
        while ((raw = changedCoarse.poll()) != null) {
            // Which quarters this write changed: those whose built or complete bit differs from the last
            // summary heard; none differing, its content was written again, all of it counted.
            PreviewTile.Summary summary = w == null ? null : w.preview().summary(raw.longValue());
            int now = summary == null ? 0 : summary.quarters();
            int before = coarseQuarters.put(raw.longValue(), now);
            int differ = before < 0 ? now : now ^ before;
            int quarters = (differ | differ >> 4) & 0xF;
            if (quarters == 0) {
                quarters = 0xF;
            }
            int at = drainedCoarse.indexOf(raw);
            if (at >= 0) {
                drainedQuarters.set(at, drainedQuarters.getInt(at) | quarters);
            } else {
                drainedCoarse.add(raw);
                drainedQuarters.add(quarters);
            }
            changed = true;
        }
        Long tile;
        while ((tile = changedTiles.poll()) != null) {
            drainedTiles.add(tile.longValue());
            int[] rows = changedChunks.remove(tile);
            if (rows != null) {
                tiles.merge(tile, rows, (a, b) -> {
                    for (int z = 0; z < a.length; z++) {
                        a[z] |= b[z];
                    }
                    return a;
                });
            }
            changed = true;
        }
        if (!drainedTiles.isEmpty() || !drainedCoarse.isEmpty()) {
            long[] coarse = new long[drainedCoarse.size()];
            for (int i = 0; i < coarse.length; i++) {
                coarse[i] = drainedCoarse.get(i);
            }
            existenceOps.add(new long[][]{drainedTiles.toLongArray(), coarse});
        }
        return changed;
    }

    /** Applies what the render thread queued to forget. Selection thread, before a selection. */
    private void applyExistenceOps() {
        // All the queued operations in one walk of the existence map: one walk each, with many queued
        // in flight, made the longest selections (254 ms). Forgetting is the same in any order.
        long[][] op;
        LongOpenHashSet tiles = null;
        LongOpenHashSet coarse = null;
        while ((op = existenceOps.poll()) != null) {
            if (op[0] == null) {
                existence.clear();
                tiles = null;
                coarse = null;
                continue;
            }
            if (tiles == null) {
                tiles = new LongOpenHashSet();
                coarse = new LongOpenHashSet();
            }
            for (long t : op[0]) {
                tiles.add(t);
            }
            for (long c : op[1]) {
                coarse.add(c);
            }
        }
        if (tiles != null && !existence.isEmpty()) {
            forgetExistence(tiles, coarse);
        }
    }

    /**
     * Forgets the existence of the sections the drained tiles change (ADR-140):
     * a near section by its tile, any section under a coarse tile written. It
     * was all forgotten at every change: in flight, new tiles came every frame
     * and every selection recomputed the existence of every preview section it
     * visited (a third of the render thread). A first mask needs nothing: a
     * section is not remembered while its tile's mask is unknown.
     */
    private void forgetExistence(LongOpenHashSet tiles, LongOpenHashSet coarse) {
        // The coarse tiles by key, and by the key of each larger section that holds one whole: a section
        // and a tile are aligned squares of powers of two, so they overlap only by one holding the other.
        int levels = 0;
        LongOpenHashSet holders = new LongOpenHashSet();
        LongIterator c = coarse.iterator();
        while (c.hasNext()) {
            long raw = c.nextLong();
            int level = PreviewStore.level(raw);
            levels |= 1 << level;
            long blocks = PreviewStore.blocks(level);
            for (int shift = 0; shift < HOLDER_SHIFTS; shift++) {
                long size = (long) LodSection.SIZE << shift;
                if (size > blocks) {
                    holders.add(holderKey(shift, Math.floorDiv(PreviewStore.tileX(raw) * blocks, size),
                            Math.floorDiv(PreviewStore.tileZ(raw) * blocks, size)));
                }
            }
        }
        LongIterator it = existence.keySet().iterator();
        while (it.hasNext()) {
            long plain = it.nextLong();
            if (LodKey.level(plain) <= TILE_LEVEL && tiles.contains(tileOf(plain))
                    || levels != 0 && underCoarse(plain, coarse, levels, holders)) {
                it.remove();
            }
        }
    }

    /** Whether a section lies over one of the {@code coarse} tiles (raw keys), of the {@code levels} given. */
    private static boolean underCoarse(long plain, LongOpenHashSet coarse, int levels, LongOpenHashSet holders) {
        int shift = drawLevel(plain);
        long size = (long) LodSection.SIZE << shift;
        long bx = LodKey.x(plain) * size;
        long bz = LodKey.z(plain) * size;
        for (int held = levels; held != 0; held &= held - 1) {
            int level = Integer.numberOfTrailingZeros(held);
            long blocks = PreviewStore.blocks(level);
            if (size <= blocks && coarse.contains(PreviewStore.key(level, (int) Math.floorDiv(bx, blocks),
                    (int) Math.floorDiv(bz, blocks)))) {
                return true; // inside the tile
            }
        }
        return holders.contains(holderKey(shift, LodKey.x(plain), LodKey.z(plain))); // holds a tile
    }

    /** Draw levels a holder key covers: a section of level 26 would span 2^31 blocks, past any world. */
    private static final int HOLDER_SHIFTS = 26;

    /** A section's draw level and place as one key, for {@link #forgetExistence}; x and z fit 28 bits. */
    private static long holderKey(int shift, long x, long z) {
        return (long) shift << 56 | (x & 0xFFFFFFFL) << 28 | (z & 0xFFFFFFFL);
    }

    /** Whether the preview hides a chunk for real terrain, for {@code debug here}. Render thread. */
    String describeChunk(int chunkX, int chunkZ) {
        long tile = PreviewStore.key(Math.floorDiv(chunkX, PreviewTile.CHUNKS), Math.floorDiv(chunkZ, PreviewTile.CHUNKS));
        int[] mask = masks.get(PreviewStore.spread(tile));
        if (mask == null) {
            return "mask of its tile not built";
        }
        int c = chunk(chunkX, chunkZ);
        int[] held = heldMasks.get(tile);
        String hold = held == null ? ""
                : (held[Math.floorMod(chunkZ, PreviewTile.CHUNKS)] >>> Math.floorMod(chunkX, PreviewTile.CHUNKS) & 1) != 0
                ? "; a held mask hides it once the real terrain is drawn" : "; a held mask for its tile";
        if ((mask[Math.floorMod(chunkZ, PreviewTile.CHUNKS)] >>> Math.floorMod(chunkX, PreviewTile.CHUNKS) & 1) == 0) {
            return "shown (no real data at level " + TILE_LEVEL + ")" + hold;
        }
        return "hidden for real terrain (ground at " + mask[GROUND + c] + ", fluid top "
                + mask[FLUID + c] + ")" + hold;
    }

    /** The tile a preview key's section lies in; for a far section, the one at its corner. */
    static long tileOf(long key) {
        int shift = drawLevel(key);
        // A level-L section spans 32 << L blocks; a tile 512 = 32 << 4.
        if (shift > TILE_LEVEL) {
            return PreviewStore.key(LodKey.x(key) << (shift - TILE_LEVEL), LodKey.z(key) << (shift - TILE_LEVEL));
        }
        return PreviewStore.key(LodKey.x(key) >> (TILE_LEVEL - shift), LodKey.z(key) >> (TILE_LEVEL - shift));
    }

    /**
     * Whether a preview section must be meshed again for the changed tiles
     * ({@code tiles}: per tile, its changed chunks' rows): a near section
     * where its chunks meet them, a far one when it lies over any of them or
     * reads a quarter a coarse tile's write changed ({@link #drainChanges}),
     * itself or the section beside it, whose columns its borders read. Any
     * far section under a written tile was meshed again before (ADR-155):
     * most read a finer tile and came out the same, three meshes out of four
     * at a join. Render thread.
     */
    boolean touched(long key, Map<Long, int[]> tiles) {
        int shift = drawLevel(key);
        if (shift <= TILE_LEVEL) {
            int[] rows = tiles.get(tileOf(key));
            return rows != null && meets(key, rows);
        }
        long size = (long) LodSection.SIZE << shift;
        long bx = LodKey.x(key) * size;
        long bz = LodKey.z(key) * size;
        LodWorld w = world;
        for (int i = 0, n = drainedCoarse.size(); w != null && i < n; i++) {
            long raw = drainedCoarse.get(i);
            int tileLevel = PreviewStore.level(raw);
            if (tileLevel < shift - 2) {
                continue; // finer than any tile a section of this level reads
            }
            long blocks = PreviewStore.blocks(tileLevel);
            long tx = PreviewStore.tileX(raw) * blocks;
            long tz = PreviewStore.tileZ(raw) * blocks;
            if (tx < bx + 2 * size && bx - size < tx + blocks && tz < bz + 2 * size && bz - size < tz + blocks) {
                // A section lies whole in one quarter of any tile it can read: its center tells its source.
                long cx = bx + size / 2;
                long cz = bz + size / 2;
                int quarters = drainedQuarters.getInt(i);
                PreviewStore store = w.preview();
                if (readsChanged(store, shift, cx, cz, raw, tx, tz, blocks, quarters)
                        || readsChanged(store, shift, cx - size, cz, raw, tx, tz, blocks, quarters)
                        || readsChanged(store, shift, cx + size, cz, raw, tx, tz, blocks, quarters)
                        || readsChanged(store, shift, cx, cz - size, raw, tx, tz, blocks, quarters)
                        || readsChanged(store, shift, cx, cz + size, raw, tx, tz, blocks, quarters)) {
                    return true;
                }
            }
        }
        return farTouched.contains(LodKey.pack(shift, LodKey.x(key), 0, LodKey.z(key)));
    }

    /**
     * Whether a far section of draw level {@code shift} centered at (x, z)
     * reads tile {@code raw} there, in a quarter its write changed.
     */
    private static boolean readsChanged(PreviewStore store, int shift, long x, long z, long raw, long tx, long tz,
                                        long blocks, int quarters) {
        if (x < tx || x >= tx + blocks || z < tz || z >= tz + blocks) {
            return false;
        }
        int q = (z - tz >= blocks / 2 ? 2 : 0) + (x - tx >= blocks / 2 ? 1 : 0);
        return (quarters >> q & 1) != 0 && store.coarseSource(shift - 2, (int) x, (int) z) == raw;
    }

    /** Before a batch of {@link #touched} calls on {@code tiles}: the far sections over them. Render thread. */
    void prepareTouched(Map<Long, int[]> tiles) {
        farTouched.clear();
        for (long tile : tiles.keySet()) {
            int tx = PreviewStore.tileX(tile);
            int tz = PreviewStore.tileZ(tile);
            for (int shift = TILE_LEVEL + 1; shift < TILE_LEVEL + LEVELS && shift <= LodKey.MAX_LEVEL; shift++) {
                farTouched.add(LodKey.pack(shift, tx >> (shift - TILE_LEVEL), 0, tz >> (shift - TILE_LEVEL)));
            }
        }
    }

    private boolean sectionExists(long plain) {
        byte known = existence.get(plain);
        if (known != 0) {
            return known == EXISTS;
        }
        boolean far = LodKey.level(plain) > TILE_LEVEL;
        boolean exists = far ? computeFarExists(plain) : computeExists(plain);
        // A tile whose mask is not known yet is asked again at the next selection.
        if (exists || far || masks.containsKey(PreviewStore.spread(tileOf(plain)))) {
            existence.put(plain, exists ? EXISTS : ABSENT);
        }
        return exists;
    }

    private boolean computeExists(long plain) {
        LodWorld w = world;
        int level = LodKey.level(plain);
        int s = 1 << level;
        int size = LodSection.SIZE * s;
        int bx = LodKey.x(plain) * size;
        int bz = LodKey.z(plain) * size;
        int tileX = Math.floorDiv(bx, PreviewTile.BLOCKS);
        int tileZ = Math.floorDiv(bz, PreviewTile.BLOCKS);
        PreviewTile.Summary summary = w.preview().summary(tileX, tileZ);
        if (summary == null) {
            return false;
        }
        int cx0 = Math.floorMod(bx, PreviewTile.BLOCKS) >> 4;
        int cz0 = Math.floorMod(bz, PreviewTile.BLOCKS) >> 4;
        int chunks = size >> 4;
        int y0 = LodKey.y(plain) * size;
        long tile = PreviewStore.key(tileX, tileZ);
        int[] mask = masks.get(PreviewStore.spread(tile));
        if (mask == null) {
            requestMask(w, tile);
            return false;
        }
        int bits = chunks >= 32 ? -1 : ((1 << chunks) - 1) << cx0;
        boolean preview = false;
        for (int cz = cz0; cz < cz0 + chunks; cz++) {
            preview |= (mask[cz] & bits) != bits;
        }
        if (!preview) {
            return false; // every chunk has real data
        }
        // Real chunks around go down to their ground: so do the preview columns beside them.
        int lowest = Integer.MAX_VALUE;
        for (int cz = Math.max(0, cz0 - 1); cz <= Math.min(PreviewTile.CHUNKS - 1, cz0 + chunks); cz++) {
            for (int cx = Math.max(0, cx0 - 1); cx <= Math.min(PreviewTile.CHUNKS - 1, cx0 + chunks); cx++) {
                if ((mask[cz] >>> cx & 1) != 0) {
                    lowest = Math.min(lowest, mask[GROUND + cz * PreviewTile.CHUNKS + cx]);
                }
            }
        }
        return summary.spans(cx0, cz0, cx0 + chunks - 1, cz0 + chunks - 1, y0, y0 + size, s, lowest);
    }

    /**
     * Whether a far section may hold voxels: by the summary of the coarse
     * tile it reads ({@link PreviewStore#coarseSource}, level {@code
     * drawLevel - 2} or coarser), over the section's chunks of that tile.
     * Real chunks are not looked at: a section over explored land alone
     * builds its mask columns only.
     */
    private boolean computeFarExists(long plain) {
        LodWorld w = world;
        int level = LodKey.level(plain);
        int s = 1 << level;
        int size = LodSection.SIZE * s;
        int bx = LodKey.x(plain) * size;
        int bz = LodKey.z(plain) * size;
        long source = w.preview().coarseSource(level - 2, bx, bz);
        PreviewTile.Summary summary = source < 0 ? null : w.preview().summary(source);
        if (summary == null) {
            return false;
        }
        int t = PreviewStore.level(source);
        int chunkBlocks = 16 << t;
        int cx0 = Math.floorMod(bx, PreviewStore.blocks(t)) / chunkBlocks;
        int cz0 = Math.floorMod(bz, PreviewStore.blocks(t)) / chunkBlocks;
        int chunks = Math.max(1, size / chunkBlocks);
        int y0 = LodKey.y(plain) * size;
        return summary.spans(cx0, cz0, cx0 + chunks - 1, cz0 + chunks - 1, y0, y0 + size, s);
    }

    /**
     * Reads a tile's mask in the background, again while real data keeps
     * changing in it; the mask in use stays until the new one replaces it.
     */
    private void requestMask(LodWorld w, long tile) {
        if (!maskPending.add(tile)) {
            return;
        }
        executor.execute(() -> {
            try {
                do {
                    maskDirty.remove(tile);
                    int[] fresh = readMask(w, tile);
                    int[] old = masks.get(PreviewStore.spread(tile));
                    if (old != null && hidesMore(old, fresh)) {
                        // Real chunks came in: the preview stays over them until the real
                        // terrain drawn there is meshed (applyHeld), or it showed a hole meanwhile.
                        heldMasks.put(tile, fresh);
                        heldSince.putIfAbsent(tile, System.nanoTime());
                        continue;
                    }
                    heldMasks.remove(tile);
                    heldSince.remove(tile);
                    if (old != null) {
                        countHidden(tile, old, fresh, System.nanoTime());
                    }
                    masks.put(PreviewStore.spread(tile), fresh);
                    if (old == null || !Arrays.equals(old, fresh)) {
                        masksChanged = true;
                        if (old != null) {
                            changed(tile, changedChunks(old, fresh));
                        }
                    }
                } while (maskDirty.contains(tile) && world == w);
            } catch (IOException | RuntimeException e) {
                // Asked again at the next selection or write.
            } finally {
                maskPending.remove(tile);
            }
            // A write between the last read and the release above.
            if (maskDirty.contains(tile) && world == w) {
                requestMask(w, tile);
            }
        });
    }

    private static int[] emptyMask() {
        int[] mask = new int[MASK_INTS];
        Arrays.fill(mask, GROUND, MASK_INTS, Integer.MIN_VALUE);
        return mask;
    }

    private static int[] filledRows() {
        int[] rows = new int[PreviewTile.CHUNKS];
        Arrays.fill(rows, -1);
        return rows;
    }

    /** Records chunks of a tile to mesh again; any thread. */
    private void changed(long tile, int[] rows) {
        changedChunks.merge(tile, rows.clone(), (a, b) -> {
            for (int z = 0; z < a.length; z++) {
                a[z] |= b[z];
            }
            return a;
        });
        changedTiles.add(tile);
    }

    /**
     * The chunks two masks of a tile differ on (real or not, ground, fluid
     * top), and the chunks beside them: preview columns go down to the
     * ground of the real chunks around.
     */
    private static int[] changedChunks(int[] old, int[] fresh) {
        if (old == null) {
            return ALL_CHUNKS;
        }
        int n = PreviewTile.CHUNKS;
        int[] rows = new int[n];
        for (int z = 0; z < n; z++) {
            int differ = old[z] ^ fresh[z];
            for (int x = 0; x < n; x++) {
                int c = z * n + x;
                if (old[GROUND + c] != fresh[GROUND + c] || old[FLUID + c] != fresh[FLUID + c]) {
                    differ |= 1 << x;
                }
            }
            rows[z] = differ;
        }
        int[] grown = new int[n];
        for (int z = 0; z < n; z++) {
            int row = rows[z] | rows[z] << 1 | rows[z] >>> 1;
            grown[z] |= row;
            if (z > 0) {
                grown[z - 1] |= row;
            }
            if (z + 1 < n) {
                grown[z + 1] |= row;
            }
        }
        return grown;
    }

    /**
     * Whether a preview section's footprint meets the chunks of its tile
     * marked in {@code rows}.
     */
    static boolean meets(long key, int[] rows) {
        int level = drawLevel(key);
        int chunks = 2 << level;
        int x0 = Math.floorMod(LodKey.x(key) * chunks, PreviewTile.CHUNKS);
        int z0 = Math.floorMod(LodKey.z(key) * chunks, PreviewTile.CHUNKS);
        int bits = chunks >= 32 ? -1 : ((1 << chunks) - 1) << x0;
        for (int z = z0; z < z0 + chunks; z++) {
            if ((rows[z] & bits) != 0) {
                return true;
            }
        }
        return false;
    }

    /** Whether {@code fresh} marks a chunk real that {@code old} did not. */
    private static boolean hidesMore(int[] old, int[] fresh) {
        for (int z = 0; z < PreviewTile.CHUNKS; z++) {
            if ((fresh[z] & ~old[z]) != 0) {
                return true;
            }
        }
        return false;
    }

    /** Whether the real terrain drawn over a chunk is meshed from its current data. */
    interface RealReady {
        boolean test(int chunkX, int chunkZ);
    }

    /**
     * Puts in the chunks of the held masks whose real terrain is drawn and
     * meshed from its current data; a whole mask after {@link #HOLD_NANOS}.
     * Render thread, before {@link #drainChanges}.
     */
    void applyHeld(RealReady ready, long now) {
        if (heldMasks.isEmpty()) {
            return;
        }
        for (Map.Entry<Long, int[]> e : heldMasks.entrySet()) {
            long tile = e.getKey();
            int[] fresh = e.getValue();
            int[] old = masks.get(PreviewStore.spread(tile));
            Long since = heldSince.get(tile);
            boolean go = old == null || since == null || now - since > HOLD_NANOS;
            // Chunk by chunk: the preview leaves each new real chunk once that one is drawn. Held for
            // the whole tile until every new chunk was, it stayed over real terrain for seconds at a
            // generation front, where new chunks keep coming (ADR-087).
            int[] partial = null;
            if (!go) {
                int baseX = PreviewStore.tileX(tile) * PreviewTile.CHUNKS;
                int baseZ = PreviewStore.tileZ(tile) * PreviewTile.CHUNKS;
                for (int z = 0; z < PreviewTile.CHUNKS; z++) {
                    int added = fresh[z] & ~old[z];
                    while (added != 0) {
                        int x = Integer.numberOfTrailingZeros(added);
                        added &= added - 1;
                        if (!ready.test(baseX + x, baseZ + z)) {
                            if (partial == null) {
                                partial = fresh.clone();
                            }
                            int c = z * PreviewTile.CHUNKS + x;
                            partial[z] &= ~(1 << x);
                            partial[GROUND + c] = old[GROUND + c];
                            partial[FLUID + c] = old[FLUID + c];
                        }
                    }
                }
                go = partial == null;
            }
            if (go) {
                if (heldMasks.remove(tile, fresh)) {
                    heldSince.remove(tile);
                    if (old != null && since != null) {
                        countHeld(old, fresh, now - since, now - since > HOLD_NANOS);
                        countHidden(tile, old, fresh, now);
                    }
                    masks.put(PreviewStore.spread(tile), fresh);
                    masksChanged = true;
                    changed(tile, changedChunks(old, fresh));
                }
            } else if (!Arrays.equals(partial, old) && heldMasks.get(tile) == fresh) {
                countHeld(old, partial, now - since, false);
                countHidden(tile, old, partial, now);
                masks.put(PreviewStore.spread(tile), partial);
                masksChanged = true;
                changed(tile, changedChunks(old, partial));
            }
        }
    }

    /**
     * Per tile, the chunks the real level 0 shows before level 4 does, with
     * their ground and fluid top (the mask's layout, ints at MIN_VALUE for
     * none): level 4 is built after level 0, so the preview stayed drawn
     * over new real chunks until it came (ADR-089). Merged into the masks
     * read; dropped chunk by chunk once level 4 has them. Lock: the array.
     */
    private final Map<Long, int[]> fineMasks = new ConcurrentHashMap<>();
    /** Level-0 section columns ({@code LodKey.pack(0, x, 0, z)}) whose chunks are read again, and written since. */
    private final Set<Long> finePending = ConcurrentHashMap.newKeySet();
    private final Set<Long> fineDirty = ConcurrentHashMap.newKeySet();
    /** Per chunk ({@code x << 32 | z}), when its first real level-0 write came, for the report. */
    private final Map<Long, Long> fineSince = new ConcurrentHashMap<>();
    /** Chunks hidden since the last report with the time from their first level-0 write: count, sum, most. */
    private long hiddenChunks;
    private long hiddenNanos;
    private long hiddenMaxNanos;

    /** Chunks the preview left after a hold since the last report, their summed and longest hold, and those timed out. */
    private long heldChunks;
    private long heldNanos;
    private long heldMaxNanos;
    private long heldTimedOut;

    /**
     * Counts the chunks {@code to} hides that {@code from} did not, held for
     * at most {@code nanos} (from the tile's first hold). Render thread.
     */
    private void countHeld(int[] from, int[] to, long nanos, boolean timedOut) {
        int n = 0;
        for (int z = 0; z < PreviewTile.CHUNKS; z++) {
            n += Integer.bitCount(to[z] & ~from[z]);
        }
        heldChunks += n;
        heldNanos += nanos * n;
        heldMaxNanos = Math.max(heldMaxNanos, nanos);
        heldTimedOut += timedOut ? n : 0;
    }

    /**
     * How long the preview stayed over new real chunks since the last call,
     * for the renderer's holes line (ADR-087); resets. Render thread.
     */
    synchronized String heldReport() {
        String out = hiddenChunks + " new real chunks hidden from the preview "
                + (hiddenChunks == 0 ? 0 : hiddenNanos / hiddenChunks / 1_000_000) + " ms after their first level-0 write"
                + " on average, " + hiddenMaxNanos / 1_000_000 + " ms at most (then meshed again), " + fineShort.getAndSet(0)
                + " level-0 reads short of the expected surface or of a sea floor; "
                + heldChunks + " chunks left by the preview after a hold of "
                + (heldChunks == 0 ? 0 : heldNanos / heldChunks / 1_000_000)
                + " ms on average, " + heldMaxNanos / 1_000_000 + " ms at most, " + heldTimedOut + " at the 2 s limit";
        heldChunks = 0;
        heldNanos = 0;
        heldMaxNanos = 0;
        heldTimedOut = 0;
        hiddenChunks = 0;
        hiddenNanos = 0;
        hiddenMaxNanos = 0;
        // Chunks written but never hidden (their tile left the view): forgotten after a minute.
        long now = System.nanoTime();
        fineSince.values().removeIf(t -> now - t > 60_000_000_000L);
        return out;
    }

    private static long chunkKey(int chunkX, int chunkZ) {
        return (long) chunkX << 32 | (chunkZ & 0xFFFFFFFFL);
    }

    /**
     * {@link RealGround#lowest} of a chunk, kept until a real section over it
     * is written ({@link #realWritten}). The write count is read before the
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

    /** The tile's mask, read from the real level-4 sections when not known. Any thread. */
    private int[] mask(LodWorld w, long tile) throws IOException {
        int[] mask = masks.get(PreviewStore.spread(tile));
        if (mask != null) {
            return mask;
        }
        mask = readMask(w, tile);
        int[] raced = masks.putIfAbsent(PreviewStore.spread(tile), mask);
        return raced != null ? raced : mask;
    }

    /**
     * The chunks of a tile whose real level-4 column holds a voxel, with
     * their ground (the first block above the highest solid voxel's fill)
     * and fluid top (the same for the highest translucent voxel above it).
     * Any thread.
     */
    private int[] readMask(LodWorld w, long tile) throws IOException {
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
        for (int cz = 0; cz < PreviewTile.CHUNKS; cz++) {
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
                    m = masks.get(PreviewStore.spread(PreviewStore.key(tileX + Math.floorDiv(nx, PreviewTile.CHUNKS),
                            tileZ + Math.floorDiv(nz, PreviewTile.CHUNKS))));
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

    /** Per mesher thread, a far section's coarse tiles by place, cleared per build: a new map each was garbage. */
    private static final ThreadLocal<it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<PreviewTile>> SEEN =
            ThreadLocal.withInitial(it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap::new);

    /** Per mesher thread: whether its last {@link #build(LodWorld, long)} read a place with no tile (ADR-155). */
    private static final ThreadLocal<boolean[]> PARTIAL = ThreadLocal.withInitial(() -> new boolean[1]);

    /** The section of a preview key, real chunks left empty; null when empty. Mesher threads. */
    LodSection build(LodWorld w, long key) throws IOException {
        PARTIAL.get()[0] = false;
        return build(w, key, -1, 0);
    }

    /**
     * Whether this thread's last {@link #build(LodWorld, long)} read a place
     * inside the world border where no tile is built yet, or not all of it:
     * its mesh has a gap there, and its next mesh brings coverage, not only
     * finer data (ADR-155). Read right after the build.
     */
    boolean builtPartial() {
        return PARTIAL.get()[0];
    }

    /** A place a section's build found without all its data: noted unless past the border, where none comes. */
    private void missing(int tileX, int tileZ) {
        double x = tileX * (double) PreviewTile.BLOCKS;
        double z = tileZ * (double) PreviewTile.BLOCKS;
        if (x < borderMaxX && x + PreviewTile.BLOCKS > borderMinX && z < borderMaxZ && z + PreviewTile.BLOCKS > borderMinZ) {
            PARTIAL.get()[0] = true;
        }
    }

    private LodSection build(LodWorld w, long key, int layerAxis, int layerIndex) throws IOException {
        PreviewStore store = w.preview();
        int level = drawLevel(key);
        if (level > TILE_LEVEL) {
            // The coarse tile over each place as stored, of level - 2 or coarser (E.3b).
            // Each place looked up once per section (ADR-141): read per column and its neighbors, the boxed keys
            // of the store's maps made a fifth of the client's garbage in flight, and a young GC every second.
            // Looked up once per quarter of a level-(level - 2) tile, not per level-0 place: every place in
            // such a quarter has the same source, since a coarser tile's quarter holds it whole. Per place,
            // a section of level 9 and up looked up a tile per column (1,156 lookups for a few tiles).
            it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<PreviewTile> seen = SEEN.get();
            seen.clear();
            int quarterShift = level - 3;
            PreviewVoxels.Tiles coarse = (x, z) -> {
                long quarter = (long) (x >> quarterShift) << 32 | ((z >> quarterShift) & 0xFFFFFFFFL);
                PreviewTile known = seen.get(quarter);
                if (known != null) {
                    return known;
                }
                if (seen.containsKey(quarter)) {
                    if (layerAxis < 0) {
                        missing(x, z);
                    }
                    return null;
                }
                long source = store.coarseSource(level - 2, x * PreviewTile.BLOCKS, z * PreviewTile.BLOCKS);
                try {
                    PreviewTile t = source < 0 ? null : store.read(source);
                    if (t == null && layerAxis < 0) {
                        missing(x, z);
                    }
                    seen.put(quarter, t);
                    return t;
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            };
            return PreviewVoxels.buildFar(level, LodKey.x(key), LodKey.y(key), LodKey.z(key), coarse, maskOf(w),
                    w.air(), minY, maskGround(w), maskFluid(w), layerAxis, layerIndex);
        }
        PreviewVoxels.Tiles tiles = (x, z) -> {
            try {
                PreviewTile t = store.read(x, z);
                if (layerAxis < 0 && (t == null || (t.quarters() & 0xF) != 0xF)) {
                    missing(x, z);
                }
                return t;
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        };
        return PreviewVoxels.build(drawLevel(key), LodKey.x(key), LodKey.y(key), LodKey.z(key), tiles, maskOf(w),
                w.air(), minY, maskGround(w), maskFluid(w), layerAxis, layerIndex, w.materials(),
                RenderSettings.previewLight(), shown(w));
    }

    /** The world's tree blocks, asked per id by the mesher threads; made again for another world. */
    private volatile TreeMaterials treeMaterials;

    /** The kinds of features the player chose to see (plan item D.3). */
    private PreviewVoxels.Shown shown(LodWorld w) {
        int features = RenderSettings.previewFeatures();
        if (features == io.lakio.farfield.core.config.RenderConfig.ALL_FEATURES) {
            return PreviewVoxels.Shown.ALL;
        }
        TreeMaterials trees = treeMaterials;
        if (trees == null || trees.world() != w) {
            trees = new TreeMaterials(w);
            treeMaterials = trees;
        }
        return new PreviewVoxels.Shown((features & io.lakio.farfield.core.config.RenderConfig.FEATURE_TREES) != 0,
                (features & io.lakio.farfield.core.config.RenderConfig.FEATURE_PLANTS) != 0,
                (features & io.lakio.farfield.core.config.RenderConfig.FEATURE_OTHERS) != 0, trees.tree(),
                trees.cover());
    }

    /** "trees on, plants off, others on", for the log. */
    static String featuresText(int features) {
        return "trees " + ((features & io.lakio.farfield.core.config.RenderConfig.FEATURE_TREES) != 0 ? "on" : "off")
                + ", plants " + ((features & io.lakio.farfield.core.config.RenderConfig.FEATURE_PLANTS) != 0 ? "on" : "off")
                + ", others " + ((features & io.lakio.farfield.core.config.RenderConfig.FEATURE_OTHERS) != 0 ? "on" : "off");
    }

    /** The material ids of real columns, whose quads {@code SectionMesher} drops. */
    static int maskGround(LodWorld w) {
        return w.blockStates().id(PreviewVoxels.MASK_GROUND_KEY);
    }

    static int maskFluid(LodWorld w) {
        return w.blockStates().id(PreviewVoxels.MASK_FLUID_KEY);
    }

    private PreviewVoxels.Mask maskOf(LodWorld w) {
        return new PreviewVoxels.Mask() {
            @Override
            public boolean real(int chunkX, int chunkZ) {
                int[] mask = maskAt(chunkX, chunkZ);
                return mask != null
                        && (mask[Math.floorMod(chunkZ, PreviewTile.CHUNKS)] >>> Math.floorMod(chunkX, PreviewTile.CHUNKS) & 1) != 0;
            }

            @Override
            public int ground(int chunkX, int chunkZ) {
                int[] mask = maskAt(chunkX, chunkZ);
                return mask == null ? Integer.MIN_VALUE : mask[GROUND + chunk(chunkX, chunkZ)];
            }

            @Override
            public int fluidTop(int chunkX, int chunkZ) {
                int[] mask = maskAt(chunkX, chunkZ);
                return mask == null ? Integer.MIN_VALUE : mask[FLUID + chunk(chunkX, chunkZ)];
            }

            /**
             * The last tiles asked and their masks: a build asks once per column, and
             * its columns lie in a few tiles, a layer along a section's edge going
             * from one to the other at every row (a lookup per column was 4.8 % of
             * the mesher, 2026-11-16). One mask object per build, on its thread.
             */
            private final long[] keptTiles = new long[4];
            private final int[][] keptMasks = new int[4][];
            private int nextKept;

            private int[] maskAt(int chunkX, int chunkZ) {
                long tile = PreviewStore.key(Math.floorDiv(chunkX, PreviewTile.CHUNKS),
                        Math.floorDiv(chunkZ, PreviewTile.CHUNKS));
                for (int i = 0; i < keptMasks.length; i++) {
                    if (keptMasks[i] != null && keptTiles[i] == tile) {
                        return keptMasks[i];
                    }
                }
                try {
                    int[] mask = mask(w, tile);
                    keptTiles[nextKept] = tile;
                    keptMasks[nextKept] = mask;
                    nextKept = (nextKept + 1) & (keptMasks.length - 1);
                    return mask;
                } catch (IOException e) {
                    return null;
                }
            }
        };
    }

    /** A chunk's index in its tile's mask, {@code z * 32 + x}. */
    private static int chunk(int chunkX, int chunkZ) {
        return Math.floorMod(chunkZ, PreviewTile.CHUNKS) * PreviewTile.CHUNKS + Math.floorMod(chunkX, PreviewTile.CHUNKS);
    }

    /**
     * The solid border layers of a preview section's six neighbors, built
     * one layer each, for translucent faces (water spanning sections shows
     * no inner walls). Mesher threads.
     */
    int[][] solidNeighbors(LodWorld w, long key, MaterialClassifier classes, int[][] planes, byte[][] light)
            throws IOException {
        int[][] solid = new int[6][];
        for (int d = 0; d < 6; d++) {
            int y = LodKey.y(key) + STEP[d][1];
            if (y < LodKey.Y_MIN || y > LodKey.Y_MAX) {
                continue;
            }
            long neighbor = LodKey.pack(LodKey.level(key), LodKey.x(key) + STEP[d][0], y, LodKey.z(key) + STEP[d][2]);
            // The neighbor in the + direction touches with its layer 0, the other with layer 31.
            LodSection layer = build(w, neighbor, d >> 1, (d & 1) != 0 ? 0 : LodSection.SIZE - 1);
            if (layer != null) {
                solid[d] = BinaryGreedyMesher.borderPlane(layer, d, classes, true, planes[d]);
                // The preview's water keeps its highest block's light, as the mips do (ADR-071).
                light[d] = BinaryGreedyMesher.borderLight(layer, d, null, classes, 1 << drawLevel(key));
            }
        }
        return solid;
    }
}
