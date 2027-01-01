package io.lakio.farfield.client.render;

import io.lakio.farfield.core.LodKey;
import io.lakio.farfield.core.lod.LodSection;
import io.lakio.farfield.core.preview.CaveEdges;
import io.lakio.farfield.core.preview.PreviewStore;
import io.lakio.farfield.core.preview.PreviewTile;
import io.lakio.farfield.core.preview.PreviewVoxels;
import io.lakio.farfield.core.select.LodSelector;
import io.lakio.farfield.core.world.LodWorld;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.function.LongConsumer;
import java.util.function.LongPredicate;

/**
 * The noise preview's side of the renderer (ADR-039): its own octree
 * selection over the preview tiles, with sections of every level built on
 * demand from the tiles ({@link PreviewBuilder}). Preview sections use the
 * renderer's keys with {@link #KEY_LEVEL_OFFSET} added to their level, so
 * they live beside the real ones in the mesh cache. Chunks with real LOD
 * data are masked out: per tile, the chunks whose real level-4 column holds
 * a voxel; a tile's sections exist for the selection only once its mask is
 * known ({@link PreviewMasks}, read by {@link MaskReader}). The mask also holds each real chunk's ground and fluid top (from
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
    static final int TILE_LEVEL = 4;
    /**
     * Draw levels of the preview, 0 to {@code LEVELS - 1} (E.3b, E.3d): above
     * {@link #TILE_LEVEL} a far section reads the coarse tile of level
     * {@code drawLevel - 2} or coarser as stored ({@link PreviewVoxels#buildFar}).
     * 15 at most: preview keys add {@link #KEY_LEVEL_OFFSET} to 5 bits of level.
     */
    static final int LEVELS = 16;

    private final LodSelector selector = new LodSelector(LEVELS, 4.0);
    /**
     * Selection existence of plain keys. The preview's selection runs on its
     * own thread (ADR-143), which alone touches this map: the render thread
     * queues what to forget ({@link #existenceOps}), applied before each
     * selection.
     */
    private final Long2ByteOpenHashMap existence = new Long2ByteOpenHashMap();
    /** What the selection forgets before it runs: null for everything, else {drained tiles, drained coarse}. */
    private final ConcurrentLinkedQueue<long[][]> existenceOps = new ConcurrentLinkedQueue<>();
    /** Tiles whose sections must be meshed again: written again, or their real data changed. */
    private final ConcurrentLinkedQueue<Long> changedTiles = new ConcurrentLinkedQueue<>();
    /**
     * Per changed tile, its chunks whose preview sections must be meshed
     * again (32 rows of bits), or null for all of them: a mask change only
     * reaches the chunks it changed and those beside them (ADR-077).
     */
    private final Map<Long, int[]> changedChunks = new ConcurrentHashMap<>();
    static final int[] ALL_CHUNKS = filledRows();
    private final PreviewMasks masks;
    private final PreviewBuilder builder;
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
    private volatile LodWorld world;

    PreviewLayer(Executor executor) {
        masks = new PreviewMasks(executor, this::changed);
        builder = new PreviewBuilder(masks);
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
        masks.attach(next);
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

    /** Which chunks the real terrain hides. */
    PreviewMasks masks() {
        return masks;
    }

    /** What turns the preview's keys into sections. */
    PreviewBuilder builder() {
        return builder;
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
        if (!builder.insideBorder(bx, bz, size)) {
            return false; // past the world border: no tile is ever built there
        }
        if (level > TILE_LEVEL) {
            return w.preview().coarseSource(level - 2, bx, bz) < 0;
        }
        int tileX = Math.floorDiv(bx, PreviewTile.BLOCKS);
        int tileZ = Math.floorDiv(bz, PreviewTile.BLOCKS);
        return w.preview().summary(tileX, tileZ) == null
                || masks.inUse(PreviewStore.key(tileX, tileZ)) == null;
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
        builder.setBottom(levelMinY);
        masks.heights(levelMinY, levelMaxY);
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

    /** Whether the last {@link #drainChanges} drained coarse tiles written. Render thread. */
    boolean coarseChanged() {
        return !drainedCoarse.isEmpty();
    }

    /**
     * The tiles whose resident preview sections must be meshed again, since
     * the last call; also tells whether the selection must run again. Render thread.
     */
    boolean drainChanges(Map<Long, int[]> tiles) {
        boolean changed = masks.takeChanged();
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
            quarters = summary == null ? REMOVED | 0xF : quarters == 0 ? 0xF : quarters;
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
                tiles.merge(tile, rows, PreviewLayer::either);
            }
            changed = true;
        }
        if (!drainedTiles.isEmpty() || !drainedCoarse.isEmpty()) {
            long[] coarse = new long[drainedCoarse.size()];
            for (int i = 0; i < coarse.length; i++) {
                coarse[i] = drainedCoarse.get(i);
            }
            long[] near = drainedTiles.toLongArray();
            existenceOps.add(w == null || !w.preview().holdsCaves() ? new long[][]{near, coarse}
                    : new long[][]{CaveEdges.withNeighbors(near), CaveEdges.withNeighbors(coarse)});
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
    /** Beside the changed quarters of a coarse tile: it is stored no more. */
    private static final int REMOVED = 1 << 4;

    /** A section's draw level and place as one key, for {@link #forgetExistence}; x and z fit 28 bits. */
    private static long holderKey(int shift, long x, long z) {
        return (long) shift << 56 | (x & 0xFFFFFFFL) << 28 | (z & 0xFFFFFFFL);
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
        return (quarters >> q & 1) != 0
                && ((quarters & REMOVED) != 0 || store.coarseSource(shift - 2, (int) x, (int) z) == raw);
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
        if (exists || far || masks.inUse(tileOf(plain)) != null) {
            existence.put(plain, exists ? EXISTS : ABSENT);
        }
        return exists;
    }

    private boolean computeExists(long plain) {
        LodWorld w = world;
        int level = LodKey.level(plain);
        int size = LodSection.SIZE << level;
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
        int[] mask = masks.inUse(tile);
        if (mask == null) {
            masks.requestMask(w, tile);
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
                    lowest = Math.min(lowest, mask[MaskReader.GROUND + cz * PreviewTile.CHUNKS + cx]);
                }
            }
        }
        return summary.spans(cx0, cz0, cx0 + chunks - 1, cz0 + chunks - 1, y0, y0 + size, 1 << level, lowest)
                || w.preview().holdsCaves() && CaveEdges.beside(w.preview(), level, 0, bx, y0, bz);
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
        int size = LodSection.SIZE << level;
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
        return summary.spans(cx0, cz0, cx0 + chunks - 1, cz0 + chunks - 1, y0, y0 + size, 1 << level)
                || w.preview().holdsCaves() && CaveEdges.beside(w.preview(), level, level - 2, bx, y0, bz);
    }

    private static int[] filledRows() {
        int[] rows = new int[PreviewTile.CHUNKS];
        Arrays.fill(rows, -1);
        return rows;
    }

    /** Records chunks of a tile to mesh again; any thread. */
    private void changed(long tile, int[] rows) {
        changedChunks.merge(tile, rows.clone(), PreviewLayer::either);
        changedTiles.add(tile);
    }

    private static int[] either(int[] a, int[] b) {
        for (int z = 0; z < a.length; z++) {
            a[z] |= b[z];
        }
        return a;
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
}
