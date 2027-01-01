package io.lakio.farfield.client.render;

import io.lakio.farfield.core.LodKey;
import io.lakio.farfield.core.lod.LodSection;
import io.lakio.farfield.core.preview.PreviewStore;
import io.lakio.farfield.core.preview.PreviewTile;
import io.lakio.farfield.core.preview.SpreadKeys;
import io.lakio.farfield.core.preview.PreviewVoxels;
import io.lakio.farfield.core.world.LodWorld;

import java.io.IOException;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

/**
 * Which chunks of each preview tile the real terrain hides ({@link
 * MaskReader} reads them): the mask in use of a tile, the one held until the
 * real terrain it shows is drawn, and when a mask is read again.
 */
final class PreviewMasks {

    /** Told when the mask in use of a tile changed. Any thread. */
    @FunctionalInterface
    interface Changed {
        /** @param rows the tile's chunks whose preview sections must be meshed again, 32 rows (z) of bits (x) */
        void changed(long tile, int[] rows);
    }

    private static final int TILE_LEVEL = PreviewLayer.TILE_LEVEL;

    private final Executor executor;
    private final Changed listener;
    private volatile LodWorld world;
    /**
     * Per tile, its chunks with real data: 32 rows (z) of bits (x). Under {@link PreviewStore#spread} keys
     * (ADR-141): tile keys collide along diagonals.
     */
    private final Map<Long, int[]> masks = new ConcurrentHashMap<>();
    private final MaskReader reader = new MaskReader(this::inUse);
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
    private volatile boolean masksChanged;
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

    PreviewMasks(Executor executor, Changed listener) {
        this.executor = executor;
        this.listener = listener;
    }

    /** Follows another world; everything known is dropped. Render thread. */
    void attach(LodWorld next) {
        world = next;
        masks.clear();
        reader.clear();
        maskPending.clear();
        maskDirty.clear();
        heldMasks.clear();
        heldSince.clear();
        finePending.clear();
        fineDirty.clear();
        fineSince.clear();
    }

    /** See {@link MaskReader#heights}. */
    void heights(int minY, int maxY) {
        reader.heights(minY, maxY);
    }

    /** The mask in use of a tile (its key), null while it is not read yet. */
    int[] inUse(long tile) {
        return masks.get(SpreadKeys.spread(tile));
    }

    /** Whether a mask came into use or changed since the last call. Render thread. */
    boolean takeChanged() {
        boolean changed = masksChanged;
        masksChanged = false;
        return changed;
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
            reader.written(key);
        }
        if (LodKey.level(key) == TILE_LEVEL) {
            long tile = PreviewStore.key(LodKey.x(key), LodKey.z(key));
            if (masks.containsKey(SpreadKeys.spread(tile))) {
                maskDirty.add(tile);
                requestMask(w, tile);
            }
        } else if (LodKey.level(key) == 0) {
            int sx = LodKey.x(key);
            int sz = LodKey.z(key);
            long tile = PreviewStore.key(Math.floorDiv(sx, SECTIONS_PER_TILE), Math.floorDiv(sz, SECTIONS_PER_TILE));
            int[] mask = masks.get(SpreadKeys.spread(tile));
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
                    reader.readFine(w, LodKey.x(column), LodKey.z(column), tile);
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

    /** Whether the preview hides a chunk for real terrain, for {@code debug here}. Render thread. */
    String describeChunk(int chunkX, int chunkZ) {
        long tile = PreviewStore.key(Math.floorDiv(chunkX, PreviewTile.CHUNKS), Math.floorDiv(chunkZ, PreviewTile.CHUNKS));
        int[] mask = masks.get(SpreadKeys.spread(tile));
        if (mask == null) {
            return "mask of its tile not built";
        }
        int c = MaskReader.chunk(chunkX, chunkZ);
        int[] held = heldMasks.get(tile);
        String hold = held == null ? ""
                : (held[Math.floorMod(chunkZ, PreviewTile.CHUNKS)] >>> Math.floorMod(chunkX, PreviewTile.CHUNKS) & 1) != 0
                ? "; a held mask hides it once the real terrain is drawn" : "; a held mask for its tile";
        if ((mask[Math.floorMod(chunkZ, PreviewTile.CHUNKS)] >>> Math.floorMod(chunkX, PreviewTile.CHUNKS) & 1) == 0) {
            return "shown (no real data at level " + TILE_LEVEL + ")" + hold;
        }
        return "hidden for real terrain (ground at " + mask[MaskReader.GROUND + c] + ", fluid top "
                + mask[MaskReader.FLUID + c] + ")" + hold;
    }

    /**
     * Reads a tile's mask in the background, again while real data keeps
     * changing in it; the mask in use stays until the new one replaces it.
     */
    void requestMask(LodWorld w, long tile) {
        if (!maskPending.add(tile)) {
            return;
        }
        executor.execute(() -> {
            try {
                do {
                    maskDirty.remove(tile);
                    int[] fresh = reader.readMask(w, tile);
                    int[] old = masks.get(SpreadKeys.spread(tile));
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
                    masks.put(SpreadKeys.spread(tile), fresh);
                    if (old == null || !Arrays.equals(old, fresh)) {
                        masksChanged = true;
                        if (old != null) {
                            listener.changed(tile, changedChunks(old, fresh));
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

    /**
     * The chunks two masks of a tile differ on (real or not, ground, fluid
     * top), and the chunks beside them: preview columns go down to the
     * ground of the real chunks around.
     */
    private static int[] changedChunks(int[] old, int[] fresh) {
        if (old == null) {
            return PreviewLayer.ALL_CHUNKS;
        }
        int n = PreviewTile.CHUNKS;
        int[] rows = new int[n];
        for (int z = 0; z < n; z++) {
            int differ = old[z] ^ fresh[z];
            for (int x = 0; x < n; x++) {
                int c = z * n + x;
                if (old[MaskReader.GROUND + c] != fresh[MaskReader.GROUND + c] || old[MaskReader.FLUID + c] != fresh[MaskReader.FLUID + c]) {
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
     * Render thread, before {@link PreviewLayer#drainChanges}.
     */
    void applyHeld(RealReady ready, long now) {
        if (heldMasks.isEmpty()) {
            return;
        }
        for (Map.Entry<Long, int[]> e : heldMasks.entrySet()) {
            long tile = e.getKey();
            int[] fresh = e.getValue();
            int[] old = masks.get(SpreadKeys.spread(tile));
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
                            partial[MaskReader.GROUND + c] = old[MaskReader.GROUND + c];
                            partial[MaskReader.FLUID + c] = old[MaskReader.FLUID + c];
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
                    masks.put(SpreadKeys.spread(tile), fresh);
                    masksChanged = true;
                    listener.changed(tile, changedChunks(old, fresh));
                }
            } else if (!Arrays.equals(partial, old) && heldMasks.get(tile) == fresh) {
                countHeld(old, partial, now - since, false);
                countHidden(tile, old, partial, now);
                masks.put(SpreadKeys.spread(tile), partial);
                masksChanged = true;
                listener.changed(tile, changedChunks(old, partial));
            }
        }
    }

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
                + " on average, " + hiddenMaxNanos / 1_000_000 + " ms at most (then meshed again), " + reader.takeFineShort()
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

    /** The tile's mask, read from the real level-4 sections when not known. Any thread. */
    private int[] mask(LodWorld w, long tile) throws IOException {
        int[] mask = masks.get(SpreadKeys.spread(tile));
        if (mask != null) {
            return mask;
        }
        mask = reader.readMask(w, tile);
        int[] raced = masks.putIfAbsent(SpreadKeys.spread(tile), mask);
        return raced != null ? raced : mask;
    }

    PreviewVoxels.Mask maskOf(LodWorld w) {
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
                return mask == null ? Integer.MIN_VALUE : mask[MaskReader.GROUND + MaskReader.chunk(chunkX, chunkZ)];
            }

            @Override
            public int fluidTop(int chunkX, int chunkZ) {
                int[] mask = maskAt(chunkX, chunkZ);
                return mask == null ? Integer.MIN_VALUE : mask[MaskReader.FLUID + MaskReader.chunk(chunkX, chunkZ)];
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
}
