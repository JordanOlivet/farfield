package io.lakio.farfield.client.render;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.core.util.RangeAllocator;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;

import java.util.function.BooleanSupplier;

/**
 * The storage buffer that holds the quads of every resident section, one
 * range each: given out first fit, grown on demand, compacted down once
 * mostly empty. Render thread.
 */
final class QuadBuffer {

    /** The mapped ring the quads go through (ADR-149): a frame's uploads, three frames in flight, and room. */
    private static final long UPLOAD_RING_BYTES = 64L << 20;
    /** The quad buffer is compacted down after staying at most a quarter used this long (a spyglass zoom grows it). */
    private static final long SHRINK_AFTER_NANOS = 10_000_000_000L;

    private final RememberedSizes remembered;
    /** The quad buffer's start, and its floor when compacted for the first minute (the first view loading). */
    private long startQuads = RememberedSizes.INITIAL_QUADS;
    private long startedNanos;
    private GlBuffer quads;
    private RangeAllocator arena;
    /** Since when the quad buffer has been at most a quarter used, -1 when it is not. */
    private long arenaLowSince = -1;
    /** The quads' way to the GPU without waiting on the driver (ADR-149); null: sent directly. */
    private StagingRing uploadRing;
    /** Time spent sending quads since the last {@link #takeSendNanos} (ADR-144). */
    /** Within this frame's uploads: the quads sent and the biome blends (ADR-144). */
    private long uploadQuadsNanos;

    QuadBuffer(RememberedSizes remembered) {
        this.remembered = remembered;
    }

    void create() {
        startQuads = remembered.quads();
        startedNanos = System.nanoTime();
        quads = new GlBuffer(startQuads * 8, false);
        if (!Boolean.getBoolean("farfield.directUploads")) {
            try {
                uploadRing = new StagingRing(UPLOAD_RING_BYTES);
                Farfield.LOG.info("LOD meshes uploaded through a {} MB mapped ring", UPLOAD_RING_BYTES >> 20);
            } catch (RuntimeException e) {
                uploadRing = null;
                Farfield.LOG.warn("LOD upload ring unavailable, meshes sent directly", e);
            }
        }
        arena = new RangeAllocator(startQuads);
    }

    int id() {
        return quads.id();
    }

    /** The quads given out. */
    long used() {
        return arena.used();
    }

    /** The quads the buffer holds. */
    long capacity() {
        return arena.capacity();
    }

    /** Room for {@code count} quads as the buffer is, -1 when it has none. */
    long allocate(int count) {
        return arena.allocate(count);
    }

    void release(long start, int count) {
        arena.release(start, count);
    }

    /** Doubles the buffer, or more for {@code needed} quads, up to {@link RememberedSizes#MAX_QUADS}; whether it grew. */
    boolean grow(long needed) {
        long capacity = arena.capacity();
        long target = Math.max(capacity * 2, capacity + needed);
        if (target > RememberedSizes.MAX_QUADS) {
            return false;
        }
        long start = System.nanoTime();
        quads.grow(target * 8, capacity * 8);
        arena.grow(target);
        Farfield.LOG.info("LOD quad buffer grown to {} MB in {} ms", target * 8 >> 20,
                (System.nanoTime() - start) / 1_000_000);
        remembered.quads(target);
        return true;
    }

    /** Sends a mesh's quads to the quad buffer at quad {@code start}: through the ring, or directly when it is full. */
    void send(long start, long[] data) {
        long sent = System.nanoTime();
        if (uploadRing == null || !uploadRing.copy(data, data.length, quads, start * 8)) {
            quads.upload(start * 8, data, data.length);
        }
        uploadQuadsNanos += System.nanoTime() - sent;
    }

    /** After the frame's last {@link #send}. */
    void endFrame() {
        if (uploadRing != null) {
            uploadRing.endFrame();
        }
    }

    long takeSendNanos() {
        long nanos = uploadQuadsNanos;
        uploadQuadsNanos = 0;
        return nanos;
    }

    /** Bytes sent through the ring and meshes sent directly, since the last call. */
    long[] takeRingCounts() {
        return uploadRing == null ? new long[2] : uploadRing.takeCounts();
    }

    /**
     * Compacts the quad buffer into a smaller one once it has stayed mostly
     * empty for {@link #SHRINK_AFTER_NANOS}: a zoom grows it to hold a view's
     * worth of finer sections, which are freed after it. The residents' quads
     * are copied on the GPU one after another and their records point at
     * their new start; draw commands address quads from that start, so they
     * stay as they are.
     *
     * @param staged whether the arena holds quads of no resident yet
     */
    void shrink(long now, ResidentSections resident, BooleanSupplier staged) {
        long capacity = arena.capacity();
        long used = arena.used();
        // The remembered start holds while the first view loads (still mostly empty), then the buffer may go
        // down to fit a smaller view, and that size is remembered instead.
        long floor = now - startedNanos < 60_000_000_000L ? startQuads : RememberedSizes.INITIAL_QUADS;
        long target = RangeAllocator.shrunkCapacity(capacity, used, floor);
        if (target < 0) {
            arenaLowSince = -1;
            return;
        }
        if (arenaLowSince < 0) {
            arenaLowSince = now;
            return;
        }
        if (now - arenaLowSince < SHRINK_AFTER_NANOS || staged.getAsBoolean()) {
            return; // the packing moves the residents' quads only: tried again once the swaps are in
        }
        arenaLowSince = -1;
        // Not cleared, as the first quad buffer: its later growths stay uncleared too.
        GlBuffer smaller = new GlBuffer(target * 8, false);
        RangeAllocator packed = new RangeAllocator(target);
        int moved = 0;
        ObjectIterator<Long2ObjectMap.Entry<Resident>> it = resident.entries();
        while (it.hasNext()) {
            Long2ObjectMap.Entry<Resident> e = it.next();
            Resident r = e.getValue();
            if (r.quadCount == 0) {
                continue;
            }
            long start = packed.allocate(r.quadCount);
            quads.copyTo(smaller, r.start * 8, start * 8, (long) r.quadCount * 8);
            r.start = start;
            resident.write(e.getLongKey(), r);
            moved++;
        }
        quads.close();
        quads = smaller;
        arena = packed;
        Farfield.LOG.info("LOD quad buffer shrunk from {} to {} MB ({} MB used, {} sections moved)",
                capacity * 8 >> 20, target * 8 >> 20, used * 8 >> 20, moved);
        remembered.quads(arena.capacity());
    }
}
